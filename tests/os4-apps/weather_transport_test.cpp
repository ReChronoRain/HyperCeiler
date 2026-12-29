/* SPDX-License-Identifier: AGPL-3.0-or-later */
// Android NDK, API 31+. Default: in-memory tests only. --shell-neutral
// additionally makes exactly one HWS1 query as an unprivileged adb shell.
#include "weather_transport.h"
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <memory>
#include <unistd.h>

namespace {
using weather_snapshot::Cache;
using weather_snapshot::Snapshot;
using weather_snapshot::Words;
using weather_snapshot::kMaxLeaseNanos;
using weather_snapshot::unavailable_words;
using weather_transport::Result;
using weather_transport::update;
constexpr int64_t kNow = 7'000'000'000LL;

// Keep checks enabled in release builds. Never dump a Binder reply.
[[noreturn]] void fail(int line) {
    std::fprintf(stderr, "HWS1 synthetic test failed at line %d\n", line);
    std::exit(1);
}
#define CHECK(test) do { if (!(test)) fail(__LINE__); } while (false)

Words disabled() {
    auto w = unavailable_words();
    w[1] = w[3] = w[5] = 1;
    return w;
}

// Local input for revocation and expiry checks. Never sent to Binder.
Words fixture(int64_t expiry) {
    auto w = disabled();
    w[2] = 1;
    w[7] = static_cast<int32_t>(expiry);
    w[8] = static_cast<int32_t>(expiry >> 32);
    return w;
}

void checkNeutral(const Cache &cache) {
    Snapshot s;
    CHECK(cache.load_snapshot(kNow, s));
    CHECK(!s.available && !s.allowed && !s.epoch && !s.revision && !s.valid_until);
    CHECK(s.device_level == 3 && !s.card_type && !s.unlock_blur);
}

// A failed poll must revoke an existing snapshot, not just reject new data.
void revoked(Result result, const Words &w, bool startup, bool retry,
             int64_t began = kNow - 1, int64_t ended = kNow, bool stopped = false) {
    Cache cache;
    CHECK(cache.publish(fixture(kNow + 100), kNow));
    CHECK(update(cache, result, w, began, ended, stopped, startup) == retry);
    checkNeutral(cache);
}

void testLookup() {
    Words w{};
    CHECK(weather_transport::query(w, nullptr) == Result::LookupMissing);
    CHECK(weather_transport::query(w, [](const char *name) -> AIBinder * {
        CHECK(name && std::strcmp(name, "window") == 0);
        return nullptr;
    }) == Result::ServiceNotReady);
    CHECK(std::strcmp(weather_transport::stage(Result::LookupMissing), "lookup") == 0);
    CHECK(std::strcmp(weather_transport::stage(Result::ServiceNotReady), "window") == 0);
}

void testFrames() {
    Words out{};
    CHECK(weather_transport::readReply(nullptr, out) == Result::Frame);
    const auto input = disabled();
    const auto n = static_cast<int>(input.size());
    for (const int length : {0, n-1, n, n+1}) {
        std::unique_ptr<AParcel, decltype(&AParcel_delete)> p(AParcel_create(), AParcel_delete);
        CHECK(p);
        const auto start = AParcel_getDataPosition(p.get());
        for (int i = 0; i < length; ++i) {
            CHECK(AParcel_writeInt32(p.get(), i < n ? input[i] : 0) == STATUS_OK);
        }
        CHECK(AParcel_setDataPosition(p.get(), start) == STATUS_OK);
        if (length != n) {
            CHECK(weather_transport::readReply(p.get(), out) == Result::Frame);
            continue;
        }
        CHECK(weather_transport::readReply(p.get(), out) == Result::Received);
        CHECK(out == input);
        // Total frame size still matches, but the cursor is now at EOF.
        CHECK(weather_transport::readReply(p.get(), out) == Result::Frame);
    }
}

void testUpdate(bool startup) {
    const auto inactive = disabled();
    const auto empty = unavailable_words();
    revoked(Result::ServiceNotReady, inactive, startup, startup);
    for (auto result : {Result::LookupMissing, Result::Descriptor, Result::Prepare,
                        Result::Transact, Result::Frame}) {
        revoked(result, inactive, startup, false);
    }
    for (auto result : {Result::ServiceNotReady, Result::Received}) {
        revoked(result, empty, startup, false, kNow-1, kNow, true);
        revoked(result, empty, startup, false, 0, kNow);
        revoked(result, empty, startup, false, kNow+1, kNow);
        revoked(result, empty, startup, false, kNow-kMaxLeaseNanos, kNow);
        revoked(result, empty, startup, false, kNow-kMaxLeaseNanos-1, kNow);
    }
    revoked(Result::Received, inactive, startup, false, kNow-1, kNow, true);
    revoked(Result::Received, inactive, startup, false, kNow-kMaxLeaseNanos, kNow);
    revoked(Result::Received, empty, startup, true);
    revoked(Result::Received, empty, startup, true, kNow-kMaxLeaseNanos+1, kNow);
    for (int index : {0, 1, 2, 3, 5, 7, 9, 10, 11}) {
        auto malformed = empty;
        malformed[index] = -1;
        revoked(Result::Received, malformed, startup, false);
    }
    revoked(Result::Received, fixture(kNow), startup, false);
    revoked(Result::Received, fixture(kNow-1), startup, false);
    revoked(Result::Received, fixture(kNow+kMaxLeaseNanos+1), startup, false);

    Cache cache;
    Snapshot s;
    CHECK(!update(cache, Result::Received, inactive, kNow-1, kNow, false, startup));
    CHECK(cache.load_snapshot(kNow, s) && s.available && !s.allowed);
    CHECK(!s.valid_until && s.device_level == 3 && !s.card_type && !s.unlock_blur);
    auto unavailable = inactive;
    unavailable[1] = 0; // Valid unavailable reply with a retained revision.
    CHECK(update(cache, Result::Received, unavailable, kNow-1, kNow, false, startup));
    CHECK(cache.load_snapshot(kNow, s) && !s.available && !s.allowed);
    CHECK(s.epoch == 1 && s.revision == 1);

    CHECK(!update(cache, Result::Received, fixture(kNow+1), kNow-1, kNow, false, startup));
    CHECK(cache.load_snapshot(kNow, s) && s.available && s.allowed);
    CHECK(!cache.load_snapshot(kNow+1, s)); // Reading cannot extend the lease.
}

int shellNeutral() {
    // Never run the optional on-device query under root, an app or a service UID.
    if (getuid() != 2000 || geteuid() != 2000) {
        std::fputs("HWS1 shell-only check refused\n", stderr);
        return 2;
    }
    Words reply{};
    const auto stage = weather_transport::query(reply);
    const bool neutral = stage == Result::Received && reply == unavailable_words();
    std::printf("HWS1 stage=%s neutral=%d\n", weather_transport::stage(stage), neutral);
    return neutral ? 0 : 3;
}
} // namespace

int main(int argc, char **argv) {
    if (argc != 1 && (argc != 2 || std::strcmp(argv[1], "--shell-neutral") != 0)) {
        std::fputs("usage: weather_transport_test [--shell-neutral]\n", stderr);
        return 2;
    }
    testLookup();
    testFrames();
    testUpdate(true);
    testUpdate(false);
    std::puts("HWS1 synthetic PASS");
    return argc == 2 ? shellNeutral() : 0;
}
