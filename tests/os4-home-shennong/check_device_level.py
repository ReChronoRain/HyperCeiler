# SPDX-License-Identifier: AGPL-3.0-or-later
"""联编正式桌面属性读取函数，核对 V2 等级、原值回退以及其他配置的隔离。"""
import os
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
source = (root / "app/src/main/cpp/targets/home/hyperceiler_home.cpp").read_text("utf-8")


def section(start, end):
    assert source.count(start) == 1
    at = source.index(start)
    return source[at:source.index(end, at)]


implementation = section("bool is_prestart_property(", "bool native_installation_blocked()")
implementation += section("int copy_property_value(", "#ifndef HYPERCEILER_HYOS_BACKEND\nvoid hooked_setprogname")
test = r'''#include <atomic>
#include <cassert>
#include <cstring>
#include <string_view>

constexpr int PROP_VALUE_MAX = 92;
bool blocked = false, high = false, managed = true, prestart = false;
std::atomic_bool g_high_device_level{false}, g_soft_glass{false};
bool native_installation_blocked() { return blocked; }
bool hyperceiler_home_prestart_disabled() { return prestart; }
namespace hyos_control {
    enum { kHighModels, kSoftGlass };
    bool active() { return managed; }
    bool feature_enabled(int k) { return k == kHighModels && high; }
}
const char* actual;
int reads;
int original(const char*, char* out) {
    ++reads;
    if (!out) return 0;
    std::strcpy(out, actual);
    return static_cast<int>(std::strlen(actual));
}
auto g_original_system_property_get = original;
''' + implementation + r'''
constexpr auto v2 = "persist.sys.computilityV2.devicelevel";
void check(const char* key, const char* raw, const char* expected, int count) {
    actual = raw;
    reads = 0;
    char out[PROP_VALUE_MAX]{};
    auto size = hooked_system_property_get(key, out);
    assert(reads == count && size == static_cast<int>(std::strlen(expected)));
    assert(std::strcmp(out, expected) == 0);
}
int main() {
    check(v2, "1", "1", 1);
    high = true;
    check(v2, "1", "3", 1);
    check(v2, "2", "3", 1);
    for (auto value : {"3", "4", "", "0", "-1", "10", "02", "2x", " 2", "未知"}) {
        check(v2, value, value, 1);
    }
    check("ro.config.device_level_for_animation", "1", "2", 0);
    check("ro.miui.backdrop_sampling_enabled", "false", "true", 0);
    check("ro.config.low_ram.threshold_gb", "8", "false", 0);
    check("persist.sys.prestart.proc", "true", "true", 1);
    prestart = true;
    check("persist.sys.prestart.proc", "true", "false", 0);
    check("persist.sys.computilityV2.devicelevel.extra", "1", "1", 1);
    blocked = true;
    check(v2, "2", "2", 1);
    blocked = false;
    managed = false;
    check(v2, "2", "2", 1);
    g_high_device_level = true;
    check(v2, "2", "3", 1);
    check(v2, "4", "4", 1);
    assert(hooked_system_property_get(v2, nullptr) == 0);
    g_original_system_property_get = nullptr;
    check(v2, "2", "", 0);
}
'''

with tempfile.TemporaryDirectory() as tmp:
    path = Path(tmp)
    (path / "check.cpp").write_text(test, encoding="utf-8")
    subprocess.run([os.environ.get("CXX", "g++"), "-std=c++20", "-DHYPERCEILER_HYOS_BACKEND",
                    "-Wall", "-Wextra", "-Werror", "check.cpp", "-o", "check"], cwd=path, check=True)
    subprocess.run([path / "check"], cwd=path, check=True)
print("桌面 V2 分档、禁用、回退和原有属性测试通过。")
