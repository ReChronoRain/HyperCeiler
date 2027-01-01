#include "nativehook/android_diagnostics.h"
#include "home_slideup_search.h"
#include "nativehook/native_log.h"
#include "nativehook/safe_mode.h"
/*
 * This file is part of HyperCeiler.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

#include <android/log.h>
#include "home_process_identity.h"
#include "home_recent_cards_runtime.h"
#include "home_native_context.h"
#include "home_native_window_observer.h"
#include <dlfcn.h>
#include <jni.h>
#include <sys/system_properties.h>
#include <unistd.h>

#include <atomic>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <string_view>
#include "native_home_entry.h"
#ifdef HYPERCEILER_HYOS_BACKEND
#include "targets/hyos/hyos_control.h"
#include "home_report_hooks.h"
#endif

// Runtime-discovered HyperOS 4 launcher layout targets (see home_layout_resolver.h). Gated on
// debug.hyperceiler.home_layout_resolve so a release build stays silent.
void resolve_home_layout_targets();
void start_home_layout_hooks(const char *site, int (*hook)(void *, void *, void **),
    int (*unhook)(void *));
void prime_home_layout_engine();
void prime_home_layout_probe(int (*hook)(void *, void *, void **), int (*unhook)(void *));
void home_layout_prepare_for_launcher_child();
void prime_home_layout_knobs(int (*hook)(void *, void *, void **), int (*unhook)(void *));
void prime_home_layout_first_render(int (*hook)(void *, void *, void **),int (*unhook)(void *));

void notify_home_layout_library_loaded();
void notify_home_back_launcher_loaded();
#ifndef HYPERCEILER_HYOS_BACKEND
void publish_home_back_preferences(int height, int width);
#endif
void home_layout_set_desktop_title_size(int sp);
void home_layout_set_drawer_title_size(int sp);
void home_layout_set_title_color(int argb, bool force_white);
// Launcher tweaks runtime (symbol-table / signature located code patches, see targets/home/tweaks).
namespace home_layout_engine {
bool HomeLayoutEnginePrimeCachedSymbols();
void StartHomeLayoutEngine();
void HomeLayoutEngineOnLibraryLoaded(const char *name);
void HomeLayoutEnginePrepareForLauncherChild();
}

#ifdef HYPERCEILER_DOCK_NATIVE_MOTION
void start_dock_native_motion(int (*hook)(void *, void *, void **), int (*unhook)(void *));
void set_dock_motion_feature_enabled(bool enabled);
void set_dock_motion_feature_enabled_quiet(bool enabled);
uint32_t dock_native_motion_state();
#endif

namespace {

constexpr char kLogTag[] = "HyperCeilerHomeNative";

using HookFunction = int (*)(void *function, void *replacement, void **backup);
using UnhookFunction = int (*)(void *function);
using NativeOnModuleLoaded = void (*)(const char *name, void *handle);

using NativeApiEntries = home_native::ApiEntries;

HookFunction g_hook_function = nullptr;
UnhookFunction g_unhook_function = nullptr;
std::atomic_bool g_property_hook_installed = false;
#ifndef HYPERCEILER_HYOS_BACKEND
std::atomic_bool g_process_name_hook_installed = false;
#endif
std::atomic_bool g_high_device_level = false;
std::atomic_bool g_disable_prestart = false;
std::atomic_bool g_soft_glass = false;
std::atomic_bool g_configured = false;
home_layout::LauncherProcessIdentity g_launcher_identity;
// 0=not specialized yet, 1=launcher, 2=another app. The spawner's zero state is
// inherited independently by every child.
#ifndef HYPERCEILER_HYOS_BACKEND
std::atomic_int g_process_kind = 0;
#endif

using SystemPropertyGet = int (*)(const char *name, char *value);
SystemPropertyGet g_original_system_property_get = nullptr;
using SetProcessName = void (*)(const char *name);
#ifndef HYPERCEILER_HYOS_BACKEND
SetProcessName g_original_setprogname = nullptr;
#endif

bool is_launcher_process() {
#ifndef HYPERCEILER_HYOS_BACKEND
    const bool cache_safe=g_process_name_hook_installed.load(std::memory_order_acquire);
#else
    constexpr bool cache_safe=false;
#endif
    return g_launcher_identity.matches(uint32_t(getpid()),cache_safe,[](char* name,size_t capacity){
        FILE* file=std::fopen("/proc/self/cmdline","r");
        if(!file)return size_t{0};
        const auto size=std::fread(name,1,capacity-1,file);
        std::fclose(file);return size;
    });
}

bool native_installation_blocked();

#ifndef HYPERCEILER_HYOS_BACKEND
void start_motion_after_specialization() {
    if (native_installation_blocked()) return;
#ifdef HYPERCEILER_DOCK_NATIVE_MOTION
    const int kind = g_process_kind.load(std::memory_order_acquire);
    // A launcher child re-asserts the start on every later signal. setprogname can run
    // before the hook API is published, and a start that failed at that moment is
    // otherwise unrecoverable in-process: the chain then never publishes a sample and
    // following looks dead until the desktop is restarted. start_dock_native_motion()
    // is idempotent, so re-asserting costs a single atomic exchange.
    if (kind == 1) {
        start_dock_native_motion(g_hook_function, g_unhook_function);
        return;
    }
    if (kind != 0) return;
    char name[128]{};
    FILE *file = std::fopen("/proc/self/cmdline", "r");
    if (file == nullptr) return;
    const size_t size = std::fread(name, 1, sizeof(name) - 1, file);
    std::fclose(file);
    if (size == 0) return;
    const std::string_view process(name);
    if (process == "com.miui.home") {
        g_process_kind.store(1, std::memory_order_release);
        start_dock_native_motion(g_hook_function, g_unhook_function);
    } else if (process != "usap64" && process != "hyos_spawner") {
        // Avoid a /proc read on every property query in unrelated descendants.
        g_process_kind.store(2, std::memory_order_release);
    }
#endif
}
#endif

bool is_hyos_spawner_process() {
    char executable[128]{};
    const ssize_t size = readlink("/proc/self/exe", executable, sizeof(executable) - 1);
    if (size <= 0 || static_cast<size_t>(size) >= sizeof(executable)) return false;
    executable[size] = '\0';
    return std::string_view(executable) == "/system_ext/bin/hyos_spawner";
}

bool is_library(std::string_view path, std::string_view name) {
    return path == name || (path.size() > name.size()
        && path.ends_with(name) && path[path.size() - name.size() - 1] == '/');
}

bool is_prestart_property(std::string_view name) {
    return name == "persist.sys.usap_pool_enabled" ||
        name == "persist.sys.dynamic_usap_enabled" ||
        name == "persist.sys.prestart.proc" ||
        name == "persist.sys.prestart.feedback.enable" ||
        name == "persist.sys.launch_response_optimization.enable";
}

bool native_installation_blocked() {
    return nhk::home_safe_mode::decision().blocked;
}

int copy_property_value(char *destination, std::string_view value) {
    if (destination == nullptr) return 0;
    const size_t length = value.copy(destination, PROP_VALUE_MAX - 1);
    destination[length] = '\0';
    return static_cast<int>(length);
}

int hooked_system_property_get(const char *name, char *value) {
    if (native_installation_blocked()) return g_original_system_property_get == nullptr
        ? 0 : g_original_system_property_get(name, value);
#ifndef HYPERCEILER_HYOS_BACKEND
    // Impeller/gralloc also read properties on raster/background threads. Even
    // a single cold fallback can read maps/APKs, allocate or install a backend
    // there while the platform thread waits for a surface. Only the platform
    // main thread may use the property startup signal. native_init, setprogname
    // and genuine loader callbacks retain their own earlier startup paths.
    // Nested/background queries must still receive all scalar overrides below.
    static thread_local bool preparing=false;
    if(!preparing&&gettid()==getpid()) {
        struct Preparing {
            bool& flag;
            explicit Preparing(bool& value):flag(value){flag=true;}
            ~Preparing(){flag=false;}
        } preparation(preparing);
        // HYOS maps its AOT libapp outside the ordinary linker callback path.
        // The inherited property hook supplies a post-specialization signal.
        start_motion_after_specialization();
        if (g_hook_function != nullptr && is_launcher_process()) {
            home_layout_prepare_for_launcher_child();
            start_home_layout_hooks("property", g_hook_function, g_unhook_function);
            home_layout_engine::HomeLayoutEnginePrepareForLauncherChild();
            home_layout_engine::StartHomeLayoutEngine();
        }
    }
#endif
    // A stalled Binder poll must not keep an old affirmative preference alive.
    // Check the local lease at the read site; this never talks to Binder.
#ifdef HYPERCEILER_HYOS_BACKEND
    const bool managed = hyos_control::active();
    const bool high_models = managed ? hyos_control::feature_enabled(hyos_control::kHighModels)
                                    : g_high_device_level.load(std::memory_order_relaxed);
    const bool disable_prestart = hyperceiler_home_prestart_disabled();
    const bool soft_glass = managed ? hyos_control::feature_enabled(hyos_control::kSoftGlass)
                                   : g_soft_glass.load(std::memory_order_relaxed);
#else
    const bool high_models = g_high_device_level.load(std::memory_order_relaxed);
    const bool disable_prestart = g_disable_prestart.load(std::memory_order_relaxed);
    const bool soft_glass = g_soft_glass.load(std::memory_order_relaxed);
#endif
    if (name != nullptr) {
        const std::string_view property(name);
        if (disable_prestart &&
            is_prestart_property(property)) {
            return copy_property_value(value, "false");
        }
        if (soft_glass &&
            property == "persist.sys.background_blur_supported") {
            return copy_property_value(value, "true");
        }
        if (high_models) {
            if (property == "ro.config.low_ram.threshold_gb") {
                return copy_property_value(value, "false");
            }
            if (property == "ro.miui.backdrop_sampling_enabled") {
                return copy_property_value(value, "true");
            }
            if (property == "ro.config.device_level_for_animation") {
                return copy_property_value(value, "2");
            }
            if (property == "persist.sys.computilityV2.devicelevel") {
                // V2 的 2 是中档。只提升已知低档和中档，保留高档、超高档以及未识别的原厂取值。
                if (!value || !g_original_system_property_get) return 0;
                const int length = g_original_system_property_get(name, value);
                if (length == 1 && (value[0] == '1' || value[0] == '2')) value[0] = '3';
                return length;
            }
        }
    }
    return g_original_system_property_get != nullptr
        ? g_original_system_property_get(name, value) : 0;
}

#ifndef HYPERCEILER_HYOS_BACKEND
void hooked_setprogname(const char *name) {
    if (native_installation_blocked()) {
        if (g_original_setprogname != nullptr) g_original_setprogname(name);
        return;
    }
    g_launcher_identity.invalidate();
    if (g_original_setprogname != nullptr) g_original_setprogname(name);
    g_launcher_identity.invalidate();
    if (name != nullptr && std::string_view(name) == "com.miui.home") {
        home_layout_prepare_for_launcher_child();
        start_home_layout_hooks("setprogname", g_hook_function, g_unhook_function);
        if (!is_hyos_spawner_process()) {
            // See the property-hook site: same signal, same fork poisoning, same fix.
            home_layout_engine::HomeLayoutEnginePrepareForLauncherChild();
            home_layout_engine::StartHomeLayoutEngine();
        }
    }
#ifdef HYPERCEILER_DOCK_NATIVE_MOTION
    // hyos_spawner calls setprogname after fork and before the launcher enters
    // its native runtime. The hook is inherited by the child, so this is an
    // exact post-specialization signal and does not depend on a later property
    // read or on a fixed launcher address.
    if (name != nullptr && std::string_view(name) == "com.miui.home"
        && g_process_kind.exchange(1, std::memory_order_acq_rel) != 1) {
        __android_log_print(ANDROID_LOG_INFO, kLogTag,
            "launcher child detected after setprogname; starting native motion");
        start_dock_native_motion(g_hook_function, g_unhook_function);
    }
#endif
}

void install_process_name_hook() {
    if (native_installation_blocked() || g_hook_function == nullptr ||
        g_process_name_hook_installed.exchange(true, std::memory_order_acq_rel)) {
        return;
    }
    void *target = dlsym(RTLD_DEFAULT, "setprogname");
    if (target == nullptr ||
        g_hook_function(target, reinterpret_cast<void *>(hooked_setprogname),
            reinterpret_cast<void **>(&g_original_setprogname)) != 0) {
        g_process_name_hook_installed.store(false, std::memory_order_release);
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "failed to hook setprogname");
        return;
    }
    __android_log_print(ANDROID_LOG_INFO, kLogTag,
        "HyperOS 4 launcher specialization hook installed");
}
#endif

void install_property_hook() {
    if (native_installation_blocked() || g_hook_function == nullptr ||
        g_property_hook_installed.exchange(true, std::memory_order_acq_rel)) {
        return;
    }

    void *target = dlsym(RTLD_DEFAULT, "__system_property_get");
    if (target == nullptr ||
        g_hook_function(target, reinterpret_cast<void *>(hooked_system_property_get),
            reinterpret_cast<void **>(&g_original_system_property_get)) != 0) {
        g_property_hook_installed.store(false, std::memory_order_release);
        __android_log_print(ANDROID_LOG_ERROR, kLogTag,
            "failed to hook __system_property_get");
        return;
    }
    __android_log_print(ANDROID_LOG_INFO, kLogTag,
        "HyperOS 4 launcher property hooks installed");
}

void on_library_loaded(const char *name, void *) {
    if (name == nullptr || native_installation_blocked()) return;
    const bool launcher = is_launcher_process();
#ifdef HYPERCEILER_HYOS_BACKEND
    // Loader notifications are drained by the control worker. The exact Dart
    // snapshot observer owns first layout; retain the property-hook fallback.
    if (launcher && is_library(name, "libapp_launcher.so")) {
        notify_home_back_launcher_loaded();
        install_property_hook();
    }
#else
    // Keep the fork handoff before worker startup. This is pid-stamped and is
    // a no-op after native_init/setprogname has adopted the launcher child.
    if (launcher) {
        home_layout_prepare_for_launcher_child();
        hc_native_context_prime();
        hc_native_window_observer_prime();
        hc_recent_cards_prime();
    }
    const std::string_view library_name(name);
    const bool dart_library = is_library(library_name, "libapp.so");
    if (launcher && dart_library) {
        // Slide-up global search: waits for this library's mapping, verifies the
        // shipped instruction words and installs the touch hook. A no-op when
        // already installed or when the launcher build does not match.
        (void)home_slideup::install(g_hook_function);
    }
    const bool launcher_library = is_library(library_name, "libapp_launcher.so");
    if (launcher && dart_library) {
        prime_home_layout_first_render(g_hook_function,g_unhook_function);
        home_layout_engine::HomeLayoutEnginePrepareForLauncherChild();
        prime_home_layout_engine();
        (void)home_layout_engine::HomeLayoutEnginePrimeCachedSymbols();
    }
    if (dart_library) {
        prime_home_layout_probe(g_hook_function,g_unhook_function);
        prime_home_layout_knobs(g_hook_function,g_unhook_function);
    }
    if (launcher && (dart_library || launcher_library)) notify_home_layout_library_loaded();
    if (launcher && launcher_library) notify_home_back_launcher_loaded();
    if (launcher) start_home_layout_hooks("library", g_hook_function, g_unhook_function);
    if (launcher && dart_library) home_layout_engine::HomeLayoutEngineOnLibraryLoaded(name);
    if (launcher) {
        home_layout_engine::HomeLayoutEnginePrepareForLauncherChild();
        home_layout_engine::StartHomeLayoutEngine();
    }
    if ((launcher || is_hyos_spawner_process()) && launcher_library) install_property_hook();
#ifdef HYPERCEILER_DOCK_NATIVE_MOTION
    // HYOS can map libapp.so outside the ordinary linker callback path. Keep
    // the specialization and property-hook fallback on later library loads.
    if (launcher) {
        install_property_hook();
        start_dock_native_motion(g_hook_function, g_unhook_function);
    }
#endif
#endif
}

jint native_status() {
    jint status = 0;
    if (g_configured.load(std::memory_order_acquire)) status |= 1 << 0;
    if (g_hook_function != nullptr) status |= 1 << 1;
    if (g_unhook_function != nullptr) status |= 1 << 2;
#ifdef HYPERCEILER_DOCK_NATIVE_MOTION
    const uint32_t motion = dock_native_motion_state();
    if ((motion & 1U) != 0) status |= 1 << 3;
    if ((motion & 2U) != 0) status |= 1 << 4;
    if ((motion & 4U) != 0) status |= 1 << 5;
#endif
    if (is_launcher_process()) status |= 1 << 6;
    if (is_hyos_spawner_process()) status |= 1 << 7;
    return status;
}

}  // namespace

bool hyperceiler_home_prestart_disabled() {
    if (native_installation_blocked()) return false;
#ifdef HYPERCEILER_HYOS_BACKEND
    // Do not let a bootstrap JNI value revive an expired/disabled authorization.
    return hyos_control::feature_enabled(hyos_control::kDisablePrestart);
#else
    return g_disable_prestart.load(std::memory_order_relaxed);
#endif
}

void hyperceiler_home_runtime_options(bool high_models, bool disable_prestart,
                                     bool soft_glass, bool dock_enabled, bool hide_report) {
    if (native_installation_blocked()) return;
    g_high_device_level.store(high_models, std::memory_order_relaxed);
    g_disable_prestart.store(disable_prestart, std::memory_order_relaxed);
    g_soft_glass.store(soft_glass, std::memory_order_relaxed);
    g_configured.store(true, std::memory_order_release);
#ifdef HYPERCEILER_DOCK_NATIVE_MOTION
    set_dock_motion_feature_enabled_quiet(dock_enabled);
#else
    (void) dock_enabled;
#endif
#ifdef HYPERCEILER_HYOS_BACKEND
    home_report::set_enabled(hide_report);
#else
    (void) hide_report;
#endif
}

#ifdef HYPERCEILER_HYOS_BACKEND
void hyperceiler_home_after_startup() {
    if (native_installation_blocked()) return;
#ifdef HYPERCEILER_DOCK_NATIVE_MOTION
    if (hyos_control::feature_enabled(hyos_control::kDock))
        start_dock_native_motion(g_hook_function, g_unhook_function);
#endif
}
#endif

extern "C" JNIEXPORT jint JNICALL
Java_com_sevtinge_hyperceiler_libhook_rules_home_other_NativeHomeHooksOS4_nativeConfigure(
    JNIEnv *, jobject, jboolean high_device_level, jboolean disable_prestart,
    jboolean soft_glass) {
    if (native_installation_blocked()) return native_status();
    g_high_device_level.store(high_device_level == JNI_TRUE, std::memory_order_relaxed);
    g_disable_prestart.store(disable_prestart == JNI_TRUE, std::memory_order_relaxed);
    g_soft_glass.store(soft_glass == JNI_TRUE, std::memory_order_relaxed);
    g_configured.store(true, std::memory_order_release);
#ifndef HYPERCEILER_HYOS_BACKEND
#ifdef HYPERCEILER_DOCK_NATIVE_MOTION
    if (is_launcher_process() && g_hook_function != nullptr) {
        start_dock_native_motion(g_hook_function, g_unhook_function);
    }
#endif
    if (is_launcher_process() && g_hook_function != nullptr) {
        home_layout_prepare_for_launcher_child();
        start_home_layout_hooks("configure", g_hook_function, g_unhook_function);
        home_layout_engine::HomeLayoutEnginePrepareForLauncherChild();
        home_layout_engine::StartHomeLayoutEngine();
    }
#endif
    return native_status();
}

extern "C" JNIEXPORT jint JNICALL
Java_com_sevtinge_hyperceiler_libhook_rules_home_other_NativeHomeHooksOS4_nativeFlushLogs(
    JNIEnv *, jobject) {
    nhk::native_log::flush();
    return native_status();
}

extern "C" JNIEXPORT jint JNICALL
Java_com_sevtinge_hyperceiler_libhook_rules_home_other_NativeHomeHooksOS4_nativeStatus(
    JNIEnv *, jobject) {
    return native_status();
}

#ifndef HYPERCEILER_HYOS_BACKEND
extern "C" JNIEXPORT void JNICALL
Java_com_sevtinge_hyperceiler_libhook_rules_home_other_NativeHomeHooksOS4_nativeSetBackGesture(
    JNIEnv *, jobject, jint height, jint width) {
    if (native_installation_blocked() || !is_launcher_process()
            || height < 10 || height > 100 || width < 100 || width > 400) return;
    home_layout_prepare_for_launcher_child();
    publish_home_back_preferences(height, width);
    if (height != 60 || width != 100) {
        start_home_layout_hooks("back-prefs", g_hook_function, g_unhook_function);
    }
}
#endif

// The launcher-native motion chain is started by process name, so the Dock preference has to be
// pushed in explicitly: without this a launcher inside the module's scope keeps its health worker
// (measured at 22% of a core before the A-group fixes) running for a Dock nobody enabled.
extern "C" JNIEXPORT jint JNICALL
Java_com_sevtinge_hyperceiler_libhook_rules_home_other_NativeHomeHooksOS4_nativeSetDockEnabled(
    JNIEnv *, jobject, jboolean enabled) {
    if (native_installation_blocked()) return native_status();
#ifdef HYPERCEILER_DOCK_NATIVE_MOTION
    set_dock_motion_feature_enabled(enabled == JNI_TRUE);
#endif
    return native_status();
}

extern "C" JNIEXPORT jint JNICALL
Java_com_sevtinge_hyperceiler_libhook_rules_home_other_NativeHomeHooksOS4_nativeSetDesktopTitleSize(
    JNIEnv *, jobject, jint sp) {
    if (native_installation_blocked()) return native_status();
    if (is_launcher_process() && sp >= 0 && sp <= 20) {
        home_layout_set_desktop_title_size(sp);
        if (g_hook_function != nullptr) {
            start_home_layout_hooks("title-size", g_hook_function, g_unhook_function);
        }
    }
    return native_status();
}

extern "C" JNIEXPORT jint JNICALL
Java_com_sevtinge_hyperceiler_libhook_rules_home_other_NativeHomeHooksOS4_nativeSetSlideUpSearchEnabled(
    JNIEnv *, jobject, jboolean enabled) {
    if (native_installation_blocked()) return 0;
    home_slideup::set_enabled(enabled == JNI_TRUE);
    if (!home_slideup::enabled()) return 0;
    if (is_launcher_process() && g_hook_function != nullptr) {
        home_slideup::install_now(g_hook_function);
    }
    return home_slideup::enabled() ? 1 : 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_sevtinge_hyperceiler_libhook_rules_home_other_NativeHomeHooksOS4_nativeSetDrawerTitleSize(
    JNIEnv *, jobject, jint sp) {
    if (native_installation_blocked()) return native_status();
    if (is_launcher_process() && sp >= 0 && sp <= 20) {
        home_layout_set_drawer_title_size(sp);
        if (g_hook_function != nullptr) {
            start_home_layout_hooks("drawer-title-size", g_hook_function, g_unhook_function);
        }
    }
    return native_status();
}

extern "C" JNIEXPORT jint JNICALL
Java_com_sevtinge_hyperceiler_libhook_rules_home_other_NativeHomeHooksOS4_nativeSetTitleColor(
    JNIEnv *, jobject, jint argb, jboolean force_white) {
    if (native_installation_blocked()) return native_status();
    if (is_launcher_process()) {
        home_layout_set_title_color(argb, force_white == JNI_TRUE);
        if ((argb != -1 || force_white == JNI_TRUE) && g_hook_function != nullptr) {
            start_home_layout_hooks("title-color", g_hook_function, g_unhook_function);
        }
    }
    return native_status();
}

extern "C" [[gnu::visibility("default")]] [[gnu::used]]
NativeOnModuleLoaded native_init(const NativeApiEntries *entries) {
    if (entries == nullptr || entries->hook_func == nullptr) return nullptr;
    const auto safety = nhk::home_safe_mode::decision();
    if (safety.blocked) {
        nhk::native_log::writef(nhk::native_log::Level::warn, kLogTag,
            "native hooks suppressed by safe mode state=%s",
            nhk::home_safe_mode::state_name(safety.state));
#ifdef HYPERCEILER_HYOS_BACKEND
        // No Java bridge exists in the companion; flush through the existing
        // logcat fallback so this one diagnostic is not lost in the buffer.
        nhk::native_log::flush();
#endif
        return nullptr;
    }
    nhk::android_diagnostics::emit("module.native","Native 模块入口","NATIVE_INLINE","PROCESS_STARTED","MODULE_ENTRY","NATIVE_ENTRY","entry","native_init executed; Java injection and feature effect are separate evidence");
    // A specialized Rust child retains /proc/self/exe=hyos_spawner. Distinguish
    // its launcher identity from the parent before selecting startup behavior.
    const bool spawner = is_hyos_spawner_process() && !is_launcher_process();
    __android_log_print(ANDROID_LOG_INFO, kLogTag,
        "native v34 hook API version=%u unhook=%d hyosSpawner=%d launcher=%d",
        entries->version, entries->unhook_func != nullptr, spawner, is_launcher_process());
    g_hook_function = entries->hook_func;
    g_unhook_function = entries->unhook_func;
    // Install before libapp_launcher/libapp run their static initialization and cache the
    // properties. The load callback remains as a retry path for unusual linker ordering.
    if (spawner || is_launcher_process()) install_property_hook();
#ifndef HYPERCEILER_HYOS_BACKEND
    if (is_launcher_process()) resolve_home_layout_targets();
    if (is_launcher_process()) {
        home_layout_prepare_for_launcher_child();
        hc_native_context_prime();hc_native_window_observer_prime();
        hc_recent_cards_prime();
        start_home_layout_hooks("native-init", g_hook_function, g_unhook_function);
    }
    if (is_launcher_process()) {
        home_layout_engine::HomeLayoutEnginePrepareForLauncherChild();
        home_layout_engine::StartHomeLayoutEngine();
    }
    // Direct injection into an already-specialized launcher needs the same
    // rename observer; otherwise identity caching stays disabled forever and
    // every property query reads /proc/self/cmdline on the caller's thread.
    if (spawner || is_launcher_process()) install_process_name_hook();
#ifdef HYPERCEILER_DOCK_NATIVE_MOTION
    // In the normal path the spawner does not contain libapp.so. Starting here
    // would spend the entire retry budget before a launcher child is forked.
    if (is_launcher_process()) start_dock_native_motion(g_hook_function, g_unhook_function);
#endif
#endif
    // Retaining the callback is harmless in unrelated scoped processes and is
    // required when HYOS specializes a process after native_init returned.
    return on_library_loaded;
}

extern "C" [[gnu::visibility("default")]] [[gnu::used]]
jint JNI_OnLoad(JavaVM *vm, void *) {
    JNIEnv *env = nullptr;
    if (vm != nullptr && vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) == JNI_OK)
        nhk::native_log::attach_java_bridge(vm, env);
    return JNI_VERSION_1_6;
}
