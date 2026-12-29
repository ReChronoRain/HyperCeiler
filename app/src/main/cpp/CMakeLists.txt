cmake_minimum_required(VERSION 3.22.1)
project(HyperCeilerNative LANGUAGES CXX)

# Layout: nativehook/ holds the target-agnostic hook infrastructure; targets/
# holds the per-feature entry points and resolvers that bind it to one host.
# The root include dir keeps `nativehook/...` includes valid from any target.
# The library name is the LSPosed native-hook contract: it must match the
# `libHyperCeilerNative.so` entry of META-INF/xposed/native_init.list and the
# `System.loadLibrary` name in NativeHomeHooksOS4.
add_library(HyperCeilerNative SHARED
    nativehook/native_log.cpp
    nativehook/safe_mode.cpp
    targets/home/hyperceiler_home.cpp)

option(HYPERCEILER_HYOS_BACKEND "Build the separate Zygisk Next native-only companion" OFF)
if(HYPERCEILER_HYOS_BACKEND)
    if(NOT HYPERCEILER_ZYGISK_NEXT_API_DIR)
        set(HYPERCEILER_ZYGISK_NEXT_API_DIR "${CMAKE_CURRENT_SOURCE_DIR}/nativehook")
    endif()
    set_target_properties(HyperCeilerNative PROPERTIES OUTPUT_NAME HyperCeilerHyos)
    if(NOT EXISTS "${HYPERCEILER_ZYGISK_NEXT_API_DIR}/zygisk_next_api.h")
        message(FATAL_ERROR "Supply the pinned Zygisk Next API 4 SDK header directory")
    endif()
    target_sources(HyperCeilerNative PRIVATE targets/hyos/hyos_entry.cpp targets/hyos/hyos_control.cpp
        targets/hyos/hyos_app_entry_arm64.S
        targets/hyos/hyos_report_runtime.cpp
        targets/weather/weather_runtime.cpp
        targets/weather/weather_material_runtime.cpp
        targets/weather/weather_card_runtime.cpp
        targets/weather/weather_card_lifetime.cpp
        targets/weather/weather_card_arm64.S
        targets/home/home_startup.cpp targets/home/home_startup_arm64.S
        targets/home/recents_runtime.cpp targets/home/recents_gateway_arm64.S
        targets/home/home_report_hooks.cpp targets/home/home_report_dart_arm64.S)
    target_include_directories(HyperCeilerNative PRIVATE ${HYPERCEILER_ZYGISK_NEXT_API_DIR})
    target_compile_definitions(HyperCeilerNative PRIVATE HYPERCEILER_HYOS_BACKEND=1)
endif()

# The Dart-side trampolines are hand-written: they follow the Dart AOT register
# rules (x15 stack, x16/x17 scratch) rather than AAPCS, so the layout feature needs
# its own assembly sources independent of the dock option below.
enable_language(ASM)

target_sources(HyperCeilerNative PRIVATE targets/home/home_layout_targets.cpp)
target_sources(HyperCeilerNative PRIVATE targets/home/home_layout_config.cpp
    targets/home/home_local_config_channel.cpp
    targets/home/home_layout_hooks.cpp
    targets/home/home_gestures_os4.cpp
    targets/home/home_recents_haptic_runtime.cpp
    targets/home/home_native_vibrator.cpp
    targets/home/home_recent_cards_runtime.cpp
    targets/home/home_native_context.cpp
    targets/home/home_native_provider.cpp
    targets/home/home_native_input_probe.cpp
    targets/home/home_native_input_receive.cpp
    targets/home/home_native_provider_endpoint.cpp
    targets/home/home_native_extra_snapshot.cpp
    targets/home/home_native_glass_probe.cpp
    targets/home/home_native_unlock_transition.cpp
        targets/home/home_native_window_observer.cpp
    targets/home/home_native_keyguard.cpp
    targets/home/home_native_glass_client.cpp
    targets/home/home_native_glass_runtime.cpp
    targets/home/home_native_glass_motion.cpp
    targets/home/home_layout_dart_arm64.S
    targets/home/home_back_gesture_arm64.S)

# The first workspace layout needs both executable discovery and the
# runtime mapping checks. Optimize both cold paths and retain debug symbols.
if(NOT HYPERCEILER_HYOS_BACKEND)
    set_property(SOURCE targets/home/home_layout_hooks.cpp targets/home/dock_native_hooks.cpp APPEND PROPERTY
        COMPILE_OPTIONS "$<$<CONFIG:Debug>:-O2>")
endif()

