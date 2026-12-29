/* SPDX-License-Identifier: AGPL-3.0-or-later */
package com.sevtinge.hyperceiler.common.utils;

import android.text.TextUtils;

import androidx.preference.Preference;
import androidx.preference.PreferenceGroup;

import java.util.function.BooleanSupplier;
import java.util.function.IntPredicate;

/**
 * 澎湃系统 4 的实测显示规则。仅影响入口，不清空配置，也不改动功能执行逻辑。
 * 硬件不适用时仅展示，系统已提供相同功能时隐藏入口。未测和受阻沿用原规则。修复后须在原场景复测通过再移出清单。
 * 部分验证可能只覆盖设置操作，具体范围见每个设置键上方的说明。
 */
public final class Os4FeatureStatus {
    private static final int NORMAL = 0;
    private static final int HIDDEN = 1;
    private static final int PARTIAL = 2;
    private static final String SUFFIX = "（部分功能可用）";
    private static final int TABLET_ONLY = 3;
    private static final int FOLD_ONLY = 4;
    private static final int NATIVE_HAPTIC = 5;
    public static final int GALLERY_NATIVE = 6;
    public static final int NATIVE_DOUBLE_PRESS = 7;
    public static final int NATIVE_AOD_TIME = 8;
    public static final int NATIVE_AOD_AON = 9;
    public static final int NATIVE_TAPLUS = 10;
    public static final int NATIVE_RECORDER = 11;
    public static final int NATIVE_THEME_IMPORT = 12;
    public static final int LEGACY_USB = 13;
    public static final int LEGACY_RESIZE = 14;
    public static final int LEGACY_HOME = 15;
    public static final int LEGACY_CAMERA = 16;
    public static final int LEGACY_RECORDER = 17;
    private static final String UNAVAILABLE = "（OS4不适用）";
    private static volatile boolean enabled;
    private static BooleanSupplier tablet;
    private static BooleanSupplier foldable;
    private static BooleanSupplier nativeHaptic;

    private static IntPredicate capabilities;

    private Os4FeatureStatus() {}

    /** 在应用启动时确定系统版本，列表绑定和搜索时无需重复读取系统属性。 */
    public static void initialize(boolean os4, BooleanSupplier isTablet,
                                  BooleanSupplier isFoldable, BooleanSupplier hasHaptic) {
        initialize(os4, isTablet, isFoldable, hasHaptic, ignored -> false);
    }

    public static void initialize(boolean os4, BooleanSupplier isTablet,
                                  BooleanSupplier isFoldable, BooleanSupplier hasHaptic,
                                  IntPredicate hasCapability) {
        capabilities = hasCapability;
        tablet = isTablet;
        foldable = isFoldable;
        nativeHaptic = hasHaptic;
        enabled = os4;
    }

    private static boolean hidden(int state) {
        if (state == HIDDEN) return true;
        if (state == NATIVE_HAPTIC) return nativeHaptic.getAsBoolean();
        if (state < NATIVE_DOUBLE_PRESS || state > NATIVE_THEME_IMPORT) return false;
        if ((state == NATIVE_TAPLUS || state == NATIVE_AOD_TIME)
            && (tablet.getAsBoolean() || foldable.getAsBoolean())) return false;
        return capabilities.test(state);
    }

    private static boolean unavailable(int state) {
        return (state == TABLET_ONLY && !tablet.getAsBoolean())
            || (state == FOLD_ONLY && !foldable.getAsBoolean())
            || (state == LEGACY_HOME && !tablet.getAsBoolean() && !foldable.getAsBoolean() && capabilities.test(state))
            || ((state == GALLERY_NATIVE || state == LEGACY_USB || state == LEGACY_RESIZE
                || state == LEGACY_CAMERA || state == LEGACY_RECORDER) && capabilities.test(state));
    }

    public static boolean isUnavailable(String key) {
        return enabled && unavailable(status(key));
    }

    /** 仅供四代已移除、按设备能力恢复为只读说明的入口使用，旧系统沿用原有搜索结果。 */
    public static boolean hideReadOnlyEntry(String key) {
        return enabled && !unavailable(status(key));
    }

    /** 动态能力只影响当前显示。系统组件更新后，原本隐藏的条目仍可从本地索引找回。 */
    public static boolean isExcludedFromIndex(String key) {
        return enabled && status(key) == HIDDEN;
    }

    public static boolean isHidden(String key) {
        return enabled && hidden(status(key));
    }

    public static boolean isPartial(String key) {
        return enabled && status(key) == PARTIAL;
    }

    /** 搜索与推荐在一次绑定中共用一次能力判断，避免标题和可点击状态跨越缓存过期点。 */
    public enum Display {
        NORMAL(null, true), LIMITED(SUFFIX, true), DISABLED(UNAVAILABLE, false), DETAIL(UNAVAILABLE, true);

        private final String suffix;
        public final boolean selectable;

        Display(String suffix, boolean selectable) {
            this.suffix = suffix;
            this.selectable = selectable;
        }

        public CharSequence label(CharSequence title) {
            return suffix == null ? title : appendLabel(title, suffix);
        }
    }

    public static Display display(String key) {
        if (!enabled) return Display.NORMAL;
        int state = status(key);
        if (state == PARTIAL) return Display.LIMITED;
        if (unavailable(state)) return Display.DISABLED;
        // 平板设置仍可进入只读详情。
        if ("prefs_key_system_framework_mipad".equals(key) && !tablet.getAsBoolean()) return Display.DETAIL;
        return Display.NORMAL;
    }

    public static CharSequence label(String key, CharSequence title) {
        return display(key).label(title);
    }

    private static CharSequence appendLabel(CharSequence title, String suffix) {
        if (TextUtils.isEmpty(title) || title.toString().contains(suffix)) return title;
        return TextUtils.concat(title, suffix);
    }

    public static void apply(PreferenceGroup screen) {
        if (enabled && screen != null) applyGroup(screen);
    }

    private static void applyGroup(PreferenceGroup group) {
        for (int i = 0, count = group.getPreferenceCount(); i < count; i++) {
            Preference item = group.getPreference(i);
            int state = status(item.getKey());
            if (hidden(state)) {
                if (item.isVisible()) item.setVisible(false);
                continue;
            }
            boolean blocked = unavailable(state);
            if (blocked) {
                // 偏好列表会把带依赖的禁用项再次隐藏。仅解除本页只读项的依赖，不改原配置。
                if (!TextUtils.isEmpty(item.getDependency())) item.setDependency(null);
                // 原本无标题的网格滑杆也要能看到名称和不适用原因。
                if (item.getLayoutResource() == fan.preference.R.layout.miuix_preference_widget_seekbar_compat_no_title) {
                    item.setLayoutResource(fan.preference.R.layout.miuix_preference_widget_seekbar_compat);
                }
                item.setEnabled(false);
                item.setSelectable(false);
                if (!item.isVisible()) item.setVisible(true);
            }
            if (state == PARTIAL || blocked) {
                // 无标题滑杆由同组的开关标注，避免插入空标题或改变滑杆布局。
                CharSequence title = item.getTitle();
                CharSequence marked = appendLabel(title, blocked ? UNAVAILABLE : SUFFIX);
                if (marked != title) {
                    item.setSingleLineTitle(false);
                    item.setTitle(marked);
                }
            }
            if (item instanceof PreferenceGroup child) applyGroup(child);
        }
    }

