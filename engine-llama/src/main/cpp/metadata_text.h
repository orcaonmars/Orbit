#pragma once
#include <cstddef>
#include <stdexcept>
#include <string>

namespace orbit {
constexpr int maxText = 120 * 1024;

// The library supplies a NUL-terminated string. Count no more than the permitted
// bytes before constructing any owned copy, including the render-template path.
inline std::string metadataText(const char *source) {
    if (!source) return {};
    std::size_t n = 0;
    while (n <= maxText && source[n] != '\0') ++n;
    if (n > maxText) throw std::runtime_error("too_large");
    return std::string(source, n);
}
}
