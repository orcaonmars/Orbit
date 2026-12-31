#include "../../main/cpp/model_input.h"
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

int main() {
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
