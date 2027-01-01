#pragma once
#include <algorithm>
#include <cstddef>
#include <vector>

namespace orbit {
/**
 * How many tokens at the start of [next] the context already holds. The last token is always read again, because
 * its result is what the next word is picked from.
 */
template<class Token>
std::size_t heldStart(const std::vector<Token> &held, const std::vector<Token> &next) {
    if (next.empty()) return 0;
    const auto most = std::min(held.size(), next.size() - 1);
    return std::mismatch(held.begin(), held.begin() + most, next.begin()).first - held.begin();
}

/** Two cores stay free for the phone itself. Zero means the number of cores is unknown. */
inline int engineThreads(unsigned cores) {
    return std::clamp(static_cast<int>(std::min(cores, 64u)) - 2, 2, 4);
}
} // namespace orbit
