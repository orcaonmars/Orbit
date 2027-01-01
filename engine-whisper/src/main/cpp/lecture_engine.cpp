#include <jni.h>
#include <whisper.h>
#include <algorithm>
#include <atomic>
#include <cerrno>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <fcntl.h>
#include <sys/stat.h>
#include <unistd.h>
#include <vector>

namespace {
constexpr int kMaxBytes = 16000 * 2 * 30;
constexpr off_t kModelBytes = 59707625;
std::atomic<bool> cancelled(false);
whisper_context *model = nullptr; // The service owns one serial worker.

bool abortInference(void *) { return cancelled.load(std::memory_order_relaxed); }
void quietLog(ggml_log_level, const char *, void *) {}

bool readableFile(int fd, off_t expected) {
    struct stat info{};
    const int access = fcntl(fd, F_GETFL);
    return access >= 0 && (access & O_ACCMODE) == O_RDONLY &&
        fstat(fd, &info) == 0 && S_ISREG(info.st_mode) && info.st_size == expected;
}

struct Reader {
    int fd;
    off_t offset = 0;
    off_t size;
    bool failed = false;
};
size_t readModel(void *opaque, void *output, size_t amount) {
    auto *reader = static_cast<Reader *>(opaque);
    if (cancelled || reader->failed || reader->fd < 0) return 0;
    amount = std::min(amount, static_cast<size_t>(reader->size - reader->offset));
    size_t done = 0;
    while (done < amount && !cancelled) {
        const auto count = pread(reader->fd, static_cast<char *>(output) + done, amount - done, reader->offset);
        if (count < 0 && errno == EINTR) continue;
        if (count <= 0) { reader->failed = true; break; }
        reader->offset += count;
        done += static_cast<size_t>(count);
    }
    return done;
}
bool atEnd(void *opaque) {
    auto *reader = static_cast<Reader *>(opaque);
    return cancelled || reader->failed || reader->offset >= reader->size;
}
void closeReader(void *opaque) {
    auto *reader = static_cast<Reader *>(opaque);
    if (reader->fd >= 0) close(reader->fd);
    reader->fd = -1;
}
void closeModel() {
    if (model != nullptr) whisper_free(model);
    model = nullptr;
}
void encodeLong(uint8_t *dest, uint64_t value) {
    for (int i = 0; i < 8; ++i) dest[i] = static_cast<uint8_t>(value >> (8 * i));
}
}

extern "C" JNIEXPORT void JNICALL Java_com_orbit_lectureengine_NativeLectureEngine_resetCancel(JNIEnv *, jclass) {
    cancelled.store(false, std::memory_order_relaxed);
}
extern "C" JNIEXPORT void JNICALL Java_com_orbit_lectureengine_NativeLectureEngine_cancel(JNIEnv *, jclass) {
    cancelled.store(true, std::memory_order_relaxed);
}
extern "C" JNIEXPORT void JNICALL Java_com_orbit_lectureengine_NativeLectureEngine_close(JNIEnv *, jclass) {
    closeModel();
}
extern "C" JNIEXPORT jboolean JNICALL Java_com_orbit_lectureengine_NativeLectureEngine_load(JNIEnv *, jclass, jint fd) {
    closeModel();
    if (cancelled || !readableFile(fd, kModelBytes)) return JNI_FALSE;
    whisper_log_set(quietLog, nullptr);
    Reader reader{dup(fd), 0, kModelBytes};
    if (reader.fd < 0) return JNI_FALSE;
    whisper_model_loader loader{&reader, readModel, atEnd, closeReader};
    auto params = whisper_context_default_params();
    params.use_gpu = false;
    model = whisper_init_with_params(&loader, params);
    closeReader(&reader);
    if (cancelled || reader.failed || !model) { closeModel(); return JNI_FALSE; }
    return JNI_TRUE;
}

// Each result is two little-endian millisecond offsets followed by UTF-8 bytes. No modified UTF-8,
// filesystem paths, URL, credentials or transcript logs pass through the native boundary.
extern "C" JNIEXPORT jobjectArray JNICALL Java_com_orbit_lectureengine_NativeLectureEngine_transcribe(
        JNIEnv *env, jclass, jint fd, jint bytes, jint threads) {
    if (!model || cancelled || bytes <= 0 || bytes > kMaxBytes || bytes % 2 != 0 || !readableFile(fd, bytes)) return nullptr;
    std::vector<uint8_t> raw(bytes);
    size_t pos = 0;
    while (pos < raw.size() && !cancelled) {
        auto n = pread(fd, raw.data() + pos, raw.size() - pos, static_cast<off_t>(pos));
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) return nullptr;
        pos += static_cast<size_t>(n);
    }
    if (cancelled) return nullptr;
    std::vector<float> pcm(raw.size() / 2);
    double energy = 0;
    for (size_t i = 0; i < pcm.size(); ++i) {
        uint16_t value = static_cast<uint16_t>(raw[i * 2] | (raw[i * 2 + 1] << 8));
        auto sample = static_cast<int16_t>(value);
        pcm[i] = sample / 32768.0f;
        energy += pcm[i] * pcm[i];
    }
    jclass byteArray = env->FindClass("[B");
    if (!byteArray) return nullptr;
    // Digital silence is not speech and must not become an invented transcript.
    if (energy / pcm.size() < 0.00000001) return env->NewObjectArray(0, byteArray, nullptr);
    auto params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = std::clamp(static_cast<int>(threads), 1, 4);
    params.language = "auto";
    params.translate = false;
    params.no_context = true;
    params.print_progress = params.print_realtime = params.print_timestamps = params.print_special = false;
    params.no_timestamps = false;
    params.suppress_blank = params.suppress_nst = true;
    params.abort_callback = abortInference;
    if (whisper_full(model, params, pcm.data(), static_cast<int>(pcm.size())) != 0 || cancelled) return nullptr;
    const int count = whisper_full_n_segments(model);
    if (count < 0 || count > 100) return nullptr;
    jobjectArray result = env->NewObjectArray(count, byteArray, nullptr);
    if (!result) return nullptr;
    const int64_t duration = static_cast<int64_t>(pcm.size()) * 1000 / 16000;
    size_t total = 0;
    for (int i = 0; i < count; ++i) {
        const char *text = whisper_full_get_segment_text(model, i);
        if (!text) return nullptr;
        const size_t length = strnlen(text, 8001);
        if (length > 8000 || (total += length) > 64000) return nullptr;
        std::vector<uint8_t> receipt(16 + length);
        int64_t start = std::clamp<int64_t>(whisper_full_get_segment_t0(model, i) * 10, 0, duration);
        int64_t end = std::clamp<int64_t>(whisper_full_get_segment_t1(model, i) * 10, start, duration);
        encodeLong(receipt.data(), start);
        encodeLong(receipt.data() + 8, end);
        memcpy(receipt.data() + 16, text, length);
        auto entry = env->NewByteArray(static_cast<jsize>(receipt.size()));
        if (!entry) return nullptr;
        env->SetByteArrayRegion(entry, 0, static_cast<jsize>(receipt.size()), reinterpret_cast<const jbyte *>(receipt.data()));
        env->SetObjectArrayElement(result, i, entry);
        env->DeleteLocalRef(entry);
        if (env->ExceptionCheck()) return nullptr;
    }
    return result;
}
