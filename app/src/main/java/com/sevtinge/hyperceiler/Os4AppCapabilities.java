/* SPDX-License-Identifier: AGPL-3.0-or-later */
package com.sevtinge.hyperceiler;

import static com.sevtinge.hyperceiler.common.utils.Os4FeatureStatus.*;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;

import com.sevtinge.hyperceiler.libhook.utils.api.PropUtils;

import java.io.File;
import java.util.function.IntPredicate;

/** 只读当前用户能访问的原厂能力。仅在对应入口需要时查询，查询失败时保留旧入口。 */
public final class Os4AppCapabilities implements IntPredicate {
    private final Context app;
    private final long[] expiry = new long[LEGACY_RECORDER + 1];
    private int available;

    public Os4AppCapabilities(Context context) {
        app = context.getApplicationContext();
    }

    @Override
    public synchronized boolean test(int state) {
        if (state < GALLERY_NATIVE || state >= expiry.length) return false;
        long now = SystemClock.elapsedRealtime();
        int bit = 1 << state;
        if (now >= expiry[state]) {
            boolean supported;
            try {
                supported = query(state);
            } catch (ReflectiveOperationException | PackageManager.NameNotFoundException
                     | RuntimeException | LinkageError ignored) {
                supported = false;
            }
            available = supported ? available | bit : available & ~bit;
            // 同一轮列表绑定、搜索和推荐共用结果。更新组件后再进入页面会重新核对。
            expiry[state] = now + 10_000L;
        }
        return (available & bit) != 0;
    }

    private boolean query(int state)
            throws ReflectiveOperationException, PackageManager.NameNotFoundException {
        PackageManager pm = app.getPackageManager();
        return switch (state) {
            case GALLERY_NATIVE -> {
                ApplicationInfo info = pm.getApplicationInfo("com.miui.gallery", PackageManager.GET_META_DATA);
                // 仅匹配已确认没有旧版代码和分包的新图库，混合包仍走原有路径。
                yield availableBase(info) && (info.flags & ApplicationInfo.FLAG_HAS_CODE) == 0
                    && info.metaData != null && info.metaData.getBoolean("hyperos_package")
                    && "libapp_gallery.so".equals(info.metaData.getString("hyperos_app_lib_name"));
            }
            case NATIVE_DOUBLE_PRESS -> Settings.System.getInt(
                app.getContentResolver(), "support_double_press_mode", 0) == 1 && hasPortal(pm);
            case NATIVE_TAPLUS -> {
                // 原厂系统设置在电脑模式下会移除传送门，不能只凭应用已安装判断。
                int mode = app.getResources().getConfiguration().uiMode;
                yield (mode & 0x2000) == 0 && hasPortal(pm);
            }
            // 原厂对部分屏幕和特殊机型有单独判断，未声明仅轻触特性时按原厂默认值读取。
            case NATIVE_AOD_TIME -> knownAod(pm)
                && feature("support_aod") && !feature("is_only_support_keycode_goto")
                && !"dijun".equals(Build.DEVICE) && !PropUtils.getProp("ro.vendor.mi_sf.ltps.support", false);
            case NATIVE_AOD_AON -> feature("support_aod_aon")
                && knownAod(pm)
                && active(pm.getApplicationInfo("com.xiaomi.aon", 0));
            case NATIVE_RECORDER -> {
                var recorder = pm.getPackageInfo("com.miui.screenrecorder", 0);
                // 录屏组件可经应用商店安装。属性未声明时沿用原厂缺省值，读取受限时保留入口。
                yield Build.VERSION.SDK_INT > 33 && recorder.getLongVersionCode() == 41603041L
                    && availableBase(recorder.applicationInfo)
                    && (boolean) Class.forName("android.os.SystemProperties", false, Build.class.getClassLoader())
                        .getMethod("getBoolean", String.class, boolean.class)
                        .invoke(null, "ro.vendor.audio.playbackcapture.screen", true);
            }
            case NATIVE_THEME_IMPORT -> nativeThemeImport(pm);
            case LEGACY_USB -> missingUsbChooser(pm);
            case LEGACY_RESIZE -> missingResizeClasses(pm);
            case LEGACY_HOME -> missingLegacyHome(pm);
            case LEGACY_CAMERA, LEGACY_RECORDER -> missingMediaTarget(pm, state == LEGACY_CAMERA);
            default -> false;
        };
    }

    private static boolean availableBase(ApplicationInfo info) {
        return info != null && info.enabled && (info.flags & ApplicationInfo.FLAG_SUSPENDED) == 0
            && (info.splitSourceDirs == null || info.splitSourceDirs.length == 0);
    }

    private static boolean missingLegacyHome(PackageManager pm) throws PackageManager.NameNotFoundException {
        var home = pm.getPackageInfo("com.miui.home", PackageManager.GET_META_DATA);
        var info = home.applicationInfo;
        long version = home.getLongVersionCode();
        // 只匹配两版已核实没有旧桌面类的纯原生桌面，带分包或字节码的桌面保留原入口。
        return (version == 801030343L || version == 801027719L) && active(info) && availableBase(info)
            && (info.flags & ApplicationInfo.FLAG_HAS_CODE) == 0 && info.metaData != null
            && info.metaData.getBoolean("hyperos_package")
            && "libapp_launcher.so".equals(info.metaData.getString("hyperos_app_lib_name"));
    }

