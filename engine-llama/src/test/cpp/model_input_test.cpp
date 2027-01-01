#include "../../main/cpp/model_input.h"
#include "../../main/cpp/prompt_cache.h"
#include <cassert>
#include <cstdlib>
#include <fcntl.h>
#include <unistd.h>

static void refused(int fd) {
    try { (void) orbit::modelInput(fd); }
    catch (const std::runtime_error &error) {
        assert(std::string(error.what()) == "invalid_model"); return;
    }
    std::abort();
}

static void onlyTheRepeatedStartIsKept() {
    using Tokens = std::vector<int>;
    const Tokens held{1, 2, 3, 4};
    assert(orbit::heldStart(Tokens{}, Tokens{1, 2}) == 0);
    assert(orbit::heldStart(held, Tokens{}) == 0);
    assert(orbit::heldStart(held, Tokens{1, 2, 3, 4, 5, 6}) == 4);
    assert(orbit::heldStart(held, Tokens{1, 2, 9, 4, 5}) == 2);
    assert(orbit::heldStart(held, Tokens{9, 2, 3, 4, 5}) == 0);
    // The same question again still has to read its last token.
    assert(orbit::heldStart(held, held) == 3);
    assert(orbit::heldStart(held, Tokens{1, 2}) == 1);
    assert(orbit::heldStart(held, Tokens{1}) == 0);
}

static void twoCoresStayFree() {
    assert(orbit::engineThreads(0) == 2 && orbit::engineThreads(1) == 2 && orbit::engineThreads(4) == 2);
    assert(orbit::engineThreads(5) == 3 && orbit::engineThreads(6) == 4 && orbit::engineThreads(8) == 4);
    assert(orbit::engineThreads(4000000000u) == 4);
}

int main() {
    onlyTheRepeatedStartIsKept();
    twoCoresStayFree();
    char name[] = "/tmp/orbit-model-input-XXXXXX";
    const int writable = mkstemp(name);
    assert(writable >= 0);
    char header[24] = {'G','G','U','F', 3};
    assert(write(writable, header, sizeof header) == sizeof header);
    const int readOnly = open(name, O_RDONLY | O_CLOEXEC);
    assert(readOnly != -1 && unlink(name) == 0);
    refused(writable);
    assert(lseek(readOnly, 8, SEEK_SET) == 8);
    { auto accepted = orbit::modelInput(readOnly); assert(fgetc(accepted.get()) == 'G'); }
    assert(fcntl(readOnly, F_GETFD) != -1);
    assert(pwrite(writable,"nope",4,0) == 4);
    refused(readOnly);
    assert(ftruncate(writable, 3) == 0); refused(readOnly);
    int pipeEnds[2]; assert(pipe(pipeEnds) == 0); refused(pipeEnds[0]);
    close(pipeEnds[0]); close(pipeEnds[1]); close(readOnly); close(writable);
}
