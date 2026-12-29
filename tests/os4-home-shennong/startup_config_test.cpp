// SPDX-License-Identifier: AGPL-3.0-or-later
#include "home_layout_config.h"
#include <cassert>
#include <mutex>
#include <optional>
#include <string_view>

namespace home_layout {
constexpr int ANDROID_LOG_INFO = 0, ANDROID_LOG_WARN = 1, ANDROID_LOG_ERROR = 2;
static void config_diagnostic(unsigned, int, const char*) {}
static bool debug_override_enabled() { return false; }
static void apply_debug_override(Config&) { assert(false); }
uint64_t config_observer_revision() { return 1; }

static std::optional<Config> disk, live;
static int requests, reads, writes;
static bool query_binder(Config& result) {
    ++requests;
    if (!live) return false;
    result = *live;
    return true;
}
static bool read_config_cache(Config& result) {
    ++reads;
    if (!disk) return false;
    result = *disk;
    return true;
}
static void serialize_config(const Config&, std::vector<uint8_t>& bytes) { bytes.push_back(1); }
static bool write_config_cache(const Config&) { ++writes; return false; }

#include "readers.inc"
}

int main(int argc, char** argv) {
    using namespace home_layout;
    assert(argc == 2);
    const std::string_view test = argv[1];
    Config old, current, result;
    old.tweaks.icon_scale_enabled = true;
    if (test != "missing") disk = old;
    if (test == "local") {
        g_process_config.local_owned = true;
        g_process_config.latest = current;
        assert(query_bootstrap_config(result) && !result.tweaks.icon_scale_enabled);
        assert(query_config(result, ConfigQuery::startup_live) && !result.tweaks.icon_scale_enabled);
        assert(!requests && !reads && !writes);
        return 0;
    }
    // A callback arriving even before the worker must not claim a stale first render.
    assert(!query_bootstrap_config(result) && !reads && !requests);
    if (test == "live") {
        live = current;
        assert(query_config(result, ConfigQuery::startup_live));
        assert(query_bootstrap_config(result) && !result.tweaks.icon_scale_enabled);
        assert(requests == 1 && !reads && writes == 1);
        return 0;
    }
    for (int i = 0; i < 2; ++i) {
        assert(!query_config(result, ConfigQuery::startup_live));
        assert(!query_bootstrap_config(result) && !reads && !writes && requests == i + 1);
    }
    if (test == "offline" || test == "missing") {
        assert(query_config(result) == (test == "offline"));
        assert(requests == 3 && reads == 1 && !writes);
        if (test == "offline") assert(query_bootstrap_config(result) && result.tweaks.icon_scale_enabled);
        return 0;
    }
    current.knobs[2] = {test == "change", test == "change" ? 12 : 0};
    live = current;
    assert(query_config(result) && result.knobs[2] == current.knobs[2]);
    assert(!result.tweaks.icon_scale_enabled && writes == 1 && !reads);
    live.reset();
    assert(query_config(result, ConfigQuery::on_change) && requests == 3);
    assert(query_config(result) && requests == 4);
    assert(query_bootstrap_config(result) && !result.tweaks.icon_scale_enabled);
    assert(result.knobs[2] == current.knobs[2] && !reads && writes == 1);
}