    private static boolean missingMediaTarget(PackageManager pm, boolean camera)
            throws PackageManager.NameNotFoundException {
        var pkg = pm.getPackageInfo(camera ? "com.android.camera" : "com.android.soundrecorder", 0);
        var info = pkg.applicationInfo;
        // 录音机可独立更新。仅匹配已核对的单包，不在列表绑定时扫描字节码或加载厂商类。
        if (!availableBase(info) || info.sourceDir == null || (camera && !active(info))) return false;
        long code = pkg.getLongVersionCode();
        long expected;
        if (!camera && code == 802000L && "8.2.0-99d630057".equals(pkg.versionName)) {
            expected = 23_799_502L;
        } else if (camera && code == 670006204L && "6.7.000620.4".equals(pkg.versionName)) {
            expected = 202_256_832L;
        } else if (camera && code == 660005705L && "6.6.000570.5".equals(pkg.versionName)) {
            expected = 194_104_651L;
        } else {
            return false;
        }
        return new File(info.sourceDir).length() == expected;
    }

    private static boolean missingResizeClasses(PackageManager pm) throws PackageManager.NameNotFoundException {
        if (Build.VERSION.SDK_INT != 37) return false;
        var ui = pm.getPackageInfo("com.android.systemui", PackageManager.GET_SHARED_LIBRARY_FILES);
        var info = ui.applicationInfo;
        if (ui.getLongVersionCode() != 202602260L || !active(info) || !availableBase(info)
            || info.sourceDir == null || info.sharedLibraryFiles == null) return false;
        for (String library : info.sharedLibraryFiles) {
            if ("/system_ext/framework/Miui-WindowManager-Shell.jar".equals(library)) {
                // 同版本系统界面有不同的窗口库。只读两个文件的长度，不扫描内容，也不加载外部代码。
                return knownResizePair(new File(info.sourceDir).length(), new File(library).length());
            }
        }
        return false;
    }

    static boolean knownResizePair(long ui, long shell) {
        return (ui == 52_432_573L && shell == 8_779_959L) || (ui == 52_321_431L && shell == 8_670_751L);
    }

    private static boolean nativeThemeImport(PackageManager pm) throws PackageManager.NameNotFoundException {
        String pkg = "com.android.thememanager";
        var theme = pm.getPackageInfo(pkg, 0);
        long version = theme.getLongVersionCode();
        if ((version != 11622L && version != 11170L) || !active(theme.applicationInfo)
            || !availableBase(theme.applicationInfo)) return false;
        // 两个已核实版本的原生布局和按钮编号不同。只读资源，避免加载外部代码。
        var res = pm.getResourcesForApplication(theme.applicationInfo);
        int layout = res.getIdentifier("me_theme_import_btn_layout", "layout", pkg);
        int button = res.getIdentifier("import_btn", "id", pkg);
        return version == 11622L ? layout == 0x7f0e0233 && button == 0x7f0b0525
            : layout == 0x7f0e0207 && button == 0x7f0b04e7;
    }

    private static boolean missingUsbChooser(PackageManager pm) throws PackageManager.NameNotFoundException {
        if (Build.VERSION.SDK_INT != 37) return false;
        String pkg = "com.android.settings";
        var settings = pm.getPackageInfo(pkg, 0);
        if (settings.getLongVersionCode() != 37L || !active(settings.applicationInfo)
            || !availableBase(settings.applicationInfo)) return false;
        // 清单仍声明旧类。核对详情页和两套已确认缺少旧实现的资源组合，未知版本保留入口。
        var alias = pm.getActivityInfo(new ComponentName(pkg, pkg + ".Settings$UsbDetailsActivity"), 0);
        if (!"com.android.settings.connecteddevice.usb.UsbPreferenceActivity".equals(alias.targetActivity)) return false;
        var res = pm.getResourcesForApplication(settings.applicationInfo);
        if (res.getIdentifier("development_settings", "xml", pkg) != 0x7f1800c2) return false;
        int defaults = res.getIdentifier("usb_default_fragment", "xml", pkg);
        int details = res.getIdentifier("usb_details_fragment", "xml", pkg);
        int webcam = res.getIdentifier("usb_use_uvc_webcam", "string", pkg);
        return (defaults == 0x7f180292 && details == 0x7f180293 && webcam == 0x7f1536ea)
            || (defaults == 0x7f180291 && details == 0x7f180292 && webcam == 0x7f1536dc);
    }

    private static boolean active(ApplicationInfo info) {
        return info != null && info.enabled && (info.flags & ApplicationInfo.FLAG_SUSPENDED) == 0
            && (info.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
    }

    private static boolean knownAod(PackageManager pm) throws PackageManager.NameNotFoundException {
        // 两版原厂组件均直接读取下方特性位。其他组件需先核实读取方式。
        var aod = pm.getPackageInfo("com.miui.aod", 0);
        long version = aod.getLongVersionCode();
        return active(aod.applicationInfo) && (version == 22461101L || version == 22446301L);
    }

    private static boolean feature(String name) throws ReflectiveOperationException {
        return (boolean) Class.forName("miui.util.FeatureParser", false, Build.class.getClassLoader())
            .getMethod("getBoolean", String.class, boolean.class).invoke(null, name, false);
    }

    private static boolean hasPortal(PackageManager pm) {
        Intent intent = new Intent("com.miui.contentextension.action.TAPLUS_SETTINGS")
            .setPackage("com.miui.contentextension");
        var entry = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
        return entry != null && entry.activityInfo != null && entry.activityInfo.exported
            && "com.miui.contentextension".equals(entry.activityInfo.packageName);
    }
}
