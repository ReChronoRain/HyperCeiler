# SPDX-License-Identifier: AGPL-3.0-or-later
"""Check the production OS4 signal mode routing with synthetic inputs, offline."""
from pathlib import Path
from xml.etree import ElementTree as ET
import argparse
import os
import re
import subprocess
import tempfile

HERE=Path(__file__).resolve().parent
parser=argparse.ArgumentParser()
parser.add_argument('--root',type=Path,default=HERE.parents[1])
args=parser.parse_args()
hook=args.root/'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook'
core=args.root/'library/core/src/main/res'
b=(hook/'app/SystemUI/SystemUIB.java').read_text('utf8')
v=(hook/'app/SystemUI/SystemUIV.java').read_text('utf8')
logic=(hook/'rules/systemui/statusbar/mobile/MobilePublicHookV.kt').read_text('utf8')
assert '@HookBase(targetPackage = "com.android.systemui", minSdk = 36)' in b
assert '@HookBase(targetPackage = "com.android.systemui", maxSdk = 35)' in v
for src in (b,v):
    phone=src.split('private void isPhoneLoaded()')[1].split('private void isPadLoaded()')[0]
    assert 'initHook(new MobilePublicHookV(),' in phone
    assert 'PrefsBridge.getStringAsInt("system_ui_status_bar_icon_mobile_network_signal_mode", 0) != 0' in phone.split('initHook(new MobilePublicHookV(),')[1]
assert re.search(r'if \(isMoreAndroidVersion\(37\)\) \{\s*hookOs4Visibility\(\)',logic)
assert 'applyVisibility(vmImpl, subId, vmImpl)' in logic.split('private fun hookOs4Visibility()')[1].split('private fun hookLegacyVisibility()')[0]
branch=logic.split('private fun applyVisibility(')[1].split('if (hideIndicator')[0]
branch=re.sub('//.*','',branch)
assert branch.index('signalShowMode >= 1 ->')<branch.index('refreshVisibility(')<branch.index('isEnableDouble && !(card1 || card2)')<branch.index('if ((card1 && slotIndex == 0)')
options=ET.parse(core/'values/arrays_app.xml')
assert [n.text for n in options.find("string-array[@name='status_bar_icon_signal_mode_value']")]==['0','1','2','3']
assert options.find("string-array[@name='status_bar_icon_signal_mode']")[1].text=='@string/status_bar_icon_mode_on_non_wifi'
print('PASS SDK 37 phone -> SystemUIB -> MobilePublicHookV -> hookOs4Visibility -> applyVisibility; signal modes precede dual and per-card hiding')
expressions=[]
# Kotlin uses the same !, && and == boolean syntax as Java for these three branches.
for name in ('refreshVisibility(', 'refreshAllVisibility('):
    body=logic.split('private fun '+name)[1].split('when (signalShowMode) {',1)[1].split('else ->',1)[0]
    terms=dict(re.findall(r'^\s*([123])\s*->\s*([^\n]+)',body,re.MULTILINE))
    assert set(terms)=={'1','2','3'}
    for n in terms.values():
        assert set(re.findall('[A-Za-z_]+',n))<={'isAirplane','isWifiConnected','isMobileDataConnected','subId','defaultDataSubId'}
        assert re.fullmatch(r'[a-zA-Z ()!&=]+',n)
    expressions.append(terms)
assert expressions[0]==expressions[1]
parts='\n'.join('case '+k+' -> '+v+';' for k,v in expressions[0].items())
fixture='''
public class Route {
  static boolean isAirplane,wifi,data;
  static int defaultDataSubId=1,subId;
  static boolean isWifiConnected(){return wifi;}
  static boolean isMobileDataConnected(){return data;}
  public static void main(String[] args){
    int trials=0;
    for(int mode=1;mode<=3;mode++) for(int flags=0;flags<16;flags++) {
      isAirplane=(flags&1)!=0;wifi=(flags&2)!=0;data=(flags&4)!=0;subId=(flags&8)!=0?1:2;
      boolean actual=switch(mode){@EXPRESSIONS@ default -> throw new AssertionError();};
      boolean expected=!isAirplane&&(mode==1?!wifi:(subId==1&&(mode==3||data)));
      if(actual!=expected)throw new AssertionError();
      trials++;
    }
    System.out.println("PASS same source expressions for initial and observer refresh; "+trials+" synthetic mode/state combinations");
  }
}
'''.replace('@EXPRESSIONS@',parts)
with tempfile.TemporaryDirectory(dir=HERE) as d:
    env=dict(os.environ,JAVA_TOOL_OPTIONS='-XX:-UsePerfData -Djava.io.tmpdir='+d)
    (Path(d)/'Route.java').write_text(fixture,encoding='utf8')
    subprocess.run(['javac','--release','17','Route.java'],cwd=d,env=env,check=True)
    subprocess.run(['java','-cp','.','Route'],cwd=d,env=env,check=True)
