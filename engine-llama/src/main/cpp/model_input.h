#pragma once
#include <cstdio>
#include <cstring>
#include <fcntl.h>
#include <memory>
#include <stdexcept>
#include <string>
#include <sys/stat.h>
#include <unistd.h>

namespace orbit {
using ModelFile = std::unique_ptr<FILE, int (*)(FILE *)>;

// Borrow the caller's descriptor, never a path. The parser owns neither descriptor.
inline ModelFile modelInput(int source) {
    struct stat info{};
    char magic[4];
    const int flags = fcntl(source, F_GETFL);
    if (flags < 0 || (flags & O_ACCMODE) != O_RDONLY || fstat(source, &info) != 0 ||
        !S_ISREG(info.st_mode) || info.st_size < 24 ||
        pread(source, magic, sizeof magic, 0) != sizeof magic || std::memcmp(magic,"GGUF",4) != 0)
        throw std::runtime_error("invalid_model");
    const int copy = fcntl(source, F_DUPFD_CLOEXEC, 0);
    if (copy < 0) throw std::runtime_error("invalid_model");
    FILE *stream = fdopen(copy, "rb");
    if (!stream) { close(copy); throw std::runtime_error("invalid_model"); }
    ModelFile owned(stream, std::fclose);
    if (fseeko(stream, 0, SEEK_SET) != 0) throw std::runtime_error("invalid_model");
    return owned;
}
}
