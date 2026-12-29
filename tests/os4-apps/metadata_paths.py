# SPDX-License-Identifier: AGPL-3.0-or-later
"""直接编译线上纯函数，检查目录边界、大安装包和卡片单位。"""
import os
import re
import subprocess
import tempfile
from pathlib import Path
from xml.etree import ElementTree

root = Path(__file__).resolve().parents[2]
hook = root / 'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook'
download = (hook / 'rules/downloads/RemoveXlDownload.kt').read_text('utf8')
size = (hook / 'rules/packageinstaller/DisplayMoreApkInfoNew.kt').read_text('utf8')
settings = (hook / 'app/PackageInstaller.java').read_text('utf8')
bindings = [line for line in settings.splitlines() if '"miui_package_installer_apk_info"' in line]
assert len(bindings) == 1 and 'DisplayMoreApkInfoNew.INSTANCE' in bindings[0]
assert 'isLogPath(it.args.firstOrNull() as? String)' in download
assert 'roundToInt' not in size and '.length().toInt()' not in size
assert 'root.addView(mAppNameView)' in size and 'root.addView(mAppNameView,' not in size
page = ElementTree.parse(root / 'library/core/src/main/res/xml/home_recent.xml')
control, = [x for x in page.iter() if 'prefs_key_home_recent_task_view_height' in x.attrib.values()]
fields = {k.split('}')[-1]: v for k, v in control.attrib.items()}
assert fields['format'] == '%s%%' and fields['defaultValue'] == '52'
assert fields['defaultValueTitle'] == '@string/array_default'


def function(source, name):
    return re.search(r'private fun ' + name + r'\(.*?\n\}', source, re.S)[0]


code = '\n'.join(['import java.text.DecimalFormat', function(download, 'isLogPath'),
                  function(size, 'format'), '''
fun main() {
    check(!isLogPath(null))
    val fragments = listOf("", "a", ".xlDownload", ".xlDownload-copy", "report.xlDownload.txt",
        "a.xlDownload", ".xldownload", "下载", "dp.log", "dp_so.log")
    for (a in fragments) for (b in fragments) for (c in fragments) {
        val path = "$a/$b/$c"
        check(isLogPath(path) == (".xlDownload" in listOf(a, b, c))) { path }
    }
    check(isLogPath(".xlDownload"))
    java.util.Locale.setDefault(java.util.Locale.CHINA)
    mapOf(-1L to "—", 0L to "0.00KB", 1024L to "1.02KB", 1_000_000L to "1.00MB",
        16_699_680L to "16.70MB", 1_000_000_000L to "1.00GB", 2_147_483_648L to "2.15GB",
        5_368_709_120L to "5.37GB", 10_000_000_000L to "10.00GB"
    ).forEach { (n, expected) -> check(format(n) == expected) { "$n -> " + format(n) } }
    java.util.Locale.setDefault(java.util.Locale.FRANCE)
    check(format(5_368_709_120L) == "5,37GB")
}
'''])
with tempfile.TemporaryDirectory() as temp:
    src, jar = Path(temp) / 'Sample.kt', Path(temp) / 'sample.jar'
    src.write_text(code, 'utf8')
    subprocess.run([os.environ.get('KOTLINC', 'kotlinc'), str(src), '-include-runtime', '-d', str(jar)], check=True)
    subprocess.run(['java', '-jar', str(jar)], check=True)
print('通过目录名边界、安装包大小、信息开关独立性、卡片默认值和百分比单位检查。')
