# SPDX-License-Identifier: AGPL-3.0-or-later
"""按设置页真实范围检查百分比，与录音、训练和网络服务无关。"""
from pathlib import Path
import json
import os
import subprocess
import tempfile
import xml.etree.ElementTree as ET

repo = Path(__file__).resolve().parents[2]
rule = repo/'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/voicetrigger/BypassUDKWordLegalCheck.kt'
page = repo/'library/core/src/main/res/xml/voicetrigger.xml'
ns = '{http://schemas.android.com/apk/res-auto}'
key = 'voicetrigger_accuracy_percent'
row = next(e for e in ET.parse(page).iter() if e.get('{http://schemas.android.com/apk/res/android}key') == 'prefs_key_'+key)
assert [int(row.get(ns+attr)) for attr in ('minValue','maxValue','stepValue')] == [0,100,1]
lines = rule.read_text('utf8').splitlines()
value = next(t.strip() for t in lines if 'val accUser =' in t)
value = value.replace('PrefsBridge.getInt("'+key+'", 70)', 'percent')
output = next(t.strip() for t in lines if r'\"accuracy\"' in t)
program = '''
fun main() {
    for (language in listOf("zh-CN", "fr-FR", "ar-EG")) {
        java.util.Locale.setDefault(java.util.Locale.forLanguageTag(language))
        for (percent in -1..101) {
            ''' + value + '''
            println(''' + output + ''')
        }
    }
}
'''
with tempfile.TemporaryDirectory() as work:
    path = Path(work)/'Check.kt'
    path.write_text(program,'utf8')
    jar = Path(work)/'check.jar'
    subprocess.run([os.environ.get('KOTLINC','kotlinc'),str(path),'-include-runtime','-d',str(jar)],check=True)
    result = subprocess.check_output(['java','-jar',str(jar)],text=True).splitlines()
    assert len(result)==3*103
    for i,line in enumerate(result):
        expected = min(100,max(0,i%103-1))
        fraction = json.loads(line)['data']['accuracy']
        assert isinstance(fraction,str) and float(fraction)==expected/100,(i,fraction)
print('三种地区格式的一百零一档均准确，越界旧值已限制在滑杆范围内。')
