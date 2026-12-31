#include "../../main/cpp/generation_timing.h"
#include <cassert>

struct FakeClock {
    using duration = std::chrono::nanoseconds;
    using time_point = std::chrono::time_point<FakeClock>;
    static inline time_point current{};
    static time_point now() { return current; }
    static void advance(duration elapsed) { current += elapsed; }
};

int main() {
    using namespace std::chrono_literals;
    FakeClock::advance(20s); // Not part of generation: prompt prefill.
    orbit::GenerationTiming<FakeClock> timer;
    timer.beforeChunk();
    FakeClock::advance(30s); // JNI callback stalls, not model computation.
    timer.afterChunk();
    FakeClock::advance(800ms);
    timer.beforeChunk();
    FakeClock::advance(15s); // Another callback stall.
    timer.afterChunk();
    FakeClock::advance(200ms); // Decode required to discover EOS.
    assert(timer.finishNanos() == 1'000'000'000);
    orbit::GenerationTiming<FakeClock> delayedFirstText;
    FakeClock::advance(7s); // First sampling, before any text is visible, is also latency rather than throughput.
    delayedFirstText.beforeChunk();
    FakeClock::advance(17s); // First text's callback does not count.
    delayedFirstText.afterChunk();
    FakeClock::advance(800ms);
    delayedFirstText.beforeChunk();
    FakeClock::advance(11s);
    delayedFirstText.afterChunk();
    FakeClock::advance(200ms);
    assert(delayedFirstText.finishNanos() == 1'000'000'000);
    orbit::GenerationTiming<FakeClock> silent;
    FakeClock::advance(10s);
    assert(silent.finishNanos() == 0);
}
