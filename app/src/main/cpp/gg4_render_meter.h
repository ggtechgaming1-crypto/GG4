#pragma once

#include <array>
#include <cstddef>
#include <cstdint>

namespace gg4 {
constexpr int64_t kNano = 1000000000LL;

// A guest completes a batch with SubmitDone. Pace only the first real workload
// of the next batch, never every command buffer or the Android display.
struct RenderPace {
    int target = 0;
    bool boundary = true;
    int64_t previous = 0;
    uint64_t boundaries = 0;
    uint64_t paced = 0;

    int64_t deadline(int64_t now) {
        if (!boundary) return now;
        boundary = false;
        if (target != 30 || previous == 0) return now;
        const int64_t next = previous + kNano / 30;
        if (next <= now) return now; // No catch-up bursts after a pause.
        ++paced;
        return next;
    }
    void done() { ++boundaries; boundary = true; }
};

struct RenderMeter {
    std::array<int64_t, 512> samples{};
    size_t count = 0;
    size_t write = 0;

    void enter(int64_t now) {
        samples[write] = now;
        write = (write + 1) % samples.size();
        if (count < samples.size()) ++count;
    }
    double rate(int64_t now) const {
        if (count < 2) return 0.0;
        const int64_t newest = samples[(write + samples.size() - 1) % samples.size()];
        if (now - newest > kNano / 2) return 0.0;
        size_t in_window = 1;
        int64_t oldest = newest;
        for (size_t i = 2; i <= count; ++i) {
            const int64_t ts = samples[(write + samples.size() - i) % samples.size()];
            if (now - ts > kNano) break;
            oldest = ts;
            ++in_window;
        }
        const int64_t span = newest - oldest;
        return in_window >= 2 && span >= kNano / 10
            ? (in_window - 1) * (double)kNano / span : 0.0;
    }
};
} // namespace gg4
