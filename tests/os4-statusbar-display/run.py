"""Run the actual Kotlin rule with host stand-ins."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import xml.etree.ElementTree as ET

HERE = Path(__file__).resolve().parent
RULE = (HERE.parents[1] / "library/libhook/src/main/java/com/sevtinge/hyperceiler/"
        "libhook/rules/systemui/statusbar")


def settings():
    xml = HERE.parents[1] / "library/core/src/main/res/xml"
    app = "{http://schemas.android.com/apk/res-auto}"

    def check_default(config, code, pref):
        row, = [element for element in ET.parse(xml / config).iter()
                if element.get("{http://schemas.android.com/apk/res/android}key") == "prefs_key_" + pref]
        default = row.attrib[app + "defaultValue"]
        if f'getInt("{pref}", {default})' not in (RULE / code).read_text(encoding="utf-8"):
            raise ValueError(f"{pref} differs from slider default {default}")
        return row

    check_default("system_ui_status_bar_icon_manage_new.xml", "icon/all/NotificationIconColumns.java",
                  "system_ui_status_bar_notification_icon_maximum")
    for key in ("font_size", "font_mark_size", "left_margin", "right_margin", "vertical_offset", "vertical_offset_mark"):
        row = check_default("system_ui_status_bar_battery_styles.xml", "icon/all/BatteryStyle.kt",
                            "system_ui_status_bar_battery_style_" + key)
        shift = {"vertical_offset": "12", "vertical_offset_mark": "13"}.get(key, "0")
        if row.get(app + "dividerValue") != "2" or row.get(app + "negativeShift", "0") != shift:
            raise ValueError(f"{key} is no longer expressed in half-dp with shift {shift}")
    path, = [element for element in ET.parse(xml / "system_ui_status_bar_battery_detail.xml").iter()
             if element.get("{http://schemas.android.com/apk/res/android}key")
             == "prefs_key_system_ui_statusbar_battery_detail_custom_temp_path"]
    value = path.get("{http://schemas.android.com/apk/res/android}defaultValue")
    if f'const val BOARD_SENSOR_TEMP_PATH = "{value}"' not in (RULE / "battery/BatteryDetailStyle.kt").read_text(encoding="utf-8"):
        raise ValueError("Battery detail custom temperature default differs from the settings page")
    print("PASS notification count and all six battery slider defaults, units and shifts")
    detail_font, = [element for element in ET.parse(xml / "system_ui_status_bar_battery_detail.xml").iter()
                    if element.get("{http://schemas.android.com/apk/res/android}key")
                    == "prefs_key_system_ui_statusbar_battery_detail_font_size"]
    if (detail_font.get(app + "dividerValue"), detail_font.get(app + "defaultValue")) != ("2", "13"):
        raise ValueError("Battery detail font size must agree with the half-dp slider and its 6.5dp default")


def verify(index):
    data = json.loads(index.read_text(encoding="utf-8"))
    classes = data["classes"]
    prefix = "com.android.systemui."
    targets = []

    def check(owner, fields=None, methods=None, static=False):
        c = classes[owner]
        for key, expected in [("fields", fields), ("methods", methods)]:
            for name, desc in (expected or {}).items():
                matches = [m for m in c[key] if m["name"] == name and
                           m.get("descriptor", m.get("type")) == desc and bool(m["flags"] & 8) == static
                           and (key == "fields" or m["code_offset"])]
                if len(matches) != 1:
                    raise ValueError((owner, name, desc))
                targets.append(name)

    check(prefix + "statusbar.phone.ui.IconManager",
          {"mGroup": "Landroid/view/ViewGroup;"}, {"destroy": "()V"})
    check(prefix + "statusbar.phone.ui.DarkIconManager", methods={"destroy": "()V"})
    views = prefix + "statusbar.views."
    meter = views + "MiuiBatteryMeterView"
    icon = views + "MiuiBatteryMeterIconView"
    hollow = views + "MiuiHollowBatteryMeterIconView"
    check(meter, {
        "mBatteryIconView": "L" + icon.replace(".", "/") + ";",
        "mHollowBatteryIconView": "L" + hollow.replace(".", "/") + ";",
        "mBatteryDigitalView": "Landroid/widget/FrameLayout;",
        "mBatteryStyle": "I", "mBatteryPercentContainer": "Landroid/widget/LinearLayout;",
        "mBatteryPercentMarkView": "Landroid/widget/TextView;", "mBatteryPercentView": "Landroid/widget/TextView;",
        "mBatteryChargingView": "Landroid/widget/ImageView;"
    }, {"onBatteryStyleChanged": "(I)V", "onChanged": "(Z)V", "updateChargeAndText": "()V", "updateAll": "()V",
        "onLayout": "(ZIIII)V", "onMeasure": "(II)V", "onDensityOrFontScaleChanged": "()V",
        "onFinishInflate": "()V", "onMiuiThemeChanged": "(Z)V", "onUiModeChanged": "()V"})
    check(icon, {"mCharging": "Z", "mQuickCharging": "Z"}, {"clearTint": "()V", "onDarkChangeInternal": "()V"})
    check(hollow, {"textPaint": "Landroid/graphics/Paint;", "hollowTextPaint": "Landroid/graphics/Paint;"},
          {"onDraw": "(Landroid/graphics/Canvas;)V"})
    check(views + "MiuiClock",
          {"mMiuiStatusBarClockController": "Lcom/android/systemui/statusbar/policy/MiuiStatusBarClockController;"},
          {"<init>": "(Landroid/content/Context;Landroid/util/AttributeSet;I)V", "updateTime": "()V"})
    check(prefix + "statusbar.policy.MiuiStatusBarClockController",
          {"mCalendar": "Lmiuix/pickerwidget/date/Calendar;"})
    check("miuix.pickerwidget.date.Calendar", methods={
        "format": "(Landroid/content/Context;Ljava/lang/StringBuilder;Ljava/lang/CharSequence;)V",
        "setTimeInMillis": "(J)V"})
    check(prefix + "shade.NotificationDismissViewController",
          {"show": "Z", "dismissView": "Lcom/miui/systemui/widget/CircleAndTickAnimView;"},
          {key: "()V" for key in ["onInit", "updateShow", "performAnimComplete", "updateAppearance$1"]})
    check(prefix + "statusbar.pipeline.wifi.ui.viewmodel.WifiViewModel",
          methods={"getActivityInOutRes": "()Lkotlinx/coroutines/flow/Flow;"})
    check(prefix + "statusbar.phone.NotificationIconContainer", {"mMaxIcons": "I", "mMaxStaticIcons": "I"},
          {"onMeasure": "(II)V", "calculateIconXTranslations": "()V", "setMaxIconsAmount": "(I)V"})
    check(prefix + "statusbar.phone.ui.StatusBarIconList",
          {"mSlots": "Ljava/util/ArrayList;", "mViewOnlySlots": "Ljava/util/List;"})
    check(prefix + "statusbar.phone.ui.StatusBarIconList$Slot", {"mName": "Ljava/lang/String;"})
    check(prefix + "statusbar.dagger.CentralSurfacesDependenciesModule_ProvideStatusBarIconListFactory",
          methods={"provideStatusBarIconList":
                   "(Landroid/content/Context;)Lcom/android/systemui/statusbar/phone/ui/StatusBarIconList;"},
          static=True)
    print(f'PASS {index.name}: {len(targets)} static signatures, not device behavior')


def lifecycle_fixture(tmp):
    # Compile the scheduler, registration and view-tracking methods against a deterministic UI loop.
    clock = (RULE / "StatusBarRefreshClock.kt").read_text(encoding="utf-8")
    detail = (RULE / "battery/BatteryDetailIndicator.kt").read_text(encoding="utf-8")

    def section(code, start, stop):
        offset = code.index(start)
        return code[offset:code.index(stop, offset)]

    body = (HERE / "DetailLifecycle.kt.in").read_text(encoding="utf-8")
    body = body.replace("// PRODUCTION_CLOCK",
                        section(clock, "private val masterFrameCallback", "private fun runOnMainThread") +
                        section(clock, "private fun scheduleNextAtOnMainThread", "    /**") +
                        section(clock, "fun registerFrameTickListener", "    @JvmStatic\n    fun registerScreenListener"))
    body = body.replace("// PRODUCTION_INDICATOR",
                        section(detail, "private val frameTickListener", "private val screenStateListener") +
                        section(detail, "private fun trackStatusbarView", "    // Remote callbacks"))
    cleanup = section(detail, "private fun setupHotReloadCleanup", "private fun findFieldInHierarchy")
    body = body.replace("// PRODUCTION_VIEW_CLEANUP", "\n".join(
        line for line in cleanup.splitlines() if "mStatusbarTextIcons." in line))
    (tmp / "DetailLifecycle.kt").write_text(body, encoding="utf-8")

    readings = (HERE / "DetailReadings.kt.in").read_text(encoding="utf-8")
    readings = readings.replace("// PRODUCTION_CONSTANTS", "\n".join(
        line for line in detail.splitlines() if "const val UNIT_" in line or "const val PROP_POWER_SUPPLY_" in line))
    readings = readings.replace("// PRODUCTION_READINGS",
                                section(detail, "private fun normalizeTemperature(", "private fun readSingleTempFile(") +
                                section(detail, "private fun readBatteryTemperature(", "private fun readShellTemperature(") +
                                section(detail, "fun completeReadings(", "\n    }\n\n    private object ViewHelper"))
    (tmp / "DetailReadings.kt").write_text(readings, encoding="utf-8")

    typography = (HERE / "DetailTypography.kt.in").read_text(encoding="utf-8")
    typography = typography.replace("// STYLE_CONSTANTS", "\n".join(
        line for line in detail.splitlines()
        if any("const val " + s + " =" in line for s in ("PKG_SYSTEMUI", "STYLE_NETWORK_SPEED_NUMBER", "STYLE_CLOCK"))))
    typography = typography.replace("// CONTENT_MODES",
                                    section(detail, "private fun isMultiLineContent", "private fun buildVariationTypeface"))
    init = section(detail, "fun initStatusbarTextIcon(", "val leftMarginPx =")
    typography = typography.replace("// PRODUCTION_STYLE", init[init.index("val format = style"):])
    (tmp / "DetailTypography.kt").write_text(typography, encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--kotlin-home", type=Path, default=os.getenv("KOTLIN_HOME"))
    parser.add_argument("--dex-index", action="append", type=Path, default=[])
    args = parser.parse_args()
    settings()
    for index in args.dex_index:
        verify(index)
    if not args.kotlin_home:
        parser.error("set KOTLIN_HOME or pass --kotlin-home")
    with tempfile.TemporaryDirectory() as path:
        tmp = Path(path)
        fixtures = (HERE / "fixtures.txt").read_text(encoding="utf-8")
        for i, body in enumerate(re.split(r"(?m)(?=^package )", fixtures)):
            if body.strip():
                (tmp / f"Fixture{i}.kt").write_text(body, encoding="utf-8")
        lifecycle_fixture(tmp)
        jar = tmp / "display.jar"
        subprocess.run([
            "java", "-cp", args.kotlin_home / "lib/*",
            "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-kotlin-home", args.kotlin_home,
            "-include-runtime", "-d", jar, RULE / "battery/BatteryDisplayOS4.kt",
            RULE / "battery/BatteryDetailStyle.kt", RULE / "clock/ClockSlotsOS4.kt",
            RULE / "icon/all/SignalSlotOrderOS4.kt", HERE / "SignalSlotOrderOS4Test.kt",
            RULE / "clock/ClockTextSizeOverride.kt", RULE / "clock/ClockLineAlignment.kt",
            RULE / "clock/ClockTypography.kt", RULE / "clock/HeaderClockSizeOS4.kt",
            HERE / "HeaderClockSizeOS4Test.kt",
            HERE / "DisplayTest.kt", *tmp.glob("*.kt")
        ], check=True)
        subprocess.run(["java", "-jar", jar], check=True)


if __name__ == "__main__":
    main()