# Launcher tweaks: the sign- and symbol-table-driven plan/apply path for the grid,
# icon-size and recents-clear features. Its files are third-party (Apache-2.0) and keep
# their own headers; the resolver locates every site from the image's own symbol table or
# from a signature that must match exactly once, so nothing here carries a fixed address.
enable_language(C)
set(HYPERCEILER_TWEAKS_DIR ${CMAKE_CURRENT_SOURCE_DIR}/targets/home/tweaks)
target_sources(HyperCeilerNative PRIVATE
    ${HYPERCEILER_TWEAKS_DIR}/entry.cpp
    ${HYPERCEILER_TWEAKS_DIR}/blob.cpp
    ${HYPERCEILER_TWEAKS_DIR}/image.cpp
    ${HYPERCEILER_TWEAKS_DIR}/scanner.cpp
    ${HYPERCEILER_TWEAKS_DIR}/symtab.cpp
    ${HYPERCEILER_TWEAKS_DIR}/ht_plan.cpp
    ${HYPERCEILER_TWEAKS_DIR}/htcache.cpp
    ${HYPERCEILER_TWEAKS_DIR}/xz/xz_crc32.c
    ${HYPERCEILER_TWEAKS_DIR}/xz/xz_crc64.c
    ${HYPERCEILER_TWEAKS_DIR}/xz/xz_dec_lzma2.c
    ${HYPERCEILER_TWEAKS_DIR}/xz/xz_dec_stream.c)
# Third-party sources are held to the project's warning level only as far as they compile:
# their style is not this repository's to fix, and -Werror would otherwise block the build.
#
# But -Wno-everything also silences diagnostics that are on by default and that no group the project
# re-enables brings back - notably -Wnon-pod-varargs. That one is not style: it is what catches a
# std::string (any non-trivial object) reaching a %s conversion, which is undefined behaviour at
# runtime. Its absence is exactly how a std::string passed to snprintf in entry.cpp reached a device
# and trapped the launcher (SIGTRAP/BRKPT at entry.cpp:721, four deaths in three seconds, and the
# desktop then entered its own safe mode). Re-enable that class by name so this exemption stays about
# third-party style and never about correctness.
file(GLOB HYPERCEILER_TWEAKS_SOURCES
    ${HYPERCEILER_TWEAKS_DIR}/*.cpp ${HYPERCEILER_TWEAKS_DIR}/xz/*.c)
set_source_files_properties(${HYPERCEILER_TWEAKS_SOURCES} PROPERTIES
    COMPILE_OPTIONS "-Wno-everything;-Wnon-pod-varargs;-Wformat;-Werror=format-security")

# Both desktop inventories validate every mapping before the first layout.
# Append after the third-party warning list so its options remain in force.
if(NOT HYPERCEILER_HYOS_BACKEND)
    set_property(SOURCE ${HYPERCEILER_TWEAKS_DIR}/image.cpp APPEND PROPERTY
        COMPILE_OPTIONS "$<$<CONFIG:Debug>:-O2>")
endif()

option(HYPERCEILER_DOCK_NATIVE_MOTION "Dynamically resolve OS4 native recents animation" ON)
if(HYPERCEILER_DOCK_NATIVE_MOTION)
    target_sources(HyperCeilerNative PRIVATE
        targets/home/dock_native_hooks.cpp
        targets/home/home_recent_statusbar.cpp
        targets/home/dock_native_motion.cpp
        targets/home/dock_native_motion_arm64.S)
    target_compile_definitions(HyperCeilerNative PRIVATE HYPERCEILER_DOCK_NATIVE_MOTION=1)
endif()

target_include_directories(HyperCeilerNative PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})

target_compile_features(HyperCeilerNative PRIVATE cxx_std_20)
target_compile_options(HyperCeilerNative PRIVATE
    -Wall
    -Wextra
    -Werror
    -fvisibility=hidden
)

target_link_libraries(HyperCeilerNative PRIVATE android binder_ndk log)

# SystemUI's isolated palette backend has no Home/Hyos initialization contract.
# It is loaded on demand by AmbientNativeColorOS4 and is absent from the companion.
if(NOT HYPERCEILER_HYOS_BACKEND)
    add_library(HyperCeilerAmbientOS4 SHARED targets/systemui/ambient_color_os4.cpp)
    target_compile_features(HyperCeilerAmbientOS4 PRIVATE cxx_std_20)
    target_compile_options(HyperCeilerAmbientOS4 PRIVATE -Wall -Wextra -Werror -fvisibility=hidden)
    target_link_libraries(HyperCeilerAmbientOS4 PRIVATE dl log)

    # 仅压缩应用内的两份调试库。保留汇编、独立后端和发布版的参数，单独指定的热点优化仍优先。
    if(ANDROID AND ANDROID_ABI STREQUAL "arm64-v8a" AND ANDROID_NATIVE_API_LEVEL GREATER_EQUAL 35)
        foreach(target IN ITEMS HyperCeilerNative HyperCeilerAmbientOS4)
            target_compile_options(${target} PRIVATE "$<$<AND:$<CONFIG:Debug>,$<COMPILE_LANGUAGE:CXX>>:-Os>")
            target_link_options(${target} PRIVATE "$<$<CONFIG:Debug>:-Wl,--pack-dyn-relocs=android+relr>")
        endforeach()
    endif()
endif()