    private static int status(String key) {
        if (key == null) return NORMAL;
        switch (key) {
            // 折叠屏网格需要折叠屏桌面，直板机没有折叠布局。
            case "prefs_key_home_layout_fold_grid_enable":
            // 折叠屏长边格数只作用于折叠布局，不能用直板机长边代替。
            case "prefs_key_home_layout_fold_major":
            // 折叠屏短边格数只作用于折叠布局，不能用直板机短边代替。
            case "prefs_key_home_layout_fold_minor":
                return FOLD_ONLY;

            // 平板网格需要平板桌面，手机使用独立的网格配置。
            case "prefs_key_home_layout_pad_grid_enable":
            // 长边格数只被平板布局读取，手机端保留原配置。
            case "prefs_key_home_layout_pad_major":
            // 短边格数只被平板布局读取，手机端保留原配置。
            case "prefs_key_home_layout_pad_minor":
            // 横屏内边距仅在平板文件夹布局中读取，手机横屏不使用该值。
            case "prefs_key_home_folder_horizontal_padding_pad_h":
            // 竖屏内边距仅在平板文件夹布局中读取，手机竖屏不使用该值。
            case "prefs_key_home_folder_horizontal_padding_pad_v":
            // 驱动版本由平板触控笔驱动使用，手机没有对应的平板输入路径。
            case "prefs_key_mipad_input_bluetooth_version":
            // 解除蓝牙限制仅针对平板触控笔，普通手机蓝牙不适用。
            case "prefs_key_mipad_input_disable_bluetooth_new":
            // 忽略手势仅针对平板触控笔按键，手机没有对应按键处理路径。
            case "prefs_key_mipad_input_ingore_gesture":
            // 切换手指数依赖平板多指手势，手机使用不同的手势处理。
            case "prefs_key_mipad_input_need_finger_num":
            // 恢复退出键针对平板键盘映射，普通手机不使用该映射。
            case "prefs_key_mipad_input_restore_esc":
            // 日期格式只应用于平板独立日期时钟，手机时钟格式另设。
            case "prefs_key_system_ui_statusbar_clock_editor_p":
            // 手机状态栏没有平板独立日期时钟，隐藏选项仅针对平板。
            case "prefs_key_system_ui_statusbar_clock_pad_hide":
            // 加粗作用于平板独立日期时钟，手机没有该视图。
            case "prefs_key_system_ui_statusbar_clock_pad_bold":
            // 字号作用于平板独立日期时钟，手机没有该视图。
            case "prefs_key_system_ui_statusbar_clock_size_4":
            // 左边距作用于平板独立日期时钟，手机没有该视图。
            case "prefs_key_system_ui_statusbar_clock_left_margin_4":
            // 右边距作用于平板独立日期时钟，手机没有该视图。
            case "prefs_key_system_ui_statusbar_clock_right_margin_4":
            // 纵向偏移作用于平板独立日期时钟，手机没有该视图。
            case "prefs_key_system_ui_statusbar_clock_vertical_offset_4":
                return TABLET_ONLY;

            // 纯原生图库没有旧版超动态显示判断方法，混合包仍保留原开关。
            case "prefs_key_gallery_enable_hdr_enhanced":
            // 纯原生图库没有照片电影的旧版查询类，编辑器也未确认等价查询。
            case "prefs_key_gallery_enable_photo_movie":
            // 纯原生图库不加载旧版文字识别辅助类，无法套用原解锁规则。
            case "prefs_key_gallery_enable_ocr":
            // 纯原生图库没有旧版表格识别方法，原开关不能控制新入口。
            case "prefs_key_gallery_enable_ocr_form":
            // 纯原生图库的文档转换不再经过旧版辅助类，原开关对此路径不适用。
            case "prefs_key_gallery_enable_pdf":
            // 纯原生图库没有原规则依赖的用户信息构造方法，不能据此更改回收站保留时长。
            case "prefs_key_gallery_longer_trashbin_time":
                return GALLERY_NATIVE;

            // 系统已开启双指操作能力且传送门设置可达，关闭模块开关仍有单指和双指长按两项。
            case "prefs_key_content_extension_double_press":
                return NATIVE_DOUBLE_PRESS;

            // 原厂息屏组件已解除仅轻触显示的限制，无需重复覆盖同一特性位。屏幕另有限制时保留。
            case "prefs_key_aod_unlock_always_on_display_hyper":
                return NATIVE_AOD_TIME;

            // 原厂组件已读取智能息屏支持位且智能感知组件已启用，模块只重复开启同一位，不代表已验证传感器效果。
            case "prefs_key_aod_unlock_aon":
                return NATIVE_AOD_AON;

            // 直板手机在非电脑模式下可由系统直接打开传送门设置，其他形态保留原入口。
            case "prefs_key_content_extension_unlock_taplus":
                return NATIVE_TAPLUS;

            // 系统录屏已按原厂默认值启用播放音频支持，模块只重复设置同一属性，不代表每个应用都能录音。
            case "prefs_key_screenrecorder_force_support_playback_capture":
                return NATIVE_RECORDER;

            // 原厂本地主题页已直接提供导入按钮，旧版页尾的编号已指向其他控件，无需再次插入。
            case "prefs_key_theme_manager_restore_local_import":
                return NATIVE_THEME_IMPORT;

            // 两版原厂设置仍有旧选择器声明，但已无对应实现类，禁止弹窗规则不能在新页面生效。
            case "prefs_key_system_settings_usb_mode":
            // 新页面缺少旧模式映射，原反向充电编号已用于网络摄像头，不能照搬旧选项。
            case "prefs_key_system_settings_usb_mode_choose":
                return LEGACY_USB;

            // 两套已核实的系统界面与窗口库只有接口存根，缺少无极缩放所需的尺寸、策略及任务实现类。
            case "prefs_key_system_ui_force_freeform_resize":
                return LEGACY_RESIZE;

            // 两版原生桌面没有旧大文件夹预览容器，四代列数和缩放无法调整可点击的预览数量。
            case "prefs_key_home_big_folder_item_max_count":
            // 两版原生桌面缺少旧抽屉分类列表，隐藏搜索栏无法移除全部分页。
            case "prefs_key_home_drawer_all":
            // 两版原生桌面缺少旧抽屉网格条目，无法按条目类型移除编辑行。
            case "prefs_key_home_drawer_editor":
            // 两版原生桌面缺少旧抽屉字母索引，四代标题与搜索设置不处理拼音分组。
            case "prefs_key_home_drawer_pinyin":
            // 两版原生桌面不存在旧抽屉分类容器，底栏材质只作用于底栏。
            case "prefs_key_home_drawer_blur":
            // 旧抽屉父容器负责添加高级材质层，两版原生桌面均缺少该容器。
            case "prefs_key_home_drawer_blur_super":
            // 旧抽屉高级材质层不存在，圆角没有可绘制的目标。
            case "prefs_key_home_drawer_blur_super_radius":
            // 旧抽屉高级材质层不存在，背景颜色没有可填充的目标。
            case "prefs_key_home_drawer_blur_super_bg_color":
            // 模糊程度只在旧抽屉高级材质层读取，两版原生桌面均缺少此层。
            case "prefs_key_drawer_background_blur_degree":
            // 抽屉兼容依赖旧底栏背景的显示回调，原生底栏窗口不读取此项。
            case "prefs_key_home_dock_bg_all_app":
            // 旧底栏最近应用列表已不存在，四代底栏数量设置不控制最近应用图标。
            case "prefs_key_home_dock_disable_recents_icon":
            // 旧底栏隐藏回调已不存在，四代底栏布局和材质设置不会隐藏整栏。
            case "prefs_key_home_dock_hide_dock":
            // 旧上滑手势依赖原底栏控制器，四代手势没有只展示底栏的动作。
            case "prefs_key_home_dock_slide_up_only_show_dock":
            // 旧中等图标圆角计算入口已不存在，四代缩放参数不控制圆角。
            case "prefs_key_home_title_big_icon_corner":
            // 旧文件图标隐藏判断已不存在，四代隐藏应用页不控制该判断。
            case "prefs_key_home_title_disable_hide_file":
            // 旧主题图标隐藏判断仅在二、三代平板加载，已核实的四代直板原生桌面不加载此项。
            case "prefs_key_home_title_disable_hide_theme":
            // 旧默认主题图标判断已不存在，四代标题自定义不改变图标类型。
            case "prefs_key_home_title_fake_non_default_icon":
            // 旧下载动画的设备能力判断已不存在，四代新装标记不控制进度动画。
            case "prefs_key_home_title_download_animation":
            // 旧最近任务背景模糊实现已不存在，四代任务卡片颜色不控制背景模糊。
            case "prefs_key_home_recent_blur":
            // 旧卡片标题底部间距回调已不存在，四代标题横向偏移不改变底部间距。
            case "prefs_key_home_recent_fix_card_title_padding":
            // 旧小窗按钮文字控件已不存在，四代任务标题与小窗背景设置均不控制此按钮。
            case "prefs_key_home_recent_hide_freeform":
            // 旧拖动投送目标已不存在，四代底栏与分享菜单不处理该浮窗。
            case "prefs_key_home_recent_hide_world_circulate":
            // 旧手势切换时控制桌面图层的回调已不存在，四代退出动画只改变任务卡片。
            case "prefs_key_home_recent_show_launch":
            // 旧手势切换时的桌面图层回调已不存在，任务卡片透明度不改变桌面透明度。
            case "prefs_key_home_recent_show_launch_alpha":
            // 旧手势切换时的桌面图层回调已不存在，任务卡片尺寸不改变桌面缩放。
            case "prefs_key_home_recent_show_launch_size":
            // 旧内存计算与重绘入口已不存在，四代内存开关只控制原厂提示的显示。
            case "prefs_key_home_recent_show_real_memory":
            // 旧空列表文字控件已不存在，四代任务标题设置不处理空列表。
            case "prefs_key_home_recent_text":
            // 旧任务固定能力查询已不存在，四代任务卡片策略不控制应用固定。
            case "prefs_key_home_recent_unlock_pin":
            // 直板机的这两版纯原生桌面没有旧多开菜单类。系统能创建第二个任务，当前桌面却未接入独立的多开动作。
            case "prefs_key_home_other_tasks_shortcut_menu":
                return LEGACY_HOME;

            // 两版相机与配套的相机扩展库均缺少旧追焦能力类及工具类，保留其他版本的原有实现。
            case "prefs_key_camera_settings_track_eyes":
                return LEGACY_CAMERA;

            // 已核对的录音机没有旧水印绘制控件，笔记中的同名控件属于另一应用，不能代替录音机。
            case "prefs_key_sound_recorder_disable_ai_watermark":
                return LEGACY_RECORDER;

            // 已验证原厂空白下载任务可以展开链接并保留来源和描述。真实详情页待验，原因是未打开用户下载记录。
            case "prefs_key_downloads_ui_always_show_link":
            // 已验证自建小窗调整位置后冷启动恢复同一边界，切回全屏也能保持。关闭对照待验，原因是系统进程已启用记忆。
            case "prefs_key_system_framework_freeform_sticky":
            // 已验证三个自建小窗同时可见并保持各自尺寸。原厂上限和更多窗口待验，原因是未关闭该设置重启系统进程。
            case "prefs_key_system_framework_freeform_count":
            // 已验证空白桌面测试窗口解除方向限制后可实际转为反向竖屏。同一窗口回切未稳定，真实桌面随传感器转向待验，原因是只控制了空白窗口的系统旋转条件。
            case "prefs_key_home_other_portrait_reverse":
            // 已验证商店详情跳转能生成选择请求并保留目标。真实选择界面待验，原因是未将测试请求交给外部商店。
            case "prefs_key_system_framework_bypass_force_mi_appstore":
            // 已验证商店详情请求可切换到小窗地址并保留参数。实际窗口大小待验，原因是未打开应用商店。
            case "prefs_key_system_framework_market_use_detailmini":
            // 已验证下载请求可切换到选择器且不影响相似动作。真实分享后的选择界面待验，原因是未打开用户下载记录。
            case "prefs_key_system_framework_bypass_force_downloadui":
            // 已验证文件选择请求可保留原入口并按候选项筛选照片组件。真实选取结果待验，原因是只查询了系统声明，未打开用户文件。
            case "prefs_key_system_framework_native_file_picker":
            // 已验证网络助手原厂离线数据标记在独立样本中可关闭并还原。实际加载待验，原因是未切换网络或读取用户流量数据。
            case "prefs_key_security_center_disable_offline_info_manager":
            // 已验证低电弹窗和提示音两项设置的回调可分别覆盖和恢复，近似键不受影响。全局提示音路径及实际提醒待验，原因是测试机满电且未模拟电量。
            case "prefs_key_security_center_remove_low_battery_reminder":
            // 已验证原厂狂暴模式能力判断在独立进程中可切换并恢复。实际游戏效果待验，原因是未更改性能模式或运行游戏。
            case "prefs_key_security_center_game_performance_wild_mode":
            // 已验证营业厅三类推荐列表可清空并还原，普通列表保留。真实营业厅页面和弹窗待验，原因是未访问运营商服务。
            case "prefs_key_contacts_business_hall_ad_block":
            // 已验证通讯录营业厅的离线标记可按预期关闭并恢复。实际页面加载待验，原因是未访问通讯录或切换网络。
            case "prefs_key_contacts_disable_offline_info_manager":
            // 已验证主题素材广告判定可恢复，空白窗口中的字体和铃声推广行可隐藏并复原。在线列表待验，原因是未加载真实推广内容。
            case "prefs_key_various_theme_disable_ads":
            // 已验证遥控器原厂横幅关闭状态在两组独立样本中可切换并恢复。真实横幅待验，原因是未操作用户设备或遥控页面。
            case "prefs_key_remotecontroller_disable_ad":
            // 已验证两种文档选择请求可切回原生地址并恢复。真实选择界面待验，原因是只核对了组件解析，未打开文件。
            case "prefs_key_photopicker_disable_reroute":
            // 已验证底栏八种样式中五种在独立内容层产生像素变化并复原。另三种及解锁同步待验，原因是测试窗口缺少真实桌面父容器。
            case "prefs_key_home_dock_unlock_style":
            // 已验证两处焦点通知判断可对指定样本放行并复原。真实通知显示待验，原因是未向系统发送焦点通知。
            case "prefs_key_system_ui_unlock_all_focus":
            // 已验证通知渠道的可调属性在读写和序列化后可恢复。真实管理页面待验，原因是未修改系统注册的通知渠道。
            case "prefs_key_system_framework_allow_manage_all_notifications":
            // 已验证日历五项订阅相关布尔值可分别写入并恢复，其他键不变。在线订阅待验，原因是只写入了隔离测试存储。
            case "prefs_key_calendar_unlock_subscription":
            // 已验证原厂十分钟自动关闭计时器在测试进程中停止排队并复原。持续互传待验，原因是没有连接第二台设备。
            case "prefs_key_disable_mishare_auto_off":
            // 已验证原厂文件方法可阻止指定日志目录写入并保留同名片段的普通文件。真实下载待验，原因是只使用测试进程的私有目录。
            case "prefs_key_various_fuck_xlDownload":
            // 已验证大小换算包含超过两吉字节的样本。完整信息卡与升级对照待验，原因是没有在原厂安装页面发起应用替换。
            case "prefs_key_miui_package_installer_apk_info":
            // 已验证帧率判断可在不同能力样本间切换和恢复。实际录像待验，原因是未占用摄像头采集视频。
            case "prefs_key_camera_unlock_4k60":
            // 已验证相机原厂解析器在测试样本中可忽略指定限制字段并还原。云端下发及拍摄待验，原因是只解析了本地空白素材。
            case "prefs_key_camera_cloud_watermark":
            // 已验证编辑器原厂解析器在测试样本中可忽略指定限制字段并还原。云端下发及导出待验，原因是未联网或访问用户相册。
            case "prefs_key_mediaeditor_unlock_cloud_custom_photo":
            // 已验证固定投屏事件在空白接收器中可被阻止并还原。挂机后的真实省电状态待验，原因是没有连接投屏设备。
            case "prefs_key_security_center_power_saver":
            // 已验证三种原厂手动入口及内部类在空白对照中保留手动选择。实际自动开启和缩略图待验，原因是未切换含私人内容的预览设置。
            case "prefs_key_security_center_privacy_thumbnail_blur":
            // 已验证原厂空素材可按设置替换机型文字并还原。实际保存和分享待验，原因是未打开用户照片。
            case "prefs_key_mediaeditor_custom_watermark":
            // 已验证一项原厂机型判断可切换并恢复，另一项本就允许。实际生成与应用待验，原因是未联网或更换壁纸。
            case "prefs_key_theme_manager_unlock_ai_wallpaper":
            // 已验证原厂画笔的黑字可变白并还原，白色和红色保持不变。成片水印待验，原因是只绘制了空白画布。
            case "prefs_key_camera_black_leica":
            // 已验证从零至百分之一百的全部一百零一档都能保留原值。实际唤醒效果待验，原因是未使用麦克风或录入语音。
            case "prefs_key_voicetrigger_accuracy_percent":
            // 已验证四参数构造的普通名单能增加本机，排除项与已有条目保持不变。生成服务和旧构造待验，原因是只用了本机空白参数。
            case "prefs_key_mediaeditor_unlock_aigc":
            // 已验证原厂缩略图任务的循环标志可切换并还原。播放控制器和实际循环待验，原因是没有替换当前壁纸。
            case "prefs_key_theme_manager_force_video_wallpaper_loop":
            // 已验证普通水印视图在空白画布上可隐藏并恢复。另一视图及实际导出待验，原因是该视图会读取账号标识。
            case "prefs_key_notes_disable_ai_watermark":
            // 已验证原厂空白控件在模块回调下不再填入勿扰文字和朗读描述，关闭后恢复。已有文字清除、锁屏动画与翻转屏待验，原因是仅在隔离环境执行了绑定回调。
            case "prefs_key_system_ui_lock_screen_not_disturb_mode":
                return PARTIAL;

            // 系统设置已原生提供清脆和坚实两种触感时，无需重复解锁。旧触感页面仍保留入口。
            case "prefs_key_system_settings_novelty_haptic":
                return NATIVE_HAPTIC;

            // 已确认适配失败，隐藏对应入口。
            // 调低返回手势区域后，两侧中上方仍触发返回，触控边界未随高度变化。
            case "prefs_key_home_navigation_back_area_height":
            // 放大返回手势区域后，左右两边的返回触发边界均未随倍率扩大。
            case "prefs_key_home_navigation_back_area_width":
            // 文件夹左右边距随档位变化，但两档绝对坐标均超差，无法按指定边距定位。
            case "prefs_key_home_folder_horizontal_padding":
            // 文件夹占满屏幕宽度仅在重启桌面后生效，原进程收到新值后内容宽度仍不变。
            case "prefs_key_home_folder_width":
            // 划卡时卡片仍缩小且对比度下降，开关前后读数相同。当前桌面缺少划卡动画所需的处理入口。
            case "prefs_key_home_recent_modify_animation":
            // 切换卡片标题栏水平位置后，图标中心到卡片左缘的距离仍为七十一像素，未随档位移动。
            case "prefs_key_task_view_header_horizontal_offset":
            // 分别选择品红和青绿，普通桌面与底栏的标题均未显示指定颜色。
            case "prefs_key_home_title_title_color":
            // 新装图标可显示短标题，但已有图标改成长标题后仍显示旧标题，无法即时刷新。
            case "prefs_key_home_title_title_icontitlecustomization":
            // 关闭自定义应用标题后配置条目已清空，已有图标仍未恢复原始标题。
            case "prefs_key_home_title_title_icontitlecustomization_onoff":
            // 开启自定义文字颜色后，两种测试色在桌面和底栏标题均未检出，开关未产生预期效果。
            case "prefs_key_home_title_title_color_enable":
            // 单独开启迪士尼公主后，相册编辑器未出现独立水印分类。同页另外两项能显示入口，只隐藏本项。
            case "prefs_key_mediaeditor_unlock_princess_some_func":
            // 普通磁贴在冷暖底板上都有轻微色变，但色差与背景响应均未达标，无法确认高级模糊效果。
            case "prefs_key_system_ui_control_center_tile_super_blur":
            // 天气动画从默认依次切换低、中、高再恢复，渲染器五次均使用高档，低档与中档未生效。
            case "prefs_key_weather_device_level":
                return HIDDEN;

            // 仅以下范围通过验证，保留原来的可见性和可用条件。
            // 已验证编辑器能匹配证件照能力查询。未确认图库菜单和成片，原因是仅核对了查询路径，未导入人像。
            case "prefs_key_gallery_enable_id_photo":
            // 已验证编辑器能匹配魔法抠图能力查询。未确认实际抠图效果，原因是尚未在图库中选取测试素材。
            case "prefs_key_gallery_enable_magic_matting":
            // 已验证编辑器能匹配视频剪辑能力查询。未确认剪辑及导出，原因是未使用真实视频完成创作。
            case "prefs_key_gallery_enable_video_editor":
            // 已验证编辑器能匹配视频特效能力查询。未确认特效入口和渲染，原因是尚未在图库中触发真实创作。
            case "prefs_key_gallery_enable_video_post":
            // 已验证锁屏历史数量判断和列表回调的边界处理。未确认实际多存一套，原因是仅使用独立样本，未改动用户锁屏。
            case "prefs_key_aod_unlimited_lockscreen_sets":
            // 已验证手机管家独立样本中推荐行消失并恢复，普通与快捷分组保留。未确认实际侧栏显示，原因是测试未加载用户的推荐列表。
            case "prefs_key_disable_security_center_sidebar_show_suggest":
            // 已验证高级阳光模式的三档选择、普通档回退和自定义滑杆联动。未确认磁贴实际提亮及恢复，原因是仅在独立页面切换样本，未调节屏幕亮度。
            case "prefs_key_system_control_center_sunshine_new_mode_high":
            // 已验证同名浏览器可分别选择，空列表回退为跟随系统。未确认复制后能否打开所选浏览器，原因是只用自建应用检查了链接匹配。
            case "prefs_key_aicr_browser":
            // 已验证开关联动，关闭后再开启或重建页面均保留所选浏览器。未确认复制直达能否按选择跳转，原因是测试使用了隔离列表，未触发实际跳转。
            case "prefs_key_aicr_modify_browser_copy":
            // 已验证允许所有应用使用弹幕通知的开关可以选中并恢复关闭。未确认各应用都能显示弹幕，原因是测试时没有收到真实应用通知。
            case "prefs_key_barrage_any_barrage":
            // 已验证弹幕长度默认标记已改为 36，切换到 12 或 108 后再恢复，标记正确。未确认实际显示长度，原因是没有触发弹幕通知。
            case "prefs_key_barrage_custom_barrage_length":
            // 已验证全局弹幕开关可开启并恢复关闭。未确认在其他应用前台也能显示弹幕，原因是测试仅操作了模块设置，未触发跨应用通知。
            case "prefs_key_barrage_global_enable":
            // 已验证弹幕不可点击选项可开启并恢复关闭。未确认点按弹幕时能否阻止跳转，原因是测试未产生可供点按的真实弹幕。
            case "prefs_key_barrage_not_touchable":
            // 已验证开启后机型和厂商两项可编辑，关闭后均不可用。未确认成片能否显示自定义水印，原因是仅核对了模块设置，未拍摄照片。
            case "prefs_key_camera_custom_watermark":
            // 已验证确认机型文字后，取消再次编辑可保留原值，厂商字段不变。未确认照片水印上的机型文字，原因是未启动相机拍照。
            case "prefs_key_camera_custom_watermark_device":
            // 已验证厂商文字可单独修改，取消再次编辑后保留已确认内容。未确认照片水印上的厂商名称，原因是测试只在设置页进行，未拍照。
            case "prefs_key_camera_custom_watermark_manufacturer":
            // 已验证相机声效菜单在开启、关闭和恢复后均有八个选项及机械说明。未确认徕卡功能由本开关启用，原因是三个阶段菜单相同，且未拍摄。
            case "prefs_key_camera_unlock_leica":
            // 已验证推荐模式入口传递正确选项，模拟列表中的新增和已有应用均设为模式 6。未确认车机上的启动效果，原因是未连接车机运行应用。
            case "prefs_key_carlink_experience_apps":
            // 已验证主开关可控制三个应用选择入口，模拟环境中仅开启时加载三项处理逻辑。未确认实际车联效果，原因是测试未接入车机。
            case "prefs_key_carlink_experience_apps_enable":
            // 已验证模式 4 入口与模拟列表更新正确，和模式 6 同选时优先采用模式 6。未确认车机上应用的实际运行模式，原因是只测试了模拟数据。
            case "prefs_key_carlink_experience_apps_mode_4":
            // 已验证模拟列表中窗口投屏模式优先于两种普通模式，单选时不加入普通列表。未确认实际投屏，原因是测试只核对了选择入口和模拟列表。
            case "prefs_key_carlink_experience_apps_mode_7":
            // 已验证四组模拟地图候选优先选择手机版，缺少手机版时保留车机版。未确认实际车联导航，原因是仅检查了隔离环境中的筛选结果和启动参数。
            case "prefs_key_carlink_prefer_phone_map":
            // 已验证系统可找到处理搜索的应用，模拟接收一次，拒绝时保留原流程。未确认传送门能否打开第三方浏览器，原因是未发出真实搜索请求。
            case "prefs_key_content_extension_browser":
            // 已验证两种打开方式对模拟网页链接的处理符合预期，其他类型不变。未确认传送门的实际跳转，原因是只核对了系统跳转参数，未打开网页。
            case "prefs_key_content_extension_link_open_mode":
            // 已验证用自建空白任务运行正式模块的可见性处理逻辑后，系统普通最近任务列表只在开启时包含被排除的测试页，关闭后恢复隐藏。未确认真实应用能否自动触发该处理以及桌面能否显示对应卡片，原因是测试只在独立应用内按内存开关调用正式处理方法，没有接入其他应用或打开桌面最近任务界面。
            case "prefs_key_system_framework_enhance_recents_visibility":
            // 已验证点击后生成正确的打开方式应用选择请求，模拟勾选可移除测试候选。未确认所选应用在系统菜单中隐藏，原因是未进入选择器或调用真实菜单。
            case "prefs_key_system_framework_clean_open_apps":
            // 已验证主开关控制应用选择入口，隔离测试中可隐藏并恢复自建的打开方式候选。未确认实际菜单变化，原因是测试使用模拟配置，未接入系统菜单。
            case "prefs_key_system_framework_clean_open_menu":
            // 已验证点击后生成文本处理应用选择请求，模拟选择可过滤测试候选。未确认所选应用在文本菜单中隐藏，原因是没有打开选择器和系统文本菜单。
            case "prefs_key_system_framework_clean_process_text_apps":
            // 已验证开关联动和模拟文本处理列表的过滤与恢复。未确认选中文字后的实际菜单变化，原因是仅在隔离环境中查询了自建应用。
            case "prefs_key_system_framework_clean_process_text_menu":
            // 已验证点击后生成分享应用选择请求，模拟勾选可过滤单项和多项分享候选。未确认所选应用在分享面板中隐藏，原因是未打开选择器或实际分享。
            case "prefs_key_system_framework_clean_share_apps":
            // 已验证开启后可操作分享应用选项，模拟单项与多项分享时可隐藏并恢复测试应用。未确认实际分享面板变化，原因是使用了隔离列表。
            case "prefs_key_system_framework_clean_share_menu":
            // 已验证本机正式模块的音量判断逻辑，在独立样本中可将普通媒体首次按键从暂缓调整改为立即调整，静音、铃声及缺少控制器的分支保持原值。未确认真实音量键首次按下时能否调节音量，原因是本次没有向系统音频服务发送按键或音量调整请求。
            case "prefs_key_system_framework_volume_first_press":
            // 已验证正式模块在默认十五档时保留原结果，在十六、二十三和二十九档时返回指定值，并保持媒体默认音量参数不变。未确认系统媒体音量上限是否随之改变，原因是本次仅在独立样本内运行处理逻辑，未改变真实音量或系统属性。
            case "prefs_key_system_framework_volume_media_steps":
            // 已验证正式模块读取独立内存开关后，按该值分派的媒体阶数处理仅在开启时返回自定义档位。未确认开关在系统音频服务启动时能否生效，原因是独立样本没有重启或接入系统音频服务。
            case "prefs_key_system_framework_volume_media_steps_enable":
            // 已验证开启后显示水印长度选项，关闭后隐藏并禁用。未确认相册能否添加更长水印，原因是未在图片上输入或应用水印。
            case "prefs_key_gallery_enable_un_privacy_watermark":
            // 已验证水印长度可显示 0 和 50，恢复为 14 后显示默认标记。未确认相册实际允许的字数，原因是未在图片上添加水印。
            case "prefs_key_gallery_enable_un_privacy_watermark_value":
            // 已验证打开应用的速度变化。未确认收回速度和桌面图标启动路径，原因是仅测了自建全屏图案，退出阶段缺少可靠的对照。
            case "prefs_key_home_animation_open_rate":
            // 已验证打开应用的速度变化。未确认收回速度和桌面图标启动路径，原因是仅测了自建全屏图案，退出阶段缺少可靠的对照。
            case "prefs_key_home_animation_open_rate_enable":
            // 已验证普通与玻璃样式的边界变化和自定义双色响应。未确认三种样式均完整生效，原因是玻璃样式右侧截线未达标。
            case "prefs_key_home_dock_add_blur":
            // 已验证可选择颜色且底栏出现双色变化。未确认精确还原所选颜色，原因是红色轮廓不完整，绿色取样也未达到严格色差标准。
            case "prefs_key_home_dock_bg_color":
            // 已验证开关可切换，配置标记随之改变并恢复。未确认抽屉搜索框实际隐藏，原因是测试桌面没有切换到抽屉模式。
            case "prefs_key_home_drawer_hide_search":
            // 已验证开关和配置同步变化并能恢复。未确认文件夹会自动关闭，原因是测试未从文件夹内启动应用。
            case "prefs_key_home_folder_auto_close":
            // 已验证开启时出现十个手势设置入口，关闭后隐藏。未确认配置保存和手势实际执行，原因是只检查了配置入口，未触发桌面手势。
            case "prefs_key_home_gesture_enable":
            // 已验证开启后多行间距增加，调整档位也有响应。未确认整个文件夹的精确间距，原因是补测缺少完整窗口坐标。
            case "prefs_key_home_folder_vertical_spacing":
            // 已验证开启后多行间距增加，调整档位也有响应。未确认整个文件夹的精确间距，原因是补测缺少完整窗口坐标。
            case "prefs_key_home_folder_vertical_spacing_enable":
            // 已验证底栏下边距与其余四项同时开启时，取消拖动和松手后的最终归位正常。未确认单项各档，原因是只测了组合，松手瞬间也未达标。
            case "prefs_key_home_layout_hotseats_margin_bottom":
            // 已验证底栏下边距与其余四项同时开启时，取消拖动和松手后的最终归位正常。未确认单项各档，原因是只测了组合，松手瞬间也未达标。
            case "prefs_key_home_layout_hotseats_margin_bottom_enable":
            // 已验证底栏左右边距与其余四项同时开启时，取消拖动和松手后的最终归位正常。未确认单项各档，原因是只测了组合，松手瞬间也未达标。
            case "prefs_key_home_layout_hotseats_margin_horizontal":
            // 已验证底栏左右边距与其余四项同时开启时，取消拖动和松手后的最终归位正常。未确认单项各档，原因是只测了组合，松手瞬间也未达标。
            case "prefs_key_home_layout_hotseats_margin_horizontal_enable":
            // 已验证开关可关闭再开启，行列控件的可用状态和布局标志同步变化。未确认桌面实际能否按自定义行列重新排列，原因是本次保留原有桌面布局，未向桌面应用配置。
            case "prefs_key_home_layout_unlock_grids_new":
            // 已验证桌面下边距与其余四项同时开启时，取消拖动和松手后的最终归位正常。未确认单项各档，原因是只测了组合，松手瞬间也未达标。
            case "prefs_key_home_layout_workspace_padding_bottom":
            // 已验证桌面下边距与其余四项同时开启时，取消拖动和松手后的最终归位正常。未确认单项各档，原因是只测了组合，松手瞬间也未达标。
            case "prefs_key_home_layout_workspace_padding_bottom_enable":
            // 已验证桌面左右边距与其余四项同时开启时，取消拖动和松手后的最终归位正常。未确认单项各档，原因是只测了组合，松手瞬间也未达标。
            case "prefs_key_home_layout_workspace_padding_horizontal":
            // 已验证桌面左右边距与其余四项同时开启时，取消拖动和松手后的最终归位正常。未确认单项各档，原因是只测了组合，松手瞬间也未达标。
            case "prefs_key_home_layout_workspace_padding_horizontal_enable":
            // 已验证桌面上边距与其余四项同时开启时，取消拖动和松手后的最终归位正常。未确认单项各档，原因是只测了组合，松手瞬间也未达标。
            case "prefs_key_home_layout_workspace_padding_top":
            // 已验证桌面上边距与其余四项同时开启时，取消拖动和松手后的最终归位正常。未确认单项各档，原因是只测了组合，松手瞬间也未达标。
            case "prefs_key_home_layout_workspace_padding_top_enable":
            // 已验证指示器三档切换和还原时配置值正确。未确认桌面圆点的实际显示，原因是只检查了设置页，没有滑动桌面翻页。
            case "prefs_key_home_other_seek_points":
            // 已验证冷启动后桌面和底栏图标缩放及关闭复原。当前进程内调小未生效，原因是从百分之一百零三调回九十九后仍保持原宽，重启桌面才更新。
            case "prefs_key_home_layout_icon_scale":
            // 已验证冷启动后桌面和底栏图标缩放及关闭复原。当前进程内调小未生效，原因是从百分之一百零三调回九十九后仍保持原宽，重启桌面才更新。
            case "prefs_key_home_layout_icon_scale_enable":
            // 已验证兼容时桌面和天气页均隐藏告警。未确认不兼容时能否正确提示，原因是本机未触发不兼容分支。
            case "prefs_key_home_is_rust_no_support":
            // 已验证开关可关闭再开启，偏好快照同步改变。未确认系统是否停止提前启动应用，原因是本次仅在设置页隔离验证，未将配置交给系统框架。
            case "prefs_key_home_other_disable_prestart":
            // 已验证普通底栏强制浅色和深色会改变亮度并能还原。未确认其他区域和跟随系统切换，原因是仅采集了底栏两侧颜色。
            case "prefs_key_home_other_home_mode":
            // 已验证一次可显示六个快捷项且顺序正确。重复开启后不能稳定显示六项，原因是相同配置再次仅显示前四项，差异来源待查。
            case "prefs_key_home_other_shortcut_remove_restrictions":
            // 已验证开关可关闭再开启，布局数据中的举报显示标志随之变化。未确认卸载提示中举报入口是否隐藏，原因是本次未发起卸载操作。
            case "prefs_key_home_title_hide_report_text":
            // 已验证开关和配置标记同步变化并可还原。未确认负一屏实际接收组件，原因是只检查了设置页面，未进行跨屏拖放。
            case "prefs_key_home_widget_allow_moved_to_minus_one_screen":
            // 已验证预设切换和时长变化，短预览只提交一次。未确认实际振感和厂商自定义振动，原因是系统计数不能区分单次预览。
            case "home_recent_haptic_effects":
            // 已验证开关联动振动强度控件，关闭卡片的振动配置独立变化，并可生成标准短振动波形。未确认划掉卡片时能否实际振动，原因是本次未关闭真实任务，也未向振动器发送播放请求。
            case "prefs_key_home_recent_card_close_haptic":
            // 已验证默认显示及隐藏清理按钮。未确认禁用与隐藏行为能否区分，原因是禁用时也看不到按钮，且未执行实际清理。
            case "prefs_key_home_recent_clear_action_os4":
            // 已验证小圆角档四角同步变小。未确认大圆角档全部生效，原因是该档有一角变化明显偏小，检测框高度也发生变化。
            case "prefs_key_task_view_corners":
            // 已验证调整时图标距卡片顶部稳定在七十二像素。未确认标题文字间距变化，原因是未测得名称文字的基线，图标位置不能代替文字位置。
            case "prefs_key_task_view_header_height":
            // 已验证横屏卡片缩放值能单独调节并恢复，竖屏参数不变。未确认横屏的实际卡片尺寸，原因是只检查了设置控件和配置值。
            case "prefs_key_task_view_horizontal2":
            // 已验证抽屉字号可单独调小、调大并还原。未确认抽屉标题实际字号，原因是只核对了设置页滑杆和配置值。
            case "prefs_key_home_drawer_title_font_size":
            // 已验证中号文件夹横向比例可独立设为百分之八十三，不覆盖另一方向。未确认实际图像缩放，原因是隔离测试没有将参数发布给桌面。
            case "prefs_key_home_layout_medium_folder_horizontal_scale":
            // 已验证横向开关能独立控制对应滑杆，并能与另一方向同时启用。未确认中号文件夹的实际缩放，原因是测试只在设置页进行。
            case "prefs_key_home_layout_medium_folder_horizontal_scale_enable":
            // 已验证中号文件夹纵向比例可独立设为百分之一百二十七，不覆盖另一方向。未确认实际图像缩放，原因是隔离测试没有将参数发布给桌面。
            case "prefs_key_home_layout_medium_folder_vertical_scale":
            // 已验证纵向开关能独立控制对应滑杆，并能与另一方向同时启用。未确认中号文件夹的实际缩放，原因是测试只在设置页进行。
            case "prefs_key_home_layout_medium_folder_vertical_scale_enable":
            // 已验证四组配置冷启动后组件宽度符合预期，关闭后能恢复。未确认其他组件及进程内即时缩放，原因是仅测了样本组件的冷启动组合。
            case "prefs_key_home_layout_widget_scale":
            // 已验证四组配置冷启动后组件宽度符合预期，关闭后能恢复。未确认其他组件及进程内即时缩放，原因是仅测了样本组件的冷启动组合。
            case "prefs_key_home_layout_widget_scale_enable":
            // 已验证模拟提示中仅目标类型随开关改变样式。未确认系统剪贴板提示能否应用该样式，原因是本机组件中未找到原规则类，未触发真实提示。
            case "prefs_key_lbe_paste_toast_custom":
            // 已验证模拟提示中的关闭按钮文字改动后，文字宽度和笔画随之变化。未确认系统按钮显示，原因是本机组件未匹配原规则，仅做了离屏绘制。
            case "prefs_key_lbe_paste_toast_custom_close_button_text_custom":
            // 已验证模拟提示随不透明度改变明暗，恢复后与初始值一致。未确认系统提示的透明度，原因是本机组件未匹配原规则，仅测了模拟画面。
            case "prefs_key_lbe_paste_toast_custom_toast_opacity":
            // 已验证相册编辑器中的徕卡标签随子项变化，关闭总开关后恢复原生入口。未确认全部定制画框效果，原因是仅检查了标签栏，未应用画框。
            case "prefs_key_mediaeditor_unlock_custom_photo_frames_v2":
            // 已验证刷新率页面在关闭时收到两档，开启后收到五档，恢复后仍为五档。未确认菜单显示与实际刷新率，原因是智能模式隐藏了自定义列表。
            case "prefs_key_mi_settings_show_fps":
            // 已验证独立样本中互传网页可交给默认浏览器。未确认真实接收效果，原因是未进行设备互传。
            case "prefs_key_mishare_use_default_browser":
            // 已验证初始化和启动回调能关闭模拟的精简模式标记。未确认负一屏实际布局，原因是未启动负一屏。
            case "prefs_key_personal_assistant_disable_lite_version":
            // 已验证负一屏六个合成样本中两次超限判断均被取消。未确认能否实际添加，原因是未改动小部件列表。
            case "prefs_key_personal_assistant_unlock_widget_count_limit":
            // 已验证独立控件可以按昼夜切换三组混色参数。未确认实际模糊效果，原因是未在负一屏绘制小部件。
            case "prefs_key_personal_assistant_widget_widget_blur_opt":
            // 已验证点击作者入口会生成一次指向正确作者主页的请求。未确认网页能否正常打开，原因是测试在请求交给浏览器前停止。
            case "prefs_key_about_author":
            // 已验证点击贡献者入口能启动模块内的子页面。未确认名单与个人链接能否显示，原因是测试在列表加载阶段未取得完成结果。
            case "prefs_key_about_contributer":
            // 已验证调试入口能打开子页，程序切换主开关后，三个版本选项同步隐藏或恢复。未确认手动开启时的确认流程，原因是测试未触发确认对话框。
            case "prefs_key_development_debug_mode":
            // 已验证调试页切换相机版本后可读回对应数值，恢复后与原值一致。未确认相机是否按所选版本运行，原因是测试未启动相机。
            case "prefs_key_debug_mode_camera":
            // 已验证预设与自定义选项切换正常，重新选择自定义后可读回原版本号。未确认桌面按该版本运行，原因是只检查了调试页和配置读数。
            case "prefs_key_debug_mode_home":
            // 已验证编辑时会拒绝超出范围的版本号并保留有效值。未确认键盘输入和桌面加载效果，原因是只调用了编辑处理逻辑并读回设置，未重启桌面。
            case "prefs_key_debug_mode_home_edit":
            // 已验证调试页切换手机管家版本预设并恢复后，读回的版本均与选择相符。未确认对应功能是否生效，原因是未启动手机管家验证。
            case "prefs_key_debug_mode_security":
            // 已验证输入没有匹配项的软件名时操作被拒绝，未结束进程。未确认输入有效名称后能否结束指定应用，原因是未用真实应用作测试。
            case "prefs_key_development_kill_app_name":
            // 已验证输入没有匹配项的包名时操作被拒绝，不会结束其他进程。未确认能否按包名结束指定进程，原因是仅测试了无匹配的情况。
            case "prefs_key_development_kill_package":
            // 已验证切换开关时，主页显示逻辑依次返回显示、隐藏和重新显示。未确认帮助在主页上的实际位置和可见性，原因是没有打开含应用列表的主页。
            case "prefs_key_help_cant_see_apps_switch":
            // 已验证模拟框架版本过低时，帮助页只显示不兼容提示。未确认能否识别真实的不兼容框架，原因是测试没有更换框架，仅模拟了显示状态。
            case "prefs_key_layout_framework_incompatible":
            // 已验证模拟等待框架信息时，帮助页只显示等待提示。未确认启动时能否自动识别真实等待状态，原因是仅测试了模拟输入下的页面显示。
            case "prefs_key_layout_framework_pending":
            // 已验证模拟框架信息读取出错时，帮助页只显示对应的错误提示。未确认真实故障能否触发提示，原因是测试直接提供了模拟状态。
            case "prefs_key_layout_framework_service_error":
            // 已验证模拟完全适配状态时，页面单独显示相应说明并保留本机版本。未确认系统已完全适配，原因是只测试了提示卡片，未逐项验证系统功能。
            case "prefs_key_textview_full_support_version":
            // 已验证模拟未适配状态时，页面单独显示相应说明，版本信息保持不变。未确认系统能否自动判定未适配，原因是只模拟了状态，未更换系统。
            case "prefs_key_textview_not_support_version":
            // 已验证导出时发出创建文档请求，临时报告的标题和正文长度符合预期。未确认能否保存到指定目录，原因是未通过系统文件选择器选取路径。
            case "diagnostics_export":
            // 已验证备份入口只发出一次创建配置文档的请求，取消后返回原页面。未确认备份文件能否写入，原因是测试未打开文件选择器或选择保存位置。
            case "prefs_key_back":
            // 已验证点击重置会弹出确认框，取消后确认框关闭。未确认配置能否恢复为默认值，原因是测试止于取消步骤，未执行重置。
            case "prefs_key_reset":
            // 已验证恢复入口只发出一次打开配置文档的请求，取消后返回原页面。未确认配置能否成功导入，原因是测试未选择文件或执行恢复。
            case "prefs_key_rest":
            // 已验证语言列表显示英文和简体中文，关闭后保留原选项。未确认整个应用切换后的实际语言，原因是应用跟随系统，且未能核对独立语言配置的原值，未执行切换。
            case "prefs_key_settings_app_language":
            // 已验证切换开关后导航栏样式随配置变化，恢复后贴边显示三个标签。未确认主页实际底栏效果，原因是测试在独立页面中加载了导航组件。
            case "prefs_key_settings_float_nav":
            // 已验证选择框及进程列表可见，正常重启后手机管家和系统界面均加载新版。未确认手动批量重载，原因是此前覆盖安装时两进程热重载均失败，正常重启不能证明热重载有效。
            case "prefs_key_settings_hot_reload":
            // 已验证点击后仅发出一次打开作用域选择页的请求。未确认选项显示和保存结果，原因是请求在启动选择页前取消，未改动作用域。
            case "prefs_key_settings_scope":
            // 已验证模块设置页能显示普通和额外作用域两项，原开关状态保持。未确认同步是否生效，原因是只查看了页面，没有更改同步配置或实际范围。
            case "prefs_key_settings_scope_sync":
            // 已验证演示应用的安全模式可单独开启并恢复关闭，其他四项保持不变。未确认该应用是否停止加载模块，原因是只核对了配置，未重启应用。
            case "prefs_key_demo_safe_mode_enable":
            // 已验证系统桌面的安全模式可独立开启并恢复关闭，其他四项未被选中。未确认桌面是否停止加载模块，原因是未重启桌面进程。
            case "prefs_key_home_safe_mode_enable":
            // 已验证安全服务对应的手机管家开关可单独开启和关闭，其他四项不受影响。未确认手机管家是否停止加载模块，原因是本次未重启相关进程。
            case "prefs_key_security_center_safe_mode_enable":
            // 已验证系统设置的安全模式开关可独立切换并复原，其他四项保持不变。未确认设置应用是否停止加载模块，原因是没有重启该应用。
            case "prefs_key_system_settings_safe_mode_enable":
            // 已验证系统界面的安全模式可独立开启和关闭，其他四项不受影响。未确认系统界面是否停止加载模块，原因是测试未重启该进程。
            case "prefs_key_system_ui_safe_mode_enable":
            // 已验证独立样本中搜索网页指向默认浏览器，异常时保留原流程。未确认实际搜索结果，原因是请求未发出。
            case "prefs_key_quicksearchbox_use_default_browser":
            // 已验证扫一扫在开关切换前后都显示“扫名片”。未确认本选项能新增入口或改善识别，原因是本机关闭时已有入口，测试未扫描名片。
            case "prefs_key_scanner_card":
            // 已验证扫一扫在开关切换及恢复后都显示“转文档”。未确认该入口由开关提供，原因是关闭后仍可见，测试也未执行文档转换。
            case "prefs_key_scanner_document":
            // 已验证“转文档”菜单中有提取表格入口。未确认开关能新增该功能或成功转换表格，原因是关闭时已有入口，测试未选择文件进行转换。
            case "prefs_key_scanner_excel":
            // 已验证扫一扫在关闭和开启时都显示“识文字”。未确认开关对文字识别的实际影响，原因是本机原有入口始终可见，测试未识别图片。
            case "prefs_key_scanner_ocr":
            // 已验证“转文档”菜单中有提取演示文稿的入口。未确认开关能新增该功能或完成提取，原因是关闭时也有入口，未执行文件转换。
            case "prefs_key_scanner_ppt":
            // 已验证扫一扫在开关切换前后均显示“翻译”。未确认本开关对翻译功能的实际影响，原因是关闭时已有入口，测试未提交翻译内容。
            case "prefs_key_scanner_translation":
            // 已验证独立回调能将录屏改到影片目录，查询可同时识别新旧目录并排除未完成的录像。未确认系统录屏实际文件和相册入口，原因是仅使用内存数据库，没有录制屏幕。
            case "prefs_key_screenrecorder_save_to_movies":
            // 已验证隔离测试可选中四种已知机型，七组无效输入均保留原结果。未确认实际截屏的外壳样式，原因是仅测试了机型选择，未加载外壳绘图。
            case "prefs_key_screenshot_device_customize":
            // 已验证模拟编辑器会取消删除原图的指令，关闭选项后恢复。未确认编辑后是否保留两个文件，原因是只检查了保存参数，未实际截屏和写入文件。
            case "prefs_key_screenshot_save_mode_keep_both":
            // 已验证模拟保存路径可从相机目录改到图片目录并恢复。未确认截屏文件最终保存位置，原因是只在内存中检查路径，未执行文件写入。
            case "prefs_key_screenshot_save_to_pictures":
            // 已验证模拟图片能裁到 384 个像素，撤回后裁切面积恢复为 10000 个像素。未确认手动拖动能裁到多小，原因是只使用了内存图片，未启动截屏编辑器。
            case "prefs_key_screenshot_unlock_minimum_crop_limit":
            // 已验证模拟界面中的智能打码选项可由不可用改为可用并恢复。未确认系统菜单或实际打码效果，原因是只模拟了功能状态，未在截屏编辑器中操作。
            case "prefs_key_screenshot_unlock_privacy_marking":
            // 已验证自然放电时排行五行都有毫安时和百分比，屏幕行保留三段信息。未确认处理器用时，原因是三帧均未检出该字段，无法确认原始用时是否可用。
            case "prefs_key_security_center_unlock_screen_time":
            // 已验证手机管家旧管理页由八行增至十二行，新增应用可选且默认未勾选。未确认系统实际显示气泡，原因是新版系统入口不同，未触发气泡通知。
            case "prefs_key_security_center_remove_conversation_bubble_settings_restriction":
            // 已验证在普通模式下，背景自定义开关能同时控制三项设置。未确认侧边栏实际背景，原因是仅操作了模块页面，配置未传给手机管家。
            case "prefs_key_se_enable":
            // 已验证选择高级材质后颜色仍可调，模糊半径暂不可调，切回普通模式后原值保留。未确认材质外观，原因是测试未向手机管家应用配置。
            case "prefs_key_security_center_blur_model_super":
            // 已验证设置页的模糊滑块可调到两端并恢复原进度。未确认侧边栏背景是否随之改变，原因是只测试了滑块，未向手机管家应用配置。
            case "prefs_key_security_center_blurradius":
            // 已验证设置页的叠加层色块可从红色变为绿色并恢复。未确认侧边栏的实际叠加颜色，原因是仅检查了预览色块，未向手机管家应用配置。
            case "prefs_key_security_center_color":
            // 已验证关闭杜比弹窗选项可独立切换并恢复。未确认播放时能否免去弹窗，原因是只测了设置页，未播放视频。
            case "prefs_key_security_center_dolby_open":
            // 已验证模块设置中隐藏侧边栏的开关控制侧滑选项的显示，关闭后仍保留子项选择。未确认侧边栏能否真正隐藏，原因是测试使用临时配置，未操作系统侧栏。
            case "prefs_key_security_center_hide_sidebar":
            // 已验证背景开关控制图标反色选项，关闭再开启时保留选择。未确认图标实际颜色，原因是未打开系统侧边栏。
            case "prefs_key_security_center_invert_color":
            // 已验证在模块页关闭主开关会隐藏此项，再次开启可继续使用上次选择。未确认隐藏后能否通过侧滑展开，原因是仅在临时配置中测试了设置联动。
            case "prefs_key_security_center_leave_open":
            // 已验证移除游戏提示选项能开启、重建后保持并关闭。未确认实际游戏提示是否隐藏，原因是未启动游戏模式。
            case "prefs_key_security_center_remove_game_toast":
            // 已验证听歌识曲主开关能控制方式和目标两项，重建页面后保留选择。未确认实际跳转，原因是测试没有启动识曲。
            case "prefs_key_security_center_sidebar_bgm_enable":
            // 已验证两种拦截方式可切换和恢复，重建后仍为所选项。未确认实际分发路径，原因是只测试了模块设置页。
            case "prefs_key_security_center_sidebar_bgm_hook_route":
            // 已验证目标可改为本应用组件，重建后保留且能恢复。未确认识曲能否跳转，原因是只核实了目标存在，未启动它。
            case "prefs_key_security_center_sidebar_bgm_target_activity":
            // 已验证开关可同时启用三项提示线颜色设置，关闭后恢复。未确认系统侧边栏能否显示自定义提示线，原因是本机手势模式下未出现可见提示线。
            case "prefs_key_security_center_sidebar_line_color":
            // 已验证深色背景的提示线色块可修改并恢复。未确认深色页面的实际线条颜色，原因是本机采用手势模式，深色测试页没有显示提示线。
            case "prefs_key_security_center_sidebar_line_color_dark":
            // 已验证默认提示线的预览颜色可修改并恢复。未确认系统侧边栏采用的默认颜色，原因是本机手势模式下测试页未显示可见提示线。
            case "prefs_key_security_center_sidebar_line_color_default":
            // 已验证浅色背景的提示线色块可修改并恢复。未确认浅色页面上的实际线条颜色，原因是本机采用手势模式，两次浅色测试均未显示提示线。
            case "prefs_key_security_center_sidebar_line_color_light":
            // 已验证模块中的轮廓增强可独立切换，重建页面后选择保持。未确认工具箱入口及影像轮廓变化，原因是仅使用临时配置，未打开视频工具箱。
            case "prefs_key_security_center_unlock_enhance_contours":
            // 已验证模块中的动态画面补偿开关可独立切换，重建后状态保持。未确认补偿入口和视频流畅度，原因是只测了设置页，未在视频工具箱中播放视频。
            case "prefs_key_security_center_unlock_memc":
            // 已验证新版视频工具箱开关可切换，页面重建后状态保留。未确认工具箱实际样式，原因是只在模块内使用临时配置。
            case "prefs_key_security_center_unlock_new_vb":
            // 已验证模块中的极清播放开关可与其他画质选项分别设置，重建页面后保持。未确认工具箱入口和实际清晰度，原因是测试未打开手机管家视频工具箱。
            case "prefs_key_security_center_unlock_s_resolution":
            // 已验证模拟设置列表可新增录音场景一行，关闭后恢复，其他无关选项不变。未确认录音机实际入口与录音效果，原因是仅做了离屏显示测试。
            case "prefs_key_sound_recorder_unlock_recording_scene":
            // 已验证系统设置首页三屏内十五个指定标题的显示和可点击状态。未确认已切换为国际版布局，原因是单独开启后结果相同，缺少国际版专属项目对照。
            case "prefs_key_system_settings_international_build":
            // 已验证模拟路由入口的两个网页可交给默认浏览器。未确认实际打开效果，原因是测试未读取网关或访问路由器。
            case "prefs_key_system_settings_router_use_default_browser":
            // 已验证在手机设置页打开自定义行列数后，六个行列选项都能调整并分别保留。未确认控制中心实际排版，原因是本机使用新版面板，未显示旧面板。
            case "prefs_key_system_control_center_old_enable":
            // 已验证在隔离设置页调整竖屏展开列数后，其余五项不变，重开页面仍保留该值。未确认竖屏磁贴实际列数，原因是本机没有显示旧版面板。
            case "prefs_key_system_control_center_old_qs_columns":
            // 已验证横屏展开列数能单独调整，页面重建后仍保留，其他五项不变。未确认横屏面板实际列数，原因是本机使用新版面板，未呈现旧版布局。
            case "prefs_key_system_control_center_old_qs_columns_horizontal":
            // 已验证竖屏折叠列数在松手时只提交一次，电脑模拟同一拖动轨迹时得到正确的七列。未确认系统实际排成七列，原因是测试隔离了写入且本机未显示旧面板。
            case "prefs_key_system_control_center_old_qs_grid_columns":
            // 已验证横屏折叠列数在隔离设置页可单独调整并保留，不影响其余五项。未确认横屏折叠后的实际排列，原因是本机未显示旧版控制中心。
            case "prefs_key_system_control_center_old_qs_grid_columns_horizontal":
            // 已验证竖屏行数可在隔离设置页独立调整，重开仍保留，五项关联值不变。未确认磁贴在竖屏下的实际行数，原因是本机显示新版面板。
            case "prefs_key_system_control_center_old_qs_rows":
            // 已验证横屏行数可独立调整，重建设置页后数值保留，其他五项未变。未确认横屏磁贴是否按设定分行，原因是本机未显示旧版控制中心。
            case "prefs_key_system_control_center_old_qs_rows_horizontal":
            // 已验证手机设置页可开启自动隐藏，重建页面后保持勾选并能关闭。未确认展开通知能否自动收起，原因是自建静音通知连续五次观察均未置顶。
            case "prefs_key_system_ui_control_center_auto_clean_expand_notification":
            // 已验证隐藏网络监控提示的开关可切换，重建设置页后仍保留选择并能还原。未确认提示是否从系统界面消失，原因是没有对实际提示做开关前后对照。
            case "prefs_key_system_ui_control_center_disable_device_managed":
            // 已验证开启自动隐藏后可按一步一格调整显示时长，范围为20至100，重建后保留65。未确认通知实际停留时间，原因是自建通知未置顶，无法计时。
            case "prefs_key_system_ui_control_center_expand_notification_show_time":
            // 已验证在手机实际亮屏、息屏和再次亮屏时，静音判断对四组模拟输入均符合预期。未确认通知声音或振动被抑制，原因是静音样本未产生可辨别的振动记录。
            case "prefs_key_system_ui_control_center_mute_visible_notice":
            // 已验证禁用透明模式的开关可开启、重建后保留并关闭。未确认通知背景是否变为不透明，原因是只在隔离设置页操作，未对照真实通知的背景。
            case "prefs_key_system_ui_control_center_notification_disable_transparent":
            // 已验证焦点通知背景混色开关可切换，重建页面后保留状态，并能控制增强选项。未确认背景颜色是否改善，原因是未实际展示焦点通知进行颜色对照。
            case "prefs_key_system_ui_control_center_opt_notification_element_background_color":
            // 已验证先开启背景混色优化才能使用增强选项，关闭前者后增强项恢复不可用。未确认增强前后的颜色差异，原因是只验证了设置页联动，未展示焦点通知。
            case "prefs_key_system_ui_control_center_opt_notification_element_background_color_advanced":
            // 已验证通知设置重定向开关能切换并保留，自建通知也连续五次可见。未确认实际跳转页面，原因是无法唯一识别自建通知标题，未执行点击。
            case "prefs_key_system_ui_control_center_redirect_notice":
            // 已验证天气开关可切换，重建后保持选中，关闭后能恢复原状态。未确认控制中心能否显示真实天气，原因是只检查了设置页，未获取天气数据。
            case "prefs_key_system_ui_control_center_show_weather":
            // 已验证打开天气显示后地区选项才可操作，关闭天气后该选项恢复不可用。未确认控制中心实际显示的地区，原因是只验证了选项联动，未加载天气数据。
            case "prefs_key_system_ui_control_center_show_weather_city":
            // 已验证强制背景模糊开关能在手机设置页开启，重建后保持选择并可关闭。未确认系统界面的背景模糊程度，原因是未在同一底图下比较实际效果。
            case "prefs_key_system_ui_control_center_statusbar_blur":
            // 已验证勿扰修复开关能保留，手机亮屏和息屏时四组模拟输入的静音判断符合预期。未确认真实勿扰模式下能否抑制提示，原因是未切换勿扰状态或实测通知声振。
            case "prefs_key_system_ui_control_center_zen_fix":
            // 已验证焦点通知列表可选中两个测试应用，逐个取消并恢复原先未设置的状态，界面和两端存储一致。未确认列表能否改变焦点显示，原因是未对照应用的实际通知。
            case "prefs_key_system_ui_focus_notification_list":
            // 已验证头部渐变模糊开关能切换，重建手机设置页后仍保留，随后可以关闭。未确认通知栏和控制中心头部是否出现渐变，原因是没有比较两处实际画面。
            case "prefs_key_system_ui_shade_header_gradient_blur":
            // 已验证自建卡片能响应动作，主包规则能让模拟受限来源的图标和动作在独立窗口恢复。未确认真实受限播放器的变化，原因是系统原本就允许自建来源。
            case "prefs_key_system_ui_control_center_media_control_unlock_custom_actions":
            // 已验证模块在独立窗口同步两条滑杆，并在拖动中或初始化后保留位置。未确认手电筒真实亮度变化和磁贴联动，原因是测试只使用模拟控制器，未开灯或写入系统亮度。
            case "prefs_key_security_flash_light_switch":
            // 已验证开启后亮度条左侧图标变得可点击，关闭后恢复，右侧始终不可点击。未确认点击后自动亮度和角标的变化，原因是只检查了点击状态，未触发亮度切换。
            case "prefs_key_system_ui_control_center_brightness_icon_toggle_auto":
            // 已验证三个蓝白磁贴均变为目标色，九个暗底磁贴保持原色。未确认整页着色一致，原因是其余四格中有一格混色，另一格外环匹配率为72%，低于75%的要求。
            case "prefs_key_system_ui_control_center_qs_open_color":
            // 已验证开关与材质、半径子项能一起启停，重建后选择保留。未确认锁屏按钮背景能否变模糊，原因是只改变了设置页里的临时副本。
            case "prefs_key_system_ui_lock_screen_blur_button":
            // 已验证两个上级开关均开启后，正式颜色控件能保存红色、重建后读回并还原白色。未确认真实按钮颜色和选色弹窗，原因是仅调用了隔离控件的设色方法。
            case "prefs_key_system_ui_lock_screen_blur_button_bg_color":
            // 已验证按钮模糊开启后，半径滑块可由40改为56，重建后保留并还原。未确认锁屏半径的视觉变化，原因是只用内存配置验证了滑块。
            case "prefs_key_system_ui_lock_screen_blur_button_radius":
            // 已验证打开按钮模糊后能切换高级材质，并控制背景颜色项。未确认锁屏按钮能否绘制高级材质，原因是没有修改真实配置和锁屏界面。
            case "prefs_key_system_ui_lock_screen_hyper_blur_button":
            // 已验证动画开关能同时控制亮屏、息屏两个滑块，并在重建后保留设置。未确认实际壁纸联动动画，原因是只测试设置页，没有触发亮灭屏。
            case "prefs_key_system_ui_lock_screen_linkage_anim":
            // 已验证动画开关开启后，息屏滑块从200改至264毫秒，重建后独立保留并还原。未确认实际息屏速度，原因是没有切换屏幕状态。
            case "prefs_key_system_ui_lock_screen_linkage_anim_off":
            // 已验证动画开关开启后，亮屏滑块从300改至414毫秒，重建后独立保留并还原。未确认实际亮屏速度，原因是没有切换屏幕状态。
            case "prefs_key_system_ui_lock_screen_linkage_anim_on":
            // 已验证真实充电时锁屏详情连续显示八十五帧，七十五帧全部电气字段与近期样本吻合。未确认关闭后的显示和十帧偏差，原因是沿用原有开关且页面与系统采样时点不同。
            case "prefs_key_system_ui_lock_screen_show_charging_cv":
            // 已验证真实充电时默认三秒间隔，三次变化间隔均在三秒左右。未确认其他间隔，原因是本轮只观察默认配置。
            case "prefs_key_system_ui_lock_screen_show_spacing":
            // 已验证开启定时后锁屏四次读数变化，三次间隔符合默认三秒。未确认关闭定时后的行为，原因是保留原有开关。
            case "prefs_key_system_ui_lock_screen_show_spacing_value":
            // 已验证接电时锁屏温度八十五帧均与近期系统采样吻合。未确认关闭温度后是否隐藏，原因是保留原有开关。
            case "prefs_key_system_ui_show_battery_temperature":
            // 已验证锁屏毫安模式下七十五帧电流和功率与近期同组样本吻合。另十帧未完全吻合，未确认安培显示，原因是页面定时刷新且未切换单位。
            case "prefs_key_system_ui_show_charging_c_more":
            // 已验证独立窗口四个方向的读数与屏幕实际角度一致，显示与隐藏建议每次只读取一次。未确认导航栏按钮是否出现及点击能否旋转，原因是只旋转了自建窗口，未改变全局方向锁定或触发实体转动。
            case "prefs_key_system_framework_other_rotation_button_int":
            // 已验证系统短提示框会模糊底图细纹，左右底色互换后明暗差随之反转。未确认模块开关能增强模糊，原因是开、关、恢复三档共九帧表现相同。
            case "prefs_key_system_framework_background_blur_toast":
            // 已验证选择样式二时可独立开关亮度百分比，切换样式后仍保留选择。未确认控制中心实际显示效果，原因是按住亮度条即使不移动也可能改写自动亮度设置。
            case "prefs_key_system_showpct_title":
            // 已验证小窗规则在独立样本中能显示和还原提示条，模拟锁屏、未悬浮和同一任务时不显示。未确认通知下滑能否打开小窗，原因是真实通知未出现可核实的悬浮标记。
            case "prefs_key_system_ui_notification_freeform":
            // 已验证默认版显示未包含系统端支持的提示并禁用重置，配套版本恢复可操作，换回默认版再次禁用。未确认实际重置效果，原因是未点击或改变熔断状态。
            case "prefs_key_system_ui_status_bar_boot_fuse_reset_request":
            // 已验证默认版禁用状态栏跟随并保留原选择，配套版本可操作，换回后再次禁用。未确认跟随动画，原因是默认版缺少系统端支持，配套版本只检查了控件。
            case "prefs_key_system_ui_status_bar_follow_enable":
            // 已验证正式设置开关与离屏状态栏的隐藏和恢复逻辑，重复收到开始和结束事件后能恢复原状。未确认系统截屏能否隐藏真实状态栏，原因是只用自建视图调用模块接收器，未执行系统截屏。
            case "prefs_key_system_ui_status_bar_hide_icon":
            // 已验证电流与功率两行能从右侧移到左侧，关闭后没有残留。未确认再次切回右侧能否显示，原因是刷新请求发出后连接异常，没能取得该阶段画面。
            case "prefs_key_system_ui_statusbar_battery_detail_at_right":
            // 已验证相同内容下，电流和功率文字加粗后字符框由170增至179像素，关闭后回到170像素。未确认笔画实际变粗，原因是只量了字符框宽度。
            case "prefs_key_system_ui_statusbar_battery_detail_bold":
            // 已验证未填写自定义路径时，读数与主板温度相符。未确认指定电池路径时的准确度，原因是显示41.3摄氏度，系统报告41.6摄氏度，两次采样可能不同步。
            case "prefs_key_system_ui_statusbar_battery_detail_custom_temp_path":
            // 已验证硬件指示器在状态栏左右两侧均能随开关出现和消失，两次常规操作都成功。未确认频繁刷新时是否稳定，原因是此前偶发的显示故障还没有复核。
            case "prefs_key_system_ui_statusbar_battery_detail_enable":
            // 已验证真实放电时普通模式显示，开启仅充电显示后隐藏。未确认充电后是否自动恢复，原因是尚无符合对照条件的充电样本。
            case "prefs_key_system_ui_statusbar_battery_detail_in_charge":
            // 已验证关闭强制小数时，六次观察到整数温度。未确认开启后同一整数会否补显示小数点和零，原因是温度随时间变化，未能在相同整数下重复对照。
            case "prefs_key_system_ui_statusbar_battery_detail_temp_decimal":
            // 已验证依次选取电池、处理器、图形处理器、机身和自定义来源后，状态栏读数随之变化。未确认每次读数对应的具体传感器，原因是独立参照与状态栏采样不同步。
            case "prefs_key_system_ui_statusbar_battery_detail_temp_source":
            // 已验证刷新间隔可在同一进程中按2秒、1秒、4秒、2秒切换。未确认实际刷新频率，原因是满电时读数变化太少，无法区分相同数值的重复刷新。
            case "prefs_key_system_ui_statusbar_battery_detail_update_spacing":
            // 已验证双排图标样式可切换并保留，全部132个图标资源都能在测试画布上绘出。未确认真实双排信号的样式，原因是缺少同时接入两张卡的样本。
            case "prefs_key_system_ui_status_mobile_network_icon_style":
            // 已验证双排信号的左间距滑杆在启用后可调，松手仅提交一次，设为4个逻辑像素时换算为13像素。未确认状态栏实际间距，原因是没有双卡信号样本。
            case "prefs_key_system_ui_statusbar_mobile_network_icon_left_margin":
            // 已验证双排信号右间距滑杆能随主开关显隐，松手只提交一次，手机上的间距换算符合预期。未确认图标右侧实际留白，原因是没有双卡组网样本。
            case "prefs_key_system_ui_statusbar_mobile_network_icon_right_margin":
            // 已验证双排信号图标缩放至101%和109%时，手机上的尺寸计算分别得到66和71像素。未确认实际图标大小，原因是缺少双卡信号对照。
            case "prefs_key_system_ui_statusbar_mobile_network_icon_size":
            // 已验证双排图标上下偏移滑杆松手后只提交一次，正负4个逻辑像素分别换算为正负13像素。未确认状态栏实际位移，原因是缺少双卡信号样本。
            case "prefs_key_system_ui_statusbar_mobile_network_icon_vertical_offset":
            // 已验证启用双排信号图标后，四个滑杆均可操作，数值只写入隔离存储。未确认状态栏是否出现两排真实信号，原因是没有同时接入两张手机卡。
            case "prefs_key_system_ui_statusbar_network_icon_enable":
            // 已验证独立接收器能拦下符合音量插件格式的灵动提示，其他来源及取消操作仍放行。未确认真实状态栏能否隐藏提示，原因是没有切换系统静音状态，其他来源也未核实。
            case "prefs_key_system_ui_status_bar_hide_smart_strong_toast":
            // 已验证隐藏录音图标的开关可切换，重建设置页后选中状态保留并能撤回。未确认状态栏图标是否隐藏，原因是未发起录音，现场也没有可对照的录音图标。
            case "prefs_key_system_ui_status_bar_hide_icon_call_record":
            // 已验证麦克风静音图标的隐藏选项能开启并保留，关闭后页面也能恢复。未确认实际通话中的图标是否消失，原因是没有进行通话或切换麦克风状态。
            case "prefs_key_system_ui_status_bar_hide_icon_mute":
            // 已验证隐藏免提图标的开关能独立切换，重建设置页后保留并可关闭。未确认状态栏免提标记能否隐藏，原因是没有在通话中开启免提作对照。
            case "prefs_key_system_ui_status_bar_hide_icon_speakerphone":
            // 已验证隐身模式图标的隐藏选项能开启，重新进入设置后仍选中并可还原。未确认状态栏实际隐藏效果，原因是未切换隐身模式，现场也没有可用样本。
            case "prefs_key_system_ui_status_bar_hide_icon_stealth":
            // 已验证飞行模式图标的各个显示选项均可选择，重建设置页后保留末次选择并可还原。未确认图标实际显隐，原因是未开关飞行模式，现场无图标可供比较。
            case "prefs_key_system_ui_status_bar_icon_airplane":
            // 已验证闹钟图标选择限时显示时可调零至48小时，其他档位隐藏时间滑杆。未确认图标是否按时出现，原因是连续三次观察均未显示闹钟图标，未另设闹钟。
            case "prefs_key_system_ui_status_bar_icon_alarm_clock":
            // 已验证蓝牙图标显示选项能逐档切换，重新打开设置后保留末次选择并能还原。未确认状态栏图标实际变化，原因是没有可供对照的蓝牙图标，未改变连接。
            case "prefs_key_system_ui_status_bar_icon_bluetooth":
            // 已验证蓝牙电量图标的各档设置都能选择，重建页面后保留并能恢复原值。未确认配件电量图标能否按设置显示，原因是现场没有可辨认的电量标记。
            case "prefs_key_system_ui_status_bar_icon_bluetooth_battery":
            // 已验证汽车图标的各个显示档位可切换，重建页面后仍保留选择并能还原。未确认汽车图标的实际显隐，原因是未取得车机连接时的状态栏样本。
            case "prefs_key_system_ui_status_bar_icon_car":
            // 已验证有线耳机图标的显示选项均可切换，重建设置页后仍保留并可恢复。未确认插入耳机时的图标显示效果，原因是没有有线耳机接入状态的对照画面。
            case "prefs_key_system_ui_status_bar_icon_headset":
            // 已验证无线热点图标可逐档选择显示方式，重建设置页后保留并可还原。未确认实际热点图标能否隐藏，原因是未开启热点，现场也未见可比较的图标。
            case "prefs_key_system_ui_status_bar_icon_hotspot":
            // 已验证定位图标的显示方式可逐档切换，重建页面后选择保留并可恢复。未确认定位期间状态栏图标的变化，原因是没有主动调用定位或采集定位场景。
            case "prefs_key_system_ui_status_bar_icon_location":
            // 已验证麦克风图标的显示设置能逐档选择，重建页面后保留并可还原。未确认使用麦克风时的图标变化，原因是未启用收音，也未测试实际隐私指示。
            case "prefs_key_system_ui_status_bar_icon_mic":
            // 已验证平板图标的显示选项均可选择，重建设置页后保留选择并能撤回。未确认状态栏平板图标能否按设置显隐，原因是没有平板互联状态的图标样本。
            case "prefs_key_system_ui_status_bar_icon_pad":
            // 已验证电脑图标能逐档选择显示方式，重建页面后仍保留并可恢复原值。未确认电脑互联时状态栏的实际变化，原因是没有可供比较的电脑连接图标。
            case "prefs_key_system_ui_status_bar_icon_pc":
            // 已验证手机互联图标的显示档位可切换，重新打开设置后仍保留选择并能还原。未确认该图标实际显示或隐藏，原因是没有另一部手机互联时的状态栏样本。
            case "prefs_key_system_ui_status_bar_icon_phone":
            // 已验证小爱音箱图标各档均能选择，重建页面后保留末次选择并可还原。未确认音箱连接时的图标变化，原因是现场没有可见的小爱音箱图标供对照。
            case "prefs_key_system_ui_status_bar_icon_soundbox":
            // 已验证小爱音箱组合的显示选项可逐档切换，重建设置页后保留并能复位。未确认组合图标是否按设置显隐，原因是没有音箱组网后的图标样本。
            case "prefs_key_system_ui_status_bar_icon_soundbox_group":
            // 已验证立体声音箱组合的图标可逐档设置，重建页面后保留选择并能还原。未确认立体声组合的实际图标变化，原因是没有对应的已配对音箱样本。
            case "prefs_key_system_ui_status_bar_icon_soundbox_group_stereo":
            // 已验证小爱触屏音箱的图标选项均能切换，重新进入设置时保留选择并可恢复。未确认该图标在状态栏中的显隐，原因是没有可对照的触屏音箱连接样本。
            case "prefs_key_system_ui_status_bar_icon_soundbox_screen":
            // 已验证电视图标各个显示档位均可选择，重建设置页后仍保留，随后可还原。未确认与电视互联时的图标显示，原因是没有电视连接状态的对照样本。
            case "prefs_key_system_ui_status_bar_icon_tv":
            // 已验证虚拟专用网络图标能逐档设置，重建页面后保留末次选择并可还原。未确认连接时图标的实际显隐，原因是未建立此类连接，也没有现成图标可对照。
            case "prefs_key_system_ui_status_bar_icon_vpn":
            // 已验证无线耳机图标各档均可选择，重建设置页后选择保留并能恢复。未确认无线耳机连接后的图标变化，原因是没有相应图标样本，未更改连接状态。
            case "prefs_key_system_ui_status_bar_icon_wireless_headset":
            // 已验证超级岛氛围光效选第二档时可调取色，切换背景再返回能保留，改回默认档后取色选项隐藏。未确认实际光效，原因是只测了设置页，未播放媒体。
            case "prefs_key_system_ui_island_media_control_ambient_light":
            // 已验证在超级岛氛围光效第二档能开关优化取色，切换背景再返回仍可操作。未确认取色是否更准确，原因是没有播放媒体并比较封面与卡片颜色。
            case "prefs_key_system_ui_island_media_control_ambient_light_opt":
            // 已验证在应用内把艺术家字号设为14.7，模拟主卡片和过渡卡片均按设定显示，随后可复原。未确认超级岛实播字号，原因是未接入真实媒体。
            case "prefs_key_system_ui_island_media_control_artist_size":
            // 已验证超级岛背景的第二档显示模糊半径，第四档显示自动反色，回到默认档恢复氛围光效。未确认背景实际样式，原因是仅测试了选项联动。
            case "prefs_key_system_ui_island_media_control_background_mode":
            // 已验证背景第二档和第四档均显示颜色动画选项，第二档可以开关。未确认超级岛切歌时的颜色过渡，原因是只检查了设置页，没有播放或切换媒体。
            case "prefs_key_system_ui_island_media_control_control_color_anim":
            // 已验证超级岛背景第四档中可开启和关闭自动反色，回到默认档后该选项隐藏。未确认深浅封面的反色效果，原因是未实际播放媒体进行对比。
            case "prefs_key_system_ui_island_media_control_inverse_color":
            // 已验证在隔离设置页中能选择超级岛媒体封面的第一档，并切回默认档。未确认封面在超级岛上的实际显示，原因是没有在系统界面加载播放中的卡片。
            case "prefs_key_system_ui_island_media_control_media_album_mode":
            // 已验证固有动作按钮已改用像素标注，模拟图标重排前后均为112像素见方且居中。未确认超级岛中的实际按钮尺寸，原因是未加载正在播放的媒体。
            case "prefs_key_system_ui_island_media_control_media_button":
            // 已验证超级岛动作按钮的左对齐选项可以开启、保留勾选并关闭。未确认按钮是否实际移到左侧，原因是只测试了隔离设置页，没有显示播放中的卡片。
            case "prefs_key_system_ui_island_media_control_media_button_actions_left_aligned":
            // 已验证自定义动作按钮尺寸改用像素标注，模拟图标重排前后均为176像素见方且居中。未确认实播时的按钮大小，原因是未加载带自定义动作的媒体卡片。
            case "prefs_key_system_ui_island_media_control_media_button_custom":
            // 已验证隐藏设备切换按钮的开关可以启用、保留勾选并关闭。未确认该按钮是否在超级岛中消失，原因是没有在真实媒体卡片上比较开关前后的布局。
            case "prefs_key_system_ui_island_media_control_media_button_hide_seamless":
            // 已验证打开超级岛布局修改后，八个相关选项都能操作，关闭后隐藏并禁用。未确认播放中的卡片布局是否改变，原因是只验证了设置页面的联动。
            case "prefs_key_system_ui_island_media_control_media_button_layout_switch":
            // 已验证媒体按钮顺序可在隔离设置页选为第二档并恢复默认档。未确认超级岛上各按钮实际排列的先后，原因是没有在系统界面显示播放中的卡片。
            case "prefs_key_system_ui_island_media_control_media_button_mode":
            // 已验证启用超级岛字体修改后会显示三行选项，关闭后这三行隐藏且不可用。未确认实际播放时字体能否整体切换，原因是只核对了设置页面。
            case "prefs_key_system_ui_island_media_control_media_button_size_switch":
            // 已验证背景第二档下，模糊半径滑杆调至16%能显示当前值，之后可恢复到10%。未确认卡片背景的模糊程度，原因是未在真实播放界面观察。
            case "prefs_key_system_ui_island_media_control_panel_background_blur":
            // 已验证开启超级岛进度条后能切换并还原跟随媒体取色，关闭进度条后该项禁用。未确认进度条颜色是否随封面改变，原因是未加载真实媒体。
            case "prefs_key_system_ui_island_media_control_progress_color_from_media":
            // 已验证选择圆滑样式后，彗星进度条选项出现并可开启和关闭。未确认进度条是否出现彗星拖尾，原因是测试限于设置页，没有播放媒体观察动态效果。
            case "prefs_key_system_ui_island_media_control_progress_comet":
            // 已验证圆滑进度条的圆角值可调至50并恢复到36，新版已去除不准确的单位标注。未确认实际圆角大小，原因是未测播放中超级岛的进度条。
            case "prefs_key_system_ui_island_media_control_progress_corner_radius":
            // 已验证波浪样式显示滑块选项并隐藏粗细，圆滑样式可调滑块、圆角和粗细。未确认超级岛实际绘制的进度条样式，原因是只测试了设置页联动。
            case "prefs_key_system_ui_island_media_control_progress_mode":
            // 已验证启用超级岛进度条后可选样式及跟随取色，关闭后恢复原状态。未确认实际播放时进度条能否显示和更新，原因是未在系统中播放媒体。
            case "prefs_key_system_ui_island_media_control_progress_on":
            // 已验证圆滑样式下圆角进度条选项可见，能打开并关闭。未确认进度条两端是否实际变圆，原因是仅使用隔离设置页，没有测量播放中的进度条。
            case "prefs_key_system_ui_island_media_control_progress_round":
            // 已验证模拟圆滑进度条调粗后中轴高度从20像素增至36像素，恢复后回到20像素。未确认超级岛中的真实粗细，原因是只在应用内绘制了测试图形。
            case "prefs_key_system_ui_island_media_control_progress_thickness":
            // 已验证选择波浪进度条时，滑块样式可以从默认档切到第一档再还原。未确认播放中滑块的实际外观，原因是只操作了设置控件，没有显示真实媒体卡片。
            case "prefs_key_system_ui_island_media_control_progress_thumb_mode":
            // 已验证时间预览字号设为16.5后，模拟主卡片和过渡卡片均按设置显示并能恢复。未确认实际播放中的预览字号，原因是未在系统中加载媒体卡片。
            case "prefs_key_system_ui_island_media_control_time_view_text_size":
            // 已验证在隔离设置页中，超级岛媒体标题的上边距能调到17个逻辑像素并复原。未确认标题在真实卡片中上移或下移的距离，原因是未播放媒体进行对照。
            case "prefs_key_system_ui_island_media_control_title_margin":
            // 已验证标题内边距可调整并复原，新版未设置时显示默认值且不写入，重新打开仍能读回旧值。未确认实播标题留白，原因是仅在应用内测试。
            case "prefs_key_system_ui_island_media_control_title_padding":
            // 已验证超级岛标题字号设为21.4后，模拟主卡片和过渡卡片的字号均符合设定并能复原。未确认真实播放时的标题大小，原因是未在系统中加载媒体。
            case "prefs_key_system_ui_island_media_control_title_size":
            // 已验证选中隐藏第一张卡后双排入口禁用，切换档位和重建后选择保留，恢复默认档后可以取消。未确认信号图标实际消失，原因是缺少对应的运营商信号样本。
            case "prefs_key_system_ui_status_bar_icon_mobile_network_hide_card_1":
            // 已验证只选隐藏第二张卡时双排入口仍禁用，取消后恢复，切换档位和重建后选择保留。未确认第二张卡图标实际消失，原因是没有对应的信号样本。
            case "prefs_key_system_ui_status_bar_icon_mobile_network_hide_card_2":
            // 已验证三种非默认显示方式都会禁用两张卡的开关和双排入口，原选择保留，回到默认档可编辑。未确认状态栏信号显示，原因是未接入相应运营商样本。
            case "prefs_key_system_ui_status_bar_icon_mobile_network_signal_mode":
            // 已验证隐藏移动网络高清通话图标的选项可独立开关，重建页面后仍保留。未确认状态栏图标能否实际隐藏，原因是缺少已开通相应通话服务的信号样本。
            case "prefs_key_system_ui_status_bar_icon_volte":
            // 已验证无线网络通话图标的隐藏选项可独立开启，重建后保留并能关闭。未确认该图标在状态栏能否隐藏，原因是没有可用的运营商无线通话样本。
            case "prefs_key_system_ui_status_bar_icon_vowifi":
            // 已验证隐藏漫游图标的开关可独立启用，重建后保留选择并可关闭。未确认漫游图标在状态栏是否消失，原因是没有处于运营商漫游状态的手机卡样本。
            case "prefs_key_system_ui_status_bar_mobile_hide_roaming_icon":
            // 已验证手机设置页中的移动网络类型显示控件会随模拟选择变化并恢复。未确认真实下拉选项能否保存或改变状态栏显示，原因是没有提交实际选值或连接手机卡。
            case "prefs_key_system_ui_status_bar_icon_show_mobile_network_type":
            // 已验证在模拟信号图标上，实际绘制程序会按开关显示或隐藏网络活动箭头。未确认真实流量变化时箭头的表现，原因是没有接入运营商网络样本。
            case "prefs_key_system_ui_status_bar_mobile_indicator":
            // 已验证自定义网络类型文字在隔离设置页中能保存，重开可读回并还原。未确认状态栏能否显示该文字，原因是没有接入手机卡，未出现真实网络类型标记。
            case "prefs_key_system_ui_status_bar_mobile_type_custom":
            // 已验证手机上单独显示网络类型的控件能随模拟选择变化并还原。未确认状态栏图标能否独立显示，原因是测试未提交真实下拉值，也未连接移动网络。
            case "prefs_key_system_ui_statusbar_mobile_type_enable":
            // 已验证网络类型字号可在隔离页调整并复原，固定下标大小时，程序算出的下标比例由81.5%降到64.7%。未确认实际字号，原因是缺少手机卡样本。
            case "prefs_key_system_ui_statusbar_mobile_type_font_size":
            // 已验证固定字号和文字后，在测试画布手动应用所选字重，笔画像素由789增至1243。未确认状态栏能否自动应用字重，原因是未接入实际移动网络。
            case "prefs_key_system_ui_statusbar_mobile_type_font_weight":
            // 已验证在模拟网络标记上，增强版第五代移动网络的额外间距使右侧留白从13增至21像素，普通标记不变。未确认真实显示，原因是缺少对应网络样本。
            case "prefs_key_system_ui_statusbar_mobile_type_ga_right_margin":
            // 已验证网络类型显示在信号左侧的选项能保存，重建隔离页后保留并可还原。未确认真实状态栏中两者的左右顺序，原因是没有接入运营商信号样本。
            case "prefs_key_system_ui_statusbar_mobile_type_left":
            // 已验证网络类型左侧间距在设置页的数值与隔离存储一致，重建后保留并可恢复。未确认状态栏标记左侧是否留出相应距离，原因是缺少实际手机卡信号。
            case "prefs_key_system_ui_statusbar_mobile_type_left_margin":
            // 已验证实际绘制程序会把普通和增强版第五代移动网络模拟标记的右侧间距从零调到13像素。未确认真实状态栏间距，原因是没有对应的运营商网络样本。
            case "prefs_key_system_ui_statusbar_mobile_type_right_margin":
            // 已验证在增强版第五代移动网络的测试文字中，下标基线偏移从11增至20像素。未确认状态栏下标下沉的实际位置，原因是缺少该网络制式的手机卡样本。
            case "prefs_key_system_ui_statusbar_mobile_type_subscript_drop":
            // 已验证主字号固定为34时，末尾字母的下标比例由64.7%降至38.2%，其他文字不受影响。未确认状态栏实际字形，原因是没有相应网络样本。
            case "prefs_key_system_ui_statusbar_mobile_type_subscript_size":
            // 已验证网络类型上下偏移量能在隔离设置页保存，重新打开后数值保留并可恢复。未确认状态栏中文字是否按该距离移动，原因是未连接实际移动网络。
            case "prefs_key_system_ui_statusbar_mobile_type_vertical_offset":
            // 已验证开启息屏隐藏焦点通知后，自定义布局选项隐藏并禁用，关闭后原选择保留。未确认息屏时通知是否消失，原因是未实际发送歌词通知。
            case "prefs_key_system_ui_statusbar_music_hide_aod":
            // 已验证手机上的隔离设置页能显示隐藏时钟所需的依赖说明，并提示保留原选择。未确认歌词出现时状态栏时钟是否隐藏，原因是未加载真实设置或显示歌词。
            case "prefs_key_system_ui_statusbar_music_hide_clock":
            // 已验证歌词滚动延迟现在显示为1.7秒，与程序使用的1700毫秒一致，旧版误标成倍速。未确认歌词实际等待时间，原因是未播放带歌词的媒体。
            case "prefs_key_system_ui_statusbar_music_scroll_delay":
            // 已验证自定义息屏布局选中后，隐藏再显示仍保持勾选，随后可关闭。未确认息屏时的焦点通知布局，原因是仅核对了设置页，未发送真实歌词通知。
            case "prefs_key_system_ui_statusbar_music_show_aod_mode":
            // 已验证在应用上注册通知的开关可开启、保持勾选并关闭。未确认歌词通知实际由哪个应用发布，原因是未联动外部应用，也没有发送测试通知。
            case "prefs_key_system_ui_statusbar_music_show_app":
            // 已验证开启通知歌词后，息屏相关选项可以操作，关闭后又变为不可用。未确认通知中是否出现歌词，原因是仅验证了页面联动，未接入实际歌词来源。
            case "prefs_key_system_ui_statusbar_music_show_notific":
            // 已验证歌词字号滑杆设为21时，新版按文字字号单位显示，与内容生成时的单位一致。未确认真实歌词大小，原因是没有在系统界面显示歌词作对照。
            case "prefs_key_system_ui_statusbar_music_size_n":
            // 已验证歌词滚动速率滑杆调节后显示为2.6倍，两个版本的设置页结果一致。未确认歌词是否按该速度移动，原因是没有播放真实歌词并测量滚动时间。
            case "prefs_key_system_ui_statusbar_music_speed":
            // 已验证开启歌词功能后显示通知注册和歌词选项，关闭时注册项隐藏且禁用。未确认歌词能否出现在状态栏，原因是未联动外部歌词模块或发送通知。
            case "prefs_key_system_ui_statusbar_music_switch":
            // 已验证手机隔离设置页能展示歌词模块的使用条件和原选择保留提示。未确认按说明配置后歌词能否显示，原因是未从正式页面加载真实设置并运行外部模块。
            case "prefs_key_system_ui_statusbar_music_tip":
            // 已验证歌词末尾留白设为13后，新版显示为13像素，与滚动计算扣减值一致。未确认歌词末尾的实际空白宽度，原因是没有滚动真实歌词作对照。
            case "prefs_key_system_ui_statusbar_music_width":
            // 已验证时钟内容切换动画的优化开关可启用，重建设置页后保持勾选并能关闭。未确认切换动画是否更流畅，原因是未逐帧记录真实通知面板的切换过程。
            case "prefs_key_system_ui_statusbar_clock_transition_anim":
            // 已验证时钟固定宽度生效时，自动避让选项变灰并保留选择，宽度恢复至30个逻辑像素后可选。未确认实际避让动作，原因是缺少超级岛遮挡和消退的对照。
            case "prefs_key_system_ui_statusbar_clock_avoid_island":
            // 已验证单行时钟两次加粗再关闭时，第一轮宽度从117变为122像素，第二轮始终为121像素。未确认笔画是否变粗，原因是时刻变化也会影响宽度。
            case "prefs_key_system_ui_statusbar_clock_bold":
            // 已验证临时填写的机型在页面重建后保留，关闭主开关后不可编辑。未确认更新服务收到该机型，原因是仅在模块页使用了隔离配置。
            case "prefs_key_updater_device":
            // 已验证关闭主开关后六个子项均隐藏或禁用，开启后按类型显示。未确认更新服务采用所设版本，原因是测试使用临时配置，未调用更新服务。
            case "prefs_key_updater_enable_miui_version":
            // 已验证大版本和热更新补丁输入框只在澎湃系统类型下显示，重建后仍正确。未确认更新服务按类型处理版本，原因是只在模块设置中切换类型。
            case "prefs_key_updater_version_mode":
            // 已验证临时输入安卓版本 17 后，重建页面仍保留，主开关关闭后不可用。未确认更新服务收到该版本，原因是只测试了隔离设置页。
            case "prefs_key_various_updater_android_version":
            // 已验证系统大版本仅在澎湃系统类型下显示，重建页面保留填写内容，切回旧系统类型后隐藏。未确认更新服务实际取值，原因是仅使用临时配置。
            case "prefs_key_various_updater_big_version":
            // 已验证临时填写的完整系统版本在重建后保留，关闭主开关后不可用。未确认更新服务读取该版本，原因是测试未将临时配置交给更新服务。
            case "prefs_key_various_updater_miui_version":
            // 已验证热更新补丁版本可在页面重建后保留，切回旧系统类型时隐藏。未确认更新服务使用该补丁版本，原因是测试只在隔离的设置页进行。
            case "prefs_key_various_updater_xms_version":
            // 已验证两次打开设置页时，右侧功能键显示的选项均与预设相符。未确认键盘右侧按键的实际作用，原因是测试未打开输入法或操作导航栏。
            case "prefs_key_various_aosp_ime_nav_bar_layout_end":
            // 已验证左侧功能键的显示文字和选中项两次均与预设一致。未确认键盘左侧按键的实际作用，原因是只核对了模块页面，未打开输入法。
            case "prefs_key_various_aosp_ime_nav_bar_layout_start":
            // 已验证显示完整列表开关可与列表数量选项分别开启、同时开启并恢复。未确认系统是否列出全部输入法，原因是只测了设置页，未打开输入法列表。
            case "prefs_key_various_unlock_ime_show_all":
            // 已验证旧配置能沿用原模式，未新增模式记录，三种模式下的子项联动正确。未确认全面屏键盘布局，原因是没有实际调出输入法与导航栏。
            case "prefs_key_various_unlock_ime_style":
            // 已验证列表数量选项可单独切换，也可与完整列表开关同时开启并恢复。未确认实际显示条数，原因是只测了模块设置，未打开输入法列表。
            case "prefs_key_various_unlock_ime_ui_count":
            // 已验证系统设置的分辨率弹窗在默认和底部位置均启用后景模糊，位置与大小不变。未确认肉眼可见的模糊效果，原因是对比图案测试在桌面检查时中止。
            case "prefs_key_various_dialog_window_blur":
            // 已验证系统设置的弹窗模糊半径从 30 像素变为 120 像素，关闭后归零。未确认画面模糊程度，原因是对比图案未通过桌面预检。
            case "prefs_key_various_dialog_window_blur_radius":
            // 已验证开启背景模糊后可调节半径，重新进入页面仍保留设置。未确认弹窗背景是否变模糊，原因是本次只核对了模块配置，未测外部弹窗画面。
            case "prefs_key_custom_background_blur_enabled":
            // 已验证模糊半径调至 79 后，滑块与两端配置一致，重开页面仍保留。未确认弹窗模糊范围，原因是没有测量外部应用实际画面。
            case "prefs_key_custom_background_blur_radius":
            // 已验证背景色块与本地、远端保存的颜色一致，重开后保持。未确认应用弹窗的实际底色，原因是仅检查了设置页色块与配置。
            case "prefs_key_custom_background_color":
            // 已验证圆角设为 33 后，滑块和两端配置一致，重开页面仍保留。未确认外部弹窗的圆角大小，原因是本次未测量实际轮廓。
            case "prefs_key_custom_background_corner_radius":
            // 已验证主开关能控制背景颜色、圆角及模糊相关选项，重开页面状态保持。未确认外部应用是否采用自定义背景，原因是只验证了设置联动和保存。
            case "prefs_key_custom_background_enabled":
            // 已验证用小爱原绘制方法在自建图片上隐藏翻译水印，关闭后恢复。未确认真实翻译浮层和保存图片的最终样式，原因是没有采集或翻译实际屏幕。
            case "prefs_key_voiceassist_remove_screen_trans_watermark":
            // 已验证小爱在独立测试中可解析五个改写后的网页请求。未确认从识屏打开网页的效果，原因是测试未启动识屏或浏览器。
            case "prefs_key_voiceassist_use_default_browser":
            // 已验证模拟微信前台时，内部菜单、底栏、侧栏和重试均可手动放行，自动请求仍受限。未确认微信页面是否实际显示译文，原因是测试只在独立进程使用模拟前台，没有打开微信。
            case "prefs_key_voiceassist_wechat_screen_translation":
                return PARTIAL;
            default:
                return NORMAL;
        }
    }
}
