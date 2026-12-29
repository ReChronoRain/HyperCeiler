#include "nativehook/android_diagnostics.h"
extern "C" void hc_home_diagnostic_sample();
#include "home_icon_render.h"
#include "home_layout_inventory.h"
#include "home_widget_scale.h"
#include "home_runtime_layout_contracts.h"
#include "home_icon_feature_resolver.h"
#include "home_folder_feature_resolver.h"
#include "home_medium_folder_scale.h"
#include "home_folder_closed_size.h"
#include "home_folder_title_center.h"
#include "home_folder_preview_return.h"
#include "home_folder_preview_return_state.h"
#include "home_animation_feature_resolver.h"
#include "home_widget_feature_resolver.h"
#include "home_desktop_title_feature.h"
#include "home_title_feature_resolver.h"
#include "home_custom_title_feature.h"
#include "home_grid_feature_resolver.h"
#include "home_dock_position_feature.h"
#include "home_infinite_scroll.h"
#include "home_binding_retry.h"
#include "home_first_render.h"
#include "home_first_render_cost.h"
#include <cinttypes>
#include "home_scalar_feature_resolver.h"
#include "home_columns_feature_resolver.h"
#include "home_indicator_feature_resolver.h"
#include "home_widget_move_feature_resolver.h"
#include "home_recent_render.h"
#include "home_recent_cards_runtime.h"
#include "home_native_context.h"
#include "home_native_provider.h"
#include "home_local_config_channel.h"
#include "home_prestart_feature_resolver.h"
#include "home_prestart_policy.h"
#include "home_drawer_feature_resolver.h"
#include "home_drawer_render.h"
#include "native_home_entry.h"
/* SPDX-License-Identifier: AGPL-3.0-or-later */
#include "home_layout_config.h"
#include "home_back_gesture.h"
#include "home_back_region_hooks.h"
#ifdef HYPERCEILER_HYOS_BACKEND
#include "targets/hyos/hyos_control.h"
#include "home_startup.h"
#endif
#include "home_gestures_os4.h"
#include "home_workspace_gesture.h"
#include "home_workspace_swipe.h"
#include "home_title_render.h"
#include "home_report_feature_resolver.h"
#include "home_report_render.h"
#include "home_shortcut_management.h"
#include "home_shortcut_menu.h"
#include "home_shortcut_actions.h"
#include "home_recents_haptic_runtime.h"
#include "home_layout_knobs.h"
#include "home_workspace_geometry.h"
#include "home_grid_autofit.h"
#include "home_folder_geometry.h"
#include "home_folder_app_return.h"
#include "home_big_folder_size.h"
#include "home_folder_close_preview.h"
#include "home_drop_geometry.h"
#include "home_indicator_pair.h"
#include "home_hotseat_capacity.h"
#include "home_hotseat_capacity_feature.h"
#include "home_hotseat_capacity_lifetime.h"
#include "home_hotseat_margin.h"
#include "home_dock_edit.h"
#include "home_folder_title.h"
#include "home_widget_move.h"
#include "home_gadget_bridge.h"
#include "home_layout_elf_targets.h"
#include "home_native_columns.h"
#include "nativehook/hook_bank.h"
#include "nativehook/page_guard.h"
#include "nativehook/code_patch_io.h"
#include "nativehook/memory_io.h"
#include "nativehook/source_word_io.h"
#include "nativehook/source_word_patch.h"
#include "nativehook/native_image.h"
#include "nativehook/safe_mode.h"

#include <android/log.h>
#include <pthread.h>
#include <sys/stat.h>
#include <sys/sysmacros.h>
#include <sys/system_properties.h>

// Launcher tweaks (targets/home/tweaks). The planner locates every site from the image's own
// symbol table, so these are values only - no addresses cross this boundary.
#include "targets/home/tweaks/blob.h"
#include "targets/home/tweaks/image.h"
namespace home_layout_engine {
void PushLayoutConfig(const Config &config);
bool PrimeLayoutConfig(const Config &config);
bool HomeLayoutEngineFindSymbol(const char *name, uint32_t *outVa, uint32_t *outSize);
bool HomeLayoutEngineSymbolSpan(uint32_t va, uint32_t *outSpan);
bool HomeLayoutEngineTargetImage(char *path, size_t cap);
bool InLoaderCallback();
void SetInLoaderCallback(bool value);
}

/*
 * Panel-interactive gate for the maintenance worker, owned by the dock motion
 * transport (dock_native_motion.cpp) because that is the only component here that
 * already talks to system_server - and system_server is where PowerManagerService
 * lives, while every native carrier of the panel state on this ROM is root-only.
 *
 * Declared here rather than pulled from a header because the transport is compiled
 * in only with the dock feature: with it off there is nothing to ask, and the gate
 * degrades to "always interactive" (see layout_panel_refresh_and_check) so this
 * file still builds and the worker keeps its unconditional cadence.
 */
#if defined(HYPERCEILER_DOCK_NATIVE_MOTION)
bool refresh_dock_screen_state();
bool dock_motion_screen_active();
// The dock translation unit owns the madvise guard used by every launcher
// code patch. It checks readiness and registers the range atomically.
bool home_madvise_prepare_first_render(bool worker);
bool home_madvise_protect_range(uintptr_t address, size_t bytes, bool first_render);
#endif

#include <algorithm>
#include <array>
#include <atomic>
#include <cerrno>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <cstdlib>
#include <chrono>
#include <condition_variable>
#include <fstream>
#include <exception>
#include <optional>
#include <memory>
#include <mutex>
#include <span>
#include <string>
#include <string_view>
#include <time.h>
#include <unistd.h>
#include <vector>

void prime_home_layout_first_render_locked(bool worker = false);

/*
 * The launcher's geometry values live in shared configuration objects, and Dart AOT inlines a getter
 * as small as `ldur d0, [x0, #imm]` at almost every call site - so the standalone accessor function is
 * called rarely or never, and hooking it changes nothing. Measured on device: with all eight geometry
 * accessors hooked, `GridController.currentConfig` (a static getter too large to inline) counted 601
 * calls while every geometry accessor counted zero.
 *
 * What every consumer - inlined or not - does read is the object `currentConfig` returns. So the
 * module installs two capture trampolines, takes the pointers to those shared objects, decodes each
 * knob's field path out of the launcher's own accessor code, and rewrites the fields in place.
 * Symbols locate candidate owners; instruction/data-flow contracts establish the live fields,
 * frame roles and consumers. Unknown or ambiguous shapes decline the affected feature. These
 * contracts still require the verified ARM64/Dart ABI; symbol presence alone proves no OTA safety.
 */
extern "C" {
void* hc_drawer_originals[2]{};
void hc_drawer_0_entry();void hc_drawer_1_entry();
void hc_drawer_body(home_layout::recent_render::Registers*,unsigned);
void* hc_prestart_original=nullptr;
void hc_prestart_0_entry();
void hc_report_0_entry();
void* hc_report_original=nullptr;
void hc_shortcuts_0_entry();
void* hc_shortcuts_original=nullptr;
void hc_shortcutmenu_0_entry();
void* hc_shortcutmenu_original = nullptr;
void hc_shareapk_0_entry();
void* hc_shareapk_original = nullptr;
void hc_shareapkclick_0_entry();
void* hc_shareapkclick_original = nullptr;
void hc_freeformshortcut_0_entry();
void* hc_freeformshortcut_original = nullptr;
void hc_freeformshortcutclick_0_entry();
void* hc_freeformshortcutclick_original = nullptr;
void* hc_recentshaptic_originals[7]{};
void hc_recentshaptic_0_entry();void hc_recentshaptic_1_entry();void hc_recentshaptic_2_entry();
void hc_recentshaptic_3_entry();void hc_recentshaptic_4_entry();void hc_recentshaptic_5_entry();void hc_recentshaptic_6_entry();
void hc_prestart_body(home_layout::recent_render::Registers*,unsigned);
void* hc_recent_originals[64]{};
extern void* hc_recent_entries[64];
void hc_recent_body(home_layout::recent_render::Registers*, unsigned);
void hc_dock_title_model_0_entry();void hc_dock_title_model_1_entry();
int32_t hc_dock_title_model_fields[2][8]{};
uintptr_t hc_dock_title_model_continue[2]{};
void* hc_dock_title_model_original[2]{};
uint32_t hc_dock_title_model_enabled=0;
uint64_t hc_dock_title_model_hits[2]{},hc_dock_title_model_hotseat_hits[2]{};

void hc_native_columns_entry();
void *hc_native_columns_original = nullptr;
uint32_t hc_native_columns_request = 0;
void hc_dock_edit_entry();
#if defined(HYPERCEILER_DOCK_NATIVE_MOTION)
extern std::atomic<uint64_t> dock_edit_packed;
#endif
void *hc_dock_edit_original = nullptr;
uint32_t hc_dock_edit_controller_field = 0, hc_dock_edit_value_field = 0;
void hc_folder_preview_0_entry(); void hc_folder_preview_1_entry(); void hc_folder_preview_2_entry();
void hc_folder_preview_3_entry(); void hc_folder_preview_4_entry(); void hc_folder_preview_5_entry(); void hc_folder_preview_6_entry();
void *hc_folder_preview_original[7]{};
uint32_t hc_folder_preview_enabled = 0;
void hc_folder_preview_body(uintptr_t saved, uintptr_t frame, unsigned kind, uintptr_t heap);
void hc_folder_probe_0_entry();
void *hc_folder_probe_original[1]{};
uint32_t hc_folder_probe_enabled = 0;
void hc_folder_probe_body(uintptr_t saved, uintptr_t frame, unsigned kind, uintptr_t heap);
void hc_grid_autofit_0_entry(); void hc_grid_autofit_1_entry();
void *hc_grid_autofit_original[2]{};
uintptr_t hc_grid_autofit_resume[2]{};
uint32_t hc_grid_autofit_ready = 0, hc_grid_autofit_requested = 0;
int hc_grid_autofit_body(uintptr_t saved, uintptr_t frame, unsigned kind);
void hc_folder_layout_0_entry(); void hc_folder_layout_1_entry();
void hc_folder_layout_2_entry(); void hc_folder_layout_3_entry();
void hc_folder_layout_4_entry(); void hc_folder_layout_5_entry();
void hc_folder_layout_6_entry();
void hc_folder_layout_7_entry();
void *hc_folder_layout_original[8]{};
uint32_t hc_folder_layout_ready = 0;
uint64_t hc_folder_layout_requested = 0;
void hc_folder_layout_body(uintptr_t saved, uintptr_t pool, unsigned kind, uintptr_t heap);

void hc_gadget_select_entry();
void hc_gadget_return_entry();
void hc_gadget_span_entry();
void *hc_gadget_original[3]{};
uintptr_t hc_gadget_put_int = 0, hc_gadget_common = 0;
uintptr_t hc_gadget_select_continue = 0, hc_gadget_return_continue = 0;
uintptr_t hc_gadget_span_continue = 0, hc_gadget_span_reject = 0;
uintptr_t hc_gadget_original_reject=0;
uint32_t hc_gadget_bridge_enabled = 0;
int64_t hc_gadget_model_slot=0,hc_gadget_bundle_slot=0,hc_gadget_handler_slot=0,hc_gadget_receiver_slot=0;
uint64_t hc_gadget_cid=0,hc_gadget_model_field=0,hc_gadget_widget_pool=0,hc_gadget_select_cid=0,hc_gadget_select_value=0,hc_gadget_marker_field=0;
int64_t hc_gadget_handler_field=0,hc_gadget_width_field=0,hc_gadget_height_field=0;
/*
 * One control block per knob, for the hook strategy: the trampoline calls the original layout
 * aggregator and adds this delta to its double result. `hits` is bumped by the trampoline, which is
 * how "this aggregator never runs" is told apart from "it runs and the delta does nothing".
 */
#define HC_DECLARE_KNOB(name, column, label, dflt, lo, hi) \
    uint8_t hc_layout_dart_##name##_enabled = 0; \
    uint64_t hc_layout_dart_##name##_delta = 0; \
    uint64_t hc_layout_dart_##name##_hits = 0; \
    uint64_t hc_layout_dart_##name##_last = 0; \
    uint64_t hc_layout_dart_##name##_caller = 0; \
    void *hc_layout_dart_##name##_original = nullptr; \
    void hc_layout_dart_##name##_entry();
HC_LAYOUT_KNOBS(HC_DECLARE_KNOB)
#undef HC_DECLARE_KNOB
// Immutable executable addresses, published before the getter gate is armed.
uintptr_t hc_hotseat_margin_callers[32]{};
uint32_t hc_hotseat_margin_caller_count=0;
uint64_t hc_hotseat_margin_applied=0,hc_hotseat_margin_shared=0;
uintptr_t hc_hotseat_total_caller=0;
uint64_t hc_hotseat_total_hits=0;
/* Objects captured by the trampolines, and the heap base a compressed pointer is relative to. */
uint64_t hc_layout_config_object = 0;
uint64_t hc_layout_dock_object = 0;
uint64_t hc_layout_heap_base = 0;
uint64_t hc_layout_config_capture_hits = 0;
uint64_t hc_layout_dock_capture_hits = 0;
void *hc_layout_config_capture_original = nullptr;
void *hc_layout_dock_capture_original = nullptr;
void hc_layout_config_capture_entry();
void hc_layout_dock_capture_entry();
void hc_layout_passthrough_entry();
void *hc_layout_passthrough_original = nullptr;
void hc_title_color_entry();
void *hc_title_color_original = nullptr;
uintptr_t hc_title_color_continue = 0;
uint32_t hc_title_color_enabled = 0;
uint64_t hc_title_color_clone(uint64_t color, uint64_t thread);
void hc_folder_title_color_entry();
void hc_folder_title_scale_entry();
void hc_folder_title_scale4_entry();
void *hc_folder_title_color_original=nullptr,*hc_folder_title_scale_original=nullptr;
uintptr_t hc_folder_title_color_continue=0,hc_folder_title_scale_continue=0;
int64_t hc_folder_title_color_frame=0,hc_folder_title_font_frame=0;
uint64_t hc_folder_title_color_thread=0,hc_folder_title_color_static=0;
uint64_t hc_folder_title_nursery=0,hc_folder_title_allocation=0;
// Atomic bits are loaded directly by the no-call Dart replay bank.
uint64_t hc_folder_title_scale_bits=0x3ff0000000000000ULL;
uint64_t hc_icon_scale_bits=0x3ff0000000000000ULL;
uint64_t hc_small_folder_scale_bits=0x3ff0000000000000ULL;
uint64_t hc_big_folder_scale_bits=0x3ff0000000000000ULL;
uint64_t hc_medium_folder_scale_bits[2]={0x3ff0000000000000ULL,0x3ff0000000000000ULL};
void hc_folder_closed_size_entry();
void *hc_folder_closed_size_original=nullptr;
home_layout::features::FolderClosedSize hc_folder_closed_shape;
void hc_medium_folder_begin_entry();void hc_medium_folder_capture_entry();void hc_medium_folder_geometry_entry();
void* hc_medium_folder_originals[2]{};
uint32_t hc_medium_folder_ready=0;
uint64_t hc_medium_folder_hits[2]{},hc_medium_folder_applied[2]{};
uint64_t hc_widget_scale_bits=0x3ff0000000000000ULL;
void hc_folder_anim_scale0_entry();void hc_folder_anim_scale1_entry();void hc_folder_anim_scale2_entry();
void hc_folder_anim_scale3_entry();void hc_folder_anim_scale4_entry();
void *hc_folder_anim_scale0_original=nullptr,*hc_folder_anim_scale1_original=nullptr,*hc_folder_anim_scale2_original=nullptr;
void *hc_folder_anim_scale3_original=nullptr,*hc_folder_anim_scale4_original=nullptr;
uint64_t hc_folder_anim_scale_hits=0;
uint32_t hc_folder_anim_scale_enabled=0;
void hc_folder_return_width_entry();void hc_folder_return_height_entry();
void *hc_folder_return_width_original=nullptr,*hc_folder_return_height_original=nullptr;
uint64_t hc_folder_return_scale_hits=0;
uint32_t hc_folder_return_scale_enabled=0;
void hc_infinite_0_entry();void hc_infinite_1_entry();void hc_infinite_2_entry();
void* hc_infinite_originals[3]{};
uint8_t hc_infinite_enabled=0;
uintptr_t hc_infinite_spring_callers[2][8]{};
void hc_dock_position0_entry();void hc_dock_position1_entry();
void* hc_dock_position_originals[2]{};
uint32_t hc_dock_position_enabled=0;
void hc_layout_dock_position(uintptr_t frame,void* saved,unsigned arm);
void hc_folder_preview_capture_entry();void hc_folder_preview_width_entry();void hc_folder_preview_height_entry();
void* hc_folder_preview_originals[3]{};
uintptr_t hc_folder_preview_caller=0,hc_folder_preview_width_resume=0,hc_folder_preview_height_resume=0;
int64_t hc_folder_preview_width_field=0,hc_folder_preview_height_field=0,hc_folder_preview_boxed_field=0;
int64_t hc_folder_preview_x_frame=0,hc_folder_preview_y_frame=0;
int64_t hc_folder_preview_right_frame=0,hc_folder_preview_bottom_frame=0;
uint32_t hc_folder_preview_return_enabled=0;
uint64_t hc_folder_preview_return_hits=0;
void hc_folder_preview_capture(uintptr_t frame,uint64_t width,uint64_t height);
home_layout::FolderPreviewReturnValue hc_folder_preview_take(uintptr_t frame,uint64_t height);
void hc_widget_scale_entry();
void *hc_widget_scale_originals[64]{};
uint32_t hc_widget_scale_enabled=0;
uint64_t hc_widget_scale_hits=0,hc_widget_scale_applied=0;
uint64_t hc_widget_scale_applied_bits=0;
uintptr_t hc_widget_dispatch_entry=0;
int64_t hc_widget_parent_frame=0,hc_widget_child_field=0,hc_widget_closure_entry_field=0;
using WidgetBuildResult=home_layout::WidgetBuildResult;
WidgetBuildResult hc_widget_scale_build(uint64_t closure,uint64_t frame,uint64_t caller,
    uint64_t thread,uint64_t pool,uint64_t null_value);
void hc_icon_width_entry();void hc_icon_height_entry();
void *hc_icon_width_original=nullptr,*hc_icon_height_original=nullptr;
uint32_t hc_icon_render_enabled=0;
void hc_desktop_icon_width_entry();void hc_desktop_icon_height_entry();
void *hc_desktop_icon_width_original=nullptr,*hc_desktop_icon_height_original=nullptr;
uint64_t hc_desktop_icon_width_hits=0,hc_desktop_icon_height_hits=0;
void hc_dock_icon_width_entry();void hc_dock_icon_height_entry();
void *hc_dock_icon_width_original=nullptr,*hc_dock_icon_height_original=nullptr;
uint64_t hc_dock_icon_width_hits=0,hc_dock_icon_height_hits=0;
uint64_t hc_icon_width_hits=0,hc_icon_height_hits=0;
uint32_t hc_progress_icon_enabled=0;
void hc_progress_icon_width_entry();void hc_progress_icon_height_entry();
void hc_progress_dock_width_entry();void hc_progress_dock_height_entry();
void *hc_progress_icon_width_original=nullptr,*hc_progress_icon_height_original=nullptr;
void *hc_progress_dock_width_original=nullptr,*hc_progress_dock_height_original=nullptr;
uint64_t hc_progress_icon_width_hits=0,hc_progress_icon_height_hits=0;
uint64_t hc_progress_dock_width_hits=0,hc_progress_dock_height_hits=0;
void hc_folder_icon_scale_entry();
void *hc_folder_icon_scale_original=nullptr;
uint32_t hc_folder_icon_scale_enabled=0;
uintptr_t hc_folder_icon_scale_caller=0;
int64_t hc_folder_icon_scale_fields[4]{};
uintptr_t hc_folder_icon_scale_big_caller=0;
int64_t hc_folder_icon_scale_big_fields[13]{};


int64_t hc_title_color_frame=0;uint64_t hc_title_color_thread=0,hc_title_color_static=0;

int64_t hc_drawer_font_widget=0,hc_drawer_font_frame=0,hc_drawer_font_field=0;
int64_t hc_drawer_height_widget=0,hc_drawer_height_frame=0,hc_drawer_height_field=0;
int64_t hc_desktop_font_field=0,hc_desktop_widget_frame=0,hc_desktop_font_frame=0,hc_desktop_config_field=0,hc_desktop_config_flag=0;
int64_t hc_desktop_height_text_field=0,hc_desktop_height_field=0,hc_desktop_height_frame=0;
uint64_t hc_title_empty_pool=0,hc_indicator_empty_pool=0;
int64_t hc_indicator_slide_widget_frame=0,hc_indicator_slide_state_frame=0,hc_indicator_slide_type_field=0;
void hc_drawer_title_entry();
double hc_drawer_title_baseline = 12.0;
void hc_drawer_title_height_entry();
void *hc_drawer_title_height_original = nullptr;
uintptr_t hc_drawer_title_height_continue = 0;
void *hc_drawer_title_original = nullptr;
uintptr_t hc_drawer_title_caller = 0;
uintptr_t hc_drawer_title_continue = 0;
uint32_t hc_drawer_title_sp = 12;
uint32_t hc_drawer_title_override = 0;
void hc_desktop_title_entry();
void *hc_desktop_title_original = nullptr;
uintptr_t hc_desktop_title_continue = 0;
uint32_t hc_desktop_title_sp = 12;
double hc_shared_drawer_title_baseline = 12.0;
double hc_desktop_title_baseline = 12.0; // Native scalar only, written by the Dart UI builder.
void hc_desktop_title_height_entry();
void hc_desktop_title_saved_height_entry();
int64_t hc_desktop_style_frame=0;
void *hc_desktop_title_height_original = nullptr;
uintptr_t hc_desktop_title_height_continue = 0;
uint32_t hc_title_hide_new_install = 0;
uint32_t hc_title_custom_enabled = 0;
void hc_customtitle_0_entry();void hc_customtitle_1_entry();
void* hc_customtitle_originals[2]{};
uint64_t hc_title_custom_label(uint64_t original, uint64_t model, uint64_t heap,
    uint64_t thread, uint64_t dispatch, uint64_t null_object, uint32_t site);
void hc_title_prefix_entry();
void *hc_title_prefix_original = nullptr;
void hc_title_folder_new_entry();
void *hc_title_folder_new_original = nullptr;
uintptr_t hc_title_folder_new_caller = 0;
void hc_title_light_entry();
void *hc_title_light_original = nullptr;
uint32_t hc_title_is_new_asset(uint64_t text);
void hc_layout_capsule_entry();
void hc_layout_indicator_policy_entry();
void hc_layout_indicator_edit_result_entry();
void hc_layout_indicator_slide_only_entry();
uintptr_t hc_layout_indicator_idle_caller = 0;
uint32_t hc_layout_indicator_mode = 0;
uint32_t hc_layout_indicator_builder_owned = 0;
uintptr_t hc_layout_indicator_edit_call = 0;
uintptr_t hc_layout_indicator_build_empty = 0;
uintptr_t hc_layout_indicator_build_dots = 0;
void hc_layout_indicator_position(uintptr_t frame, uint64_t heap, uint64_t edge,
    uint64_t dart_null);
void hc_layout_folder_0_entry();
void hc_layout_folder_1_entry();
void hc_layout_folder_2_entry();
void hc_layout_folder_3_entry();
void hc_layout_folder_4_entry();
void hc_big_folder_size_0_entry();
void hc_big_folder_size_1_entry();
void hc_big_folder_size_2_entry();
void hc_big_folder_size_3_entry();
void hc_big_folder_size_4_entry();
void hc_big_folder_size_5_entry();
void hc_big_folder_size_6_entry();
uintptr_t hc_big_folder_size_resume[7]{};
void* hc_big_folder_size_original[7]{};
uint32_t hc_big_folder_size_enabled = 0;
void hc_big_folder_size_body(uintptr_t frame,uint64_t heap,uintptr_t saved,unsigned kind,uintptr_t thread,uintptr_t null);
uintptr_t hc_layout_folder_resume[5]{};
uint64_t hc_layout_folder_hits[5]{};
void *hc_layout_folder_original[5]{};
uint8_t hc_layout_dock_horizontal_enabled = 0;
uint32_t hc_layout_folder_enabled = 0;
void hc_layout_folder_body(uintptr_t frame, uint64_t heap, uintptr_t saved, unsigned kind, uintptr_t thread);
void hc_layout_drop_0_entry();
void hc_layout_drop_1_entry();
uintptr_t hc_layout_drop_resume[2]{};
uint64_t hc_layout_drop_hits[2]{};
void *hc_layout_drop_original[2]{};
uint32_t hc_layout_drop_enabled = 0;
void hc_layout_drop_body(uintptr_t frame, uint64_t heap, uintptr_t saved, unsigned kind);
void hc_layout_workspace_entry();
void hc_layout_workspace_occupied_entry();
void hc_layout_hotseat_horizontal_entry();
void hc_layout_container_probe_entry();
/* Independent second gate inside the original page-indicator builder. */
uint64_t hc_layout_dart_IndicatorDot_hits = 0;
void *hc_layout_dart_IndicatorDot_original = nullptr;
/* Slot bookkeeping for the companion, filled once by `bind_indicator_dot_target` and consumed by
 * `arm_hooks`. Kept beside the trampoline globals because the four fields always move together; the
 * `Words` payload is declared below, next to the other slot payloads, because it needs that type. */
uint32_t g_indicator_edge_cid = 0;
uintptr_t hc_layout_dart_IndicatorDot_address = 0;
uint32_t hc_layout_dart_IndicatorDot_getter = 0;
uint32_t hc_layout_dart_IndicatorDot_size = 0;
nhk::CodeSource hc_layout_dart_IndicatorDot_source{};
bool hc_layout_dart_IndicatorDot_armed = false;
void hc_layout_workspace_layout(uintptr_t frame, uint64_t heap, int occupied);
void hc_layout_probe_container(uint64_t widget, uint64_t heap, uint64_t dart_null);
/* Probe readings, written by the passthrough stub itself. */
uint64_t hc_layout_probe_caller = 0;
uint64_t hc_layout_probe_value = 0;
uint32_t hc_layout_probe_hits = 0;
uint8_t hc_layout_animation_ratio_enabled = 0;
uint64_t hc_layout_animation_ratio_bits = 0;
uint64_t hc_layout_animation_ratio_hits = 0;
uint64_t hc_layout_animation_ratio_original_bits = 0;
void *hc_layout_animation_ratio_original = nullptr;
void hc_layout_animation_ratio_entry();
uint64_t hc_layout_magic_hits = 0;
uint64_t hc_layout_magic_original_bits = 0;
void *hc_layout_magic_original = nullptr;
uint8_t hc_layout_magic_enabled = 0;
uint64_t hc_layout_magic_bits = 0;
void hc_layout_magic_entry();
/* Called by both trampolines before they return, so the caller reads already-adjusted fields.
   `caller` is the Dart return address, recorded so the calibration can see which functions run. */
void hc_layout_apply_now(uint64_t config, uintptr_t caller);
}

namespace {
constexpr char kTag[] = "HyperCeiler.HomeLayout";
std::array<std::atomic_uint,11> g_layout_contract_declines{};
bool layout_contract_declined(unsigned feature,unsigned stage,const char* reason) {
    static constexpr const char* names[]={"dock_margin","folder_row_spacing","animation_ratio",
        "animation_speed","new_install_appearance","drop_geometry","folder_geometry","grid_autofit","big_folder_size","indicator_position","columns"};
    if(feature<std::size(names)&&stage<32) {
        const auto bit=uint32_t{1}<<stage;
        if(!(g_layout_contract_declines[feature].fetch_or(bit,std::memory_order_relaxed)&bit))
            __android_log_print(ANDROID_LOG_WARN,kTag,"layout feature=%s runtime-contract=unavailable stage=%u reason=%s; stock retained",names[feature],stage,reason);
    }
    return false;
}
constexpr size_t kPatchWords = 4;
constexpr uint64_t kMaxLauncherImageBytes = 32U << 20;
constexpr int kMaxWorkerAttempts = 8;
/*
 * Worker cadences. The pass interval is what bounds how long a kernel-restored
 * patch can stay missing; the other two only bound how often an expensive question
 * is asked, so they are wall-clock throttles rather than iteration counts - the
 * iteration itself changes length once the panel is dozing.
 */
constexpr uint64_t kPassIntervalMs = 500;
constexpr uint64_t kPanelQueryIntervalMs = 1000;
constexpr uint64_t kDozingIterationMs = 10000;
constexpr uint64_t kGenerationCheckMs = 30000;
/*
 * Repair retry cadence after an unhealthy bank. A refused patch (observed: one intermittent
 * kernel mprotect refusal on the recents haptic slot) used to quit this worker, and nothing
 * restarted it, so every still-armed patch lost its maintenance while the environment keeps
 * reclaiming patched pages. The retries reuse the existing repair path on this same thread and
 * stop at the generation-check ceiling; the desktop-drawable gate ahead of them still skips
 * the whole pass while home is covered, so a stopped bank costs nothing while dozing.
 */
constexpr uint32_t kDartPrologue = 0xA9BF79FDu;
/* Slots: 0/1 the Rust grid handlers, 2/3 the two Dart object captures, then one per hook knob. */
constexpr size_t kConfigCaptureSlot = 2;
constexpr size_t kDockCaptureSlot = 3;
constexpr size_t kKnobHookSlotBase = 4;
constexpr size_t kAnimationHookSlot = kKnobHookSlotBase + HC_LAYOUT_KNOB_COUNT;
constexpr size_t kAnimationMagicSlot = kAnimationHookSlot + 1;
/*
 * The page-dot indicator accessor rides its own slot, outside the per-knob range.
 *
 * The capsule knob (index 5) already spends slot 9 on `Workspace._createIndicator`,
 * so the companion that moves the edit-mode page-dot indicator cannot reuse it: one slot holds one
 * patched address. Keeping it out of `kKnobHookSlotBase + index` also keeps `arm_hooks`'s
 * index-to-slot mapping (and the rollback scan in the slot verdict loop) untouched.
 */
constexpr size_t kIndicatorDotSlot = kAnimationMagicSlot + 1;
constexpr size_t kFolderGeometrySlotBase = kIndicatorDotSlot + 1;
constexpr size_t kDropGeometrySlotBase = kFolderGeometrySlotBase + 5;
constexpr size_t kTitleColorSlot = kDropGeometrySlotBase + 2;
constexpr size_t kDrawerTitleSlot = kTitleColorSlot + 1;
constexpr size_t kDesktopTitleSlot = kDrawerTitleSlot + 1;
constexpr size_t kTitlePrefixSlot = kDesktopTitleSlot + 1;
constexpr size_t kTitleFolderNewSlot = kTitlePrefixSlot + 1;
constexpr size_t kTitleLightSlot = kTitleFolderNewSlot + 1;
constexpr size_t kDesktopTitleHeightSlot = kTitleLightSlot + 1;
constexpr size_t kDrawerTitleHeightSlot = kDesktopTitleHeightSlot + 1;
constexpr size_t kTitleCustomSlot = kDrawerTitleHeightSlot + 1;
constexpr size_t kGadgetBridgeSlot = kTitleCustomSlot + 1;
constexpr size_t kFolderLayoutSlotBase = kGadgetBridgeSlot + 3;
constexpr size_t kGridAutofitSlotBase = kFolderLayoutSlotBase + 8;
constexpr size_t kFolderPreviewSlotBase = kGridAutofitSlotBase + 2;
// Read-only destination observer, armed only under an explicit diagnostic property.
constexpr size_t kFolderProbeSlot = kFolderPreviewSlotBase + 7;
constexpr size_t kBigFolderSizeSlotBase = kFolderProbeSlot + 1;
constexpr size_t kBackGestureSlot = kBigFolderSizeSlotBase + 7;
constexpr size_t kBackWindowSlot = kBackGestureSlot + 1;
#if defined(HYPERCEILER_DOCK_NATIVE_MOTION)
constexpr bool kDockEditPolicy = true;
#else
constexpr bool kDockEditPolicy = false;
#endif
constexpr size_t kDockEditSlot = kBackWindowSlot + 1;
constexpr size_t kFolderTitleColorSlot = kDockEditSlot + 1;
constexpr size_t kFolderTitleScaleSlot = kFolderTitleColorSlot + 1;
constexpr size_t kHomeTouchSlot = kFolderTitleScaleSlot + 1;
constexpr size_t kBackTouchSlot = kHomeTouchSlot + 1;
constexpr size_t kWorkspaceDoublePolicySlot = kBackTouchSlot + 1;
constexpr size_t kWorkspaceDoubleCallbackSlot = kWorkspaceDoublePolicySlot + 1;
constexpr size_t kWorkspaceSceneSlot = kWorkspaceDoubleCallbackSlot + 1;
constexpr size_t kWorkspaceStatusSlotBase = kWorkspaceSceneSlot + 1;
constexpr size_t kIconRenderSlotBase = kWorkspaceStatusSlotBase + 3;
constexpr size_t kNativeColumnsSlot = kIconRenderSlotBase + 6;
constexpr size_t kDartColumnsSlot = kNativeColumnsSlot + 1;
constexpr size_t kGridPersistSlot = kDartColumnsSlot + 1;
constexpr size_t kLayoutSaveSlot = kGridPersistSlot + 1;
constexpr size_t kProgressIconSlotBase = kLayoutSaveSlot + 1;
constexpr size_t kFolderIconScaleSlot = kProgressIconSlotBase + 4;
constexpr size_t kFolderAnimScaleSlotBase = kFolderIconScaleSlot + 1;
constexpr size_t kFolderAnimScaleSlotCount = 5;
constexpr size_t kWidgetScaleSlot = kFolderAnimScaleSlotBase + kFolderAnimScaleSlotCount;
constexpr size_t kWidgetScaleSlotCount = 64;
constexpr size_t kDockTitleModelSlotBase = kWidgetScaleSlot + kWidgetScaleSlotCount;
constexpr size_t kFolderReturnScaleSlotBase = kDockTitleModelSlotBase + 2;
constexpr size_t kRecentSlotBase = kFolderReturnScaleSlotBase + 2;
constexpr size_t kRecentSlotCount = 64;
constexpr size_t kPrestartSlot = kRecentSlotBase + kRecentSlotCount;
constexpr size_t kDrawerSearchSlot = kPrestartSlot + 1;
constexpr size_t kReportSlot = kDrawerSearchSlot + 2;
constexpr size_t kFolderPreviewReturnSlotBase = kReportSlot + 1;
constexpr size_t kDockPositionSlotBase = kFolderPreviewReturnSlotBase + 3;
constexpr size_t kInfiniteSlotBase = kDockPositionSlotBase + 2;
constexpr size_t kInfiniteSlotCount = 3;
constexpr size_t kCustomTitleDrawerSlot = kInfiniteSlotBase + kInfiniteSlotCount;
constexpr size_t kShortcutManagementSlot = kCustomTitleDrawerSlot + 1;
constexpr size_t kRecentsHapticSlotBase = kShortcutManagementSlot + 1;
constexpr size_t kMediumFolderSlotBase=kRecentsHapticSlotBase+7;
constexpr size_t kShortcutMenuSlot = kMediumFolderSlotBase + 2;
constexpr size_t kShareApkSlot = kShortcutMenuSlot + 1;
constexpr size_t kFreeformShortcutSlot = kShareApkSlot + 1;
constexpr size_t kShareApkClickSlot = kFreeformShortcutSlot + 1;
constexpr size_t kFreeformShortcutClickSlot = kShareApkClickSlot + 1;
constexpr size_t kFolderClosedSizeSlot = kFreeformShortcutClickSlot + 1;
constexpr size_t kSlotCount = kFolderClosedSizeSlot + 1;
using Slot = nhk::InlineSlot<kPatchWords>;
using Words = nhk::SlotWords<kPatchWords>;
/* The companion slot's payload, declared here because `Words` only exists from this line down. */
Words hc_layout_dart_IndicatorDot_words{};

using HookFunction = int (*)(void *, void *, void **);
using UnhookFunction = int (*)(void *);

std::atomic_bool g_report_requested{false},g_report_ready{false};
std::atomic_bool g_shortcuts_ready{false};
std::atomic_bool g_shortcut_menu_requested{false}, g_shortcut_menu_ready{false};
std::atomic_uint64_t g_shortcut_menu_hits{0}, g_shortcut_menu_applied{0};
home_layout::BindingRetry g_shortcut_menu_retry;
std::atomic_bool g_share_apk_requested{false}, g_share_apk_ready{false};
std::atomic_bool g_share_apk_click_ready{false};
std::atomic_uintptr_t g_share_apk_return{0};
std::atomic_bool g_share_apk_applied{false};
home_layout::BindingRetry g_share_apk_retry;
home_layout::BindingRetry g_share_apk_click_retry;
std::atomic_bool g_freeform_shortcut_requested{false}, g_freeform_shortcut_ready{false};
std::atomic_uintptr_t g_freeform_shortcut_resume{0};
std::atomic_bool g_freeform_shortcut_applied{false};
home_layout::BindingRetry g_freeform_shortcut_retry;
home_layout::BindingRetry g_freeform_shortcut_click_retry;
std::shared_ptr<const home_layout::haptic::Plan> g_recents_haptic_routing;
std::atomic_uint g_recents_haptic_bind_failure{0};
std::atomic_uint g_shortcuts_bind_failure{0};
std::atomic_uint64_t g_shortcuts_hits{0},g_shortcuts_applied{0};
std::atomic_bool g_infinite_requested{false},g_infinite_ready{false};
std::atomic_uint g_infinite_bind_failure{0};
std::atomic_uint64_t g_infinite_hits{0},g_infinite_armed{0},g_infinite_applied{0};
struct InfiniteRouting {uintptr_t base=0;home_layout::infinite_scroll::Plan plan;};
InfiniteRouting g_infinite_routing; // Published once per image, before the release gate.
thread_local home_layout::infinite_scroll::Pending g_infinite_pending;
std::atomic_flag g_infinite_trace_lock=ATOMIC_FLAG_INIT;
home_layout::infinite_scroll::ReleaseTrace g_infinite_trace;

std::atomic_uint g_report_bind_failure{0};
std::atomic_uint64_t g_report_hits{0},g_report_applied{0};
std::atomic_bool g_started{false};
    std::atomic_bool g_library_load_notified{false};
/*
 * Field writes into the launcher's live objects are off by default: a wrong path there is a launcher
 * crash, not a no-op. Hook-based knobs (adjust a function's return value) do not need this gate.
 */
std::atomic_bool g_field_writes_enabled{false};
/* Only the title-size field is promoted to production: its exact getter and field path are
 * re-validated against the loaded Dart image before any heap write. Other experimental layout
 * field rewrites remain behind debug.hyperceiler.layout.knobs_enable. */
std::atomic_int g_title_desktop_sp{12};
std::atomic_int g_title_drawer_sp{12};
home_dynamic::GeometryFrame g_geometry_frame[3]{};
home_dynamic::ColorLayout g_title_color_layout{};
hc::indicator::InsetsLayout g_indicator_layout{};
std::atomic_uint64_t g_widget_scale_last{UINT64_MAX};
std::atomic_uint g_widget_scale_reports{0};
struct CustomTitleRouting {uintptr_t base=0;home_layout::features::CustomTitleFeature feature;};
CustomTitleRouting g_custom_title_routing;
std::atomic_uint64_t g_title_custom_hits{0},g_title_custom_applied{0};
std::atomic_uint32_t g_title_custom_skip_reasons{0},g_title_custom_skip_reported{0};
std::atomic_uint32_t g_title_custom_model_cid{0},g_title_custom_package_cid{0};
std::atomic_uintptr_t g_title_custom_method{0};
std::atomic_int64_t g_title_color{home_title::kDefaultColor};
bool g_desktop_title_bound = false;
bool g_title_color_bound = false;
bool g_drawer_title_bound = false;
bool g_title_hide_bound = false;
std::atomic_bool g_title_custom_bound{false};
std::atomic_uint g_title_custom_bind_failure{0};
using CustomTitles = std::vector<home_title::CustomTitle>;
std::shared_ptr<const CustomTitles> g_title_names;

home_layout::FolderPreviewPlan g_folder_preview_fields;
bool g_folder_preview_bound = false, g_folder_preview_checked = false;
// Read-only destination observer: enabled only while diagnosing the close-animation landing.
// It never writes a field, so it is safe to leave bound but disabled.
bool g_folder_probe_bound = false, g_folder_probe_checked = false;
int g_folder_probe_cached_x = -1, g_folder_probe_cached_y = -1;
// Pure native scalar snapshot, scoped to the Dart UI thread, never a Dart GC root.
static thread_local home_layout::FolderPreviewSnapshot g_folder_preview_snapshot;
// The folder item index is produced in _calcFolderPreviewLoc' prologue (kind 3) and consumed by
// its tail store (kind 4). Both run on the Dart UI thread inside one call, so a thread-local
// stash is enough and keeps us from re-deriving the index from the constrained grid.
static thread_local home_layout::FolderPreviewIndexCarry g_folder_preview_index_carry;
static bool folder_preview_requested(uint64_t packed) {
    const int cols = int((packed >> 27) & 7);
    return cols >= 3 && cols <= 6 && (cols != 3 || (packed & 2));
}
bool g_folder_layout_bound = false, g_folder_layout_checked = false;
uint32_t g_folder_layout_slot_mask=0xff;
std::array<int32_t,2> g_folder_title_alignment_axes{};
/*
 * `g_folder_layout_checked` only says "the admission scan reached at least the first symbol",
 * and the two log lines that could explain a refusal are both gated on it. So a launcher whose
 * FIRST symbol is missing - or whose eight derivation steps fail later - produced no log at all,
 * which is indistinguishable on the device from "the feature was never asked for". This flag
 * marks "the scan really ran", so every refusal below can name itself.
 */
bool g_folder_layout_attempted = false;
// Only a complete structural admission can latch a refusal. Transient file,
// symbol-table or mapping failures retry with bounded backoff, not every frame.
uint64_t g_folder_layout_retry_at_ms = 0;
unsigned g_folder_layout_retry_failures = 0;
int g_folder_cell_width_field = -1, g_folder_gap_field = -1;
int g_folder_screen_width_field = -1, g_folder_screen_height_field = -1;
int g_folder_cling_width_field = -1;
int g_folder_controller_config_field = -1, g_folder_rx_value_field = -1;
uint32_t g_folder_center_pool = 0;
int g_folder_enum_index_field = -1;
// Slot 7 relocates the INNER Container instead of the outer Stack: the freshly built
// Container is a frame local of FolderHeaderWidget._buildText, and rewriting its
// alignment field needs no GC-rooted allocation, no enum index arithmetic and no
// dependence on the outer Stack's cross-axis enum. Every member is derived at bind
// time from the instruction stream (see home_layout::folder_inner_container).
home_layout::FolderInnerContainer g_folder_inner;
uint32_t g_folder_inner_owner_local = 0;   // offset from the post-dart_save x15
bool g_folder_inner_ready = false;

bool g_grid_autofit_bound = false, g_grid_autofit_checked = false;
home_layout::GridAutofitSites g_grid_autofit_fields;
void sync_folder_layout(const home_layout::Config &config) {
    __atomic_store_n(&hc_native_columns_request,
        config.grid_enabled ? (1u | (unsigned(std::clamp(config.cell_x, 1, 8)) << 8)) : 0u,
        __ATOMIC_RELEASE);
    __atomic_store_n(&hc_grid_autofit_requested,
        config.grid_enabled ? (1u | (unsigned(config.cell_y) << 8)) : 0u, __ATOMIC_RELEASE);
    const uint64_t packed =
        home_layout::pack_folder_layout(config.folder, config.tweaks.folder_cols);
    const uint64_t previous = __atomic_exchange_n(&hc_folder_layout_requested, packed, __ATOMIC_ACQ_REL);
    /*
     * `pack_folder_layout` collapses to 0 both for "the user asked for stock" and for "these
     * values cannot be represented", and the original-code bank gates on two of its low bits.
     * Without this line a closed gate is indistinguishable from a lost configuration: the bank
     * simply never binds and the only log it can emit is gated behind its own success flag.
     * Report the packed word itself so the two cases separate on the device.
     */
    if (previous != packed) {
        const auto c = home_layout::unpack_folder_layout(packed);
        __android_log_print(ANDROID_LOG_INFO, kTag,
            "folder layout request packed=%#llx title_center=%d full_width=%d "
            "padding=%d/%d/%d/%d cols=%d",
            static_cast<unsigned long long>(packed), c.title_center, c.full_width,
            c.padding_enabled, c.phone_padding, c.landscape_padding, c.portrait_padding,
            config.tweaks.folder_cols);
    }
}
std::atomic_uint32_t g_back_gesture_config{60u | (100u << 16)};
constexpr uint32_t kStockBackConfig = 60u | (100u << 16);
#ifndef HYPERCEILER_HYOS_BACKEND
std::atomic_uint32_t g_live_back_config{0};
std::mutex g_back_config_mutex;
std::condition_variable g_back_config_changed;
bool g_back_config_pending = false;
#endif

uint32_t back_gesture_config() {
#ifndef HYPERCEILER_HYOS_BACKEND
    const auto live = g_live_back_config.load(std::memory_order_acquire);
    if (live != 0) return live;
#endif
    return g_back_gesture_config.load(std::memory_order_acquire);
}
std::atomic_bool g_back_regions_ready{false};
std::atomic_bool g_back_window_observed{false};
bool g_back_window_reported = false;
bool g_back_cleanup_reported = false;
std::atomic_uint64_t g_back_stock{0};
std::atomic_uint64_t g_back_stock_width{0};
std::atomic_uint32_t g_back_stock_sequence{0};
std::atomic_uint32_t g_back_stock_config{0};
std::atomic_uint64_t g_back_generation{1};
std::atomic_uint64_t g_back_stock_generation{0};
std::atomic_flag g_back_stock_writer=ATOMIC_FLAG_INIT;
home_layout::BindingRetry g_back_discovery_retry;
home_layout::BindingRetry g_back_install_retry;
std::atomic_bool g_back_library_notified{false};
struct BackWindowApplication {
    uintptr_t receiver = 0;
    uint64_t generation = 0;
    home_layout::BackGestureInputs stock{};
    home_layout::BackWindowRect rect{};
};
struct BackWindowState {
    std::mutex mutex;
    BackWindowApplication applied;
};
BackWindowState g_back_windows[2];
home_layout::BackWindowShape g_back_window_shape{};

std::atomic_int g_dock_horizontal_delta{0};
std::atomic_uint64_t g_dock_horizontal_hits{0},g_dock_horizontal_applied{0};
std::atomic_uint64_t g_scale_request_diagnostic{UINT64_MAX};
std::atomic_bool g_icon_scale_requested{false};
std::atomic_int g_dock_title_requested{-1};
std::shared_ptr<const home_layout::RecentConfig> g_recent_config;
std::atomic_bool g_drawer_search_requested{false},g_drawer_search_ready{false};
std::atomic_int32_t g_drawer_child_frame{0};
std::atomic_uintptr_t g_drawer_blank_factory{0};
std::atomic_uint32_t g_drawer_bind_failure{0};
std::atomic_uint64_t g_drawer_hits{0},g_drawer_applied{0};
std::atomic_bool g_prestart_ready{false};
std::atomic_uint32_t g_prestart_bind_failure{0};
std::atomic_uint64_t g_prestart_hits{0},g_prestart_blocked{0};
std::atomic_bool g_recent_ready{false};
std::atomic_uint32_t g_recent_bind_failure{0};
std::array<std::atomic_uint64_t,64> g_recent_hits{},g_recent_applied{};
// Last-reported stamps for the header visibility diagnostics in hc_recent_body.
std::array<std::atomic_uint64_t,64> g_recent_skip_trace{},g_recent_apply_trace{};
std::array<std::atomic_uint32_t,64> g_recent_skips{};

bool shortcut_actions_requested(const home_layout::Config &config) {
    return (config.policies & (home_layout::kShortcutMenuPolicy | home_layout::kShortcutActionPolicies)) != 0;
}

void sync_shortcut_menu_config(const home_layout::Config &config) {
    g_freeform_shortcut_requested.store((config.policies & home_layout::kFreeformShortcutPolicy) != 0,
                                         std::memory_order_release);
    g_share_apk_requested.store((config.policies & home_layout::kShareApkPolicy) != 0,
                                std::memory_order_release);
    const bool enabled = (config.policies & home_layout::kShortcutMenuPolicy) != 0;
    if (g_shortcut_menu_requested.exchange(enabled, std::memory_order_acq_rel) != enabled)
        __android_log_print(ANDROID_LOG_INFO, kTag, "shortcut menu requested=%d", enabled);
}

std::atomic_bool g_capacity_requested{false};
void sync_title_config(const home_layout::Config &config) {
    g_capacity_requested.store(config.tweaks.hotseat_unlimited,std::memory_order_release);
    const int dock_horizontal=home_layout::valid_dock_horizontal(config.dock_horizontal)?config.dock_horizontal:0;
    if(g_dock_horizontal_delta.exchange(dock_horizontal,std::memory_order_acq_rel)!=dock_horizontal)
        __android_log_print(ANDROID_LOG_INFO,kTag,"dock icons horizontal margin delta=%d baseline=20 independent_workspace=1",dock_horizontal);
    if(g_drawer_search_requested.exchange(config.drawer_hide_search,std::memory_order_acq_rel)!=config.drawer_hide_search)
        __android_log_print(ANDROID_LOG_INFO,kTag,"drawer search request hidden=%d",config.drawer_hide_search);
    auto recent=config.recent;
    recent.values[home_layout::RecentConfig::DismissAnimation]=(config.policies&home_layout::kDismissAnimationPolicy)!=0;
    const auto previous_recent=std::atomic_load_explicit(&g_recent_config,std::memory_order_acquire);
    if(!previous_recent||*previous_recent!=recent){
        std::atomic_store_explicit(&g_recent_config,std::make_shared<const home_layout::RecentConfig>(recent),std::memory_order_release);
        const auto& v=recent.values;
        __android_log_print(ANDROID_LOG_INFO,kTag,"recents request corner=%d header=%d inset=%d animation=%d height=%d scales=%d/%d/%d text=%d color=%#x freeform=%#x hide_icon=%d hide_text=%d dismiss_translation=%d",
            v[0],v[1],v[2],v[3],v[4],v[5],v[6],v[7],v[8],uint32_t(v[9]),uint32_t(v[10]),v[11],v[12],v[13]);
    }
    if(g_dock_title_requested.exchange(config.dock_show_title, std::memory_order_acq_rel) != config.dock_show_title)
        __android_log_print(ANDROID_LOG_INFO,kTag,"dock title request enabled=%d",config.dock_show_title);
    hc_gestures_config(config.gestures);
    sync_folder_layout(config);
    uint64_t scale_request=uint64_t(config.tweaks.icon_scale_enabled)|(uint64_t(config.tweaks.icon_scale_code)<<1);
    scale_request|=uint64_t(config.tweaks.icon_scale_percent)<<40;
    for(unsigned i=0;i<3;++i)scale_request|=(uint64_t(config.object_scales[i].enabled)
        |(uint64_t(config.object_scales[i].percent)<<1))<<(10+i*10);
    const bool request_changed=g_scale_request_diagnostic.exchange(scale_request,std::memory_order_relaxed)!=scale_request;
    if(request_changed)
        __android_log_print(ANDROID_LOG_INFO,kTag,
            "scale request icon=%d/code:%#x small_folder=%d/%d%% big_folder=%d/%d%% widget=%d/%d%%",
            config.tweaks.icon_scale_enabled,config.tweaks.icon_scale_code,
            config.object_scales[0].enabled,config.object_scales[0].percent,
            config.object_scales[1].enabled,config.object_scales[1].percent,
            config.object_scales[2].enabled,config.object_scales[2].percent);
    g_report_requested.store((config.policies&home_layout::kHideReportPolicy)!=0,std::memory_order_release);
    sync_shortcut_menu_config(config);
    if(g_infinite_requested.exchange(config.infinite_scroll,std::memory_order_acq_rel)!=config.infinite_scroll)
        __android_log_print(ANDROID_LOG_INFO,kTag,"infinite scroll requested=%d",config.infinite_scroll);
    const double legacy_icon_scale = config.tweaks.icon_scale_enabled
        && home_layout_engine::IconScaleCodeValid(config.tweaks.icon_scale_code)
        ? home_layout_engine::IconScaleValueFromCode(config.tweaks.icon_scale_code) : 1.0;
    const double icon_scale = home_layout::icon_render_factor(config.tweaks,legacy_icon_scale);
    const auto publish_scale=[](uint64_t* target,double factor){
        uint64_t bits=0;std::memcpy(&bits,&factor,sizeof(bits));
        return __atomic_exchange_n(target,bits,__ATOMIC_ACQ_REL)!=bits;
    };
    bool scales_changed=publish_scale(&hc_icon_scale_bits,icon_scale);
    g_icon_scale_requested.store(config.tweaks.icon_scale_enabled,std::memory_order_release);
    scales_changed|=publish_scale(&hc_small_folder_scale_bits,config.object_scales[0].factor());
    scales_changed|=publish_scale(&hc_big_folder_scale_bits,config.object_scales[1].factor());
    scales_changed|=publish_scale(&hc_widget_scale_bits,config.object_scales[2].factor());
    for(unsigned i=0;i<2;++i)scales_changed|=publish_scale(&hc_medium_folder_scale_bits[i],config.object_scales[i+3].factor());
    if(scales_changed || (request_changed && config.tweaks.icon_scale_enabled))__android_log_print(ANDROID_LOG_INFO,kTag,
        "render scales icon=%.4f small_folder=%.2f big_folder=%.2f widget=%.2f",
        icon_scale,config.object_scales[0].factor(),config.object_scales[1].factor(),config.object_scales[2].factor());
    g_back_gesture_config.store(static_cast<uint32_t>(config.back_gesture.height)
        | (static_cast<uint32_t>(config.back_gesture.width) << 16), std::memory_order_release);
    const auto previous = std::atomic_load_explicit(&g_title_names, std::memory_order_acquire);
    if (!previous || *previous != config.title_custom_labels) {
        std::atomic_store_explicit(&g_title_names, std::make_shared<const CustomTitles>(config.title_custom_labels),
            std::memory_order_release);
        __android_log_print(ANDROID_LOG_INFO, kTag, "title custom snapshot entries=%zu",
            config.title_custom_labels.size());
    }
    __atomic_store_n(&hc_title_custom_enabled, !config.title_custom_labels.empty() ? 1U : 0U,
        __ATOMIC_RELEASE);
    __atomic_store_n(&hc_title_hide_new_install, config.title_hide_new_install ? 1U : 0U,
        __ATOMIC_RELEASE);
    const int old_desktop = g_title_desktop_sp.exchange(config.title_desktop_sp,
        std::memory_order_acq_rel);
    const int old_drawer = g_title_drawer_sp.exchange(config.title_drawer_sp,
        std::memory_order_acq_rel);
    const auto color = home_title::title_color_value(config.title_color, config.title_force_white);
    const auto old_color = g_title_color.exchange(color, std::memory_order_acq_rel);
    __atomic_store_n(&hc_desktop_title_sp, static_cast<uint32_t>(config.title_desktop_sp),
        __ATOMIC_RELEASE);
    __atomic_store_n(&hc_drawer_title_sp, static_cast<uint32_t>(config.title_drawer_sp),
        __ATOMIC_RELEASE);
    __atomic_store_n(&hc_drawer_title_override,
        config.title_drawer_sp != 12 ? 1U : 0U,
        __ATOMIC_RELEASE);
    __atomic_store_n(&hc_title_color_enabled, color != home_title::kDefaultColor ? 1U : 0U,
        __ATOMIC_RELEASE);
    if (old_desktop != config.title_desktop_sp || old_drawer != config.title_drawer_sp
        || old_color != color) {
        __android_log_print(ANDROID_LOG_INFO, kTag, "title snapshot desktop=%d drawer=%d color=%#x",
            config.title_desktop_sp, config.title_drawer_sp, config.title_color);
    }
}
std::atomic_int g_attempts{0};
std::atomic_bool g_ready{false};
std::atomic_bool g_dart_ready{false};
std::atomic_int g_cell_x{0};
std::atomic_int g_cell_y{0};
HookFunction g_hook_function = nullptr;
UnhookFunction g_unhook_function = nullptr;
void *g_original_x = nullptr;
void *g_original_y = nullptr;
bool g_animation_hook_armed = false;
bool g_magic_hook_armed = false;
std::array<Slot, kSlotCount> g_slots{};
home_layout::NativeColumns g_native_columns;
uint64_t g_native_columns_prime_next = 0;
std::atomic_bool g_native_columns_prime_attempted{false};
extern "C" void hc_native_columns_body(std::byte *saved) {
    uint32_t old = 0;
    const auto requested = __atomic_load_n(&hc_native_columns_request, __ATOMIC_ACQUIRE);
    if (!requested || !g_native_columns.splice) return;
    std::memcpy(&old, saved + 784 + g_native_columns.slot, 4);
    if (home_layout::apply_native_columns(saved, g_native_columns, requested)) {
        static thread_local unsigned reports = 0;
        if (++reports <= 3) __android_log_print(ANDROID_LOG_INFO, kTag,
            "native columns context old=%u requested=%u slot=%u; before width/copy",
            old, requested >> 8, g_native_columns.slot);
    }
}
bool back_regions_enabled() {
    if (!g_back_regions_ready.load(std::memory_order_acquire)) return false;
#ifdef HYPERCEILER_HYOS_BACKEND
    return hyos_control::allowed();
#else
    return true;
#endif
}

extern "C" void hc_back_gesture_entry();
extern "C" void *hc_back_gesture_original = nullptr;
extern "C" void hc_back_gesture_body(std::byte *saved) {
    const auto generation = g_back_generation.load(std::memory_order_acquire);
    if (!back_regions_enabled()) return;
    const auto packed=back_gesture_config();
    const auto integer=[&](unsigned reg){int32_t value;std::memcpy(&value,saved+reg*8,4);return value;};
    float width;std::memcpy(&width,saved+256+8*16,4); // native S8 (not Dart register roles)
    const bool paired=g_back_window_shape.absolute_rect;
    home_layout::BackGestureInputs in{integer(8),integer(21),integer(paired?26:24),integer(paired?27:28),integer(22),width};
    const bool valid = home_layout::back_gesture_geometry(in, {}).has_value();
    if (!g_back_stock_writer.test_and_set(std::memory_order_acquire)) {
        g_back_stock_sequence.fetch_add(1, std::memory_order_acq_rel);
        if (valid) {
            g_back_stock.store(uint64_t(in.screen_width) | (uint64_t(in.screen_height) << 16)
                | (uint64_t(in.top) << 32) | (uint64_t(in.bottom) << 48), std::memory_order_release);
            uint32_t width_bits;
            std::memcpy(&width_bits, &in.width_dp, sizeof(width_bits));
            g_back_stock_width.store(uint64_t(width_bits) | (uint64_t(in.density) << 32),
                std::memory_order_release);
            g_back_stock_config.store(packed, std::memory_order_release);
        }
        g_back_stock_generation.store(valid ? generation : 0, std::memory_order_release);
        g_back_stock_sequence.fetch_add(1, std::memory_order_release);
        g_back_stock_writer.clear(std::memory_order_release);
    }
    if (!valid || generation != g_back_generation.load(std::memory_order_acquire)
            || packed != back_gesture_config()
            || !back_regions_enabled()) return;
    if(!home_layout::adjust_back_gesture_inputs(in,
        {static_cast<int>(packed&0xffffu),static_cast<int>(packed>>16)}))return;
    std::memcpy(saved+8*8,&in.top,4);std::memcpy(saved+21*8,&in.bottom,4);
    std::memcpy(saved+256+8*16,&in.width_dp,4);
}
extern "C" void hc_back_window_entry();
extern "C" void *hc_back_window_original=nullptr;
Slot g_back_window_update{};
bool stable_back_read(const Slot &, Words &);
extern "C" void hc_back_window_body(std::byte *saved){
    static thread_local bool nested=false;
    const auto generation = g_back_generation.load(std::memory_order_acquire);
    if (nested || !back_regions_enabled()) return;
    const auto seq=g_back_stock_sequence.load(std::memory_order_acquire);if(seq&1)return;
    const auto stock=g_back_stock.load(std::memory_order_acquire);
    const auto stock_width = g_back_stock_width.load(std::memory_order_acquire);
    const auto sampled_config = g_back_stock_config.load(std::memory_order_acquire);
    const auto sampled_generation = g_back_stock_generation.load(std::memory_order_acquire);
    if (generation != sampled_generation || seq != g_back_stock_sequence.load(std::memory_order_acquire)) return;
    const auto width_bits = static_cast<uint32_t>(stock_width);
    float width_dp;
    std::memcpy(&width_dp, &width_bits, sizeof(width_dp));
    const home_layout::BackGestureInputs input{
        int32_t((stock >> 32) & 0xffffu), int32_t(stock >> 48),
        int32_t(stock & 0xffffu), int32_t((stock >> 16) & 0xffffu),
        int32_t(stock_width >> 32), width_dp,
    };
    uintptr_t receiver=0;std::memcpy(&receiver,saved+20*8,8);if(!receiver)return;
    auto *scratch=saved+784+g_back_window_shape.rect_sp;
    home_layout::BackWindowRect current{};std::memcpy(&current,scratch,16);
    unsigned char side=0;
    if(g_back_window_shape.absolute_rect) {
        const auto edge=home_layout::back_absolute_side(current,input.screen_width);
        if(!edge)return;
        side=static_cast<unsigned char>(*edge);
    } else {
        std::memcpy(&side,reinterpret_cast<const void*>(receiver+g_back_window_shape.side_field),1);
        if(side>1)return;
    }
    const auto packed=back_gesture_config();
    if (packed != sampled_config && packed != kStockBackConfig) return;
    const auto desired=home_layout::back_window_rect(input,side,{int(packed&0xffffu),int(packed>>16)});
    if(!desired)return;
    const auto nominal=home_layout::back_window_rect(input,side,{});
    auto &window = g_back_windows[side];
    std::unique_lock lock(window.mutex, std::try_to_lock);
    if (!lock.owns_lock()) return;
    auto &applied = window.applied;
    const bool previously_applied = applied.receiver == receiver && applied.generation == generation
        && applied.stock == input && applied.rect == current;
    if (!previously_applied) applied = {};
    if (current == *desired) return;
    if ((!nominal || current != *nominal) && !previously_applied) return;
    Words live{};if(!stable_back_read(g_back_window_update,live)||live!=g_back_window_update.original_words)return;
    if (!back_regions_enabled()
            || generation != g_back_generation.load(std::memory_order_acquire)
            || seq != g_back_stock_sequence.load(std::memory_order_acquire)
            || packed != back_gesture_config()) return;
    nested=true;
    reinterpret_cast<void(*)(uint32_t,const home_layout::BackWindowRect*)>(g_back_window_update.address)(side,&*desired);
    nested=false;
    std::memcpy(scratch,&*desired,16);
    int32_t window_width=0;std::memcpy(&window_width,saved+19*8,4);
    window_width=std::max(window_width,desired->right-desired->left);
    std::memcpy(saved+19*8,&window_width,4);
    if (nominal && *desired != *nominal) {
        applied = {receiver, generation, input, *desired};
    } else {
        applied = {};
    }
    g_back_window_observed.store(true, std::memory_order_relaxed);
}
std::string g_container_path;
uint64_t g_view_begin = 0;
uint64_t g_view_end = 0;
std::string g_dart_container_path;
uint64_t g_dart_view_begin = 0;
uint64_t g_dart_view_end = 0;

int cell_x_replacement() {
    if (g_ready.load(std::memory_order_acquire)) return g_cell_x.load(std::memory_order_relaxed);
    const auto original = reinterpret_cast<int (*)()>(g_original_x);
    return original != nullptr ? original() : g_cell_x.load(std::memory_order_relaxed);
}

int cell_y_replacement() {
    if (g_ready.load(std::memory_order_acquire)) return g_cell_y.load(std::memory_order_relaxed);
    const auto original = reinterpret_cast<int (*)()>(g_original_y);
    return original != nullptr ? original() : g_cell_y.load(std::memory_order_relaxed);
}

void publish_animation_rate(const home_layout::TweaksConfig &tweaks) {
    /* Fully independent families: each gate and each duration ratio (30..200 percent, values
     * above 100 deliberately allowed so animations can run slower) publish separately. `recents`
     * feeds the Rust ratio consumers (recents, gestures, blur, wallpaper); `open` feeds the
     * gear-derived speed factor that app open/close actually follows. */
    const int open_percent = std::clamp(tweaks.animation_open_rate_percent, 30, 200);
    const int recents_percent = std::clamp(tweaks.animation_recents_rate_percent, 30, 200);
    uint64_t bits = 0;
    const double open_ratio = static_cast<double>(open_percent) / 100.0;
    std::memcpy(&bits, &open_ratio, sizeof(bits));
    __atomic_store_n(&hc_layout_magic_bits, bits, __ATOMIC_RELAXED);
    const auto recent=std::atomic_load_explicit(&g_recent_config,std::memory_order_acquire);
    const int recent_speed=recent?recent->values[home_layout::RecentConfig::Animation]:100;
    const double recents_ratio = (tweaks.animation_recents_enabled?static_cast<double>(recents_percent)/100.0:1.0)
        * static_cast<double>(recent_speed)/100.0;
    std::memcpy(&bits, &recents_ratio, sizeof(bits));
    __atomic_store_n(&hc_layout_animation_ratio_bits, bits, __ATOMIC_RELAXED);
    __atomic_store_n(&hc_layout_animation_ratio_enabled,
        static_cast<uint8_t>(tweaks.animation_recents_enabled || recent_speed!=100 ? 1 : 0), __ATOMIC_RELEASE);
    __atomic_store_n(&hc_layout_magic_enabled,
        static_cast<uint8_t>(tweaks.animation_open_enabled ? 1 : 0), __ATOMIC_RELEASE);
}

/*
 * One row per geometry knob. `symbol` names the Dart accessor whose value the user is moving; it may
 * be replaced at run time by the calibration properties. The field path below it is derived from that
 * accessor's own instructions at run time.
 */
struct KnobRuntime {
    std::string symbol;
    int default_dp = 0;
    int min_dp = 0;
    int max_dp = 0;
    uint32_t getter = 0;
    /*
     * The live build's size for `getter`'s symbol, straight out of the same lookup that produced the
     * address. It is reported because a stale analysis symbol table is otherwise invisible: the
     * launcher image changes under the module (same versionName, new bytes) and every offset, size
     * and xref taken from the older copy silently describes a function that is no longer there.
     * With this on the log line, "is the thing I hooked the thing I analysed" is answerable from
     * logcat alone.
     */
    uint32_t getter_size = 0;
    /*
     * The field path is published atomically because the background worker derives it while the Dart
     * thread reads it inside the trampoline. A torn read here would mean a write to an unrelated
     * address, so the packed value is the only thing the trampoline trusts:
     *   bits 0..7 object (1 config, 2 dock), 8..15 off0 + 1 (0 means direct), 16..31 off1.
     */
    std::atomic<uint32_t> path{0};
    std::atomic<int> delta_dp{0};
    std::atomic<bool> requested{false};
    /*
     * Trampoline-thread only, never touched by the worker.
     *
     * `pristine` is the launcher's own value, remembered from a moment when this knob was not
     * touching the field, and every write is `pristine + delta` - an absolute value, never a
     * read-modify-write.
     *
     * That is not a style choice. The desktop rebuilds its configuration by copying the current one,
     * so a read-modify-write adds the delta again to a value that already carried it: with the
     * delta applied on every one of the thousands of `currentConfig` calls, a 32 px request grew
     * without bound and pushed the whole workspace off screen on the device. Deriving every write
     * from a value captured while the knob was off cannot compound, whatever the launcher copies.
     */
    double pristine = 0;
    bool pristine_valid = false;

    /*
     * Hook strategy. `hook_mode` is set when the calibration property points the knob at a layout
     * aggregator instead of at the field its accessor reads; the aggregators are large enough that
     * Dart cannot inline them, so a hook there is actually reached.
     */
    bool hook_mode = false;
    uintptr_t hook_address = 0;
    nhk::CodeSource hook_source{};
    Words hook_words{};
    void *hook_entry = nullptr;
    void **hook_original = nullptr;
    uint64_t *hook_delta = nullptr;
    uint64_t *hook_hits = nullptr;
    uint64_t *hook_last = nullptr;    // the launcher's own return value, raw double bits
    uint64_t *hook_caller = nullptr;  // the Dart caller's return address, for the call chain
    uint8_t *hook_enabled = nullptr;
    bool hook_armed = false;
};

/*
 * Knobs whose value is produced by a named accessor are moved by hooking that accessor and adding the
 * delta to the double it returns. This is the safe lever: it never writes into a live object, so a
 * wrong target produces "no effect" instead of a corrupted heap. A null entry means "no hook target
 * known yet" - that knob stays inert rather than guessing.
 *
 * Order matches HC_LAYOUT_KNOBS.
 */
constexpr const char *kKnobHookSymbols[HC_LAYOUT_KNOB_COUNT] = {
    /* Workspace margins rewrite the final original RenderBox layout arithmetic in its body,
     * not getter returns or a whole-Workspace Padding. Indicator and Dock are separate trees. */
    /*
     * Hotseat margin, wired on 7695 (RELEASE-8.01.02.7695). Measured on device with the
     * calibration probe: `GridController.hotSeatsMarginBottom` is consumed by
     * `WidgetPositionUtil._getCellRectInHotSeatPad` — a +20 delta moved the whole hotseat row up
     * by 20 px, confirmed visually, and the slider tests confirmed it live. On 6309 the same
     * accessor was a dead lever (overwritten by the Rust side), which is why this entry sat null;
     * a launcher OTA changed the consumer, so the null is gone.
     *
     * Protocol slot 1 used to be the retired hotseat-height knob. It now carries folder row
     * spacing. On launcher 7719 a zero-delta probe recorded 0 calls on the workspace and exactly
     * one call while opening a folder: the original result was 92.2699 px and the caller was
     * 0x146da4c, the return site immediately after `_buildScrollableGrid` calls
     * `FolderGridViewGetxController.folderCellHeight` at 0x146da48. The same value then enters
     * `_applyViewPropertiesWithoutPadding` and `_buildGrid`, so the hook changes the grid's row
     * extent at its stable accessor instead of patching a render offset.
     */
    /* HotseatMargin   */ "GridController.hotSeatsMarginBottom",
    /* FolderRowSpacing */ "FolderGridViewGetxController.folderCellHeight",
    /* WorkspaceTop owns an internal code splice; its local geometry uses slots 2..4. */
    /* WorkspaceTop    */ "GridCellDelegate.performLayout",
    /* WorkspaceBottom */ "GridOccupiedCellDelegate.performLayout",
    /* WorkspaceSide   */ "HotSeatLayoutDelegate.cellLayout",
    /* IndicatorMargin: reuse the original outer indicator EdgeInsets. The capsule,
     * dots and all-apps indicator share this original owner; Dock/grid stay untouched.
     * No extra Padding or untracked allocation: the original Dart allocator handles GC. */
    /* IndicatorMargin */ "Workspace._createIndicator",
    /* PageIndicatorMode (retired wire slot 6) */ "LauncherIndicatorState._buildScreenIndicator",
    /* PageIndicatorIdleGate (retired wire slot 7) */ "LauncherIndicatorState._showIndicator",
};

/*
 * Multiplier applied to a knob's delta when it is published to the trampoline.
 *
 * The workspace splice rewrites the original local origin/stride before the child-position loop.
 * Its helper consumes the three independent raw deltas; no Dart object allocation or field writes.
 */
constexpr double kKnobDeltaGain[HC_LAYOUT_KNOB_COUNT] = {
    1.0,             // HotseatMargin: absolute dp, unlike the other geometry knobs
    1.0,             // FolderRowSpacing: extra row extent in px
    1.0,             // WorkspaceTop   : original coordinate code splice
    1.0,             // WorkspaceBottom: consumed by the coordinate splice
    1.0,             // WorkspaceSide  : consumed by the coordinate splice
    -1.0,            // IndicatorMargin: a larger bottom margin lifts the capsule, independent
                       // of the workspace/dock; the original Container margin uses this delta.
    1.0,             // Retired wire column 6: page-indicator mode
    1.0,             // Retired wire column 7: independent idle-policy gate
};

std::array<KnobRuntime, HC_LAYOUT_KNOB_COUNT> g_knobs = {{
#define HC_KNOB_ROW(name, column, symbol, dflt, lo, hi) {symbol, dflt, lo, hi},
    HC_LAYOUT_KNOBS(HC_KNOB_ROW)
#undef HC_KNOB_ROW
}};

/*
 * Apply the property-gated read-only calibration targets before the launcher's first Dart layout.
 * The worker also calls this helper as a fallback, but that is too late for values cached while the
 * folder widget is first built. Keeping one parser for both paths prevents an early probe and the
 * worker from silently testing different symbols.
 */
void apply_debug_hook_overrides() {
    for (size_t index = 0; index < g_knobs.size(); ++index) {
        char name[PROP_VALUE_MAX] = {};
        const std::string key = "debug.hyperceiler.layout.hook" + std::to_string(index);
        if (__system_property_get(key.c_str(), name) <= 0 || name[0] == '\0') continue;
        if (name[0] == '-' || std::strcmp(name, "off") == 0) {
            if (g_knobs[index].hook_mode) {
                g_knobs[index].hook_mode = false;
                g_knobs[index].hook_address = 0;
                g_knobs[index].hook_armed = false;
                g_knobs[index].symbol.clear();
            }
            continue;
        }
        g_knobs[index].hook_mode = true;
        g_knobs[index].symbol = name;
    }
}

/* Bind the per-knob trampoline pointers from the same list, so the two can never drift apart. */
bool g_hook_globals_inited = false;

void init_knob_hooks() {
    // Not a function-local static: the flag would be inherited across the fork, and a desktop
    // forked after the spawner ran this once would keep null hook pointers forever.
    if (g_hook_globals_inited) return;
    g_hook_globals_inited = true;
    size_t index = 0;
#define HC_SET_HOOK(name, column, symbol, dflt, lo, hi)                                          \
    g_knobs[index].hook_entry = reinterpret_cast<void *>(hc_layout_dart_##name##_entry);         \
    g_knobs[index].hook_original = &hc_layout_dart_##name##_original;                            \
    g_knobs[index].hook_delta = &hc_layout_dart_##name##_delta;                                  \
    g_knobs[index].hook_hits = &hc_layout_dart_##name##_hits;                                    \
    g_knobs[index].hook_last = &hc_layout_dart_##name##_last;                                    \
    g_knobs[index].hook_caller = &hc_layout_dart_##name##_caller;                                \
    g_knobs[index].hook_enabled = &hc_layout_dart_##name##_enabled;                              \
    ++index;
    HC_LAYOUT_KNOBS(HC_SET_HOOK)
#undef HC_SET_HOOK
}

namespace cold = home_layout::first_render;
struct WidgetStartupCost {
    cold::Cost scan, install, maps, reads, diagnostics;
    cold::Cost scan_parse, scan_icons, scan_margin, scan_desktop, scan_dock, scan_folders, scan_geometry, scan_widgets;
    home_layout::EarlyInstallCost early;
    home_layout::InventoryCost sample;
};

// Slot callbacks have no context argument. Only the installing worker
// contributes, and only inside a complete first-render widget group.
thread_local WidgetStartupCost* g_widget_startup_cost = nullptr;
struct MeasureWidgetInstall {
    WidgetStartupCost* previous;
    cold::Measure elapsed;
    explicit MeasureWidgetInstall(WidgetStartupCost& cost)
        : previous(g_widget_startup_cost), elapsed(&cost.install) {
        g_widget_startup_cost = &cost;
    }
    ~MeasureWidgetInstall() { g_widget_startup_cost = previous; }
};

std::optional<std::vector<nhk::ExecutableMapping>> current_mappings() {
    cold::Measure time(g_widget_startup_cost ? &g_widget_startup_cost->maps :
                       home_layout::early_mapping_cost);
    // Only time the individual stream reads on one of every eleven snapshots.
    // The stride rotates across the six checks per new slot. Every snapshot
    // still reads and validates its entire inventory, sampled or otherwise.
    auto* sample = g_widget_startup_cost && g_widget_startup_cost->maps.count % 11 == 0
        ? &g_widget_startup_cost->sample : nullptr;
    const auto all = home_layout::read_layout_inventory_file(
        "/proc/self/maps",g_container_path,g_dart_container_path,sample);
    if(all.empty())return {};
    cold::Measure ownership(sample ? &sample->ownership : nullptr);
    std::vector<nhk::ExecutableMapping> owned;
    const auto collect = [&](const std::string &path, uint64_t begin, uint64_t end) {
        if (path.empty() || end <= begin) return;
        const std::vector<nhk::ImageContainer> container{{path, begin, end}};
        const auto found = nhk::owned_image_mappings(all, container);
        owned.insert(owned.end(), found.begin(), found.end());
    };
    collect(g_container_path, g_view_begin, g_view_end);
    collect(g_dart_container_path, g_dart_view_begin, g_dart_view_end);
    if (owned.empty()) return std::nullopt;
    return owned;
}

bool stable_read(const Slot &slot, Words &words) {
    const std::array<uintptr_t, 1> address{slot.address};
    const std::array<nhk::CodeSource, 1> expected{slot.source};
    const auto before = current_mappings();
    if (!before || nhk::mapping_state(*before, address, expected, sizeof(words))
            != nhk::MappingState::same) return false;
    {
        cold::Measure time(g_widget_startup_cost ? &g_widget_startup_cost->reads : nullptr);
        if (!nhk::safe_read(slot.address, std::as_writable_bytes(std::span(&words, 1)))) return false;
    }
    const auto after = current_mappings();
    return after && nhk::mapping_state(*after, address, expected, sizeof(words))
        == nhk::MappingState::same;
}

/*
 * Steady-state read of the armed slots' live words: one read per slot, nothing else.
 *
 * `stable_read` above rebuilds the whole /proc/self/maps inventory twice so it can prove the image
 * generation is still mapped at those offsets. That proof is what the health pass used to pay for on
 * every cadence - `ensure_slots_live` calls the validated read once per armed slot, and this pass runs
 * twice a second, which on this launcher (thousands of mappings) came to twenty-four full inventory
 * parses per pass. It is the same shape as the dock's 22%-of-a-core incident at four times the
 * frequency, and it was the entire cost of the layout feature's steady state.
 *
 * A slot whose live words still equal the recorded patch is a working patch. A torn read here cannot
 * be trusted, but it also cannot hurt: it fails the comparison and drops into the validated repair
 * below, which re-reads through `stable_read` and is the only path that writes code. See
 * `ordered_slots_healthy` in nativehook/hook_bank.h for why the split is safe.
 */
bool read_live_words(std::span<const uintptr_t> addresses, std::span<const nhk::CodeSource>,
    std::span<Words> observed) {
    for (size_t index = 0; index < addresses.size(); ++index) {
        if (!nhk::safe_read(addresses[index], std::as_writable_bytes(observed.subspan(index, 1)))) {
            return false;
        }
    }
    return true;
}

bool bank_live(const std::vector<size_t> &order) {
    return nhk::ordered_slots_healthy(g_slots, order, read_live_words);
}

/*
 * The generation proof `stable_read` performs, over one inventory shared by every armed slot.
 *
 * The steady state deliberately reads words only, and the words cannot see a generation change on
 * their own: what they prove is "the patch is still there", not "the address still belongs to the
 * image we bound it against". One inventory per interval, with a lookup per slot, is the periodic
 * restatement of that second half - and unlike the validated read it does not multiply the inventory
 * parse by the number of slots.
 */
void refresh_scalar_generation(const std::vector<nhk::ExecutableMapping>& inventory,
    std::atomic_flag* held = nullptr);

bool bank_generation_holds(const std::vector<size_t> &order,
    const std::vector<nhk::ExecutableMapping> &inventory) {
    refresh_scalar_generation(inventory);
    for (const size_t index : order) {
        const Slot &slot = g_slots[index];
        const std::array<uintptr_t, 1> address{slot.address};
        const std::array<nhk::CodeSource, 1> expected{slot.source};
        if (nhk::mapping_state(inventory, address, expected, sizeof(Words))
            != nhk::MappingState::same) {
            return false;
        }
    }
    return true;
}

std::optional<uint64_t> process_age_ms() {
    std::ifstream stat("/proc/self/stat");
    if (!stat) return {};
    std::string line;
    std::getline(stat, line);
    const size_t close = line.rfind(')');
    if (close == std::string::npos) return {};
    unsigned long long start_ticks = 0;
    if (std::sscanf(line.c_str() + close + 1,
            "%*s %*s %*s %*s %*s %*s %*s %*s %*s %*s %*s %*s %*s %*s %*s %*s %*s %*s %*s %llu",
            &start_ticks) != 1) return {};
    const long hz = sysconf(_SC_CLK_TCK);
    if (start_ticks == 0 || hz <= 0) return {};
    std::ifstream uptime("/proc/uptime");
    if (!uptime) return {};
    double seconds = 0;
    if (!(uptime >> seconds)) return {};
    const double start_seconds = static_cast<double>(start_ticks) / static_cast<double>(hz);
    if (seconds < start_seconds) return {};
    return static_cast<uint64_t>((seconds - start_seconds) * 1000.0);
}

uint64_t process_age_or_zero() {
    const auto age = process_age_ms();
    return age ? *age : 0;
}

const char* diagnostic_feature(size_t slot);
thread_local bool g_first_render_discovery=false;

nhk::InlineHookHost<kPatchWords> &slot_host() {
    static nhk::InlineHookHost<kPatchWords> host = [] {
        nhk::InlineHookHost<kPatchWords> value;
        value.read_slot = [](const nhk::InlineSlot<kPatchWords> &slot, nhk::SlotWords<kPatchWords> &out) {
            const bool ok = stable_read(slot, out);
            if (!ok) {
                __android_log_print(ANDROID_LOG_ERROR, kTag,
                    "layout read_slot failed address=%p", reinterpret_cast<void *>(slot.address));
            }
            return ok;
        };
        value.write_slot = [](nhk::InlineSlot<kPatchWords>& slot,const Words& expected,const Words& wanted) {
            nhk::CodePatchOps<kPatchWords> ops{slot.address,slot.source};
            return nhk::WriteCodePatch(ops,slot.address,slot.source,expected,wanted,slot.write_journal);
        };
        value.settle_write = [](nhk::InlineSlot<kPatchWords>& slot) {
            auto& journal=slot.write_journal;
            nhk::CodePatchOps<kPatchWords> ops{journal.address,journal.source};
            return nhk::RecoverCodePatch(ops,journal);
        };
        value.hook_install = [](void *target, void *replacement, void **original) {
            const int rc = g_hook_function != nullptr
                ? g_hook_function(target, replacement, original)
                : -1;
            if (rc != 0) {
                __android_log_print(ANDROID_LOG_ERROR, kTag,
                    "layout hook_install failed target=%p rc=%d", target, rc);
            }
            return rc;
        };
        value.hook_uninstall = [](void *target) {
            return g_unhook_function != nullptr ? g_unhook_function(target) : -1;
        };
        // The runtime may MADV_DONTNEED Dart pages while home is covered. The
        // existing guard must protect layout/title sites too, not only Dock.
        // Register before the backend exposes any branch; no extra idle polls.
        value.protect_range = [](uintptr_t address, size_t bytes) {
#ifdef HYPERCEILER_DOCK_NATIVE_MOTION
            // The dock health worker owns the madvise guard. Ask it to settle
            // first; a pending/unavailable/residual guard must leave the
            // layout patch stock rather than register an effective no-op page.
            return home_madvise_protect_range(address, bytes, g_first_render_discovery);
#else
            (void)address; (void)bytes;
            return false;
#endif
        };
        value.on_diagnostic=[](const nhk::DiagnosticEvent& event){
            cold::Measure time(g_widget_startup_cost ? &g_widget_startup_cost->diagnostics : nullptr);
            size_t index=0;for(;index<g_slots.size();++index)if(g_slots[index].address==event.address)break;
            nhk::android_diagnostics::bank("home.layout",index,event,diagnostic_feature(index));
        };
        value.on_guard = [](const nhk::HookEvent &event) {
            __android_log_print(ANDROID_LOG_ERROR, kTag, "layout %s slot=%zu", event.reason,
                event.slot);
        };
        value.on_info = [](const nhk::HookEvent &event) {
            __android_log_print(ANDROID_LOG_INFO, kTag, "layout %s slot=%zu", event.reason,
                event.slot);
        };
        return value;
    }();
    return host;
}

/* One stored library of the launcher APK, bound to its runtime view. */
struct Library {
    std::string path;
    uint64_t view_begin = 0;
    uint64_t view_end = 0;
    uint64_t load_base = 0;
    // The owned allocation survives moves into the returned optional.
    // Expose a read-only view only after an exact read.
    std::unique_ptr<std::byte[]> storage;
    std::span<const std::byte> bytes;
    std::vector<nhk::elf::ProgramSegment> segments;
    std::vector<nhk::ExecutableMapping> owned;

    std::optional<uintptr_t> at(uint64_t va) const {
        if (load_base > UINTPTR_MAX - va) return std::nullopt;
        return static_cast<uintptr_t>(load_base + va);
    }

    std::optional<nhk::CodeSource> source(uintptr_t address) const {
        return nhk::source_at(owned, address, sizeof(Words));
    }

    std::optional<uint64_t> file_offset(uint64_t va, size_t count) const {
        for (const auto &segment : segments) {
            if (segment.type != nhk::elf::kProgramTypeLoad || va < segment.vaddr) continue;
            const uint64_t delta = va - segment.vaddr;
            if (delta > segment.filesz || count > segment.filesz - delta) continue;
            if (!nhk::in_image(bytes.size(), segment.offset + delta, count)) return std::nullopt;
            return segment.offset + delta;
        }
        return std::nullopt;
    }
};

template <typename Mappings>
std::optional<Library> open_library(const std::string &apk_path, std::string_view entry,
    const Mappings &all, const char **diagnostic = nullptr) {
    const auto fail = [&](const char *reason) -> std::optional<Library> {
        if (diagnostic) *diagnostic = reason;
        return {};
    };
    const auto stored = nhk::zip_stored_entry(apk_path, entry);
    if (!stored || stored->second == 0 || stored->second > kMaxLauncherImageBytes
        || nhk::add_overflows(stored->first, stored->second)) return fail("stored-entry-window");
    std::ifstream apk(apk_path, std::ios::binary);
    if (!apk) return fail("container-open");
    Library library;
    library.path = apk_path;
    library.view_begin = stored->first;
    library.view_end = stored->first + stored->second;
    const auto length = static_cast<size_t>(stored->second);
    library.storage = std::make_unique_for_overwrite<std::byte[]>(length);
    apk.seekg(static_cast<std::streamoff>(stored->first));
    apk.read(reinterpret_cast<char *>(library.storage.get()), static_cast<std::streamsize>(length));
    if (static_cast<size_t>(apk.gcount()) != length) return fail("container-read");
    library.bytes = {library.storage.get(), length};
    const auto segments = nhk::elf::parse_program_segments(library.bytes);
    if (!segments) return fail("container-program-headers");
    library.segments = *segments;
    const auto view = nhk::image_view_from_segments_in_window(all, apk_path, library.segments,
        library.view_begin, library.view_end);
    if (!view) return fail("container-load-bias");
    const std::vector<nhk::ImageContainer> container{{
        apk_path, library.view_begin, library.view_end}};
    library.owned = nhk::owned_image_mappings(all, container);
    if (library.owned.empty()) return fail("container-executable-ownership");
    library.load_base = view->load_base;
    return library;
}

struct Located {
    uintptr_t x = 0;
    uintptr_t y = 0;
    nhk::CodeSource x_source{};
    nhk::CodeSource y_source{};
    Words x_words{};
    Words y_words{};
    uintptr_t animation = 0;
    nhk::CodeSource animation_source{};
    Words animation_words{};
    uint64_t animation_owner_va = 0;
    uintptr_t magic = 0;
    nhk::CodeSource magic_source{};
    Words magic_words{};
    std::string container_path;
    uint64_t view_begin = 0;
    uint64_t view_end = 0;
    std::string dart_container_path;
    uint64_t dart_view_begin = 0;
    uint64_t dart_view_end = 0;
};

/*
 * The Dart snapshot stays useful after locate(): the object fields are rewritten long after the
 * container is found, so only the mapping metadata is retained and the few instruction words are
 * re-read from the APK on demand.
 */
struct DartLibrary {
    std::string path;
    uint64_t view_begin = 0;
    uint64_t view_end = 0;
    uint64_t load_base = 0;
    std::vector<nhk::elf::ProgramSegment> segments;
    std::vector<nhk::ExecutableMapping> owned;
};

std::optional<DartLibrary> g_dart;
struct RuntimeFeatures {
    std::optional<home_layout::features::desktop_title::ReturnedHeight> desktop_title;
    std::optional<home_layout::features::CapacityFeature> capacity;
    std::optional<home_layout::features::FolderClosedSize> closed_size;
    std::optional<home_layout::features::ReportFeature> report;
    std::optional<home_layout::features::shortcuts::Plan> shortcuts;
    std::optional<uint32_t> shortcut_menu;
    std::optional<home_layout::features::shortcut_actions::ShareApk> share_apk;
    std::optional<uint32_t> share_apk_click;
    std::optional<home_layout::features::shortcut_actions::Freeform> freeform_shortcut;
    std::optional<uint32_t> freeform_shortcut_click;
    std::optional<home_layout::haptic::Plan> recents_haptic;
    std::optional<home_layout::features::drawer::Plan> drawer;
    std::optional<home_layout::features::prestart::Plan> prestart;
    std::optional<home_layout::features::RecentPlan> recent;
    std::optional<home_layout::features::WidgetMoveFeature> widget_move;
    std::optional<home_layout::features::IndicatorMarginFeature> indicator_margin;
    std::optional<home_layout::features::IndicatorPolicyFeature> indicator_policy;
    std::optional<home_layout::features::IndicatorSlideFeature> indicator_slide;
    std::optional<home_layout::features::ColumnsFeature> columns;
    std::optional<home_layout::features::LayoutScalarFeature> dock_margin,folder_row;
    std::optional<home_layout::features::GridAutofitFeature> autofit;
    std::optional<home_layout::features::GridGeometryFeature> geometry;
    std::optional<home_layout::features::DockPositionFeature> dock_position;
    std::optional<home_layout::infinite_scroll::Plan> infinite;
    std::optional<home_layout::features::IconFeature> icon;
    std::optional<home_layout::features::DesktopIconFeature> desktop;
    std::optional<home_layout::features::ProgressIconFeature> progress;
    std::optional<home_layout::features::FolderCloseFeature> close;
    std::optional<home_layout::features::FolderReturnFeature> app_return;
    std::optional<home_layout::features::FolderPreviewReturnFeature> preview_return;
    std::optional<home_layout::features::FolderFeatures> folders;
    std::optional<home_layout::features::MediumFolderFeature> medium_folders;
    std::optional<home_layout::features::AnimationRatioFeature> ratio;
    std::optional<home_layout::features::AnimationMagicFeature> magic;
    std::optional<home_layout::features::WidgetScaleFeature> widget;
    std::optional<home_layout::features::DockTitleFeature> dock_title;
    std::optional<home_layout::features::CustomTitleFeature> custom_title;
    std::optional<home_layout::features::DrawerFontFeature> drawer_font;
};
RuntimeFeatures g_runtime_features;
home_layout::features::DockPositionFeature g_dock_position_feature{};
struct WidgetRouting {
    uintptr_t base;
    home_layout::features::WidgetScaleFeature feature;
};
std::shared_ptr<const WidgetRouting> g_widget_routing;
struct RecentRouting {uintptr_t base;home_layout::features::RecentPlan plan;};
std::shared_ptr<const RecentRouting> g_recent_routing;
const char* diagnostic_feature(size_t slot) {
    if(slot>=kDockPositionSlotBase&&slot<kDockPositionSlotBase+2)return "底栏图标水平边距";
    if(slot>=kInfiniteSlotBase&&slot<kInfiniteSlotBase+kInfiniteSlotCount)return "桌面无限滚动";
    if(slot==0)return "桌面列数";
    if(slot==1)return "桌面行数";
    if(slot==kConfigCaptureSlot)return "桌面行列配置读取";
    if(slot==kDockCaptureSlot)return "Dock 边距配置读取";
    static constexpr const char* knobs[]={"Dock 底部边距","文件夹图标行间距","桌面顶部边距","桌面底部边距",
        "桌面左右边距","桌面分页指示器底部边距","桌面搜索框底部边距","桌面搜索框宽度"};
    static_assert(std::size(knobs)==HC_LAYOUT_KNOB_COUNT);
    if(slot>=kKnobHookSlotBase&&slot<kKnobHookSlotBase+HC_LAYOUT_KNOB_COUNT)return knobs[slot-kKnobHookSlotBase];
    if(slot==kAnimationHookSlot)return "桌面动画时长比例";
    if(slot==kAnimationMagicSlot)return "桌面动画速度";
    if(slot==kIndicatorDotSlot)return "编辑模式分页指示器位置";
    if(slot>=kFolderGeometrySlotBase&&slot<kFolderGeometrySlotBase+5)return "文件夹归位坐标与桌面边距";
    if(slot>=kDropGeometrySlotBase&&slot<kDropGeometrySlotBase+2)return "图标拖放落点与桌面边距";
    if(slot==kTitleColorSlot)return "桌面图标标题颜色";
    if(slot==kDrawerTitleSlot||slot==kDrawerTitleHeightSlot)return "抽屉图标标题大小";
    if(slot==kDesktopTitleSlot||slot==kDesktopTitleHeightSlot)return "桌面图标标题大小";
    if(slot==kTitlePrefixSlot)return "隐藏新安装应用标题标记";
    if(slot==kTitleFolderNewSlot)return "隐藏文件夹新安装应用标记";
    if(slot==kTitleLightSlot)return "隐藏新安装应用高亮";
    if(slot==kTitleCustomSlot)return "自定义应用标题";
    if(slot==kCustomTitleDrawerSlot)return "自定义抽屉应用标题";
    if(slot>=kGadgetBridgeSlot&&slot<kGadgetBridgeSlot+3)return "小组件尺寸适配";
    if(slot>=kFolderLayoutSlotBase&&slot<kFolderLayoutSlotBase+8){
        static constexpr const char* names[]={"展开文件夹图标间距","展开文件夹内容宽度","展开文件夹左右边距",
            "展开文件夹内部边距","展开文件夹标题对齐","编辑文件夹标题对齐","展开文件夹全屏宽度","文件夹标题居中"};
        return names[slot-kFolderLayoutSlotBase];
    }
    if(slot>=kGridAutofitSlotBase&&slot<kGridAutofitSlotBase+2)return "桌面行列自适应";
    if(slot>=kFolderPreviewSlotBase&&slot<kFolderPreviewSlotBase+7)return "文件夹预览与关闭归位动画";
    if(slot==kFolderProbeSlot)return "文件夹归位目标观测";
    if(slot>=kBigFolderSizeSlotBase&&slot<kBigFolderSizeSlotBase+7)return "大文件夹尺寸缩放";
    if(slot==kBackGestureSlot||slot==kBackWindowSlot)return "返回手势区域高度与宽度";
    if(slot==kDockEditSlot)return "编辑桌面时的 Dock 显示";
    if(slot==kFolderTitleColorSlot)return "文件夹标题颜色";
    if(slot==kFolderTitleScaleSlot)return "文件夹标题大小";
    if(slot==kHomeTouchSlot)return "上滑手势触摸处理";
    if(slot==kBackTouchSlot)return "返回手势触摸处理";
    if(slot==kWorkspaceDoublePolicySlot||slot==kWorkspaceDoubleCallbackSlot)return "桌面双击手势";
    if(slot==kWorkspaceSceneSlot)return "桌面手势场景切换";
    if(slot>=kWorkspaceStatusSlotBase&&slot<kWorkspaceStatusSlotBase+3)return "桌面手势状态同步";
    if(slot>=kIconRenderSlotBase&&slot<kIconRenderSlotBase+6)return "普通图标缩放";
    if(slot==kNativeColumnsSlot||slot==kDartColumnsSlot)return "桌面列数";
    if(slot==kGridPersistSlot||slot==kLayoutSaveSlot)return "桌面行列设置保存";
    if(slot>=kProgressIconSlotBase&&slot<kProgressIconSlotBase+4)return "安装进度图标缩放";
    if(slot==kFolderIconScaleSlot)return "大小文件夹背景与预览缩放";
    if(slot>=kFolderAnimScaleSlotBase&&slot<kFolderAnimScaleSlotBase+kFolderAnimScaleSlotCount)return "文件夹关闭缩放动画";
    if(slot>=kWidgetScaleSlot&&slot<kWidgetScaleSlot+kWidgetScaleSlotCount)return "小组件缩放";
    if(slot>=kDockTitleModelSlotBase&&slot<kDockTitleModelSlotBase+2)return "Dock 显示应用标题";
    if(slot>=kFolderReturnScaleSlotBase&&slot<kFolderReturnScaleSlotBase+2)return "应用返回文件夹缩放动画";
    if(slot>=kRecentSlotBase&&slot<kRecentSlotBase+kRecentSlotCount){
        const auto routing=std::atomic_load_explicit(&g_recent_routing,std::memory_order_acquire);
        const auto index=slot-kRecentSlotBase;
        if(!routing||index>=routing->plan.sites.size())return "最近任务卡片参数项目未知";
        const auto& site=routing->plan.sites[index];
        using Action=home_layout::features::recent::Action;
        if(site.action==Action::Style||site.action==Action::FrameStyle)return "最近任务应用名称显示与文字样式";
        if(site.action==Action::ScaleReturn)return "最近任务横向与纵向卡片缩放";
        static constexpr const char* names[]={"最近任务卡片圆角大小","最近任务卡片标题高度","最近任务卡片标题偏移",
            "最近任务卡片动画速度","最近任务卡片高度","最近任务横向竖屏卡片缩放","最近任务横向横屏卡片缩放",
            "最近任务纵向卡片缩放","最近任务卡片文字大小","最近任务卡片文字颜色","最近任务小窗按钮背景颜色","最近任务隐藏图标","最近任务隐藏文本","最近任务划卡移除动画","最近任务上滑关闭卡片振动"};
        if(site.setting>=0&&size_t(site.setting)<std::size(names))return names[site.setting];
        return "最近任务卡片参数项目未知";
    }
    if(slot==kPrestartSlot)return "禁止应用预加载";
    if(slot>=kDrawerSearchSlot&&slot<kDrawerSearchSlot+2)return "隐藏抽屉搜索框";
    if(slot==kReportSlot)return "隐藏桌面信息上报提示";
    if(slot==kShortcutManagementSlot)return "桌面快捷方式管理";
    if (slot == kShortcutMenuSlot) return "桌面快捷菜单数量";
    if (slot == kShareApkSlot) return "长按分享应用";
    if (slot == kShareApkClickSlot) return "长按分享应用点击";
    if (slot == kFreeformShortcutSlot) return "长按小窗模式";
    if (slot == kFreeformShortcutClickSlot) return "长按小窗模式点击";
    if(slot>=kRecentsHapticSlotBase&&slot<kRecentsHapticSlotBase+7)return "最近任务卡片滑动振动";
    if(slot>=kFolderPreviewReturnSlotBase&&slot<kFolderPreviewReturnSlotBase+3)return "大文件夹预览归位动画";
    return "用途未知的原生挂钩";
}



bool g_runtime_features_scanned=false;
home_layout::BindingRetry g_dart_discovery_retry,g_knob_bind_retry,g_aux_bind_retry,g_scale_bind_retry,g_capture_bind_retry;
void reset_binding_retries(){
    g_dart_discovery_retry.reset();
    g_knob_bind_retry.reset();g_aux_bind_retry.reset();
    g_scale_bind_retry.reset();g_capture_bind_retry.reset();
}
bool g_first_render_features_scanned=false;
std::atomic_bool g_first_render_finished{false};

void report_layout_image_failure(const char *reason) {
    static std::atomic<const char *> previous{nullptr};
    if (previous.exchange(reason, std::memory_order_relaxed) != reason)
        __android_log_print(ANDROID_LOG_WARN, kTag,
            "layout Dart image rejected stage=%s; layout overrides remain inactive", reason);
}

std::optional<std::string> launcher_apk(const std::vector<nhk::FileMapping> &all) {
    std::optional<std::string> path;
    // HYOS can map either image without dl_iterate_phdr. Rust is often mapped
    // first, so waiting for the Dart index loses pre-init geometry setup. Both
    // discoveries use source device/inode + ZIP window + full ELF/live-header
    // validation; when both are present they must name the same APK generation.
    unsigned index=0;
    static std::atomic<const char *> previous[2]{};
    for(const char* name:{"libapp.so","libapp_launcher.so"}) {
        home_layout_engine::Image image{};
        home_layout_engine::ImageDiscoveryDiagnostic diagnostic;
        const bool found=home_layout_engine::FindImageFromMappedApks(name,&image,&diagnostic);
        if(previous[index++].exchange(diagnostic.reason,std::memory_order_relaxed)!=diagnostic.reason)
            __android_log_print(found?ANDROID_LOG_INFO:ANDROID_LOG_WARN,kTag,
                "layout image discovery library=%s stage=%s rows=%zu apks=%zu entries=%zu maps=%zu",
                name,diagnostic.reason,diagnostic.inventoryRows,diagnostic.apkCandidates,
                diagnostic.entryCandidates,diagnostic.imageMappings);
        if(!found)continue;
        bool present=false;
        for(const auto& m:all)if(m.executable&&!m.writable&&m.path==image.path
            &&m.inode==image.sourceInode&&uint64_t(makedev(m.device_major,m.device_minor))==image.sourceDevice
            &&m.file_offset>=image.apkEntryOffset
            &&m.file_offset-image.apkEntryOffset<image.fileViewBytes) {present=true;break;}
        if(!present){report_layout_image_failure("caller-inventory-changed");return {};}
        if(path&&*path!=image.path){report_layout_image_failure("mixed-Dart-Rust-containers");return {};}
        path=image.path;
    }
    return path;
}

uint64_t monotonic_ms();

bool ensure_dart_library(std::optional<Library>* opened = nullptr) {
    if (g_dart) return true;
    if (!g_first_render_discovery && !home_layout_engine::InLoaderCallback()
            && !g_dart_discovery_retry.due(monotonic_ms())) {
        return false;
    }
    std::ifstream maps("/proc/self/maps");
    if (!maps) { report_layout_image_failure("maps-open"); return false; }
    // launcher_apk still takes two fresh, independent full snapshots.
    const auto all = home_layout::launcher_apk_inventory(maps);
    if (all.empty()) { report_layout_image_failure("maps-no-apk-or-over-budget"); return false; }
    const auto path = launcher_apk(all);
    if (!path) return false;
    /*
     * Cheap gate before the expensive open: this is polled while the launcher starts, and
     * open_library() reads the whole 28 MB entry out of the APK before it can discover the window is
     * not mapped yet. An embedded library's first segment is mapped at the entry's own file offset.
     */
    const auto stored = nhk::zip_stored_entry(*path, "libapp.so");
    if (!stored) { report_layout_image_failure("Dart-stored-entry"); return false; }
    /*
     * Cheap gate before the expensive open: this is polled while the launcher starts, and
     * open_library() reads the whole 28 MB entry out of the APK before it can discover the window is
     * not mapped yet.
     *
     * The old check required a mapping whose file offset equals the entry's own start, which almost
     * never holds: an ELF segment with a non-zero p_offset maps at entry_start + p_offset, and ART
     * also splits mappings at page boundaries. Accept any mapping of this APK whose offset falls
     * inside the entry's span - the same condition open_library's window check applies later.
     */
    bool entry_mapped = false;
    for (const auto &mapping : all) {
        if (nhk::strip_deleted(mapping.path) != *path) continue;
        if (mapping.file_offset < stored->first
            || mapping.file_offset >= stored->first + stored->second) {
            continue;
        }
        entry_mapped = true;
        break;
    }
    if (!entry_mapped) {
        // Polled, so report once: a silent false here used to look exactly like "the image is not
        // loaded yet", and cost a whole debugging session (the probe never bound).
        static bool reported = false;
        if (!reported) {
            reported = true;
            __android_log_print(ANDROID_LOG_WARN, kTag,
                "layout dart entry mapped check failed: entry=%#llx size=%llu maps=%zu",
                static_cast<unsigned long long>(stored->first),
                static_cast<unsigned long long>(stored->second), all.size());
        }
        return false;
    }
    const char *reason = "container-unresolved";
    auto dart = open_library(*path, "libapp.so", all, &reason);
    if (!dart) { report_layout_image_failure(reason); return false; }
    DartLibrary retained;
    retained.path = dart->path;
    retained.view_begin = dart->view_begin;
    retained.view_end = dart->view_end;
    retained.load_base = dart->load_base;
    retained.segments = dart->segments;
    retained.owned = dart->owned;
    g_dart = std::move(retained);
    g_dart_container_path = g_dart->path;
    g_dart_view_begin = g_dart->view_begin;
    g_dart_view_end = g_dart->view_end;
    /*
     * Identity of the Dart image this process is running, reported so that static analysis material
     * can be checked against it instead of assumed. The launcher image changes under the module -
     * same versionName, new bytes - and yesterday's symbol table then describes functions that are
     * no longer there: an address can land inside a *different* function while still looking like a
     * plausible entry. Entry offset, entry size and the APK's own mtime are enough to tell the two
     * apart from logcat alone.
     */
    {
        struct stat apk {};
        const bool have_apk = stat(g_dart->path.c_str(), &apk) == 0;
        __android_log_print(ANDROID_LOG_INFO, kTag,
            "layout dart container base=%p entry=%#llx size=%#llx apk_size=%llu apk_mtime=%lld",
            reinterpret_cast<void *>(static_cast<uintptr_t>(g_dart->load_base)),
            static_cast<unsigned long long>(g_dart->view_begin),
            static_cast<unsigned long long>(g_dart->view_end - g_dart->view_begin),
            have_apk ? static_cast<unsigned long long>(apk.st_size) : 0ULL,
            have_apk ? static_cast<long long>(apk.st_mtime) : 0LL);
    }
    if (opened) *opened = std::move(dart);
    return true;
}

bool ensure_runtime_features(home_layout::FirstRenderInsets insets={},
        home_layout::EarlyScale scale=home_layout::EarlyScale::none,
        std::optional<Library> opened=std::nullopt, WidgetStartupCost* cost=nullptr) {
    // General discovery belongs to the worker. Only the first-render geometry
    // dependency subset may run before it under the same setup lease; this
    // executable-only pass does not decode symbols or enter Binder/dlsym.
    if(!g_dart||(home_layout_engine::InLoaderCallback()&&!g_first_render_discovery))return false;
    if(g_runtime_features_scanned)return true;
    if(g_first_render_discovery&&g_first_render_features_scanned)return true;
    const bool time_widgets=g_first_render_discovery &&
        (home_layout::early_widgets(scale)||scale==home_layout::EarlyScale::with_folders);
    const auto before_read=time_widgets ? monotonic_ms() : 0;
    const uint64_t length=g_dart->view_end-g_dart->view_begin;
    if(!length||length>kMaxLauncherImageBytes)return false;
    std::unique_ptr<std::byte[]> storage;
    std::span<const std::byte> image;
    if (opened) {
        // Reuse the same validated bytes while holding the setup lease. Ownership
        // ends with this scan, including early returns, before installation.
        if (!g_first_render_discovery || !home_layout::same_first_render_image(*opened, *g_dart)) {
            report_layout_image_failure("feature-container-changed");return false;
        }
        image = opened->bytes;
    } else {
        std::ifstream input(g_dart->path,std::ios::binary);
        if(!input){report_layout_image_failure("feature-container-open");return false;}
        storage=std::make_unique_for_overwrite<std::byte[]>(static_cast<size_t>(length));
        input.seekg(static_cast<std::streamoff>(g_dart->view_begin));
        input.read(reinterpret_cast<char*>(storage.get()),static_cast<std::streamsize>(length));
        if(input.gcount()!=static_cast<std::streamsize>(length)){
            report_layout_image_failure("feature-container-read");return false;
        }
        image = {storage.get(),static_cast<size_t>(length)};
    }
    const auto before_parse=time_widgets ? monotonic_ms() : 0;
    auto code=[&]{
        cold::Measure timer(cost ? &cost->scan_parse : nullptr);
        return home_layout::features::Code::parse(image);
    }();
    if(!code){
        // A structurally unsupported, identity-checked image is immutable. Do
        // not reread it once per binder/pass; generation reset permits retry.
        g_runtime_features={};g_runtime_features_scanned=true;reset_binding_retries();
        report_layout_image_failure("feature-executable-inventory");return true;
    }
    // First-frame dependencies are a small executable-only pass, without any
    // symbol/XZ lookup, Binder call or waiting on another worker. Delaying these
    // until the general bank is ready caches stock icon widgets and Dock offsets.
    if(g_first_render_discovery) {
        const auto parsed=time_widgets ? monotonic_ms() : 0;
        if (g_title_desktop_sp.load(std::memory_order_acquire)!=12
            || g_title_drawer_sp.load(std::memory_order_acquire)!=12) {
            g_runtime_features.desktop_title=home_layout::features::desktop_title::resolve(*code);
        }
        auto resolve_widgets=[&] {
            const auto begin=time_widgets ? monotonic_ms() : 0;
            {
                cold::Measure timer(cost ? &cost->scan_widgets : nullptr);
                g_runtime_features.widget=home_layout::features::widget_scale_feature(*code);
            }
            const auto end=time_widgets ? monotonic_ms() : 0;
            if(before_read && before_read<=before_parse && before_parse<=parsed && parsed<=begin && begin<=end)
                __android_log_print(ANDROID_LOG_INFO,kTag,
                    "first-render widget scan reused=%d read=%llu parse=%llu prior=%llu widget=%llu ms",
                    int(opened.has_value()),
                    static_cast<unsigned long long>(before_parse-before_read),
                    static_cast<unsigned long long>(parsed-before_parse),
                    static_cast<unsigned long long>(begin-parsed),
                    static_cast<unsigned long long>(end-begin));
        };
        if(home_layout::early_widgets(scale)) {
            // Same complete dispatch/closure/allocation proof as the general bank.
            resolve_widgets();
            __android_log_print(ANDROID_LOG_INFO,kTag,"first-render widget builders=%zu",
                g_runtime_features.widget ? g_runtime_features.widget->builders.size() : size_t{0});
            if(!home_layout::early_icons(scale)) {
                g_first_render_features_scanned=true;
                return true;
            }
        }
        if(g_capacity_requested.load(std::memory_order_acquire))
            g_runtime_features.capacity=home_layout::features::capacity_feature(*code);
        if(g_knobs[6].requested.load(std::memory_order_relaxed)||g_knobs[7].requested.load(std::memory_order_relaxed)) {
            g_runtime_features.indicator_policy=home_layout::features::indicator_policy_feature(*code);
            g_runtime_features.indicator_slide=home_layout::features::indicator_slide_feature(*code);
        }
        if(!insets || insets.dock_bottom || insets.dock_horizontal) {
            cold::Measure timer(cost ? &cost->scan_icons : nullptr);
            g_runtime_features.icon=home_layout::features::icon_feature(*code);
        }
        if(g_runtime_features.icon && !home_layout::early_icons(scale) && (!insets || insets.dock_bottom)) {
            cold::Measure timer(cost ? &cost->scan_margin : nullptr);
            g_runtime_features.dock_margin=home_layout::features::layout_scalar_feature(
                *code,g_runtime_features.icon->current,true);
        }
        if(insets) {
            if(insets.workspace)
                g_runtime_features.geometry=home_layout::features::grid_geometry_feature(*code);
            if(insets.dock_horizontal && g_runtime_features.icon)
                g_runtime_features.dock_position=home_layout::features::dock_position_feature(
                    *code,g_runtime_features.icon->current);
            g_first_render_features_scanned=true;
            __android_log_print(ANDROID_LOG_INFO,kTag,"first-render insets workspace=%d dock=%d margin=%d",
                bool(g_runtime_features.geometry),bool(g_runtime_features.dock_position),bool(g_runtime_features.dock_margin));
            return true;
        }
        if(g_runtime_features.icon) {
            const auto& icon=*g_runtime_features.icon;
            {
                cold::Measure timer(cost ? &cost->scan_desktop : nullptr);
                g_runtime_features.desktop=home_layout::features::desktop_icon_feature(*code,icon);
                if(g_runtime_features.desktop)g_runtime_features.progress=home_layout::features::progress_icon_feature(*code,icon,*g_runtime_features.desktop);
            }
            if(home_layout::early_icons(scale)) {
                // Keep the full AppIcon, desktop, hotseat and progress checks.
                // Any requested widget was checked in this same image above.
                g_first_render_features_scanned=true;
                __android_log_print(ANDROID_LOG_INFO,kTag,"first-render icons desktop=%d progress=%d",
                    bool(g_runtime_features.desktop),bool(g_runtime_features.progress));
                return true;
            }
            {
                cold::Measure timer(cost ? &cost->scan_dock : nullptr);
                g_runtime_features.dock_position=home_layout::features::dock_position_feature(*code,icon.current);
            }
            cold::Measure timer(cost ? &cost->scan_folders : nullptr);
            g_runtime_features.medium_folders=home_layout::features::medium_folder_feature(*code,icon.current);
            g_runtime_features.closed_size=home_layout::features::folder_closed_size(*code);
            home_layout::features::FolderFeatures folders;
            if(home_layout::features::resolve_folders(*code,icon.current,folders))
                g_runtime_features.folders=folders;
            g_runtime_features.close=home_layout::features::folder_close_feature(*code,icon);
            g_runtime_features.app_return=home_layout::features::folder_return_feature(*code,icon);
        }
        if(g_runtime_features.icon&&__atomic_load_n(&hc_title_custom_enabled,__ATOMIC_ACQUIRE)) {
            g_runtime_features.dock_title=home_layout::features::dock_title_feature(*code);
            if(g_runtime_features.dock_title)g_runtime_features.custom_title=home_layout::features::custom_title_feature(*code,*g_runtime_features.icon,*g_runtime_features.dock_title);
        }
        // Folder dimension objects and Observer widgets are cached during the
        // same first layout as ordinary icons. A worker-only hook can install
        // successfully while every already-created object keeps stock sizes.
        resolve_widgets();
        if(g_drawer_search_requested.load(std::memory_order_acquire))
            g_runtime_features.drawer=home_layout::features::drawer::resolve(*code);
        if(__atomic_load_n(&hc_native_columns_request,__ATOMIC_ACQUIRE)&1u){
            if(g_runtime_features.icon)
                g_runtime_features.columns=home_layout::features::columns_feature(*code,g_runtime_features.icon->current);
            g_runtime_features.autofit=home_layout::features::grid_autofit_feature(*code);
        }
        if(g_knobs[2].requested.load(std::memory_order_relaxed)
            ||g_knobs[3].requested.load(std::memory_order_relaxed)
            ||g_knobs[4].requested.load(std::memory_order_relaxed)) {
            cold::Measure timer(cost ? &cost->scan_geometry : nullptr);
            g_runtime_features.geometry=home_layout::features::grid_geometry_feature(*code);
        }
        g_first_render_features_scanned=true;
        __android_log_print(ANDROID_LOG_INFO,kTag,"first-render executable discovery icon=%d desktop=%d margin=%d drawer=%d folders=%d widget=%d columns=%d autofit=%d workspace=%d; no private-symbol lookup or IPC",
            bool(g_runtime_features.icon),bool(g_runtime_features.desktop),bool(g_runtime_features.dock_margin),bool(g_runtime_features.drawer),
            bool(g_runtime_features.folders),bool(g_runtime_features.widget),bool(g_runtime_features.columns),bool(g_runtime_features.autofit),bool(g_runtime_features.geometry));
        return true;
    }
    RuntimeFeatures found;
    found.desktop_title=home_layout::features::desktop_title::resolve(*code);
    found.capacity=home_layout::features::capacity_feature(*code);
    found.drawer=home_layout::features::drawer::resolve(*code);
    found.report=home_layout::features::report_feature(*code);
    found.shortcuts=home_layout::features::shortcuts::resolve(*code);
    found.shortcut_menu = home_layout::features::shortcut_menu::resolve(*code);
    found.share_apk = home_layout::features::shortcut_actions::resolve_share_apk(*code);
    if (found.share_apk)
        found.share_apk_click = home_layout::features::shortcut_actions::resolve_share_apk_click(*code);
    found.freeform_shortcut = home_layout::features::shortcut_actions::resolve_freeform(*code);
    if (found.freeform_shortcut)
        found.freeform_shortcut_click = home_layout::features::shortcut_actions::resolve_freeform_click(*code);
    found.recents_haptic=home_layout::haptic::resolve(*code);
    found.prestart=home_layout::features::prestart::resolve(*code);
    const char* recent_failure=nullptr;
    found.recent=home_layout::features::recent::resolve(*code,&recent_failure);
    found.widget_move=home_layout::features::widget_move_feature(*code);
    found.indicator_margin=home_layout::features::indicator_margin_feature(*code);
    found.indicator_policy=home_layout::features::indicator_policy_feature(*code);
    found.indicator_slide=home_layout::features::indicator_slide_feature(*code);
    found.infinite=home_layout::infinite_scroll::resolve(*code);
    found.autofit=home_layout::features::grid_autofit_feature(*code);
    found.geometry=home_layout::features::grid_geometry_feature(*code);
    found.icon=home_layout::features::icon_feature(*code);
    if(found.icon) {
        found.desktop=home_layout::features::desktop_icon_feature(*code,*found.icon);
        if(found.desktop)found.progress=home_layout::features::progress_icon_feature(*code,*found.icon,*found.desktop);
        found.close=home_layout::features::folder_close_feature(*code,*found.icon);
        found.app_return=home_layout::features::folder_return_feature(*code,*found.icon);
        found.drawer_font=home_layout::features::drawer_font_feature(*code,*found.icon);
        home_layout::features::FolderFeatures folders;
        if(home_layout::features::resolve_folders(*code,found.icon->current,folders))found.folders=folders;
        found.medium_folders=home_layout::features::medium_folder_feature(*code,found.icon->current);
        found.closed_size=home_layout::features::folder_closed_size(*code);
        if(found.folders)found.preview_return=home_layout::features::folder_preview_return_feature(*code,*found.folders,*found.icon);
        if(!found.preview_return&&found.medium_folders) {
            home_layout::features::FolderFeatures observed;
            observed.current=found.icon->current;observed.preview_builder=found.medium_folders->preview;
            found.preview_return=home_layout::features::folder_preview_return_feature(*code,observed,*found.icon);
        }
    }
    const uint32_t grid_config=found.geometry?found.geometry->current:found.icon?found.icon->current:0;
    if(grid_config&&(!found.icon||found.icon->current==grid_config)) {
        found.columns=home_layout::features::columns_feature(*code,grid_config);
        found.dock_margin=home_layout::features::layout_scalar_feature(*code,grid_config,true);
        found.dock_position=home_layout::features::dock_position_feature(*code,grid_config);
        found.folder_row=home_layout::features::layout_scalar_feature(*code,grid_config,false);
    }
    found.ratio=home_layout::features::animation_ratio_feature(*code);
    found.magic=home_layout::features::animation_magic_feature(*code);
    found.widget=home_layout::features::widget_scale_feature(*code);
    found.dock_title=home_layout::features::dock_title_feature(*code);
    if(found.icon&&found.dock_title)found.custom_title=home_layout::features::custom_title_feature(*code,*found.icon,*found.dock_title);
    __android_log_print(found.recent?ANDROID_LOG_INFO:ANDROID_LOG_WARN,kTag,
        "recents executable contracts available=%d sites=%zu reason=%s; unique producer/consumer/allocator graph without symbols",
        bool(found.recent),found.recent?found.recent->sites.size():0,recent_failure?recent_failure:"ready");
    g_runtime_features=std::move(found);
    g_runtime_features_scanned=true;
    reset_binding_retries(); // A newly completed executable inventory supersedes pending admission.
    __android_log_print(ANDROID_LOG_INFO,kTag,
        "layout executable feature bank candidates=%zu icon=%d desktop=%d progress=%d folder=%d close=%d return=%d ratio=%d magic=%d widget=%d dock_title=%d drawer_font=%d autofit=%d geometry=%d dock_margin=%d folder_row=%d columns=%d indicator_policy=%d indicator_slide=%d indicator_margin=%d widget_move=%d; scope=object-scale/animation/dock-title/drawer-font/workspace, unique linked contracts without symbols",
        code->functions().size(),bool(g_runtime_features.icon),bool(g_runtime_features.desktop),
        bool(g_runtime_features.progress),bool(g_runtime_features.folders),bool(g_runtime_features.close),
        bool(g_runtime_features.app_return),bool(g_runtime_features.ratio),bool(g_runtime_features.magic),bool(g_runtime_features.widget),
        bool(g_runtime_features.dock_title),bool(g_runtime_features.drawer_font),
        bool(g_runtime_features.autofit),bool(g_runtime_features.geometry),
        bool(g_runtime_features.dock_margin),bool(g_runtime_features.folder_row),bool(g_runtime_features.columns),
        bool(g_runtime_features.indicator_policy),bool(g_runtime_features.indicator_slide),bool(g_runtime_features.indicator_margin),
        bool(g_runtime_features.widget_move));
    // Keep only immutable numeric contracts. The complete code inventory and
    // APK snapshot are released here, rather than retained for every refresh.
    return true;
}

std::optional<uint64_t> dart_file_offset(uint64_t va, size_t count) {
    if (!g_dart) return {};
    for (const auto &segment : g_dart->segments) {
        if (segment.type != nhk::elf::kProgramTypeLoad || va < segment.vaddr) continue;
        const uint64_t delta = va - segment.vaddr;
        if (delta > segment.filesz || count > segment.filesz - delta) continue;
        return segment.offset + delta;
    }
    return {};
}

/* Instruction words of a Dart function, read from the APK entry the image is mapped from. */
bool dart_words(uint32_t va, size_t count, std::vector<uint32_t> &out) {
    if (!g_dart || va == 0 || count == 0) return false;
    for (size_t attempt : {count, size_t{32}, size_t{24}, size_t{16}}) {
        if (attempt > count) continue;
        const auto file = dart_file_offset(va, attempt * 4);
        if (!file || g_dart->view_begin > UINT64_MAX - *file) continue;
        std::ifstream apk(g_dart->path, std::ios::binary);
        if (!apk) return false;
        out.assign(attempt, 0);
        apk.seekg(static_cast<std::streamoff>(g_dart->view_begin + *file));
        apk.read(reinterpret_cast<char *>(out.data()),
            static_cast<std::streamsize>(out.size() * 4));
        if (apk.gcount() == static_cast<std::streamsize>(out.size() * 4)) return true;
    }
    return false;
}

/*
 * Slurp one whole Dart function into memory for scanning. `dart_words` reopens the APK per
 * call, which is fine for a handful of words but not for the instruction sweeps the Gadget
 * anchor search runs -- a single miss would cost hundreds of reads.
 *
 * `bytes` is a length in bytes, the same unit the function spans are expressed in, and the
 * result holds one entry per instruction. Mixing the two up here is invisible for a short body
 * and catastrophic for a long one: passing a byte count where a word count was expected made the
 * read ask for four times the range, which runs off the end of the mapped APK and fails the
 * whole read -- so the scan reported "not found" for functions that are present and unchanged.
 * The size comes from the symbol table rather than a literal, so a launcher OTA that grows or
 * shrinks the body is followed instead of silently truncating the scan.
 */
bool dart_function_words(uint32_t va, uint32_t bytes, std::vector<uint32_t> &out) {
    if (!g_dart || va == 0 || bytes < 4 || bytes > (1u << 20) || (bytes & 3) != 0) return false;
    const size_t words = bytes / 4;
    const auto file = dart_file_offset(va, bytes);
    if (!file || g_dart->view_begin > UINT64_MAX - *file) return false;
    std::ifstream apk(g_dart->path, std::ios::binary);
    if (!apk) return false;
    out.assign(words, 0);
    apk.seekg(static_cast<std::streamoff>(g_dart->view_begin + *file));
    apk.read(reinterpret_cast<char *>(out.data()),
        static_cast<std::streamsize>(out.size() * 4));
    return apk.gcount() == static_cast<std::streamsize>(out.size() * 4);
}

/*
 * Bind a Dart image VA to its runtime address, code source and instruction words. This is only used
 * for the two capture trampolines: the geometry fields no longer need a hook.
 */
bool bind_dart_target(uint32_t va, uintptr_t &address, nhk::CodeSource &source, Words &words) {
    if (!g_dart || va == 0 || g_dart->load_base > UINTPTR_MAX - va) return false;
    const auto file = dart_file_offset(va, sizeof(Words));
    if (!file || g_dart->view_begin > UINT64_MAX - *file) return false;
    address = static_cast<uintptr_t>(g_dart->load_base + va);
    const auto origin = nhk::source_at(g_dart->owned, address, sizeof(Words));
    if (!origin || origin->file_offset != g_dart->view_begin + *file) return false;
    std::ifstream apk(g_dart->path, std::ios::binary);
    if (!apk) return false;
    std::array<std::byte, sizeof(Words)> bytes{};
    apk.seekg(static_cast<std::streamoff>(g_dart->view_begin + *file));
    apk.read(reinterpret_cast<char *>(bytes.data()), static_cast<std::streamsize>(bytes.size()));
    if (apk.gcount() != static_cast<std::streamsize>(bytes.size())) return false;
    source = *origin;
    std::memcpy(words.data(), bytes.data(), sizeof(Words));
    return true;
}

bool bl_target(uint32_t word, uint32_t pc, uint32_t *target);

/*
 * Run-time anchor search over a Dart function body.
 *
 * Every position the layout hooks need is derived here instead of being written down: sizes
 * come from the symbol table's own ordering, callee addresses from the names it carries. A
 * site is reported only when exactly one instruction run matches. Zero matches means the
 * launcher reshaped that code, several means the shape does not identify it, and both decline
 * the hook rather than fall back to a remembered number -- a mis-bound splice replaces working
 * launcher code with ours, which is strictly worse than leaving the feature off.
 */
namespace dartscan {

/* Some reported sizes are partial (LauncherIndicatorState.build), but the next function in
 * the complete symbol table is a stronger bound than the next whitelisted target. Oversized,
 * unaligned or missing spans are declined: clamping them would allow a partial view to claim
 * uniqueness, or growing a short span would inspect another function's receiver. */
constexpr uint32_t kMaxScanBytes = 0x4000;

bool function_span(uint32_t va, uint32_t *out_size) {
    if (va == 0 || out_size == nullptr) return false;
    uint32_t span = 0;
    if (!home_layout_engine::HomeLayoutEngineSymbolSpan(va, &span)) return false;
    if (span < 4 || span > kMaxScanBytes || (span & 3)) return false;
    *out_size = span;
    return true;
}

/* The single offset at which `seq` occurs verbatim. Several occurrences are a failure. */
bool unique_sequence(const std::vector<uint32_t> &body, const uint32_t *seq, size_t count,
    uint32_t *offset) {
    if (seq == nullptr || count == 0 || body.size() < count) return false;
    size_t found = SIZE_MAX;
    for (size_t i = 0; i + count <= body.size(); ++i) {
        if (!std::equal(seq, seq + count, body.begin() + static_cast<long>(i))) continue;
        if (found != SIZE_MAX) return false;
        found = i;
    }
    if (found == SIZE_MAX) return false;
    if (offset != nullptr) *offset = static_cast<uint32_t>(found) * 4;
    return true;
}


bool body(uint32_t va, std::vector<uint32_t> &words) {
    uint32_t span = 0;
    return function_span(va, &span) && dart_function_words(va, span, words);
}
// Allocator identity is its class/size tag, not an old relative BL encoding.
[[maybe_unused]] bool tagged_call(uint32_t va, uint32_t first, uint32_t second, uint32_t *factory) {
    std::vector<uint32_t> code;
    if (!body(va, code)) return false;
    size_t hits = 0; uint32_t result = 0;
    for (size_t i = 0; i < code.size(); ++i) {
        uint32_t target = 0; std::vector<uint32_t> tag;
        if (bl_target(code[i], va + static_cast<uint32_t>(i * 4), &target)
            && dart_words(target, 2, tag) && tag[0] == first && tag[1] == second) {
            ++hits; result = target;
        }
    }
    if (hits != 1) return false;
    if (factory) *factory = result;
    return true;
}

} // namespace dartscan

/* Resolve the original indicator owner's Insets initialization, not a shared Flutter
 * getter or a stored RVA. The original factory BL stays before the splice: its Dart
 * return PC and GC roots are unchanged. Prove the freshly allocated Insets is carried
 * in a decoded GC-root local into the original Container; do not modify a pool constant or the
 * workspace/Dock geometry. Both capsule and dots are below that same Container.
 * Splice AFTER the bottom store: its scalar source is shared with the original animation and
 * inner Container height, so it must remain pristine throughout the whole build. */
[[maybe_unused]] bool capsule_wrapper_layout_compatible(uint32_t workspace_va, uint32_t,
    uint32_t *caller_va, uint32_t *edge_cid = nullptr,hc::indicator::InsetsLayout* layout=nullptr) {
    if (!caller_va) return false;
    uint32_t workspace = 0, deflate = 0, capsule = 0, unused = 0;
    if (!home_layout_engine::HomeLayoutEngineFindSymbol("Workspace._createIndicator", &workspace, &unused)
        || workspace != workspace_va
        || !home_layout_engine::HomeLayoutEngineFindSymbol("_CapsuleIndicatorState.build", &capsule, &unused)
        || !home_layout_engine::HomeLayoutEngineFindSymbol("EdgeInsets.deflateRect", &deflate, &unused)) return false;
    home_dynamic::Body deflate_body;hc::indicator::InsetsLayout insets;
    if(!dartscan::body(deflate,deflate_body)||!hc::indicator::inset_fields(deflate_body,insets.field))return false;
    // Dart assigns class IDs and isolate slots anew in each AOT image. Decode
    // the original allocator tag, retaining allocation size/flags and direct-B
    // allocator shape; the Insets stores and final Container establish identity.
    const auto allocation_tag = [](uint32_t factory, uint32_t shape, uint32_t &cid,uint32_t* size=nullptr) {
        std::vector<uint32_t> tag;
        if (!dart_words(factory, 3, tag)
            || (tag[0] & 0xffe0001fu) != 0xd2800002u
            || (tag[1] & 0xffe0001fu) != 0xf2a00002u
            || (tag[2] & 0xfc000000u) != 0x14000000u) return false;
        const uint32_t header = ((tag[0] >> 5) & 0xffffu)
            | (((tag[1] >> 5) & 0xffffu) << 16);
        cid = (header >> 12) & 0xfffffu;
        const uint32_t bytes=((header>>8)&15)*16;
        if(size)*size=bytes;
        return (header&255)==(shape&255)&&bytes>=((shape>>8)&15)*16&&cid!=0;
    };
    std::vector<uint32_t> code;
    if (!dartscan::body(workspace, code)) return false;
    // Obtain the Container constructor from its allocation/argument run in the
    // named capsule builder. A decoded but unrelated BL is not a consumer proof.
    std::vector<uint32_t> capsule_code;
    if (!dartscan::body(capsule, capsule_code)) return false;
    uint32_t container_constructor = 0, container_identity = 0; size_t constructors = 0;
    for (size_t i = 0; i < capsule_code.size(); ++i) {
        uint32_t factory = 0, cid = 0;
        if (!bl_target(capsule_code[i], capsule + static_cast<uint32_t>(i * 4), &factory)
            || !allocation_tag(factory, 0x41c, cid)) continue;
        for (size_t j = i + 1; j < capsule_code.size() && j < i + 24; ++j) {
            uint32_t target = 0;
            if (!bl_target(capsule_code[j], capsule + static_cast<uint32_t>(j * 4), &target)) continue;
            if (j >= 3 && capsule_code[j - 3] == 0xaa0003e1) {
                container_constructor = target; container_identity = cid; ++constructors;
            }
            break; // Only the allocation's direct constructor, never a later call.
        }
    }
    if (constructors != 1) return false;
    size_t hits = 0; uint32_t patch = 0;hc::indicator::InsetsLayout accepted;
    for (size_t i = 1; i + 10 <= code.size(); ++i) {
        using namespace home_dynamic;uint32_t factory = 0, cid = 0,size=0;
        if (!stx(code[i],29,0)||!ldd(code[i+4],29,0)
            ||!std_(code[i+5],0,0)||imm9(code[i+5])!=insets.field[3]||!ux(code[i+6],26,1)
            || !bl_target(code[i - 1], workspace + static_cast<uint32_t>((i - 1) * 4), &factory)
            || !allocation_tag(factory, 0x31c, cid,&size)) continue;
        unsigned zeroes=0;
        for(unsigned field=0;field<3;++field)for(unsigned at=1;at<=3;++at)
            if(stx(code[i+at],0,31)&&imm9(code[i+at])==insets.field[field])zeroes|=1u<<field;
        if(zeroes!=7)continue;
        size_t begin=0,end=code.size();
        for(size_t at=0;at+2<i;++at)
            if(code[at]==kDartPrologue&&code[at+1]==0xaa0f03fdu)begin=at;
        for(size_t at=i+1;at+1<code.size();++at)
            if(code[at]==kDartPrologue&&code[at+1]==0xaa0f03fdu){end=at;break;}
        const Body owner(code.begin()+begin,code.begin()+end);
        if(!frame_slot(owner,imm9(code[i]))||!frame_slot(owner,imm9(code[i+4])))continue;
        auto candidate=insets;candidate.cid=cid;candidate.size=size;
        candidate.root=imm9(code[i]);candidate.source=imm9(code[i+4]);
        if(!candidate.usable()||candidate.root==candidate.source)continue;
        size_t owners = 0;
        for (size_t j = i + 7; j + 8 <= end; ++j) {
            // Replacing the decoded GC root would invalidate this owner chain.
            if(stx(code[j],29,rd(code[j]))&&imm9(code[j])==candidate.root)break;
            uint32_t container_factory = 0, constructor = 0, container_cid = 0;
            if (j < 4||!ldx(code[j],29,30)||imm9(code[j])!=candidate.root
                ||code[j+1]!=0xa900c1feu||!ldx(code[j+2],29,16)||!frame_slot(owner,imm9(code[j+2]))
                ||code[j+3]!=0xf90001f0u||code[j+4]!=0xaa0003e1u
                ||!stx(code[j-3],29,0)||!frame_slot(owner,imm9(code[j-3]))
                || !bl_target(code[j - 4], workspace + static_cast<uint32_t>((j - 4) * 4), &container_factory)
                || !allocation_tag(container_factory, 0x41c, container_cid)
                || container_cid != container_identity
                || !bl_target(code[j + 7], workspace + static_cast<uint32_t>((j + 7) * 4), &constructor)
                || constructor != container_constructor) continue;
            ++owners;
        }
        // Prove the four displaced instructions immediately AFTER the original
        // bottom store. The conditional branch is within the same owning body;
        // its original Dart calls/GC return PCs remain outside the patch window.
        if (i + 10 > code.size() || (code[i + 7] & 0xffc003ffu) != 0xf9400021u
            || code[i + 8] != 0x6b16003fu
            || (code[i + 9] & 0xff00001fu) != 0x54000001u) continue;
        const int32_t branch_words = static_cast<int32_t>(code[i + 9] << 8) >> 13;
        const int64_t destination = static_cast<int64_t>(i + 9) + branch_words;
        if (destination < static_cast<int64_t>(i + 10)
            || destination >= static_cast<int64_t>(end)) continue;
        if (owners == 1) { ++hits;accepted=candidate; patch = workspace + static_cast<uint32_t>((i + 6) * 4); }
    }
    if (hits != 1) return false;
    *caller_va = patch;
    if (edge_cid) *edge_cid = accepted.cid;
    if(layout)*layout=accepted;
    return true;
}

/*
 * Locate a set of instruction runs inside a Dart body and require every one of them.
 *
 * The runs are what these hooks have always compared against; what changed is where they are
 * looked for. Each used to carry a fixed offset, and the same run appears at a different offset
 * in every one of these bodies -- 0x18 in the empty-grid delegate, 0x7b4 in the occupied one --
 * so a fixed offset identifies a function, not a site, and silently matches the wrong code
 * once the launcher reorganises the bodies. Scanning also removes the need to assert the
 * reported symbol size, which is shorter than the real body for two of these functions and so
 * would truncate the scan before it reached the last run.
 */
[[maybe_unused]] static bool require_runs(uint32_t va, const std::vector<std::pair<const uint32_t *, size_t>> &runs,
    size_t patch_run, size_t patch_word, uint32_t *patch_offset) {
    uint32_t span = 0;
    if (!dartscan::function_span(va, &span)) return false;
    std::vector<uint32_t> body;
    if (!dart_function_words(va, span, body)) return false;
    if (!patch_offset || patch_run >= runs.size()) return false;
    uint32_t candidate = 0;
    for (size_t i = 0; i < runs.size(); ++i) {
        const auto &run = runs[i];
        uint32_t at = 0;
        if (!dartscan::unique_sequence(body, run.first, run.second, &at)) return false;
        if (i == patch_run) {
            if (patch_word >= run.second) return false;
            candidate = at + static_cast<uint32_t>(patch_word * 4);
        }
    }
    if (candidate + 16 > span) return false;
    *patch_offset = candidate;
    return true;
}

#define HC_RUN(name) std::make_pair(static_cast<const uint32_t *>(name), std::size(name))

bool workspace_geometry_code_compatible(uint32_t va,bool occupied,uint32_t *patch_offset) {
    std::vector<uint32_t> body;home_dynamic::GeometryFrame frame;uint32_t patch=0;
    if(!patch_offset || !dartscan::body(va,body) || !home_dynamic::workspace_frame(body,occupied,frame,patch))return false;
    g_geometry_frame[occupied?1:0]=frame;*patch_offset=patch;return true;
}

bool hotseat_geometry_code_compatible(uint32_t va,uint32_t *patch_offset) {
    std::vector<uint32_t> body;home_dynamic::GeometryFrame frame;uint32_t patch=0;
    if(!patch_offset || !dartscan::body(va,body) || !home_dynamic::hotseat_frame(body,frame,patch))return false;
    g_geometry_frame[2]=frame;*patch_offset=patch;return true;
}

bool bind_target(const Library &library, uint64_t va, uintptr_t &address,
    nhk::CodeSource &source, Words &words) {
    const auto at = library.at(va);
    const auto file = library.file_offset(va, sizeof(Words));
    if (!at || !file) return false;
    const auto origin = library.source(*at);
    if (!origin || nhk::add_overflows(library.view_begin, *file)
        || origin->file_offset != library.view_begin + *file) return false;
    address = *at;
    source = *origin;
    std::memcpy(words.data(), library.bytes.data() + *file, sizeof(Words));
    return true;
}

bool bind_animation_consumer(Located &located) {
    if (located.animation != 0) return true;
    if (!g_dart) return false; // The executable Dart producer/API graph is the admission gate.
    /*
     * Prefer the shared ratio entry over the flight-only accessor: the app-open move blends the
     * icon flight with Folme spring, blur and wallpaper timings that all read the same upstream,
     * and replacing only the flight's share lets the rest run ahead or behind it. Follow its
     * actual BL through the shared getter to the Rust API's double unbox/return. Missing or
     * ambiguous linkage declines this feature instead of falling back to a name-only match.
     */
    if(!ensure_runtime_features()||!g_runtime_features.ratio)
        return layout_contract_declined(2,20,"flight/API linkage or double-return feature missing or ambiguous");
    const auto& feature=*g_runtime_features.ratio;
    const uint32_t flight=feature.flight,api=feature.api,source=feature.source;
    if(!bind_dart_target(source,located.animation,located.animation_source,located.animation_words))return false;
    __android_log_print(ANDROID_LOG_INFO,kTag,"animation ratio feature resolved source=%#x flight=%#x api=%#x; linked double-return chain",source,flight,api);
    return true;
}

/*
 * The gear-derived duration factor, the second animation boundary. App open/close responds to this
 * value and not to the ratio above: the window springs scale 1:1 with it (measured through the
 * official three gears), so replacing its result is what puts open/close on the custom rate. Both
 * boundaries are "1.0 = nominal duration" doubles and share the one published value.
 */
bool bind_magic_consumer(Located &located) {
    if (located.magic != 0) return true;
    if (!g_dart) return false;
    if(!ensure_runtime_features()||!g_runtime_features.magic)
        return layout_contract_declined(3,20,"animation gear branches, scalar spill or final multiplier feature missing or ambiguous");
    const uint32_t va=g_runtime_features.magic->magic;
    if (!bind_dart_target(va, located.magic, located.magic_source, located.magic_words)
        || located.magic_words[0] != kDartPrologue) {
        located.magic = 0;
        return layout_contract_declined(3,20,"animation gear branches, scalar spill or final multiplier feature missing or ambiguous");
    }
    __android_log_print(ANDROID_LOG_INFO, kTag,
        "animation magic feature resolved target=%p va=%#x; gear producers/branches/multiplier/return verified without symbols",
        reinterpret_cast<void *>(located.magic), va);
    return true;
}

bool stable_back_read(const Slot &slot, Words &words) {
    nhk::SourceWordOps source{slot.address, slot.source};
    nhk::CodePage before{}, after{};
    const auto size = sizeof(words);
    return source.Page(slot.address, size, before) && (before.protection & PROT_EXEC)
        && nhk::safe_read(slot.address, std::as_writable_bytes(std::span(&words, 1)))
        && source.Page(slot.address, size, after) && (after.protection & PROT_EXEC)
        && before.begin == after.begin && before.size == after.size;
}

const std::vector<size_t> &back_region_order() {
    static const std::vector<size_t> order{kBackGestureSlot, kBackWindowSlot};
    return order;
}

struct BackImageIdentity {
    uint64_t load_base;
    uint32_t device_major;
    uint32_t device_minor;
    uint64_t inode;
    uint64_t container_offset;
    bool operator==(const BackImageIdentity &) const = default;
};
std::optional<BackImageIdentity> g_back_image;
bool g_back_image_supported = false;

bool bind_back_regions(const Library &library) {
    auto &core = g_slots[kBackGestureSlot];
    auto &window = g_slots[kBackWindowSlot];
    if (core.backend_owned || window.backend_owned || nhk::slot_has_pending(core)
            || nhk::slot_has_pending(window)) {
        return core.address != 0 && window.address != 0;
    }

    const auto &mapping = library.owned.front();
    const BackImageIdentity identity{library.load_base, mapping.device_major,
        mapping.device_minor, mapping.inode, library.view_begin};
    if (g_back_image == identity) return g_back_image_supported;
    g_back_image = identity;
    g_back_install_retry.reset();
    g_back_image_supported = false;
    core = {};
    window = {};

    const auto image = home_layout::elf_targets::parse(library.bytes);
    if (!image) return false;
    const auto core_shape = home_layout::resolve_back_gesture(*image);
    const auto window_shape = home_layout::resolve_back_window(*image);
    Slot core_target{}, window_target{}, update{};
    if (!core_shape || !window_shape || core_shape->paired_screen != window_shape->absolute_rect
            || core_shape->splice == window_shape->splice
            || !bind_target(library, core_shape->splice, core_target.address,
                core_target.source, core_target.original_words)
            || !bind_target(library, window_shape->splice, window_target.address,
                window_target.source, window_target.original_words)
            || !bind_target(library, window_shape->update, update.address,
                update.source, update.original_words)) {
        __android_log_print(ANDROID_LOG_WARN, kTag, "back regions contract not validated");
        return false;
    }
    core_target.replacement = reinterpret_cast<void *>(hc_back_gesture_entry);
    core_target.original = &hc_back_gesture_original;
    window_target.replacement = reinterpret_cast<void *>(hc_back_window_entry);
    window_target.original = &hc_back_window_original;
    g_back_window_shape = *window_shape;
    g_back_window_update = update;
    core = core_target;
    window = window_target;
    g_back_image_supported = true;
    __android_log_print(ANDROID_LOG_INFO, kTag, "back regions contract resolved");
    return true;
}

void invalidate_back_regions() {
    if (g_back_regions_ready.exchange(false, std::memory_order_acq_rel)) {
        g_back_generation.fetch_add(1, std::memory_order_acq_rel);
    }
}

void maintain_back_regions(uint64_t now, bool verify_mapping = false) {
    const auto &order = back_region_order();
    const auto &core = g_slots[kBackGestureSlot];
    const auto &window = g_slots[kBackWindowSlot];
    if (nhk::home_safe_mode::decision().blocked) {
        invalidate_back_regions();
        return;
    }
    if (!core.address || !window.address) return;
    const bool ready = g_back_regions_ready.load(std::memory_order_acquire);
    if (ready && g_back_window_observed.load(std::memory_order_relaxed) && !g_back_window_reported) {
        g_back_window_reported = true;
        __android_log_print(ANDROID_LOG_INFO, kTag, "back regions first window update observed");
    }
    if (ready && bank_live(order)) {
        if (!verify_mapping) return;
        Words update{};
        Words core_live{}, window_live{};
        if (stable_back_read(core, core_live) && core_live == core.patch_words
                && stable_back_read(window, window_live) && window_live == window.patch_words
                && stable_back_read(g_back_window_update, update)
                && update == g_back_window_update.original_words) return;
    }
    if (!ready && !core.backend_owned && !window.backend_owned
            && back_gesture_config() == kStockBackConfig) return;

    invalidate_back_regions();
    if (ready) {
        g_back_install_retry.reset();
        g_back_window_observed.store(false, std::memory_order_relaxed);
        g_back_window_reported = false;
        __android_log_print(ANDROID_LOG_WARN, kTag, "back regions readiness lost");
    }
    if (!g_back_install_retry.due(now)) return;
    Words update{};
    static const auto host = [] {
        auto result = slot_host();
        result.read_slot = stable_back_read;
        return result;
    }();
    const bool valid = stable_back_read(g_back_window_update, update)
        && update == g_back_window_update.original_words;
    if (valid && home_layout::install_back_region_pair(g_slots, host, order)
            && bank_live(order)) {
        g_back_cleanup_reported = false;
        g_back_regions_ready.store(true, std::memory_order_release);
        __android_log_print(ANDROID_LOG_INFO, kTag, "back regions installation verified");
    } else if ((core.backend_owned || window.backend_owned || nhk::slot_has_pending(core)
            || nhk::slot_has_pending(window)) && !g_back_cleanup_reported) {
        // No in-flight drain is provided by either backend. A reachable adapter
        // remains an OEM pass-through with its continuation intact.
        g_back_cleanup_reported = true;
        __android_log_print(ANDROID_LOG_WARN, kTag, "back regions effects disabled; backend records retained");
    }
}

void discover_back_regions(uint64_t now) {
    if (g_back_library_notified.exchange(false, std::memory_order_acq_rel))
        g_back_discovery_retry.reset();
    if (g_back_regions_ready.load(std::memory_order_acquire)
            || back_gesture_config() == kStockBackConfig) return;
    const auto &core = g_slots[kBackGestureSlot];
    const auto &window = g_slots[kBackWindowSlot];
    if (core.backend_owned || window.backend_owned
            || nhk::slot_has_pending(core) || nhk::slot_has_pending(window)
            || !g_back_discovery_retry.due(now)) return;

    // Reuse a bound target while its executable source is still mapped.
    nhk::CodePage page{};
    if (core.address && nhk::SourceWordOps{core.address, core.source}.Page(
            core.address, sizeof(Words), page) && (page.protection & PROT_EXEC)) return;
    std::ifstream maps("/proc/self/maps");
    if (!maps) return;
    const auto all = nhk::parse_file_mappings(maps);
    const auto path = launcher_apk(all);
    if (!path) return;
    if (const auto image = open_library(*path, "libapp_launcher.so", all)) {
        (void)bind_back_regions(*image);
    }
}

std::optional<Located> locate() {
    std::ifstream maps("/proc/self/maps");
    if (!maps) return {};
    const auto all = nhk::parse_file_mappings(maps);
    const auto path = launcher_apk(all);
    if (!path) return {};

    Located located;
    if (const auto rust = open_library(*path, "libapp_launcher.so", all)) {
        if (!g_slots[kHomeTouchSlot].backend_owned && !g_slots[kBackTouchSlot].backend_owned) {
            const auto gesture = home_gestures::resolve(rust->bytes);
            uintptr_t home=0,back=0; nhk::CodeSource hs{},bs{}; Words hw{},bw{};
            if (gesture && bind_target(*rust,gesture->home,home,hs,hw)
                && bind_target(*rust,gesture->back,back,bs,bw)
                && hc_gestures_bind(rust->load_base,*gesture)) {
                g_slots[kHomeTouchSlot]={home,reinterpret_cast<void*>(hc_home_touch),&hc_home_touch_original,hs,hw};
                g_slots[kBackTouchSlot]={back,reinterpret_cast<void*>(hc_back_touch),&hc_back_touch_original,bs,bw};
                uintptr_t scene=0;nhk::CodeSource ss{};Words sw{};
                if(gesture->scene&&bind_target(*rust,gesture->scene,scene,ss,sw))
                    g_slots[kWorkspaceSceneSlot]={scene,reinterpret_cast<void*>(hc_workspace_scene),&hc_workspace_scene_original,ss,sw};
                __android_log_print(ANDROID_LOG_INFO,kTag,"native gesture dispatch resolved home=%p back=%p mode=%u",
                    reinterpret_cast<void*>(home),reinterpret_cast<void*>(back),gesture->home_mode);
            } else __android_log_print(ANDROID_LOG_WARN,kTag,"native gesture dispatch validation declined");
        }

        if (bind_back_regions(*rust)) {
            located.container_path = rust->path;
            located.view_begin = rust->view_begin;
            located.view_end = rust->view_end;
        }
        const auto targets = home_layout::elf_targets::resolve(rust->bytes);
        if (targets && !g_slots[kNativeColumnsSlot].backend_owned) {
            auto shape = home_layout::resolve_native_columns(rust->bytes, *targets);
            uintptr_t address = 0; nhk::CodeSource source{}; Words words{};
            if (shape && bind_target(*rust, shape->splice, address, source, words)) {
                g_native_columns = *shape;
                g_slots[kNativeColumnsSlot] = {address, reinterpret_cast<void*>(hc_native_columns_entry),
                    &hc_native_columns_original, source, words};
                __android_log_print(ANDROID_LOG_INFO, kTag,
                    "native columns source resolved splice=%#llx slot=%u frame=%u",
                    (unsigned long long)shape->splice, shape->slot, shape->frame);
            }
        }
        if (targets
            && bind_target(*rust, targets->cell_count_x, located.x, located.x_source,
                located.x_words)
            && bind_target(*rust, targets->cell_count_y, located.y, located.y_source,
                located.y_words)) {
            located.container_path = rust->path;
            located.view_begin = rust->view_begin;
            located.view_end = rust->view_end;
            __android_log_print(ANDROID_LOG_INFO, kTag,
                "layout rust targets X=%p Y=%p", reinterpret_cast<void *>(located.x),
                reinterpret_cast<void *>(located.y));
        }
        const auto animation_owner = home_layout::elf_targets::resolve_animation_duration_update(
            rust->bytes);
        if (animation_owner) {
            located.animation_owner_va = *animation_owner;
            located.container_path = rust->path;
            located.view_begin = rust->view_begin;
            located.view_end = rust->view_end;
            __android_log_print(ANDROID_LOG_INFO, kTag,
                "animation duration owner validated va=%#llx",
                static_cast<unsigned long long>(*animation_owner));
        }
    }
    g_dart_discovery_retry.reset();
    if (ensure_dart_library()) {
        // A snapshot can appear between the worker's initial probe and locate().
        // Install its first-use consumers before animation discovery opens the
        // much larger general feature bank.
        prime_home_layout_first_render_locked();
        located.dart_container_path = g_dart->path;
        located.dart_view_begin = g_dart->view_begin;
        located.dart_view_end = g_dart->view_end;
        (void) bind_animation_consumer(located);
        (void) bind_magic_consumer(located);
    }
    if (located.x == 0 && located.animation == 0 && g_slots[kBackGestureSlot].address == 0 && located.dart_container_path.empty()) return {};
    return located;
}

void delay_ms(long milliseconds) {
    timespec delay{milliseconds / 1000, (milliseconds % 1000) * 1000000};
    while (nanosleep(&delay, &delay) != 0 && errno == EINTR) {}
}

bool wait_layout_pass(long milliseconds) {
#ifdef HYPERCEILER_HYOS_BACKEND
    delay_ms(milliseconds);
    return false;
#else
    std::unique_lock lock(g_back_config_mutex);
    const bool changed = g_back_config_changed.wait_for(lock, std::chrono::milliseconds(milliseconds),
        [] { return g_back_config_pending; });
    g_back_config_pending = false;
    return changed;
#endif
}

/*
 * Wall clock for the worker's own throttles. CLOCK_MONOTONIC through the vDSO costs tens of
 * nanoseconds, which is what makes "ask at most once a second" cheaper than the question it guards.
 * Zero means the clock call failed: the callers read that as "not due yet" rather than as an
 * interval of zero, so a broken clock degrades to a slower check instead of a busy loop.
 */
uint64_t monotonic_ms() {
    timespec now{};
    if (clock_gettime(CLOCK_MONOTONIC, &now) != 0) return 0;
    return static_cast<uint64_t>(now.tv_sec) * 1000ULL
        + static_cast<uint64_t>(now.tv_nsec) / 1000000ULL;
}

/*
 * Throttle predicate for a wall-clock interval, with zero as the "never asked yet" sentinel.
 */
bool interval_due(uint64_t last, uint64_t now, uint64_t interval) {
    if (last == 0) return true;
    if (now == 0) return false;
    return now - last >= interval;
}

/*
 * One line per key per interval. The recents header probes run once per card per build
 * path, so an unthrottled explanation would drown the ring buffer before it is read.
 */
bool rate_limited(std::atomic_uint64_t &stamp, unsigned seconds) {
    const uint64_t now = monotonic_ms();
    uint64_t previous = stamp.load(std::memory_order_relaxed);
    return now >= previous + uint64_t(seconds) * 1000ULL
        && stamp.compare_exchange_strong(previous, now, std::memory_order_relaxed);
}

/*
 * Ask whether the panel is interactive and the launcher window can be drawn.
 *
 * Fail-open in both directions: built without the dock transport there is nobody to ask, and with it
 * a failed query keeps the transport's previous answer (which starts at "interactive"). A missing
 * endpoint therefore costs the saving, never the hooks.
 */
bool layout_panel_refresh_and_check() {
#if defined(HYPERCEILER_DOCK_NATIVE_MOTION)
    (void) refresh_dock_screen_state();
    return dock_motion_screen_active();
#else
    return true;
#endif
}

void *attempt_finished() {
    g_started.store(false, std::memory_order_release);
    return nullptr;
}

home_layout_engine::Config make_layout_engine_config(const home_layout::Config &values) {
    home_layout_engine::Config tweaks;
    tweaks.flags = 1u; // master on
    if (values.grid_enabled) tweaks.enabled.push_back(home_layout_engine::kFeaturePhoneGrid);
    if (values.tweaks.folder_enabled) tweaks.enabled.push_back(home_layout_engine::kFeatureFolderCols);
    if (values.tweaks.pad_enabled) tweaks.enabled.push_back(home_layout_engine::kFeaturePadGrid);
    if (values.tweaks.fold_enabled) tweaks.enabled.push_back(home_layout_engine::kFeatureFoldGrid);
    // Real render inputs own icon scaling; do not also scale the legacy calculators.

    if (values.tweaks.recents_no_clear) tweaks.enabled.push_back(home_layout_engine::kFeatureNoClear);
    if (values.tweaks.recents_hide_clear) tweaks.enabled.push_back(home_layout_engine::kFeatureHideClear);
    tweaks.phoneCols = values.cell_x;
    tweaks.phoneRows = values.cell_y;
    tweaks.folderCols = values.tweaks.folder_cols;
    tweaks.padMajor = values.tweaks.pad_major;
    tweaks.padMinor = values.tweaks.pad_minor;
    tweaks.foldMajor = values.tweaks.fold_major;
    tweaks.foldMinor = values.tweaks.fold_minor;
    tweaks.iconScaleCode = values.tweaks.icon_scale_code;
    return tweaks;
}

void push_tweaks(const home_layout::Config &values) {
    const auto tweaks=make_layout_engine_config(values);
    __android_log_print(ANDROID_LOG_INFO, kTag,
        "layout tweaks grid=%d/%dx%d folder=%d/%d pad=%d/%d fold=%d/%d icon=%d noClear=%d "
        "hideClear=%d", values.grid_enabled ? 1 : 0, values.cell_x, values.cell_y,
        values.tweaks.folder_enabled ? 1 : 0, values.tweaks.folder_cols,
        values.tweaks.pad_major, values.tweaks.pad_minor, values.tweaks.fold_major,
        values.tweaks.fold_minor, values.tweaks.icon_scale_code,
        values.tweaks.recents_no_clear ? 1 : 0, values.tweaks.recents_hide_clear ? 1 : 0);
    home_layout_engine::PushLayoutConfig(tweaks);
}

// ---------------------------------------------------------------------------
// Field path derivation.
// ---------------------------------------------------------------------------

bool is_ldur_double(uint32_t word) {
    return (word & 0xFFE00C00u) == 0xFC400000u;
}

bool is_ldur_word(uint32_t word) {
    return (word & 0xFFE00C00u) == 0xB8400000u;
}

bool is_add_heap(uint32_t word, uint32_t reg) {
    // add xR, xR, x28, lsl #32
    return word == (0x8B000000u | (28u << 16) | (reg << 5) | reg | (32u << 10));
}

int imm9(uint32_t word) {
    return static_cast<int>((word >> 12) & 0x1FFu);
}

uint32_t rn(uint32_t word) {
    return (word >> 5) & 0x1Fu;
}

uint32_t rt(uint32_t word) {
    return word & 0x1Fu;
}

bool bl_target(uint32_t word, uint32_t pc, uint32_t *target) {
    if ((word & 0xFC000000u) != 0x94000000u) return false;
    int64_t imm = static_cast<int32_t>(word & 0x03FFFFFFu);
    if ((imm & 0x02000000) != 0) imm -= 0x04000000;
    const int64_t destination = static_cast<int64_t>(pc) + imm * 4;
    if (target == nullptr || destination <= 0 || destination > UINT32_MAX) return false;
    *target = static_cast<uint32_t>(destination);
    return true;
}

struct FieldPath {
    uint8_t object = 0; // 1 config, 2 dock
    int off0 = -1;      // nested pointer offset, -1 for a direct field
    int off1 = -2;      // field offset, -2 unresolved
};

/* Pack a resolved path into the single word the trampoline reads. */
uint32_t pack_path(uint8_t object, int off0, int off1) {
    const uint32_t nested = static_cast<uint32_t>(off0 + 1) & 0xFFu;
    return static_cast<uint32_t>(object) | (nested << 8) | (static_cast<uint32_t>(off1) << 16);
}

/*
 * Find the field an accessor reads out of a captured object.
 *
 * The body is `bl <capture target>` followed by either `ldur d0, [x0, #off]` or
 * `ldur wN, [x0, #nested]` / `add xN, xN, x28, lsl #32` / `ldur d0, [xN, #off]`. The last such site
 * wins, because an accessor may call another accessor first (workspaceIndicatorMarginBottom calls
 * hotSeatsMarginBottom and then reads the config itself).
 */
bool decode_path(std::span<const uint32_t> code, uint32_t base, uint32_t config_va,
    uint32_t dock_va, FieldPath &path) {
    uint8_t object = 0;
    FieldPath best;
    for (size_t at = 0; at + 4 < code.size(); ++at) {
        uint32_t target = 0;
        if (!bl_target(code[at], base + static_cast<uint32_t>(at * 4), &target)) continue;
        if (target == config_va) object = 1;
        else if (dock_va != 0 && target == dock_va) object = 2;
        else continue;
        const size_t limit = std::min(code.size(), at + 6);
        for (size_t probe = at + 1; probe < limit; ++probe) {
            const uint32_t word = code[probe];
            if (is_ldur_double(word) && rn(word) == 0) {
                best = FieldPath{object, -1, imm9(word)};
                break;
            }
            if (is_ldur_word(word) && rn(word) == 0) {
                const uint32_t reg = rt(word);
                for (size_t nested = probe + 1; nested < std::min(code.size(), probe + 4); ++nested) {
                    if (is_add_heap(code[nested], reg)
                        && nested + 1 < code.size() && is_ldur_double(code[nested + 1])
                        && rn(code[nested + 1]) == reg) {
                        best = FieldPath{object, imm9(word), imm9(code[nested + 1])};
                        break;
                    }
                    if (is_ldur_double(code[nested]) && rn(code[nested]) == reg) {
                        best = FieldPath{object, imm9(word), imm9(code[nested])};
                        break;
                    }
                }
                break;
            }
        }
    }
    if (best.off1 == -2) return false;
    path = best;
    return true;
}

uint32_t g_config_capture_va = 0;
uint32_t g_dock_capture_va = 0;
uintptr_t g_config_capture_address = 0;
uintptr_t g_dock_capture_address = 0;
nhk::CodeSource g_config_capture_source{};
nhk::CodeSource g_dock_capture_source{};
Words g_config_capture_words{};
Words g_dock_capture_words{};
bool g_captures_armed = false;
bool g_probe_primed = false;
int g_device_object_offset = -1;

/* Historical host-fixture admission predicates. Default policy/slide runtime
 * binders use home_indicator_feature_resolver.h and never invoke these named
 * predicates; retaining them permits comparison with the previous admission. */
struct IndicatorPolicyAnchors { uint32_t gate = 0, result = 0; };
[[maybe_unused]] bool indicator_policy_compatible(uint32_t va, uint32_t, IndicatorPolicyAnchors *out) {
    if (!out) return false;
    uint32_t editing = 0, unused = 0;
    if (!home_layout_engine::HomeLayoutEngineFindSymbol("LauncherIndicatorState.isInEditing", &editing, &unused)) return false;
    constexpr uint32_t gate[] = {0xf100041f, 0x540001ec, 0xf85e83a3, 0x362001a3,
        0xf85f83a1, 0xb840f024, 0x8b1c8084, 0xaa0403e1};
    constexpr uint32_t result[] = {0x362000e0, 0xf85e03a0, 0x362000a0,
        0xf9712b60, 0xaa1d03ef, 0xa8c179fd, 0xd65f03c0,
        0xf85c83a2, 0xf85c03a0, 0xf85e83a1};
    std::vector<uint32_t> code;
    uint32_t g = 0, r = 0, target = 0;
    if (!dartscan::body(va, code) || !home_dynamic::unique(code,gate,std::size(gate),g)
        || !home_dynamic::unique(code,result,std::size(result),r) || r != g + 36
        || !bl_target(code[g / 4 + 8], va + g + 32, &target) || target != editing) return false;
    const auto tb_target=[](uint32_t w,uint32_t pc){return static_cast<int64_t>(pc)+(static_cast<int32_t>(w<<13)>>18)*4;};
    const auto cond_target=[](uint32_t w,uint32_t pc){return static_cast<int64_t>(pc)+(static_cast<int32_t>(w<<8)>>13)*4;};
    if(tb_target(code[r/4],r)!=r+28 || tb_target(code[r/4+2],r+8)!=r+28
        || tb_target(code[g/4+3],g+12)!=r+28 || cond_target(code[g/4+1],g+4)!=r+28)return false;
    *out = {g, r}; return true;
}
[[maybe_unused]] bool indicator_slide_compatible(uint32_t va, uint32_t *patch, uint32_t *idle_caller) {
    if (!patch || !idle_caller) return false;
    uint32_t animate = 0, refresh = 0, current_type = 0, unused = 0, fallback = 0;
    std::vector<uint32_t> show_body,animate_body;
    constexpr uint32_t show_pattern[]={0xf85f83a0,0xf81f03a3,0xf841b002,0xeb03005f};
    constexpr uint32_t animate_pattern[]={0x7100103f,0x54000081,0xb846b061,0x8b1c8021,0x14000003,0xb8463061,0x8b1c8021};
    if (!dartscan::body(va,show_body) || !home_dynamic::unique(show_body,show_pattern,4,*patch)
        || !home_layout_engine::HomeLayoutEngineFindSymbol("LauncherIndicatorState._animateIndicator", &animate, &unused)
        || !dartscan::body(animate,animate_body) || !home_dynamic::unique(animate_body,animate_pattern,7,fallback)
        || !home_layout_engine::HomeLayoutEngineFindSymbol("LauncherIndicatorState._refreshIndicator", &refresh, &unused)
        || !home_layout_engine::HomeLayoutEngineFindSymbol("LauncherIndicatorState._getCurrentIndicatorType", &current_type, &unused)) return false;
    std::vector<uint32_t> code;
    if (!dartscan::body(refresh, code)) return false;
    size_t hits = 0; uint32_t caller = 0;
    for (size_t i = 3; i < code.size(); ++i) {
        uint32_t target = 0, producer = 0;
        if (home_dynamic::ldx(code[i-2],29,1) && code[i - 1] == 0xaa0003e2
            && bl_target(code[i - 3], refresh + static_cast<uint32_t>((i - 3) * 4), &producer)
            && producer == current_type && bl_target(code[i], refresh + static_cast<uint32_t>(i * 4), &target) && target == va) {
            ++hits; caller = refresh + static_cast<uint32_t>((i + 1) * 4);
        }
    }
    if (hits != 1) return false;
    *idle_caller = caller; return true;
}

void bind_indicator_dot_target() {
    if (hc_layout_dart_IndicatorDot_address != 0) return;
    if(!ensure_runtime_features()||!g_runtime_features.indicator_policy)return;
    const auto& feature=*g_runtime_features.indicator_policy;
    const auto va=feature.owner;
    uintptr_t address=0;
    if(!bind_dart_target(va+feature.result,address,hc_layout_dart_IndicatorDot_source,
        hc_layout_dart_IndicatorDot_words))return;
    hc_layout_dart_IndicatorDot_address=address;
    hc_layout_dart_IndicatorDot_getter=va+feature.result;
    hc_layout_dart_IndicatorDot_size=feature.size;
    hc_layout_indicator_edit_call=g_dart->load_base+va+feature.gate+16;
    hc_indicator_empty_pool=feature.empty_pool;
    __atomic_store_n(&hc_layout_indicator_builder_owned,uint32_t(feature.builder_owns_visibility),__ATOMIC_RELEASE);
    hc_layout_indicator_build_empty=g_dart->load_base+va+feature.result+16;
    hc_layout_indicator_build_dots=g_dart->load_base+va+feature.result+28;
}

home_layout::GridFieldOffsets g_grid_field{};
void resolve_grid_fields(const char *symbol);

// All original instructions are obtained from this APK, never a remembered patch VA.
// Return-store splices leave Dart allocation and its slow-path return PC untouched.
bool folder_layout_anchors(uint32_t grid, uint32_t cell, uint32_t config,
        uint32_t cling, uint32_t top, const std::vector<uint32_t> &gb,
        const std::vector<uint32_t> &cb, const std::vector<uint32_t> &wb,
        const std::vector<uint32_t> &tb, int &gap, int &width, int &height,
        home_layout::FolderReturnSite &cs, home_layout::FolderReturnSite &ws,
        uint32_t cell_target = 0, uint32_t rx_va = 0, int rx_field = -1) {
    if (!cell_target) cell_target = cell;
    if (gb.size() < 8 || gb[0] != kDartPrologue || gb[1] != 0xaa0f03fd
        || gb[2] != 0xd10041ef || gb[3] != 0xf81f83a1
        || !home_layout::folder_return_site(cb, 1, false, cs)) return false;
    auto is_config_call = [&](const std::vector<uint32_t> &b, uint32_t fn_va, size_t idx) -> bool {
        uint32_t t = 0;
        if (idx >= b.size() || !bl_target(b[idx], fn_va + uint32_t(idx * 4), &t)) return false;
        if (t == config) return true;
        if (!rx_va || rx_field <= 0 || t != rx_va) return false;
        if (idx >= 2 && is_ldur_word(b[idx - 2]) && imm9(b[idx - 2]) == rx_field
            && rt(b[idx - 2]) == 1 && b[idx - 1] == 0x8b1c8021) return true;
        if (idx >= 3 && is_ldur_word(b[idx - 3]) && imm9(b[idx - 3]) == rx_field) {
            const uint32_t r = rt(b[idx - 3]);
            if (r < 31 && b[idx - 2] == (0x8b1c8000u | (r << 5) | r)
                && b[idx - 1] == (0xaa0003e1u | (r << 16))) return true;
        }
        return false;
    };
    uint32_t target = 0;
    // Getter is a configuration-derived scalar, not an arbitrary double in a closure.
    if (cs.offset < 12 || !is_config_call(cb, cell, cs.offset / 4 - 3)
        || !is_ldur_word(cb[cs.offset / 4 - 2])
        || rn(cb[cs.offset / 4 - 2]) != 0 || rt(cb[cs.offset / 4 - 2]) != 1
        || cb[cs.offset / 4 - 1] != 0x8b1c8021) return false;
    unsigned gaps = 0, widths = 0, heights = 0, pad_returns = 0;
    for (size_t i = 0; i + 6 < gb.size(); ++i) {
        if (!bl_target(gb[i], grid + uint32_t(i * 4), &target) || target != cell_target
            || gb[i + 1] != 0xf85f03a1 || gb[i + 2] != 0x93417c30
            || gb[i + 3] != 0x1e620201 || gb[i + 4] != 0x1e610802
            || gb[i + 5] != 0xf85f83a2 || !is_ldur_double(gb[i + 6])
            || rn(gb[i + 6]) != 2 || rt(gb[i + 6]) != 0) continue;
        gap = imm9(gb[i + 6]); ++gaps;
    }
    for (size_t i = 0; i + 4 < wb.size(); ++i) {
        if ((wb[i] & 0xffe00c1f) != 0xfc400000 || rn(wb[i]) != 0
            || wb[i + 1] != 0xaa1d03ef || wb[i + 2] != 0xa8c179fd
            || wb[i + 3] != 0xd65f03c0) continue;
        // Screen-width return follows the named or inlined currentConfig call; tablet width is
        // the other path and may reach the shared entry without a currentConfig BL.
        if (i && is_config_call(wb, cling, i - 1)) {
            width = imm9(wb[i]); ++widths;
        } else { ws = {uint32_t(i * 4), imm9(wb[i])}; ++pad_returns; }
    }
    for (size_t i = 0; i + 3 < tb.size(); ++i) {
        if (!is_config_call(tb, top, i)
            || !is_ldur_double(tb[i + 1]) || rn(tb[i + 1]) != 0 || rt(tb[i + 1]) != 1
            || tb[i + 2] != 0xf85f03a0 || (tb[i + 3] & 0xfff8001f) != 0x37200000) continue;
        height = imm9(tb[i + 1]); ++heights;
    }
    return gaps == 1 && widths == 1 && heights == 1 && pad_returns == 1
        && gap > 0 && gap <= 255 && (gap & 3) == 3
        && width > 0 && height > 0 && width != height && ws.field > 0;
}

extern "C" uint32_t hc_grid_transient_seen=0;
extern "C" void hc_layout_save_entry();
extern "C" void *hc_layout_save_original=nullptr;
extern "C" int64_t hc_layout_save_field=0;
extern "C" void hc_grid_persist_entry();
extern "C" void *hc_grid_persist_original=nullptr;
extern "C" uint32_t hc_dart_columns_ready=0;
extern "C" uint64_t hc_dart_columns_hits=0,hc_dart_columns_applied=0;
extern "C" void hc_dart_columns_entry();
extern "C" void hc_dart_columns_v2_entry();
extern "C" void *hc_dart_columns_original=nullptr;
extern "C" uintptr_t hc_dart_columns_continue=0;
extern "C" int64_t hc_dart_columns_frame=0;
extern "C" uint64_t hc_dart_columns_pool_hi=0;
bool bind_dart_columns() {
    if(g_slots[kDartColumnsSlot].address)return true;
    if(!g_dart)return false;
    if(!ensure_runtime_features()||!g_runtime_features.columns)
        return layout_contract_declined(10,20,"column argument, cloned counts or integer persistence graph missing or ambiguous");
    const auto& feature=*g_runtime_features.columns;
    const auto owner=feature.owner,persist=feature.persist,save=feature.save;
    const auto& shape=feature.argument;
    uintptr_t save_address=0;nhk::CodeSource save_source{};Words save_words{};
    if(!bind_dart_target(save,save_address,save_source,save_words))return false;
    uintptr_t policy_address=0;nhk::CodeSource policy_source{};Words policy_words{};
    if(!bind_dart_target(persist,policy_address,policy_source,policy_words))return false;
    uintptr_t address=0;nhk::CodeSource source{};Words words{};
    if(!bind_dart_target(owner+shape.splice,address,source,words)||address>UINTPTR_MAX-16)return false;
    hc_layout_save_field=feature.save_field;
    g_slots[kLayoutSaveSlot]={save_address,reinterpret_cast<void*>(hc_layout_save_entry),
        &hc_layout_save_original,save_source,save_words};
    g_slots[kGridPersistSlot]={policy_address,reinterpret_cast<void*>(hc_grid_persist_entry),
        &hc_grid_persist_original,policy_source,policy_words};
    hc_dart_columns_frame=shape.frame;hc_dart_columns_continue=address+16;
    hc_dart_columns_pool_hi=shape.pool_hi;
    g_slots[kDartColumnsSlot]={address,
        reinterpret_cast<void*>(shape.layout_v2?hc_dart_columns_v2_entry:hc_dart_columns_entry),
        &hc_dart_columns_original,source,words};
    __android_log_print(ANDROID_LOG_INFO,kTag,"phone columns final argument source=%#x field=%u frame=%d request=%#x rows=%#x; map/default arms",
        owner+shape.splice,shape.field,shape.frame,
        __atomic_load_n(&hc_native_columns_request,__ATOMIC_ACQUIRE),
        __atomic_load_n(&hc_grid_autofit_requested,__ATOMIC_ACQUIRE));
    return true;
}

// BOTH fixed-row and variable-row paths converge here, AFTER the original max
// height cap. Intercept final gap redistribution before GridInfo publication.
bool bind_grid_autofit() {
    if (g_grid_autofit_bound) return true;
    if (g_grid_autofit_checked || !g_dart
        || !__atomic_load_n(&hc_grid_autofit_requested, __ATOMIC_ACQUIRE)) return false;
    if(!ensure_runtime_features())return false;
    g_grid_autofit_checked=true;
    if(!g_runtime_features.autofit)
        return layout_contract_declined(7,20,"linked height cap/legacy/handler feature missing or ambiguous");
    const auto& feature=*g_runtime_features.autofit;
    const std::array<uint32_t,3> va{feature.legacy,feature.cap,feature.handler};
    const auto& fields=feature.fields;
    const uint32_t sites[] = {fields.legacy, fields.handler};
    const void *entries[] = {reinterpret_cast<void *>(hc_grid_autofit_0_entry),
        reinterpret_cast<void *>(hc_grid_autofit_1_entry)};
    std::array<Slot, 2> prepared{};
    for (size_t i = 0; i < 2; ++i) {
        auto &slot = prepared[i];
        if (!bind_dart_target(va[i ? 2 : 0] + sites[i], slot.address, slot.source, slot.original_words)) return false;
        slot.replacement = const_cast<void *>(entries[i]); slot.original = &hc_grid_autofit_original[i];
    }
    g_grid_autofit_fields = fields;
    for (size_t i = 0; i < 2; ++i) {
        g_slots[kGridAutofitSlotBase + i] = prepared[i];
        hc_grid_autofit_resume[i] = prepared[i].address + 16;
    }
    g_grid_autofit_bound = true;
    __android_log_print(ANDROID_LOG_INFO, kTag,
        "grid autofit original-code bank bound=2 after final cap; workspace fills; widths and stock dock preserved; Dart8");
    return true;
}

// Correlate the folder delegate with its actual constrained Flutter layout.
// Amend fresh Offsets and frame-local scale endpoints; every Dart call/GC PC stays put.
bool bind_folder_preview() {
    if (g_folder_preview_bound) return true;
    if (g_folder_preview_checked || !g_dart
        || !folder_preview_requested(__atomic_load_n(&hc_folder_layout_requested, __ATOMIC_ACQUIRE))) return false;
    // Loader priming deliberately does not decode the symbol index. A missing
    // symbol/body here is pending admission, not a completed negative scan.
    // Keep the seven slots unpublished until a later worker attempt can prove
    // every owner. Never perform index decoding on the loader/Dart UI thread.
    static bool waiting_logged = false;
    const char *names[] = {"FolderGridView._buildScrollableGrid",
        "SliverGridDelegateWithFixedCrossAxisCount.getLayout", "FolderAnimController._setCloseGridItemAnim",
        "FolderAnimController._refreshCachedGridParams", "FolderGridViewGetxController.calGridWidth",
        "FolderGridViewGetxController.folderCellHeight", "FolderAnimController._setGridEndLoc",
        "FolderAnimController._calcRealIconPos", "FolderAnimController._calcFolderPreviewLoc",
        "FolderAnimController._initGridViewItemAnimParams", "ShortcutIconDropMixin.folderItemPadding",
        "GridController.folderPreviewItemPadding","GridController.folderCellWidth","GridController.folderCellHeight"};
    std::array<uint32_t, 14> va{}; std::array<std::vector<uint32_t>, 14> body;
    for (size_t i = 0; i < 11; ++i) {
        uint32_t size = 0;
        if (!home_layout_engine::HomeLayoutEngineFindSymbol(names[i], &va[i], &size) || !dartscan::body(va[i], body[i])) {
            if (!waiting_logged) {
                __android_log_print(ANDROID_LOG_INFO, kTag,
                    "folder preview admission pending=%s; retry after symbol index readiness", names[i]);
                waiting_logged = true;
            }
            return false;
        }
    }
    waiting_logged = false;
    home_layout::FolderPreviewPlan fields;
    bool planned=home_layout::folder_preview_plan(body[0], body[1], body[2], body[3], body[4], va[0], va[5], body[6], body[7], body[8], body[9], body[10], fields);
    if(!planned){
        bool metrics=true;
        for(size_t i=11;i<14;++i){uint32_t size=0;
            metrics&=home_layout_engine::HomeLayoutEngineFindSymbol(names[i],&va[i],&size)&&dartscan::body(va[i],body[i]);
        }
        if(metrics)planned=home_layout::folder_preview_plan(body[0],body[1],body[2],body[3],body[4],va[0],va[5],
            body[6],body[7],body[8],body[9],body[11],fields,va[3],va[12],va[13],va[11]);
    }
    if (!planned) {
        // Newer AOT emits the delegate builder in the anonymous-code span after
        // this named owner. Do not hook that named method: admit only the unique
        // original delegate construction + height-call dataflow inside its span.
        uint32_t builder_va=0,size=0;std::vector<uint32_t> builder_body;
        if(!home_layout_engine::HomeLayoutEngineFindSymbol("FolderGridView._interruptScrollWhenClosing",&builder_va,&size)
            ||!dartscan::body(builder_va,builder_body))return false;
        if(!home_layout::folder_preview_plan(builder_body,body[1],body[2],body[3],body[4],
                builder_va,va[5],body[6],body[7],body[8],body[9],body[10],fields)) {
            g_folder_preview_checked=true;
            __android_log_print(ANDROID_LOG_WARN, kTag, "folder preview original-code guard declined image; stock retained");
            return false;
        }
        va[0]=builder_va;body[0]=std::move(builder_body);
    }
    g_folder_preview_checked = true;
    // Prove the values captured/re-written came from the named owning calls.
    uint32_t config=0,first=0,cell=0,ignored=0;
    if(!home_layout_engine::HomeLayoutEngineFindSymbol("GridController.currentConfig",&config,&ignored)
        ||!home_layout_engine::HomeLayoutEngineFindSymbol("FolderGridViewGetxController.getFirstVisibleItemIndex",&first,&ignored)
        ||!home_layout_engine::HomeLayoutEngineFindSymbol("FolderClingGetxController.calcPositionForCellX",&cell,&ignored))return false;
    const auto index=fields.destination_site/4,store=fields.destination_store/4,pad=fields.padding_site/4;
    if(!index||!store||!pad||index+4>=body[8].size()
        ||!home_layout::preview_call_to(body[8][index-1],va[8]+uint32_t((index-1)*4),first)
        ||!home_layout::preview_call_to(body[8][index+4],va[8]+uint32_t((index+4)*4),cell)
        ||!home_layout::preview_call_to(body[8][store-1],va[8]+uint32_t((store-1)*4),va[7]))return false;
    if(fields.padding_helper){
        home_dynamic::Body config_body;if(!dartscan::body(config,config_body))return false;
        std::array<int,3> values{};
        for(unsigned role=0;role<3;++role){const unsigned owner=11+role;const auto& b=body[owner];unsigned sources=0;
            const home_layout::features::Function f{va[owner],b};
            for(size_t i=1;i+5<b.size();++i)
                if(home_dynamic::ldw(b[i],0,1)&&home_dynamic::imm9(b[i])==fields.config_cell
                    &&b[i+1]==0x8b1c8021u&&home_dynamic::ldd(b[i+2],1,0)
                    &&b[i+3]==0xaa1d03efu&&b[i+4]==0xa8c179fdu&&b[i+5]==0xd65f03c0u
                    &&home_layout::features::scalar_config_read(f,i-1,config,config_body)){
                    values[role]=home_dynamic::imm9(b[i+2]);++sources;
                }
            if(sources!=1||values[role]<=0)return false;
        }
        if(values[0]!=fields.cell_padding||values[0]==values[1]||values[0]==values[2]||values[1]==values[2])return false;
        unsigned delegates=0;
        for(size_t i=0;i+3<body[10].size();++i)
            if(home_layout::preview_call_to(body[10][i],va[10]+uint32_t(i*4),va[11])
                &&body[10][i+1]==0xaa1d03efu&&body[10][i+2]==0xa8c179fdu&&body[10][i+3]==0xd65f03c0u)++delegates;
        if(delegates!=1)return false;
    }else if(!home_layout::preview_call_to(body[3][pad-1],va[3]+uint32_t((pad-1)*4),config))return false;
    uint32_t translate=0;std::vector<uint32_t> offset_body;
    if(!home_layout_engine::HomeLayoutEngineFindSymbol("Offset.translate",&translate,&ignored)
        ||!dartscan::body(translate,offset_body))return false;
    uint32_t offset_allocator=0;unsigned allocators=0;
    for(size_t i=0;i+4<offset_body.size();++i)if((offset_body[i]&0xfc000000u)==0x94000000u
        &&offset_body[i+1]==0xfc5f03a0&&offset_body[i+2]==0xfc007000
        &&offset_body[i+3]==0xfc5f83a0&&offset_body[i+4]==0xfc00f000){
        const int64_t target=int64_t(translate)+int64_t(i*4)+int64_t(int32_t(offset_body[i]<<6)>>6)*4;
        if(target<=0||target>UINT32_MAX||target%4)return false;
        offset_allocator=uint32_t(target);++allocators;}
    if(allocators!=1)return false;
    const uint32_t fresh_sites[]={fields.source_alloc_site,fields.real_alloc_site,fields.anchor_alloc_site};
    const unsigned fresh_owners[]={6,7,9};
    for(unsigned i=0;i<3;++i){const auto owner=fresh_owners[i],site=fresh_sites[i];
        if(site/4>=body[owner].size()||!home_layout::preview_call_to(body[owner][site/4],
            va[owner]+site,offset_allocator))return false;}
    // Slot 0..2 correct the animation's START Offset/scale; slots 3..4 correct the DESTINATION the
    // close/open preview is built from. Both windows live in _calcFolderPreviewLoc, so they are
    // declared with the preview bank and enabled together. Slot 5 corrects the fresh paint
    // anchor; slot 6 reads the original currentConfig padding into a stamped scalar.
    const void *entries[] = {reinterpret_cast<void *>(hc_folder_preview_0_entry),
        reinterpret_cast<void *>(hc_folder_preview_1_entry), reinterpret_cast<void *>(hc_folder_preview_2_entry),
        reinterpret_cast<void *>(hc_folder_preview_3_entry), reinterpret_cast<void *>(hc_folder_preview_4_entry), reinterpret_cast<void *>(hc_folder_preview_5_entry), reinterpret_cast<void *>(hc_folder_preview_6_entry)};
    const uint32_t sites[] = {fields.site[0], fields.site[1], fields.site[2],
        fields.destination_site, fields.destination_store, fields.anchor_site, fields.padding_site};
    std::array<Slot, 7> prepared{};
    for (size_t i = 0; i < prepared.size(); ++i) {
        auto &slot = prepared[i];
        const size_t owner = i < 3 ? i : (i < 5 ? 8 : (i == 5 ? 9 : (fields.padding_helper?11:3)));
        const uint32_t fn = va[owner];
        // The window the splice sits on must lie wholly inside the function body it was decoded from.
        const uint32_t site = sites[i];
        if (site % 4 || site / 4 + 4 > body[owner].size()) return false;
        if (!bind_dart_target(fn + site, slot.address, slot.source, slot.original_words)) return false;
        slot.replacement = const_cast<void *>(entries[i]); slot.original = &hc_folder_preview_original[i];
    }
    g_folder_preview_fields = fields;
    for (size_t i = 0; i < prepared.size(); ++i) g_slots[kFolderPreviewSlotBase + i] = prepared[i];
    g_folder_preview_bound = true;
    __android_log_print(ANDROID_LOG_INFO, kTag,
        "folder preview original-code bank bound=7 rendered SliverGrid source+destination+paint-anchor+scale; "
        "cells=%#x/%#x; Dart8", fields.cache_width, fields.cache_height);
    return true;
}

/*
 * Optional read-only observer for the close-animation DESTINATION. It is gated on an explicit
 * diagnostic property so a normal build never pays for it, and it never rewrites launcher state:
 * the slot's whole purpose is to print what _calcRealIconPos already computes.
 */
bool folder_probe_requested() {
    char value[PROP_VALUE_MAX] = {};
    return __system_property_get("debug.hyperceiler.folder.probe", value) > 0 && value[0] == '1';
}

bool bind_folder_probe() {
    if (g_folder_probe_bound) return true;
    if (g_folder_probe_checked || !g_dart) return false;
    if (!folder_probe_requested()) return false;
    if (!folder_preview_requested(__atomic_load_n(&hc_folder_layout_requested, __ATOMIC_ACQUIRE))) return false;
    // The probe splices the destination that the preview bank's geometry describes, so it must
    // wait for that bank rather than consume its one shot before the preview has bound.
    if (!g_folder_preview_bound) return false;
    g_folder_probe_checked = true;
    const auto &fields = g_folder_preview_fields;
    // probe_site is an in-function offset whose valid value is 0, so "unset" must be a sentinel
    // that no prologue offset can take.
    if (fields.probe_site == UINT32_MAX
        || fields.cache_inset_x < 0 || fields.cache_inset_y < 0) {
        __android_log_print(ANDROID_LOG_WARN, kTag,
            "folder dest probe declined: site=%#x x=%d y=%d",
            fields.probe_site, fields.cache_inset_x, fields.cache_inset_y);
        return false;
    }
    uint32_t va = 0, size = 0;
    if (!home_layout_engine::HomeLayoutEngineFindSymbol("FolderAnimController._calcRealIconPos", &va, &size)) return false;
    Slot slot{};
    if (!bind_dart_target(va + fields.probe_site, slot.address, slot.source, slot.original_words)) return false;
    slot.replacement = reinterpret_cast<void *>(hc_folder_probe_0_entry);
    slot.original = &hc_folder_probe_original[0];
    g_folder_probe_cached_x = fields.cache_inset_x;
    g_folder_probe_cached_y = fields.cache_inset_y;
    g_slots[kFolderProbeSlot] = slot;
    g_folder_probe_bound = true;
    __android_log_print(ANDROID_LOG_INFO, kTag,
        "folder dest probe bound at _calcRealIconPos+%u; cached x=%#x y=%#x",
        fields.probe_site, fields.cache_inset_x, fields.cache_inset_y);
    return true;
}

bool bind_folder_title_center() {
    if(!g_dart||!(__atomic_load_n(&hc_folder_layout_requested,__ATOMIC_ACQUIRE)&1))return false;
    const char* names[]={"AndroidAttributeUtils.convertTextAlignment","_FlutterTextViewState._resolveEffectiveTextAlign",
        "AndroidAttributeUtils.convertGravity","Container.build","Container._paddingIncludingDecoration",
        "_encodeParagraphStyle","FolderHeaderWidget._buildEditor","FolderHeaderWidget._buildText","FolderHeaderWidget._textStyle"};
    uint32_t va[9]{};std::array<home_dynamic::Body,7> roots;
    for(unsigned i=0;i<9;++i){uint32_t size=0;
        if(!home_layout_engine::HomeLayoutEngineFindSymbol(names[i],&va[i],&size))return false;
        if(i<7&&!dartscan::body(va[i],roots[i]))return false;
    }
    uint32_t span=0;if(!dartscan::function_span(va[7],&span))return false;
    const auto length=g_dart->view_end-g_dart->view_begin;
    if(!length||length>kMaxLauncherImageBytes)return false;
    std::ifstream input(g_dart->path,std::ios::binary);if(!input)return false;
    std::vector<std::byte> image(static_cast<size_t>(length));input.seekg(static_cast<std::streamoff>(g_dart->view_begin));
    input.read(reinterpret_cast<char*>(image.data()),static_cast<std::streamsize>(image.size()));
    if(input.gcount()!=static_cast<std::streamsize>(image.size()))return false;
    auto code=home_layout::features::Code::parse(image);if(!code)return false;
    auto plan=home_layout::features::folder_title_center(*code,va[7],va[7]+span,va[6],va[8],roots);
    if(!plan)return false;
    const uint32_t sites[]={plan->text,plan->editor,plan->inner.window};
    const unsigned kinds[]={4,5,7};
    void* entries[]={reinterpret_cast<void*>(hc_folder_layout_4_entry),reinterpret_cast<void*>(hc_folder_layout_5_entry),reinterpret_cast<void*>(hc_folder_layout_7_entry)};
    std::array<Slot,3> prepared{};
    for(unsigned i=0;i<3;++i){auto& slot=prepared[i];
        if(!bind_dart_target(sites[i],slot.address,slot.source,slot.original_words))return false;
        slot.replacement=entries[i];slot.original=&hc_folder_layout_original[kinds[i]];
    }
    g_folder_center_pool=plan->center;g_folder_enum_index_field=plan->enum_index;
    g_folder_inner=plan->inner;g_folder_inner_owner_local=32+plan->inner.frame-plan->inner.owner_slot;
    g_folder_title_alignment_axes=plan->axes;g_folder_inner_ready=true;
    for(unsigned i=0;i<3;++i)g_slots[kFolderLayoutSlotBase+kinds[i]]=prepared[i];
    g_folder_layout_slot_mask=(1u<<4)|(1u<<5)|(1u<<7);g_folder_layout_bound=true;
    __android_log_print(ANDROID_LOG_INFO,kTag,"folder title independent bank bound=3; layout geometry unavailable; current header call graph and gravity roots verified");
    return true;
}

bool bind_folder_layout() {
    if (g_folder_layout_bound) return true;
    if (g_folder_layout_checked) return false;
    const uint64_t now = monotonic_ms();
    if (g_folder_layout_retry_at_ms && (!now || now < g_folder_layout_retry_at_ms)) return false;
    if (!g_dart || !(__atomic_load_n(&hc_folder_layout_requested, __ATOMIC_ACQUIRE) & 3)) {
        /*
         * This gate is polled on every pass of the layout loop, so a "not yet" answer is normal
         * and must stay quiet. A "not ever" answer is not: without this line a launcher whose
         * `libapp.so` never maps looks exactly like a user who never turned the feature on,
         * because both produce no bank log whatsoever. Rate-limited, not one-shot, so a gate
         * that opens late is still reported.
         */
        static unsigned gate_reported = 0;
        if ((++gate_reported & 0x3ff) == 1) {
            __android_log_print(ANDROID_LOG_INFO, kTag,
                "folder layout gate closed: dart=%s requested=%#llx (bit0 title_center, "
                "bit1 full_width)", g_dart ? g_dart->path.c_str() : "(unmapped)",
                static_cast<unsigned long long>(
                    __atomic_load_n(&hc_folder_layout_requested, __ATOMIC_ACQUIRE)));
        }
        return false;
    }
    const char *names[] = {"FolderGridViewGetxController.calGridWidth",
        "FolderGridViewGetxController.folderCellWidth",
        "FolderGridViewGetxController.folderGridOuterHorizontalPadding",
        "FolderGridViewGetxController.folderGridPaddingLeft",
        "FolderHeaderWidget._buildText", "FolderHeaderWidget._buildEditor",
        "FolderClingWidget.getFolderClingWidth",
        "FolderClingGetxController._calcFolderPaddingTop",
        "_FlutterTextViewState._resolveEffectiveTextAlign", "GridController.currentConfig",
        "RxObjectMixin.value", "AndroidAttributeUtils.convertGravity",
        "_encodeParagraphStyle", "AndroidAttributeUtils.convertTextAlignment",
        // The last three exist only so the inner-Container scan can read the Container's
        // own named functions. Nothing else consumes them, and a launcher build that
        // renames any of them simply refuses slot 7 instead of guessing at a field
        // offset. `Stack.updateRenderObject` and `FolderHeaderWidget.build` used to be
        // admitted here for the outer-Stack route; that route is gone, and leaving them
        // in would keep two pure liabilities in the admission set.
        "Container.build", "Container._paddingIncludingDecoration"};
    std::array<uint32_t, 16> va{}; std::array<std::vector<uint32_t>, 16> bodies;
    g_folder_layout_attempted = true;
    struct AdmissionRetry {
        uint64_t now;
        int exceptions = std::uncaught_exceptions();
        ~AdmissionRetry() {
            if (std::uncaught_exceptions() > exceptions) g_folder_layout_checked = false;
            if (g_folder_layout_bound) {
                g_folder_layout_retry_at_ms = 0; g_folder_layout_retry_failures = 0;
            } else if (!g_folder_layout_checked) {
                const unsigned step = std::min(g_folder_layout_retry_failures++, 6U);
                const uint64_t delay = std::min(uint64_t{1000} << step, uint64_t{60000});
                g_folder_layout_retry_at_ms = now > UINT64_MAX - delay ? UINT64_MAX : now + delay;
            }
        }
    } retry{now};
    for (size_t i = 0; i < va.size(); ++i) {
        uint32_t size = 0;
        if (!home_layout_engine::HomeLayoutEngineFindSymbol(names[i], &va[i], &size)
            || !dartscan::body(va[i], bodies[i])) {
            __android_log_print(ANDROID_LOG_WARN, kTag,
                "folder layout admission missing symbol/body=%s (index %zu)", names[i], i);
            return false;
        }
    }
    int gap = -1, width = -1, height = -1;
    // All required original bodies were read successfully. From here a
    // structural refusal is deterministic for this immutable image.
    g_folder_layout_checked = true;
    int controller_config = -1, rx_value = -1; unsigned rx_calls = 0, values = 0;
    for (size_t j = 2; j < bodies[9].size(); ++j) {
        uint32_t target = 0;
        if (bl_target(bodies[9][j], va[9] + uint32_t(j * 4), &target) && target == va[10]
            && is_ldur_word(bodies[9][j - 2]) && rn(bodies[9][j - 2]) == 0
            && rt(bodies[9][j - 2]) == 1 && bodies[9][j - 1] == 0x8b1c8021) {
            controller_config = imm9(bodies[9][j - 2]); ++rx_calls;
        }
    }
    for (size_t j = 0; j + 4 < bodies[10].size(); ++j) {
        if (is_ldur_word(bodies[10][j]) && rn(bodies[10][j]) == 1 && rt(bodies[10][j]) == 0
            && bodies[10][j + 1] == 0x8b1c8000 && bodies[10][j + 2] == 0xf9402370
            && bodies[10][j + 3] == 0x6b10001f
            && (bodies[10][j + 4] & 0xff00001f) == 0x54000000) {
            rx_value = imm9(bodies[10][j]); ++values;
        }
    }
    if (rx_calls != 1 || values != 1 || controller_config <= 0 || rx_value <= 0) {
        __android_log_print(ANDROID_LOG_WARN, kTag,
            "folder layout Rx chain rx_calls=%u values=%u config_field=%d value_field=%d "
            "want 1/1 and both fields > 0",
            rx_calls, values, controller_config, rx_value);
        return false;
    }
    uint32_t cell_va = va[1];
    std::vector<uint32_t> cell_body_storage;
    const std::vector<uint32_t> *cell_body = &bodies[1];
    home_layout::FolderReturnSite cell, cling, outer, left;
    if (!home_layout::folder_return_site(bodies[1], 1, false, cell)) {
        for (size_t j = 1; j + 2 < bodies[1].size(); ++j) {
            if (bodies[1][j] == 0xaa1d03ef && bodies[1][j + 1] == 0xa8c179fd
                && bodies[1][j + 2] == 0xd65f03c0) {
                uint32_t delegate = 0;
                if (bl_target(bodies[1][j - 1], va[1] + uint32_t((j - 1) * 4), &delegate)
                    && dartscan::body(delegate, cell_body_storage)) {
                    cell_va = delegate;
                    cell_body = &cell_body_storage;
                }
                break;
            }
        }
    }
    if (!folder_layout_anchors(va[0], cell_va, va[9], va[6], va[7],
            bodies[0], *cell_body, bodies[6], bodies[7], gap, width, height, cell, cling,
            va[1], va[10], controller_config)
        || !home_layout::folder_return_site(bodies[2], 0, true, outer) || outer.field != 7
        || !home_layout::folder_return_site(bodies[3], 0, true, left) || left.field != 7) {
        __android_log_print(ANDROID_LOG_WARN, kTag,
            "folder layout anchors unresolved gap=%d width=%d height=%d cell=%d/%#x "
            "cling=%d/%#x outer=%d/%#x left=%d/%#x",
            gap, width, height, cell.field, cell.offset, cling.field, cling.offset,
            outer.field, outer.offset, left.field, left.offset);
        return bind_folder_title_center();
    }
    // Both boxed padding values are freshly allocated Double objects. Check their tag
    // and the original GC rejoin: the new stub must cover that shared store, not its predecessor.
    for (size_t i : {size_t(2), size_t(3)}) {
        const uint32_t store = i == 2 ? outer.offset : left.offset;
        const size_t limit = std::min(bodies[i].size(), size_t(store / 4));
        const std::vector<uint32_t> prefix(bodies[i].begin(), bodies[i].begin() + limit);
        uint32_t tag = 0;
        if (!dartscan::unique_sequence(prefix, std::array<uint32_t, 3>{0xd29c2b81,
                0xf2a00061, 0xf81ff001}.data(), 3, &tag)) {
            __android_log_print(ANDROID_LOG_WARN, kTag,
                "folder layout padding prologue %zu not unique (tag=%#x want %#x)", i, tag,
                0xd29c2b81);
            return false;
        }
        if (tag + 12 != store) {
            __android_log_print(ANDROID_LOG_WARN, kTag,
                "folder layout padding %zu store=%#x does not follow tag=%#x", i, store, tag);
            return false;
        }
        unsigned rejoin = 0;
        for (size_t j = store / 4 + 4; j < bodies[i].size(); ++j)
            if ((bodies[i][j] & 0xfc000000) == 0x14000000
                && int64_t(va[i] + j * 4) + int64_t(home_layout::bl_imm_words(bodies[i][j])) * 4
                    == va[i] + store) ++rejoin;
        if (rejoin != 1) {
            __android_log_print(ANDROID_LOG_WARN, kTag,
                "folder layout padding %zu rejoin count=%u want 1", i, rejoin);
            return false;
        }
    }
    uint32_t center = 0, independent_center = 0;
    if (!home_layout::folder_center_pool(bodies[8], center)
        // The independent semantic root is convertTextAlignment's own
        // TEXT_ALIGNMENT_CENTER branch (index 13). It must agree with
        // _resolveEffectiveTextAlign's root, so a launcher that changes one and not
        // the other refuses the bank instead of half-centring the title.
        || !home_layout::folder_text_alignment_center_pool(bodies[13], independent_center)
        || center != independent_center) {
        __android_log_print(ANDROID_LOG_WARN, kTag,
            "folder layout text-align roots disagree resolve=%#x convert=%#x", center,
            independent_center);
        return false;
    }
    // A semantic start root and independently decoded stores replace the old
    // four literal words (whose pool offsets changed across launcher builds).
    uint32_t start = 0, text = 0, editor = 0;
    if (!home_layout::folder_start_pool(bodies[13], start)
        || !home_layout::folder_text_align_store(bodies[4], va[4], start, text)
        || !home_layout::folder_text_align_store(bodies[5], va[5], start, editor)) {
        __android_log_print(ANDROID_LOG_WARN, kTag,
            "folder layout semantic TextAlign stores unresolved start=%#x text=%#x editor=%#x",
            start, text, editor);
        return false;
    }
    // Slot 7: relocate the freshly built Container rather than the outer Stack. The
    // window is four instructions - exactly the 4-word patch budget - and rewriting the
    // Container's own alignment field needs neither a new allocation nor the enum index
    // arithmetic the Stack route depended on. Any step that cannot be proven refuses the
    // whole bank: a half-relocated Container is worse than an untouched one, because a
    // mis-centred title is indistinguishable from several unrelated causes.
    //
    // Nothing here derives the outer Stack's alignment slot any more. That scan existed
    // only to forge slot 7's return value; the inner route writes the Container's own
    // field and lets the launcher's instructions run unchanged, so the whole
    // `column`/`stack_field`/`start_pool` chain - and the `Stack.updateRenderObject`
    // admission it needed - is gone rather than left behind as unused evidence.
    home_layout::FolderInnerContainer inner;
    if (!home_layout::folder_inner_container(bodies[4], bodies[14], bodies[15],
            va[4], inner)) {
        __android_log_print(ANDROID_LOG_WARN, kTag,
            "folder layout inner Container plan unresolved; bank refused");
        return false;
    }
    // _encodeParagraphStyle is the paragraph encoder: it forwards TextAlign.index
    // into an Int32 field. There is no Smi shift here - Enum.index is an UNBOXED
    // 64-bit int, not a Smi.
    unsigned index_hits = 0; int index_field = -1;
    for (size_t j = 0; j + 2 < bodies[12].size(); ++j) {
        const auto &w = bodies[12];
        if ((w[j] & 0xffe00fff) == 0xf8400022 && w[j + 1] == 0x93407c42
            && w[j + 2] == 0xb801b002) { index_field = imm9(w[j]); ++index_hits; }
    }
    if (index_hits != 1 || index_field <= 0 || index_field > 255) {
        __android_log_print(ANDROID_LOG_WARN, kTag,
            "folder layout paragraph index hits=%u field=%d want exactly 1 in 1..255",
            index_hits, index_field);
        return false;
    }
    const uint32_t offsets[] = {0, cell.offset, outer.offset, left.offset, text, editor, cling.offset, 0};
    const void *entries[] = {reinterpret_cast<void *>(hc_folder_layout_0_entry),
        reinterpret_cast<void *>(hc_folder_layout_1_entry), reinterpret_cast<void *>(hc_folder_layout_2_entry),
        reinterpret_cast<void *>(hc_folder_layout_3_entry), reinterpret_cast<void *>(hc_folder_layout_4_entry),
        reinterpret_cast<void *>(hc_folder_layout_5_entry), reinterpret_cast<void *>(hc_folder_layout_6_entry), reinterpret_cast<void *>(hc_folder_layout_7_entry)};
    std::array<Slot, 8> prepared{};
    for (size_t i = 0; i < prepared.size(); ++i) {
        auto &slot = prepared[i];
        // Slot 7 is the only one whose target is not expressed as symbol+offset: the
        // replay window is an absolute VA derived from _buildText's own instructions,
        // so the base moves with it rather than being the Stack's `column` store.
        const uint32_t target = (i == 7) ? inner.window : ((i == 1) ? cell_va : va[i]) + offsets[i];
        if (!bind_dart_target(target, slot.address, slot.source, slot.original_words)) {
            __android_log_print(ANDROID_LOG_WARN, kTag,
                "folder layout slot %zu unbindable at target=%#x (symbol va=%#x offset=%#x)", i,
                target, va[i], offsets[i]);
            g_folder_layout_checked = false; // Mapping/reader may settle on the next pass.
            return false;
        }
        slot.replacement = const_cast<void *>(entries[i]); slot.original = &hc_folder_layout_original[i];
    }
    g_folder_cell_width_field = cell.field; g_folder_gap_field = gap;
    g_folder_screen_width_field = width; g_folder_screen_height_field = height;
    g_folder_controller_config_field = controller_config; g_folder_rx_value_field = rx_value;
    g_folder_cling_width_field = cling.field; g_folder_center_pool = center;
    g_folder_enum_index_field = index_field;
    // `dart_save` pushes 32 bytes onto x15 before the body runs; the closure's own
    // prologue published FP from x15 and then allocated `frame`, so FP sits
    // dart_save + frame above the saved x15 and the Container sits owner_slot below FP.
    // Fold all three into one distance so slot 7 needs no register it cannot read -
    // the splice never spills x29 and must not rely on the callee preserving it.
    g_folder_inner = inner;
    g_folder_inner_owner_local = 32 + inner.frame - inner.owner_slot;
    g_folder_inner_ready = true;
    for (size_t i = 0; i < prepared.size(); ++i) g_slots[kFolderLayoutSlotBase + i] = prepared[i];
    g_folder_layout_slot_mask=0xff;g_folder_title_alignment_axes={};g_folder_layout_bound = true;
    __android_log_print(ANDROID_LOG_INFO, kTag,
        "folder layout bank bound=8 fields=%d/%d/%d/%d center_pool=%x inner=%#x/%#x/%#x/%#x roots=%x/%x/%x",
        cell.field, gap, width, height, center, inner.window, inner.owner_slot, inner.frame,
        inner.alignment, inner.center_pool, inner.direction_pool[0], inner.direction_pool[1]);
    return true;
}

home_layout::BigFolderSizeSites g_big_folder_size_fields{};
bool g_big_folder_size_bound = false, g_big_folder_size_checked = false;
uintptr_t g_big_folder_size_begin = 0, g_big_folder_size_end = 0;
bool bind_big_folder_size() {
    if(g_big_folder_size_bound)return true;
    if(!g_dart||g_big_folder_size_checked)return false;
    resolve_grid_fields(home_layout::kDropGeometrySymbol);
    if(!g_grid_field.usable())return false;
    const char* names[]={"BigFolderCommonStrategy.calItemSize","FolderLayoutStrategy.calItemSize",
        "FolderIconGetxController.folderIconSize","GridController.currentConfig","RxObjectMixin.value"};
    std::array<std::vector<uint32_t>,5> bodies;
    uint32_t vas[5]{},spans[5]{};
    for(unsigned i=0;i<5;++i){uint32_t ignored=0;
        if(!home_layout_engine::HomeLayoutEngineFindSymbol(names[i],&vas[i],&ignored)
            ||!dartscan::function_span(vas[i],&spans[i])||!dart_function_words(vas[i],spans[i],bodies[i]))return false;
    }
    uint32_t check=0,ignored=0,span=0;std::vector<uint32_t> check_body;
    if(!home_layout_engine::HomeLayoutEngineFindSymbol("FolderIconGetxController.checkOrUpdateStrategy",&check,&ignored)
        ||!dartscan::function_span(check,&span)||!dart_function_words(check,span,check_body))return false;
    const char* helper_names[]={"BigFolderCommonStrategy._calItemSizeByWidth",
        "BigFolderCommonStrategy._calItemSizeByHeight"};
    std::array<std::vector<uint32_t>,2> helpers;uint32_t helper_vas[2]{};
    for(unsigned i=0;i<2;++i){uint32_t helper_span=0;
        if(!home_layout_engine::HomeLayoutEngineFindSymbol(helper_names[i],&helper_vas[i],&ignored)
            ||!dartscan::function_span(helper_vas[i],&helper_span)
            ||!dart_function_words(helper_vas[i],helper_span,helpers[i]))return false;
    }
    home_layout::BigFolderDockGetter dock;
    dock.check_va=check;
    const bool has_getter=home_layout_engine::HomeLayoutEngineFindSymbol(
        "FolderIconGetxController.isInHotseat",&dock.getter_va,&ignored)
        &&dartscan::function_span(dock.getter_va,&span)&&dart_function_words(dock.getter_va,span,dock.words);
    g_big_folder_size_checked=true;
    home_layout::BigFolderSizeSites fields;
    if(!home_layout::big_folder_size_sites(bodies,check_body,g_grid_field,fields,has_getter?&dock:nullptr)
        ||!home_layout::big_folder_preview_sites(bodies[0],vas[0],helpers,helper_vas,fields))
        return layout_contract_declined(8,20,"strategy/preview producer-consumer fields or live frame roles could not be proved");
    // Prove each grid receiver is the named currentConfig result, and the reactive
    // getter is the named Rx implementation. Keep all these original BL PCs untouched.
    if(!home_layout::big_folder_callers(bodies,vas,fields))
        return layout_contract_declined(8,21,"grid config, reactive value or parent call does not match");
    void* entries[]={reinterpret_cast<void*>(hc_big_folder_size_0_entry),reinterpret_cast<void*>(hc_big_folder_size_1_entry),
        reinterpret_cast<void*>(hc_big_folder_size_2_entry),reinterpret_cast<void*>(hc_big_folder_size_3_entry),reinterpret_cast<void*>(hc_big_folder_size_4_entry),reinterpret_cast<void*>(hc_big_folder_size_5_entry),
        reinterpret_cast<void*>(hc_big_folder_size_6_entry)};
    std::array<Slot,7> prepared{};const unsigned owners[]={0,1,1,2,2};
    for(unsigned i=0;i<7;++i){auto& slot=prepared[i];
        if(!bind_dart_target((i<5?vas[owners[i]]:helper_vas[i-5])+fields.site[i],slot.address,slot.source,slot.original_words))return false;
        slot.replacement=entries[i];slot.original=&hc_big_folder_size_original[i];
    }
    g_big_folder_size_fields=fields;
    g_big_folder_size_begin=g_dart->load_base+vas[0];g_big_folder_size_end=g_big_folder_size_begin+spans[0];
    for(unsigned i=0;i<7;++i){g_slots[kBigFolderSizeSlotBase+i]=prepared[i];hc_big_folder_size_resume[i]=prepared[i].address+16;}
    g_big_folder_size_bound=true;
    __android_log_print(ANDROID_LOG_INFO,kTag,"big folder workspace size bank bound: 7 original scalar sites; preview inputs synchronized; no shared grid writes");
    return true;
}

bool g_folder_geometry_checked=false;
home_layout::FolderGeometryContract g_folder_geometry_contract{};
void bind_folder_geometry() {
    resolve_grid_fields(home_layout::kDropGeometrySymbol);
    if (!g_grid_field.usable() || g_slots[kFolderGeometrySlotBase].address != 0 || !g_dart || g_folder_geometry_checked) return;
    const char* names[]={"WidgetPositionUtil.getCellPosition","FolderIconGetxController.calOriginPreviewIconLoc",
        "GridController.currentConfig","Inst|find","WidgetPositionUtil.transformPointX",
        "RxObjectMixin.value","SwipeController.isRtl","Offset.translate"};
    uint32_t va[8]{};std::array<std::vector<uint32_t>,8> bodies;
    for(unsigned i=0;i<8;++i){uint32_t size=0,span=0;
        if(!home_layout_engine::HomeLayoutEngineFindSymbol(names[i],&va[i],&size)
            ||!dartscan::function_span(va[i],&span)||!dart_function_words(va[i],span,bodies[i]))return;}
    if(!g_runtime_features.geometry)return;
    const auto& grid=*g_runtime_features.geometry;
    if(home_layout::features::grid_field_identity(grid.fields)!=home_layout::features::grid_field_identity(g_grid_field))return;
    g_folder_geometry_checked=true;
    home_layout::FolderGeometryContract contract;
    if(!home_layout::features::folder_geometry_from_roots(va,bodies,grid,contract,
        [](uint32_t address,size_t count,std::vector<uint32_t>& out){return dart_words(address,count,out);})){
        layout_contract_declined(6,20,"geometry instruction/branch/callee profile or frame role aliases changed");return;
    }
    const void *entries[]={reinterpret_cast<void *>(hc_layout_folder_0_entry),
        reinterpret_cast<void *>(hc_layout_folder_1_entry),reinterpret_cast<void *>(hc_layout_folder_2_entry),
        reinterpret_cast<void *>(hc_layout_folder_3_entry),reinterpret_cast<void *>(hc_layout_folder_4_entry)};
    std::array<Slot,5> candidates{};
    for(unsigned i=0;i<5;++i){const unsigned owner=(i<2||i==4)?0:1;
        auto& slot=candidates[i];
        if(!bind_dart_target(va[owner]+contract.site[i],slot.address,slot.source,slot.original_words))return;
        slot.replacement=const_cast<void*>(entries[i]);slot.original=&hc_layout_folder_original[i];}
    g_folder_geometry_contract=contract;
    for(unsigned i=0;i<5;++i){g_slots[kFolderGeometrySlotBase+i]=candidates[i];hc_layout_folder_resume[i]=candidates[i].address+16;}
    __android_log_print(ANDROID_LOG_INFO,kTag,"folder geometry bank bound at semantic sites=%zu first=%#llx",candidates.size(),
        static_cast<unsigned long long>(candidates[0].address));
}


// All consumers use one atomically admitted geometry contract from owning bodies.
home_layout::DropGeometryFields drop_geometry_fields() {
    return home_layout::drop_geometry_fields(g_grid_field);
}
void resolve_grid_fields(const char *) {
    if(g_grid_field.usable())return;
    if(!ensure_runtime_features()||!g_runtime_features.geometry)return;
    const auto& found=g_runtime_features.geometry->fields;
    g_grid_field=found;
    __android_log_print(ANDROID_LOG_INFO, kTag,
        "grid contract admitted cols=%d rows=%d origin=%d item=%d,%d cell=%d,%d occupied=%d",
        found.columns, found.rows, found.origin, found.item_col, found.item_row,
        found.cell_width, found.cell_height, found.occupied_grid);
}

home_layout::DropGeometryContract g_drop_geometry_contract{};
void bind_drop_geometry() {
    if (g_slots[kDropGeometrySlotBase].address != 0 || !g_dart) return;
    if(!ensure_runtime_features()||!g_runtime_features.geometry) {
        layout_contract_declined(5,20,"workspace stride/item/count/global-transform feature missing or ambiguous");return;
    }
    const auto& feature=*g_runtime_features.geometry;
    const auto va=feature.drop;
    const auto& contract=feature.landing;
    resolve_grid_fields(nullptr);
    if(!g_grid_field.usable())return;
    const void *entries[] = {reinterpret_cast<void *>(hc_layout_drop_0_entry),
        reinterpret_cast<void *>(hc_layout_drop_1_entry)};
    std::array<Slot, 2> candidates{};
    for (size_t i = 0; i < candidates.size(); ++i) {
        auto &slot = candidates[i];
        if (!bind_dart_target(va + contract.site[i], slot.address, slot.source,
                slot.original_words)) return;
        slot.replacement = const_cast<void *>(entries[i]);
        slot.original = &hc_layout_drop_original[i];
    }
    g_drop_geometry_contract=contract;
    for (size_t i = 0; i < candidates.size(); ++i) {
        g_slots[kDropGeometrySlotBase + i] = candidates[i];
        hc_layout_drop_resume[i] = candidates[i].address + 16;
    }
    const home_layout::DropGeometryFields field = drop_geometry_fields();
    __android_log_print(ANDROID_LOG_INFO, kTag,
        "drop geometry bank bound at scanned sites=%zu cols=%d rows=%d origin=%d "
        "item=%d,%d usable=%d", candidates.size(), field.columns, field.rows, field.origin,
        field.item_col, field.item_row, field.usable() ? 1 : 0);
}

// A bounded first-render dependency bank. General knob binding also resolves
// folder/indicator families, which must remain on the worker.
void bind_workspace_geometry_first_render() {
    if(!ensure_runtime_features()||!g_runtime_features.geometry)return;
    resolve_grid_fields(home_layout::kDropGeometrySymbol);
    if(!g_grid_field.usable())return;
    const auto& feature=*g_runtime_features.geometry;
    std::array<Slot,2> prepared{};
    const uint32_t owners[]={feature.cell,feature.occupied};
    void* entries[]={reinterpret_cast<void*>(hc_layout_workspace_entry),
        reinterpret_cast<void*>(hc_layout_workspace_occupied_entry)};
    for(size_t i=0;i<2;++i){
        if(g_knobs[i+2].hook_address)return; // Already owned by the general bank.
        auto& slot=prepared[i];
        if(!bind_dart_target(owners[i]+feature.patches[i],slot.address,slot.source,slot.original_words))return;
        slot.replacement=entries[i];slot.original=g_knobs[i+2].hook_original;
    }
    for(size_t i=0;i<2;++i){
        auto& knob=g_knobs[i+2];const auto& slot=prepared[i];
        knob.symbol=kKnobHookSymbols[i+2];knob.hook_mode=true;
        knob.hook_entry=entries[i];knob.hook_address=slot.address;
        knob.hook_source=slot.source;knob.hook_words=slot.original_words;
        knob.getter=owners[i];knob.getter_size=feature.sizes[i];
        g_geometry_frame[i]=feature.frames[i];
        g_slots[kKnobHookSlotBase+i+2]=slot;
    }
}

size_t bind_knobs() {
    if(!g_first_render_discovery&&!home_layout_engine::InLoaderCallback()
        &&!g_knob_bind_retry.due(monotonic_ms()))return 0;
    if (!ensure_dart_library()) return 0;
    resolve_grid_fields(home_layout::kDropGeometrySymbol);

    // The shipped hook targets, unless the calibration channel retargeted the knob already.
    for (size_t index = 0; index < g_knobs.size(); ++index) {
        if (kKnobHookSymbols[index] == nullptr || g_knobs[index].hook_mode) continue;
        g_knobs[index].hook_mode = true;
        g_knobs[index].symbol = kKnobHookSymbols[index];
    }

    // Hook-mode knobs: resolve the layout aggregator and bind its entry for the geometry trampoline.
    for (KnobRuntime &knob : g_knobs) {
        if (!knob.hook_mode || knob.hook_address != 0) continue;
        const size_t index=size_t(&knob-g_knobs.data());
        const bool feature_geometry=index>=2&&index<=4&&knob.symbol==kKnobHookSymbols[index];
        const bool feature_scalar=index<2&&knob.symbol==kKnobHookSymbols[index];
        const bool feature_margin=index==5&&knob.symbol==kKnobHookSymbols[index];
        const bool feature_policy=index==6&&knob.symbol==kKnobHookSymbols[index];
        const bool feature_slide=index==7&&knob.symbol==kKnobHookSymbols[index];
        uint32_t va=0,size=0;
        if(feature_scalar) {
            if(!ensure_runtime_features())continue;
            const auto& feature=index==0?g_runtime_features.dock_margin:g_runtime_features.folder_row;
            if(!feature) {
                layout_contract_declined(unsigned(index),20,"linked layout scalar feature missing or ambiguous");continue;
            }
            va=feature->source.target;size=feature->size;
            if(index==0) {
                for(size_t i=0;i<feature->margin_callers.size();++i)
                    hc_hotseat_margin_callers[i]=g_dart->load_base+feature->margin_callers[i];
                __atomic_store_n(&hc_hotseat_total_caller,g_dart->load_base+feature->total_margin_caller,__ATOMIC_RELEASE);
                __atomic_store_n(&hc_hotseat_margin_caller_count,uint32_t(feature->margin_callers.size()),__ATOMIC_RELEASE);
            }
            __android_log_print(ANDROID_LOG_INFO,kTag,"layout scalar feature=%s source=%#x consumer=%#x field=%d payload=%d; executable linkage",
                index==0?"dock_margin":"folder_row_spacing",va,feature->consumer,feature->source.field,feature->source.payload);
        } else if(feature_geometry) {
            if(!ensure_runtime_features()||!g_runtime_features.geometry)continue;
            const auto& feature=*g_runtime_features.geometry;
            va=index==2?feature.cell:index==3?feature.occupied:feature.hotseat;
            size=feature.sizes[index-2];
            if(!va||size<16)continue;
        } else if(feature_margin) {
            if(!ensure_runtime_features()||!g_runtime_features.indicator_margin) {
                layout_contract_declined(9,21,"Insets producer/deflation/constructor graph missing or ambiguous");continue;
            }
            va=g_runtime_features.indicator_margin->owner;size=g_runtime_features.indicator_margin->size;
        } else if(feature_policy) {
            if(!ensure_runtime_features()||!g_runtime_features.indicator_policy)continue;
            va=g_runtime_features.indicator_policy->owner;size=g_runtime_features.indicator_policy->size;
        } else if(feature_slide) {
            if(!ensure_runtime_features()||!g_runtime_features.indicator_slide)continue;
            va=g_runtime_features.indicator_slide->owner;size=g_runtime_features.indicator_slide->size;
        } else if(!home_layout_engine::HomeLayoutEngineFindSymbol(knob.symbol.c_str(),&va,&size)||size<16)continue;
        uint32_t capsule_patch_va = 0, policy_patch_offset = 0, slide_patch_offset = 0;
        if (&knob == &g_knobs[5]) {
            if (knob.symbol == "Workspace._createIndicator") {
                const auto& feature=*g_runtime_features.indicator_margin;
                capsule_patch_va=feature.owner+feature.patch;
                g_indicator_edge_cid=feature.layout.cid;g_indicator_layout=feature.layout;
                knob.hook_entry = reinterpret_cast<void *>(hc_layout_capsule_entry);
            } else {
                knob.hook_entry = reinterpret_cast<void *>(hc_layout_dart_IndicatorMargin_entry);
            }
        }
        const bool indicator_policy = &knob == &g_knobs[6]
            && knob.symbol == "LauncherIndicatorState._buildScreenIndicator";
        if (indicator_policy) {
            policy_patch_offset=g_runtime_features.indicator_policy->gate;
            knob.hook_entry = reinterpret_cast<void *>(hc_layout_indicator_policy_entry);
        }
        const bool indicator_slide = &knob == &g_knobs[7]
            && knob.symbol == "LauncherIndicatorState._showIndicator";
        if (indicator_slide) {
            const auto& feature=*g_runtime_features.indicator_slide;
            slide_patch_offset=feature.patch;
            hc_layout_indicator_idle_caller=g_dart->load_base+feature.idle_caller;
            knob.hook_entry = reinterpret_cast<void *>(hc_layout_indicator_slide_only_entry);
        }
        uint32_t geometry_patch_offset = 0;
        const bool workspace_cell = &knob == &g_knobs[2]
            && knob.symbol == "GridCellDelegate.performLayout";
        const bool workspace_occupied = &knob == &g_knobs[3]
            && knob.symbol == "GridOccupiedCellDelegate.performLayout";
        const bool hotseat_horizontal = &knob == &g_knobs[4]
            && knob.symbol == "HotSeatLayoutDelegate.cellLayout";
        if (workspace_cell || workspace_occupied) {
            if (!g_grid_field.usable()) continue;
            if(feature_geometry) {
                const auto& feature=*g_runtime_features.geometry;
                geometry_patch_offset=feature.patches[index-2];g_geometry_frame[index-2]=feature.frames[index-2];
            } else if(!workspace_geometry_code_compatible(va,workspace_occupied,&geometry_patch_offset))continue;
            knob.hook_entry = workspace_cell
                ? reinterpret_cast<void *>(hc_layout_workspace_entry)
                : reinterpret_cast<void *>(hc_layout_workspace_occupied_entry);
        }
        if (&knob == &g_knobs[2] && knob.symbol == "Container.build") {
            knob.hook_entry = reinterpret_cast<void *>(hc_layout_container_probe_entry);
        }
        if (hotseat_horizontal) {
            if (g_grid_field.dock_columns <= 0 || g_grid_field.dock_item <= 0
                || g_grid_field.dock_info <= 0) continue;
            if(feature_geometry) {
                const auto& feature=*g_runtime_features.geometry;
                geometry_patch_offset=feature.patches[2];g_geometry_frame[2]=feature.frames[2];
            } else if(!hotseat_geometry_code_compatible(va,&geometry_patch_offset))continue;
            knob.hook_entry = reinterpret_cast<void *>(hc_layout_hotseat_horizontal_entry);
        }
        const bool workspace_splice = workspace_cell || workspace_occupied || hotseat_horizontal
            || capsule_patch_va != 0 || indicator_policy || indicator_slide;
        const uint32_t patch_va = capsule_patch_va != 0 ? capsule_patch_va : va + (indicator_slide ? slide_patch_offset : indicator_policy ? policy_patch_offset : (workspace_cell || workspace_occupied || hotseat_horizontal) ? geometry_patch_offset : 0);
        if (!bind_dart_target(patch_va, knob.hook_address, knob.hook_source, knob.hook_words)) continue;
        if (!workspace_splice && knob.hook_words[0] != kDartPrologue) {
            knob.hook_address = 0;
            continue;
        }
        knob.getter = va;
        knob.getter_size = size;
    }
    // The page-dot companion is independent of the field-write experiments: it is a hook target, so
    // it binds and arms even when the field-write channel is off (the default).
    bind_indicator_dot_target();
    bind_folder_geometry();
    bind_drop_geometry();
    if (!g_field_writes_enabled.load(std::memory_order_relaxed)) {
        size_t hooked = 0;
        for (const KnobRuntime &knob : g_knobs) {
            if (knob.hook_address != 0) ++hooked;
        }
        return hooked;
    }

    if (g_config_capture_va == 0) {
        uint32_t size = 0;
        home_layout_engine::HomeLayoutEngineFindSymbol("GridController.currentConfig", &g_config_capture_va,
            &size);
    }
    if (g_dock_capture_va == 0) {
        uint32_t size = 0;
        home_layout_engine::HomeLayoutEngineFindSymbol("HotSeatsConstants2._dockGridConfig", &g_dock_capture_va,
            &size);
    }
    if (g_config_capture_va == 0 || g_dock_capture_va == 0) return 0;

    // Pass one: accessors that reach a captured singleton, decoded into a field path.
    for (KnobRuntime &knob : g_knobs) {
        if (knob.hook_mode || knob.path.load(std::memory_order_relaxed) != 0) continue;
        uint32_t va = 0;
        uint32_t size = 0;
        if (!home_layout_engine::HomeLayoutEngineFindSymbol(knob.symbol.c_str(), &va, &size) || size < 16) {
            continue;
        }
        std::vector<uint32_t> code;
        // Bound the scan by the symbol's own size: reading past the end would pick a neighbouring
        // function's field read, which is how searchBarWidthPx first decoded as searchBarWidthDeltaPx.
        const size_t words = std::clamp<size_t>(size / 4, 8, 48);
        if (!dart_words(va, words, code) || code.empty() || code[0] != kDartPrologue) continue;
        FieldPath path;
        if (!decode_path(code, va, g_config_capture_va, g_dock_capture_va, path)) continue;
        knob.getter = va;
        knob.path.store(pack_path(path.object, path.off0, path.off1), std::memory_order_release);
        /*
         * The decoded path, printed once when it binds. The startup snapshot prints each knob before
         * `bind_knobs` has run, so without this line the offset that is actually written - the one
         * thing a field-write experiment has to get right - is never visible on the device.
         */
        __android_log_print(ANDROID_LOG_INFO, kTag,
            "layout field path %s object=%u off0=%d off1=%#x va=%#x",
            knob.symbol.c_str(), static_cast<unsigned>(path.object), path.off0, path.off1, va);
        if (path.off0 > 0 && g_device_object_offset < 0) g_device_object_offset = path.off0;
    }
    /*
     * There is deliberately no second pass.
     *
     * A fallback used to take the nested-object offset from a *different* accessor and combine it with
     * a receiver-relative field read, which produced a path nothing had proved: the offset belonged to
     * one object and the field to whatever the caller happened to pass. Writing an eight-byte double
     * through such a path corrupted the Dart heap and the launcher died inside libhyper_os_flutter.so.
     * A knob is now bound only when its own accessor decodes the whole path - a call to a captured
     * singleton followed by the field read - and is otherwise simply left unbound.
     */
    size_t bound = 0;
    for (const KnobRuntime &knob : g_knobs) {
        const bool ready = knob.hook_mode ? knob.hook_address != 0
                                          : knob.path.load(std::memory_order_relaxed) != 0;
        if (ready) ++bound;
    }
    return bound;
}

size_t arm_captures() {
    /*
     * Every refusal says which one it was, once per distinct reason.
     *
     * The pair is all-or-nothing - one failing `bind_dart_target` leaves both capture slots out - and
     * the worker's startup snapshot prints `captures=0` either way. That made "the field-write path
     * was never enabled" and "the path was enabled but a bind failed" indistinguishable on a live
     * device, which cost a whole calibration round.
     */
    const auto decline = [](const char *why) -> size_t {
        static const char *last = nullptr;
        if (last != why) {
            last = why;
            __android_log_print(ANDROID_LOG_WARN, kTag, "layout capture arm declined: %s", why);
        }
        return 0;
    };
    if (g_captures_armed) return 0;
    if (g_slots[kConfigCaptureSlot].backend_owned || g_slots[kDockCaptureSlot].backend_owned) {
        if (g_slots[kConfigCaptureSlot].address != g_config_capture_address
            || g_slots[kDockCaptureSlot].address != g_dock_capture_address) {
            return decline("capture ownership changed; old slots retained");
        }
        g_captures_armed = true;
        return 2; // The restarted worker adds the retained slots to its own order.
    }
    if (g_config_capture_va == 0 || g_dock_capture_va == 0) {
        return decline("capture symbol unresolved");
    }
    if (!bind_dart_target(g_config_capture_va, g_config_capture_address, g_config_capture_source,
            g_config_capture_words)) {
        return decline("config bind_dart_target failed");
    }
    if (!bind_dart_target(g_dock_capture_va, g_dock_capture_address, g_dock_capture_source,
            g_dock_capture_words)) {
        return decline("dock bind_dart_target failed");
    }
    g_slots[kConfigCaptureSlot] = {g_config_capture_address,
        reinterpret_cast<void *>(hc_layout_config_capture_entry),
        &hc_layout_config_capture_original, g_config_capture_source, g_config_capture_words};
    g_slots[kDockCaptureSlot] = {g_dock_capture_address,
        reinterpret_cast<void *>(hc_layout_dock_capture_entry),
        &hc_layout_dock_capture_original, g_dock_capture_source, g_dock_capture_words};
    g_captures_armed = true;
    __android_log_print(ANDROID_LOG_INFO, kTag, "layout captures armed config_va=%#x dock_va=%#x",
        g_config_capture_va, g_dock_capture_va);
    return 2;
}

bool bind_title_color() {
    if (g_title_color_bound) return true;
    if (g_title_color.load(std::memory_order_acquire) == home_title::kDefaultColor || !g_dart) return false;
    uint32_t getter=0, size=0, clone=0, builder=0;
    std::vector<uint32_t> code, allocator, nursery_code;
    if (!home_layout_engine::HomeLayoutEngineFindSymbol("ShortcutIconWidget.getTextColor", &getter, &size)
        || !home_layout_engine::HomeLayoutEngineFindSymbol("Color.withAlpha", &clone, &size)
        || !dartscan::body(clone, code)
        || !home_layout_engine::HomeLayoutEngineFindSymbol("ShortcutIconWidget._buildTextWidget", &builder, &size)) return false;
    home_dynamic::ColorLayout layout;unsigned hits=0;
    for(size_t i=0;i<code.size();++i) {
        uint32_t factory=0, tag=0, nursery=0;
        if(!bl_target(code[i],clone+static_cast<uint32_t>(i*4),&factory)
            || !dart_words(factory,3,allocator) || !home_dynamic::tag(allocator,tag)
            || (allocator[2]&0xfc000000u)!=0x14000000u
            || !bl_target(allocator[2]|0x80000000u,factory+8,&nursery)
            || !dart_words(nursery,7,nursery_code)
            || nursery_code[0]!=0xd3482c44 || nursery_code[1]!=0xd37cec84
            || (nursery_code[2]&0xffc07fffu)!=0xa9401740u
            || nursery_code[3]!=0x8b040003 || nursery_code[4]!=0xeb0300bf
            || !home_dynamic::ux(nursery_code[6]^0x00400000u,26,3)) continue;
        home_dynamic::ColorLayout candidate;
        if(!home_dynamic::color_fields(code,tag,candidate))continue;
        candidate.top=((nursery_code[2]>>15)&127)*8;candidate.end=candidate.top+8;
        if(home_dynamic::uoff(nursery_code[6])!=candidate.top || !candidate.usable())continue;
        ++hits;layout=candidate;
    }
    if(hits!=1)return false;
    std::vector<uint32_t> body;uint32_t selected=0;unsigned selected_hits=0;
    if(!dartscan::body(builder,body))return false;
    for(size_t i=2;i+3<body.size();++i) {
        uint32_t target=0;
        if(!bl_target(body[i-2],builder+static_cast<uint32_t>((i-2)*4),&target) || target!=getter
            || body[i-1]!=0xaa0003e1u
            || !home_dynamic::stx(body[i],29,1) || !home_dynamic::ux(body[i+1],26,0)
            || !home_dynamic::ux(body[i+2],0,0) || body[i+3]!=0x6b16001fu)continue;
        ++selected_hits;selected=static_cast<uint32_t>(i*4);
    }
    if(selected_hits!=1)return false;
    uintptr_t address=0;nhk::CodeSource source{};Words words{};
    if(!bind_dart_target(builder+selected,address,source,words) || address>UINTPTR_MAX-16)return false;
    g_title_color_layout=layout;
    hc_title_color_frame=home_dynamic::imm9(body[selected/4]);
    hc_title_color_thread=home_dynamic::uoff(body[selected/4+1]);
    hc_title_color_static=home_dynamic::uoff(body[selected/4+2]);
    hc_title_color_continue=address+16;
    g_slots[kTitleColorSlot]={address,reinterpret_cast<void*>(hc_title_color_entry),&hc_title_color_original,source,words};
    g_title_color_bound=true;return true;
}

// Desktop folder labels have their own style closure; shortcut title banks never
// reach this path. Derive both no-call replay windows from current semantic roots.
bool bind_folder_title() {
    if(!g_dart)return false;
    uint32_t builder=0,value=0,font=0,size=0;
    home_dynamic::Body body;home_folder_title::Sites sites;
    if(!home_layout_engine::HomeLayoutEngineFindSymbol("FolderIconWidget._buildText",&builder,&size)
        || !home_layout_engine::HomeLayoutEngineFindSymbol("RxObjectMixin.value",&value,&size)
        || !home_layout_engine::HomeLayoutEngineFindSymbol("GridConfig.getTitleTextSize",&font,&size)
        || !dartscan::body(builder,body)
        || !home_folder_title::resolve(body,builder,value,font,sites))return false;
    bool added=false;
    if(!g_slots[kFolderTitleColorSlot].address && g_title_color_bound) {
        uintptr_t address=0;nhk::CodeSource source{};Words words{};
        if(bind_dart_target(builder+sites.color,address,source,words) && address<=UINTPTR_MAX-16) {
            hc_folder_title_color_frame=sites.color_frame;
            hc_folder_title_color_thread=sites.thread;hc_folder_title_color_static=sites.statics;
            hc_folder_title_color_continue=address+16;
            g_slots[kFolderTitleColorSlot]={address,reinterpret_cast<void*>(hc_folder_title_color_entry),
                &hc_folder_title_color_original,source,words};added=true;
        }
    }
    if(!g_slots[kFolderTitleScaleSlot].address
        && __atomic_load_n(&hc_folder_title_scale_bits,__ATOMIC_ACQUIRE)!=0x3ff0000000000000ULL) {
        uintptr_t address=0;nhk::CodeSource source{};Words words{};
        if(bind_dart_target(builder+sites.font,address,source,words) && address<=UINTPTR_MAX-16) {
            hc_folder_title_font_frame=sites.font_frame;hc_folder_title_nursery=sites.nursery;
            hc_folder_title_allocation=sites.allocation;hc_folder_title_scale_continue=address+16;
            g_slots[kFolderTitleScaleSlot]={address,sites.end_register==4
                ? reinterpret_cast<void*>(hc_folder_title_scale4_entry) : reinterpret_cast<void*>(hc_folder_title_scale_entry),
                &hc_folder_title_scale_original,source,words};added=true;
        }
    }
    if(added)__android_log_print(ANDROID_LOG_INFO,kTag,
        "folder title dynamic color=%d scale=%d frames=%lld/%lld",
        g_slots[kFolderTitleColorSlot].address!=0,g_slots[kFolderTitleScaleSlot].address!=0,
        static_cast<long long>(sites.color_frame),static_cast<long long>(sites.font_frame));
    return added;
}

/* Patch the no-call load/store window after AppIcon.build returns from its original font
 * getter. Its original Dart call PC/frame remain intact even on the initializer/GC path. */
// Replay only verified non-allocating model fields and the original nursery fast path.
// Bind once to this AOT image; no title/model/database mutation or relocated Dart BL.
bool bind_title_custom() {
    if(g_title_custom_bound.load(std::memory_order_acquire))return true;
    if(!__atomic_load_n(&hc_title_custom_enabled,__ATOMIC_ACQUIRE))return false;
    const auto declined=[&](unsigned stage,const char* why){
        if(g_title_custom_bind_failure.exchange(stage,std::memory_order_relaxed)!=stage)
            __android_log_print(ANDROID_LOG_WARN,kTag,"custom title binding unavailable stage=%u reason=%s; original labels retained",stage,why);
        return false;
    };
    if(!g_dart||!ensure_runtime_features())return declined(1,"executable inventory not ready");
    if(!g_runtime_features.custom_title)return declined(2,"model/title/typed-string allocator graph missing or ambiguous");
    const auto& f=*g_runtime_features.custom_title;
    std::array<Slot,2> prepared{};
    void* entries[]={reinterpret_cast<void*>(hc_customtitle_0_entry),reinterpret_cast<void*>(hc_customtitle_1_entry)};
    for(unsigned i=0;i<2;++i){const auto& site=f.sites[i];auto& slot=prepared[i];
        if(!bind_dart_target(site.owner+site.patch,slot.address,slot.source,slot.original_words))return declined(3,"label replay window cannot be bound");
        for(auto word:slot.original_words)if((word&0xfc000000u)==0x94000000u)return declined(4,"replay window contains a managed call");
        slot.replacement=entries[i];slot.original=&hc_customtitle_originals[i];
    }
    g_custom_title_routing={g_dart->load_base,f};
    g_slots[kTitleCustomSlot]=prepared[0];g_slots[kCustomTitleDrawerSlot]=prepared[1];
    g_title_custom_bound.store(true,std::memory_order_release);
    g_title_custom_bind_failure.store(0,std::memory_order_relaxed);
    __android_log_print(ANDROID_LOG_INFO,kTag,"custom title runtime graph bound sites=2 controller_model=%d drawer_root=1 string_cids=%u/%u nursery=%#x/%#x; original GC calls retained",f.sites[0].model_field,f.strings.one_cid,f.strings.two_cid,f.strings.top,f.strings.end);
    return true;
}

// One report per changed failure stage; these binders also run on the loader callback.
// Atomic-only bookkeeping here: never add Binder, blocking locks or disk I/O to that callback.
std::array<std::atomic_uint32_t,7> g_scale_bind_failure{};
std::array<std::atomic_uint32_t,3> g_scale_live_diagnostic{{2,2,2}};
bool scale_bind_failure(unsigned feature,uint32_t stage,const char* detail) {
    constexpr const char* names[]={"folder_close_animation","widget_scale","folder_scale","app_icon_scale","desktop_dock_icon_scale","progress_icon_scale","folder_app_return_scale"};
    if(g_scale_bind_failure[feature].exchange(stage,std::memory_order_relaxed)!=stage)
        __android_log_print(ANDROID_LOG_WARN,kTag,
            "feature=%s state=unavailable stage=%u reason=%s; original launcher behavior retained",
            names[feature],stage,detail);
    return false;
}

bool bind_icon_render() {
    if(!g_dart)return scale_bind_failure(3,1,"Dart image not available yet");
    if(g_slots[kIconRenderSlotBase].address)return true;
    if(!ensure_runtime_features()||!g_runtime_features.icon)
        return scale_bind_failure(3,30,"unique executable icon dimensions producer/consumer graph unavailable");
    const uint32_t va=g_runtime_features.icon->app;
    const auto& shape=g_runtime_features.icon->render;
    std::array<Slot,2> prepared{};
    void *entries[]={reinterpret_cast<void*>(hc_icon_width_entry),reinterpret_cast<void*>(hc_icon_height_entry)};
    void **originals[]={&hc_icon_width_original,&hc_icon_height_original};
    const uint32_t offsets[]={shape.width,shape.height};
    for(unsigned i=0;i<2;++i){uintptr_t address=0;nhk::CodeSource source{};Words words{};
        if(!bind_dart_target(va+offsets[i],address,source,words))
            return scale_bind_failure(3,40+i,"AppIcon size replay window cannot be bound");
        prepared[i]={address,entries[i],originals[i],source,words};}
    for(unsigned i=0;i<2;++i)g_slots[kIconRenderSlotBase+i]=prepared[i];
    g_scale_bind_failure[3].store(0,std::memory_order_relaxed);
    __android_log_print(ANDROID_LOG_INFO,kTag,"icon render source resolved grid=%d value=%d width=%#x height=%#x",shape.grid,shape.value,va+shape.width,va+shape.height);
    return true;
}

bool bind_desktop_icon_render() {
    if(!g_dart)return scale_bind_failure(4,1,"Dart image not available yet");
    if(g_slots[kIconRenderSlotBase+2].address)return true;
    if(!ensure_runtime_features()||!g_runtime_features.desktop)
        return scale_bind_failure(4,32,"unique executable desktop/Dock dimensions, reactive source and drawing graph unavailable");
    const auto& feature=*g_runtime_features.desktop;
    const uint32_t wt=feature.width,ht=feature.height;
    const auto& ws=feature.ws;const auto& hs=feature.hs;
    std::array<Slot,4> prepared{};
    void *entries[]={reinterpret_cast<void*>(hc_desktop_icon_width_entry),reinterpret_cast<void*>(hc_desktop_icon_height_entry),reinterpret_cast<void*>(hc_dock_icon_width_entry),reinterpret_cast<void*>(hc_dock_icon_height_entry)};
    void **originals[]={&hc_desktop_icon_width_original,&hc_desktop_icon_height_original,&hc_dock_icon_width_original,&hc_dock_icon_height_original};
    const uint32_t sites[]={wt+ws.normal,ht+hs.normal,wt+ws.dock,ht+hs.dock};
    for(unsigned i=0;i<4;++i){uintptr_t address=0;nhk::CodeSource source{};Words words{};
        if(!bind_dart_target(sites[i],address,source,words))
            return scale_bind_failure(4,40+i,"desktop/Dock size replay window cannot be bound");
        prepared[i]={address,entries[i],originals[i],source,words};}
    for(unsigned i=0;i<4;++i)g_slots[kIconRenderSlotBase+2+i]=prepared[i];
    g_scale_bind_failure[4].store(0,std::memory_order_relaxed);
    __android_log_print(ANDROID_LOG_INFO,kTag,"icon canonical dimensions resolved normal=%#x/%#x dock=%#x/%#x fields=%d/%d",sites[0],sites[1],sites[2],sites[3],ws.value,hs.value);return true;
}

bool bind_folder_animation_scale() {
    if(!g_dart)return scale_bind_failure(0,1,"Dart image not available yet");
    if(g_slots[kFolderAnimScaleSlotBase].address)return true;
    if(!ensure_runtime_features()||!g_runtime_features.close)
        return scale_bind_failure(0,30,"unique executable folder close dimensions/cache/centering graph unavailable");
    const auto& feature=*g_runtime_features.close;
    const uint32_t builder=feature.init,cache=feature.cache;
    const auto& sites=feature.sites;const auto& cache_sites=feature.cache_sites;
    const void* entries[]={reinterpret_cast<void*>(hc_folder_anim_scale0_entry),
        reinterpret_cast<void*>(hc_folder_anim_scale1_entry),reinterpret_cast<void*>(hc_folder_anim_scale2_entry),
        reinterpret_cast<void*>(hc_folder_anim_scale3_entry),reinterpret_cast<void*>(hc_folder_anim_scale4_entry)};
    void** originals[]={&hc_folder_anim_scale0_original,&hc_folder_anim_scale1_original,&hc_folder_anim_scale2_original,
        &hc_folder_anim_scale3_original,&hc_folder_anim_scale4_original};
    std::array<Slot,kFolderAnimScaleSlotCount> slots{};
    for(unsigned i=0;i<slots.size();++i){uintptr_t address=0;nhk::CodeSource source{};Words words{};
        const uint32_t target=i<3?builder+sites[i]:cache+cache_sites[i-3];
        if(!bind_dart_target(target,address,source,words))
            return scale_bind_failure(0,40+i,"close-animation replay window cannot be bound");
        slots[i]={address,const_cast<void*>(entries[i]),originals[i],source,words};}
    for(unsigned i=0;i<slots.size();++i)g_slots[kFolderAnimScaleSlotBase+i]=slots[i];
    g_scale_bind_failure[0].store(0,std::memory_order_relaxed);
    __android_log_print(ANDROID_LOG_INFO,kTag,"folder close scale resolved dimensions=3 cached_origin=2");return true;
}

bool bind_folder_app_return_scale() {
    if(!g_dart)return scale_bind_failure(6,1,"Dart image not available yet");
    if(g_slots[kFolderReturnScaleSlotBase].address)return true;
    if(!ensure_runtime_features()||!g_runtime_features.app_return)
        return scale_bind_failure(6,30,"unique executable app-to-folder landing caller/dimensions graph unavailable");
    const auto& feature=*g_runtime_features.app_return;
    const uint32_t stable=feature.stable;const auto& sites=feature.sites;
    std::array<Slot,2> prepared{};
    void* entries[]={reinterpret_cast<void*>(hc_folder_return_width_entry),reinterpret_cast<void*>(hc_folder_return_height_entry)};
    void** originals[]={&hc_folder_return_width_original,&hc_folder_return_height_original};
    for(unsigned i=0;i<2;++i){uintptr_t address=0;nhk::CodeSource source{};Words words{};
        if(!bind_dart_target(stable+sites[i],address,source,words))
            return scale_bind_failure(6,40+i,"app-to-folder scalar replay window cannot be bound");
        prepared[i]={address,entries[i],originals[i],source,words};
    }
    for(unsigned i=0;i<2;++i)g_slots[kFolderReturnScaleSlotBase+i]=prepared[i];
    g_scale_bind_failure[6].store(0,std::memory_order_relaxed);
    __android_log_print(ANDROID_LOG_INFO,kTag,"folder app return scale resolved dimensions=2 source=canonical-icon-before-centering");
    return true;
}

bool bind_dock_position() {
    if(!g_dart)return false;
    if(g_slots[kDockPositionSlotBase].address)return true;
    if(!ensure_runtime_features()||!g_runtime_features.dock_position)return false;
    const auto& f=*g_runtime_features.dock_position;
    std::array<Slot,2> prepared{};
    void* entries[]={reinterpret_cast<void*>(hc_dock_position0_entry),reinterpret_cast<void*>(hc_dock_position1_entry)};
    for(unsigned i=0;i<2;++i){uintptr_t address=0;nhk::CodeSource source{};Words words{};
        if(!bind_dart_target(f.owner+f.sites[i],address,source,words))return false;
        prepared[i]={address,entries[i],&hc_dock_position_originals[i],source,words};
    }
    g_dock_position_feature=f;
    for(unsigned i=0;i<2;++i)g_slots[kDockPositionSlotBase+i]=prepared[i];
    __android_log_print(ANDROID_LOG_INFO,kTag,"dock horizontal position graph resolved arms=2 count=%d index=%d",f.count,f.index);
    return true;
}

bool bind_folder_preview_return() {
    if(!g_dart||g_first_render_discovery)return false;
    if(g_slots[kFolderPreviewReturnSlotBase].address)return true;
    if(!ensure_runtime_features()||!g_runtime_features.preview_return) {
        static std::atomic_bool reported{false};
        if(!reported.exchange(true,std::memory_order_relaxed))
            __android_log_print(ANDROID_LOG_WARN,kTag,
                "feature=folder_preview_return unavailable: unique preview metadata/origin/Rect graph not proven");
        return false;
    }
    const auto& f=*g_runtime_features.preview_return;
    const uint32_t targets[]={f.origin,f.width_site,f.height_site};
    void* entries[]={reinterpret_cast<void*>(hc_folder_preview_capture_entry),
        reinterpret_cast<void*>(hc_folder_preview_width_entry),reinterpret_cast<void*>(hc_folder_preview_height_entry)};
    std::array<Slot,3> prepared{};
    for(unsigned i=0;i<3;++i) {
        uintptr_t address=0;nhk::CodeSource source{};Words words{};
        if(!bind_dart_target(targets[i],address,source,words))return false;
        prepared[i]={address,entries[i],&hc_folder_preview_originals[i],source,words};
    }
    hc_folder_preview_caller=g_dart->load_base+f.caller_return;
    hc_folder_preview_width_field=f.width_field;hc_folder_preview_height_field=f.height_field;
    hc_folder_preview_boxed_field=f.boxed_value_field;
    hc_folder_preview_x_frame=f.x_frame;hc_folder_preview_y_frame=f.y_frame;
    hc_folder_preview_right_frame=f.right_frame;hc_folder_preview_bottom_frame=f.bottom_frame;
    hc_folder_preview_width_resume=prepared[1].address+16;
    hc_folder_preview_height_resume=prepared[2].address+16;
    for(unsigned i=0;i<3;++i)g_slots[kFolderPreviewReturnSlotBase+i]=prepared[i];
    __android_log_print(ANDROID_LOG_INFO,kTag,
        "feature=folder_preview_return resolved source=selected-preview width/height fields=%d/%d; original Dart calls and allocation retained",
        f.width_field,f.height_field);
    return true;
}

bool bind_widget_scale() {
    if(!g_dart)return scale_bind_failure(1,1,"Dart image not available yet");
    if(g_slots[kWidgetScaleSlot].address)return true;
    if(!ensure_runtime_features()||!g_runtime_features.widget)
        return scale_bind_failure(1,30,"unique executable widget dispatch/capture/allocation graph unavailable");
    const auto& feature=*g_runtime_features.widget;
    std::array<Slot,kWidgetScaleSlotCount> prepared{};
    for(size_t i=0;i<feature.builders.size();++i) {
        const auto& candidate=feature.builders[i];
        uintptr_t address=0;nhk::CodeSource source{};Words words{};
        if(!bind_dart_target(candidate.return_pc+4,address,source,words))
            return scale_bind_failure(1,40,"Observer final-publication/epilogue bank cannot be bound");
        prepared[i]={address,reinterpret_cast<void*>(hc_widget_scale_entry),&hc_widget_scale_originals[i],source,words};
    }
    std::atomic_store_explicit(&g_widget_routing,
        std::make_shared<const WidgetRouting>(WidgetRouting{g_dart->load_base,feature}),std::memory_order_release);
    hc_widget_parent_frame=feature.layout.frame;
    hc_widget_child_field=feature.layout.child;
    hc_widget_closure_entry_field=feature.closure_entry;
    hc_widget_dispatch_entry=g_dart->load_base+feature.dispatch.owner;
    for(size_t i=0;i<feature.builders.size();++i)g_slots[kWidgetScaleSlot+i]=prepared[i];
    g_scale_bind_failure[1].store(0,std::memory_order_relaxed);
    __android_log_print(ANDROID_LOG_INFO,kTag,
        "widget scale resolved dispatch=%#x closure_witness=%#x caller_banks=%zu size=%u scale_field=%d; runtime closure entry/caller selection, VM allocation paths untouched",
        feature.dispatch.owner,feature.tail,feature.builders.size(),feature.layout.size,feature.layout.scale);
    return true;
}

bool bind_folder_icon_scale() {
    if(g_dart&&ensure_runtime_features()&&g_runtime_features.closed_size&&!g_slots[kFolderClosedSizeSlot].address) {
        const auto& f=*g_runtime_features.closed_size;
        uintptr_t address=0;nhk::CodeSource source{};Words words{};
        if(bind_dart_target(f.owner+f.site,address,source,words)) {
            hc_folder_closed_shape=f;
            g_slots[kFolderClosedSizeSlot]={address,reinterpret_cast<void*>(hc_folder_closed_size_entry),
                &hc_folder_closed_size_original,source,words};
        }
    }
    if(!g_dart)return scale_bind_failure(2,1,"Dart image not available yet");
    if(g_slots[kFolderIconScaleSlot].address)return true;
    if(!ensure_runtime_features()||(!g_runtime_features.folders&&!g_runtime_features.medium_folders))
        return scale_bind_failure(2,30,"unique executable small/large folder producers, padding and rectangle-list consumers unavailable");
    if(g_runtime_features.medium_folders) {
        const auto& feature=*g_runtime_features.medium_folders;
        uintptr_t address=0;nhk::CodeSource source{};Words words{};
        std::array<Slot,2> spans{};
        void* entries[]={reinterpret_cast<void*>(hc_medium_folder_begin_entry),reinterpret_cast<void*>(hc_medium_folder_capture_entry)};
        const uint32_t sites[]={feature.producer,feature.producer+feature.span_site};
        for(unsigned i=0;i<2;++i) {
            if(!bind_dart_target(sites[i],spans[i].address,spans[i].source,spans[i].original_words))return false;
            for(auto word:spans[i].original_words)if((word&0xfc000000u)==0x94000000u)return false;
            spans[i].replacement=entries[i];spans[i].original=&hc_medium_folder_originals[i];
        }
        if(!bind_dart_target(feature.base,address,source,words))return false;
        hc_folder_icon_scale_big_caller=g_dart->load_base+feature.producer+feature.geometry.caller_return;
        for(unsigned i=0;i<13;++i)hc_folder_icon_scale_big_fields[i]=feature.geometry.dimensions[i];
        if(g_runtime_features.folders&&g_runtime_features.folders->base==feature.base) {
            const auto& old=*g_runtime_features.folders;
            hc_folder_icon_scale_caller=g_dart->load_base+old.small+old.small_site.caller_return;
            for(unsigned i=0;i<4;++i)hc_folder_icon_scale_fields[i]=old.small_site.dimensions[i];
        }
        for(unsigned i=0;i<2;++i)g_slots[kMediumFolderSlotBase+i]=spans[i];
        g_slots[kFolderIconScaleSlot]={address,reinterpret_cast<void*>(hc_medium_folder_geometry_entry),
            &hc_folder_icon_scale_original,source,words};
        __android_log_print(ANDROID_LOG_INFO,kTag,"medium folder span/preview geometry resolved producer=%#x capture=%#x padding=%#x",feature.producer,feature.span_site,feature.base);
        return true;
    }
    const auto& feature=*g_runtime_features.folders;
    const uint32_t small=feature.small,base=feature.base,big=feature.big;
    const auto& shape=feature.small_site;const auto& big_shape=feature.big_site;
    uintptr_t address=0;nhk::CodeSource source{};Words words{};
    if(!bind_dart_target(base,address,source,words))
        return scale_bind_failure(2,40,"folder size replay window cannot be bound");
    hc_folder_icon_scale_caller=g_dart->load_base+small+shape.caller_return;
    for(unsigned i=0;i<4;++i)hc_folder_icon_scale_fields[i]=shape.dimensions[i];
    hc_folder_icon_scale_big_caller=g_dart->load_base+big+big_shape.caller_return;
    for(unsigned i=0;i<13;++i)hc_folder_icon_scale_big_fields[i]=big_shape.dimensions[i];
    g_slots[kFolderIconScaleSlot]={address,reinterpret_cast<void*>(hc_folder_icon_scale_entry),
        &hc_folder_icon_scale_original,source,words};
    g_scale_bind_failure[2].store(0,std::memory_order_relaxed);
    __android_log_print(ANDROID_LOG_INFO,kTag,"folder icon scale resolved small/big=4/13 small_caller=%#x fields=%d/%d/%d/%d",
        small+shape.caller_return,shape.dimensions[0],shape.dimensions[1],shape.dimensions[2],shape.dimensions[3]);
    return true;
}

bool bind_progress_icon_render() {
    if(!g_dart)return scale_bind_failure(5,1,"Dart image not available yet");
    if(g_slots[kProgressIconSlotBase].address)return true;
    if(!ensure_runtime_features()||!g_runtime_features.progress)
        return scale_bind_failure(5,31,"unique executable progress dimensions/lifecycle producer graph unavailable");
    const auto& shape=g_runtime_features.progress->dimensions;
    std::array<Slot,4> prepared{};
    void* entries[]={reinterpret_cast<void*>(hc_progress_icon_width_entry),reinterpret_cast<void*>(hc_progress_icon_height_entry),reinterpret_cast<void*>(hc_progress_dock_width_entry),reinterpret_cast<void*>(hc_progress_dock_height_entry)};
    void** originals[]={&hc_progress_icon_width_original,&hc_progress_icon_height_original,&hc_progress_dock_width_original,&hc_progress_dock_height_original};
    const uint32_t sites[]={shape.width+shape.ws.normal,shape.height+shape.hs.normal,shape.width+shape.ws.dock,shape.height+shape.hs.dock};
    for(unsigned i=0;i<4;++i){uintptr_t address=0;nhk::CodeSource source{};Words words{};
        if(!bind_dart_target(sites[i],address,source,words))
            return scale_bind_failure(5,40+i,"progress icon size replay window cannot be bound");
        prepared[i]={address,entries[i],originals[i],source,words};}
    for(unsigned i=0;i<4;++i)g_slots[kProgressIconSlotBase+i]=prepared[i];
    g_scale_bind_failure[5].store(0,std::memory_order_relaxed);
    __android_log_print(ANDROID_LOG_INFO,kTag,"progress icon dimensions resolved normal=%#x/%#x dock=%#x/%#x",sites[0],sites[1],sites[2],sites[3]);return true;
}

bool bind_drawer_title() {
    if (g_drawer_title_bound) return true;
    if (!g_dart || (g_title_drawer_sp.load(std::memory_order_acquire) == 12
        && !g_title_custom_bound)) return false;
    if(!ensure_runtime_features()||!g_runtime_features.drawer_font)return false;
    const auto& feature=*g_runtime_features.drawer_font;
    const uint32_t caller=feature.owner,font_offset=feature.font,height_offset=feature.height;
    uintptr_t height_address = 0;
    nhk::CodeSource height_source{};
    Words height_words{};
    if (!bind_dart_target(caller + height_offset, height_address, height_source, height_words)
        || height_address > UINTPTR_MAX - 16) return false;
    uintptr_t address = 0;
    nhk::CodeSource source{};
    Words words{};
    if (!bind_dart_target(caller + font_offset, address, source, words)
        || g_dart->load_base > UINTPTR_MAX - caller - font_offset) return false;
    hc_drawer_font_widget=feature.font_widget;
    hc_drawer_font_frame=feature.font_frame;hc_drawer_font_field=feature.font_field;
    hc_drawer_height_widget=feature.height_widget;
    hc_drawer_height_frame=feature.height_frame;hc_drawer_height_field=feature.height_field;
    hc_drawer_title_caller = static_cast<uintptr_t>(g_dart->load_base + caller + font_offset);
    hc_drawer_title_continue = address + 16;
    g_slots[kDrawerTitleSlot] = {address, reinterpret_cast<void *>(hc_drawer_title_entry),
        &hc_drawer_title_original, source, words};
    hc_drawer_title_height_continue = height_address + 16;
    g_slots[kDrawerTitleHeightSlot] = {height_address,
        reinterpret_cast<void *>(hc_drawer_title_height_entry), &hc_drawer_title_height_original,
        height_source, height_words};
    g_drawer_title_bound = true;
    return true;
}

/*
 * Install the hook trampolines for every knob calibrated onto a layout aggregator. A knob whose
 * aggregator is not resolved yet is simply skipped and retried by the health loop.
 */
// Capacity patches are ordinary aligned original-image instructions. No Dart
// getter replacement, heap edits, extra hook slots, per-frame helper, or timer.
// Loader owns the first synchronous bank publication; the maintenance worker
// starts binding only after it has finished. No two setup threads can claim
// hook_armed before the first continuation is registered.
std::atomic<bool> g_loader_prime_finished{false};
std::atomic_flag g_loader_priming = ATOMIC_FLAG_INIT;
std::atomic<bool> g_back_setup_complete{false};
std::atomic_flag g_capacity_busy = ATOMIC_FLAG_INIT;
std::array<nhk::SourceWordPatch,home_layout::kCapacitySiteCount> g_capacity_words{};
bool g_capacity_bound = false;
bool g_capacity_pages_protected = false;
uint32_t g_capacity_refusals = 0;
uint64_t g_capacity_repair_log_at = 0, g_capacity_repaired_words = 0;
bool g_capacity_enabled = false;
bool g_capacity_known = true;
bool g_capacity_generation_valid = true;
bool g_capacity_reported = false, g_capacity_report_request = false, g_capacity_report_result = false;

bool capacity_refusal(unsigned stage,const char* reason) {
    if(stage<32 && !(g_capacity_refusals&(1u<<stage))) {
        g_capacity_refusals|=1u<<stage;
        __android_log_print(ANDROID_LOG_WARN,kTag,"hotseat capacity unavailable stage=%u reason=%s; override not confirmed, ownership/recovery retained",stage,reason);
        nhk::android_diagnostics::emit("home.dock.capacity","解锁底栏图标数量限制","NATIVE_CODE",
            "DEGRADED","SOURCE_WORDS","CAPACITY_UNAVAILABLE",std::to_string(stage),reason);
    }
    return false;
}
bool sync_hotseat_capacity(bool enabled) {
    if (g_capacity_busy.test_and_set(std::memory_order_acquire)) return false;
    struct Release { ~Release() { g_capacity_busy.clear(std::memory_order_release); } } release;
    if (!g_capacity_bound && !enabled) return true;
    if (!g_dart) return capacity_refusal(0,"Dart image not mapped");
    if (!g_capacity_bound) {
        std::array<nhk::SourceWordPatch,home_layout::kCapacitySiteCount> candidate{};
        if(!ensure_runtime_features()||!g_runtime_features.capacity)
            return capacity_refusal(1,"linked executable load/reset/drag/spacing capacity graph unavailable or ambiguous");
        const auto& feature=*g_runtime_features.capacity;
        for (int i = 0; i < home_layout::kCapacitySiteCount; ++i) {
            const auto& site=feature.sites[i];
            const uint32_t va=site.owner;
            const auto& resolved=site.word;
            const uint32_t offset=resolved.offset;
            if (g_dart->load_base > UINTPTR_MAX - va - offset) return capacity_refusal(10,"capacity address overflow");
            const uintptr_t address = g_dart->load_base + va + offset;
            const auto file = dart_file_offset(va + offset, 4);
            const auto origin = nhk::source_at(g_dart->owned, address, 4);
            if (!file || !origin || nhk::add_overflows(g_dart->view_begin, *file)
                || origin->file_offset != g_dart->view_begin + *file || (address & 3)) return capacity_refusal(11,"capacity source mapping mismatch");
            candidate[i] = {address,resolved.original,resolved.replacement,*origin};
        }
        std::copy(std::begin(candidate), std::end(candidate), std::begin(g_capacity_words));
        g_capacity_bound = true;
        g_capacity_pages_protected = false;
        g_capacity_generation_valid = true;
        __android_log_print(ANDROID_LOG_INFO, kTag, "hotseat capacity original-code bank bound sites=%d",
            home_layout::kCapacitySiteCount);
    }
    if (!g_capacity_generation_valid) {
        const auto inventory = current_mappings();
        if (inventory) refresh_scalar_generation(*inventory,&g_capacity_busy);
        if (!g_capacity_generation_valid) { g_capacity_known = false; return capacity_refusal(12,"capacity image generation unavailable"); }
    }
    const auto factory = [](const nhk::SourceWordPatch& site) {
        return nhk::SourceWordOps{site.address,site.source};
    };
    // Same settings still verify the known instruction words. Page-refill losses
    // are repaired; foreign edits are refused. Steady reads allocate no maps/journal.
    const auto result = home_layout::maintain_capacity_words(g_capacity_words,enabled,
        g_capacity_pages_protected,[](uintptr_t address,size_t bytes) {
            return slot_host().protect_range && slot_host().protect_range(address,bytes);
        },factory);
    const bool applied = result.ready();
    if(!applied)capacity_refusal(13+unsigned(result.status),
        result.status==home_layout::CapacitySyncStatus::page_guard_failed
            ? "capacity page registration incomplete; no new words published"
            : "capacity source-word verification/transaction failed; recovery journals retained");
    g_capacity_repaired_words+=result.restored;
    const auto repair_now=monotonic_ms();
    if(applied && result.restored && (!g_capacity_repair_log_at
        || repair_now<g_capacity_repair_log_at || repair_now-g_capacity_repair_log_at>=30000)) {
        g_capacity_repair_log_at=repair_now;
        __android_log_print(ANDROID_LOG_INFO,kTag,"hotseat capacity repaired lost_words=%u total_words=%llu health=500ms protected_pages=1",result.restored,
            static_cast<unsigned long long>(g_capacity_repaired_words));
        nhk::android_diagnostics::emit("home.dock.capacity","解锁底栏图标数量限制","NATIVE_CODE",
            "INSTALLED","SOURCE_WORDS","CAPACITY_REARMED","health","Lost original-body capacity words restored and read back; visible effect unverified");
    }
    g_capacity_known = applied;
    if (applied) g_capacity_enabled = enabled;
    if (!g_capacity_reported || g_capacity_report_request != enabled || g_capacity_report_result != applied) {
        g_capacity_reported = true; g_capacity_report_request = enabled; g_capacity_report_result = applied;
        if(applied && enabled)
            nhk::android_diagnostics::emit("home.dock.capacity","解锁底栏图标数量限制","NATIVE_CODE",
                "INSTALLED","SOURCE_WORDS","CAPACITY_READY","bank","All 8 capacity source words and page registrations verified; execution/visible effect unverified");
        __android_log_print(applied ? ANDROID_LOG_INFO : ANDROID_LOG_WARN, kTag,
            "hotseat capacity source-word requested=%d applied=%d sites=%d journal=retained getters=unchanged",
            enabled ? 1 : 0, applied ? 1 : 0, home_layout::kCapacitySiteCount);
    }
    return applied;
}

// One original-body word; all drag state, widget type, span and handoff checks stay native.
std::atomic_flag g_widget_move_busy = ATOMIC_FLAG_INIT;
uintptr_t g_widget_move_address = 0;
uint32_t g_widget_move_original = 0;
bool g_widget_move_checked = false;
bool g_widget_move_enabled = false;
bool g_widget_move_known = true;
std::array<nhk::SourceWordPatch,2> g_widget_move_words{};
std::array<nhk::SourceWordPatch,4> g_dock_title_words{};
std::atomic_flag g_dock_title_busy = ATOMIC_FLAG_INIT;
bool g_dock_title_generation_valid = false;
bool g_dock_title_model_bound=false;
std::atomic_bool g_dock_title_patches_ready{false};
bool g_dock_title_reported = false, g_dock_title_request = false, g_dock_title_result = false;
std::array<nhk::SourceWordPatch,2> g_auto_close_words{};
std::atomic_flag g_auto_close_busy = ATOMIC_FLAG_INIT;
bool g_auto_close_generation_valid = false;
bool g_auto_close_reported = false, g_auto_close_request = false, g_auto_close_result = false;
bool g_widget_generation_valid = true;
bool g_widget_bind_reported = false;
bool g_widget_reported = false, g_widget_report_request = false, g_widget_report_result = false;
std::atomic<bool> g_gadget_requested{false};
bool g_gadget_bound = false;

// Reuse the existing 30-second whole-bank inventory; do not add another poller.
// An owned journal may legitimately hold RWX while recovery is pending. The
// journal writer, not the RX-only inventory, must be allowed to settle that state.
void refresh_scalar_generation(const std::vector<nhk::ExecutableMapping>& inventory,
    std::atomic_flag* held) {
    const auto matches = [&](const nhk::SourceWordPatch& site) {
        const std::array<uintptr_t,1> address{site.address};
        const std::array<nhk::CodeSource,1> source{site.source};
        return nhk::mapping_state(inventory,address,source,4) == nhk::MappingState::same;
    };
    const auto claim = [&](std::atomic_flag& flag) {
        return held == &flag || !flag.test_and_set(std::memory_order_acquire);
    };
    struct Release {
        std::atomic_flag* flag;
        ~Release() { if (flag) flag->clear(std::memory_order_release); }
    };
    // Inventory and recovery share the bind/sync state owner. Never inspect a
    // journal or publish known/generation flags while another setup thread edits it.
    if (claim(g_capacity_busy)) {
        Release release{held == &g_capacity_busy ? nullptr : &g_capacity_busy};
        if (g_capacity_bound) {
            g_capacity_generation_valid = true;
            for (const auto& site : g_capacity_words) {
                if (!site.pending() && !matches(site)) g_capacity_generation_valid = false;
            }
            if (!g_capacity_generation_valid) g_capacity_known = false;
        }
    }
    if (claim(g_dock_title_busy)) {
        Release release{held == &g_dock_title_busy ? nullptr : &g_dock_title_busy};
        if (g_dock_title_words[0].address)
            g_dock_title_generation_valid = std::all_of(g_dock_title_words.begin(),g_dock_title_words.end(),
                [&](const auto& site) { return site.address && (site.pending() || matches(site)); });
    }
    if (claim(g_auto_close_busy)) {
        Release release{held == &g_auto_close_busy ? nullptr : &g_auto_close_busy};
        if (g_auto_close_words[0].address)
            g_auto_close_generation_valid = std::all_of(g_auto_close_words.begin(),g_auto_close_words.end(),
                [&](const auto& site) { return site.address && (site.pending() || matches(site)); });
    }
    if (claim(g_widget_move_busy)) {
        Release release{held == &g_widget_move_busy ? nullptr : &g_widget_move_busy};
        if (g_widget_move_address) {
            g_widget_generation_valid = true;
            for (const auto& site : g_widget_move_words)
                if (!site.pending() && !matches(site)) g_widget_generation_valid = false;
            if (!g_widget_generation_valid) g_widget_move_known = false;
        }
    }
}

bool sync_widget_move(bool enabled) {
    g_gadget_requested.store(enabled, std::memory_order_release);
    if (g_widget_move_busy.test_and_set(std::memory_order_acquire)) return false;
    struct Release { ~Release() { g_widget_move_busy.clear(std::memory_order_release); } } release;
    if (!g_dart || (!enabled && !g_widget_move_address)) return !enabled;
    if (!g_widget_move_checked) {
        uint32_t va=0;
        size_t gate=SIZE_MAX,editing_gate=SIZE_MAX;
        int32_t flag_field=0;
        const bool compatible_feature=ensure_runtime_features()&&g_runtime_features.widget_move.has_value();
        bool compatible=compatible_feature;
        if(compatible_feature) {
            const auto& feature=*g_runtime_features.widget_move;
            va=feature.owner;gate=feature.gate;editing_gate=feature.editing;flag_field=feature.flag;
        }
        if (compatible) {
            std::array<nhk::SourceWordPatch,2> prepared{};
            const size_t offsets[] = {gate, editing_gate};
            for (size_t i = 0; i < prepared.size(); ++i) {
                const size_t offset = offsets[i];
                if (g_dart->load_base > UINTPTR_MAX - va - offset) { compatible = false; break; }
                const uintptr_t address = g_dart->load_base + va + offset;
                const auto file = dart_file_offset(va + static_cast<uint32_t>(offset), 4);
                const auto source = nhk::source_at(g_dart->owned, address, 4);
                std::vector<uint32_t> original;
                if (!file || !source || nhk::add_overflows(g_dart->view_begin, *file)
                    || source->file_offset != g_dart->view_begin + *file || (address & 3)
                    || !dart_words(va + static_cast<uint32_t>(offset),1,original)) {
                    compatible = false; break;
                }
                prepared[i] = {address,original[0],home_layout::kWidgetMoveReplacement,*source};
            }
            if (compatible) {
                g_widget_move_words = prepared;
                g_widget_move_address = prepared[0].address;
                g_widget_move_original = prepared[0].original;
                g_widget_move_checked = true;
                g_widget_generation_valid = true;
            }
        }
        if (g_widget_move_address || !g_widget_bind_reported) __android_log_print(g_widget_move_address ? ANDROID_LOG_INFO : ANDROID_LOG_WARN, kTag,
            "widget minus-one original-code compatible=%d source=executable-feature gate=%#zx editing=%#zx flag=%#x",
            g_widget_move_address != 0, gate, editing_gate,
            static_cast<uint32_t>(flag_field));
        g_widget_bind_reported = true;
    }
    if (!g_widget_move_address) return false;
    if (!g_widget_generation_valid) {
        const auto inventory = current_mappings();
        if (inventory) refresh_scalar_generation(*inventory,&g_widget_move_busy);
        if (!g_widget_generation_valid) { g_widget_move_known = false; return false; }
    }
    const auto factory = [](const nhk::SourceWordPatch& site) {
        return nhk::SourceWordOps{site.address,site.source};
    };
    // Scalar patches must share the same reclaim protection as inline layout slots.
    // Register before publication; disable can always settle and restore original words.
    bool protected_words = true;
    if (enabled) for (const auto& site : g_widget_move_words)
        if (!slot_host().protect_range || !slot_host().protect_range(site.address,4)) protected_words = false;
    const bool applied = protected_words && nhk::apply_source_words(g_widget_move_words,enabled,factory);
    g_widget_move_known = applied;
    if (applied) g_widget_move_enabled = enabled;
    if (!g_widget_reported || g_widget_report_request != enabled || g_widget_report_result != applied) {
        g_widget_reported = true; g_widget_report_request = enabled; g_widget_report_result = applied;
        __android_log_print(applied ? ANDROID_LOG_INFO : ANDROID_LOG_WARN, kTag,
            "widget minus-one source-word requested=%d applied=%d sites=2 editing=allowed journal=retained span=original model=unchanged",
            enabled ? 1 : 0, applied ? 1 : 0);
    }
    return applied;
}


// Replace only the rendered animation-wrapper frame local for the five validated
// hotseat containers. The shared controller, animation and model stay untouched.
bool bind_dock_title_model() {
    if(g_dock_title_model_bound)return true;
    if(!g_dart||g_dock_title_requested.load(std::memory_order_acquire)!=1)return false;
    if(!ensure_runtime_features()||!g_runtime_features.dock_title)return false;
    const auto& feature=*g_runtime_features.dock_title;
    const void* entries[]={reinterpret_cast<void*>(hc_dock_title_model_0_entry),
        reinterpret_cast<void*>(hc_dock_title_model_1_entry)};
    Slot prepared[2]{};int32_t fields[2][8]{};
    for(unsigned i=0;i<2;++i){
        const auto& builder=feature.builders[i];
        const uint32_t va=builder.va;const auto& plan=builder.plan;
        uintptr_t address=0;nhk::CodeSource source{};Words words{};
        if(plan.alpha_offset>UINT32_MAX-va
            ||!bind_dart_target(va+uint32_t(plan.alpha_offset),address,source,words)
            ||address>UINTPTR_MAX-16)return false;
        std::copy(builder.fields.begin(),builder.fields.end(),fields[i]);
        prepared[i]={address,const_cast<void*>(entries[i]),&hc_dock_title_model_original[i],source,words};
    }
    for(unsigned i=0;i<2;++i){
        if(g_slots[kDockTitleModelSlotBase+i].backend_owned)return false;
    }
    for(unsigned i=0;i<2;++i){
        std::copy(std::begin(fields[i]),std::end(fields[i]),hc_dock_title_model_fields[i]);
        hc_dock_title_model_continue[i]=prepared[i].address+16;
        g_slots[kDockTitleModelSlotBase+i]=prepared[i];
    }
    g_dock_title_model_bound=true;return true;
}
void publish_dock_title_model(){
    const bool live=g_dock_title_patches_ready.load(std::memory_order_acquire)
        &&g_dock_title_requested.load(std::memory_order_acquire)==1
        &&g_dock_title_model_bound&&nhk::slot_ready(g_slots[kDockTitleModelSlotBase])
        &&nhk::slot_ready(g_slots[kDockTitleModelSlotBase+1]);
    __atomic_store_n(&hc_dock_title_model_enabled,uint32_t(live),__ATOMIC_RELEASE);
}

// The AOT builders suppress text by location, independently of the legacy Java
// DeviceConfig switch. Keep model/null guards and replace only the two location
// branches in each builder; the source-word journal restores them on disable.
bool sync_dock_titles(bool enabled) {
    if(!enabled)__atomic_store_n(&hc_dock_title_model_enabled,0u,__ATOMIC_RELEASE);
    if(g_dock_title_busy.test_and_set(std::memory_order_acquire))return false;
    struct Release {~Release(){g_dock_title_busy.clear(std::memory_order_release);}} release;
    if(!g_dart || (!enabled && !g_dock_title_words[0].address))return !enabled;
    if(!g_dock_title_words[0].address) {
        std::array<nhk::SourceWordPatch,4> prepared{};size_t next=0;
        bool compatible=ensure_runtime_features()&&g_runtime_features.dock_title.has_value();
        for(size_t builder=0;compatible && builder<2;++builder) {
            const auto& feature=g_runtime_features.dock_title->builders[builder];
            const uint32_t va=feature.va;const auto& plan=feature.plan;
            for(size_t i=0;compatible && i<plan.gates.size();++i) {
                const auto gate=plan.gates[i];
                if(gate.offset>UINT32_MAX-va || g_dart->load_base>UINTPTR_MAX-va-gate.offset) {
                    compatible=false;break;
                }
                const uint32_t site=va+uint32_t(gate.offset);
                const uintptr_t address=g_dart->load_base+site;
                const auto file=dart_file_offset(site,4);
                const auto source=nhk::source_at(g_dart->owned,address,4);
                if(!file || !source || nhk::add_overflows(g_dart->view_begin,*file)
                    || source->file_offset!=g_dart->view_begin+*file || (address&3)) {
                    compatible=false;break;
                }
                prepared[next++]={address,feature.original[i],gate.replacement,*source};
            }
        }
        if(compatible && next==prepared.size()) {
            g_dock_title_words=prepared;g_dock_title_generation_valid=true;
        }
    }
    bool applied=false;
    if(g_dock_title_words[0].address) {
        if(!g_dock_title_generation_valid) {
            const auto inventory=current_mappings();
            if(inventory)refresh_scalar_generation(*inventory,&g_dock_title_busy);
        }
        const auto factory=[](const nhk::SourceWordPatch& site){return nhk::SourceWordOps{site.address,site.source};};
        bool protected_words=true;
        if(enabled)for(const auto& site:g_dock_title_words)
            if(!slot_host().protect_range || !slot_host().protect_range(site.address,4))protected_words=false;
        if(g_dock_title_generation_valid && protected_words)
            applied=nhk::apply_source_words(g_dock_title_words,enabled,factory);
    }
    g_dock_title_patches_ready.store(enabled&&applied,std::memory_order_release);
    publish_dock_title_model();
    if(enabled)applied &= __atomic_load_n(&hc_dock_title_model_enabled,__ATOMIC_ACQUIRE)!=0;
    if(!g_dock_title_reported || g_dock_title_request!=enabled || g_dock_title_result!=applied) {
        g_dock_title_reported=true;g_dock_title_request=enabled;g_dock_title_result=applied;
        __android_log_print(applied?ANDROID_LOG_INFO:ANDROID_LOG_WARN,kTag,
            "dock title source-word requested=%d applied=%d compatible=%d sites=4 builders=shortcut/progress alpha=hotseat-only model=unchanged",
            enabled,applied,g_dock_title_words[0].address!=0);
    }
    static std::array<uint64_t,4> previous{};static unsigned reports=0;
    const std::array<uint64_t,4> hits{__atomic_load_n(&hc_dock_title_model_hits[0],__ATOMIC_RELAXED),
        __atomic_load_n(&hc_dock_title_model_hits[1],__ATOMIC_RELAXED),
        __atomic_load_n(&hc_dock_title_model_hotseat_hits[0],__ATOMIC_RELAXED),
        __atomic_load_n(&hc_dock_title_model_hotseat_hits[1],__ATOMIC_RELAXED)};
    if(enabled&&reports<8&&hits!=previous){previous=hits;++reports;
        __android_log_print(ANDROID_LOG_INFO,kTag,"dock title render hits=%llu/%llu hotseat=%llu/%llu",
            (unsigned long long)hits[0],(unsigned long long)hits[1],
            (unsigned long long)hits[2],(unsigned long long)hits[3]);}
    return applied;
}

bool sync_folder_auto_close(bool enabled) {
    if (g_auto_close_busy.test_and_set(std::memory_order_acquire)) return false;
    struct Release { ~Release() { g_auto_close_busy.clear(std::memory_order_release); } } release;
    if (!g_dart || (!enabled && !g_auto_close_words[0].address)) return !enabled;
    if (!g_auto_close_words[0].address) {
        uint32_t va=0,span=0,close=0,rx=0,registered=0,size=0,animate=0,immediate=0,scroll=0;
        std::vector<uint32_t> body,close_body;
        if (home_layout_engine::HomeLayoutEngineFindSymbol(home_layout::kFolderAutoClickSymbol,&va,&size)
            && home_layout_engine::HomeLayoutEngineFindSymbol("FolderClingGetxController.handleFolderClingClose",&close,&size)
            && home_layout_engine::HomeLayoutEngineFindSymbol("RxObjectMixin.value",&rx,&size)
            && home_layout_engine::HomeLayoutEngineFindSymbol("Inst|isRegistered",&registered,&size)
            && home_layout_engine::HomeLayoutEngineFindSymbol("FolderClingGetxController._shouldCloseWithAnimation",&animate,&size)
            && home_layout_engine::HomeLayoutEngineFindSymbol("FolderClingGetxController.handleFolderClingCloseImmediately",&immediate,&size)
            && home_layout_engine::HomeLayoutEngineFindSymbol("FolderGridViewGetxController.scrollNearestRow",&scroll,&size)
            && dartscan::function_span(va,&span) && dart_function_words(va,span,body)
            && dartscan::body(close,close_body)) {
            const auto offsets=home_layout::resolve_folder_auto_close_immediate(body,va,close,rx,registered,
                close_body,animate,immediate,scroll);
            std::array<nhk::SourceWordPatch,2> prepared{};
            bool compatible=offsets.has_value();
            for(size_t i=0;compatible && i<prepared.size();++i) {
                const size_t offset=(*offsets)[i];
                if(offset>UINT32_MAX-va || g_dart->load_base>UINTPTR_MAX-va-offset) {compatible=false;break;}
                const uint32_t site=va+uint32_t(offset);
                const uintptr_t address=g_dart->load_base+site;
                const auto file=dart_file_offset(site,4);
                const auto source=nhk::source_at(g_dart->owned,address,4);
                if(!file || !source || nhk::add_overflows(g_dart->view_begin,*file)
                    || source->file_offset!=g_dart->view_begin+*file || (address&3)) {compatible=false;break;}
                prepared[i]={address,body[offset/4],i==0 ? home_layout::kFolderAutoCloseReplacement
                    : home_layout::kFolderAutoCloseImmediate,*source};
            }
            if(compatible) {
                g_auto_close_words=prepared;g_auto_close_generation_valid=true;
                __android_log_print(ANDROID_LOG_INFO,kTag,
                    "folder auto-close dynamic gate=%#x animation-arg=%#x immediate=1 sites=2",
                    va+uint32_t((*offsets)[0]),va+uint32_t((*offsets)[1]));
            }
        }
    }
    bool applied=false;
    if(g_auto_close_words[0].address) {
        if(!g_auto_close_generation_valid) {
            const auto inventory=current_mappings();
            if(inventory)refresh_scalar_generation(*inventory,&g_auto_close_busy);
        }
        const auto factory=[](const nhk::SourceWordPatch& site){return nhk::SourceWordOps{site.address,site.source};};
        bool protected_word=true;
        if(enabled)for(const auto& site:g_auto_close_words)
            if(!slot_host().protect_range || !slot_host().protect_range(site.address,4))protected_word=false;
        if(g_auto_close_generation_valid && protected_word)
            applied=nhk::apply_source_words(g_auto_close_words,enabled,factory);
    }
    if(!g_auto_close_reported || g_auto_close_request!=enabled || g_auto_close_result!=applied) {
        g_auto_close_reported=true;g_auto_close_request=enabled;g_auto_close_result=applied;
        __android_log_print(applied?ANDROID_LOG_INFO:ANDROID_LOG_WARN,kTag,
            "folder auto-close source-word requested=%d applied=%d sites=2 immediate=1 registered/open/launch guards=original",enabled,applied);
    }
    return applied;
}

// Pending protection/rollback obligations survive setting disable, a worker
// restart, and a fork. Settle them before any "nothing enabled" early return.
bool settle_scalar_pending() {
    const auto factory = [](const nhk::SourceWordPatch& site) {
        return nhk::SourceWordOps{site.address,site.source};
    };
    const auto settle = [&](auto& sites, std::atomic_flag& busy) {
        if (busy.test_and_set(std::memory_order_acquire)) return false;
        struct Release {
            std::atomic_flag& flag;
            ~Release() { flag.clear(std::memory_order_release); }
        } release{busy};
        return nhk::settle_source_words(sites,factory);
    };
    const bool capacity = settle(g_capacity_words,g_capacity_busy);
    const bool widget = settle(g_widget_move_words,g_widget_move_busy);
    const bool auto_close = settle(g_auto_close_words,g_auto_close_busy);
    const bool dock_title = settle(g_dock_title_words,g_dock_title_busy);
    return capacity && widget && auto_close && dock_title;
}

/* Inject the exact inlined load that _buildTextWidget actually uses. It is a different cache
 * from GridController.textSize; changing that getter's field does not change rendered titles.
 * No heap/config mutation, allocation, GC call or background writer is involved. */
bool bind_desktop_title() {
    if (g_desktop_title_bound) return true;
    if (!g_dart || (g_title_desktop_sp.load(std::memory_order_acquire) == 12
        && g_title_drawer_sp.load(std::memory_order_acquire) == 12)) return false;
    uint32_t va = 0, size = 0;
    if (g_runtime_features.desktop_title) {
        const auto& title = *g_runtime_features.desktop_title;
        uintptr_t address=0, height=0;
        nhk::CodeSource font_source{}, height_source{};
        Words font_words{}, height_words{};
        if (!bind_dart_target(title.font,address,font_source,font_words)
            || !bind_dart_target(title.height,height,height_source,height_words)
            || address>UINTPTR_MAX-sizeof(Words) || height>UINTPTR_MAX-sizeof(Words)
            || g_slots[kDesktopTitleSlot].address || g_slots[kDesktopTitleHeightSlot].address) return false;
        hc_desktop_font_field=title.font_field;
        hc_desktop_widget_frame=title.widget_frame;
        hc_desktop_font_frame=title.font_frame;
        hc_desktop_config_field=title.config_field;
        hc_desktop_config_flag=title.flag;
        hc_desktop_height_frame=title.height_frame;
        hc_desktop_style_frame=title.style_frame;
        hc_desktop_title_continue=address+sizeof(Words);
        hc_desktop_title_height_continue=height+sizeof(Words);
        g_slots[kDesktopTitleSlot]={address,reinterpret_cast<void *>(hc_desktop_title_entry),
            &hc_desktop_title_original,font_source,font_words};
        g_slots[kDesktopTitleHeightSlot]={height,reinterpret_cast<void *>(hc_desktop_title_saved_height_entry),
            &hc_desktop_title_height_original,height_source,height_words};
        g_desktop_title_bound=true;
        __android_log_print(ANDROID_LOG_INFO,kTag,"desktop title matched desktop=%d drawer=%d layout=returned-height",
            g_title_desktop_sp.load(),g_title_drawer_sp.load());
        return true;
    }
    if (!home_layout_engine::HomeLayoutEngineFindSymbol("ShortcutIconWidget._buildTextWidget", &va, &size)) return false;
    // Both desktop and modern drawer use this builder. Only the drawer/search creates
    // customShortcutIconConfig (true at +0xb); preserve independent settings at that branch.
    uint32_t custom = 0, custom_size = 0;
    std::vector<uint32_t> custom_code;
    uint32_t font_offset = 0, height_offset = 0, config_offset = 0;
    std::vector<uint32_t> body;
    constexpr uint32_t config_pattern[]={0xb8007001,0x910082c1,0xb800b001};
    constexpr uint32_t font_pattern[]={0xfc443000,0xf85f83a0,0xfc1a83a0,0xb8417001,0x8b1c8021,0xb840b022,0x8b1c8042};
    constexpr uint32_t height_pattern[]={0xb846f001,0x8b1c8021,0xfc427020,0xfc1a03a0};
    if (!home_layout_engine::HomeLayoutEngineFindSymbol("ShortcutIconWidgetConfig.customShortcutIconConfig", &custom, &custom_size)
        || !dartscan::body(custom, custom_code) || custom_code.empty() || custom_code[0] != kDartPrologue
        || !home_dynamic::unique(custom_code,config_pattern,3,config_offset)
        || !dartscan::body(va,body) || !home_dynamic::unique(body,font_pattern,7,font_offset)
        || !home_dynamic::unique(body,height_pattern,4,height_offset)
        || home_dynamic::imm9(custom_code[config_offset/4+2])!=home_dynamic::imm9(body[font_offset/4+5])) return false;
    uintptr_t height_address = 0;
    nhk::CodeSource height_source{};
    Words height_words{};
    if (!bind_dart_target(va + height_offset, height_address, height_source, height_words)
        || height_address > UINTPTR_MAX - 16) return false;
    uintptr_t address = 0;
    nhk::CodeSource source{};
    Words words{};
    if (!bind_dart_target(va + font_offset, address, source, words)
        || address > UINTPTR_MAX - 16) return false;
    hc_desktop_font_field=home_dynamic::imm9(body[font_offset/4]);hc_desktop_widget_frame=home_dynamic::imm9(body[font_offset/4+1]);
    hc_desktop_font_frame=home_dynamic::imm9(body[font_offset/4+2]);hc_desktop_config_field=home_dynamic::imm9(body[font_offset/4+3]);
    hc_desktop_config_flag=home_dynamic::imm9(body[font_offset/4+5]);
    hc_desktop_height_text_field=home_dynamic::imm9(body[height_offset/4]);hc_desktop_height_field=home_dynamic::imm9(body[height_offset/4+2]);
    hc_desktop_height_frame=home_dynamic::imm9(body[height_offset/4+3]);
    hc_desktop_title_continue = address + 16;
    g_slots[kDesktopTitleSlot] = {address, reinterpret_cast<void *>(hc_desktop_title_entry),
        &hc_desktop_title_original, source, words};
    hc_desktop_title_height_continue = height_address + 16;
    g_slots[kDesktopTitleHeightSlot] = {height_address,
        reinterpret_cast<void *>(hc_desktop_title_height_entry), &hc_desktop_title_height_original,
        height_source, height_words};
    g_desktop_title_bound = true;
    return true;
}

/* Hide appearance only; never clear database flags, shortcut models or installation lists. */
bool bind_title_hide() {
    if (g_title_hide_bound) return true;
    if (!__atomic_load_n(&hc_title_hide_new_install, __ATOMIC_ACQUIRE) || !g_dart) return false;
    constexpr const char *names[] = {"ShortcutIconWidget.getPrefixAssetName",
        "FolderInfoModel.hasNewInstalledApp", "ShortcutIconWidget._addNewInstallLight"};

    constexpr size_t slots[] = {kTitlePrefixSlot, kTitleFolderNewSlot, kTitleLightSlot};
    void *entries[] = {reinterpret_cast<void *>(hc_title_prefix_entry),
        reinterpret_cast<void *>(hc_title_folder_new_entry), reinterpret_cast<void *>(hc_title_light_entry)};
    void **originals[] = {&hc_title_prefix_original, &hc_title_folder_new_original, &hc_title_light_original};
    uint32_t vas[3]{}, size = 0, caller = 0, caller_size = 0;
    std::vector<uint32_t> words;
    for (unsigned index = 0; index < 3; ++index) {
        if (!home_layout_engine::HomeLayoutEngineFindSymbol(names[index], &vas[index], &size)
            || !dart_words(vas[index], 4, words)
            || words[0] != kDartPrologue) return false;
    }
    home_dynamic::Body folder_method,light_method;
    if(!dartscan::body(vas[1],folder_method)||!dartscan::body(vas[2],light_method)
        ||!home_layout::runtime_contract::new_install_methods(folder_method,light_method))
        return layout_contract_declined(4,20,"read-only folder boolean loop or visual child-replacement/void-return feature changed");
    if (!home_layout_engine::HomeLayoutEngineFindSymbol("FolderIconGetxController.updateNewInstallNotification", &caller, &caller_size)
        || !dartscan::body(caller, words)) return false;
    size_t hits = 0; uint32_t return_pc = 0;
    for (size_t i = 0; i < words.size(); ++i) {
        uint32_t target = 0;
        if (bl_target(words[i], caller + static_cast<uint32_t>(i * 4), &target) && target == vas[1]) {
            ++hits; return_pc = caller + static_cast<uint32_t>((i + 1) * 4);
        }
    }
    uint32_t prefix = 0;
    if (hits != 1 || g_dart->load_base > UINTPTR_MAX - return_pc
        || !dartscan::body(vas[0],words)) return false;
    constexpr uint32_t prefix_pattern[]={0xf9407f61,0xaa0103e0,0xaa1d03ef,0xa8c179fd,0xd65f03c0};
    if (!home_dynamic::unique(words,prefix_pattern,5,prefix)) return false;
    hc_title_empty_pool=home_dynamic::uoff(words[prefix/4]);
    prefix += 4;
    Slot prepared[3]{};
    for (unsigned index = 0; index < 3; ++index) {
        uintptr_t address = 0; nhk::CodeSource source{}; Words original{};
        if (!bind_dart_target(vas[index] + (index == 0 ? prefix : 0), address, source, original))
            return false;
        prepared[index] = {address, entries[index], originals[index], source, original};
    }
    for (unsigned index = 0; index < 3; ++index) g_slots[slots[index]] = prepared[index];
    hc_title_folder_new_caller = g_dart->load_base + return_pc;
    g_title_hide_bound = true;
    __android_log_print(ANDROID_LOG_INFO, kTag, "title hide appearance bank bound=3; database flags preserved");
    return true;
}

/*
 * Locate every position the Gadget bridge needs by scanning the loaded image for instruction
 * semantics. See home_gadget_bridge.h for why a zero- or two-match scan is a hard failure.
 * Nothing below carries a displacement: the sizes come from the symbol table and the offsets
 * come from the scans.
 */
bool gadget_scan_anchors(uint32_t serializer,uint32_t serializer_size,uint32_t put_int_va,
    uint32_t gate,uint32_t gate_size,uint32_t span_callee,home_layout::GadgetAnchors &out) {
    using namespace home_dynamic;
    Body body,gb;
    if(!dart_function_words(serializer,serializer_size,body) || !dart_function_words(gate,gate_size,gb))return false;
    home_layout::GadgetAnchors next;unsigned hits=0,marker_hits=0;
    // Widget transport types 2 and 5 are protocol values (Smis 4 and 10), not CIDs.
    // The two original putInt calls keep their own Dart return PCs and frame maps.
    for(size_t i=0;i+9<body.size();++i){uint32_t target=0;
        if(!ldx(body[i],29,0) || !ldx(body[i+1],29,1)
            || (body[i+2]&0xff8003ffu)!=0x91000362u || !ux(body[i+3],2,2)
            || !movz(body[i+4],3) || !home_dynamic::target(body[i+5],serializer+static_cast<uint32_t>((i+5)*4),target)
            || target!=put_int_va || !ldx(body[i+6],29,0) || home_dynamic::imm9(body[i])!=home_dynamic::imm9(body[i+6]))continue;
        if(zimm(body[i+4])==4 && movz(body[i+7],17) && body[i+8]==0xb8716803u && body[i+9]==0x8b1c8063u){
            ++marker_hits;next.put_int=static_cast<uint32_t>((i+5)*4);next.ret=next.put_int+4;
            next.model_slot=home_dynamic::imm9(body[i]);next.bundle_slot=home_dynamic::imm9(body[i+1]);next.marker_field=zimm(body[i+7]);
            next.widget_pool=(((body[i+2]>>10)&4095)<<(((body[i+2]>>22)&1)?12:0))+uoff(body[i+3]);
        }
        if(zimm(body[i+4])!=10 || i<2 || (body[i-2]&0xffc003ffu)!=0xf100003fu
            || (body[i-1]&0xff00001fu)!=0x54000001u || !ldw(body[i+7],0,3) || body[i+8]!=0x8b1c8063u
            || !ldx(body[i+9],29,1))continue;
        // The first original call serializes the boolean field. The following original
        // scalar string field is the shared gadget ID, before the other model properties.
        if(i+16>=body.size() || (body[i+12]&0xfc000000u)!=0x94000000u
            || !ldx(body[i+13],29,0) || !ldw(body[i+14],0,3) || body[i+15]!=0x8b1c8063u
            || !ldx(body[i+16],29,1))continue;
        const int32_t disp=static_cast<int32_t>(body[i-1]<<8)>>13;
        const int64_t reject=static_cast<int64_t>(i-1)+disp;
        if(reject<=static_cast<int64_t>(i+16) || reject>=static_cast<int64_t>(body.size()))continue;
        ++hits;next.select=static_cast<uint32_t>((i-2)*4);next.common=static_cast<uint32_t>((i+13)*4);
        next.id_offset=home_dynamic::imm9(body[i+14]);next.select_cid=(body[i-2]>>10)&4095;
        next.original_reject=static_cast<uint32_t>(reject*4);
        next.select_model_slot=home_dynamic::imm9(body[i]);next.select_bundle_slot=home_dynamic::imm9(body[i+1]);
    }
    if(hits!=1 || marker_hits!=1 || next.select_model_slot!=next.model_slot
        || next.select_bundle_slot!=next.bundle_slot || !slot(next.model_slot) || !slot(next.bundle_slot))return false;
    unsigned spans=0,roots=0,widths=0,heights=0;
    for(size_t i=1;i+3<gb.size();++i){uint32_t target=0;
        if(!home_dynamic::target(gb[i-1],gate+static_cast<uint32_t>((i-1)*4),target) || target!=span_callee
            || (gb[i]&0xfff8001fu)!=0x37200000u || !ldx(gb[i+1],29,0) || !ldx(gb[i+2],29,2)
            || gb[i+3]!=0xaa0003e1u)continue;
        const int32_t disp=static_cast<int32_t>(gb[i]<<13)>>18;const int64_t dest=static_cast<int64_t>(i)+disp;
        if(dest<0 || dest>=static_cast<int64_t>(gb.size()))return false;
        ++spans;next.span_entry=static_cast<uint32_t>(i*4);next.span_reject=static_cast<uint32_t>(dest*4);
        next.receiver_slot=home_dynamic::imm9(gb[i+1]);next.handler_slot=home_dynamic::imm9(gb[i+2]);
        // In this same original call arm, the two unboxed model fields feed x1/x2.
        const size_t begin=i>80?i-80:0;
        for(size_t j=begin;j<i;++j){
            if(ldx(gb[j],2,4) && home_dynamic::imm9(gb[j])>0){++widths;next.width_field=home_dynamic::imm9(gb[j]);}
            if(ldx(gb[j],2,6) && home_dynamic::imm9(gb[j])>0){++heights;next.height_field=home_dynamic::imm9(gb[j]);}
        }
        for(size_t j=begin;j+2<i;++j)if(ldw(gb[j],2,0) && gb[j+1]==0x8b1c8000u
            && (gb[j+2]&0xfff8001fu)==0x37200000u){
            const int32_t d=static_cast<int32_t>(gb[j+2]<<13)>>18;
            if(static_cast<int64_t>(j+2)+d==dest)next.widget_gate=static_cast<uint32_t>((j+2)*4);
        }
    }
    for(size_t i=0;i+4<gb.size();++i)if(ldw(gb[i],0,2) && gb[i+1]==0x8b1c8042u && gb[i+2]==0xaa0203e0u
        && ldx(gb[i+3],29,3) && mem(gb[i+4],0xb8000000,3,0)
        && home_dynamic::imm9(gb[i+3])==next.handler_slot){++roots;next.handler_field=home_dynamic::imm9(gb[i+4]);}
    if(spans!=1 || roots!=1 || widths!=1 || heights!=1 || !next.widget_gate
        || !field(next.handler_field) || !field(next.width_field) || !field(next.height_field))return false;
    const size_t consumed=next.span_entry/4+6;
    if(consumed+1>=gb.size() || !ldw(gb[consumed],2,0) || home_dynamic::imm9(gb[consumed])!=next.handler_field
        || gb[consumed+1]!=0x8b1c8000u)return false;
    next.ok=true;out=next;return true;
}

// The clone field-copy ABI and allocator class tags are independent evidence.
bool gadget_clone_compatible(uint32_t clone,uint32_t clone_span,uint32_t *cid=nullptr,uint32_t *model_field=nullptr) {
    home_dynamic::Body body,code,category;uint32_t getter=0,size=0;
    if(!dart_function_words(clone,clone_span,body)
        || !home_layout_engine::HomeLayoutEngineFindSymbol("GadgetInfoModel.getCategoryId",&getter,&size)
        || !dartscan::body(getter,category))return false;
    unsigned factories=0,fields=0,types=0;uint32_t found_cid=0,found_field=0,type_field=0;
    for(size_t i=0;i<body.size();++i){uint32_t candidate=0,tag=0;
        if(bl_target(body[i],clone+static_cast<uint32_t>(i*4),&candidate) && dart_words(candidate,2,code)
            && home_dynamic::tag(code,tag)){++factories;found_cid=tag>>12;}
    }
    for(size_t i=0;i+3<category.size();++i)if(home_dynamic::movz(category[i],17) && category[i+1]==0xb8716822u
        && category[i+2]==0x8b1c8042u && category[i+3]==0x711f405fu){++types;type_field=home_dynamic::zimm(category[i]);}
    // The category discriminator's source must also be copied to the same field.
    for(size_t i=0;i+4<body.size();++i)if(home_dynamic::movz(body[i],17) && body[i+1]==0xb8716840u
        && body[i+2]==0x8b1c8000u && body[i+3]==body[i] && body[i+4]==0xb8316820u
        && home_dynamic::zimm(body[i])==type_field){++fields;found_field=type_field;}
    if(factories!=1 || fields!=1 || types!=1 || !home_dynamic::field(found_field))return false;
    if(cid)*cid=found_cid;if(model_field)*model_field=found_field;return true;
}

// Two original-body splices; original putInt BL/return PC retain the Dart stack map.
bool bind_gadget_bridge() {
    if (g_gadget_bound) return true;
    if (!g_dart || !g_gadget_requested.load(std::memory_order_acquire)) return false;
    uint32_t va = 0, size = 0, put = 0, put_size = 0, clone = 0, clone_size = 0;
    uint32_t can = 0, can_size = 0, span_callee = 0, span_size = 0;
    home_layout::GadgetAnchors anchors;
    const bool resolved[] = {
        home_layout_engine::HomeLayoutEngineFindSymbol(home_layout::kGadgetSerializer, &va, &size),
        home_layout_engine::HomeLayoutEngineFindSymbol(home_layout::kGadgetBundlePut, &put, &put_size),
        home_layout_engine::HomeLayoutEngineFindSymbol(home_layout::kWidgetMoveSymbol, &can, &can_size),
        home_layout_engine::HomeLayoutEngineFindSymbol(home_layout::kGadgetModel, &clone, &clone_size),
        home_layout_engine::HomeLayoutEngineFindSymbol("AssistantDragToPAHandler._isSpanSupportedByPa", &span_callee, &span_size),
    };
    const bool spans = resolved[0] && resolved[2] && dartscan::function_span(va, &size)
        && dartscan::function_span(can, &can_size);
    const bool scanned = spans && resolved[1] && resolved[3] && resolved[4]
        && gadget_scan_anchors(va, size, put, can, can_size, span_callee, anchors);
    if (!scanned) {
        static unsigned reports = 0;
        if (reports++ < 4) __android_log_print(ANDROID_LOG_WARN, kTag,
            "Gadget12 bridge declined roots=%d/%d/%d/%d/%d spans=%d serializer=%x/%x gate=%x/%x; anchors=%x/%x/%x/%x/%x/%x",
            resolved[0],resolved[1],resolved[2],resolved[3],resolved[4],spans,
            va,size,can,can_size,anchors.put_int,anchors.ret,anchors.select,anchors.common,anchors.span_entry,anchors.widget_gate);
        return false;
    }
    uint32_t clone_span=0,cid=0,model_field=0;
    if(!dartscan::function_span(clone,&clone_span) || !gadget_clone_compatible(clone,clone_span,&cid,&model_field))return false;
    Slot prepared[3]{};
    const uint32_t offsets[] = {anchors.select, anchors.ret};
    void *entries[] = {reinterpret_cast<void *>(hc_gadget_select_entry),
        reinterpret_cast<void *>(hc_gadget_return_entry)};
    for (unsigned i = 0; i < 2; ++i) {
        uintptr_t address = 0; nhk::CodeSource source{}; Words words{};
        if (!bind_dart_target(va + offsets[i], address, source, words)) return false;
        prepared[i] = {address, entries[i], &hc_gadget_original[i], source, words};
    }
    {
        uintptr_t address = 0; nhk::CodeSource source{}; Words words{};
        if (!bind_dart_target(can + anchors.span_entry, address, source, words)) return false;
        prepared[2] = {address, reinterpret_cast<void *>(hc_gadget_span_entry),
            &hc_gadget_original[2], source, words};
        hc_gadget_span_continue = address + 16;
        hc_gadget_span_reject = g_dart->load_base + can + anchors.span_reject;
    }
    hc_gadget_original_reject=g_dart->load_base+va+anchors.original_reject;
    hc_gadget_cid=cid;hc_gadget_model_field=model_field;
    hc_gadget_model_slot=anchors.model_slot;hc_gadget_bundle_slot=anchors.bundle_slot;
    hc_gadget_handler_slot=anchors.handler_slot;hc_gadget_receiver_slot=anchors.receiver_slot;
    hc_gadget_handler_field=anchors.handler_field;hc_gadget_width_field=anchors.width_field;hc_gadget_height_field=anchors.height_field;
    hc_gadget_widget_pool=anchors.widget_pool;hc_gadget_select_cid=anchors.select_cid;hc_gadget_select_value=anchors.select_value;hc_gadget_marker_field=anchors.marker_field;
    hc_gadget_select_continue = prepared[0].address + 16;
    hc_gadget_return_continue = prepared[1].address + 16;
    hc_gadget_put_int = g_dart->load_base + va + anchors.put_int;
    hc_gadget_common = g_dart->load_base + va + anchors.common;
    for (unsigned i = 0; i < 3; ++i) g_slots[kGadgetBridgeSlot + i] = prepared[i];
    g_gadget_bound = true;
    __android_log_print(ANDROID_LOG_INFO, kTag,
        "Gadget12 bridge bound at scanned anchors putInt=%x ret=%x select=%x common=%x id=%x "
        "span=%x reject=%x gate=%x; no heap writes",
        anchors.put_int, anchors.ret, anchors.select, anchors.common, anchors.id_offset,
        anchors.span_entry, anchors.span_reject, anchors.widget_gate);
    return true;
}

// Observe the existing reactive grid-state consumer, not a rarely-called accessor.
// Reads stay on the Dart thread; neither a heap pointer nor an object crosses Binder.
extern "C" void hc_workspace_double_policy_entry();
extern "C" void hc_workspace_double_callback_entry();
extern "C" void *hc_workspace_double_policy_original=nullptr;
extern "C" void *hc_workspace_double_callback_original=nullptr;
extern "C" uintptr_t hc_workspace_double_resume=0;
extern "C" uintptr_t hc_workspace_double_policy_resume=0,hc_workspace_double_rx=0;
extern "C" int64_t hc_workspace_double_frame=0,hc_workspace_double_field=0;
bool bind_workspace_double() {
    if(g_slots[kWorkspaceDoublePolicySlot].address&&g_slots[kWorkspaceDoubleCallbackSlot].address)return true;
    static int last_decline=0;
    const auto decline=[&](int stage){
        if(last_decline!=stage){last_decline=stage;__android_log_print(ANDROID_LOG_INFO,kTag,
            "workspace double source pending stage=%d",stage);}return false;};
    const char* names[]={"WorkspaceGetxController.isDoubleTapLock",
        "_DoubleTapGestureDetectorState._handlePointerDown","LauncherModeController.isElderlyManMode",
        "Inst|isRegistered","_DoubleTapGestureDetectorState.isConsideredDoubleTap",
        "_DoubleTapGestureDetectorState._resetState","RxObjectMixin.value"};
    std::array<uint32_t,7> va{};uint32_t size=0;
    for(size_t i=0;i<va.size();++i)if(!home_layout_engine::HomeLayoutEngineFindSymbol(names[i],&va[i],&size))return decline(1+i);
    std::vector<uint32_t> policy,down;home_workspace_gesture::DoubleTapSites sites;
    if(!dartscan::body(va[0],policy)||!dartscan::body(va[1],down)
        ||!home_workspace_gesture::resolve(policy,va[0],down,va[1],va[2],va[3],va[4],va[5],va[6],sites))return decline(20);
    uintptr_t a=0,b=0;nhk::CodeSource as{},bs{};Words aw{},bw{};
    if(!bind_dart_target(sites.policy,a,as,aw)||!bind_dart_target(sites.callback,b,bs,bw))return decline(21);
    hc_workspace_double_resume=g_dart->load_base+sites.resume;
    hc_workspace_double_policy_resume=g_dart->load_base+sites.policy_resume;
    hc_workspace_double_rx=g_dart->load_base+sites.rx;
    hc_workspace_double_frame=sites.frame;hc_workspace_double_field=sites.field;
    g_slots[kWorkspaceDoublePolicySlot]={a,reinterpret_cast<void*>(hc_workspace_double_policy_entry),
        &hc_workspace_double_policy_original,as,aw};
    g_slots[kWorkspaceDoubleCallbackSlot]={b,reinterpret_cast<void*>(hc_workspace_double_callback_entry),
        &hc_workspace_double_callback_original,bs,bw};
    __android_log_print(ANDROID_LOG_INFO,kTag,"workspace double source resolved policy=%#x callback=%#x",sites.policy,sites.callback);
    return true;
}
extern "C" void hc_workspace_status_true_entry(),hc_workspace_status_register_entry(),hc_workspace_status_field_entry();
void* hc_workspace_status_original[3]{};
bool g_workspace_status_bound=false;
bool bind_workspace_status() {
    if(g_workspace_status_bound)return true;
    uint32_t va=0,can=0,size=0;
    if(!home_layout_engine::HomeLayoutEngineFindSymbol("StatusBarSwipeController.onInterceptTouchEvent",&va,&size)
        ||!home_layout_engine::HomeLayoutEngineFindSymbol("StatusBarSwipeController.canInterceptTouch",&can,&size))return false;
    std::vector<uint32_t> body;home_workspace_gesture::StatusPolicy c;
    if(!dartscan::body(va,body)||!home_workspace_gesture::status_policy(body,va,can,c))return false;
    std::array<uintptr_t,3> addr{};std::array<nhk::CodeSource,3> src{};std::array<Words,3> words{};
    for(unsigned i=0;i<3;++i)if(c.sites[i]&&!bind_dart_target(c.sites[i],addr[i],src[i],words[i]))return false;
    hc_workspace_status_bind(c);
    void* entries[]={reinterpret_cast<void*>(hc_workspace_status_true_entry),reinterpret_cast<void*>(hc_workspace_status_register_entry),reinterpret_cast<void*>(hc_workspace_status_field_entry)};
    for(unsigned i=0;i<3;++i)g_slots[kWorkspaceStatusSlotBase+i]={addr[i],entries[i],&hc_workspace_status_original[i],src[i],words[i]};
    g_workspace_status_bound=true;__android_log_print(ANDROID_LOG_INFO,kTag,"workspace status result bank resolved frame=%d field=%d reg=%u",c.event_frame,c.bool_field,c.value_register);return true;
}
bool g_workspace_scope_bound=false;
bool bind_workspace_scope() {
    if(g_workspace_scope_bound)return true;
    const char* names[]={"_DoubleTapGestureDetectorState._handlePointerDown","WorkspaceGetxController.isDoubleTapLock",
        "_TransformedPointerEvent.timeStamp","SwipeDetector.onPointerMove","SwipeDetector._computeVelocity"};
    std::array<uint32_t,5> va{};uint32_t size=0;
    for(size_t i=0;i<va.size();++i)if(!home_layout_engine::HomeLayoutEngineFindSymbol(names[i],&va[i],&size))return false;
    std::vector<uint32_t> down,stamp,move;home_workspace_gesture::ScopeContract c;
    if(!dartscan::body(va[0],down)||!dartscan::body(va[2],stamp)||!dartscan::body(va[3],move)
        ||!home_workspace_gesture::scope_contract(down,va[0],va[1],stamp,move,va[3],va[4],c))return false;
    for(const auto& seg:g_dart->segments)if((seg.flags&1)&&va[0]>=seg.vaddr&&va[0]<seg.vaddr+seg.filesz) {
        c.code_begin=g_dart->load_base+seg.vaddr;c.code_end=c.code_begin+seg.filesz;
    }
    if(!c.code_begin)return false;c.down_return+=g_dart->load_base;
    hc_workspace_scope_bind(c);g_workspace_scope_bound=true;
    __android_log_print(ANDROID_LOG_INFO,kTag,"workspace swipe scope resolved frame=%d timestamp=%d duration=%d selector=%u",
        c.event_frame,c.timestamp_field,c.duration_field,c.original_selector);return true;
}


bool bind_dock_edit() {
#if defined(HYPERCEILER_DOCK_NATIVE_MOTION)
    if (g_slots[kDockEditSlot].address) return true;
    uint32_t getter=0, rx=0, update=0, size=0;
    std::vector<uint32_t> gb, rb, ub; home_layout::DockEditFields fields;
    if (!home_layout_engine::HomeLayoutEngineFindSymbol("EditModeGetxController.isInNormalEditing", &getter, &size)
        || !home_layout_engine::HomeLayoutEngineFindSymbol("RxObjectMixin.value", &rx, &size)
        || !home_layout_engine::HomeLayoutEngineFindSymbol("EditModeGetxController._updateGridState", &update, &size)
        || !dartscan::body(getter, gb) || !dartscan::body(rx, rb) || !dartscan::body(update, ub)
        || !home_layout::dock_edit_fields(gb, getter, rb, rx, ub, fields)) return false;
    uintptr_t address=0; nhk::CodeSource source{}; Words words{};
    if (!bind_dart_target(update, address, source, words)) return false;
    hc_dock_edit_controller_field=fields.controller; hc_dock_edit_value_field=fields.value;
    g_slots[kDockEditSlot]={address,reinterpret_cast<void*>(hc_dock_edit_entry),
        &hc_dock_edit_original,source,words};
    __android_log_print(ANDROID_LOG_INFO,kTag,"dock edit consumer bound fields=%x/%x; default policy",fields.controller,fields.value);
    return true;
#else
    return false;
#endif
}

bool bind_drawer_search() {
    if(g_slots[kDrawerSearchSlot].address)return true;
    if(!g_drawer_search_requested.load(std::memory_order_acquire))return false;
    const auto declined=[&](unsigned stage,const char* why){
        if(g_drawer_bind_failure.exchange(stage,std::memory_order_relaxed)!=stage)
            __android_log_print(ANDROID_LOG_WARN,kTag,"drawer search binding unavailable stage=%u reason=%s; original retained",stage,why);
        return false;
    };
    if(!g_dart||!ensure_runtime_features())return declined(1,"executable inventory unavailable");
    if(!g_runtime_features.drawer)return declined(2,"drawer width/capture/owner graph missing or ambiguous");
    const auto& p=*g_runtime_features.drawer;
    if(!p.holder)return declined(3,"Finder holder/color-filter/width graph missing or ambiguous");
    std::array<Slot,2> prepared{};
    const uint32_t sites[]={p.empty_site,p.holder};
    void* entries[]={reinterpret_cast<void*>(hc_drawer_0_entry),reinterpret_cast<void*>(hc_drawer_1_entry)};
    for(unsigned i=0;i<2;++i) {
        auto& slot=prepared[i];
        if(!bind_dart_target(sites[i],slot.address,slot.source,slot.original_words))return declined(4+i,"verified consumer could not be bound");
        for(auto w:slot.original_words)if((w&0xfc000000u)==0x94000000u)return declined(6+i,"replay window contains a Dart call");
        slot.replacement=entries[i];slot.original=&hc_drawer_originals[i];
    }
    g_drawer_child_frame.store(p.child_frame,std::memory_order_release);
    g_drawer_blank_factory.store(g_dart->load_base+p.blank_factory,std::memory_order_release);
    for(unsigned i=0;i<2;++i)g_slots[kDrawerSearchSlot+i]=prepared[i];
    g_drawer_bind_failure.store(0,std::memory_order_relaxed);
    __android_log_print(ANDROID_LOG_INFO,kTag,"drawer search executable graph bound legacy=%#x finder=%#x empty_factory=%#x color_filter=%#x child_frame=%d",p.empty_site,p.holder,p.blank_factory,p.color,p.child_frame);
    return true;
}

bool bind_recents_haptic() {
    if(g_slots[kRecentsHapticSlotBase].address)return true;
    if(!hc_recents_haptic_scroll_enabled())return false;
    const auto declined=[&](unsigned stage,const char* reason){
        if(g_recents_haptic_bind_failure.exchange(stage,std::memory_order_relaxed)!=stage)
            __android_log_print(ANDROID_LOG_WARN,kTag,"recents card haptic unavailable stage=%u reason=%s; original scroll retained",stage,reason);
        return false;
    };
    if(!g_dart||!ensure_runtime_features())return declined(1,"executable inventory unavailable");
    if(!g_runtime_features.recents_haptic)return declined(2,"notification/metrics/card-extent graph missing or ambiguous");
    const auto& p=*g_runtime_features.recents_haptic;
    const std::array<void*,7> entries={reinterpret_cast<void*>(hc_recentshaptic_0_entry),reinterpret_cast<void*>(hc_recentshaptic_1_entry),
        reinterpret_cast<void*>(hc_recentshaptic_2_entry),reinterpret_cast<void*>(hc_recentshaptic_3_entry),reinterpret_cast<void*>(hc_recentshaptic_4_entry),
        reinterpret_cast<void*>(hc_recentshaptic_5_entry),reinterpret_cast<void*>(hc_recentshaptic_6_entry)};
    std::array<Slot,7> prepared{};
    for(size_t i=0;i<prepared.size();++i){auto& slot=prepared[i];
        if(!(p.site_mask&(1u<<i)))continue;
        if(!bind_dart_target(p.sites[i],slot.address,slot.source,slot.original_words))return declined(10+unsigned(i),"verified no-call window unavailable");
        for(auto w:slot.original_words)if((w&0xfc000000u)==0x94000000u)return declined(20+unsigned(i),"managed call in replay window");
        slot.replacement=entries[i];slot.original=&hc_recentshaptic_originals[i];
    }
    std::atomic_store_explicit(&g_recents_haptic_routing,std::make_shared<const home_layout::haptic::Plan>(p),std::memory_order_release);
    for(size_t i=0;i<prepared.size();++i)g_slots[kRecentsHapticSlotBase+i]=prepared[i];
    g_recents_haptic_bind_failure.store(0,std::memory_order_relaxed);
    __android_log_print(ANDROID_LOG_INFO,kTag,"recents card haptic executable graph bound mask=%#x notification_cids=%u/%u/%u; independently proven notification/extent families, no fixed addresses or private symbols",p.site_mask,p.start_cid,p.update_cid,p.end_cid);
    return true;
}

bool bind_shortcut_management() {
    if(g_slots[kShortcutManagementSlot].address)return true;
    const auto declined=[&](unsigned stage,const char* reason){
        if(g_shortcuts_bind_failure.exchange(stage,std::memory_order_relaxed)!=stage)
            __android_log_print(ANDROID_LOG_WARN,kTag,"shortcut management unavailable stage=%u reason=%s; original retained",stage,reason);
        return false;
    };
    if(!g_dart||!ensure_runtime_features())return declined(1,"executable inventory unavailable");
    if(!g_runtime_features.shortcuts)return declined(2,"metadata/region/list-loader graph missing or ambiguous");
    const auto& p=*g_runtime_features.shortcuts;Slot slot;
    if(!bind_dart_target(p.entry,slot.address,slot.source,slot.original_words))return declined(3,"verified entry could not be bound");
    for(auto word:slot.original_words)if((word&0xfc000000u)==0x94000000u)return declined(4,"entry includes managed call");
    slot.replacement=reinterpret_cast<void*>(hc_shortcuts_0_entry);slot.original=&hc_shortcuts_original;
    g_slots[kShortcutManagementSlot]=slot;g_shortcuts_bind_failure.store(0,std::memory_order_relaxed);
    __android_log_print(ANDROID_LOG_INFO,kTag,"shortcut management executable graph bound entry=%#x metadata_filter=%#x loader=%#x; only management list eligibility changed, no private symbols",p.entry,p.eligibility,p.loader);
    return true;
}

void bind_shortcut_menu() {
    if (g_slots[kShortcutMenuSlot].address || !g_shortcut_menu_requested.load(std::memory_order_acquire)
        || !g_dart || !ensure_runtime_features() || !g_runtime_features.shortcut_menu) return;

    Slot slot;
    const auto site = *g_runtime_features.shortcut_menu;
    if (!bind_dart_target(site, slot.address, slot.source, slot.original_words)) return;
    slot.replacement = reinterpret_cast<void*>(hc_shortcutmenu_0_entry);
    slot.original = &hc_shortcutmenu_original;
    g_slots[kShortcutMenuSlot] = slot;
    __android_log_print(ANDROID_LOG_INFO, kTag, "shortcut menu count bound site=%#x", site);
}

// Runs under the layout setup lease. Its slot can recover while the other
// layout slots are unavailable, using the same ownership and page protection.
void maintain_shortcut_menu(uint64_t now, bool verify_mapping = false) {
    static const std::vector<size_t> order{kShortcutMenuSlot};
    auto &slot = g_slots[kShortcutMenuSlot];
    if (nhk::home_safe_mode::decision().blocked) {
        g_shortcut_menu_ready.store(false, std::memory_order_release);
        return;
    }
    const bool ready = g_shortcut_menu_ready.load(std::memory_order_acquire);
    if (ready && bank_live(order)) {
        if (!verify_mapping) return;
        Words words{};
        if (stable_read(slot, words) && words == slot.patch_words) return;
    }
    if (ready) {
        g_shortcut_menu_ready.store(false, std::memory_order_release);
        g_shortcut_menu_retry.reset();
        __android_log_print(ANDROID_LOG_WARN, kTag, "shortcut menu installation lost");
    }
    const bool requested = g_shortcut_menu_requested.load(std::memory_order_acquire);
    if ((!requested && !nhk::slot_has_pending(slot)) || !g_shortcut_menu_retry.due(now)) return;
    if (!slot.address && ensure_dart_library()) bind_shortcut_menu();
    if (slot.address && nhk::ensure_slots_live(g_slots, slot_host(), order)
            && bank_live(order) && hc_shortcutmenu_original) {
        g_shortcut_menu_ready.store(true, std::memory_order_release);
        g_shortcut_menu_retry.reset();
        __android_log_print(ANDROID_LOG_INFO, kTag, "shortcut menu installation verified");
    }
}

bool maintain_shortcut_click(size_t index, bool requested, std::optional<uint32_t> site,
                             void* replacement, void** original, bool verify_mapping,
                             home_layout::BindingRetry& retry, uint64_t now) {
    auto& slot = g_slots[index];
    const bool pending = nhk::slot_has_pending(slot);
    if (!requested && !pending) return false;
    if (!slot.address) {
        if (!site || !retry.due(now)) return false;
        Slot bound;
        if (!bind_dart_target(*site, bound.address, bound.source, bound.original_words)) return false;
        bound.replacement = replacement;
        bound.original = original;
        slot = bound;
        retry.reset();
    }
    const std::vector<size_t> order{index};
    Words words{};
    if (bank_live(order) && (!verify_mapping
            || (stable_read(slot, words) && words == slot.patch_words))) return true;
    if (!pending && !retry.due(now)) return false;
    if (nhk::ensure_slots_live(g_slots, slot_host(), order) && bank_live(order)) {
        retry.reset();
        __android_log_print(ANDROID_LOG_INFO, kTag, "%s installed", diagnostic_feature(index));
        return true;
    }
    return false;
}

void maintain_share_apk(uint64_t now, bool verify_mapping = false) {
    static const std::vector<size_t> order{kShareApkSlot};
    auto &slot = g_slots[kShareApkSlot];
    if (nhk::home_safe_mode::decision().blocked) {
        g_share_apk_ready.store(false, std::memory_order_release);
        g_share_apk_click_ready.store(false, std::memory_order_release);
        return;
    }
    const auto maintain_click = [&] {
        const bool ready = maintain_shortcut_click(kShareApkClickSlot,
            g_share_apk_ready.load(std::memory_order_acquire) && g_share_apk_requested.load(std::memory_order_acquire),
            g_runtime_features.share_apk_click, reinterpret_cast<void*>(hc_shareapkclick_0_entry),
            &hc_shareapkclick_original, verify_mapping, g_share_apk_click_retry, now);
        g_share_apk_click_ready.store(ready, std::memory_order_release);
    };
    maintain_click();
    if (g_share_apk_ready.load(std::memory_order_acquire)) {
        Words words{};
        if (bank_live(order) && (!verify_mapping
                || (stable_read(slot, words) && words == slot.patch_words))) return;
        g_share_apk_ready.store(false, std::memory_order_release);
        g_share_apk_retry.reset();
    }
    if ((!g_share_apk_requested.load(std::memory_order_acquire) && !nhk::slot_has_pending(slot))
        || !g_share_apk_retry.due(now)) return;
    if (!slot.address && ensure_dart_library() && ensure_runtime_features() && g_runtime_features.share_apk) {
        const auto& plan = *g_runtime_features.share_apk;
        Slot bound;
        uintptr_t async_return = 0;
        nhk::CodeSource return_source;
        Words return_words;
        if (bind_dart_target(plan.eligibility, bound.address, bound.source, bound.original_words)
            && bind_dart_target(plan.async_return, async_return, return_source, return_words)) {
            bound.replacement = reinterpret_cast<void*>(hc_shareapk_0_entry);
            bound.original = &hc_shareapk_original;
            g_share_apk_return.store(async_return, std::memory_order_release);
            slot = bound;
        }
    }
    if (slot.address && nhk::ensure_slots_live(g_slots, slot_host(), order)
        && bank_live(order) && hc_shareapk_original) {
        g_share_apk_ready.store(true, std::memory_order_release);
        g_share_apk_retry.reset();
        __android_log_print(ANDROID_LOG_INFO, kTag, "share APK menu installation verified");
        maintain_click();
    }
}

void maintain_freeform_shortcut(uint64_t now, bool verify_mapping) {
    static const std::vector<size_t> order{kFreeformShortcutSlot};
    auto &slot = g_slots[kFreeformShortcutSlot];
    if (nhk::home_safe_mode::decision().blocked) {
        g_freeform_shortcut_ready.store(false, std::memory_order_release);
        return;
    }
    const auto maintain_click = [&] {
        maintain_shortcut_click(kFreeformShortcutClickSlot,
            g_freeform_shortcut_ready.load(std::memory_order_acquire)
                && g_freeform_shortcut_requested.load(std::memory_order_acquire),
            g_runtime_features.freeform_shortcut_click, reinterpret_cast<void*>(hc_freeformshortcutclick_0_entry),
            &hc_freeformshortcutclick_original, verify_mapping, g_freeform_shortcut_click_retry, now);
    };
    maintain_click();
    if (g_freeform_shortcut_ready.load(std::memory_order_acquire)) {
        Words words{};
        if (bank_live(order) && (!verify_mapping
                || (stable_read(slot, words) && words == slot.patch_words))) return;
        g_freeform_shortcut_ready.store(false, std::memory_order_release);
        g_freeform_shortcut_retry.reset();
    }
    if ((!g_freeform_shortcut_requested.load(std::memory_order_acquire) && !nhk::slot_has_pending(slot))
        || !g_freeform_shortcut_retry.due(now)) return;
    if (!slot.address && ensure_dart_library() && ensure_runtime_features() && g_runtime_features.freeform_shortcut) {
        const auto& plan = *g_runtime_features.freeform_shortcut;
        Slot bound;
        uintptr_t resume = 0;
        nhk::CodeSource return_source;
        Words return_words;
        if (bind_dart_target(plan.device_reject, bound.address, bound.source, bound.original_words)
            && bind_dart_target(plan.continue_after_device, resume, return_source, return_words)) {
            bound.replacement = reinterpret_cast<void*>(hc_freeformshortcut_0_entry);
            bound.original = &hc_freeformshortcut_original;
            g_freeform_shortcut_resume.store(resume, std::memory_order_release);
            slot = bound;
        }
    }
    if (slot.address && nhk::ensure_slots_live(g_slots, slot_host(), order)
        && bank_live(order) && hc_freeformshortcut_original) {
        g_freeform_shortcut_ready.store(true, std::memory_order_release);
        g_freeform_shortcut_retry.reset();
        __android_log_print(ANDROID_LOG_INFO, kTag, "freeform shortcut installation verified");
        maintain_click();
    }
}

bool bind_report() {
    if(g_slots[kReportSlot].address)return true;
    if(!g_report_requested.load(std::memory_order_acquire))return false;
    const auto declined=[&](unsigned stage,const char* reason){
        if(g_report_bind_failure.exchange(stage,std::memory_order_relaxed)!=stage)
            __android_log_print(ANDROID_LOG_WARN,kTag,"report hiding binding unavailable stage=%u reason=%s; original retained",stage,reason);
        return false;
    };
    if(!g_dart||!ensure_runtime_features())return declined(1,"executable inventory unavailable");
    if(!g_runtime_features.report)return declined(2,"application-list/dialog-flag graph missing or ambiguous");
    const auto& p=*g_runtime_features.report;Slot slot;
    if(!bind_dart_target(p.entry,slot.address,slot.source,slot.original_words))return declined(3,"verified entry could not be bound");
    for(auto word:slot.original_words)if((word&0xfc000000u)==0x94000000u)return declined(4,"entry includes managed call");
    slot.replacement=reinterpret_cast<void*>(hc_report_0_entry);slot.original=&hc_report_original;
    g_slots[kReportSlot]=slot;g_report_bind_failure.store(0,std::memory_order_relaxed);
    __android_log_print(ANDROID_LOG_INFO,kTag,"report hiding executable graph bound entry=%#x dialog_consumers=%zu; no private names",p.entry,p.consumers.size());
    return true;
}

bool bind_infinite_scroll() {
    if(g_slots[kInfiniteSlotBase].address)return true;
    if(!g_infinite_requested.load(std::memory_order_acquire))return false;
    const auto declined=[&](unsigned stage,const char* why){
        if(g_infinite_bind_failure.exchange(stage,std::memory_order_relaxed)!=stage)
            __android_log_print(ANDROID_LOG_WARN,kTag,"infinite scroll binding declined stage=%u reason=%s; original retained",stage,why);
        return false;
    };
    if(!g_dart||!ensure_runtime_features())return declined(1,"executable inventory unavailable");
    if(!g_runtime_features.infinite)return declined(2,"workspace physics/drag/spring graph missing or ambiguous");
    const auto& p=*g_runtime_features.infinite;
    if(p.spring_returns.empty()||p.spring_returns.size()>8||p.wrapped_spring_returns.size()>8
        ||((p.wrapped_spring==0)!=p.wrapped_spring_returns.empty()))
        return declined(3,"invalid spring caller bank");
    std::array<Slot,kInfiniteSlotCount> prepared{};
    const uint32_t targets[]={p.entry,p.spring,p.wrapped_spring};
    void* entries[]={reinterpret_cast<void*>(hc_infinite_0_entry),reinterpret_cast<void*>(hc_infinite_1_entry),
        reinterpret_cast<void*>(hc_infinite_2_entry)};
    const unsigned target_count=p.wrapped_spring?kInfiniteSlotCount:2;
    for(unsigned i=0;i<target_count;++i){auto& slot=prepared[i];
        if(!bind_dart_target(targets[i],slot.address,slot.source,slot.original_words))return declined(4,"entry could not be bound");
        for(auto word:slot.original_words)if((word&0xfc000000u)==0x94000000u)return declined(5,"displaced managed call");
        slot.replacement=entries[i];slot.original=&hc_infinite_originals[i];
    }
    g_infinite_routing={g_dart->load_base,p};
    for(unsigned bank=0;bank<2;++bank) {
        const auto& returns=bank?p.wrapped_spring_returns:p.spring_returns;
        for(unsigned i=0;i<8;++i)hc_infinite_spring_callers[bank][i]=i<returns.size()?g_dart->load_base+returns[i]:0;
    }
    for(unsigned i=0;i<target_count;++i)g_slots[kInfiniteSlotBase+i]=prepared[i];
    g_infinite_bind_failure.store(0,std::memory_order_relaxed);
    __android_log_print(ANDROID_LOG_INFO,kTag,"infinite scroll executable graph bound spring_callers=%zu wrapped_spring_callers=%zu parent_forwarders=%zu drag=%d owner=%d metrics=%d/%d/%d/%d live_root=%d/%d; no private symbols, no native Dart allocation",p.spring_returns.size(),p.wrapped_spring_returns.size(),p.forward_returns.size(),p.drag_field,p.drag_owner,p.minimum,p.maximum,p.pixels,p.viewport,p.metrics_frame,p.metrics_field);
    return true;
}

bool bind_prestart() {
    if(g_slots[kPrestartSlot].address)return true;
    if(!hyperceiler_home_prestart_disabled())return false;
    const auto declined=[&](unsigned stage,const char* why){
        if(g_prestart_bind_failure.exchange(stage,std::memory_order_relaxed)!=stage)
            __android_log_print(ANDROID_LOG_WARN,kTag,"prestart binding unavailable stage=%u reason=%s; original retained",stage,why);
        return false;
    };
    if(!g_dart)return declined(1,"Dart image not available yet");
    if(!ensure_runtime_features())return declined(2,"executable inventory unavailable");
    if(!g_runtime_features.prestart)return declined(3,"process/FRB/property-initializer graph missing or ambiguous");
    const auto& p=*g_runtime_features.prestart;
    Slot slot;
    if(!bind_dart_target(p.entry,slot.address,slot.source,slot.original_words))return declined(4,"verified entry could not be bound");
    // Only the prologue/argument root is displaced. All Dart calls, catch paths
    // and their original GC return PCs remain in the original managed body.
    for(auto w:slot.original_words)if((w&0xfc000000u)==0x94000000u)return declined(5,"entry contains a Dart call");
    slot.replacement=reinterpret_cast<void*>(hc_prestart_0_entry);slot.original=&hc_prestart_original;
    g_slots[kPrestartSlot]=slot;g_prestart_bind_failure.store(0,std::memory_order_relaxed);
    __android_log_print(ANDROID_LOG_INFO,kTag,
        "prestart executable graph bound entry=%#x initializer=%#x property=%#x bridge=%#x api=%#x flag=%#x; runtime recognition without private symbols",
        p.entry,p.initializer,p.property,p.bridge,p.api,p.flag);
    return true;
}

bool bind_recent() {
    if(g_slots[kRecentSlotBase].address)return true;
    const auto config=std::atomic_load_explicit(&g_recent_config,std::memory_order_acquire);
    if(!config||(!config->requested()&&!hc_recents_close_haptic_enabled()))return false;
    const auto declined=[&](unsigned stage,const char* why){
        if(g_recent_bind_failure.exchange(stage,std::memory_order_relaxed)!=stage)
            __android_log_print(ANDROID_LOG_WARN,kTag,"recents binding unavailable stage=%u reason=%s; stock retained",stage,why);
        return false;
    };
    if(!g_dart)return declined(1,"Dart image not available yet");
    if(!ensure_runtime_features())return declined(2,"executable inventory unavailable");
    if(!g_runtime_features.recent)return declined(3,"see recents executable-contract refusal");
    const auto& plan=*g_runtime_features.recent;
    if(hc_recents_close_haptic_enabled()&&!plan.close_haptic)
        __android_log_print(ANDROID_LOG_WARN,kTag,"close haptic manual vertical-drag graph unavailable; stock feedback retained");
    if(config->values[home_layout::RecentConfig::DismissAnimation]&&!plan.dismiss)
        __android_log_print(ANDROID_LOG_WARN,kTag,"recents dismiss animation graph unavailable; stock transform retained");
    if((config->values[home_layout::RecentConfig::HideIcon]&&!plan.hide_icon_ready)
        ||(config->values[home_layout::RecentConfig::HideText]&&!plan.hide_text_ready))
        __android_log_print(ANDROID_LOG_WARN,kTag,"recents header contract unavailable hide_icon_ready=%d hide_text_ready=%d; unsupported header paths retain stock, no retry loop",plan.hide_icon_ready,plan.hide_text_ready);
    std::array<Slot,64> prepared{};
    for(size_t i=0;i<plan.sites.size();++i){auto& slot=prepared[i];
        if(!bind_dart_target(plan.sites[i].va,slot.address,slot.source,slot.original_words))return declined(40+unsigned(i),"validated replay window could not be bound");
        slot.replacement=hc_recent_entries[i];slot.original=&hc_recent_originals[i];
    }
    std::atomic_store_explicit(&g_recent_routing,
        std::make_shared<const RecentRouting>(RecentRouting{g_dart->load_base,plan}),std::memory_order_release);
    for(size_t i=0;i<plan.sites.size();++i)g_slots[kRecentSlotBase+i]=prepared[i];
    g_recent_bind_failure.store(0,std::memory_order_relaxed);
    for(size_t i=0;i<plan.sites.size();++i){const auto& site=plan.sites[i];
        using Action=home_layout::features::recent::Action;
        if(site.action==Action::HideIconReturn||site.action==Action::IconChild||site.action==Action::Style||site.action==Action::FrameStyle)
            __android_log_print(ANDROID_LOG_INFO,kTag,"recents header site=%zu va=%#x action=%u reg=%u text_object=%u compressed=%d text_data=%d text_tag=%#x empty_widget_pool=%#x empty_string_pool=%#x",
                i,site.va,unsigned(site.action),site.reg,site.text_object,site.compressed_icon,plan.text_data,plan.text_tag,plan.empty_widget_pool,plan.empty_string_pool);
    }
    __android_log_print(ANDROID_LOG_INFO,kTag,"recents runtime bank bound=%zu; settings=15 dismiss_ready=%d hide_icon_ready=%d hide_text_ready=%d corner_animation_ready=%d; no Dart slow allocation or displaced Dart BL",plan.sites.size(),bool(plan.dismiss),plan.hide_icon_ready,plan.hide_text_ready,plan.corner_animation_ready);
    return true;
}

size_t arm_hooks(std::vector<size_t> &order) {
    if(hc_recents_haptic_changed())g_aux_bind_retry.reset();
    if(g_aux_bind_retry.due(monotonic_ms())) {
        (void)bind_report();
        (void)bind_shortcut_management();
        (void)bind_recents_haptic();
        (void)bind_drawer_search();
        (void)bind_prestart();
        (void)bind_infinite_scroll();
        (void)bind_recent();
        (void)bind_dock_title_model();
        (void)bind_dart_columns();
        (void) bind_folder_title();
        (void) bind_dock_edit();
        (void) bind_workspace_double();
        (void) bind_workspace_scope();
        (void) bind_workspace_status();
        (void) bind_big_folder_size();
        (void) bind_folder_preview();
        (void) bind_folder_probe();
        const bool autofit_was_checked = g_grid_autofit_checked;
        (void) bind_grid_autofit();
        if (!autofit_was_checked && g_grid_autofit_checked && !g_grid_autofit_bound)
            __android_log_print(ANDROID_LOG_WARN, kTag, "grid autofit original-code guard declined image; stock retained");
        const bool folder_was_attempted = g_folder_layout_attempted;
        (void) bind_folder_layout();
        /*
         * `attempted` rather than `checked`: the scan itself refuses long before the first symbol is
         * known good, and a refusal there used to be completely silent. The detailed reason is logged
         * by the branch that refused; this line only has to say that a refusal happened at all.
         */
        if (!folder_was_attempted && g_folder_layout_attempted && !g_folder_layout_bound)
            __android_log_print(ANDROID_LOG_WARN, kTag,
                "folder layout original-code guard declined this launcher image; stock layout retained"
                " (first symbol resolved=%d)", g_folder_layout_checked ? 1 : 0);
        (void) bind_gadget_bridge();
    }
    size_t added = 0;
    for(size_t i=kMediumFolderSlotBase;i<kSlotCount;++i)
        if(g_slots[i].address&&std::find(order.begin(),order.end(),i)==order.end()){order.push_back(i);++added;}
    for(size_t i=kRecentsHapticSlotBase;i<kRecentsHapticSlotBase+7;++i)
        if(g_slots[i].address&&std::find(order.begin(),order.end(),i)==order.end()){order.push_back(i);++added;}
    if(g_slots[kShortcutManagementSlot].address&&std::find(order.begin(),order.end(),kShortcutManagementSlot)==order.end()){
        order.push_back(kShortcutManagementSlot);++added;
    }
    if(g_slots[kReportSlot].address&&std::find(order.begin(),order.end(),kReportSlot)==order.end()){
        order.push_back(kReportSlot);++added;
    }
    for(size_t i=kDrawerSearchSlot;i<kDrawerSearchSlot+2;++i)
        if(g_slots[i].address&&std::find(order.begin(),order.end(),i)==order.end()){order.push_back(i);++added;}
    if(g_slots[kPrestartSlot].address&&std::find(order.begin(),order.end(),kPrestartSlot)==order.end()){
        order.push_back(kPrestartSlot);++added;
    }
    for(size_t i=kRecentSlotBase;i<kRecentSlotBase+kRecentSlotCount;++i)
        if(g_slots[i].address&&std::find(order.begin(),order.end(),i)==order.end()){order.push_back(i);++added;}
    for(unsigned i=0;i<2;++i){const size_t index=kDockTitleModelSlotBase+i;
        if(g_slots[index].address&&std::find(order.begin(),order.end(),index)==order.end()){
            order.push_back(index);++added;
        }
    }
    if(g_slots[kLayoutSaveSlot].address && std::find(order.begin(),order.end(),kLayoutSaveSlot)==order.end()) {
        order.push_back(kLayoutSaveSlot);++added;
    }
    if(g_slots[kGridPersistSlot].address && std::find(order.begin(),order.end(),kGridPersistSlot)==order.end()) {
        order.push_back(kGridPersistSlot);++added;
    }
    if(g_slots[kDartColumnsSlot].address && std::find(order.begin(),order.end(),kDartColumnsSlot)==order.end()) {
        order.push_back(kDartColumnsSlot);++added;
    }
    if ((__atomic_load_n(&hc_native_columns_request, __ATOMIC_ACQUIRE) & 1u)
        && g_slots[kNativeColumnsSlot].address &&
        std::find(order.begin(), order.end(), kNativeColumnsSlot) == order.end()) {
        order.push_back(kNativeColumnsSlot); ++added;
    }
    const bool icons_requested=g_icon_scale_requested.load(std::memory_order_acquire);
    const auto pending=[](const auto& slot){return nhk::slot_has_pending(slot);};
    const auto icons=home_layout::append_icon_slots(g_slots,order,kIconRenderSlotBase,6,icons_requested,pending);
    const auto progress=home_layout::append_icon_slots(g_slots,order,kProgressIconSlotBase,4,icons_requested,pending);
    added+=icons+progress;
    if(g_slots[kFolderIconScaleSlot].address&&std::find(order.begin(),order.end(),kFolderIconScaleSlot)==order.end()) {
        order.push_back(kFolderIconScaleSlot);++added;
    }
    for(size_t i=kFolderAnimScaleSlotBase;i<kWidgetScaleSlot+kWidgetScaleSlotCount;++i)
        if(g_slots[i].address&&std::find(order.begin(),order.end(),i)==order.end()){order.push_back(i);++added;}
    for(size_t i=kFolderReturnScaleSlotBase;i<kFolderReturnScaleSlotBase+2;++i)
        if(g_slots[i].address&&std::find(order.begin(),order.end(),i)==order.end()){order.push_back(i);++added;}
    for(size_t i=kFolderPreviewReturnSlotBase;i<kFolderPreviewReturnSlotBase+3;++i)
        if(g_slots[i].address&&std::find(order.begin(),order.end(),i)==order.end()){order.push_back(i);++added;}
    for(size_t i=kDockPositionSlotBase;i<kDockPositionSlotBase+2;++i)
        if(g_slots[i].address&&std::find(order.begin(),order.end(),i)==order.end()){order.push_back(i);++added;}
    for(size_t i=kInfiniteSlotBase;i<kInfiniteSlotBase+kInfiniteSlotCount;++i)
        if(g_slots[i].address&&std::find(order.begin(),order.end(),i)==order.end()){order.push_back(i);++added;}
    // Keep transparent observers installed: switches and action assignments are live snapshots.
    for(size_t i : {kWorkspaceDoublePolicySlot,kWorkspaceDoubleCallbackSlot})
        if(g_slots[i].address&&std::find(order.begin(),order.end(),i)==order.end()){order.push_back(i);++added;}
    if(g_workspace_status_bound)for(unsigned i=0;i<3;++i){size_t index=kWorkspaceStatusSlotBase+i;
        if(g_slots[index].address&&std::find(order.begin(),order.end(),index)==order.end()){order.push_back(index);++added;}}
    for (size_t index : {kHomeTouchSlot,kBackTouchSlot,kWorkspaceSceneSlot})
        if(g_slots[index].address && std::find(order.begin(),order.end(),index)==order.end()) {
            order.push_back(index);++added;
        }

    if (g_slots[kDockEditSlot].address && std::find(order.begin(),order.end(),kDockEditSlot)==order.end()) {
        order.push_back(kDockEditSlot); ++added;
    }
    if(g_big_folder_size_bound)for(size_t i=0;i<7;++i){const size_t index=kBigFolderSizeSlotBase+i;
        if(std::find(order.begin(),order.end(),index)==order.end()){order.push_back(index);++added;}}
    if (g_folder_preview_bound) for (size_t i = 0; i < 7; ++i) {
        const size_t index = kFolderPreviewSlotBase + i;
        if (std::find(order.begin(), order.end(), index) == order.end()) { order.push_back(index); ++added; }
    }
    if (g_folder_probe_bound) {
        const size_t index = kFolderProbeSlot;
        if (std::find(order.begin(), order.end(), index) == order.end()) { order.push_back(index); ++added; }
    }
    if (g_grid_autofit_bound) for (size_t i = 0; i < 2; ++i) {
        const size_t index = kGridAutofitSlotBase + i;
        if (std::find(order.begin(), order.end(), index) == order.end()) { order.push_back(index); ++added; }
    }
    if (g_folder_layout_bound) for (size_t i = 0; i < 8; ++i) {
        if(!(g_folder_layout_slot_mask&(1u<<i)))continue;
        const size_t index = kFolderLayoutSlotBase + i;
        if (std::find(order.begin(), order.end(), index) == order.end()) { order.push_back(index); ++added; }
    }
    if (g_gadget_bound) for (unsigned i = 0; i < 3; ++i) {
        const size_t slot = kGadgetBridgeSlot + i;
        if (std::find(order.begin(), order.end(), slot) == order.end()) {
            order.push_back(slot); ++added;
        }
    }
    if (g_title_custom_bound && std::find(order.begin(), order.end(), kTitleCustomSlot) == order.end()) {
        order.push_back(kTitleCustomSlot);
        order.push_back(kCustomTitleDrawerSlot);
        ++added;
    }
    if (g_title_hide_bound) {
        for (size_t index : {kTitlePrefixSlot, kTitleFolderNewSlot, kTitleLightSlot}) {
            if (std::find(order.begin(), order.end(), index) == order.end()) {
                order.push_back(index);
                ++added;
            }
        }
    }
    if (g_desktop_title_bound
        && std::find(order.begin(), order.end(), kDesktopTitleSlot) == order.end()) {
        order.push_back(kDesktopTitleSlot);
        order.push_back(kDesktopTitleHeightSlot);
        ++added;
    }
    if (g_drawer_title_bound
        && std::find(order.begin(), order.end(), kDrawerTitleSlot) == order.end()) {
        order.push_back(kDrawerTitleSlot);
        order.push_back(kDrawerTitleHeightSlot);
        ++added;
    }
    if (g_title_color_bound
        && std::find(order.begin(), order.end(), kTitleColorSlot) == order.end()) {
        order.push_back(kTitleColorSlot);
        ++added;
    }
    for(size_t slot : {kFolderTitleColorSlot,kFolderTitleScaleSlot}) {
        if(g_slots[slot].address && std::find(order.begin(),order.end(),slot)==order.end()) {
            order.push_back(slot);++added;
        }
    }
    for (size_t index = 0; index < g_knobs.size(); ++index) {
        KnobRuntime &knob = g_knobs[index];
        if (!knob.hook_mode || knob.hook_address == 0) continue;
        const size_t owned_slot = kKnobHookSlotBase + index;
        if (knob.hook_armed) {
            if (std::find(order.begin(), order.end(), owned_slot) == order.end()) order.push_back(owned_slot);
            continue;
        }
        // `prime_home_layout_knobs` can bind before the worker initializes generic pointers.
        // Choose the specialized entry at the final slot assignment, not only during binding.
        if (index == 5 && knob.symbol == "Workspace._createIndicator") {
            knob.hook_entry = reinterpret_cast<void *>(hc_layout_capsule_entry);
        }
        if (index == 2 && knob.symbol == "GridCellDelegate.performLayout") {
            knob.hook_entry = reinterpret_cast<void *>(hc_layout_workspace_entry);
        }
        if (index == 3 && knob.symbol == "GridOccupiedCellDelegate.performLayout") {
            knob.hook_entry = reinterpret_cast<void *>(hc_layout_workspace_occupied_entry);
        }
        if (index == 4 && knob.symbol == "HotSeatLayoutDelegate.cellLayout") {
            knob.hook_entry = reinterpret_cast<void *>(hc_layout_hotseat_horizontal_entry);
        }
        if (index == 2 && knob.symbol == "Container.build") {
            knob.hook_entry = reinterpret_cast<void *>(hc_layout_container_probe_entry);
        }
        if (index == 6 && knob.symbol == "LauncherIndicatorState._buildScreenIndicator") {
            knob.hook_entry = reinterpret_cast<void *>(hc_layout_indicator_policy_entry);
        }
        if (index == 7 && knob.symbol == "LauncherIndicatorState._showIndicator") {
            knob.hook_entry = reinterpret_cast<void *>(hc_layout_indicator_slide_only_entry);
        }
        const size_t slot = kKnobHookSlotBase + index;
        if (!home_layout::prepare_layout_slot(g_slots[slot],
                Slot{knob.hook_address, knob.hook_entry, knob.hook_original, knob.hook_source, knob.hook_words},
                nhk::slot_has_pending(g_slots[slot]))) continue;
        if (std::find(order.begin(), order.end(), slot) == order.end()) order.push_back(slot);
        knob.hook_armed = true;
        ++added;
    }
    /*
     * The page-dot companion rides its own slot. It is armed from the same call so the two indicator
     * targets install or fail together - a desktop that shows the capsule and page-dots from the same
     * knob is only coherent if both hooks are live.
     */
    if (hc_layout_dart_IndicatorDot_address != 0 && !hc_layout_dart_IndicatorDot_armed) {
        auto& slot = g_slots[kIndicatorDotSlot];
        if (home_layout::prepare_layout_slot(slot,
                Slot{hc_layout_dart_IndicatorDot_address,
                     reinterpret_cast<void *>(hc_layout_indicator_edit_result_entry),
                     &hc_layout_dart_IndicatorDot_original, hc_layout_dart_IndicatorDot_source,
                     hc_layout_dart_IndicatorDot_words}, nhk::slot_has_pending(slot))) {
            hc_layout_dart_IndicatorDot_armed = true;
            ++added;
        }
    }
    if (hc_layout_dart_IndicatorDot_armed
        && std::find(order.begin(), order.end(), kIndicatorDotSlot) == order.end()) {
        order.push_back(kIndicatorDotSlot);
    }
    for (size_t i = 0; i < 5; ++i) {
        const size_t index = kFolderGeometrySlotBase + i;
        if (g_slots[index].address != 0
            && std::find(order.begin(), order.end(), index) == order.end()) {
            order.push_back(index);
            ++added;
        }
    }
    for (size_t i = 0; i < 2; ++i) {
        const size_t index = kDropGeometrySlotBase + i;
        if (g_slots[index].address != 0
            && std::find(order.begin(), order.end(), index) == order.end()) {
            order.push_back(index);
            ++added;
        }
    }
    return added;
}

/*
 * Publish the hook delta only after its slot is installed: a knob whose hook was refused keeps a zero
 * delta and a cleared enable flag, so the launcher behaves exactly as unpatched.
 */
void publish_indicator_dot_delta();

// Always clear the stored scalar as well as the gate. A concurrent original build
// may already have observed the previous enabled byte when a setting is disabled.
static int requested_knob_delta(const home_layout::KnobConfig &config) {
    return config.enabled ? config.delta_dp : 0;
}

static size_t publish_knob_range(size_t first, size_t last, bool folder_ready, bool drop_ready) {
    const bool workspace_ready=nhk::slot_ready(g_slots[kKnobHookSlotBase+2])
        &&nhk::slot_ready(g_slots[kKnobHookSlotBase+3]);
    size_t live = 0;
    for (size_t index = first; index < last; ++index) {
        KnobRuntime &knob = g_knobs[index];
        if (!knob.hook_mode || knob.hook_enabled == nullptr || knob.hook_delta == nullptr) continue;
        const int delta = knob.delta_dp.load(std::memory_order_relaxed);
        double margin = 0;
        const bool absolute_margin = index == 0 && home_layout::hotseat_margin_value(
            knob.requested.load(std::memory_order_relaxed), delta, margin);
        // Once the complete folder bank is available, also observe stock (zero
        // inset) layouts. Otherwise off/on can reuse a stale rendered margin.
        const bool workspace_active = (index == 2 || index == 3)
            && (folder_ready || drop_ready || g_knobs[2].delta_dp.load(std::memory_order_relaxed) != 0
            || g_knobs[3].delta_dp.load(std::memory_order_relaxed) != 0
            || g_knobs[4].delta_dp.load(std::memory_order_relaxed) != 0);
        if (((index==2||index==3)&&!workspace_ready)
            || (index == 0 ? !absolute_margin : (!workspace_active && delta == 0)) || !knob.hook_armed
            || !nhk::slot_ready(g_slots[kKnobHookSlotBase + index])) {
            __atomic_store_n(knob.hook_delta, uint64_t{0}, __ATOMIC_RELEASE);
            __atomic_store_n(knob.hook_enabled, uint8_t{0}, __ATOMIC_RELEASE);
            continue;
        }
        // The slider is in the user's units; the accessor is not always, so the gain is what makes a
        // step read the way the label says (see kKnobDeltaGain).
        const double value = absolute_margin ? margin : static_cast<double>(delta) * kKnobDeltaGain[index];
        uint64_t bits = 0;
        std::memcpy(&bits, &value, sizeof(bits));
        __atomic_store_n(knob.hook_delta, bits, __ATOMIC_RELEASE);
        __atomic_store_n(knob.hook_enabled, uint8_t{1}, __ATOMIC_RELEASE);
        ++live;
    }
    return live;
}

static bool publish_dock_position() {
    const bool ready=nhk::slot_ready(g_slots[kDockPositionSlotBase])
        &&nhk::slot_ready(g_slots[kDockPositionSlotBase+1]);
    __atomic_store_n(&hc_dock_position_enabled,uint32_t(ready
        &&g_dock_horizontal_delta.load(std::memory_order_acquire)!=0),__ATOMIC_RELEASE);
    return ready;
}

static void publish_icon_dimensions() {
    __atomic_store_n(&hc_icon_render_enabled,
        uint32_t(nhk::slot_ready(g_slots[kIconRenderSlotBase])&&nhk::slot_ready(g_slots[kIconRenderSlotBase+1])
        &&hc_icon_width_original&&hc_icon_height_original
        &&nhk::slot_ready(g_slots[kIconRenderSlotBase+2])&&nhk::slot_ready(g_slots[kIconRenderSlotBase+3])
        &&hc_desktop_icon_width_original&&hc_desktop_icon_height_original
        &&nhk::slot_ready(g_slots[kIconRenderSlotBase+4])&&nhk::slot_ready(g_slots[kIconRenderSlotBase+5])
        &&hc_dock_icon_width_original&&hc_dock_icon_height_original),__ATOMIC_RELEASE);
}

static void publish_folder_dimensions() {
    __atomic_store_n(&hc_folder_icon_scale_enabled,uint32_t(nhk::slot_ready(g_slots[kFolderIconScaleSlot])
        &&hc_folder_icon_scale_original),__ATOMIC_RELEASE);
    __atomic_store_n(&hc_medium_folder_ready,uint32_t(nhk::slot_ready(g_slots[kMediumFolderSlotBase])
        &&nhk::slot_ready(g_slots[kMediumFolderSlotBase+1])&&nhk::slot_ready(g_slots[kFolderIconScaleSlot])),__ATOMIC_RELEASE);
}

static void publish_widget_scale() {
    bool widget_ready=g_runtime_features.widget&& !g_runtime_features.widget->builders.empty();
    if(widget_ready)for(size_t i=0;i<g_runtime_features.widget->builders.size();++i)
        widget_ready&=nhk::slot_ready(g_slots[kWidgetScaleSlot+i])&&hc_widget_scale_originals[i];
    __atomic_store_n(&hc_widget_scale_enabled,uint32_t(widget_ready),__ATOMIC_RELEASE);
}

size_t publish_hooks() {
    const bool infinite_ready=nhk::slot_ready(g_slots[kInfiniteSlotBase])&&nhk::slot_ready(g_slots[kInfiniteSlotBase+1])
        &&hc_infinite_originals[0]&&hc_infinite_originals[1]
        &&(!g_infinite_routing.plan.wrapped_spring
            || (nhk::slot_ready(g_slots[kInfiniteSlotBase+2])&&hc_infinite_originals[2]));
    g_infinite_ready.store(infinite_ready,std::memory_order_release);
    // Once installed, entries clear an old transaction even while disabled.
    // A spring already authorized by its release completes that same snapshot.
    // Cold disabled features have no slots; unrelated spring callers bypass C.
    __atomic_store_n(&hc_infinite_enabled,uint8_t(infinite_ready),__ATOMIC_RELEASE);
    (void)publish_dock_position();
    publish_dock_title_model();
    __atomic_store_n(&hc_dart_columns_ready,
        nhk::slot_ready(g_slots[kDartColumnsSlot])&&nhk::slot_ready(g_slots[kGridPersistSlot])
        &&nhk::slot_ready(g_slots[kLayoutSaveSlot])?1u:0u,__ATOMIC_RELEASE);
    bool status_ready=g_workspace_status_bound;
    for(unsigned i=0;i<3;++i)if(g_slots[kWorkspaceStatusSlotBase+i].address)
        status_ready &= nhk::slot_ready(g_slots[kWorkspaceStatusSlotBase+i]);
    hc_workspace_scene_ready(nhk::slot_ready(g_slots[kWorkspaceSceneSlot])&&status_ready);
    hc_workspace_gestures_ready(nhk::slot_ready(g_slots[kWorkspaceDoublePolicySlot])
        &&nhk::slot_ready(g_slots[kWorkspaceDoubleCallbackSlot]));
    bool big_ready=g_big_folder_size_bound;
    for(unsigned i=0;i<7;++i)big_ready &= nhk::slot_ready(g_slots[kBigFolderSizeSlotBase+i]);
    big_ready &= nhk::slot_ready(g_slots[kKnobHookSlotBase+2]) && nhk::slot_ready(g_slots[kKnobHookSlotBase+3]);
    __atomic_store_n(&hc_big_folder_size_enabled,big_ready?1u:0u,__ATOMIC_RELEASE);
    bool preview_ready = g_folder_preview_bound;
    for (size_t i = 0; i < 7; ++i) preview_ready &= nhk::slot_ready(g_slots[kFolderPreviewSlotBase + i]);
    __atomic_store_n(&hc_folder_preview_enabled, uint32_t(preview_ready
        && folder_preview_requested(__atomic_load_n(&hc_folder_layout_requested, __ATOMIC_ACQUIRE))), __ATOMIC_RELEASE);
    __atomic_store_n(&hc_folder_probe_enabled,
        uint32_t(g_folder_probe_bound && nhk::slot_ready(g_slots[kFolderProbeSlot])
            && folder_preview_requested(__atomic_load_n(&hc_folder_layout_requested, __ATOMIC_ACQUIRE))), __ATOMIC_RELEASE);
    bool autofit_ready = g_grid_autofit_bound;
    for (size_t i = 0; i < 2; ++i) autofit_ready &= nhk::slot_ready(g_slots[kGridAutofitSlotBase + i]);
    __atomic_store_n(&hc_grid_autofit_ready, autofit_ready ? 1u : 0u, __ATOMIC_RELEASE);
    bool folder_layout_ready = g_folder_layout_bound;
    for (size_t i = 0; i < 8; ++i) if(g_folder_layout_slot_mask&(1u<<i))folder_layout_ready &= nhk::slot_ready(g_slots[kFolderLayoutSlotBase + i]);
    __atomic_store_n(&hc_folder_layout_ready, folder_layout_ready ? 1u : 0u, __ATOMIC_RELEASE);
    __atomic_store_n(&hc_gadget_bridge_enabled,
        uint32_t(g_gadget_requested.load(std::memory_order_acquire)
            && nhk::slot_ready(g_slots[kGadgetBridgeSlot])
            && nhk::slot_ready(g_slots[kGadgetBridgeSlot + 1])
            && nhk::slot_ready(g_slots[kGadgetBridgeSlot + 2])), __ATOMIC_RELEASE);
    bool folder_ready = true;
    for (size_t i = 0; i < 5; ++i) folder_ready &= nhk::slot_ready(g_slots[kFolderGeometrySlotBase + i]);
    folder_ready &= nhk::slot_ready(g_slots[kKnobHookSlotBase + 2])
        && nhk::slot_ready(g_slots[kKnobHookSlotBase + 3]);
    const bool drop_ready = nhk::slot_ready(g_slots[kDropGeometrySlotBase])
        && nhk::slot_ready(g_slots[kDropGeometrySlotBase + 1])
        && nhk::slot_ready(g_slots[kKnobHookSlotBase + 2])
        && nhk::slot_ready(g_slots[kKnobHookSlotBase + 3]);
    const size_t live=publish_knob_range(0,g_knobs.size(),folder_ready,drop_ready);
    __atomic_store_n(&hc_layout_dock_horizontal_enabled,uint8_t(
        g_dock_horizontal_delta.load(std::memory_order_acquire)!=0
        && nhk::slot_ready(g_slots[kKnobHookSlotBase+4])),__ATOMIC_RELEASE);
    publish_indicator_dot_delta();
    __atomic_store_n(&hc_layout_folder_enabled, folder_ready ? 1u : 0u, __ATOMIC_RELEASE);
    __atomic_store_n(&hc_layout_drop_enabled, drop_ready ? 1u : 0u, __ATOMIC_RELEASE);
    return live;
}

/* Publish a policy only after all original-code continuations exist. */
void publish_indicator_dot_delta() {
    bool animation_ready=true;
    for(size_t i=kFolderAnimScaleSlotBase;i<kFolderAnimScaleSlotBase+kFolderAnimScaleSlotCount;++i)animation_ready&=nhk::slot_ready(g_slots[i]);
    __atomic_store_n(&hc_folder_anim_scale_enabled,uint32_t(animation_ready&&hc_folder_anim_scale0_original
        &&hc_folder_anim_scale1_original&&hc_folder_anim_scale2_original
        &&hc_folder_anim_scale3_original&&hc_folder_anim_scale4_original),__ATOMIC_RELEASE);
    bool recent_ready=false;
    const auto recent=std::atomic_load_explicit(&g_recent_routing,std::memory_order_acquire);
    if(recent){recent_ready=!recent->plan.sites.empty();
        for(size_t i=0;i<recent->plan.sites.size();++i)recent_ready&=nhk::slot_ready(g_slots[kRecentSlotBase+i])&&hc_recent_originals[i];}
    g_recent_ready.store(recent_ready,std::memory_order_release);
    hc_recents_close_haptic_ready(recent_ready&&recent&&bool(recent->plan.close_haptic));
    g_drawer_search_ready.store(nhk::slot_ready(g_slots[kDrawerSearchSlot])&&nhk::slot_ready(g_slots[kDrawerSearchSlot+1])&&hc_drawer_originals[0]&&hc_drawer_originals[1],std::memory_order_release);
    g_prestart_ready.store(nhk::slot_ready(g_slots[kPrestartSlot])&&hc_prestart_original,std::memory_order_release);
    g_report_ready.store(nhk::slot_ready(g_slots[kReportSlot])&&hc_report_original,std::memory_order_release);
    g_shortcuts_ready.store(nhk::slot_ready(g_slots[kShortcutManagementSlot])&&hc_shortcuts_original,std::memory_order_release);
    const auto haptic_plan=std::atomic_load_explicit(&g_recents_haptic_routing,std::memory_order_acquire);
    bool haptic_ready=bool(haptic_plan)&&haptic_plan->site_mask;
    if(haptic_plan)for(size_t i=0;i<7;++i)if(haptic_plan->site_mask&(1u<<i))
        haptic_ready&=nhk::slot_ready(g_slots[kRecentsHapticSlotBase+i])&&hc_recentshaptic_originals[i];
    hc_recents_haptic_ready(haptic_ready);
    publish_widget_scale();
    publish_folder_dimensions();
    const uint32_t live[]={__atomic_load_n(&hc_folder_anim_scale_enabled,__ATOMIC_ACQUIRE),
        __atomic_load_n(&hc_widget_scale_enabled,__ATOMIC_ACQUIRE),
        __atomic_load_n(&hc_folder_icon_scale_enabled,__ATOMIC_ACQUIRE)};
    constexpr const char* features[]={"folder_close_animation","widget_scale","folder_scale"};
    for(unsigned i=0;i<3;++i)if(g_scale_live_diagnostic[i].exchange(live[i],std::memory_order_relaxed)!=live[i])
        __android_log_print(live[i]?ANDROID_LOG_INFO:ANDROID_LOG_WARN,kTag,
            "feature=%s hooks=%s; requested switches/percentages are reported separately",
            features[i],live[i]?"active":"inactive (see binding/slot diagnostic)");
    const auto widget_hits=__atomic_load_n(&hc_widget_scale_hits,__ATOMIC_RELAXED);
    const auto widget_bits=__atomic_load_n(&hc_widget_scale_bits,__ATOMIC_ACQUIRE);
    const bool widget_observed=widget_bits==0x3ff0000000000000ULL
        ||__atomic_load_n(&hc_widget_scale_applied_bits,__ATOMIC_ACQUIRE)==widget_bits;
    if(widget_hits&&widget_observed&&g_widget_scale_last.exchange(widget_bits,std::memory_order_relaxed)!=widget_bits
        &&g_widget_scale_reports.fetch_add(1,std::memory_order_relaxed)<16) {
        double factor=1;std::memcpy(&factor,&widget_bits,sizeof(factor));
        __android_log_print(ANDROID_LOG_INFO,kTag,
            "widget scale runtime factor=%.4f state=common-observer-wrapper hits=%llu applied=%llu; bounded nursery allocation",
            factor,static_cast<unsigned long long>(widget_hits),
            static_cast<unsigned long long>(__atomic_load_n(&hc_widget_scale_applied,__ATOMIC_RELAXED)));
    }
    publish_icon_dimensions();
    bool progress_ready=true;
    const uint32_t return_ready=nhk::slot_ready(g_slots[kFolderReturnScaleSlotBase])
        &&nhk::slot_ready(g_slots[kFolderReturnScaleSlotBase+1])
        &&hc_folder_return_width_original&&hc_folder_return_height_original
        &&__atomic_load_n(&hc_icon_render_enabled,__ATOMIC_ACQUIRE);
    const uint32_t return_previous=__atomic_exchange_n(&hc_folder_return_scale_enabled,return_ready,__ATOMIC_ACQ_REL);
    if(return_previous!=return_ready)__android_log_print(return_ready?ANDROID_LOG_INFO:ANDROID_LOG_WARN,kTag,
        "feature=folder_app_return_scale hooks=%s",return_ready?"active":"inactive");
    bool preview_ready=true;
    for(unsigned i=0;i<3;++i)preview_ready&=nhk::slot_ready(g_slots[kFolderPreviewReturnSlotBase+i])&&hc_folder_preview_originals[i];
    const auto preview_previous=__atomic_exchange_n(&hc_folder_preview_return_enabled,uint32_t(preview_ready),__ATOMIC_ACQ_REL);
    if(preview_previous!=preview_ready)__android_log_print(preview_ready?ANDROID_LOG_INFO:ANDROID_LOG_WARN,kTag,
        "feature=folder_preview_return hooks=%s source=selected-preview-geometry",preview_ready?"active":"inactive");
    for(size_t i=kProgressIconSlotBase;i<kProgressIconSlotBase+4;++i)progress_ready &= nhk::slot_ready(g_slots[i]);
    __atomic_store_n(&hc_progress_icon_enabled,uint32_t(progress_ready
        &&hc_progress_icon_width_original&&hc_progress_icon_height_original
        &&hc_progress_dock_width_original&&hc_progress_dock_height_original),__ATOMIC_RELEASE);
    const int mode = g_knobs[6].delta_dp.load(std::memory_order_relaxed);
    const bool ready = nhk::slot_ready(g_slots[kKnobHookSlotBase + 6])
        && nhk::slot_ready(g_slots[kKnobHookSlotBase + 7]) && nhk::slot_ready(g_slots[kIndicatorDotSlot])
        && hc_layout_dart_SearchBarMargin_original != nullptr
        && hc_layout_dart_SearchBarWidth_original != nullptr && hc_layout_dart_IndicatorDot_original != nullptr;
    const uint32_t applied = ready && mode >= 0 && mode <= 2 ? static_cast<uint32_t>(mode) : 0u;
    const uint32_t previous = __atomic_exchange_n(&hc_layout_indicator_mode, applied, __ATOMIC_ACQ_REL);
    if (previous != applied) __android_log_print(ANDROID_LOG_INFO, kTag,
        "layout indicator policy published requested=%d mode=%u registered=%d", mode, applied, ready ? 1 : 0);

}

/*
 * Write every requested delta into the captured object.
 *
 * The launcher owns the field and can rewrite it at any time (rotation, density change, a settings
 * change that rebuilds the config), so the write is self-healing: the launcher's own value is
 * remembered as `base`, and a field that no longer carries `base + applied_delta` is treated as a
 * fresh launcher value. Switching a knob off stops writing, which leaves the launcher's own value in
 * place.
 */
/*
 * Field-write telemetry, read out by the worker's periodic line.
 *
 * `applied` counts the fields we put at the wanted value, `same` counts the calls that found the
 * field already carrying it, and `refused` counts the backstop rejections. `same` is the only
 * in-process proof that a write landed *and persisted*: the launcher rewrites these fields whenever
 * it rebuilds the config, so a field that still holds our value on a later call can only be ours.
 * Without it, "the write landed but nothing consumed it" and "the write never landed" look the same
 * from outside - which is exactly the ambiguity that stalled the previous round.
 *
 * Plain counters written from the Dart thread inside the trampoline, like the capture hit counters.
 */
uint64_t hc_layout_field_writes_applied = 0;
uint64_t hc_layout_field_writes_same = 0;
uint64_t hc_layout_field_writes_refused = 0;

size_t apply_knob_fields() {
    const uintptr_t config = static_cast<uintptr_t>(hc_layout_config_object);
    const uintptr_t dock = static_cast<uintptr_t>(hc_layout_dock_object);
    const uint64_t heap = hc_layout_heap_base;
    size_t applied = 0;
    for (KnobRuntime &knob : g_knobs) {
        const uint32_t packed = knob.path.load(std::memory_order_acquire);
        if (packed == 0) continue;
        const int delta = knob.delta_dp.load(std::memory_order_relaxed);
        const uint8_t object = packed & 0xFFu;
        const int off0 = static_cast<int>((packed >> 8) & 0xFFu) - 1;
        const int off1 = static_cast<int>((packed >> 16) & 0xFFFFu);
        uintptr_t base_object = object == 1 ? config : dock;
        if (base_object == 0) continue;
        uintptr_t target = base_object;
        if (off0 >= 0) {
            if (heap == 0) continue;
            uint32_t compressed = 0;
            std::memcpy(&compressed, reinterpret_cast<const void *>(target + off0), 4);
            if (compressed == 0) continue;
            target = static_cast<uintptr_t>(compressed) + (heap << 32);
        }
        auto *field = reinterpret_cast<double *>(target + off1);
        const double current = *field;
        if (delta == 0) {
            // Switched off: remember the launcher's own value and leave the field alone.
            knob.pristine = current;
            knob.pristine_valid = true;
            continue;
        }
        if (!knob.pristine_valid) {
            knob.pristine = current;
            knob.pristine_valid = true;
        }
        const double wanted = knob.pristine + static_cast<double>(delta);
        /*
         * Backstop. Every legitimate request is bounded by the settings page's dp range times the
         * display density, so a value outside this window means the field is not what it was assumed
         * to be - refuse it instead of letting one bad write take the launcher's layout out.
         */
        if (!(wanted > -4000.0 && wanted < 4000.0)) {
            ++hc_layout_field_writes_refused;
            continue;
        }
        if (current == wanted) {
            ++hc_layout_field_writes_same;
            ++applied;
            continue;
        }
        *field = wanted;
        ++hc_layout_field_writes_applied;
        ++applied;
    }
    return applied;
}

/*
 * Caller histogram: which Dart functions ask for the config while the desktop lays out. Calibration
 * only - it turns "the geometry is computed somewhere in here" into a concrete list of functions to
 * hook, without guessing. Fixed-size and lock-free; a collision just replaces a sample.
 */
constexpr size_t kCallerSlots = 256;
uint64_t g_caller_key[kCallerSlots] = {};
uint32_t g_caller_count[kCallerSlots] = {};

void hc_layout_record_caller(uintptr_t caller) {
    if (caller == 0) return;
    const size_t slot = (caller >> 2) & (kCallerSlots - 1);
    if (g_caller_key[slot] != caller) {
        g_caller_key[slot] = caller;
        g_caller_count[slot] = 0;
    }
    ++g_caller_count[slot];
}

/*
 * The trampoline entry point: runs on the Dart thread, inside the launcher's own call, so it must do
 * nothing but a handful of field writes. There is no allocation, no lock and no logging here.
 *
 * Only the trampoline calls this. The background worker deliberately does not: two writers racing on
 * the same self-healing bookkeeping would corrupt `base`, and the trampoline already covers every
 * moment the launcher can read a field.
 */
extern "C" void hc_layout_apply_now(uint64_t config, uintptr_t caller) {
    hc_layout_record_caller(caller);
    (void) config;
    apply_knob_fields();
}

void await_grid_first_render(bool requested) {
    if (!requested) return;
    // The loader must be able to acquire g_loader_priming while Dart is being
    // mapped. Holding that lease in locate()/animation discovery used to turn
    // the synchronous loader callback into a no-op, then install row hooks only
    // after GridInfo had cached the stock count. Wait only on this worker and
    // BEFORE acquiring the lease; no loader, property or render thread waits.
    // Retain the ordinary recovery path if this image has no loader callback.
    for (unsigned attempt = 0; attempt < 60
            && !g_first_render_finished.load(std::memory_order_acquire); ++attempt)
        wait_layout_pass(100);
}

void *worker(void *) {
    for (unsigned retry = 0; !settle_scalar_pending(); ++retry) {
        // Keep this existing worker alive: exhausting the normal startup-attempt
        // budget must never discard an outstanding RX/rollback obligation.
        if (retry == 0) __android_log_print(ANDROID_LOG_WARN,kTag,
            "layout scalar write pending; retry retained");
        delay_ms(retry < 4 ? 1500 : 30000);
    }
    /*
     * Named for field triage. The audit that produced this worker's power fix could not attribute
     * this loop to anything: it saw five unnamed threads in the launcher and no way to tell which
     * one was ours, which is the difference between "the loop does not run" and "the loop runs but
     * says nothing". One line costs less than that investigation did.
     */
    (void) pthread_setname_np(pthread_self(), "hc-home-layout");
    const auto service_back_regions = [] {
        const auto now = monotonic_ms();
        discover_back_regions(now);
        maintain_back_regions(now);
    };
    home_layout::Config config;
    bool queried = false;
    for (int attempt = 0; attempt < 20; ++attempt) {
#ifndef HYPERCEILER_HYOS_BACKEND
        // A direct preference publish can be ready before the layout Binder.
        if (g_live_back_config.load(std::memory_order_acquire) != 0
            && back_gesture_config() != kStockBackConfig
            && !g_back_regions_ready.load(std::memory_order_acquire)
            && !g_loader_priming.test_and_set(std::memory_order_acquire)) {
            service_back_regions();
            g_loader_priming.clear(std::memory_order_release);
        }
#endif
        // Give a coalesced provider write (150 ms) the first two existing
        // worker intervals. No extra wait on a live reply or in loader callbacks.
        const auto mode = attempt < 2 ? home_layout::ConfigQuery::startup_live
                                      : home_layout::ConfigQuery::current;
        if (home_layout::query_config(config, mode)) { queried = true; break; }
        if (g_library_load_notified.load(std::memory_order_acquire)
            && home_layout::query_bootstrap_config(config)) {
            queried = true;
            g_library_load_notified.store(false, std::memory_order_release);
            break;
        }
        wait_layout_pass(100);
    }
    hc_recents_haptic_refresh();
    hc_native_context_refresh();
    hc_native_provider_refresh();
    hc_recent_cards_refresh();
    if (queried) {
        sync_title_config(config);
        if(!config.dock_show_title)(void)sync_dock_titles(false);
    }
    if (!queried && !kDockEditPolicy && back_gesture_config() == kStockBackConfig
        && g_dock_title_requested.load(std::memory_order_acquire) != 1
        && g_title_desktop_sp.load(std::memory_order_acquire) == 12
        && g_title_drawer_sp.load(std::memory_order_acquire) == 12
        && g_title_color.load(std::memory_order_acquire) == home_title::kDefaultColor
        && !__atomic_load_n(&hc_title_hide_new_install, __ATOMIC_ACQUIRE)
        && !__atomic_load_n(&hc_title_custom_enabled, __ATOMIC_ACQUIRE)) {
        __android_log_print(ANDROID_LOG_WARN, kTag,
            "layout config unavailable; leaving launcher unmodified");
        return attempt_finished();
    }
    await_grid_first_render(queried && (config.grid_enabled || config.tweaks.hotseat_unlimited
        || config.knobs[6].enabled || config.knobs[7].enabled));
    // General discovery belongs to this worker. The loader's first-use pass
    // precedes it and uses the same lease without competing with a cold scan.
    // The same lease covers pending cleanup and worker bank setup.
    while (g_loader_priming.test_and_set(std::memory_order_acquire)) delay_ms(25);
    struct SetupLease {
        bool held=true;
        void release(){if(held){held=false;g_loader_priming.clear(std::memory_order_release);}}
        ~SetupLease(){release();}
    } setup_lease;
    // A new worker attempt must not replace a slot with an outstanding backend
    // or write obligation. Retry known cleanup using the existing attempt path.
    for (size_t index = 0; index < g_slots.size(); ++index) {
        if (index == kBackGestureSlot || index == kBackWindowSlot || index == kShortcutMenuSlot
                || index == kShareApkSlot || index == kFreeformShortcutSlot
                || index == kShareApkClickSlot || index == kFreeformShortcutClickSlot) continue;
        auto &slot = g_slots[index];
        if (nhk::slot_has_pending(slot) && !nhk::settle_slot_pending(slot, slot_host())) {
            __android_log_print(ANDROID_LOG_WARN, kTag,
                "layout pending slot retained; rebuild deferred address=%p",
                reinterpret_cast<void *>(slot.address));
            return attempt_finished();
        }
    }
    auto sync_requested = [&]() {
        bool any = false;
        for (size_t index = 0; index < HC_LAYOUT_KNOB_COUNT; ++index) {
            const bool enabled = config.knobs[index].enabled;
            g_knobs[index].requested.store(enabled, std::memory_order_relaxed);
            g_knobs[index].delta_dp.store(requested_knob_delta(config.knobs[index]),
                std::memory_order_relaxed);
            any = any || enabled;
        }
        return any;
    };
    bool any_knob = sync_requested();
    /*
     * Stage-one probe: hook the workspace top padding accessor and change nothing.
     *
     * It answers the questions a value change cannot: is the hook itself stable, how often is the
     * function called, what does the launcher really return, and which Dart function is asking. Only
     * after that is a value change worth trying - and only a tiny one.
     */
    char probe_top[PROP_VALUE_MAX] = {};
    const bool top_probe =
        __system_property_get("debug.hyperceiler.layout.probe_top", probe_top) > 0
        && probe_top[0] == '1';
    if (top_probe) {
        g_knobs[2].hook_mode = true;
        g_knobs[2].symbol = "GridSizeCalRules.stableWorkspaceCellPaddingTop";
        g_knobs[2].delta_dp.store(0, std::memory_order_relaxed);
        /* Minimal stub: proves whether the hook itself can run here at all. */
        g_knobs[2].hook_entry = reinterpret_cast<void *>(hc_layout_passthrough_entry);
        g_knobs[2].hook_original = &hc_layout_passthrough_original;
    }

    /*
     * Whether any code-patch feature (the tweaks half of the panel) asked for something. The gate
     * below used to check only the grid and the knobs, so a desktop with only, say, the icon scale
     * enabled pushed no config at all: every tweaks feature silently read as "not enabled" no
     * matter what the page said - which is exactly how "folder columns / icon scale do nothing"
     * presented on a live device. The tweaks pipeline consumes this same Config, so its ask
     * belongs in this gate, not after it.
     */
    const bool any_tweak = config.tweaks.folder_enabled || config.tweaks.pad_enabled
        || config.tweaks.fold_enabled || config.tweaks.icon_scale_enabled
        || config.object_scales[0].enabled || config.object_scales[1].enabled || config.object_scales[2].enabled
        || config.object_scales[3].enabled || config.object_scales[4].enabled
        || config.recent.requested() || (config.policies&home_layout::kDismissAnimationPolicy) || config.drawer_hide_search || config.dock_horizontal!=0 || config.infinite_scroll
        || shortcut_actions_requested(config)
        || hyperceiler_home_prestart_disabled() || hc_recents_haptic_enabled()
        || config.tweaks.recents_hide_clear || config.tweaks.recents_no_clear
        || config.tweaks.animation_open_enabled || config.tweaks.animation_recents_enabled
        || config.tweaks.hotseat_unlimited || config.widget_allow_move || config.folder_auto_close || config.dock_show_title
        || back_gesture_config() != kStockBackConfig
        || config.back_gesture.height != 60 || config.back_gesture.width != 100
        || config.folder.full_width || config.folder.title_center
        || nhk::source_words_owned(g_dock_title_words);
    if (!kDockEditPolicy && !config.grid_enabled && !any_knob && !top_probe && !any_tweak
        && g_title_desktop_sp.load(std::memory_order_acquire) == 12
        && g_title_drawer_sp.load(std::memory_order_acquire) == 12
        && g_title_color.load(std::memory_order_acquire) == home_title::kDefaultColor
        && !__atomic_load_n(&hc_title_hide_new_install, __ATOMIC_ACQUIRE)
        && !__atomic_load_n(&hc_title_custom_enabled, __ATOMIC_ACQUIRE)) {
        __android_log_print(ANDROID_LOG_INFO, kTag, "layout preferences disabled; no hooks installed");
        return attempt_finished();
    }
    g_cell_x.store(config.cell_x, std::memory_order_relaxed);
    g_cell_y.store(config.cell_y, std::memory_order_relaxed);
    publish_animation_rate(config.tweaks);
    prime_home_layout_first_render_locked(true);
#ifndef HYPERCEILER_HYOS_BACKEND
    // Only this worker waits, under its existing setup lease. A busy APK
    // mapping must pass the full inventory and source guards on a fresh
    // read. Keep the one-shot primary bank and its normal cleanup policy.
    unsigned image_retries=0;
    home_layout::publish_during_discovery(config,[&]{
        const bool mapped_before_push=bool(g_dart);
        const auto start=monotonic_ms();
        push_tweaks(config);
        const auto end=monotonic_ms();
        if(start&&end>=start)__android_log_print(ANDROID_LOG_INFO,kTag,
            "first-render image push mapped=%d retries=%u duration=%llu ms",
            mapped_before_push,image_retries,static_cast<unsigned long long>(end-start));
    },[&]{
        home_layout::retry_first_mapping(bool(home_layout::requested_insets(config))
            ||home_layout::first_render_scale(config)!=home_layout::EarlyScale::none,[]{
            return !g_dart&&!g_first_render_finished.load(std::memory_order_acquire);
        },[&]{
            ++image_retries;
            wait_layout_pass(50);
            g_dart_discovery_retry.reset();
            prime_home_layout_first_render_locked(true);
        });
    });
#else
    push_tweaks(config);
#endif
    service_back_regions();
    prime_home_layout_first_render_locked(true);
    std::optional<Located> located;
    for (int attempt = 0; attempt < 60; ++attempt) {
        // A late Dart mapping is discovered and primed here, off the loader and
        // input threads. Keep waiting for it when the Rust image appears first.
        if (attempt != 0) service_back_regions();
        if(!g_first_render_finished.load(std::memory_order_acquire))prime_home_layout_first_render_locked(true);
        located = locate();
        if (located) break;
        if (g_library_load_notified.exchange(false, std::memory_order_acq_rel)) continue;
        wait_layout_pass(100);
    }
    if (!located) {
        /*
         * The geometry sites are only the first two slots (the grid cell replacements). A launcher
         * build whose xref sites moved costs the grid knobs, not the whole worker: the hook-mode
         * knobs below are symbol-resolved against the same image and can still bind, which is
         * exactly what a probe run on a moved launcher needs. The 6309→7654-260904 rollback hit
         * this: tweaks patches landed (they are symbol-named) while the worker quit here and the
         * probe hooks never armed.
         */
        __android_log_print(ANDROID_LOG_WARN, kTag,
            "layout targets unavailable; continuing with hook knobs only");
    } else {
        g_container_path = located->container_path;
        g_view_begin = located->view_begin;
        g_view_end = located->view_end;
        g_dart_container_path = located->dart_container_path;
        g_dart_view_begin = located->dart_view_begin;
        g_dart_view_end = located->dart_view_end;
    }

    /*
     * Calibration channel, read once per process and gated on `debug.hyperceiler.layout.override=1`.
     *
     * The gate is not cosmetic: `debug.hyperceiler.layout.symbols` / `hook0..7` / `raw0..7` retarget a
     * knob, and while they were read unconditionally a leftover property from an earlier calibration
     * run silently overrode the shipped table - which is exactly how "the settings page does nothing"
     * was produced once already. With the gate, an unset or stale property cannot influence production
     * behaviour at all.
     */
    char debug_gate[PROP_VALUE_MAX] = {};
    const bool debug_channel =
        __system_property_get("debug.hyperceiler.layout.override", debug_gate) > 0
        && debug_gate[0] == '1';
    if (debug_channel) {
        __android_log_print(ANDROID_LOG_WARN, kTag,
            "layout calibration channel is ON; preferences are overridden by debug properties");
        char probe[PROP_VALUE_MAX] = {};
        if (__system_property_get("debug.hyperceiler.layout.probe", probe) > 0
            && probe[0] == '1') {
            for (size_t index = 0; index < g_knobs.size(); ++index) {
                char name[PROP_VALUE_MAX] = {};
                const std::string key = "debug.hyperceiler.layout.probe" + std::to_string(index);
                if (__system_property_get(key.c_str(), name) <= 0) continue;
                if (name[0] != '\0') g_knobs[index].symbol = name;
            }
        } else {
            char value[PROP_VALUE_MAX] = {};
            if (__system_property_get("debug.hyperceiler.layout.symbols", value) > 0) {
                const std::string_view text(value);
                size_t cursor = 0;
                for (size_t index = 0; index < g_knobs.size(); ++index) {
                    const size_t comma = text.find(',', cursor);
                    const std::string_view entry = text.substr(cursor,
                        comma == std::string_view::npos ? std::string_view::npos : comma - cursor);
                    if (!entry.empty()) g_knobs[index].symbol = std::string(entry);
                    if (comma == std::string_view::npos) break;
                    cursor = comma + 1;
                }
            }
        }
        /*
         * `debug.hyperceiler.layout.hook0..hook7` switch a single knob to the hook strategy and name
         * the layout aggregator it should hook. This is the calibration path for the values whose
         * accessor Dart inlines away.
         */
        apply_debug_hook_overrides();
        /*
         * There is deliberately no "write this offset" calibration property here any more. Such a
         * channel was used once to sweep the configuration object for a field, and because it wrote an
         * eight-byte double at offsets that are not all doubles it corrupted the Dart heap: the
         * launcher then died inside libhyper_os_flutter.so on a DartWorker thread. A field path may
         * only ever come from decoding a `ldur d0, [..]` in the launcher's own accessor, which is what
         * bind_knobs does; a free-form offset has no place in a release build.
         */
    }
    /*
     * Unconditional. These pointers used to be filled only inside the calibration branch, so with the
     * channel closed every hook knob had a null `hook_enabled` and `publish_hooks` wrote through it -
     * a null-pointer write on the worker thread, which took the whole launcher process down. Every
     * crash that was blamed on the hook itself was this line.
     */
    init_knob_hooks();

    const auto knob_ready = [](const KnobRuntime &knob) {
        return knob.hook_mode ? knob.hook_address != 0
                              : knob.path.load(std::memory_order_relaxed) != 0;
    };
    const auto all_bound = [&]() {
        return std::all_of(g_knobs.begin(), g_knobs.end(), knob_ready);
    };
    /*
     * Resolve before the desktop computes its layout. The snapshot is mapped shortly before Dart runs
     * its one-time layout, so the wait is short and tight; anything resolved after that layout is only
     * seen once something forces the desktop to lay out again.
     */
    if (any_knob || top_probe) {
        bind_knobs();
    }
    if ((config.tweaks.animation_open_enabled || config.tweaks.animation_recents_enabled
        || config.recent.values[home_layout::RecentConfig::Animation]!=100)
        && located) {
        (void)bind_animation_consumer(*located);
        (void)bind_magic_consumer(*located);
    }

    std::vector<size_t> order;
    if (config.grid_enabled && located && located->x != 0 && located->y != 0) {
        if (!g_slots[0].backend_owned) g_slots[0] = {located->x, reinterpret_cast<void *>(cell_x_replacement), &g_original_x,
            located->x_source, located->x_words};
        if (!g_slots[1].backend_owned) g_slots[1] = {located->y, reinterpret_cast<void *>(cell_y_replacement), &g_original_y,
            located->y_source, located->y_words};
        order.push_back(0);
        order.push_back(1);
    }
    if ((config.tweaks.animation_recents_enabled || config.recent.values[home_layout::RecentConfig::Animation]!=100) && located && located->animation != 0) {
        if (!g_slots[kAnimationHookSlot].backend_owned) g_slots[kAnimationHookSlot] = {located->animation,
            reinterpret_cast<void *>(hc_layout_animation_ratio_entry),
            &hc_layout_animation_ratio_original, located->animation_source,
            located->animation_words};
        order.push_back(kAnimationHookSlot);
        g_animation_hook_armed = true;
    }
    if (config.tweaks.animation_open_enabled && located && located->magic != 0) {
        if (!g_slots[kAnimationMagicSlot].backend_owned) g_slots[kAnimationMagicSlot] = {located->magic,
            reinterpret_cast<void *>(hc_layout_magic_entry),
            &hc_layout_magic_original, located->magic_source,
            located->magic_words};
        order.push_back(kAnimationMagicSlot);
        g_magic_hook_armed = true;
    }
    /*
     * The field-rewriting path is opt-in while it is still being validated, and off by default.
     *
     * It writes into the launcher's own live objects, so a wrong path is a launcher crash rather than
     * a no-op; a build that could do that without being asked is not shippable. `debug.hyperceiler.
     * layout.knobs_enable=1` is the explicit request.
     */
    char knobs_gate[PROP_VALUE_MAX] = {};
    const bool field_writes =
        __system_property_get("debug.hyperceiler.layout.knobs_enable", knobs_gate) > 0
        && knobs_gate[0] == '1';
    g_field_writes_enabled.store(field_writes, std::memory_order_relaxed);
    if ((any_knob || top_probe) && field_writes) {
        if (arm_captures() != 0) {
            order.push_back(kConfigCaptureSlot);
            order.push_back(kDockCaptureSlot);
        }
    }
    (void) bind_title_color();
    (void) bind_title_custom();
    (void) bind_drawer_title();
    (void) bind_desktop_title();
    (void) bind_icon_render();
    (void) bind_desktop_icon_render();
    (void) bind_progress_icon_render();
    (void) bind_folder_icon_scale();
    (void) bind_folder_animation_scale();
    (void) bind_folder_app_return_scale();
    (void) bind_folder_preview_return();
    (void) bind_dock_position();
    (void) bind_widget_scale();
    (void) bind_title_hide();
    maintain_shortcut_menu(monotonic_ms());
    maintain_share_apk(monotonic_ms());
    maintain_freeform_shortcut(monotonic_ms(), false);
    arm_hooks(order);
    maintain_back_regions(monotonic_ms());
    publish_hooks();
    (void) sync_hotseat_capacity(config.tweaks.hotseat_unlimited);
    (void) sync_widget_move(config.widget_allow_move);
    (void) sync_folder_auto_close(config.folder_auto_close);
    (void) sync_dock_titles(config.dock_show_title);
    const bool grid_live =
        config.grid_enabled && located && located->x != 0 && located->y != 0;
    g_ready.store(grid_live, std::memory_order_release);
    g_dart_ready.store(g_captures_armed || !order.empty(), std::memory_order_release);
    {
        size_t bound = 0;
        for (const KnobRuntime &knob : g_knobs) {
            if (knob_ready(knob)) ++bound;
        }
        const auto icon_sites=std::count_if(order.begin(),order.end(),[](size_t i) {
            return (i>=kIconRenderSlotBase && i<kIconRenderSlotBase+6)
                || (i>=kProgressIconSlotBase && i<kProgressIconSlotBase+4);
        });
        __android_log_print(ANDROID_LOG_INFO, kTag,
            "icon scale worker requested=%d planned=%zu",config.tweaks.icon_scale_enabled,size_t(icon_sites));
        __android_log_print(ANDROID_LOG_INFO, kTag,
            "layout hooks live grid=%d cell=%dx%d knobs=%zu/%zu captures=%d "
            "animation=%d/%d m%d%% r%d%% age=%llums",
            config.grid_enabled ? 1 : 0, config.cell_x, config.cell_y, bound, g_knobs.size(),
            g_captures_armed ? 1 : 0, g_animation_hook_armed ? 1 : 0, g_magic_hook_armed ? 1 : 0,
            config.tweaks.animation_open_rate_percent,
            config.tweaks.animation_recents_rate_percent,
            static_cast<unsigned long long>(process_age_or_zero()));
        for (const KnobRuntime &knob : g_knobs) {
            const uint32_t packed = knob.path.load(std::memory_order_relaxed);
            double last = 0.0;
            if (knob.hook_last != nullptr) std::memcpy(&last, knob.hook_last, sizeof(last));
            __android_log_print(ANDROID_LOG_INFO, kTag,
                "layout knob %s mode=%s va=%#x sym_size=%u w0=%08x addr=%p object=%u off0=%d "
                "off1=%d delta=%d hits=%llu last=%.4f caller=%#llx",
                knob.symbol.c_str(), knob.hook_mode ? "hook" : "field", knob.getter,
                knob.getter_size, knob.hook_words[0],
                reinterpret_cast<void *>(knob.hook_address), packed & 0xFFu,
                static_cast<int>((packed >> 8) & 0xFFu) - 1,
                static_cast<int>((packed >> 16) & 0xFFFFu),
                knob.delta_dp.load(std::memory_order_relaxed),
                static_cast<unsigned long long>(knob.hook_hits != nullptr ? *knob.hook_hits : 0),
                last,
                static_cast<unsigned long long>(
                    knob.hook_caller != nullptr ? *knob.hook_caller : 0));
        }
        /*
         * The companion's own line. It has no slider to read back, so without this the only way to
         * tell "the page-dot hook is live" from "it never bound" would be the absence of a line -
         * which is exactly the ambiguity this file's verdicts exist to kill.
         */
        if (hc_layout_dart_IndicatorDot_address != 0 || hc_layout_dart_IndicatorDot_armed) {
            __android_log_print(ANDROID_LOG_INFO, kTag,
                "layout indicator policy va=%#x registered=%d mode=%u hits=%llu",
                hc_layout_dart_IndicatorDot_getter, g_slots[kIndicatorDotSlot].registered ? 1 : 0,
                __atomic_load_n(&hc_layout_indicator_mode, __ATOMIC_ACQUIRE),
                static_cast<unsigned long long>(hc_layout_dart_IndicatorDot_hits));
        }
    }

    // The worker now owns binding retries, including a Dart image that arrives
    // later. Close the one-shot loader path while still holding its setup lease;
    // otherwise a late callback can mutate g_dart/slots alongside the worker.
    g_loader_prime_finished.store(true, std::memory_order_release);
    g_back_setup_complete.store(true, std::memory_order_release);
    setup_lease.release();
    int iterations = 0;
    /*
     * Worker-local throttle state. Both intervals are wall-clock rather than iteration counts because
     * the iteration itself changes length once the panel is dozing.
     */
    uint64_t last_panel_query = 0;
    uint64_t last_generation_check = 0;
    bool resume_sync = false;
    uint64_t last_back_generation_check = 0;
    uint64_t last_shortcut_generation_check = 0;
    uint64_t last_shortcut_config_query = 0;
    home_layout::BindingRetry layout_bank_retry;
    bool layout_bank_failed = false;
    bool share_apk_applied_reported = false;
    bool freeform_shortcut_applied_reported = false;
    bool shortcut_hit_reported = false;
    bool shortcut_applied_reported = false;
    for (;;) {
        const uint64_t now = monotonic_ms();
        bool woken = false;
        /*
         * Drawable-desktop gate, the same one the dock maintenance worker uses. While the panel
         * dozes or another app covers home, the desktop is not drawn, so no patched call site can
         * affect a visible frame and there is nothing to
         * maintain - yet this loop kept asking system_server for its configuration over a synchronous
         * Binder transaction and re-verifying every slot, twice a second, for the whole night. The
         * dock measured that exact pattern as essentially the entire cost of the launcher process
         * while the screen was off.
         *
         * Only a *fresh* answer skips a pass, so a stale "dozing" cannot stop maintenance: the loop
         * is asleep for kDozingIterationMs, which is also what makes the query itself one call per
         * that interval while dozing.
         */
        if (interval_due(last_panel_query, now, kPanelQueryIntervalMs)) {
            last_panel_query = now;
            if (!layout_panel_refresh_and_check()) {
                resume_sync = true;
                if(home_local_config::requested()) {
                    // The local execution lease is three seconds. Keep its
                    // socket publication alive without walking hooks or
                    // querying WMS configuration while home is covered.
                    home_layout::Config background;
                    (void)home_layout::query_config(background);
                    hc_native_provider_refresh();
                    delay_ms(1000);
                    continue;
                }
                /*
                 * A shorter doze pause than the dock's 30 s. The dock maintains a hook chain that
                 * only matters while a gesture is running, while this one owns on-screen geometry: a
                 * patch the kernel refilled overnight has to be back before the desktop is laid out
                 * again, and while dozing a pass is a handful of word reads, so the tighter bound
                 * costs nothing.
                 */
                woken = wait_layout_pass(kDozingIterationMs);
                if (!woken) continue;
            }
        }
        if (woken) {
            if (!g_loader_priming.test_and_set(std::memory_order_acquire)) {
                service_back_regions();
                g_loader_priming.clear(std::memory_order_release);
            }
            continue;
        }
        // A late libapp or Rust mapping can still arrive after the first setup.
        // Process its notification under the same lease before admitting slots.
        const bool config_event = home_layout::wait_for_config_event(kPassIntervalMs);
        if(g_loader_priming.test_and_set(std::memory_order_acquire))continue;
        struct PassLease {~PassLease(){g_loader_priming.clear(std::memory_order_release);}} pass_lease;
        const bool verify_shortcut = interval_due(last_shortcut_generation_check, now, kGenerationCheckMs);
        if (verify_shortcut) last_shortcut_generation_check = now;
        if (layout_bank_failed && interval_due(last_shortcut_config_query, now, 1000)) {
            last_shortcut_config_query = now;
            home_layout::Config latest;
            if (home_layout::query_config(latest)) sync_shortcut_menu_config(latest);
        }
        maintain_shortcut_menu(now, verify_shortcut);
        maintain_share_apk(now, verify_shortcut);
        maintain_freeform_shortcut(now, verify_shortcut);
        if (!freeform_shortcut_applied_reported && g_freeform_shortcut_applied.load(std::memory_order_relaxed)) {
            freeform_shortcut_applied_reported = true;
            __android_log_print(ANDROID_LOG_INFO, kTag, "freeform shortcut phone visibility enabled");
        }
        if (!share_apk_applied_reported && g_share_apk_applied.load(std::memory_order_relaxed)) {
            share_apk_applied_reported = true;
            __android_log_print(ANDROID_LOG_INFO, kTag, "share APK menu eligibility enabled");
        }
        if (!shortcut_hit_reported && g_shortcut_menu_hits.load(std::memory_order_relaxed)) {
            shortcut_hit_reported = true;
            __android_log_print(ANDROID_LOG_INFO, kTag, "shortcut menu first callback observed");
        }
        if (!shortcut_applied_reported && g_shortcut_menu_applied.load(std::memory_order_relaxed)) {
            shortcut_applied_reported = true;
            __android_log_print(ANDROID_LOG_INFO, kTag, "shortcut menu first limit change 4 to 6");
        }
        home_layout::refresh_config_observer();
        hc_recents_haptic_refresh(resume_sync);
        hc_native_context_refresh();
        hc_native_provider_refresh();
        hc_recent_cards_refresh();
        if (layout_bank_failed) {
            if (!layout_bank_retry.due(now)
                || !nhk::ensure_slots_live(g_slots, slot_host(), order) || !bank_live(order)) continue;
            layout_bank_failed = false;
            layout_bank_retry.reset();
            g_ready.store(config.grid_enabled && located && located->x && located->y,
                std::memory_order_release);
            g_dart_ready.store(!order.empty(), std::memory_order_release);
            publish_hooks();
            __android_log_print(ANDROID_LOG_INFO, kTag, "layout hook bank re-armed");
        }
        ++iterations;
        if (g_library_load_notified.exchange(false, std::memory_order_acq_rel)) {
            // A matching image can arrive after the initial Rust/Dart snapshot.
            // Re-discover it on this worker, then let the existing bank path
            // admit and install any newly available sites.
            g_dart_discovery_retry.reset();
            auto refreshed = locate();
            if (refreshed) {
                if (!located) located.emplace();
                if (refreshed->x != 0) {
                    located->x = refreshed->x;
                    located->x_source = refreshed->x_source;
                    located->x_words = refreshed->x_words;
                }
                if (refreshed->y != 0) {
                    located->y = refreshed->y;
                    located->y_source = refreshed->y_source;
                    located->y_words = refreshed->y_words;
                }
                if (config.grid_enabled && located->x != 0 && located->y != 0) {
                    if (!g_slots[0].backend_owned)
                        g_slots[0] = {located->x,
                                      reinterpret_cast<void *>(cell_x_replacement), &g_original_x,
                                      located->x_source, located->x_words};
                    if (!g_slots[1].backend_owned)
                        g_slots[1] = {located->y,
                                      reinterpret_cast<void *>(cell_y_replacement), &g_original_y,
                                      located->y_source, located->y_words};
                    if (std::find(order.begin(), order.end(), size_t{0}) == order.end())
                        order.push_back(0);
                    if (std::find(order.begin(), order.end(), size_t{1}) == order.end())
                        order.push_back(1);
                    g_ready.store(true, std::memory_order_release);
                }
                if (refreshed->animation != 0) {
                    located->animation = refreshed->animation;
                    located->animation_source = refreshed->animation_source;
                    located->animation_words = refreshed->animation_words;
                }
                if (refreshed->magic != 0) {
                    located->magic = refreshed->magic;
                    located->magic_source = refreshed->magic_source;
                    located->magic_words = refreshed->magic_words;
                }
                if (!refreshed->container_path.empty()) {
                    located->container_path = refreshed->container_path;
                    located->view_begin = refreshed->view_begin;
                    located->view_end = refreshed->view_end;
                }
                if (!refreshed->dart_container_path.empty()) {
                    located->dart_container_path = refreshed->dart_container_path;
                    located->dart_view_begin = refreshed->dart_view_begin;
                    located->dart_view_end = refreshed->dart_view_end;
                }
                if (!g_first_render_finished.load(std::memory_order_acquire))
                    prime_home_layout_first_render_locked();
                g_container_path = located->container_path;
                g_view_begin = located->view_begin;
                g_view_end = located->view_end;
                g_dart_container_path = located->dart_container_path;
                g_dart_view_begin = located->dart_view_begin;
                g_dart_view_end = located->dart_view_end;
                if (arm_hooks(order) != 0 || publish_hooks() != 0)
                    g_dart_ready.store(true, std::memory_order_release);
            }
        }
        /*
         * Probe readout: the passthrough stub records every call into these globals, and this is
         * where they get printed. The caller is reported as an image-relative address so it can be
         * named straight from the symbol table, without keeping a load base anywhere else.
         */
        {
            static uint32_t probe_reported = 0;
            const uint32_t probe_hits = hc_layout_probe_hits;
            if (probe_hits != probe_reported) {
                probe_reported = probe_hits;
                double probe_value = 0;
                std::memcpy(&probe_value, &hc_layout_probe_value, sizeof(probe_value));
                const uint64_t caller = hc_layout_probe_caller;
                const uint64_t in_image =
                    g_dart && caller >= g_dart->load_base ? caller - g_dart->load_base : 0;
                __android_log_print(ANDROID_LOG_INFO, kTag,
                    "layout probe hits=%u value=%f caller=0x%llx (image 0x%llx)", probe_hits,
                    probe_value, static_cast<unsigned long long>(caller),
                    static_cast<unsigned long long>(in_image));
            }
        }
        /*
         * Read a new WMS publication at the existing worker cadence. A server without
         * a working notification channel retains the previous one-second query.
         */
        if (resume_sync || config_event || iterations % 2 == 0) {
            // Rust back-region hooks can make locate() succeed before libapp.so
            // is mapped. If the one-shot loader callback then misses the setup
            // lease, no Dart binder below can recover by itself. Discover the
            // image on this existing worker, independently of preference I/O;
            // ensure_dart_library retains the validated identity/mapping checks.
            // Never replace the Rust slots or their container during this handoff.
            if (!g_dart && ensure_dart_library()) {
                if (!located) located.emplace();
                located->dart_container_path = g_dart->path;
                located->dart_view_begin = g_dart->view_begin;
                located->dart_view_end = g_dart->view_end;
                __android_log_print(ANDROID_LOG_INFO, kTag,
                    "layout late Dart image adopted; retrying render/layout bindings; native slots retained");
                prime_home_layout_first_render_locked();
            }
            home_layout::Config latest;
            if (home_layout::query_config(latest, resume_sync ? home_layout::ConfigQuery::current
                                                               : home_layout::ConfigQuery::on_change)) {
                sync_title_config(latest);
                if (latest.grid_enabled && located && located->x != 0 && located->y != 0
                    && std::find(order.begin(), order.end(), size_t{0}) == order.end()) {
                    if (!g_slots[0].backend_owned) g_slots[0] = {located->x, reinterpret_cast<void *>(cell_x_replacement),
                        &g_original_x, located->x_source, located->x_words};
                    if (!g_slots[1].backend_owned) g_slots[1] = {located->y, reinterpret_cast<void *>(cell_y_replacement),
                        &g_original_y, located->y_source, located->y_words};
                    order.push_back(0);
                    order.push_back(1);
                    g_ready.store(true, std::memory_order_release);
                }
                if (located) {
                    if ((latest.tweaks.animation_recents_enabled || latest.recent.values[home_layout::RecentConfig::Animation]!=100) && !g_animation_hook_armed
                        && bind_animation_consumer(*located)) {
                        if (!g_slots[kAnimationHookSlot].backend_owned) g_slots[kAnimationHookSlot] = {located->animation,
                            reinterpret_cast<void *>(hc_layout_animation_ratio_entry),
                            &hc_layout_animation_ratio_original, located->animation_source,
                            located->animation_words};
                        order.push_back(kAnimationHookSlot);
                        g_animation_hook_armed = true;
                    }
                    if (latest.tweaks.animation_open_enabled && !g_magic_hook_armed
                        && bind_magic_consumer(*located)) {
                        if (!g_slots[kAnimationMagicSlot].backend_owned) g_slots[kAnimationMagicSlot] = {located->magic,
                            reinterpret_cast<void *>(hc_layout_magic_entry),
                            &hc_layout_magic_original, located->magic_source,
                            located->magic_words};
                        order.push_back(kAnimationMagicSlot);
                        g_magic_hook_armed = true;
                    }
                }
                const bool cell_changed = latest.cell_x != config.cell_x
                    || latest.cell_y != config.cell_y || latest.grid_enabled != config.grid_enabled;
                const bool knobs_changed = latest.knobs != config.knobs;
                const bool recent_changed = latest.recent != config.recent;
                const bool tweaks_changed = latest.tweaks != config.tweaks;
                const bool binding_request_changed=cell_changed||knobs_changed||recent_changed||tweaks_changed
                    ||latest.folder!=config.folder||latest.object_scales!=config.object_scales
                    ||latest.title_desktop_sp!=config.title_desktop_sp||latest.title_drawer_sp!=config.title_drawer_sp
                    ||latest.title_color!=config.title_color||latest.title_force_white!=config.title_force_white||latest.title_hide_new_install!=config.title_hide_new_install
                    ||latest.title_custom_labels!=config.title_custom_labels||latest.dock_show_title!=config.dock_show_title
                    ||latest.drawer_hide_search!=config.drawer_hide_search||latest.dock_horizontal!=config.dock_horizontal
                    ||latest.infinite_scroll!=config.infinite_scroll||latest.policies!=config.policies
                    ||latest.widget_allow_move!=config.widget_allow_move||latest.folder_auto_close!=config.folder_auto_close
                    ||latest.gestures.enabled!=config.gestures.enabled||latest.gestures.mask!=config.gestures.mask
                    ||latest.gestures.quick!=config.gestures.quick;
                if(binding_request_changed)reset_binding_retries();
                config = latest;
                if (cell_changed) {
                    g_cell_x.store(config.cell_x, std::memory_order_relaxed);
                    g_cell_y.store(config.cell_y, std::memory_order_relaxed);
                    g_ready.store(config.grid_enabled && located && located->x != 0
                        && located->y != 0, std::memory_order_release);
                }
                if (tweaks_changed || recent_changed) {
                    publish_animation_rate(config.tweaks);
                    push_tweaks(config);

                }
                (void) sync_widget_move(config.widget_allow_move);
                (void) sync_folder_auto_close(config.folder_auto_close);
                (void) sync_dock_titles(config.dock_show_title);
                (void) knobs_changed;
            }
            resume_sync = false;
            any_knob = sync_requested();
            if(g_scale_bind_retry.due(monotonic_ms())) {
                (void) bind_title_color();
                (void) bind_title_custom();
                (void) bind_drawer_title();
                (void) bind_desktop_title();
                (void) bind_icon_render();
                (void) bind_desktop_icon_render();
                (void) bind_progress_icon_render();
                (void) bind_folder_icon_scale();
                (void) bind_folder_animation_scale();
                (void) bind_folder_app_return_scale();
                (void) bind_folder_preview_return();
                (void) bind_dock_position();
                (void) bind_widget_scale();
                (void) bind_title_hide();
            }
            if (arm_hooks(order) != 0 || publish_hooks() != 0) {
                g_dart_ready.store(true, std::memory_order_release);
            }
        }
        if ((any_knob || top_probe) && !all_bound()) bind_knobs();
        if (any_knob && g_field_writes_enabled.load(std::memory_order_relaxed)
            && !g_captures_armed && g_capture_bind_retry.due(monotonic_ms())) {
            if (arm_captures() != 0) {
                order.push_back(kConfigCaptureSlot);
                order.push_back(kDockCaptureSlot);
                g_dart_ready.store(true, std::memory_order_release);
            }
        }
        if (arm_hooks(order) != 0) publish_hooks();
        if (iterations % 20 == 0) {
            nhk::android_diagnostics::counter("home.layout.dock_horizontal","底栏图标水平边距",
                g_dock_horizontal_hits.load(std::memory_order_relaxed),g_dock_horizontal_applied.load(std::memory_order_relaxed));
            size_t bound = 0;
            int deltas = 0;
            for (const KnobRuntime &knob : g_knobs) {
                if (knob_ready(knob)) ++bound;
                if (knob.delta_dp.load(std::memory_order_relaxed) != 0) ++deltas;
            }
            /*
             * `writes=applied/same/refused` is the field-write read-back: `same` non-zero means a
             * written value survived to a later call. `path0` is the first decoded field path as
             * `object|off0|off1`, so the offset actually being written is visible without a reboot.
             */
            uint32_t path0 = 0;
            for (const KnobRuntime &knob : g_knobs) {
                const uint32_t packed = knob.path.load(std::memory_order_relaxed);
                if (packed != 0) {
                    path0 = packed;
                    break;
                }
            }
            /*
             * Folder-bank state, on the same cadence as the capture readout. The bank's own logs
             * are edge-triggered - one line per transition - so a refusal that happened during
             * early boot scrolls out of the ring buffer long before anyone reads it, and the
             * capture line above says nothing about this feature. These five values are the whole
             * decision: dart mapped, gate bits, whether the scan ran, whether it latched a
             * refusal, and whether it bound.
             */
            if(g_slots[kDartColumnsSlot].address){
                static std::array<uint64_t,4> previous_grid{UINT64_MAX,UINT64_MAX,UINT64_MAX,UINT64_MAX};
                const std::array<uint64_t,4> grid{__atomic_load_n(&hc_native_columns_request,__ATOMIC_ACQUIRE),
                    __atomic_load_n(&hc_dart_columns_ready,__ATOMIC_ACQUIRE),
                    __atomic_load_n(&hc_dart_columns_hits,__ATOMIC_RELAXED),
                    __atomic_load_n(&hc_dart_columns_applied,__ATOMIC_RELAXED)};
                if(grid!=previous_grid){previous_grid=grid;
                    __android_log_print(ANDROID_LOG_INFO,kTag,"phone grid runtime request=%#llx ready=%llu hits=%llu applied=%llu",
                        (unsigned long long)grid[0],(unsigned long long)grid[1],
                        (unsigned long long)grid[2],(unsigned long long)grid[3]);}
            }
            if(g_slots[kDrawerSearchSlot].address||g_drawer_search_requested.load(std::memory_order_acquire))
                __android_log_print(ANDROID_LOG_INFO,kTag,"drawer search runtime hidden=%d ready=%d hits=%llu applied=%llu",
                    g_drawer_search_requested.load(std::memory_order_acquire),g_drawer_search_ready.load(std::memory_order_acquire),
                    static_cast<unsigned long long>(g_drawer_hits.load(std::memory_order_relaxed)),
                    static_cast<unsigned long long>(g_drawer_applied.load(std::memory_order_relaxed)));
            if(g_slots[kPrestartSlot].address||hyperceiler_home_prestart_disabled())
                __android_log_print(ANDROID_LOG_INFO,kTag,
                    "prestart runtime requested=%d ready=%d hits=%llu blocked=%llu; normal launches and transition cleanup unchanged",
                    hyperceiler_home_prestart_disabled(),g_prestart_ready.load(std::memory_order_acquire),
                    static_cast<unsigned long long>(g_prestart_hits.load(std::memory_order_relaxed)),
                    static_cast<unsigned long long>(g_prestart_blocked.load(std::memory_order_relaxed)));
            if(const auto recent=std::atomic_load_explicit(&g_recent_routing,std::memory_order_acquire)){
                for(size_t i=0;i<recent->plan.sites.size();++i)
                    __android_log_print(ANDROID_LOG_INFO,kTag,"recents runtime site=%zu setting=%d ready=%d hits=%llu applied=%llu",
                        i,recent->plan.sites[i].setting,g_recent_ready.load(std::memory_order_acquire),
                        static_cast<unsigned long long>(g_recent_hits[i].load(std::memory_order_relaxed)),
                        static_cast<unsigned long long>(g_recent_applied[i].load(std::memory_order_relaxed)));
            }
            if(g_infinite_requested.load(std::memory_order_acquire)||g_infinite_hits.load(std::memory_order_relaxed)){
                home_layout::infinite_scroll::ReleaseTrace trace;
                if(!g_infinite_trace_lock.test_and_set(std::memory_order_acquire)){
                    trace=g_infinite_trace;g_infinite_trace_lock.clear(std::memory_order_release);
                }
                __android_log_print(ANDROID_LOG_INFO,kTag,"infinite scroll runtime requested=%d ready=%d executions=%llu edge_releases=%llu internal_applied=%llu last_release=%s caller=%#x min=%.3f max=%.3f pixels=%.3f viewport=%.3f velocity=%.3f",
                    g_infinite_requested.load(std::memory_order_acquire),g_infinite_ready.load(std::memory_order_acquire),
                    static_cast<unsigned long long>(g_infinite_hits.load(std::memory_order_relaxed)),
                    static_cast<unsigned long long>(g_infinite_armed.load(std::memory_order_relaxed)),
                    static_cast<unsigned long long>(g_infinite_applied.load(std::memory_order_relaxed)),
                    home_layout::infinite_scroll::release_reason(trace.reason),trace.caller,trace.minimum,trace.maximum,trace.pixels,trace.viewport,trace.velocity);
            }
            if(hc_recents_haptic_enabled()){
                const auto haptic=hc_recents_haptic_counters();
                __android_log_print(ANDROID_LOG_INFO,kTag,"recents card haptic runtime ready=%u samples=%llu queued=%llu delivered=%llu dropped=%llu",
                    __atomic_load_n(&hc_recents_haptic_gate,__ATOMIC_ACQUIRE),
                    static_cast<unsigned long long>(haptic.samples),static_cast<unsigned long long>(haptic.queued),
                    static_cast<unsigned long long>(haptic.delivered),static_cast<unsigned long long>(haptic.dropped));
                __android_log_print(ANDROID_LOG_INFO,kTag,"recents close haptic active=%d queued=%llu delivered=%llu dropped=%llu",hc_recents_close_haptic_active(),
                    static_cast<unsigned long long>(haptic.close_queued),static_cast<unsigned long long>(haptic.close_delivered),static_cast<unsigned long long>(haptic.close_dropped));
                for(size_t i=0;i<haptic.lanes.size();++i){const auto& lane=haptic.lanes[i];
                    if(lane.starts||lane.updates||lane.ends||lane.programmatic||lane.extents)
                        __android_log_print(ANDROID_LOG_INFO,kTag,"recents card haptic lane=%zu start=%llu update=%llu end=%llu programmatic=%llu extents=%llu pixels=%.3f stride=%.3f",
                            i,static_cast<unsigned long long>(lane.starts),static_cast<unsigned long long>(lane.updates),static_cast<unsigned long long>(lane.ends),
                            static_cast<unsigned long long>(lane.programmatic),static_cast<unsigned long long>(lane.extents),lane.pixels,lane.extent);
                }
            }
            if(g_slots[kShortcutManagementSlot].address||g_shortcuts_bind_failure.load(std::memory_order_relaxed))
                __android_log_print(ANDROID_LOG_INFO,kTag,"shortcut management runtime ready=%d hits=%llu applied=%llu",
                    g_shortcuts_ready.load(std::memory_order_acquire),
                    static_cast<unsigned long long>(g_shortcuts_hits.load(std::memory_order_relaxed)),
                    static_cast<unsigned long long>(g_shortcuts_applied.load(std::memory_order_relaxed)));
            if(g_report_requested.load(std::memory_order_acquire)||g_report_hits.load(std::memory_order_relaxed))
                __android_log_print(ANDROID_LOG_INFO,kTag,"report hiding runtime requested=%d ready=%d hits=%llu applied=%llu",
                    g_report_requested.load(std::memory_order_acquire),g_report_ready.load(std::memory_order_acquire),
                    static_cast<unsigned long long>(g_report_hits.load(std::memory_order_relaxed)),
                    static_cast<unsigned long long>(g_report_applied.load(std::memory_order_relaxed)));
            __android_log_print(ANDROID_LOG_INFO, kTag,
                "folder bank dart=%d req=%#llx gate=%#llx attempted=%d checked=%d bound=%d inner=%d",
                g_dart ? 1 : 0,
                static_cast<unsigned long long>(
                    __atomic_load_n(&hc_folder_layout_requested, __ATOMIC_ACQUIRE)),
                static_cast<unsigned long long>(
                    __atomic_load_n(&hc_folder_layout_requested, __ATOMIC_ACQUIRE) & 3),
                g_folder_layout_attempted ? 1 : 0, g_folder_layout_checked ? 1 : 0,
                g_folder_layout_bound ? 1 : 0, g_folder_inner_ready ? 1 : 0);
            __android_log_print(ANDROID_LOG_INFO, kTag,
                "layout captures config=%#llx dock=%#llx heap=%#llx hits=%llu/%llu bound=%zu "
                "deltas=%d writes=%llu/%llu/%llu path0=%#x recents=%d/%llu/%.4f/%d%% "
                "open=%d/%llu/%.4f/%d%%",
                static_cast<unsigned long long>(hc_layout_config_object),
                static_cast<unsigned long long>(hc_layout_dock_object),
                static_cast<unsigned long long>(hc_layout_heap_base),
                static_cast<unsigned long long>(hc_layout_config_capture_hits),
                static_cast<unsigned long long>(hc_layout_dock_capture_hits), bound, deltas,
                static_cast<unsigned long long>(hc_layout_field_writes_applied),
                static_cast<unsigned long long>(hc_layout_field_writes_same),
                static_cast<unsigned long long>(hc_layout_field_writes_refused), path0,
                g_animation_hook_armed ? 1 : 0,
                static_cast<unsigned long long>(hc_layout_animation_ratio_hits),
                [&] {
                    double value = 0.0;
                    const uint64_t bits = __atomic_load_n(
                        &hc_layout_animation_ratio_original_bits, __ATOMIC_RELAXED);
                    std::memcpy(&value, &bits, sizeof(value));
                    return value;
                }(),
                config.tweaks.animation_recents_rate_percent,
                g_magic_hook_armed ? 1 : 0,
                static_cast<unsigned long long>(hc_layout_magic_hits),
                [&] {
                    double value = 0.0;
                    const uint64_t bits = __atomic_load_n(
                        &hc_layout_magic_original_bits, __ATOMIC_RELAXED);
                    std::memcpy(&value, &bits, sizeof(value));
                    return value;
                }(),
                config.tweaks.animation_open_rate_percent);
            /*
             * Per-knob probe readout. `hits` alone can only say "the hook runs"; the verdict a
             * read-only probe has to support is "this function is the control point for that value",
             * which needs the launcher's own return value and the caller as well. `last` is the raw
             * double the patched call returned, `caller` the Dart return address (reported as an
             * image VA so the symbol table can name it), `d` the delta currently requested for the
             * knob (zero until a preference enables it) - so a passthrough probe is distinguishable
             * from an active one at a glance.
             */
            std::string hits;
            for (const KnobRuntime &knob : g_knobs) {
                if (!knob.hook_mode || knob.hook_hits == nullptr) continue;
                double last = 0;
                uint64_t caller = 0;
                if (knob.hook_last != nullptr) {
                    std::memcpy(&last, knob.hook_last, sizeof(last));
                }
                if (knob.hook_caller != nullptr) caller = *knob.hook_caller;
                const uint64_t in_image =
                    g_dart && caller >= g_dart->load_base ? caller - g_dart->load_base : 0;
                char entry[256] = {};
                snprintf(entry, sizeof(entry), " %s=%llu last=%.4f caller=%#llx d=%d",
                    knob.symbol.c_str(), static_cast<unsigned long long>(*knob.hook_hits), last,
                    static_cast<unsigned long long>(in_image),
                    knob.delta_dp.load(std::memory_order_relaxed));
                hits += entry;
            }
            if (!hits.empty()) {
                __android_log_print(ANDROID_LOG_INFO,kTag,
                    "dock margin scope callers=%u applied=%llu shared_passthrough=%llu total_hits=%llu",
                    __atomic_load_n(&hc_hotseat_margin_caller_count,__ATOMIC_ACQUIRE),
                    static_cast<unsigned long long>(hc_hotseat_margin_applied),
                    static_cast<unsigned long long>(hc_hotseat_margin_shared),
                    static_cast<unsigned long long>(__atomic_load_n(&hc_hotseat_total_hits,__ATOMIC_RELAXED)));
                __android_log_print(ANDROID_LOG_INFO, kTag, "layout hook hits%s", hits.c_str());
            }
            // Caller histogram, as image VAs so the offline symbol table can name them.
            const uint64_t load_base = g_dart ? g_dart->load_base : 0;
            std::vector<std::pair<uint32_t, uint32_t>> callers;
            callers.reserve(kCallerSlots);
            for (size_t slot = 0; slot < kCallerSlots; ++slot) {
                if (g_caller_count[slot] == 0) continue;
                const uintptr_t caller = static_cast<uintptr_t>(g_caller_key[slot]);
                if (caller < load_base) continue;
                callers.emplace_back(static_cast<uint32_t>(caller - load_base), g_caller_count[slot]);
            }
            std::sort(callers.begin(), callers.end(),
                [](const auto &a, const auto &b) { return a.second > b.second; });
            for (size_t i = 0; i < callers.size() && i < 12; ++i) {
                __android_log_print(ANDROID_LOG_INFO, kTag, "layout caller va=%#x count=%u",
                    callers[i].first, callers[i].second);
            }
        }
        /*
         * Health pass. The steady state is one word read per armed slot - no mapping inventory - so
         * the cadence above is no longer what this loop costs, it only bounds how long a lost patch
         * can stay lost.
         */
        // Capacity is an independent source-word bank, absent from order. Repair it
        // on the existing 500 ms pass, even without a new provider revision. The
        // HYOS bootstrap is an atomic cache read, with no Binder/disk work, and
        // expired/denied authorization must still restore the original words.
        bool capacity_enabled=config.tweaks.hotseat_unlimited;
#ifdef HYPERCEILER_HYOS_BACKEND
        home_layout::Config capacity_config;
        capacity_enabled=home_layout::query_bootstrap_config(capacity_config)
            && capacity_config.tweaks.hotseat_unlimited;
#endif
        (void)sync_hotseat_capacity(capacity_enabled);
        discover_back_regions(now);
        const bool verify_back = interval_due(last_back_generation_check, now, kGenerationCheckMs);
        if (verify_back) last_back_generation_check = now;
        maintain_back_regions(now, verify_back);
        bool live = bank_live(order);
        /*
         * Periodic generation proof, at the backstop cadence rather than per pass: one inventory for
         * every armed slot instead of one per slot. A read failure here is treated like any other
         * unproven state and falls into the repair below, exactly as the per-slot validated read did.
         */
        const bool has_armed_state = !order.empty() || g_capacity_bound
            || g_widget_move_address != 0 || g_auto_close_words[0].address != 0
            || g_dock_title_words[0].address != 0;
        if (live && has_armed_state && interval_due(last_generation_check, now, kGenerationCheckMs)) {
            last_generation_check = now;
            const auto inventory = current_mappings();
            live = inventory.has_value() && bank_generation_holds(order, *inventory);
        }
        if (!live) {
            /*
             * The validated repair - the only place in this loop that builds a mapping inventory.
             * It used to be the steady-state check as well, which is what made a healthy desktop pay
             * for twenty-four inventory parses per pass; now it runs when a patch was actually lost,
             * or when the bank has not been installed yet.
             */
            if (nhk::ensure_slots_live(g_slots, slot_host(), order) && bank_live(order)) {
                live = true;
                publish_hooks();
                __android_log_print(ANDROID_LOG_INFO, kTag, "layout hook bank re-armed");
            }
        }
        if (!live) {
            __atomic_store_n(&hc_folder_preview_enabled, 0u, __ATOMIC_RELEASE);
    __atomic_store_n(&hc_grid_autofit_ready, 0u, __ATOMIC_RELEASE);
            __atomic_store_n(&hc_folder_layout_ready, 0u, __ATOMIC_RELEASE);
            g_ready.store(false, std::memory_order_release);
            g_dart_ready.store(false, std::memory_order_release);
            g_captures_armed = false;
            /*
             * Stay on this worker and retry with backoff instead of quitting: an intermittent
             * kernel refusal (one slot's mprotect) once killed the only thread that maintains
             * patches, and with the environment reclaiming patched pages every still-armed
             * feature then decayed until the launcher was restarted. BindingRetry backs off, and
             * the dozing gate above still skips it entirely while home is not drawable.
             */
            __android_log_print(ANDROID_LOG_ERROR, kTag,
                "layout hook bank unhealthy; stopped overriding; scheduled repair");
            // Keep the worker alive even when shortcut features are off.
            layout_bank_failed = true;
        }
    }
}
} // namespace

// Scalar stores within the original owning calculation, not a saved heap
// pointer or an already-published GridInfo. No Dart calls/GC, polling or allocation.
extern "C" int hc_grid_autofit_body(uintptr_t saved, uintptr_t frame, unsigned kind) {
    const uint32_t requested = __atomic_load_n(&hc_grid_autofit_requested, __ATOMIC_ACQUIRE);
    if (!saved || !frame || kind >= 2 || !(requested & 1)) return 0;
    const auto &f = g_grid_autofit_fields;
    auto u64 = [](uintptr_t p) { uint64_t v; std::memcpy(&v, reinterpret_cast<const void *>(p), 8); return v; };
    auto num = [](uintptr_t p) { double v; std::memcpy(&v, reinterpret_cast<const void *>(p), 8); return v; };
    auto put = [](uintptr_t p, auto v) { std::memcpy(reinterpret_cast<void *>(p), &v, sizeof(v)); };
    const auto q = [&](unsigned n) { return saved + 160 + n * 16; };
    const uintptr_t owner = u64(frame + f.owner[kind]);
    if ((owner & 7) != 1) return 0;
    const int64_t rows = kind == 0 ? int64_t(u64(saved)) - 1 : int64_t(u64(owner + f.rows));
    const uintptr_t box = kind == 1 ? u64(saved) : 0;
    if (kind == 1 && (box & 7) != 1) return 0;
    const double base_width = kind == 0 ? num(frame + f.legacy_total) - num(frame + f.legacy_used) : num(owner + f.width);
    const double remaining = kind == 0 ? num(frame + f.legacy_remaining) : num(box + 7);
    const double dock_height = num(owner + (kind == 0 ? f.legacy_dock : f.dock));
    double height = 0;
    const unsigned wanted_rows=requested>>8;
    const bool fit=kind==1
        ? home_layout::grid_requested_rows_height(base_width,remaining,dock_height,rows,wanted_rows,height)
        : home_layout::grid_autofit_height(base_width,remaining,dock_height,rows,wanted_rows,height);
    if(!fit)return 0;
    if(kind==1) {
        // The original owner is this invocation's scalar calculator, not GridInfo.
        // Keep its row field and already-loaded native integer bank consistent.
        put(owner+f.rows,int64_t(wanted_rows));
        put(saved+3*8,uint64_t(wanted_rows));put(saved+4*8,uint64_t(wanted_rows+1));
    }
    put(owner + (kind == 0 ? f.legacy_height : f.height), height);
    // The original cap assumed row/dock heights grew together (rows+1). Rejoin
    // its original redistribution with ZERO leftover, preserving the stock dock.
    put(q(0), remaining); put(q(0) + 8, uint64_t{0});
    put(q(1), kind == 0 ? 0.0 : remaining); put(q(1) + 8, uint64_t{0});
    put(q(2), kind == 0 ? remaining : 0.0); put(q(2) + 8, uint64_t{0});
    return 1;
}

// UI-isolate-local native scalars only. No captured Dart pointer outlives a callback.
// This callback has no JNI, allocation, polling or retained Dart objects.
// Runs only at an enabled folder builder/layout/close arithmetic splice.
extern "C" void hc_folder_preview_body(uintptr_t saved, uintptr_t frame, unsigned kind, uintptr_t heap) {
    const uint64_t stamp = __atomic_load_n(&hc_folder_layout_requested, __ATOMIC_ACQUIRE);
    if (!g_folder_preview_bound || !saved || !frame || !heap || !folder_preview_requested(stamp)) return;
    const auto &f = g_folder_preview_fields;
    auto r64 = [](uintptr_t at) { uint64_t v = 0; std::memcpy(&v, reinterpret_cast<const void *>(at), 8); return v; };
    auto scalar = [](uintptr_t at) { double v = 0; std::memcpy(&v, reinterpret_cast<const void *>(at), 8); return v; };
    auto object = [heap](uintptr_t owner, int field) {
        uint32_t v = 0; std::memcpy(&v, reinterpret_cast<const void *>(owner + field), 4);
        return heap + uintptr_t(v);
    };
    auto pointer = [](uintptr_t p) { return p > 65536 && (p & 7) == 1; };
    auto &snap = g_folder_preview_snapshot;
    if (kind == 6) {
        snap.padding_valid=false;
        const uintptr_t config=r64(saved);
        if(!pointer(config)) return;
        const uintptr_t cell=object(config,f.config_cell);
        if(!pointer(cell)) return;
        const double padding=scalar(cell+f.cell_padding);
        if(!std::isfinite(padding)||padding<0||padding>64) return;
        snap.padding=padding;snap.padding_stamp=stamp;snap.padding_valid=true;
    } else if (kind == 0) {
        const uintptr_t delegate = r64(saved + 8);
        const uintptr_t context = r64(frame + f.context_local);
        if (!pointer(delegate) || !pointer(context)) return;
        const uintptr_t controller = object(context, f.context_controller);
        if (!pointer(controller)) return;
        snap.expect(int(r64(delegate + f.delegate_count)), scalar(delegate + f.delegate_main),
            scalar(delegate + f.delegate_cross), scalar(saved + 160), scalar(controller + f.grid_width), stamp);
    } else if (kind == 1) {
        const uintptr_t layout = r64(saved);
        if (!pointer(layout)) return;
        snap.capture(int(r64(layout + f.layout_count)), scalar(layout + f.layout_main_stride),
            scalar(layout + f.layout_cross_stride), scalar(layout + f.layout_height), scalar(layout + f.layout_width), stamp);
    } else if (kind == 2 && snap.valid) {
        const uintptr_t anim = r64(saved + 8), offset = r64(saved + 32);
        if (!pointer(anim) || !pointer(offset) || object(anim, f.source_offset) != offset) return;
        uint32_t flag = 0; std::memcpy(&flag, reinterpret_cast<const void *>(anim + f.edit_flag), 4);
        if (!(flag & 16)) return; // _setGridEndLoc's editing replacement, not the fresh normal Offset.
        const uintptr_t raw_width = object(anim, f.cache_width), raw_height = object(anim, f.cache_height);
        const uintptr_t inset_y = object(anim, f.cache_inset_y);
        if (!pointer(raw_width) || !pointer(raw_height) || !pointer(inset_y)) return;
        const int64_t index = int64_t(r64(frame + f.item_local));
        if (index < 0 || index > 10000) return;
        double dx = 0, dy = 0;
        if (!snap.delta(int(index), scalar(raw_width + 7), scalar(raw_height + 7), scalar(inset_y + 7), stamp, dx, dy)) return;
        const uintptr_t iw=object(anim,f.cache_icon_width), ih=object(anim,f.cache_icon_height), ix=object(anim,f.cache_inset_x);
        if(!pointer(iw)||!pointer(ih)||!pointer(ix))return;
        double ax=0,ay=0,extra=0,ratio=0;
        if(!snap.painted(scalar(raw_width+7),scalar(raw_height+7),scalar(iw+7),scalar(ih+7),
                scalar(ix+7),scalar(inset_y+7),stamp,ax,ay,extra,ratio))return;
        const double x = scalar(offset + 7) + dx + extra, y = scalar(offset + 15) + dy;
        const double sx=scalar(frame+f.scale_x_frame)*ratio, sy=scalar(frame+f.scale_y_frame)*ratio;
        if (!std::isfinite(x) || !std::isfinite(y)||!std::isfinite(sx)||!std::isfinite(sy)
            ||sx<=0||sy<=0||sx>8||sy>8) return;
        std::memcpy(reinterpret_cast<void *>(frame+f.scale_x_frame),&sx,8);
        std::memcpy(reinterpret_cast<void *>(frame+f.scale_y_frame),&sy,8);
        // This Offset was allocated by the original _setGridEndLoc; never a shared constant.
        std::memcpy(reinterpret_cast<void *>(offset + 7), &x, 8);
        std::memcpy(reinterpret_cast<void *>(offset + 15), &y, 8);
        static std::atomic_uint source_reports{0};
        if(source_reports.fetch_add(1,std::memory_order_relaxed)<4)
            __android_log_print(ANDROID_LOG_INFO,kTag,"folder animation source corrected index=%lld delta=%.3f/%.3f ratio=%.4f",static_cast<long long>(index),dx+extra,dy,ratio);
    } else if (kind == 3) {
        // The splice precedes MOV x1,x0 / ADD x2,x1,x0: saved x0 is the UNBOXED
        // getFirstVisibleItemIndex result, and the frame holds the UNBOXED local index.
        // calcPositionForCellX SDIV/SCVTF consumes their sum without Smi untagging.
        // Zero is a valid first cell. Refused inputs invalidate, never reuse the previous cell.
        g_folder_preview_index_carry.discard(frame);
        const int64_t first = int64_t(r64(saved)), local = int64_t(r64(frame + f.preview_index));
        if (first < 0 || first > 10000 || local < 0 || local > 10000 || first + local > 10000) return;
        g_folder_preview_index_carry.put(frame,stamp,first+local);
    } else if (kind == 4) {
        const int64_t index = g_folder_preview_index_carry.take(frame,stamp);
        if (!snap.valid || index < 0) return;
        const uintptr_t offset = r64(saved);
        const uintptr_t anim = r64(frame + f.destination_frame);
        if (!pointer(offset) || !pointer(anim)) return;
        // _refreshCachedGridParams boxed the configured currentConfig cell at anim[0x11f]/[0x123];
        // that is the cell calcPositionForCellX advanced by, i.e. the one `snap` must correct from.
        const uintptr_t cfg_cell = object(anim, f.cache_width);
        const uintptr_t cfg_height = object(anim, f.cache_height), inset = object(anim, f.cache_inset_y);
        if (!pointer(cfg_cell) || !pointer(cfg_height) || !pointer(inset)) return;
        double x = 0, y = 0;
        if (!snap.destination(int(index), scalar(cfg_cell + 7), scalar(cfg_height + 7), scalar(inset + 7),
                scalar(offset + 7), scalar(offset + 15), stamp, x, y)) return;
        std::memcpy(reinterpret_cast<void *>(offset + 7), &x, 8);
        std::memcpy(reinterpret_cast<void *>(offset + 15), &y, 8);
    } else if (kind == 5) {
        // The freshly allocated per-index anchor belongs to this normal animation.
        // Use the constrained paint origin for both axes (not only negative Y).
        const uintptr_t offset = r64(saved + 16), anim = r64(frame + f.anchor_frame);
        if (!pointer(offset) || !pointer(anim)) return;
        uint32_t flag = 0; std::memcpy(&flag, reinterpret_cast<const void *>(anim + f.edit_flag), 4);
        if (!(flag & 16)) return;
        const uintptr_t rw=object(anim,f.cache_width),rh=object(anim,f.cache_height),
            iw=object(anim,f.cache_icon_width),ih=object(anim,f.cache_icon_height),
            ix=object(anim,f.cache_inset_x),iy=object(anim,f.cache_inset_y);
        if(!pointer(rw)||!pointer(rh)||!pointer(iw)||!pointer(ih)||!pointer(ix)||!pointer(iy))return;
        double ax=0,ay=0,extra=0,ratio=0;
        if(!snap.painted(scalar(rw+7),scalar(rh+7),scalar(iw+7),scalar(ih+7),scalar(ix+7),scalar(iy+7),
                stamp,ax,ay,extra,ratio))return;
        std::memcpy(reinterpret_cast<void *>(offset+7),&ax,8);
        std::memcpy(reinterpret_cast<void *>(saved+160),&ay,8);

    }
}

/*
 * Read-only destination observer for FolderAnimController._calcRealIconPos.
 *
 * The source-side bank corrects the animation's START Offset. The DESTINATION is built by
 * _calcRealIconPos as `item.field + anim.cached`, where `anim.cached` (0x137/0x133) comes from
 * _refreshCachedGridParams and describes the CONFIGURED grid, not the constrained SliverGrid the
 * icon actually renders into. This probe records both halves so the landing can be compared with
 * the real rendered cell. It writes nothing.
 */
extern "C" void hc_folder_probe_body(uintptr_t saved, uintptr_t frame, unsigned kind, uintptr_t heap) {
    (void) frame;
    if (kind != 0 || !g_folder_probe_bound || !saved || !heap) return;
    const uint64_t stamp = __atomic_load_n(&hc_folder_layout_requested, __ATOMIC_ACQUIRE);
    if (!folder_preview_requested(stamp)) return;
    auto r64 = [](uintptr_t at) { uint64_t v = 0; std::memcpy(&v, reinterpret_cast<const void *>(at), 8); return v; };
    auto scalar = [](uintptr_t at) { double v = 0; std::memcpy(&v, reinterpret_cast<const void *>(at), 8); return v; };
    auto object = [heap](uintptr_t owner, int field) {
        uint32_t v = 0; std::memcpy(&v, reinterpret_cast<const void *>(owner + field), 4);
        return heap + uintptr_t(v);
    };
    auto pointer = [](uintptr_t p) { return p > 65536 && (p & 7) == 1; };
    // The splice sits on _calcRealIconPos' prologue, so its incoming args are still live here:
    // x1 = FolderAnimController, x2 = the folder item whose field carries the icon's origin.
    const uintptr_t anim = r64(saved + 8), item = r64(saved + 16);
    if (!pointer(anim) || !pointer(item)) return;
    if (g_folder_probe_cached_x < 0 || g_folder_probe_cached_y < 0) return;
    const uintptr_t cached_x = object(anim, g_folder_probe_cached_x);
    const uintptr_t cached_y = object(anim, g_folder_probe_cached_y);
    if (!pointer(cached_x) || !pointer(cached_y)) return;
    const double field_x = scalar(item + 7), field_y = scalar(item + 15);
    const double inset_x = scalar(cached_x + 7), inset_y = scalar(cached_y + 7);
    if (!std::isfinite(field_x) || !std::isfinite(field_y) || !std::isfinite(inset_x) || !std::isfinite(inset_y)) return;
    static std::atomic_uint reported{0};
    if ((reported.fetch_add(1, std::memory_order_relaxed) & 0xffU) < 64) {
        // Also print the constrained SliverGrid the folder actually renders with, so the cached
        // inset above can be checked against the real cell instead of trusted.
        const auto &s = g_folder_preview_snapshot;
        __android_log_print(ANDROID_LOG_INFO, kTag,
            "folder dest probe: field=(%.3f,%.3f) cached=(%.3f,%.3f) result=(%.3f,%.3f) item=%#llx"
            " snapvalid=%d cols=%d child=%.3f/%.3f cross=%.3f main=%.3f gridW=%.3f gaps=%.3f/%.3f",
            field_x, field_y, inset_x, inset_y, field_x + inset_x, field_y + inset_y,
            static_cast<unsigned long long>(item), s.valid ? 1 : 0, s.cols, s.child_width, s.child_height,
            s.cross_stride, s.main_stride, s.grid_width, s.cross_gap, s.main_gap);
    }
}

static thread_local double folder_layout_gap = 0;
static thread_local bool folder_layout_gap_valid = false;
extern "C" void hc_folder_layout_body(uintptr_t saved, uintptr_t pool, unsigned kind, uintptr_t heap) {
    if (kind >= 8 || !saved) return;
    auto read64 = [](uintptr_t at) { uint64_t value = 0; std::memcpy(&value, reinterpret_cast<const void *>(at), 8); return value; };
    auto scalar = [](uintptr_t at) { double value = 0; std::memcpy(&value, reinterpret_cast<const void *>(at), 8); return value; };
    const uintptr_t object = read64(saved), argument = read64(saved + 8);
    const uint64_t packed = __atomic_load_n(&hc_folder_layout_requested, __ATOMIC_ACQUIRE);
    const bool wide = (packed & 2) != 0;
    const uintptr_t d0 = saved + 160;
    if (kind == 1 || kind == 6) {
        const uint64_t zero = 0; // Original LDUR D0 clears V0's upper64.
        std::memcpy(reinterpret_cast<void *>(d0 + 8), &zero, 8);
    }
    if (kind == 0) {
        folder_layout_gap = scalar(argument + g_folder_gap_field);
        folder_layout_gap_valid = std::isfinite(folder_layout_gap) && folder_layout_gap >= 0 && folder_layout_gap <= 200;
    } else if (kind == 1) {
        double value = scalar(argument + g_folder_cell_width_field);
        if (wide && folder_layout_gap_valid) value = home_layout::folder_cell_width(value,
            scalar(object + g_folder_screen_width_field), scalar(object + g_folder_screen_height_field),
            folder_layout_gap, packed);
        std::memcpy(reinterpret_cast<void *>(d0), &value, 8);
    } else if (kind == 2 || kind == 3) {
        if (wide && folder_layout_gap_valid) { const double zero = 0; std::memcpy(reinterpret_cast<void *>(d0), &zero, 8); }
    } else if (kind == 6) {
        double value = scalar(object + g_folder_cling_width_field);
        uintptr_t config = 0;
        uint32_t rx = 0, root = 0;
        std::memcpy(&rx, reinterpret_cast<const void *>(object + g_folder_controller_config_field), 4);
        if ((rx & 7) == 1 && (!pool || rx != uint32_t(read64(pool + 0x40)))) {
            std::memcpy(&root, reinterpret_cast<const void *>((heap & ~uint64_t{0xffffffff}) + rx + g_folder_rx_value_field), 4);
            if ((root & 7) == 1 && (!pool || root != uint32_t(read64(pool + 0x40)))) config = (heap & ~uint64_t{0xffffffff}) + root;
        }
        const double width = config ? scalar(config + g_folder_screen_width_field) : 0;
        if (wide && std::isfinite(width) && width >= 100 && width <= 4000) value = width;
        std::memcpy(reinterpret_cast<void *>(d0), &value, 8);
    } else if (kind == 7 && (packed & 1) && pool && g_folder_inner_ready) {
        // Slot 7 sits at the common text/editor join after the text-only x3 reload.
        // The selected child is saved x3; the fresh Container remains in its local.
        // Rewriting the
        // alignment field before that replay means the launcher's own Container.build
        // later reads OUR value, so the enum identity, the StackFit and the Clip all
        // stay exactly as the launcher left them.
        //
        // Everything here is addressed off the saved x15 rather than off x29, because
        // the splice does not spill x29 and must not depend on the callee preserving
        // it: FP = saved_x15 + dart_save(32) + frame, and the owner local is owner_slot
        // below that. g_folder_inner_owner_local is that folded distance.
        const uintptr_t base = heap & ~uint64_t{0xffffffff};
        const uintptr_t x15_saved = read64(saved + 128);
        // The saved x15 is a GC-root stack pointer: it is non-zero on every real
        // entry, but the native save block is 8 raw bytes we do not own, so a zero
        // there would fault on the dereference below. Refuse instead.
        if (x15_saved == 0) return;
        uint32_t owner_off = 0;
        std::memcpy(&owner_off, reinterpret_cast<const void *>(x15_saved + g_folder_inner_owner_local), 4);
        const uintptr_t owner = base + owner_off;
        // The editor selects a different child at this join. Preserve it exactly,
        // even when an unrelated field happens to equal an alignment pool root.
        if (read64(saved + 24) != owner) return;
        // Refuse anything but a live Container whose alignment is one of the two
        // AlignmentDirectional roots the launcher itself resolves between, or null.
        // A Container carrying some other alignment was built for a different call
        // site and must keep it - a mis-owned write is indistinguishable from a
        // layout bug, which is the one failure mode worth refusing to risk.
        if (owner_off != 0 && (owner & 7) == 1) {
            uint32_t cur = 0, center = 0, low = 0, high = 0;
            std::memcpy(&cur, reinterpret_cast<const void *>(owner + g_folder_inner.alignment), 4);
            std::memcpy(&center, reinterpret_cast<const void *>(pool + g_folder_inner.center_pool), 4);
            std::memcpy(&low, reinterpret_cast<const void *>(pool + g_folder_inner.direction_pool[0]), 4);
            std::memcpy(&high, reinterpret_cast<const void *>(pool + g_folder_inner.direction_pool[1]), 4);
            bool known = cur == 0 || cur == low || cur == high || cur == center;
            if(!known&&g_folder_title_alignment_axes[0]>0&&g_folder_title_alignment_axes[1]>0
                &&(cur&7)==1&&(center&7)==1){
                const auto current=base+cur,root=base+center;
                if(((read64(current-1)>>12)&0xfffff)==((read64(root-1)>>12)&0xfffff)){
                    const double x=scalar(current+g_folder_title_alignment_axes[0]),y=scalar(current+g_folder_title_alignment_axes[1]);
                    known=(x==-1||x==0||x==1)&&y==0;
                }
            }
            if (known && center != 0 && (center & 7) == 1 && center != cur) {
                std::memcpy(reinterpret_cast<void *>(owner + g_folder_inner.alignment), &center, 4);
                static std::atomic_uint reported{0};
                if (!(reported.load(std::memory_order_relaxed) & 1U)
                    && !(reported.fetch_or(1U, std::memory_order_relaxed) & 1U))
                    __android_log_print(ANDROID_LOG_INFO, kTag,
                        "folder inner alignment rewritten: align=%#x cur=%#x dirs=%#x/%#x -> center=%#x bit=%u",
                        g_folder_inner.alignment, cur, low, high, center, g_folder_inner.direction_bit);
            }
            if (known && center != 0 && (center & 7) == 1) {
                uint32_t padding = 0, fresh = 0;
                std::memcpy(&padding, reinterpret_cast<const void *>(owner + g_folder_inner.padding), 4);
                std::memcpy(&fresh, reinterpret_cast<const void *>(x15_saved + 32
                    + g_folder_inner.frame - g_folder_inner.inset_slot), 4);
                // Both references must identify the EdgeInsets initialized in this
                // closure. Never write a pooled/shared padding object or an editor.
                if (padding != 0 && padding == fresh && (padding & 7) == 1
                    && padding != uint32_t(read64(pool + 0x40))) {
                    const uintptr_t inset = base + padding + g_folder_inner.inset;
                    const double left = scalar(inset), top = scalar(inset + 8);
                    const double right = scalar(inset + 16), bottom = scalar(inset + 24);
                    // Centering inside left-only padding shifts the title by L/2.
                    // Mirror the existing margin so long titles keep equal gutters.
                    if (std::isfinite(left) && left > 0 && top == 0 && right == 0 && bottom == 0) {
                        std::memcpy(reinterpret_cast<void *>(inset + 16), &left, 8);
                        static std::atomic_bool reported{false};
                        if (!reported.exchange(true, std::memory_order_relaxed))
                            __android_log_print(ANDROID_LOG_INFO, kTag,
                                "folder title padding centered: left=%g right=%g -> %g fresh_local=%#x",
                                left, right, left, g_folder_inner.inset_slot);
                    }
                }
            }
        }
    } else if ((packed & 1) && pool) {
        const uintptr_t center = read64(pool + g_folder_center_pool);
        // Pool entries are GC roots; reread on every build. The enums must share their
        // class, with index start=4 and center=2. No pool scan, allocation or constant writes.
        uint64_t start_index = 0, center_index = 0;
        if ((argument & 7) == 1 && (center & 7) == 1
            && ((read64(argument - 1) >> 12) & 0xfffff) == ((read64(center - 1) >> 12) & 0xfffff)) {
            std::memcpy(&start_index, reinterpret_cast<const void *>(argument + g_folder_enum_index_field), 8);
            std::memcpy(&center_index, reinterpret_cast<const void *>(center + g_folder_enum_index_field), 8);
            if (start_index == 4 && center_index == 2) std::memcpy(reinterpret_cast<void *>(saved + 8), &center, 8);
        }
    }
}

extern "C" uint64_t hc_title_custom_label(uint64_t original,uint64_t model,uint64_t heap,
    uint64_t thread,uint64_t dispatch,uint64_t null_object,uint32_t) {
    g_title_custom_hits.fetch_add(1,std::memory_order_relaxed);
    if(!g_title_custom_bound.load(std::memory_order_acquire))return original;
    const auto names=std::atomic_load_explicit(&g_title_names,std::memory_order_acquire);
    if(!names||names->empty())return original;
    const auto& routing=g_custom_title_routing;const auto& f=routing.feature;
    home_title::CustomResult why{};home_title::ModelTrace trace;
    const auto result=home_title::custom_label(original,model,heap,thread,dispatch,null_object,
        routing.base+f.component,routing.base+f.pin,*names,f.model,f.strings,&why,&trace);
    if(why==home_title::CustomResult::Applied)g_title_custom_applied.fetch_add(1,std::memory_order_relaxed);
    else if(why!=home_title::CustomResult::Neutral&&why!=home_title::CustomResult::NoMatch){
        g_title_custom_model_cid.store(trace.cid,std::memory_order_relaxed);
        g_title_custom_package_cid.store(trace.package_cid,std::memory_order_relaxed);
        g_title_custom_method.store(trace.method,std::memory_order_relaxed);
        g_title_custom_skip_reasons.fetch_or(1u<<unsigned(why),std::memory_order_release);
    }
    return result;
}

// Replay the proved non-call window, root the new label in the ORIGINAL stack
// slot, and resume at its ORIGINAL allocator BL. No Dart API/GC call in C.
extern "C" void hc_customtitle_body(home_layout::recent_render::Registers* saved,unsigned action) {
    if(!saved||action>1)return;
    const auto& r=g_custom_title_routing;const auto& s=r.feature.sites[action];
    const auto frame=saved->x[29],heap=saved->x[28];
    const auto resolve=[&](uint64_t original,uint64_t model) {
        return hc_title_custom_label(original,model,heap,saved->x[26],saved->x[21],saved->x[22],action);
    };
    if(action==0){
        home_layout::features::replay_shortcut_label(s,saved->x,resolve);
    }else{
        uint64_t model=0;
        std::memcpy(&model,reinterpret_cast<const void*>(frame+s.model_frame),8);
        std::memcpy(reinterpret_cast<void*>(frame+s.aux_frame),&saved->x[1],8);
        saved->x[2]=resolve(home_title::dart_field(saved->x[0],s.label_field,heap),model);
        std::memcpy(reinterpret_cast<void*>(frame+s.label_frame),&saved->x[2],8);
    }
    saved->branch=r.base+s.owner+s.resume;
}

extern "C" uint32_t hc_title_is_new_asset(uint64_t text) {
    return home_title::new_install_asset(text) ? 1U : 0U;
}

// This callback cannot call Dart or trigger GC. Neither closure nor parent
// escapes it. The original allocator has already returned on either fast or
// slow paths; the closure entrypoint/caller pair identifies its actual consumer.
extern "C" WidgetBuildResult hc_widget_scale_build(uint64_t closure,uint64_t frame,uint64_t caller,
    uint64_t thread,uint64_t pool,uint64_t null_value) {
    const auto routing=std::atomic_load_explicit(&g_widget_routing,std::memory_order_acquire);
    if(!routing)return {closure,0};
    const auto& feature=routing->feature;
    const uint64_t bits=__atomic_load_n(&hc_widget_scale_bits,__ATOMIC_ACQUIRE);
    double scale=1;std::memcpy(&scale,&bits,8);
    home_layout::WidgetScaleResult why{};
    const auto routed=home_layout::complete_widget_observer(closure,frame,caller,routing->base,
        thread,pool,null_value,scale,feature.builders,feature.layout,&why);
    if(!routed.handled)return routed;
    __atomic_fetch_add(&hc_widget_scale_hits,uint64_t{1},__ATOMIC_RELAXED);
    if(why==home_layout::WidgetScaleResult::Applied) {
        __atomic_fetch_add(&hc_widget_scale_applied,uint64_t{1},__ATOMIC_RELAXED);
        __atomic_store_n(&hc_widget_scale_applied_bits,bits,__ATOMIC_RELEASE);
    }
    static std::atomic_uint reasons{0};
    if(why!=home_layout::WidgetScaleResult::Applied&&why!=home_layout::WidgetScaleResult::Neutral) {
        const auto bit=uint32_t{1}<<static_cast<unsigned>(why);
        if(!(reasons.fetch_or(bit,std::memory_order_relaxed)&bit))
            __android_log_print(ANDROID_LOG_WARN,kTag,"widget scale runtime skipped factor=%.4f reason=%s; original Observer preserved",scale,home_layout::widget_scale_result_name(why));
    }
    return routed;
}

// Only native stack identities and unboxed scalars cross these callbacks. The
// selected PreviewItemInfo stays in the original Dart call's roots. No object
// pointer or new Dart stack-map slot is retained across the original Rx calls.
namespace {
std::atomic_uint64_t g_folder_preview_generation{1};
home_layout::FolderPreviewReturnState& folder_preview_state() {
    struct Local {
        uint64_t generation=0;
        home_layout::FolderPreviewReturnState state;
    };
    static thread_local Local local;
    const auto generation=g_folder_preview_generation.load(std::memory_order_acquire);
    if(local.generation!=generation){local.state.reset();local.generation=generation;}
    return local.state;
}
}
namespace {struct MediumSpan {uintptr_t frame=0;uint64_t width=0,height=0;};thread_local MediumSpan medium_span;}
extern "C" void hc_folder_closed_size_body(uintptr_t saved,uintptr_t frame) {
    if(!nhk::slot_ready(g_slots[kFolderClosedSizeSlot])||!saved||!frame)return;
    auto read=[]<class T>(uintptr_t at){T value;std::memcpy(&value,reinterpret_cast<const void*>(at),sizeof(T));return value;};
    const auto metadata=read.operator()<uintptr_t>(saved+8);
    if((metadata&7)!=1)return;
    const auto& f=hc_folder_closed_shape;
    const auto x=read.operator()<int64_t>(metadata+f.width_span);
    const auto y=read.operator()<int64_t>(metadata+f.height_span);
    if(x<1||x>16||y<1||y>16)return;
    uint64_t bits=0x3ff0000000000000ULL;
    if(x==1&&y==1)bits=__atomic_load_n(&hc_small_folder_scale_bits,__ATOMIC_ACQUIRE);
    else if(x==3&&y==1)bits=__atomic_load_n(&hc_medium_folder_scale_bits[0],__ATOMIC_ACQUIRE);
    else if(x==1&&y==3)bits=__atomic_load_n(&hc_medium_folder_scale_bits[1],__ATOMIC_ACQUIRE);
    else bits=__atomic_load_n(&hc_big_folder_scale_bits,__ATOMIC_ACQUIRE);
    double factor;std::memcpy(&factor,&bits,8);
    const double width=read.operator()<double>(frame+f.width_frame),base=read.operator()<double>(saved+160+2*16);
    if(!std::isfinite(factor)||factor<.6||factor>1.4||!std::isfinite(width)||!std::isfinite(base)
        ||width<=0||width>4096||base<=0||base>4096)return;
    const double scaled_width=width*factor,scaled_base=base*factor;
    std::memcpy(reinterpret_cast<void*>(frame+f.width_frame),&scaled_width,8);
    std::memcpy(reinterpret_cast<void*>(saved+160+2*16),&scaled_base,8);
}
extern "C" void hc_medium_folder_begin(){medium_span={};}
extern "C" void hc_medium_folder_capture(uintptr_t frame,uint64_t width,uint64_t height){
    medium_span={frame,width,height};
    static unsigned reports=0;
    if(reports++<8)__android_log_print(ANDROID_LOG_INFO,kTag,"medium folder original spans=%llu/%llu kind=%u frame=%#llx",
        static_cast<unsigned long long>(width),static_cast<unsigned long long>(height),
        home_layout::features::medium_folder_kind(width,height),static_cast<unsigned long long>(frame));
}
extern "C" void hc_medium_folder_geometry(uintptr_t strategy,uintptr_t caller,uintptr_t frame) {
    if(!__atomic_load_n(&hc_folder_icon_scale_enabled,__ATOMIC_ACQUIRE))return;
    const int64_t* fields=nullptr;unsigned count=0,kind=0;uint64_t bits=0x3ff0000000000000ULL;
    if(caller==hc_folder_icon_scale_caller) {
        fields=hc_folder_icon_scale_fields;count=4;bits=__atomic_load_n(&hc_small_folder_scale_bits,__ATOMIC_ACQUIRE);
    } else if(caller==hc_folder_icon_scale_big_caller) {
        auto span=medium_span;medium_span={};
        if(!__atomic_load_n(&hc_medium_folder_ready,__ATOMIC_ACQUIRE)||span.frame!=frame)return;
        if((span.width|span.height)&1||span.width<2||span.height<2||span.width>32||span.height>32)return;
        kind=home_layout::features::medium_folder_kind(span.width,span.height);
        if(kind)bits=__atomic_load_n(&hc_medium_folder_scale_bits[kind-1],__ATOMIC_ACQUIRE);
        else bits=__atomic_load_n(&hc_big_folder_scale_bits,__ATOMIC_ACQUIRE);
        fields=hc_folder_icon_scale_big_fields;count=13;
        if(kind)__atomic_fetch_add(&hc_medium_folder_hits[kind-1],uint64_t{1},__ATOMIC_RELAXED);
    } else return;
    double factor=1;std::memcpy(&factor,&bits,sizeof(factor));
    if(!std::isfinite(factor)||factor<.6||factor>1.4)return;
    if(factor==1)return;
    double values[13]{};
    for(unsigned i=0;i<count;++i){
        std::memcpy(&values[i],reinterpret_cast<const void*>(strategy+fields[i]),8);
        if(!std::isfinite(values[i])||std::abs(values[i])>4096)return;
    }
    for(unsigned i=0;i<count;++i){values[i]*=factor;std::memcpy(reinterpret_cast<void*>(strategy+fields[i]),&values[i],8);}
    if(kind&&factor!=1)__atomic_fetch_add(&hc_medium_folder_applied[kind-1],uint64_t{1},__ATOMIC_RELAXED);
}
extern "C" void hc_folder_preview_capture(uintptr_t frame,uint64_t width,uint64_t height) {
    // Capture even before all three sites are armed: an in-flight invocation
    // without a capture must safely use stock dimensions at both consumers.
    // This legacy landing override is shared by every folder. Enabling only a
    // medium-folder switch must not activate it for unscaled small/large
    // folders: their original animation already applies its preview transform.
    // Medium geometry is produced in its own strategy, independently of this gate.
    // An invalid capture also discards any aborted invocation at this frame.
    constexpr uint64_t neutral=0x3ff0000000000000ULL;
    if(__atomic_load_n(&hc_small_folder_scale_bits,__ATOMIC_ACQUIRE)==neutral
        &&__atomic_load_n(&hc_big_folder_scale_bits,__ATOMIC_ACQUIRE)==neutral)width=height=0;
    folder_preview_state().capture(frame,width,height);
}
extern "C" home_layout::FolderPreviewReturnValue hc_folder_preview_take(uintptr_t frame,uint64_t height) {
    // Once width was accepted, finish the same pair if readiness changes. The
    // state rejects height-only/missing/evicted captures without guessing data.
    if(!height&&!__atomic_load_n(&hc_folder_preview_return_enabled,__ATOMIC_ACQUIRE))return {};
    const auto value=folder_preview_state().take(frame,height!=0);
    if(height&&value.applied) {
        const auto before=__atomic_fetch_add(&hc_folder_preview_return_hits,uint64_t{1},__ATOMIC_RELAXED);
        if(!before)__android_log_print(ANDROID_LOG_INFO,kTag,
            "feature=folder_preview_return applied selected-preview width/height pair; no extra scale multiplier or Dart allocation");
    }
    return value;
}

extern "C" void hc_home_diagnostic_sample() {
    nhk::android_diagnostics::counter("home.scale.medium_horizontal","横向 3×1 中文件夹缩放",
        __atomic_load_n(&hc_medium_folder_hits[0],__ATOMIC_RELAXED),__atomic_load_n(&hc_medium_folder_applied[0],__ATOMIC_RELAXED));
    nhk::android_diagnostics::counter("home.scale.medium_vertical","纵向 3×1 中文件夹缩放",
        __atomic_load_n(&hc_medium_folder_hits[1],__ATOMIC_RELAXED),__atomic_load_n(&hc_medium_folder_applied[1],__ATOMIC_RELAXED));
    nhk::android_diagnostics::counter("home.title.custom","自定义应用标题",g_title_custom_hits.load(std::memory_order_relaxed),g_title_custom_applied.load(std::memory_order_relaxed));
    const auto reasons=g_title_custom_skip_reasons.load(std::memory_order_relaxed);
    const auto fresh=reasons&~g_title_custom_skip_reported.exchange(reasons,std::memory_order_relaxed);
    for(unsigned i=0;i<=unsigned(home_title::CustomResult::InvalidLayout);++i)if(fresh&(1u<<i))
        __android_log_print(ANDROID_LOG_WARN,kTag,"custom title runtime skipped reason=%s model_cid=%u package_cid=%u method=%#llx expected=%#llx pin=%#llx; original label retained",
            home_title::custom_result_name(static_cast<home_title::CustomResult>(i)),g_title_custom_model_cid.load(),g_title_custom_package_cid.load(),
            static_cast<unsigned long long>(g_title_custom_method.load()),static_cast<unsigned long long>(g_custom_title_routing.base+g_custom_title_routing.feature.component),
            static_cast<unsigned long long>(g_custom_title_routing.base+g_custom_title_routing.feature.pin));
    nhk::android_diagnostics::counter("home.scale.icon","普通图标缩放",__atomic_load_n(&hc_icon_width_hits,__ATOMIC_RELAXED)+__atomic_load_n(&hc_desktop_icon_width_hits,__ATOMIC_RELAXED)+__atomic_load_n(&hc_dock_icon_width_hits,__ATOMIC_RELAXED));
    nhk::android_diagnostics::counter("home.scale.widget","小组件缩放",__atomic_load_n(&hc_widget_scale_hits,__ATOMIC_RELAXED),__atomic_load_n(&hc_widget_scale_applied,__ATOMIC_RELAXED));
    nhk::android_diagnostics::counter("home.folder.preview_return","文件夹预览归位",__atomic_load_n(&hc_folder_preview_return_hits,__ATOMIC_RELAXED),__atomic_load_n(&hc_folder_preview_return_hits,__ATOMIC_RELAXED));
    nhk::android_diagnostics::counter("home.drawer.search","隐藏抽屉搜索框",g_drawer_hits.load(std::memory_order_relaxed),g_drawer_applied.load(std::memory_order_relaxed));
    nhk::android_diagnostics::counter("home.infinite_scroll","桌面无限滚动",g_infinite_hits.load(std::memory_order_relaxed),g_infinite_applied.load(std::memory_order_relaxed));
    const auto haptic=hc_recents_haptic_counters();
    nhk::android_diagnostics::counter("home.recents.haptic","最近任务卡片滑动振动",haptic.samples,haptic.delivered);
    nhk::android_diagnostics::counter("home.recents.close_haptic","最近任务上滑关闭卡片振动",haptic.close_queued,haptic.close_delivered);
    nhk::android_diagnostics::counter("home.shortcuts","桌面快捷方式管理",g_shortcuts_hits.load(std::memory_order_relaxed),g_shortcuts_applied.load(std::memory_order_relaxed));
    nhk::android_diagnostics::counter("home.prestart","禁止应用预加载",g_prestart_hits.load(std::memory_order_relaxed),g_prestart_blocked.load(std::memory_order_relaxed));
}

extern "C" void hc_drawer_body(home_layout::recent_render::Registers* saved,unsigned action) {
    if(!saved||action>=2)return;
    g_drawer_hits.fetch_add(1,std::memory_order_relaxed);
    const bool ready=g_drawer_search_ready.load(std::memory_order_acquire),hidden=g_drawer_search_requested.load(std::memory_order_acquire);
    const auto original=reinterpret_cast<uintptr_t>(hc_drawer_originals[action]);
    const bool applied=action==0
        ?home_layout::drawer_render::apply(*saved,ready,hidden,original,g_drawer_child_frame.load(std::memory_order_acquire))
        :home_layout::drawer_render::finder(*saved,ready,hidden,original,g_drawer_blank_factory.load(std::memory_order_acquire));
    if(applied)g_drawer_applied.fetch_add(1,std::memory_order_relaxed);
}

extern "C" void hc_recentshaptic_body(home_layout::recent_render::Registers* saved,unsigned action) {
    if(!saved||action>=7)return;
    saved->branch=reinterpret_cast<uintptr_t>(hc_recentshaptic_originals[action]);
    if(!__atomic_load_n(&hc_recents_haptic_gate,__ATOMIC_ACQUIRE))return;
    const auto plan=std::atomic_load_explicit(&g_recents_haptic_routing,std::memory_order_acquire);
    if(!plan)return;
    // All reads are of this synchronous callback's borrowed Dart arguments and
    // the exact fields its original consumer reads. No managed call/GC occurs,
    // and no pointer survives this callback. No maps, syscalls or Binder reads.
    const auto read=[](uintptr_t at,void* out,size_t size){if(!at||at>UINTPTR_MAX-size)return false;
        std::memcpy(out,reinterpret_cast<const void*>(at),size);return true;};
    hc_recents_haptic_observe(home_layout::haptic::observe(*saved,*plan,action,read));
}

extern "C" void hc_shortcuts_body(home_layout::recent_render::Registers* saved,unsigned) {
    if(!saved)return;
    g_shortcuts_hits.fetch_add(1,std::memory_order_relaxed);
    if(home_layout::features::shortcuts::apply(*saved,g_shortcuts_ready.load(std::memory_order_acquire),
        reinterpret_cast<uintptr_t>(hc_shortcuts_original)))g_shortcuts_applied.fetch_add(1,std::memory_order_relaxed);
}

extern "C" void hc_shareapk_body(home_layout::recent_render::Registers* saved, unsigned) {
    if (!saved) return;
    bool enabled = g_share_apk_ready.load(std::memory_order_acquire)
        && g_share_apk_click_ready.load(std::memory_order_acquire)
        && g_share_apk_requested.load(std::memory_order_acquire);
#ifdef HYPERCEILER_HYOS_BACKEND
    enabled = enabled && hyos_control::feature_enabled(hyos_control::kShareApk);
#endif
    if (home_layout::features::shortcut_actions::apply_share_apk(*saved, enabled,
            reinterpret_cast<uintptr_t>(hc_shareapk_original),
            g_share_apk_return.load(std::memory_order_acquire)))
        g_share_apk_applied.store(true, std::memory_order_relaxed);
}

extern "C" void hc_shareapkclick_body(home_layout::recent_render::Registers* saved, unsigned) {
    saved->branch = reinterpret_cast<uintptr_t>(hc_shareapkclick_original);
    if (!g_share_apk_ready.load(std::memory_order_acquire)
        || !g_share_apk_click_ready.load(std::memory_order_acquire)
        || !g_share_apk_requested.load(std::memory_order_acquire)) return;
#ifdef HYPERCEILER_HYOS_BACKEND
    if (!hyos_control::feature_enabled(hyos_control::kShareApk)) return;
#endif
    if (home_layout::features::shortcut_actions::apply_share_apk_click(*saved,
            [](uintptr_t address, auto& value) {
                return nhk::safe_read(address, std::as_writable_bytes(std::span(&value, 1)));
            })) {
        __android_log_print(ANDROID_LOG_INFO, kTag, "share APK click outcome=using_package");
        return;
    }
    __android_log_print(ANDROID_LOG_INFO, kTag, "share APK click outcome=%s",
        home_layout::features::shortcut_actions::share_apk_click_result(*saved));
}

extern "C" void hc_freeformshortcut_body(home_layout::recent_render::Registers* saved, unsigned) {
    if (!saved) return;
    bool enabled = g_freeform_shortcut_ready.load(std::memory_order_acquire)
        && g_freeform_shortcut_requested.load(std::memory_order_acquire);
#ifdef HYPERCEILER_HYOS_BACKEND
    enabled = enabled && hyos_control::feature_enabled(hyos_control::kFreeformShortcut);
#endif
    if (home_layout::features::shortcut_actions::apply_freeform(*saved, enabled,
            reinterpret_cast<uintptr_t>(hc_freeformshortcut_original),
            g_freeform_shortcut_resume.load(std::memory_order_acquire)))
        g_freeform_shortcut_applied.store(true, std::memory_order_relaxed);
}

extern "C" void hc_freeformshortcutclick_body(home_layout::recent_render::Registers* saved, unsigned) {
    saved->branch = reinterpret_cast<uintptr_t>(hc_freeformshortcutclick_original);
    if (!g_freeform_shortcut_ready.load(std::memory_order_acquire)
        || !g_freeform_shortcut_requested.load(std::memory_order_acquire)) return;
#ifdef HYPERCEILER_HYOS_BACKEND
    if (!hyos_control::feature_enabled(hyos_control::kFreeformShortcut)) return;
#endif
    __android_log_print(ANDROID_LOG_INFO, kTag, "freeform shortcut click outcome=%s",
        home_layout::features::shortcut_actions::freeform_click_result(*saved));
}

extern "C" void hc_shortcutmenu_body(home_layout::recent_render::Registers* saved, unsigned) {
    if (!saved) return;
    g_shortcut_menu_hits.fetch_add(1, std::memory_order_relaxed);
    bool enabled = g_shortcut_menu_ready.load(std::memory_order_acquire)
        && g_shortcut_menu_requested.load(std::memory_order_acquire);
#ifdef HYPERCEILER_HYOS_BACKEND
    enabled = enabled && hyos_control::feature_enabled(hyos_control::kShortcutMenu);
#endif
    if (home_layout::features::shortcut_menu::apply(*saved, enabled,
            reinterpret_cast<uintptr_t>(hc_shortcutmenu_original)))
        g_shortcut_menu_applied.fetch_add(1, std::memory_order_relaxed);
}

extern "C" void hc_report_body(home_layout::recent_render::Registers* saved,unsigned) {
    if(!saved)return;
    g_report_hits.fetch_add(1,std::memory_order_relaxed);
    if(home_layout::report_render::apply(*saved,g_report_ready.load(std::memory_order_acquire),
        g_report_requested.load(std::memory_order_acquire),reinterpret_cast<uintptr_t>(hc_report_original)))
        g_report_applied.fetch_add(1,std::memory_order_relaxed);
}

extern "C" void hc_infinite_body(home_layout::recent_render::Registers* saved,unsigned action) {
    if(!saved||action>=kInfiniteSlotCount)return;
    saved->branch=reinterpret_cast<uintptr_t>(hc_infinite_originals[action]);
    if(!g_infinite_ready.load(std::memory_order_acquire)){
        g_infinite_pending={};return;
    }
    const auto read=[](uintptr_t at,auto& value){if(at<4096)return false;std::memcpy(&value,reinterpret_cast<const void*>(at),sizeof(value));return true;};
    if(action==0){
        g_infinite_pending={};
        if(!g_infinite_requested.load(std::memory_order_acquire))return;
        g_infinite_hits.fetch_add(1,std::memory_order_relaxed);
        home_layout::infinite_scroll::ReleaseTrace trace;
        if(home_layout::infinite_scroll::enter(*saved,g_infinite_pending,g_infinite_routing.plan,g_infinite_routing.base,read,&trace))
            g_infinite_armed.fetch_add(1,std::memory_order_relaxed);
        if(!g_infinite_trace_lock.test_and_set(std::memory_order_acquire)){
            // Settling may immediately call the factory again after the drag
            // has been disposed. Keep the last actual manual release visible.
            if(trace.reason>=home_layout::infinite_scroll::ReleaseReason::Scalar
                ||g_infinite_trace.reason<home_layout::infinite_scroll::ReleaseReason::Scalar)g_infinite_trace=trace;
            g_infinite_trace_lock.clear(std::memory_order_release);
        }
    }else if(home_layout::infinite_scroll::finish(*saved,g_infinite_pending,g_infinite_routing.plan,g_infinite_routing.base,read,action==2)){
        g_infinite_applied.fetch_add(1,std::memory_order_relaxed);
    }
}

extern "C" void hc_prestart_body(home_layout::recent_render::Registers* saved,unsigned) {
    if(!saved)return;
    g_prestart_hits.fetch_add(1,std::memory_order_relaxed);
    if(home_prestart::apply(*saved,g_prestart_ready.load(std::memory_order_acquire),
        hyperceiler_home_prestart_disabled(),reinterpret_cast<uintptr_t>(hc_prestart_original)))
        g_prestart_blocked.fetch_add(1,std::memory_order_relaxed);
}

extern "C" void hc_recent_body(home_layout::recent_render::Registers* saved,unsigned index) {
    if(!saved||index>=64)return;
    saved->branch=reinterpret_cast<uintptr_t>(hc_recent_originals[index]);
    if(!g_recent_ready.load(std::memory_order_acquire))return;
    const auto routing=std::atomic_load_explicit(&g_recent_routing,std::memory_order_acquire);
    const auto config=std::atomic_load_explicit(&g_recent_config,std::memory_order_acquire);
    if(!routing||!config||index>=routing->plan.sites.size())return;
    g_recent_hits[index].fetch_add(1,std::memory_order_relaxed);
    using Action=home_layout::features::recent::Action;
    const auto action=routing->plan.sites[index].action;
    if(action==Action::CloseHaptic||action==Action::CloseStockHaptic){
        if(hc_recents_close_haptic_active()&&routing->plan.close_haptic){
            if(action==Action::CloseHaptic)hc_recents_close_haptic_commit();
            else saved->branch=routing->base+routing->plan.close_haptic->after_stock;
            g_recent_applied[index].fetch_add(1,std::memory_order_relaxed);
        }
        return;
    }
    const auto result=home_layout::recent_render::apply(routing->plan,routing->plan.sites[index],*saved,*config,routing->base);
    using Result=home_layout::recent_render::Result;
    if(result==Result::Applied)g_recent_applied[index].fetch_add(1,std::memory_order_relaxed);
    else if(result!=Result::Neutral&&result!=Result::UnknownCaller){
        const uint32_t bit=1u<<unsigned(result);
        g_recent_skips[index].fetch_or(bit,std::memory_order_relaxed);
        // Header visibility depends on which constructor path the launcher takes, and a
        // wrong path writes into an object nothing renders. One line per site per three
        // seconds keeps "applied but invisible" separable from "never applied" on device
        // without turning a per-card call into a log flood.
        if(rate_limited(g_recent_skip_trace[index],3)) {
            const auto& site=routing->plan.sites[index];
            __android_log_print(ANDROID_LOG_WARN,kTag,
                "recents skip site=%u va=%#x action=%u setting=%d selected=%d reason=%s; stock retained",
                index,site.va,unsigned(site.action),site.setting,config->values[site.setting],
                home_layout::recent_render::reason(result));
        }
    }
    if(result==Result::Applied
        &&(config->values[home_layout::RecentConfig::HideIcon]||config->values[home_layout::RecentConfig::HideText])
        &&rate_limited(g_recent_apply_trace[index],5)) {
        const auto& site=routing->plan.sites[index];
        const auto& trace=home_layout::recent_render::g_visibility_trace;
        __android_log_print(ANDROID_LOG_INFO,kTag,
            "recents apply site=%u va=%#x action=%u setting=%d selected=%d hide_icon=%d hide_text=%d applied=%llu text=%d object=%#llx before=%#x after=%#x",
            index,site.va,unsigned(site.action),site.setting,config->values[site.setting],
            config->values[home_layout::RecentConfig::HideIcon],
            config->values[home_layout::RecentConfig::HideText],
            static_cast<unsigned long long>(g_recent_applied[index].load(std::memory_order_relaxed)),
            trace.text?1:0,static_cast<unsigned long long>(trace.object),trace.before,trace.after);
    }
}

extern "C" uint64_t hc_title_color_clone(uint64_t color, uint64_t thread) {
    const auto argb = g_title_color.load(std::memory_order_acquire);
    const auto result = home_title::clone_color(color, thread, argb, g_title_color_layout);
    static std::atomic_bool reported{false};
    if (!reported.load(std::memory_order_relaxed)
        && !reported.exchange(true, std::memory_order_relaxed)) {
        uint64_t header = 0, top = 0, end = 0;
        if (color & 1U) std::memcpy(&header, reinterpret_cast<const void *>(color - 1), 8);
        if (thread && g_title_color_layout.usable()) {
            std::memcpy(&top, reinterpret_cast<const void *>(thread + g_title_color_layout.top), 8);
            std::memcpy(&end, reinterpret_cast<const void *>(thread + g_title_color_layout.end), 8);
        }
        __android_log_print(ANDROID_LOG_INFO, kTag,
            "title color first-render cid=%#llx cloned=%d top_align=%llu nursery_room=%llu argb=%#x",
            static_cast<unsigned long long>((header >> 12) & 0xfffffU), result != color ? 1 : 0,
            static_cast<unsigned long long>(top & 15),
            static_cast<unsigned long long>(end > top ? end - top : 0),
            static_cast<unsigned>(argb));
    }
    return result;
}

// Both callbacks run on the corresponding Dart thread. Settings publication
// never accesses this cache; different isolates cannot mix rendered geometry.
static thread_local home_layout::WorkspaceRenderSnapshot rendered_workspace;

extern "C" void hc_big_folder_size_body(uintptr_t frame,uint64_t heap,uintptr_t saved,
    unsigned kind,uintptr_t thread,uintptr_t null) {
    const bool ready=__atomic_load_n(&hc_big_folder_size_enabled,__ATOMIC_ACQUIRE)!=0;
    const double side=ready?g_knobs[4].delta_dp.load(std::memory_order_relaxed):0;
    home_layout::big_folder_size_body(frame,heap,saved,kind,thread,null,g_big_folder_size_fields,
        g_grid_field,side,ready,g_big_folder_size_begin,g_big_folder_size_end,&rendered_workspace);
}

extern "C" void hc_layout_folder_body(uintptr_t frame, uint64_t heap, uintptr_t saved,
    unsigned kind, uintptr_t thread) {
    const bool ready = __atomic_load_n(&hc_layout_folder_enabled, __ATOMIC_ACQUIRE) != 0;
    const int top = ready ? g_knobs[2].delta_dp.load(std::memory_order_relaxed) : 0;
    const int bottom = ready ? g_knobs[3].delta_dp.load(std::memory_order_relaxed) : 0;
    const int side = ready ? g_knobs[4].delta_dp.load(std::memory_order_relaxed) : 0;
    const uint64_t hits_before = rendered_workspace.hits;
    const bool valid = home_layout::folder_geometry_body(frame, heap, saved, kind, top, bottom, side,
        &rendered_workspace, &g_grid_field,&g_folder_geometry_contract,thread);
    const bool render_hit = rendered_workspace.hits != hits_before;
    const uint64_t count = __atomic_fetch_add(&hc_layout_folder_hits[kind], uint64_t{1}, __ATOMIC_RELAXED);
    if (count < 4 || (render_hit && !(rendered_workspace.logged_hits & (1u << kind)))) {
        if (render_hit) rendered_workspace.logged_hits |= 1u << kind;
        __android_log_print(ANDROID_LOG_INFO, "HyperCeiler.HomeLayout",
            "folder geometry body kind=%u ready=%d delta=%d/%d/%d valid=%d render-hit=%d",
            kind, ready ? 1 : 0, top, bottom, side, valid ? 1 : 0, render_hit ? 1 : 0);
        if (kind == 0 || kind == 2) {
            // Diagnostic scalars only; never dereference cached Dart identity.
            for (const auto &l : rendered_workspace.layouts) if (l.grid != 0) {
                __android_log_print(ANDROID_LOG_INFO, "HyperCeiler.HomeLayout",
                    "folder rendered grid cols=%lld rows=%lld raw=%.3f/%.3f inset=%.3f/%.3f stride=%.3f/%.3f",
                    static_cast<long long>(l.columns), static_cast<long long>(l.rows),
                    l.raw_width, l.raw_height, l.side, l.top, l.width, l.height);
            }
        }
    }
}

extern "C" void hc_layout_drop_body(uintptr_t frame, uint64_t heap, uintptr_t saved,
    unsigned kind) {
    const int top = g_knobs[2].delta_dp.load(std::memory_order_relaxed);
    const int bottom = g_knobs[3].delta_dp.load(std::memory_order_relaxed);
    const int side = g_knobs[4].delta_dp.load(std::memory_order_relaxed);
    const uint64_t hits_before = rendered_workspace.hits;
    const home_layout::DropGeometryFields field = drop_geometry_fields();
    const bool valid = home_layout::drop_geometry_body(frame, heap, saved, kind,
        &field, top, bottom, side, &rendered_workspace,&g_drop_geometry_contract);
    const uint64_t count = __atomic_fetch_add(&hc_layout_drop_hits[kind], uint64_t{1}, __ATOMIC_RELAXED);
    if (count < 4) {
        __android_log_print(ANDROID_LOG_INFO, kTag,
            "drop geometry body kind=%u delta=%d/%d/%d valid=%d render-hit=%d",
            kind, top, bottom, side, valid ? 1 : 0,
            rendered_workspace.hits != hits_before ? 1 : 0);
    }
}

extern "C" void hc_layout_dock_position(uintptr_t frame,void* saved,unsigned arm) {
    const int delta=g_dock_horizontal_delta.load(std::memory_order_acquire);
    const bool applied=home_layout::features::inset_dock_position(frame,saved,arm,delta,g_dock_position_feature);
    const auto hit=g_dock_horizontal_hits.fetch_add(1,std::memory_order_relaxed);
    if(applied)g_dock_horizontal_applied.fetch_add(1,std::memory_order_relaxed);
    if(hit<8)__android_log_print(ANDROID_LOG_INFO,kTag,"dock horizontal position executed arm=%u delta=%d applied=%d",arm,delta,applied);
}

extern "C" void hc_layout_workspace_layout(uintptr_t frame, uint64_t heap, int occupied) {
    const int top = g_knobs[2].delta_dp.load(std::memory_order_relaxed);
    const int bottom = g_knobs[3].delta_dp.load(std::memory_order_relaxed);
    const bool hotseat = occupied == 2;
    const int side = hotseat ? g_dock_horizontal_delta.load(std::memory_order_acquire)
        : g_knobs[4].delta_dp.load(std::memory_order_relaxed);
    // Resolve the baseline on the same Dart thread and from the same grid
    // shape that will be used by the occupied cells, folders and drop target.
    double height_baseline = 0;
    double geometry[4] = {};
    const bool valid = hotseat ? home_layout::inset_hotseat_frame(frame, heap, side, geometry, &g_grid_field, &g_geometry_frame[2])
        : home_layout::inset_workspace_frame(frame, heap, occupied != 0,
            &g_grid_field, top, bottom, side, geometry, &rendered_workspace, &g_geometry_frame[occupied?1:0],
            &height_baseline);
    if(hotseat) {
        g_dock_horizontal_hits.fetch_add(1,std::memory_order_relaxed);
        if(valid)g_dock_horizontal_applied.fetch_add(1,std::memory_order_relaxed);
    }
    static std::array<std::atomic_uint64_t,3> reports{};
    if (rate_limited(reports[hotseat ? 2 : occupied != 0], 2)) {
        __android_log_print(ANDROID_LOG_INFO, "HyperCeiler.HomeLayout",
            "workspace layout splice occupied=%d delta=%d/%d/%d base=%.1f valid=%d "
            "origin=%.3f,%.3f stride=%.3f,%.3f",
            occupied, top, bottom, side, height_baseline, valid ? 1 : 0,
            geometry[0], geometry[1], geometry[2], geometry[3]);
    }
}

extern "C" void hc_layout_indicator_position(uintptr_t frame, uint64_t heap, uint64_t edge,
    uint64_t dart_null) {
    double delta = 0;
    const uint64_t bits = __atomic_load_n(&hc_layout_dart_IndicatorMargin_delta, __ATOMIC_ACQUIRE);
    std::memcpy(&delta, &bits, 8);
    const bool valid = hc::indicator::inset_original_frame(frame, heap, edge, dart_null, delta, g_indicator_layout);
    static std::atomic<uint32_t> reports{0};
    if (reports.fetch_add(1, std::memory_order_relaxed) < 8) __android_log_print(ANDROID_LOG_INFO, kTag,
        "indicator original-insets frame-preserved delta=%.2f valid=%d", delta, valid ? 1 : 0);
}

extern "C" void hc_layout_probe_container(uint64_t widget, uint64_t heap,
    uint64_t dart_null) {
    static std::atomic<uint32_t> seen{0};
    const uint32_t ordinal = seen.fetch_add(1, std::memory_order_relaxed);
    if ((widget & 1u) == 0) {
        if (ordinal < 12) __android_log_print(ANDROID_LOG_INFO, "HyperCeiler.HomeLayout",
            "container build probe n=%u untagged=%#llx", ordinal,
            static_cast<unsigned long long>(widget));
        return;
    }
    uint64_t header = 0;
    std::memcpy(&header, reinterpret_cast<const void *>(widget - 1), 8);
    const uint32_t widget_cid = static_cast<uint32_t>((header >> 12) & 0xfffffu);
    if (ordinal < 12) __android_log_print(ANDROID_LOG_INFO, "HyperCeiler.HomeLayout",
        "container build probe n=%u cid=%#x widget=%#llx", ordinal, widget_cid,
        static_cast<unsigned long long>(widget));
    if (widget_cid != 0x2017) return;
    uint32_t compressed = 0;
    std::memcpy(&compressed, reinterpret_cast<const void *>(widget + 0x27), 4);
    const uint64_t margin = (heap << 32) + compressed;
    if (ordinal < 12) {
        __android_log_print(ANDROID_LOG_INFO, "HyperCeiler.HomeLayout",
            "container build probe n=%u widget=%#llx margin=%#llx null=%#llx",
            ordinal, static_cast<unsigned long long>(widget),
            static_cast<unsigned long long>(margin), static_cast<unsigned long long>(dart_null));
    }
    if (margin == dart_null || (margin & 1u) == 0) return;
    std::memcpy(&header, reinterpret_cast<const void *>(margin - 1), 8);
    if (((header >> 12) & 0xfffffu) != 0x15c9) return;
    double top = 0, bottom = 0;
    std::memcpy(&top, reinterpret_cast<const void *>(margin + 0xf), 8);
    std::memcpy(&bottom, reinterpret_cast<const void *>(margin + 0x1f), 8);
    if (top == 0 && bottom == 0) return;
    static std::atomic<uint32_t> reports{0};
    if (reports.fetch_add(1, std::memory_order_relaxed) < 12) {
        __android_log_print(ANDROID_LOG_INFO, "HyperCeiler.HomeLayout",
            "container probe widget=%#llx margin=%#llx top=%.2f bottom=%.2f",
            static_cast<unsigned long long>(widget),
            static_cast<unsigned long long>(margin), top, bottom);
    }
}

/*
 * Install the stage-one probe synchronously, from the loader callback for libapp.so.
 *
 * The probe's target is called exactly once, during start-up. The ordinary path resolves the symbol
 * table (an xz decode plus a 74k-symbol scan, tens of milliseconds) on a background thread while the
 * launcher keeps running, so the patch could land while that single call was executing - a torn
 * instruction stream, which is one of the two ways the launcher died. Doing the resolution here, in
 * the dlopen callback, is before the Dart runtime runs at all, so the function is patched before it
 * can ever be called.
 */
/*
 * Adopt the home-layout state for this process, resetting anything inherited across a fork.
 *
 * Every flag below is process-global and is inherited by a forked child, while the thread that
 * produced it is not. HYOS forks the desktop out of a process that shares this module's code and its
 * command line, so a desktop can start life already holding the parent's "worker is running" or
 * "attempts exhausted" verdict - and then refuse to create a worker for the rest of its life.
 *
 * Adoption is pid-stamped, so it is a no-op everywhere except the first call in a process: the
 * explicit call at each start site and the one inside start_home_layout_hooks cannot double-reset a
 * live desktop, and a start site that forgets to prepare cannot wedge the desktop either. Returns
 * true when this call was the one that adopted (and therefore reset) the state.
 *
 * The reset body is the one that used to live in home_layout_prepare_for_launcher_child: the spawner
 * shares this code and burns worker attempts and arm flags on its own behalf, which was observed live
 * as a launcher with no layout logs at all.
 */
std::atomic<pid_t> g_state_owner{0};

bool adopt_layout_state() {
    const pid_t self = getpid();
    if (g_state_owner.load(std::memory_order_acquire) == self) return false;
    g_state_owner.store(self, std::memory_order_release);
#if defined(HYPERCEILER_DOCK_NATIVE_MOTION)
    dock_edit_packed.store(0, std::memory_order_release); // A fork starts with unknown editing state.
#endif

    g_started.store(false, std::memory_order_release);
    g_library_load_notified.store(false, std::memory_order_release);
    g_attempts.store(0, std::memory_order_release);
    g_ready.store(false, std::memory_order_release);
    g_dart_ready.store(false, std::memory_order_release);
    g_field_writes_enabled.store(false, std::memory_order_release);
    g_cell_x.store(0, std::memory_order_relaxed);
    g_cell_y.store(0, std::memory_order_relaxed);
    __atomic_store_n(&hc_layout_animation_ratio_enabled, uint8_t{0}, __ATOMIC_RELEASE);
    __atomic_store_n(&hc_layout_animation_ratio_bits, uint64_t{0}, __ATOMIC_RELAXED);
    __atomic_store_n(&hc_layout_animation_ratio_original_bits, uint64_t{0}, __ATOMIC_RELAXED);
    hc_layout_animation_ratio_hits = 0;
    hc_layout_animation_ratio_original = nullptr;
    g_animation_hook_armed = false;
    __atomic_store_n(&hc_layout_magic_enabled, uint8_t{0}, __ATOMIC_RELEASE);
    __atomic_store_n(&hc_layout_magic_bits, uint64_t{0}, __ATOMIC_RELAXED);
    __atomic_store_n(&hc_layout_magic_original_bits, uint64_t{0}, __ATOMIC_RELAXED);
    hc_layout_magic_hits = 0;
    hc_layout_magic_original = nullptr;
    g_magic_hook_armed = false;
    g_loader_prime_finished.store(false, std::memory_order_release);
    hc_icon_render_enabled=0;hc_icon_width_original=nullptr;hc_icon_height_original=nullptr;
    hc_icon_width_hits=hc_icon_height_hits=0;
    hc_progress_icon_enabled=0;
    hc_progress_icon_width_original=hc_progress_icon_height_original=nullptr;
    hc_progress_dock_width_original=hc_progress_dock_height_original=nullptr;
    hc_progress_icon_width_hits=hc_progress_icon_height_hits=0;
    hc_progress_dock_width_hits=hc_progress_dock_height_hits=0;
    hc_folder_icon_scale_enabled=0;hc_folder_icon_scale_original=nullptr;
    hc_folder_closed_size_original=nullptr;hc_folder_closed_shape={};
    hc_medium_folder_ready=0;hc_medium_folder_originals[0]=hc_medium_folder_originals[1]=nullptr;
    hc_folder_anim_scale_enabled=0;hc_widget_scale_enabled=0;
    hc_widget_scale_hits=hc_widget_scale_applied=hc_widget_scale_applied_bits=0;
    g_widget_scale_last.store(UINT64_MAX,std::memory_order_relaxed);
    g_widget_scale_reports.store(0,std::memory_order_relaxed);
    hc_folder_return_scale_enabled=0;hc_folder_return_scale_hits=0;
    hc_folder_return_width_original=hc_folder_return_height_original=nullptr;
    hc_folder_preview_return_enabled=0;hc_folder_preview_return_hits=0;
    g_folder_preview_generation.fetch_add(1,std::memory_order_release);
    std::fill(std::begin(hc_folder_preview_originals),std::end(hc_folder_preview_originals),nullptr);
    hc_folder_preview_caller=hc_folder_preview_width_resume=hc_folder_preview_height_resume=0;
    for(auto& stage:g_scale_bind_failure)stage.store(0,std::memory_order_relaxed);
    for(auto& failures:g_layout_contract_declines)failures.store(0,std::memory_order_relaxed);
    for(auto& live:g_scale_live_diagnostic)live.store(2,std::memory_order_relaxed);
    g_scale_request_diagnostic.store(UINT64_MAX,std::memory_order_relaxed);
    g_icon_scale_requested.store(false,std::memory_order_release);
    hc_folder_anim_scale0_original=hc_folder_anim_scale1_original=hc_folder_anim_scale2_original=nullptr;
    hc_folder_anim_scale3_original=hc_folder_anim_scale4_original=nullptr;
    std::fill(std::begin(hc_widget_scale_originals),std::end(hc_widget_scale_originals),nullptr);hc_widget_dispatch_entry=0;
    std::atomic_store_explicit(&g_widget_routing,std::shared_ptr<const WidgetRouting>{},std::memory_order_release);
    for(auto* bits:{&hc_icon_scale_bits,&hc_small_folder_scale_bits,&hc_big_folder_scale_bits,&hc_widget_scale_bits,&hc_medium_folder_scale_bits[0],&hc_medium_folder_scale_bits[1]})
        __atomic_store_n(bits,0x3ff0000000000000ULL,__ATOMIC_RELEASE);
    hc_folder_icon_scale_caller=0;
    hc_folder_icon_scale_big_caller=0;

    hc_desktop_icon_width_original=hc_desktop_icon_height_original=nullptr;hc_desktop_icon_width_hits=hc_desktop_icon_height_hits=0;
    hc_dock_icon_width_original=hc_dock_icon_height_original=nullptr;hc_dock_icon_width_hits=hc_dock_icon_height_hits=0;

    g_dock_horizontal_delta.store(0,std::memory_order_release);
    g_dock_position_feature={};hc_dock_position_originals[0]=hc_dock_position_originals[1]=nullptr;
    __atomic_store_n(&hc_dock_position_enabled,0u,__ATOMIC_RELEASE);
    g_dock_horizontal_hits.store(0,std::memory_order_relaxed);g_dock_horizontal_applied.store(0,std::memory_order_relaxed);
    __atomic_store_n(&hc_layout_dock_horizontal_enabled,uint8_t{0},__ATOMIC_RELEASE);
    g_loader_priming.clear(std::memory_order_release);
    g_back_setup_complete.store(false, std::memory_order_release);
    g_capacity_busy.clear(std::memory_order_release);
    if (!nhk::source_words_owned(g_capacity_words)) {
        g_capacity_bound = g_capacity_enabled = false;
        for (auto& word : g_capacity_words) word = {};
    }
    g_capacity_pages_protected = false;
    g_capacity_refusals = 0;
    g_capacity_repair_log_at = g_capacity_repaired_words = 0;
    g_capacity_known = false;
    g_capacity_generation_valid = false;
    g_capacity_reported = false;
    g_widget_move_busy.clear(std::memory_order_release);
    g_dock_title_busy.clear(std::memory_order_release);
    if (!nhk::source_words_owned(g_dock_title_words)) g_dock_title_words = {};
    g_dock_title_generation_valid = false; g_dock_title_reported = false;
    g_dock_title_requested.store(-1,std::memory_order_release);
    g_dock_title_patches_ready.store(false,std::memory_order_release);
    g_dock_title_model_bound=false;hc_dock_title_model_enabled=0;
    for(unsigned i=0;i<2;++i){hc_dock_title_model_continue[i]=0;hc_dock_title_model_original[i]=nullptr;}
    g_auto_close_busy.clear(std::memory_order_release);
    if (!nhk::source_words_owned(g_auto_close_words)) g_auto_close_words = {};
    g_auto_close_generation_valid = false; g_auto_close_reported = false;
    g_gadget_requested.store(false, std::memory_order_release);
    g_gadget_bound = false;
    hc_gadget_bridge_enabled = 0;
    hc_gadget_original[0] = hc_gadget_original[1] = hc_gadget_original[2] = nullptr;
    hc_gadget_span_continue = hc_gadget_span_reject = 0;
    hc_gadget_put_int = hc_gadget_common = 0;
    hc_gadget_select_continue = hc_gadget_return_continue = 0;
    if (!nhk::source_words_owned(g_widget_move_words)) {
        g_widget_move_words = {};
        g_widget_move_address = 0;
        g_widget_move_original = 0;
        g_widget_move_checked = g_widget_move_enabled = false;
    }
    g_widget_generation_valid = false;
    g_widget_bind_reported = g_widget_reported = false;
    hc_workspace_gestures_ready(false);
    hc_workspace_scene_ready(false);hc_workspace_scope_bind({});g_workspace_scope_bound=false;
    // Live return adapters still reconstruct the original Dart bool when disabled.
    // Keep their decoded operands until every source slot releases ownership.
    bool status_owned=false;
    for(unsigned i=0;i<3;++i)status_owned |= g_slots[kWorkspaceStatusSlotBase+i].backend_owned;
    if(!status_owned){hc_workspace_status_bind({});g_workspace_status_bound=false;}
    if(!g_slots[kWorkspaceDoublePolicySlot].backend_owned)hc_workspace_double_policy_original=nullptr;
    if(!g_slots[kWorkspaceDoubleCallbackSlot].backend_owned){hc_workspace_double_callback_original=nullptr;hc_workspace_double_resume=0;}
    if (!g_slots[kDockEditSlot].backend_owned) {
        hc_dock_edit_original=nullptr; hc_dock_edit_controller_field=hc_dock_edit_value_field=0;
    }
    invalidate_back_regions();
    g_back_window_observed.store(false, std::memory_order_relaxed);
    g_back_window_reported = false;
    g_back_cleanup_reported = false;
    if (!g_slots[kBackGestureSlot].backend_owned && !nhk::slot_has_pending(g_slots[kBackGestureSlot])) {
        hc_back_gesture_original = nullptr;
    }
    if (!g_slots[kNativeColumnsSlot].backend_owned) {
        hc_native_columns_original = nullptr; g_native_columns = {};
    }
    __atomic_store_n(&hc_dart_columns_ready,0u,__ATOMIC_RELEASE);
    if(!g_slots[kLayoutSaveSlot].backend_owned){hc_layout_save_original=nullptr;hc_layout_save_field=0;}
    if(!g_slots[kGridPersistSlot].backend_owned)hc_grid_persist_original=nullptr;
    if(!g_slots[kGridPersistSlot].backend_owned&&!g_slots[kLayoutSaveSlot].backend_owned)
        __atomic_store_n(&hc_grid_transient_seen,0u,__ATOMIC_RELEASE);
    if(!g_slots[kDartColumnsSlot].backend_owned) {
        hc_dart_columns_original=nullptr;hc_dart_columns_continue=0;hc_dart_columns_frame=0;
    }
    __atomic_store_n(&hc_native_columns_request, 0u, __ATOMIC_RELEASE);
    __atomic_store_n(&hc_dart_columns_hits,0u,__ATOMIC_RELAXED);
    __atomic_store_n(&hc_dart_columns_applied,0u,__ATOMIC_RELAXED);
    g_native_columns_prime_next = 0;
    g_native_columns_prime_attempted.store(false,std::memory_order_release);
    g_back_library_notified.store(false, std::memory_order_release);
    g_back_discovery_retry.reset();
    g_back_install_retry.reset();
    g_back_image.reset();
    g_back_image_supported = false;
    if (!g_slots[kBackWindowSlot].backend_owned && !nhk::slot_has_pending(g_slots[kBackWindowSlot])) {
        hc_back_window_original = nullptr;
    }
    g_back_stock.store(0,std::memory_order_release);g_back_stock_width.store(0,std::memory_order_release);
    g_back_stock_config.store(0, std::memory_order_release);
    g_back_stock_generation.store(0, std::memory_order_release);
    g_back_stock_sequence.store(0,std::memory_order_release);g_back_stock_writer.clear(std::memory_order_release);
    g_back_gesture_config.store(60u | (100u << 16), std::memory_order_release);
#ifndef HYPERCEILER_HYOS_BACKEND
    g_live_back_config.store(0, std::memory_order_release);
#endif
    g_grid_field = {};
    g_folder_geometry_checked=false;g_folder_geometry_contract={};g_drop_geometry_contract={};
    g_big_folder_size_bound=g_big_folder_size_checked=false;g_big_folder_size_fields={};
    g_big_folder_size_begin=g_big_folder_size_end=0;
    __atomic_store_n(&hc_big_folder_size_enabled,0u,__ATOMIC_RELEASE);
    for(unsigned i=0;i<7;++i){hc_big_folder_size_resume[i]=0;hc_big_folder_size_original[i]=nullptr;}
    g_widget_move_known = false;
    g_captures_armed = false;
    g_desktop_title_bound = false;
    hc_desktop_title_original = nullptr;
    hc_desktop_title_continue = 0;
    hc_desktop_title_height_original = nullptr;
    hc_desktop_title_height_continue = 0;
    g_title_hide_bound = false;
    hc_title_prefix_original = nullptr;
    hc_title_folder_new_original = nullptr;
    hc_title_folder_new_caller = 0;
    hc_title_light_original = nullptr;
    g_title_custom_bound = false;
    hc_customtitle_originals[0]=hc_customtitle_originals[1]=nullptr;g_custom_title_routing={};
    g_title_custom_hits.store(0,std::memory_order_relaxed);g_title_custom_applied.store(0,std::memory_order_relaxed);
    g_title_custom_skip_reasons.store(0,std::memory_order_relaxed);g_title_custom_skip_reported.store(0,std::memory_order_relaxed);
    g_title_custom_bind_failure.store(0,std::memory_order_relaxed);
    hc_folder_title_color_original=hc_folder_title_scale_original=nullptr;
    hc_folder_title_color_continue=hc_folder_title_scale_continue=0;
    __atomic_store_n(&hc_folder_title_scale_bits,0x3ff0000000000000ULL,__ATOMIC_RELEASE);
    g_title_color_bound = false;
    hc_title_color_original = nullptr;
    hc_title_color_continue = 0;
    g_drawer_title_bound = false;
    hc_drawer_title_original = nullptr;
    hc_drawer_title_height_original = nullptr;
    hc_drawer_title_height_continue = 0;
    hc_drawer_title_caller = 0;
    hc_drawer_title_continue = 0;
    __atomic_store_n(&hc_layout_indicator_mode, uint32_t{0}, __ATOMIC_RELEASE);
    __atomic_store_n(&hc_layout_indicator_builder_owned, uint32_t{0}, __ATOMIC_RELEASE);
    g_indicator_edge_cid = 0;g_indicator_layout={};
    hc_layout_dart_IndicatorDot_address = 0;
    hc_layout_dart_IndicatorDot_getter = 0;
    hc_layout_dart_IndicatorDot_size = 0;
    hc_layout_dart_IndicatorDot_source = {};
    hc_layout_dart_IndicatorDot_words = {};
    hc_layout_dart_IndicatorDot_original = nullptr;
    hc_layout_dart_IndicatorDot_armed = false;
    hc_layout_dart_IndicatorDot_hits = 0;
    hc_layout_indicator_edit_call = 0;
    hc_layout_indicator_build_empty = 0;
    hc_layout_indicator_build_dots = 0;
    hc_layout_indicator_idle_caller = 0;
    __atomic_store_n(&hc_layout_folder_enabled, 0u, __ATOMIC_RELEASE);
    for (size_t i = 0; i < 5; ++i) {
        hc_layout_folder_resume[i] = 0; hc_layout_folder_hits[i] = 0; hc_layout_folder_original[i] = nullptr;
    }
    __atomic_store_n(&hc_layout_drop_enabled, 0u, __ATOMIC_RELEASE);
    for (size_t i = 0; i < 2; ++i) {
        hc_layout_drop_resume[i] = 0; hc_layout_drop_hits[i] = 0; hc_layout_drop_original[i] = nullptr;
    }
    g_grid_autofit_bound = g_grid_autofit_checked = false;
    g_grid_autofit_fields = {};
    __atomic_store_n(&hc_folder_preview_enabled, 0u, __ATOMIC_RELEASE);
    __atomic_store_n(&hc_grid_autofit_ready, 0u, __ATOMIC_RELEASE);
    __atomic_store_n(&hc_grid_autofit_requested, 0u, __ATOMIC_RELEASE);
    for (size_t i = 0; i < 2; ++i) { hc_grid_autofit_original[i] = nullptr; hc_grid_autofit_resume[i] = 0; }
    g_folder_preview_bound = g_folder_preview_checked = false;
    g_folder_layout_bound = g_folder_layout_checked = false;
    g_folder_layout_slot_mask=0xff;g_folder_title_alignment_axes={};
    g_folder_layout_attempted = false;
    g_folder_layout_retry_at_ms = 0; g_folder_layout_retry_failures = 0;
    __atomic_store_n(&hc_folder_layout_ready, 0u, __ATOMIC_RELEASE);
    __atomic_store_n(&hc_folder_layout_requested, uint64_t{0}, __ATOMIC_RELEASE);
    g_folder_cell_width_field = g_folder_gap_field = -1;
    g_folder_screen_width_field = g_folder_screen_height_field = g_folder_cling_width_field = -1;
    g_folder_center_pool = 0;
    g_folder_controller_config_field = g_folder_rx_value_field = g_folder_enum_index_field = -1;
    g_folder_inner = home_layout::FolderInnerContainer{};
    g_folder_inner_owner_local = 0;
    g_folder_inner_ready = false;
    for (auto &original : hc_folder_layout_original) original = nullptr;
    g_probe_primed = false;
    g_hook_globals_inited = false;
    init_knob_hooks();
    g_dart.reset();
    g_drawer_search_requested.store(false,std::memory_order_release);g_drawer_search_ready.store(false,std::memory_order_release);
    g_drawer_bind_failure.store(0,std::memory_order_relaxed);g_drawer_hits.store(0,std::memory_order_relaxed);g_drawer_applied.store(0,std::memory_order_relaxed);
    hc_drawer_originals[0]=nullptr;hc_drawer_originals[1]=nullptr;g_drawer_child_frame.store(0,std::memory_order_relaxed);
    g_drawer_blank_factory.store(0,std::memory_order_relaxed);
    g_infinite_requested.store(false,std::memory_order_release);g_infinite_ready.store(false,std::memory_order_release);
    g_infinite_bind_failure.store(0,std::memory_order_relaxed);g_infinite_routing={};g_infinite_pending={};
    g_infinite_hits.store(0,std::memory_order_relaxed);g_infinite_armed.store(0,std::memory_order_relaxed);g_infinite_applied.store(0,std::memory_order_relaxed);
    for(auto& original:hc_infinite_originals)original=nullptr;
    __atomic_store_n(&hc_infinite_enabled,uint8_t{0},__ATOMIC_RELEASE);
    for(auto& bank:hc_infinite_spring_callers)for(auto& caller:bank)caller=0;
    g_report_requested.store(false,std::memory_order_release);g_report_ready.store(false,std::memory_order_release);
    g_report_bind_failure.store(0,std::memory_order_relaxed);
    g_report_hits.store(0,std::memory_order_relaxed);g_report_applied.store(0,std::memory_order_relaxed);
    hc_report_original=nullptr;
    g_shortcuts_ready.store(false,std::memory_order_release);
    g_shortcuts_bind_failure.store(0,std::memory_order_relaxed);
    g_shortcuts_hits.store(0,std::memory_order_relaxed);g_shortcuts_applied.store(0,std::memory_order_relaxed);
    hc_shortcuts_original=nullptr;
    g_shortcut_menu_requested.store(false, std::memory_order_release);
    g_shortcut_menu_ready.store(false, std::memory_order_release);
    g_shortcut_menu_hits.store(0, std::memory_order_relaxed);
    g_shortcut_menu_applied.store(0, std::memory_order_relaxed);
    g_shortcut_menu_retry.reset();
    g_freeform_shortcut_requested.store(false, std::memory_order_release);
    g_freeform_shortcut_ready.store(false, std::memory_order_release);
    g_freeform_shortcut_applied.store(false, std::memory_order_relaxed);
    g_freeform_shortcut_retry.reset();
    g_freeform_shortcut_click_retry.reset();
    if (!g_slots[kFreeformShortcutSlot].backend_owned && !nhk::slot_has_pending(g_slots[kFreeformShortcutSlot])) {
        hc_freeformshortcut_original = nullptr;
        g_freeform_shortcut_resume.store(0, std::memory_order_release);
    }
    if (!g_slots[kFreeformShortcutClickSlot].backend_owned
        && !nhk::slot_has_pending(g_slots[kFreeformShortcutClickSlot]))
        hc_freeformshortcutclick_original = nullptr;
    g_share_apk_requested.store(false, std::memory_order_release);
    g_share_apk_ready.store(false, std::memory_order_release);
    g_share_apk_click_ready.store(false, std::memory_order_release);
    g_share_apk_applied.store(false, std::memory_order_relaxed);
    g_share_apk_retry.reset();
    g_share_apk_click_retry.reset();
    if (!g_slots[kShareApkSlot].backend_owned && !nhk::slot_has_pending(g_slots[kShareApkSlot])) {
        hc_shareapk_original = nullptr;
        g_share_apk_return.store(0, std::memory_order_release);
    }
    if (!g_slots[kShareApkClickSlot].backend_owned && !nhk::slot_has_pending(g_slots[kShareApkClickSlot]))
        hc_shareapkclick_original = nullptr;
    if (!g_slots[kShortcutMenuSlot].backend_owned && !nhk::slot_has_pending(g_slots[kShortcutMenuSlot])) {
        hc_shortcutmenu_original = nullptr;
    }
    hc_recents_haptic_ready(false);
    hc_recents_close_haptic_ready(false);
    g_recents_haptic_bind_failure.store(0,std::memory_order_relaxed);
    std::atomic_store_explicit(&g_recents_haptic_routing,std::shared_ptr<const home_layout::haptic::Plan>{},std::memory_order_release);
    for(auto& original:hc_recentshaptic_originals)original=nullptr;
    g_prestart_ready.store(false,std::memory_order_release);
    g_prestart_bind_failure.store(0,std::memory_order_relaxed);
    g_prestart_hits.store(0,std::memory_order_relaxed);g_prestart_blocked.store(0,std::memory_order_relaxed);
    hc_prestart_original=nullptr;
    g_recent_ready.store(false,std::memory_order_release);
    g_recent_bind_failure.store(0,std::memory_order_relaxed);
    std::atomic_store_explicit(&g_recent_config,std::shared_ptr<const home_layout::RecentConfig>{},std::memory_order_release);
    for(unsigned i=0;i<64;++i){g_recent_hits[i]=0;g_recent_applied[i]=0;g_recent_skips[i]=0;}
    std::atomic_store_explicit(&g_recent_routing,std::shared_ptr<const RecentRouting>{},std::memory_order_release);
    std::fill(std::begin(hc_recent_originals),std::end(hc_recent_originals),nullptr);
    g_runtime_features={};
    g_runtime_features_scanned=false;
    reset_binding_retries();
    g_first_render_features_scanned=false;
    g_first_render_finished.store(false,std::memory_order_release);
    g_config_capture_va = 0;
    g_dock_capture_va = 0;
    g_config_capture_address = 0;
    g_dock_capture_address = 0;
    hc_layout_config_object = 0;
    hc_layout_config_capture_hits = 0;
    g_dart_container_path.clear();
    g_dart_view_begin = 0;
    g_dart_view_end = 0;
    g_container_path.clear();
    g_view_begin = 0;
    g_view_end = 0;
    for (size_t index = 0; index < g_slots.size(); ++index) {
        auto &slot = g_slots[index];
        if ((index == kBackGestureSlot || index == kBackWindowSlot || index == kShortcutMenuSlot
                || index == kShareApkSlot || index == kFreeformShortcutSlot
                || index == kShareApkClickSlot || index == kFreeformShortcutClickSlot)
                && (slot.backend_owned || nhk::slot_has_pending(slot))) continue;
        slot = Slot{};
    }
    for (KnobRuntime &knob : g_knobs) {
        knob.hook_mode = false;
        knob.hook_address = 0;
        knob.hook_armed = false;
        knob.symbol.clear();
        knob.path.store(0, std::memory_order_relaxed);
        knob.getter = 0;
        knob.getter_size = 0;
        knob.pristine_valid = false;
        knob.delta_dp.store(0, std::memory_order_relaxed);
        knob.requested.store(false, std::memory_order_relaxed);
    }
    return true;
}

#ifdef HYPERCEILER_HYOS_BACKEND
// The dedicated Hyos owner never enters the legacy resolver/slot bank. This
// bridge shares only the already-tested Dart ABI's original pointers and atomic
// parameters; legacy ART startup and maintenance continue to use their old bank.
extern "C" {
#define HC_STARTUP_DECL(n) void hc_home_startup_##n();
HC_STARTUP_DECL(0) HC_STARTUP_DECL(1) HC_STARTUP_DECL(2) HC_STARTUP_DECL(3)
HC_STARTUP_DECL(4) HC_STARTUP_DECL(5) HC_STARTUP_DECL(6) HC_STARTUP_DECL(7)
HC_STARTUP_DECL(8) HC_STARTUP_DECL(9) HC_STARTUP_DECL(10) HC_STARTUP_DECL(11)
HC_STARTUP_DECL(12) HC_STARTUP_DECL(13) HC_STARTUP_DECL(14)
#undef HC_STARTUP_DECL
}
namespace home_startup::detail {
HookBinding binding(unsigned index) noexcept {
    static const HookBinding bindings[] = {
        {reinterpret_cast<void *>(hc_home_startup_0), &hc_layout_dart_HotseatMargin_original},
        {reinterpret_cast<void *>(hc_home_startup_1), &hc_layout_dart_FolderRowSpacing_original},
        {reinterpret_cast<void *>(hc_home_startup_2), &hc_layout_dart_WorkspaceTop_original},
        {reinterpret_cast<void *>(hc_home_startup_3), &hc_layout_dart_WorkspaceBottom_original},
        {reinterpret_cast<void *>(hc_home_startup_4), &hc_layout_dart_WorkspaceSide_original},
        {reinterpret_cast<void *>(hc_home_startup_5), &hc_layout_dart_IndicatorMargin_original},
        {reinterpret_cast<void *>(hc_home_startup_6), &hc_layout_dart_SearchBarMargin_original},
        {reinterpret_cast<void *>(hc_home_startup_7), &hc_layout_dart_SearchBarWidth_original},
        {reinterpret_cast<void *>(hc_home_startup_8), &hc_layout_dart_IndicatorDot_original},
        {reinterpret_cast<void *>(hc_home_startup_9), &hc_layout_folder_original[0]},
        {reinterpret_cast<void *>(hc_home_startup_10), &hc_layout_folder_original[1]},
        {reinterpret_cast<void *>(hc_home_startup_11), &hc_layout_folder_original[2]},
        {reinterpret_cast<void *>(hc_home_startup_12), &hc_layout_folder_original[3]},
        {reinterpret_cast<void *>(hc_home_startup_13), &hc_layout_folder_original[4]},
        {reinterpret_cast<void *>(hc_home_startup_14), &hc_layout_magic_original},
    };
    return index < std::size(bindings) ? bindings[index] : HookBinding{};
}
void initialize_consumers(uintptr_t base, uintptr_t edit, uintptr_t empty,
    uintptr_t dots, uintptr_t idle, const uint32_t *resume) noexcept {
    hc_layout_indicator_edit_call = base + edit;
    hc_layout_indicator_build_empty = base + empty;
    hc_layout_indicator_build_dots = base + dots;
    hc_layout_indicator_idle_caller = base + idle;
    for (size_t i = 0; i < 5; ++i) hc_layout_folder_resume[i] = base + resume[i];
}
void publish_consumers(const home_layout::Config &config, uint64_t applied) noexcept {
    constexpr uint64_t groups[] = {HotseatMargin, FolderSpacing, Workspace, Workspace,
        Workspace, CapsuleMargin, IndicatorPolicy, IndicatorPolicy};
    for (size_t i = 0; i < g_knobs.size(); ++i) {
        const int delta = (applied & groups[i]) && config.knobs[i].enabled
            ? config.knobs[i].delta_dp : 0;
        g_knobs[i].delta_dp.store(delta, std::memory_order_relaxed);
        const double scaled = static_cast<double>(delta) * kKnobDeltaGain[i];
        uint64_t bits = 0; std::memcpy(&bits, &scaled, sizeof(bits));
        // Do not use init_knob_hooks or strings in the startup window.
        uint64_t *deltas[] = {&hc_layout_dart_HotseatMargin_delta,
            &hc_layout_dart_FolderRowSpacing_delta, &hc_layout_dart_WorkspaceTop_delta,
            &hc_layout_dart_WorkspaceBottom_delta, &hc_layout_dart_WorkspaceSide_delta,
            &hc_layout_dart_IndicatorMargin_delta, &hc_layout_dart_SearchBarMargin_delta,
            &hc_layout_dart_SearchBarWidth_delta};
        uint8_t *enabled[] = {&hc_layout_dart_HotseatMargin_enabled,
            &hc_layout_dart_FolderRowSpacing_enabled, &hc_layout_dart_WorkspaceTop_enabled,
            &hc_layout_dart_WorkspaceBottom_enabled, &hc_layout_dart_WorkspaceSide_enabled,
            &hc_layout_dart_IndicatorMargin_enabled, &hc_layout_dart_SearchBarMargin_enabled,
            &hc_layout_dart_SearchBarWidth_enabled};
        __atomic_store_n(deltas[i], bits, __ATOMIC_RELAXED);
        const bool workspace = (i == 2 || i == 3) && (applied & FolderGeometry);
        __atomic_store_n(enabled[i], static_cast<uint8_t>(workspace || delta != 0), __ATOMIC_RELEASE);
    }
    const int mode = config.knobs[6].enabled ? config.knobs[6].delta_dp : 0;
    __atomic_store_n(&hc_layout_indicator_mode,
        static_cast<uint32_t>((applied & IndicatorPolicy) && mode >= 0 && mode <= 2 ? mode : 0),
        __ATOMIC_RELEASE);
    __atomic_store_n(&hc_layout_folder_enabled, (applied & FolderGeometry) ? 1u : 0u, __ATOMIC_RELEASE);
    auto tweaks = config.tweaks;
    tweaks.animation_recents_enabled = false; // Earlier Rust deadline is not established.
    tweaks.animation_open_enabled = (applied & OpenAnimation) && tweaks.animation_open_enabled;
    publish_animation_rate(tweaks);
}
void clear_consumers() noexcept {
    publish_consumers(home_layout::Config{}, 0);
}
} // namespace home_startup::detail
#endif

void home_layout_prepare_for_launcher_child() {
    if (nhk::home_safe_mode::decision().blocked) return;
    (void) adopt_layout_state();
}

void home_layout_set_desktop_title_size(int sp) {
    if (sp < 0 || sp > 20) return;
    g_title_desktop_sp.store(sp, std::memory_order_release);
    __atomic_store_n(&hc_desktop_title_sp, static_cast<uint32_t>(sp), __ATOMIC_RELEASE);
    __atomic_store_n(&hc_drawer_title_override,
        g_title_drawer_sp.load(std::memory_order_acquire) != 12 ? 1U : 0U,
        __ATOMIC_RELEASE);
}

void home_layout_set_drawer_title_size(int sp) {
    if (sp < 0 || sp > 20) return;
    g_title_drawer_sp.store(sp, std::memory_order_release);
    __atomic_store_n(&hc_drawer_title_sp, static_cast<uint32_t>(sp), __ATOMIC_RELEASE);
    __atomic_store_n(&hc_drawer_title_override,
        sp != 12 ? 1U : 0U,
        __ATOMIC_RELEASE);
}

void home_layout_set_title_color(int argb, bool force_white) {
    const auto color = home_title::title_color_value(argb, force_white);
    g_title_color.store(color, std::memory_order_release);
    __atomic_store_n(&hc_title_color_enabled, color != home_title::kDefaultColor ? 1U : 0U, __ATOMIC_RELEASE);
}

/*
 * Bind and arm the geometry hooks inside the same callback window as the probe. The desktop computes
 * its geometry once, right after this library loads; a hook installed after that point is never
 * called again, which is exactly how a "successfully armed" knob ends up invisible on screen.
 */
// Configuration must reach the source-word planner before the first Dart layout,
// not merely the hook banks. No Binder, blocking runtime lock, or disk write here.
void prime_home_layout_engine() {
    if (nhk::home_safe_mode::decision().blocked) return;
    home_layout::Config config;
    if(!home_layout::query_bootstrap_config(config))return;
    const bool ready=home_layout_engine::PrimeLayoutConfig(make_layout_engine_config(config));
    __android_log_print(ANDROID_LOG_INFO,kTag,"layout engine bootstrap ready=%d icon=%d code=%d",
        ready,config.tweaks.icon_scale_enabled,config.tweaks.icon_scale_code);
}

// These three original-code banks jointly own indicator visibility. Install
// them before the reactive builder caches its first child, without resolving
// unrelated knobs or entering the symbol-index builder on the loader thread.
void bind_indicator_first_render() {
    if(!g_knobs[6].requested.load(std::memory_order_relaxed)
        &&!g_knobs[7].requested.load(std::memory_order_relaxed))return;
    if(!g_runtime_features.indicator_policy||!g_runtime_features.indicator_slide)return;
    if(g_knobs[6].hook_address||g_knobs[7].hook_address)return;
    bind_indicator_dot_target();
    if(!hc_layout_dart_IndicatorDot_address)return;
    const auto& policy=*g_runtime_features.indicator_policy;
    const auto& slide=*g_runtime_features.indicator_slide;
    std::array<Slot,2> prepared{};
    const uint32_t targets[]={policy.owner+policy.gate,slide.owner+slide.patch};
    void* entries[]={reinterpret_cast<void*>(hc_layout_indicator_policy_entry),reinterpret_cast<void*>(hc_layout_indicator_slide_only_entry)};
    for(unsigned i=0;i<2;++i) {
        auto& slot=prepared[i];
        if(!bind_dart_target(targets[i],slot.address,slot.source,slot.original_words))return;
        slot.replacement=entries[i];slot.original=g_knobs[6+i].hook_original;
    }
    hc_layout_indicator_idle_caller=g_dart->load_base+slide.idle_caller;
    for(unsigned i=0;i<2;++i) {
        auto& knob=g_knobs[6+i];const auto& slot=prepared[i];
        knob.symbol=kKnobHookSymbols[6+i];knob.hook_mode=true;knob.hook_entry=entries[i];
        knob.hook_address=slot.address;knob.hook_source=slot.source;knob.hook_words=slot.original_words;
        knob.getter=i?slide.owner:policy.owner;knob.getter_size=i?slide.size:policy.size;
        g_slots[kKnobHookSlotBase+6+i]=slot;
    }
    g_slots[kIndicatorDotSlot]={hc_layout_dart_IndicatorDot_address,reinterpret_cast<void*>(hc_layout_indicator_edit_result_entry),
        &hc_layout_dart_IndicatorDot_original,hc_layout_dart_IndicatorDot_source,hc_layout_dart_IndicatorDot_words};
}

void prime_home_layout_first_render_locked([[maybe_unused]] bool worker) {
    if (nhk::home_safe_mode::decision().blocked) return;
    if(g_first_render_finished.load(std::memory_order_acquire))return;
    struct DiscoveryScope {
        bool attempted=false;
        ~DiscoveryScope(){
            g_first_render_discovery=false;
            if(attempted)g_first_render_finished.store(true,std::memory_order_release);
        }
    } discovery_scope;
    init_knob_hooks();
    std::optional<Library> opened;
    // Distinguish time inside discovery from the gaps between attempts.
    // Log a bounded number of cold worker probes, even on identical misses.
    static std::atomic_uint32_t discovery_logs{0};
    const bool measure_image=worker&&!g_dart&&discovery_logs.load(std::memory_order_relaxed)<8;
    const auto image_begin=measure_image?monotonic_ms():0;
    const bool image_ready=ensure_dart_library(&opened);
    if(image_begin) {
        const auto image_end=monotonic_ms();
        if(image_end>=image_begin&&discovery_logs.fetch_add(1,std::memory_order_relaxed)<8)
            __android_log_print(ANDROID_LOG_INFO,kTag,
                "first-render image pass ready=%d duration=%llu ms",
                image_ready,static_cast<unsigned long long>(image_end-image_begin));
    }
    if(!image_ready)return;
    home_layout::Config config;
    const bool have_config=home_layout::query_bootstrap_config(config);
    // A busy/missing bootstrap publication is not a disabled configuration.
    // Keep its existing scalars and leave expensive binding to a later signal.
    if(!have_config)return;
    if(have_config) {
        sync_title_config(config);
        for(size_t i=0;i<g_knobs.size();++i){
            g_knobs[i].requested.store(config.knobs[i].enabled,std::memory_order_relaxed);
            g_knobs[i].delta_dp.store(requested_knob_delta(config.knobs[i]),std::memory_order_relaxed);
        }
    }
    // One synchronous attempt per image, independent of optional feature
    // availability or backend install success. Property reads also arrive in
    // animation paths; they must not become a full bank-install retry loop.
    // The existing worker owns recovery/adoption, including partial failures.
    discovery_scope.attempted=true;
    g_first_render_discovery=true;
    const auto insets=home_layout::inset_only_first_render(config);
    const auto scale=!g_runtime_features_scanned&&!g_first_render_features_scanned
        ?home_layout::first_render_scale(config):home_layout::EarlyScale::none;
#ifdef HYPERCEILER_DOCK_NATIVE_MOTION
    const auto scan_started=monotonic_ms();
#endif
    WidgetStartupCost cost;
    const bool measure_widgets = worker && config.object_scales[2].enabled;
    auto* early_cost = measure_widgets ? &cost.early : nullptr;
    {
        cold::Measure time(measure_widgets ? &cost.scan : nullptr);
        if(!ensure_runtime_features(insets,scale,std::move(opened),measure_widgets ? &cost : nullptr))return;
    }
#ifdef HYPERCEILER_DOCK_NATIVE_MOTION
    const auto scan_finished=monotonic_ms();
#endif
    // List restoration truncates to the stock maximum before the worker bank
    // exists. Publish the COMPLETE load/reset/drag/spacing bank in this loader
    // window, with page protection, before any Hotseat controller consumes it.
    if(config.tweaks.hotseat_unlimited)(void)sync_hotseat_capacity(true);
    // Counts are cached by the first GridInfo calculation. Installing these
    // only on the worker leaves a correctly configured but already-built stock
    // grid unchanged. Include the persistence guards in this same early bank.
    if(config.grid_enabled){(void)bind_dart_columns();(void)bind_grid_autofit();}
    bind_indicator_first_render();
    const bool workspace_requested=home_layout::requested_insets(config).workspace;
    if(workspace_requested)bind_workspace_geometry_first_render();
    if(insets.dock_horizontal)(void)bind_dock_position();
    if(home_layout::early_widgets(scale)) (void)bind_widget_scale();
    // The first ShortcutIconWidget can cache the stock label. Only the
    // fully resolved pair is eligible here. Never load symbols on this path.
    const bool early_title=g_runtime_features.desktop_title && bind_desktop_title();
    if(!insets && scale!=home_layout::EarlyScale::widget) {
        (void)bind_icon_render();(void)bind_desktop_icon_render();(void)bind_progress_icon_render();
    }
    if(!insets&&(scale==home_layout::EarlyScale::none || scale==home_layout::EarlyScale::with_folders)) {
        (void)bind_folder_icon_scale();(void)bind_folder_animation_scale();
        (void)bind_folder_app_return_scale();(void)bind_widget_scale();
        (void)bind_dock_position();
        (void)bind_drawer_search();
        (void)bind_title_custom();
    }
    auto& knob=g_knobs[0];
    if(!knob.hook_address&&g_runtime_features.dock_margin) {
        const auto& feature=*g_runtime_features.dock_margin;
        for(size_t i=0;i<feature.margin_callers.size();++i)
            hc_hotseat_margin_callers[i]=g_dart->load_base+feature.margin_callers[i];
        __atomic_store_n(&hc_hotseat_total_caller,g_dart->load_base+feature.total_margin_caller,__ATOMIC_RELEASE);
        __atomic_store_n(&hc_hotseat_margin_caller_count,uint32_t(feature.margin_callers.size()),__ATOMIC_RELEASE);
        if(bind_dart_target(feature.source.target,knob.hook_address,knob.hook_source,knob.hook_words)) {
            knob.symbol=kKnobHookSymbols[0];knob.hook_mode=true;
            knob.getter=feature.source.target;knob.getter_size=feature.size;
            g_slots[kKnobHookSlotBase]={knob.hook_address,knob.hook_entry,knob.hook_original,knob.hook_source,knob.hook_words};
        }
    }
    std::vector<size_t> order;
    if(config.grid_enabled){
        for(size_t i:{kLayoutSaveSlot,kGridPersistSlot,kDartColumnsSlot})
            if(g_slots[i].address)order.push_back(i);
        for(size_t i=kGridAutofitSlotBase;i<kGridAutofitSlotBase+2;++i)
            if(g_slots[i].address)order.push_back(i);
    }
    // The workspace may be laid out while optional icon and folder hooks
    // are still being installed. Keep grid persistence guards first and
    // only admit the workspace pair together.
    size_t workspace_end=0;
    if(workspace_requested&&g_slots[kKnobHookSlotBase+2].address&&g_slots[kKnobHookSlotBase+3].address){
        order.push_back(kKnobHookSlotBase+2);
        order.push_back(kKnobHookSlotBase+3);
        workspace_end=order.size();
    }
    // Dock icon positions are also cached at first layout. The independent
    // two-arm path must be ready before optional folder/title decorations.
    size_t dock_end=0;
    if(g_dock_horizontal_delta.load(std::memory_order_acquire)!=0
        &&g_slots[kDockPositionSlotBase].address&&g_slots[kDockPositionSlotBase+1].address){
        order.push_back(kDockPositionSlotBase);
        order.push_back(kDockPositionSlotBase+1);
        dock_end=order.size();
    }
    // The launcher reads this absolute bottom margin while building the
    // hotseat. A requested value of 70 dp has a zero wire delta.
    size_t margin_end=0;
    if(config.knobs[0].enabled && knob.hook_address) {
        order.push_back(kKnobHookSlotBase);
        margin_end=order.size();
    }
    for(size_t i:{kKnobHookSlotBase+6,kKnobHookSlotBase+7,kIndicatorDotSlot})
        if(g_slots[i].address)order.push_back(i);
    // Only requested scale families need installation before dimensions cache.
    // Installing disabled widget/icon banks here needlessly delays first frame;
    // the worker can adopt those optional slots through its existing path.
    if(config.tweaks.icon_scale_enabled){
        for(size_t i=kIconRenderSlotBase;i<kIconRenderSlotBase+6;++i)if(g_slots[i].address)order.push_back(i);
        for(size_t i=kProgressIconSlotBase;i<kProgressIconSlotBase+4;++i)if(g_slots[i].address)order.push_back(i);
    }
    for(size_t i=kMediumFolderSlotBase;i<kSlotCount;++i)if(g_slots[i].address)order.push_back(i);
    if(g_slots[kFolderIconScaleSlot].address)order.push_back(kFolderIconScaleSlot);
    for(size_t i=kFolderAnimScaleSlotBase;i<kFolderAnimScaleSlotBase+kFolderAnimScaleSlotCount;++i)
        if(g_slots[i].address)order.push_back(i);
    for(size_t i=kFolderReturnScaleSlotBase;i<kFolderReturnScaleSlotBase+2;++i)
        if(g_slots[i].address)order.push_back(i);
    if(config.object_scales[2].enabled)
        for(size_t i=kWidgetScaleSlot;i<kWidgetScaleSlot+kWidgetScaleSlotCount;++i)
            if(g_slots[i].address)order.push_back(i);
    if(!dock_end)for(size_t i=kDockPositionSlotBase;i<kDockPositionSlotBase+2;++i)
        if(g_slots[i].address)order.push_back(i);
    if(g_slots[kTitleCustomSlot].address)order.push_back(kTitleCustomSlot);
    if(g_slots[kCustomTitleDrawerSlot].address)order.push_back(kCustomTitleDrawerSlot);
    if(!margin_end&&knob.hook_address)order.push_back(kKnobHookSlotBase);
    for(size_t i=kDrawerSearchSlot;i<kDrawerSearchSlot+2;++i)if(g_slots[i].address)order.push_back(i);
    // Keep the exact scale plan intact when labels are requested too.
    if(early_title) {
        order.push_back(kDesktopTitleHeightSlot);
        order.push_back(kDesktopTitleSlot);
    }
    // Reject overlaps across the whole order before installing any segment.
    const bool order_valid=nhk::valid_slot_order(g_slots,order);
    auto install_first_render=[&] {
        if(!order_valid)return false;
        const auto ensure=[&](std::span<const size_t> part){
            if (measure_widgets && !part.empty() && part.front() == kWidgetScaleSlot
                && g_runtime_features.widget && part.size() == g_runtime_features.widget->builders.size()
                && part.back() == kWidgetScaleSlot + part.size() - 1) {
                MeasureWidgetInstall measure(cost);
                return nhk::ensure_slots_live(g_slots,slot_host(),part);
            }
            return nhk::ensure_slots_live(g_slots,slot_host(),part);
        };
        // Both the hotseat and off-screen widgets can cache stock dimensions
        // before progress overlays finish. Keep their readiness independent.
        const bool combined=scale==home_layout::EarlyScale::with_folders;
        using Slots=std::span<const size_t>;
        const auto finish=[&](Slots remaining) {
            const auto controls=home_layout::requested_insets(config);
            if ((!combined && scale!=home_layout::EarlyScale::icon_and_widget) ||
                !controls.matches(workspace_end,dock_end,margin_end) || !g_runtime_features.widget)
                return ensure(remaining);
            // The full scan includes closed and animated folder sizes, return
            // geometry and idle dock controls. Unknown plans stay one batch.
            static_assert(kFolderAnimScaleSlotCount==5);
            constexpr size_t folders[]={kMediumFolderSlotBase,kMediumFolderSlotBase+1,
                kFolderClosedSizeSlot,kFolderIconScaleSlot,kFolderAnimScaleSlotBase,
                kFolderAnimScaleSlotBase+1,kFolderAnimScaleSlotBase+2,kFolderAnimScaleSlotBase+3,
                kFolderAnimScaleSlotBase+4,kFolderReturnScaleSlotBase,kFolderReturnScaleSlotBase+1};
            constexpr size_t tail[]={kDockPositionSlotBase,kDockPositionSlotBase+1,kKnobHookSlotBase};
            constexpr size_t titles[]={kDesktopTitleHeightSlot,kDesktopTitleSlot};
            return home_layout::install_scale_order(remaining,
                config.tweaks.icon_scale_enabled,
                kIconRenderSlotBase,kProgressIconSlotBase,
                kWidgetScaleSlot,g_runtime_features.widget->builders.size(),
                combined ? Slots(folders) : Slots{},combined ? Slots(tail) : Slots{},ensure,[]{
                    publish_icon_dimensions();
                    __android_log_print(ANDROID_LOG_INFO,kTag,"first-render icon dimensions ready=%u",
                        __atomic_load_n(&hc_icon_render_enabled,__ATOMIC_ACQUIRE));
                },[]{
                    publish_widget_scale();
                    __android_log_print(ANDROID_LOG_INFO,kTag,"first-render widget dimensions ready=%u",
                        __atomic_load_n(&hc_widget_scale_enabled,__ATOMIC_ACQUIRE));
                },[]{
                    publish_folder_dimensions();
                    __android_log_print(ANDROID_LOG_INFO,kTag,"first-render folder dimensions ready=%u",
                        __atomic_load_n(&hc_folder_icon_scale_enabled,__ATOMIC_ACQUIRE));
                },controls,early_title ? Slots(titles) : Slots{},early_cost);
        };
        return home_layout::install_first_order(order,workspace_end,dock_end,ensure,
            [](std::span<const size_t> group){
                if(group.front()==kKnobHookSlotBase){
                    g_knobs[0].hook_armed=nhk::slot_ready(g_slots[kKnobHookSlotBase]);
                    const size_t live=publish_knob_range(0,1,false,false);
                    __android_log_print(ANDROID_LOG_INFO,kTag,"first-render dock bottom ready=%zu",live);
                    return;
                }
                if(group.front()==kDockPositionSlotBase){
                    const bool ready=publish_dock_position();
                    __android_log_print(ANDROID_LOG_INFO,kTag,"first-render dock pair ready=%d",ready);
                    return;
                }
                for(size_t i=2;i<=3;++i)
                    g_knobs[i].hook_armed=nhk::slot_ready(g_slots[kKnobHookSlotBase+i]);
                // No gesture startup, indicator publication or unrelated locks here.
                (void)publish_knob_range(2,4,false,false);
                __android_log_print(ANDROID_LOG_INFO,kTag,"first-render workspace pair ready=%d",
                    int(g_knobs[2].hook_armed&&g_knobs[3].hook_armed));
            }, [](std::span<const size_t> group){
                for(auto i:group) {
                    const auto& slot=g_slots[i];
                    if(nhk::slot_has_pending(slot)||(slot.backend_owned&&!nhk::slot_ready(slot)))return false;
                }
                return true;
            },margin_end,insets.dock_bottom,finish,early_cost);
    };
#ifdef HYPERCEILER_DOCK_NATIVE_MOTION
    const auto bound=monotonic_ms();
    const bool guard_ready=order.empty()||home_madvise_prepare_first_render(
        worker&&(workspace_requested||dock_end||margin_end||scale!=home_layout::EarlyScale::none)
            &&!home_layout_engine::InLoaderCallback());
    const auto prepared=monotonic_ms();
    const bool installed=guard_ready&&!order.empty()&&install_first_render();
    const auto finished=monotonic_ms();
    if(scan_started && scan_started<=scan_finished && scan_finished<=bound && bound<=prepared && prepared<=finished)
        __android_log_print(ANDROID_LOG_INFO,kTag,
            "first-render timing worker=%d scan=%llu bind=%llu guard=%llu install=%llu ms",
            worker,static_cast<unsigned long long>(scan_finished-scan_started),
            static_cast<unsigned long long>(bound-scan_finished),static_cast<unsigned long long>(prepared-bound),
            static_cast<unsigned long long>(finished-prepared));
    __android_log_print(ANDROID_LOG_INFO,kTag,"first-render bank slots=%zu valid=%d guard=%d installed=%d",order.size(),order_valid,guard_ready,installed);
#else
    if(!order.empty())(void)install_first_render();
#endif
    knob.hook_armed=nhk::slot_ready(g_slots[kKnobHookSlotBase]);
    for(size_t i=2;i<=3;++i)g_knobs[i].hook_armed=nhk::slot_ready(g_slots[kKnobHookSlotBase+i]);
    for(unsigned i=6;i<=7;++i)g_knobs[i].hook_armed=nhk::slot_ready(g_slots[kKnobHookSlotBase+i]);
    hc_layout_dart_IndicatorDot_armed=nhk::slot_ready(g_slots[kIndicatorDotSlot]);
    (void)publish_hooks();
    // Log after publication, outside the slot callbacks. No per-slot log,
    // process paths, positions or widget names. A failed clock reports -1.
    if (cost.install.count) {
        const auto report=[](const char* stage, const cold::Cost& sample) {
            __android_log_print(ANDROID_LOG_INFO,kTag,
                "first-render cost stage=%s calls=%u elapsed_us=%" PRId64
                " cpu_us=%" PRId64 " max_us=%" PRId64,
                stage, sample.count, sample.wall, sample.cpu, sample.peak);
        };
        report("scan",cost.scan);
        // These are children of scan. Map samples below are children of the
        // corresponding install group. Keep the widget-only maps total intact.
        if (cost.scan_parse.count) report("scan_parse",cost.scan_parse);
        if (cost.scan_icons.count) report("scan_icons",cost.scan_icons);
        if (cost.scan_margin.count) report("scan_margin",cost.scan_margin);
        if (cost.scan_desktop.count) report("scan_desktop",cost.scan_desktop);
        if (cost.scan_dock.count) report("scan_dock",cost.scan_dock);
        if (cost.scan_folders.count) report("scan_folders",cost.scan_folders);
        if (cost.scan_widgets.count) report("scan_widgets",cost.scan_widgets);
        if (cost.scan_geometry.count) report("scan_geometry",cost.scan_geometry);
        const auto group=[&](const char* stage,const char* maps,const home_layout::EarlyGroupCost& item) {
            if (item.count) {
                report(stage,item);
                report(maps,item.maps);
            }
        };
        group("workspace","workspace_maps",cost.early.workspace);
        group("dock","dock_maps",cost.early.dock);
        group("bottom","bottom_maps",cost.early.bottom);
        group("icons","icons_maps",cost.early.icons);
        group("folders","folders_maps",cost.early.folders);
        report("widgets",cost.install);
        report("maps",cost.maps);
        report("sample_inventory",cost.sample.inventory);
        report("sample_stream",cost.sample.stream);
        report("sample_ownership",cost.sample.ownership);
        report("read",cost.reads);
        report("diagnostics",cost.diagnostics);
    }
    // The normal worker adopts these slots. Never wait for it while the first
    // icon/Hotseat controller is about to cache its dimensions.
    // Do not finish the general loader prime: the other layout knobs still
    // need its bootstrap publication before the worker adopts the bank.
    static std::atomic_uint32_t previous{UINT32_MAX};
    const uint32_t state=uint32_t(have_config)|(uint32_t(__atomic_load_n(&hc_icon_render_enabled,__ATOMIC_ACQUIRE))<<1)
        |(uint32_t(knob.hook_armed)<<2)|(uint32_t(g_drawer_search_ready.load(std::memory_order_acquire))<<3)
        |(__atomic_load_n(&hc_folder_icon_scale_enabled,__ATOMIC_ACQUIRE)<<4)
        |(__atomic_load_n(&hc_widget_scale_enabled,__ATOMIC_ACQUIRE)<<5)
        |(__atomic_load_n(&hc_dart_columns_ready,__ATOMIC_ACQUIRE)<<6)
        |(__atomic_load_n(&hc_grid_autofit_ready,__ATOMIC_ACQUIRE)<<7);
    if(previous.exchange(state,std::memory_order_relaxed)!=state)
        __android_log_print(ANDROID_LOG_INFO,kTag,"first-render bootstrap config=%d icons=%d dock_margin=%d drawer=%d folders=%d widget=%d grid=%u autofit=%u; single pass, no Binder",
            have_config,__atomic_load_n(&hc_icon_render_enabled,__ATOMIC_ACQUIRE),knob.hook_armed,g_drawer_search_ready.load(std::memory_order_acquire),
            __atomic_load_n(&hc_folder_icon_scale_enabled,__ATOMIC_ACQUIRE),__atomic_load_n(&hc_widget_scale_enabled,__ATOMIC_ACQUIRE),
            __atomic_load_n(&hc_dart_columns_ready,__ATOMIC_ACQUIRE),__atomic_load_n(&hc_grid_autofit_ready,__ATOMIC_ACQUIRE));
}

void prime_home_layout_first_render(HookFunction hook,UnhookFunction unhook) {
    if (nhk::home_safe_mode::decision().blocked) return;
    if(!hook||g_first_render_finished.load(std::memory_order_acquire)
        ||g_loader_priming.test_and_set(std::memory_order_acquire))return;
    struct Lease {~Lease(){g_loader_priming.clear(std::memory_order_release);}} lease;
    g_hook_function=hook;g_unhook_function=unhook;
    prime_home_layout_first_render_locked();
}

void prime_home_layout_first_render_from_property(HookFunction hook,UnhookFunction unhook) {
    if (nhk::home_safe_mode::decision().blocked) return;
    // This fallback is not a render-thread initialization API, including before
    // a worker exists. Do not consume its first-frame attempt from that thread.
    if(gettid()!=getpid())return;
    // Keep the genuine library-load first-frame path, and one property fallback
    // before a worker exists. Thereafter even a missing image/configuration is
    // worker-owned: property_get must not retry ELF/maps I/O on a gesture thread.
    if(g_started.load(std::memory_order_acquire)||g_back_setup_complete.load(std::memory_order_acquire)
        ||g_attempts.load(std::memory_order_acquire)>=kMaxWorkerAttempts)return;
    prime_home_layout_first_render(hook,unhook);
}

void prime_home_layout_knobs(HookFunction hook, UnhookFunction unhook) {
    if (nhk::home_safe_mode::decision().blocked) return;
    if (hook == nullptr || g_loader_prime_finished.load(std::memory_order_acquire)) return;
    if (g_loader_priming.test_and_set(std::memory_order_acquire)) return;
    struct ReleasePrime { ~ReleasePrime() { g_loader_priming.clear(std::memory_order_release); } } release;
    // The worker may have completed the handoff after the first flag read.
    if (g_loader_prime_finished.load(std::memory_order_acquire)) return;
    /*
     * Everything below runs inside the dlopen callback, on the launcher main thread, with the linker
     * lock held - and the desktop's own start-up is blocked behind it. Mark the thread so the symbol
     * lookups only consume an index that already exists instead of building one here: the build reads
     * the whole .gnu_debugdata out of the APK and xz-decodes it, which is milliseconds on an idle
     * device and long enough to trip the 5 s input-dispatch timeout on a busy one.
     */
    struct LoaderScope {
        LoaderScope() { home_layout_engine::SetInLoaderCallback(true); }
        ~LoaderScope() { home_layout_engine::SetInLoaderCallback(false); }
    } loader_scope;

    g_hook_function = hook;
    g_unhook_function = unhook;
    g_dart_discovery_retry.reset();
    if (!ensure_dart_library()) return;
    char debug_gate[PROP_VALUE_MAX] = {};
    if (__system_property_get("debug.hyperceiler.layout.override", debug_gate) > 0
        && debug_gate[0] == '1') {
        apply_debug_hook_overrides();
    }
    // Shipped hook targets, the same pass the worker runs later.
    for (size_t index = 0; index < g_knobs.size(); ++index) {
        if (kKnobHookSymbols[index] == nullptr || g_knobs[index].hook_mode) continue;
        g_knobs[index].hook_mode = true;
        g_knobs[index].symbol = kKnobHookSymbols[index];
    }
    /*
     * One pass, no wait. This used to be a bounded `for (attempt < 25) { delay_ms(20); bind_knobs(); }`
     * loop - up to half a second of deliberate sleep on the main thread - so the callback could "beat
     * the first layout" instead of leaving it to the worker. That is exactly the cost that has to go:
     * the wait does not make the binding succeed, it only makes the main thread sit still while the
     * index is still being built by somebody else. If the index is ready the single call binds
     * everything it can; if it is not, this returns immediately and the worker - which already runs
     * the same loop on its own thread with a longer budget - finishes the job and its own binding
     * pass publishes the hooks. The only thing given up here is a few frames of head start on a
     * device whose index happens to be slow to build, which is precisely the device this protects.
     */
    (void)bind_knobs();
    /*
     * Bootstrap the first layout from cache without Binder or a blocking mutex.
     * The loader callback holds the linker lock: synchronous configuration here
     * deadlocks against a worker inside query_binder/dlsym. If the cache is busy,
     * leave existing values untouched and let the worker publish after loading.
     */
    home_layout::Config config;
    const bool have_config = home_layout::query_bootstrap_config(config);
    if (have_config) {
        sync_title_config(config);
        for (size_t index = 0; index < HC_LAYOUT_KNOB_COUNT; ++index) {
            g_knobs[index].requested.store(config.knobs[index].enabled, std::memory_order_relaxed);
            g_knobs[index].delta_dp.store(requested_knob_delta(config.knobs[index]),
                std::memory_order_relaxed);
        }
    }
    std::vector<size_t> order; // worker adopts these same registered slots after publication
    (void) bind_title_color();
    (void) bind_title_custom();
    (void) bind_drawer_title();
    (void) bind_desktop_title();
    (void) bind_icon_render();
    (void) bind_desktop_icon_render();
    (void) bind_progress_icon_render();
    (void) bind_folder_icon_scale();
    (void) bind_folder_animation_scale();
    (void) bind_folder_app_return_scale();
    (void) bind_folder_preview_return();
    (void) bind_dock_position();
    (void) bind_widget_scale();
    (void) bind_title_hide();
    const size_t added = arm_hooks(order);
    if (added == 0 && order.empty()) return;
    /*
     * One slot per ensure call, each with its own verdict. A batched ensure returns a single false
     * for the whole order, which hides which address the bank refused - the difference between a
     * page that cannot be written and a prologue that cannot be replayed is exactly the diagnosis.
     */
    for (const size_t index : order) {
        Slot &slot = g_slots[index];
        Words live{};
        const bool read_ok = stable_read(slot, live);
        const bool same = read_ok && live == slot.original_words;
        __android_log_print(ANDROID_LOG_INFO, kTag,
            "layout slot %zu addr=%p read=%d same=%d live0=%08x orig0=%08x", index,
            reinterpret_cast<void *>(slot.address), read_ok, same, read_ok ? live[0] : 0,
            slot.original_words[0]);
        std::vector<size_t> single{index};
        const bool one = nhk::ensure_slots_live(g_slots, slot_host(), single);
        __android_log_print(ANDROID_LOG_INFO, kTag, "layout slot %zu live=%d", index, one ? 1 : 0);
        if (!one) {
            for (KnobRuntime &knob : g_knobs) {
                if (knob.hook_mode && knob.hook_armed &&
                    kKnobHookSlotBase + (&knob - g_knobs.data()) == index
                    && !nhk::slot_has_pending(slot)) {
                    knob.hook_armed = false;
                }
            }
        }
    }
    publish_hooks();
    if (have_config) {
        (void) sync_hotseat_capacity(config.tweaks.hotseat_unlimited);
        (void) sync_widget_move(config.widget_allow_move);
        (void) sync_folder_auto_close(config.folder_auto_close);
        (void) sync_dock_titles(config.dock_show_title);
    }
    g_loader_prime_finished.store(true, std::memory_order_release);
}

void prime_home_layout_probe(HookFunction hook, UnhookFunction unhook) {
    if (nhk::home_safe_mode::decision().blocked) return;
    /*
     * Idempotent: the loader reports libapp.so more than once. Overwriting an already registered slot
     * reset its bookkeeping and made the bank install a second hook on the same address, which killed
     * the launcher - the hook itself had installed cleanly on the first call (live=1).
     */
    if (g_knobs[2].hook_armed || g_probe_primed) return;
    /*
     * This is a second dlopen-callback entry point, with a symbol lookup of its own
     * (HomeLayoutEngineFindSymbol at the bottom). It has to carry the same marker as prime_home_layout_knobs
     * or a device with the probe property set would still build the whole symbol index on the
     * launcher main thread - the exact ANR this fix exists to remove.
     */
    struct LoaderScope {
        LoaderScope() { home_layout_engine::SetInLoaderCallback(true); }
        ~LoaderScope() { home_layout_engine::SetInLoaderCallback(false); }
    } loader_scope;
    char probe[PROP_VALUE_MAX] = {};
    if (__system_property_get("debug.hyperceiler.layout.probe_top", probe) <= 0
        || probe[0] != '1') return;
    if (hook == nullptr) return;
    g_hook_function = hook;
    g_unhook_function = unhook;
    g_dart_discovery_retry.reset();
    if (!ensure_dart_library()) return;
    g_knobs[2].hook_mode = true;
    g_knobs[2].symbol = "GridSizeCalRules.stableWorkspaceCellPaddingTop";
    g_knobs[2].hook_entry = reinterpret_cast<void *>(hc_layout_passthrough_entry);
    g_knobs[2].hook_original = &hc_layout_passthrough_original;
    uint32_t va = 0;
    uint32_t size = 0;
    if (!home_layout_engine::HomeLayoutEngineFindSymbol(g_knobs[2].symbol.c_str(), &va, &size) || size < 16) {
        __android_log_print(ANDROID_LOG_WARN, kTag, "layout probe: symbol not found");
        return;
    }
    if (!bind_dart_target(va, g_knobs[2].hook_address, g_knobs[2].hook_source,
            g_knobs[2].hook_words)) {
        __android_log_print(ANDROID_LOG_WARN, kTag, "layout probe: bind failed va=%#x", va);
        return;
    }
    /*
     * Fill the same two diagnostic fields bind_knobs fills, so this slot's log line reports the
     * address it actually hooked instead of a zero. The worker's per-knob line is the one place a
     * reader checks "what did we hook, in which build" - a zero there is worse than useless.
     */
    g_knobs[2].getter = va;
    g_knobs[2].getter_size = size;
    static std::vector<size_t> order;
    const size_t slot = kKnobHookSlotBase + 2;
    g_slots[slot] = {g_knobs[2].hook_address, g_knobs[2].hook_entry, g_knobs[2].hook_original,
        g_knobs[2].hook_source, g_knobs[2].hook_words};
    order.push_back(slot);
    g_knobs[2].hook_armed = true;
    g_probe_primed = true;
    const bool live = nhk::ensure_slots_live(g_slots, slot_host(), order);
    __android_log_print(ANDROID_LOG_WARN, kTag,
        "layout probe primed va=%#x addr=%p live=%d", va,
        reinterpret_cast<void *>(g_knobs[2].hook_address), live ? 1 : 0);
}

/*
 * One line per distinct start verdict per process.
 *
 * Every gate below used to return without a word, which made "this desktop has no layout worker"
 * indistinguishable from "the worker runs and says nothing" - the question POWER_AUDIT_20260917 §5.1
 * could not answer, and the one a whole device session was spent on. Each verdict is reported once,
 * because the property hook that calls this fires on every property read and would otherwise turn
 * the instrumentation into a log storm.
 */
uint32_t start_verdict_bit(const char *verdict) {
    if (verdict == nullptr) return 1u << 0;
    if (std::strcmp(verdict, "hook-null") == 0) return 1u << 1;
    if (std::strcmp(verdict, "ready") == 0) return 1u << 2;
    if (std::strcmp(verdict, "dart-ready") == 0) return 1u << 3;
    if (std::strcmp(verdict, "attempts-exhausted") == 0) return 1u << 4;
    return 1u << 5;
}

void report_start_verdict(const char *site, const char *verdict, bool adopted, int attempts) {
    static std::atomic<uint32_t> reported{0};
    const uint32_t bit = start_verdict_bit(verdict);
    if ((reported.fetch_or(bit, std::memory_order_acq_rel) & bit) != 0) return;
    __android_log_print(ANDROID_LOG_INFO, kTag,
        "layout start site=%s pid=%d adopted=%d verdict=%s attempts=%d ready=%d dart_ready=%d "
        "started=%d",
        site != nullptr ? site : "?", static_cast<int>(getpid()), adopted ? 1 : 0,
        verdict != nullptr ? verdict : "starting", attempts,
        g_ready.load(std::memory_order_relaxed) ? 1 : 0,
        g_dart_ready.load(std::memory_order_relaxed) ? 1 : 0,
        g_started.load(std::memory_order_relaxed) ? 1 : 0);
}

/*
 * `site` names the signal that asked for the worker (native-init / property / setprogname / library /
 * configure), so the log above can say which of the five call sites got what verdict.
 */
void prime_native_columns(HookFunction hook, UnhookFunction unhook) {
    if (!hook || gettid()!=getpid() || g_slots[kNativeColumnsSlot].backend_owned
        ||g_native_columns_prime_attempted.load(std::memory_order_acquire)
        ||g_back_setup_complete.load(std::memory_order_acquire)) return;
    const uint64_t now=monotonic_ms();
    if(now<g_native_columns_prime_next)return;
    g_native_columns_prime_next=now+200;
    if(g_loader_priming.test_and_set(std::memory_order_acquire))return;
    struct Release {~Release(){g_loader_priming.clear(std::memory_order_release);}} release;
    home_layout::Config config;
    if(!home_layout::query_bootstrap_config(config)||!config.grid_enabled)return;
    std::ifstream maps("/proc/self/maps");if(!maps)return;
    auto all=nhk::parse_file_mappings(maps);auto path=launcher_apk(all);if(!path)return;
    auto rust=open_library(*path,"libapp_launcher.so",all);if(!rust)return;
    g_native_columns_prime_attempted.store(true,std::memory_order_release);
    auto root=home_layout::elf_targets::resolve(rust->bytes);
    auto shape=root?home_layout::resolve_native_columns(rust->bytes,*root):std::nullopt;
    if(!shape){
        __android_log_print(ANDROID_LOG_WARN,kTag,"native columns pre-init contract unavailable; worker owns further discovery");
        return;
    }
    uintptr_t address=0;nhk::CodeSource source{};Words words{};
    if(!bind_target(*rust,shape->splice,address,source,words))return;
    g_hook_function=hook;g_unhook_function=unhook;
    // stable_read proves ownership through current_mappings(), including on the
    // first loader callback before locate()/the worker has published any image.
    // Publish this validated Rust container BEFORE asking the bank to install.
    g_container_path=rust->path;g_view_begin=rust->view_begin;g_view_end=rust->view_end;
    g_native_columns=*shape;
    g_slots[kNativeColumnsSlot]={address,reinterpret_cast<void*>(hc_native_columns_entry),
        &hc_native_columns_original,source,words};
    __atomic_store_n(&hc_native_columns_request,
        1u|(unsigned(std::clamp(config.cell_x,1,8))<<8),__ATOMIC_RELEASE);
    // The worker's first full bind can finish after the first Dart pipeline.
    // Publish BOTH scalar requests from this same already-read boot snapshot.
    __atomic_store_n(&hc_grid_autofit_requested,
        1u|(unsigned(std::clamp(config.cell_y,2,16))<<8),__ATOMIC_RELEASE);
    const bool live=nhk::ensure_slots_live(g_slots,slot_host(),std::vector<size_t>{kNativeColumnsSlot});
    __android_log_print(ANDROID_LOG_INFO,kTag,"native columns pre-init live=%d slot=%u",live,shape->slot);
}

void start_home_layout_hooks(const char *site, HookFunction hook, UnhookFunction unhook) {
    if (nhk::home_safe_mode::decision().blocked) return;
    // Property callers can be the Flutter raster or input worker. A cold bank
    // must not make their property read perform discovery/fork reset/install.
    // Explicit library/configuration/native startup paths are unaffected.
    if(site&&std::strcmp(site,"property")==0&&gettid()!=getpid())return;
    /*
     * Adopt (and therefore reset) inherited state before reading a single gate: a desktop that
     * inherited "already running" would otherwise never create its own worker, and every call site
     * relying on its own prepare call is exactly the discipline that failed here.
     */
    const bool adopted = adopt_layout_state();
    // Once a worker owns initialization/recovery, property_get is only a
    // signal. Missing images/contracts must not re-enter /proc/APK discovery
    // from gralloc, resource creation or the gesture/input event loop.
    // Library/configure callbacks keep their existing early/retry semantics.
    if(site&&std::strcmp(site,"property")==0
        &&(g_started.load(std::memory_order_acquire)||g_ready.load(std::memory_order_acquire)
            ||g_dart_ready.load(std::memory_order_acquire)
            ||g_attempts.load(std::memory_order_acquire)>=kMaxWorkerAttempts))return;
    // Property and library notifications only start/wake the worker. Mapping
    // discovery, stable reads and native hook installation stay off the caller.
    // A property call made recursively by the primer must not start a competing worker.
    if(g_loader_priming.test(std::memory_order_acquire))return;
    const int attempts = g_attempts.load(std::memory_order_acquire);
    const char *verdict = nullptr;
    if (hook == nullptr) verdict = "hook-null";
    else if (g_ready.load(std::memory_order_relaxed)) verdict = "ready";
    else if (g_dart_ready.load(std::memory_order_relaxed)) verdict = "dart-ready";
    else if (attempts >= kMaxWorkerAttempts) verdict = "attempts-exhausted";
    if (verdict == nullptr) {
        bool expected = false;
        if (!g_started.compare_exchange_strong(expected, true, std::memory_order_acq_rel)) {
            verdict = "already-started";
        }
    }
    if (verdict != nullptr) {
        report_start_verdict(site, verdict, adopted, attempts);
        return;
    }
    report_start_verdict(site, nullptr, adopted, attempts);
    g_attempts.fetch_add(1, std::memory_order_acq_rel);
    g_hook_function = hook;
    g_unhook_function = unhook;
    pthread_attr_t attributes{};
    if (pthread_attr_init(&attributes) != 0) {
        g_started.store(false, std::memory_order_release);
        return;
    }
    pthread_attr_setdetachstate(&attributes, PTHREAD_CREATE_DETACHED);
    pthread_t thread{};
    const int created = pthread_create(&thread, &attributes, worker, nullptr);
    pthread_attr_destroy(&attributes);
    if (created != 0) {
        g_started.store(false, std::memory_order_release);
        __android_log_print(ANDROID_LOG_ERROR, kTag, "layout worker unavailable=%d", created);
    }
}

void notify_home_layout_library_loaded() {
    g_library_load_notified.store(true, std::memory_order_release);
}

void notify_home_back_launcher_loaded() {
    g_back_library_notified.store(true, std::memory_order_release);
}

#ifndef HYPERCEILER_HYOS_BACKEND
void publish_home_back_preferences(int height, int width) {
    const auto packed = static_cast<uint32_t>(height) | (static_cast<uint32_t>(width) << 16);
    const auto previous = g_live_back_config.exchange(packed, std::memory_order_acq_rel);
    if (previous == packed || packed == kStockBackConfig
            || g_back_regions_ready.load(std::memory_order_acquire)) return;
    {
        std::lock_guard lock(g_back_config_mutex);
        g_back_config_pending = true;
    }
    g_back_config_changed.notify_one();
}
#endif

#ifdef HYPERCEILER_HYOS_BACKEND
void hyperceiler_home_maintain_back_gesture(HookFunction hook, UnhookFunction unhook) {
    if (!hook || nhk::home_safe_mode::decision().blocked) return;
    home_layout::Config config;
    if (!hyos_control::layout_config(config)) return;
    g_back_gesture_config.store(uint32_t(config.back_gesture.height)
        | (uint32_t(config.back_gesture.width) << 16), std::memory_order_release);
    g_hook_function = hook;
    g_unhook_function = unhook;
    static uint64_t last_check = 0;
    const auto now = monotonic_ms();
    discover_back_regions(now);
    const bool verify_mapping = interval_due(last_check, now, kGenerationCheckMs);
    if (verify_mapping) last_check = now;
    maintain_back_regions(now, verify_mapping);
}
#endif
