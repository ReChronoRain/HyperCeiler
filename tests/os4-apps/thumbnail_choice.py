# SPDX-License-Identifier: AGPL-3.0-or-later
"""只用空白类名核对手机管家手动选择保护，无需设备或用户数据。"""
import os
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
rule = root/'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/securitycenter/NewPrivacyThumbnailBlur.kt'
src = rule.read_text('utf8')
start = src.index('    private fun manualChoice(')
end = src.index('    override fun init()', start)
assert 'manualChoice(it.className)' in src[end:] and 'stackTrace.none' in src[end:]
test = r'''
fun main() {
    val caller = "com.miui.permcenter.privacyblur.PrivacyThumbnailBlurSettings"
    val owners = listOf(caller, "com.miui.privacyapps.ui.PrivacyAppsManageFragment",
        "com.miui.securitycenter.osbot.handler.PrivacyAppProtectionHandler", "PrivacyThumbnailBlurSettings")
    for (owner in owners) {
        check(manualChoice(owner))
        check(manualChoice(owner + "\$a"))
        check(manualChoice(owner + "\$a\$1"))
        check(!manualChoice(owner + "Helper"))
        check(!manualChoice("other." + owner))
    }
    val isolated = listOf("test.PrivacyThumbnailBlurSettings", "", "com.miui.permcenter.privacyblur.ThumbnailBlurUtils")
    check(isolated.none(::manualChoice))
    check(!(isolated + caller).none(::manualChoice))
    println("手动页、内部类、旧简名和无关调用对照通过")
}
'''
with tempfile.TemporaryDirectory() as d:
    path = Path(d)/'Check.kt'
    path.write_text(src[start:end]+test,'utf8')
    dest = Path(d)/'test.jar'
    subprocess.run([os.environ.get('KOTLINC','kotlinc'),str(path),'-include-runtime','-d',str(dest)],check=True)
    subprocess.run(['java','-jar',str(dest)],check=True)
