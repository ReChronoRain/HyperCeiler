"""在 JVM 上对照真实桌面资源与正式搜索入口规则。"""
from pathlib import Path
import subprocess
import tempfile
from xml.etree import ElementTree

CORE = Path(__file__).resolve().parents[2] / "library/core/src/main"
SOURCE = CORE / "java/com/sevtinge/hyperceiler/hooker/home/HomeOS4EntryVisibility.java"
ANDROID = "{http://schemas.android.com/apk/res/android}"
KEY = ANDROID + "key"
VISIBLE = "{http://schemas.android.com/apk/res-auto}isPreferenceVisible"

# 四代已替换这些控件或移除其所在分组。
REMOVED = {
    "home_layout": ["layout_searchbar_title", "layout_searchbar_width_enable",
                    "layout_searchbar_width", "layout_searchbar_margin_bottom_enable",
                    "layout_searchbar_margin_bottom"],
    "home_dock": ["dock_bg_custom"],
}
# 只读说明要能进入索引，查询结果再根据当前能力过滤。
READ_ONLY = {
    "home_dock": ["dock_bg_all_app", "dock_hide_dock", "dock_slide_up_only_show_dock"],
    "home_drawer": ["drawer_blur"],
    "home_recent": ["recent_unlock_pin"],
}
OS4_ONLY = {
    "home_layout": ["layout_hotseats_margin_horizontal_enable", "layout_hotseats_margin_horizontal"],
    "home_dock": [],
    "home_drawer": ["drawer_hide_search"],
    "home_recent": ["recent_hide_text", "recent_card_haptic", "recent_card_close_haptic",
                    "recent_card_haptic_strength", "home_recent_haptic_effects"],
    "home_title_new": ["title_title_color_enable"],
    "home_other_new": ["other_portrait_reverse"],
}
COMMON = {
    "home_layout": ["layout_workspace_padding_horizontal_enable", "layout_workspace_padding_horizontal"],
    "home_dock": ["dock_bg_custom_enable", "dock_bg_margin_horizontal", "dock_bg_color"],
    "home_other": ["other_portrait_reverse"],
    "home_other_new": ["folder_auto_close"],
}

# 三代和四代共用新版资源，但只有四代的手机、平板均注册了这条规则。
hooks = CORE.parents[2] / "libhook/src/main/java/com/sevtinge/hyperceiler/libhook"
for device in ("HomePhone", "HomePad"):
    for generation in (2, 3, 4):
        name = device + ("Old" if generation == 2 else "") + ".java"
        loader = (hooks / f"app/Home/os{generation}" / name).read_text("utf-8")
        assert ('PrefsBridge.getBoolean("home_other_portrait_reverse")' in loader) == (generation != 3)
rule = (hooks / "rules/home/HomePortraitReverse.java").read_text("utf-8")
gate = SOURCE.with_name("HomeOS4AdaptationGate.java").read_text("utf-8")
target = '"com.miui.home.launcher.Launcher"'
assert target in rule and target in gate
reverse = "prefs_key_home_other_portrait_reverse"
assert reverse in gate.split("ADAPTED_OTHER_KEYS = Set.of(")[1].split(");")[0]

with tempfile.TemporaryDirectory() as temp:
    scratch = Path(temp)
    xml_ids, tests = [], []
    for index, xml in enumerate(OS4_ONLY | COMMON, 1):
        xml_ids.append(f"public static final int {xml} = {index};")
        root = ElementTree.parse(CORE / "res/xml" / (xml + ".xml"))
        for group in (REMOVED, OS4_ONLY, COMMON, READ_ONLY):
            for suffix in group.get(xml, []):
                key = suffix if suffix.startswith("home_") else "prefs_key_home_" + suffix
                matches = [node for node in root.iter() if node.get(KEY) == key]
                assert len(matches) == 1, (xml, key)
                hidden = matches[0].get(VISIBLE) == "false"
                if key == reverse:
                    assert matches[0].tag == "SwitchPreference"
                    assert matches[0].get(ANDROID + "defaultValue") == "false"
                    assert matches[0].get(ANDROID + "title") == "@string/home_other_portrait_reverse"
                    assert matches[0].get(ANDROID + "dependency") is None
                    assert hidden == (xml == "home_other_new")
                for os4 in (False, True):
                    expected = (group is REMOVED if os4 else group is OS4_ONLY) or hidden
                    if key == reverse and xml == "home_other_new":
                        expected = not os4
                    if group is READ_ONLY and os4:
                        expected = False
                        tests.append(f'if (HomeOS4EntryVisibility.readOnlyPage("{key}") != R.xml.{xml}) throw new AssertionError("{key}");')
                    tests.append(f'check(R.xml.{xml}, "{key}", {str(hidden).lower()}, '
                                 f'{str(os4).lower()}, {str(expected).lower()});')
    res = scratch / "R.java"
    res.write_text("package com.sevtinge.hyperceiler.core; public class R { public static class xml {"
                   + "\n".join(xml_ids) + "}}", encoding="utf-8")
    probe = scratch / "Routes.java"
    probe.write_text("""
import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.hooker.home.HomeOS4EntryVisibility;
public class Routes {
    static void check(int xml, String key, boolean hidden, boolean os4, boolean expected) {
        if (HomeOS4EntryVisibility.isHidden(xml, key, hidden, os4) != expected)
            throw new AssertionError(key + " OS4=" + os4);
    }
    public static void main(String[] args) {
        check(R.xml.home_layout, null, true, true, true);
        check(R.xml.home_layout, "prefs_key_home_drawer_blur", false, true, false);
        check(R.xml.home_dock, "prefs_key_home_dock_bg_custom_enable", true, true, true);
        String reverse = "prefs_key_home_other_portrait_reverse";
        check(R.xml.home_other_new, reverse, false, false, true);
        check(R.xml.home_other_new, "prefs_key_home_folder_auto_close", true, true, true);
        check(R.xml.home_other, reverse, true, true, true);
        if (HomeOS4EntryVisibility.isNewPortraitReverse(R.xml.home_other, reverse)
            || !HomeOS4EntryVisibility.isNewPortraitReverse(R.xml.home_other_new, reverse))
            throw new AssertionError(reverse);
""" + "\n".join(tests) + "}}", encoding="utf-8")
    subprocess.run(["javac", "-encoding", "UTF-8", "-d", scratch, res, SOURCE, probe], check=True)
    subprocess.run(["java", "-cp", scratch, "Routes"], check=True)
    print(f"通过 {len(tests)} 项 XML 检索检查及桌面新旧页隔离检查")
