#!/usr/bin/env python3
"""Check real dual-SIM resource names and pixel conversions without starting SystemUI."""
import os
from pathlib import Path
import subprocess
import tempfile
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[2]
res = root / 'library/core/src/main/res'
source = (root / 'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/systemui/statusbar/mobile/DualRowSignalHookV.kt').read_text('utf-8')
defaults = ET.parse(res / 'xml/system_ui_status_bar_doubleline_network.xml')
android = '{http://schemas.android.com/apk/res/android}'
pref, = (n for n in defaults.iter() if n.get(android+'key') == 'prefs_key_system_ui_status_mobile_network_icon_style')
array = ET.parse(res / 'values/arrays_app.xml').find(".//string-array[@name='system_ui_status_bar_network_icon_style_value']")
styles = [item.text or '' for item in array]
assert styles == ['', 'classic', 'thick', 'theme'] and pref.get(android+'defaultValue') == styles[0]
drawables = root / 'library/libhook/src/main/res/drawable'
available = {p.stem for p in drawables.glob('statusbar_signal_*')}


def member(name):
    start = source.index('    private ' + name)
    return source[start:source.index('\n    }', start)+6] + '\n'


assert source.count('offsetPx(') == 5 and 'rootView.resources.displayMetrics.density' in source
size, = [line.strip() for line in source.splitlines() if 'if (iconScale != 100)' in line]
code = """
object PrefsBridge {
    var stored = ""
    fun getString(key: String, default: String) = stored
}
object ViewGroup { object LayoutParams { const val MATCH_PARENT = -1 } }
class Icons {
""" + member('val selectedIconStyle') + member('fun getSignalIconResName') + member('fun offsetPx') + """
    fun height(iconScale: Int, density: Float): Int = """ + size + """
    fun test(dp: Float, density: Float) = offsetPx(dp, density)
    fun names() = buildSet {
        for (slot in 1..2) for (level in 0..5) {
            for (tint in listOf(true,false)) for (light in listOf(true,false)) {
                add(getSignalIconResName(slot,level,tint,light))
            }
        }
    }
}
fun main() {
    val defaults = Icons().names()
    for (style in listOf("0", "unrecognised")) {
        PrefsBridge.stored = style
        check(Icons().names() == defaults)
    }
    for (style in listOf("", "classic", "thick", "theme")) {
        PrefsBridge.stored = style
        Icons().names().forEach(::println)
    }
    val icons = Icons()
    for (dpi in listOf(160, 320, 420, 523, 600)) {
        val density = dpi/160f
        for (step in 0..40) {
            val dp = step * 0.1f
            check(icons.test(-dp,density) == -icons.test(dp,density))
        }
        for (size in 70..140) {
            val expected = if (size==100) -1 else Math.round(size/5f*density)
            check(icons.height(size,density) == expected)
        }
    }
}
"""
with tempfile.TemporaryDirectory() as tmp:
    path = Path(tmp) / 'Check.kt'
    path.write_text(code, encoding='utf-8')
    jar = Path(tmp) / 'test.jar'
    subprocess.run([os.environ.get('KOTLINC', 'kotlinc'), path, '-include-runtime', '-d', jar], check=True)
    names = set(subprocess.check_output(['java', '-jar', jar], text=True).splitlines())
    assert len(names) == 132 and names == available, names ^ available
    print('132 dual-SIM assets, 5 densities, 71 scales, signed offsets, legacy and invalid defaults OK')
