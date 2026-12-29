// SPDX-License-Identifier: AGPL-3.0-or-later
#pragma once
#include <algorithm>
#include <cstdint>
#include <time.h>

namespace home_layout::first_render {
// A slow cold start can reflect work on this thread or time spent off CPU.
// Sample both independently. Times are diagnostic only, never deadlines.
struct Stamp {
    int64_t wall, cpu;
    static int64_t micros(clockid_t id) {
        timespec ts{};
        if (clock_gettime(id, &ts) != 0) return -1;
        return int64_t(ts.tv_sec) * 1000000 + ts.tv_nsec / 1000;
    }
    static Stamp now() {
        return {micros(CLOCK_MONOTONIC), micros(CLOCK_THREAD_CPUTIME_ID)};
    }
};

struct Cost {
    unsigned count = 0;
    int64_t wall = 0, cpu = 0, peak = 0;

    void add(Stamp start, Stamp end) {
        ++count;
        if (start.wall < 0 || end.wall < start.wall) {
            wall = peak = -1;
        } else if (wall >= 0) {
            wall += end.wall - start.wall;
            peak = std::max(peak, end.wall - start.wall);
        }
        if (start.cpu < 0 || end.cpu < start.cpu) cpu = -1;
        else if (cpu >= 0) cpu += end.cpu - start.cpu;
    }
};

// Passing nullptr on normal health reads skips both clock calls.
class Measure {
public:
    explicit Measure(Cost* out) : out_(out) {
        if (out_) begin_ = Stamp::now();
    }
    ~Measure() {
        if (out_) out_->add(begin_, Stamp::now());
    }
    Measure(const Measure&) = delete;
    Measure& operator=(const Measure&) = delete;
private:
    Cost* out_;
    Stamp begin_{};
};
} // namespace home_layout::first_render
