#pragma once
#include <chrono>
#include <cstdint>

namespace orbit {
// Start after prompt prefill. Exclude every outgoing JNI callback (including Binder backpressure),
// but include actual generation work until completion, including the decode needed to find EOS.
// An empty-output completion has no measurement.
template<class Clock = std::chrono::steady_clock>
class GenerationTiming {
    typename Clock::time_point started = Clock::now();
    typename Clock::duration compute = Clock::duration::zero();
    bool emitted = false;
public:
    void beforeChunk() {
        compute += Clock::now() - started;
        emitted = true;
    }
    void afterChunk() { started = Clock::now(); }
    int64_t finishNanos() const {
        if (!emitted) return 0;
        return std::chrono::duration_cast<std::chrono::nanoseconds>(compute + (Clock::now() - started)).count();
    }
};
} // namespace orbit
