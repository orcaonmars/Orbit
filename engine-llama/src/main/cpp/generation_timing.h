#pragma once
#include <chrono>
#include <cstdint>

namespace orbit {
// Arm at the first nonempty output piece. Exclude prompt/first-piece latency and every
// outgoing JNI callback, but include subsequent native generation through the EOS decision.
// An empty-output completion has no measurement.
template<class Clock = std::chrono::steady_clock>
class GenerationTiming {
    typename Clock::time_point started{};
    typename Clock::duration compute = Clock::duration::zero();
    bool emitted = false;
public:
    void beforeChunk() {
        if (emitted) compute += Clock::now() - started;
        emitted = true;
    }
    void afterChunk() { started = Clock::now(); }
    int64_t finishNanos() const {
        if (!emitted) return 0;
        return std::chrono::duration_cast<std::chrono::nanoseconds>(compute + (Clock::now() - started)).count();
    }
};
} // namespace orbit
