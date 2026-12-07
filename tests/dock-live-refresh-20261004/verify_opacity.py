"""Exercise the production cursor builder with deterministic preference/cursor adapters."""
from pathlib import Path
import os,subprocess,tempfile
root=Path(__file__).resolve().parents[2]
source=(root/'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/provider/SharedPrefsProvider.java').read_text(encoding='utf8')
def block(start):
    at=source.index(start);end=source.index('{',at);depth=1;i=end+1
    while depth:
        depth+=(source[i]=='{')-(source[i]=='}');i+=1
    return source[at:i]
keys=source[source.index('private static final String[][] DOCK_GEOMETRY_KEYS'):source.index('    @Override',source.index('private static final String[][] DOCK_GEOMETRY_KEYS'))]
code='''import java.util.*;
public class OpacityProviderTest {
static final String PREF_KEY_PREFIX="prefs_key_", KIND_BOOLEAN="b",KIND_INT="i",KIND_STRING="s";
static class FakePrefs extends HashMap<String,Object>{
 boolean contains(String k){return containsKey(k);} int getInt(String k,int d){return contains(k)?(Integer)get(k):d;}
 boolean getBoolean(String k,boolean d){return contains(k)?(Boolean)get(k):d;}
 String getString(String k,String d){return contains(k)?(String)get(k):d;}
}
static class Cursor {String[] columns;List<Object> row=new ArrayList<>();}
static class MatrixCursor extends Cursor {MatrixCursor(String[] c){columns=c;}
 class RowBuilder {void add(Object v){row.add(v);}} RowBuilder newRow(){return new RowBuilder();}}
FakePrefs prefs=new FakePrefs();
'''+keys+block('private Cursor dockGeometryCursor(')+'''
static void check(boolean b){if(!b)throw new AssertionError();}
public static void main(String[] args){var p=new OpacityProviderTest();
 String[] extended={"bg_opacity"};
 String[] legacy={"xiaoheizi_enabled","xiaoheizi_rage","bg_opacity"};
 p.prefs.put("prefs_key_home_layout_xiaoheizi_enable",true);
 p.prefs.put("prefs_key_home_layout_xiaoheizi_rage",true);
 var legacyCursor=p.dockGeometryCursor(legacy);
 check(legacyCursor.columns.length==11&&legacyCursor.columns[10].equals("bg_opacity"));
 check(legacyCursor.row.get(8).equals(0)&&legacyCursor.row.get(9).equals(0)&&legacyCursor.row.get(10).equals(100));
 check(p.dockGeometryCursor(null).columns.length==8);
 check(p.dockGeometryCursor(new String[]{"xiaoheizi_enabled"}).columns.length==9);
 check(p.dockGeometryCursor(new String[]{"xiaoheizi_enabled","xiaoheizi_rage"}).columns.length==10);
 check(p.dockGeometryCursor(extended).row.get(8).equals(100));
 for(int n:new int[]{0,50,100,-5,105}){
  p.prefs.put("prefs_key_home_dock_bg_opacity",n);var c=p.dockGeometryCursor(extended);
  check(c.columns.length==9&&c.row.size()==9&&c.columns[8].equals("bg_opacity"));
  check(c.row.get(8).equals(Math.clamp(n,0,100)));
 }
 p.prefs.put("prefs_key_home_dock_bg_opacity","bad");check(p.dockGeometryCursor(extended).row.get(8).equals(100));
 p.prefs.clear();check(p.dockGeometryCursor(extended).row.get(8).equals(100));
 System.out.println("DOCK_OPACITY PASS: legacy cursor shapes, default/reset, bounds, malformed preferences");
}}
'''
jdk=Path(os.environ['JAVA_HOME'])/'bin'
with tempfile.TemporaryDirectory(prefix='hc-opacity-') as directory:
    out=Path(directory);f=out/'OpacityProviderTest.java';f.write_text(code,encoding='utf8')
    subprocess.run([str(jdk/'javac.exe'),'-d',str(out),str(f)],check=True)
    subprocess.run([str(jdk/'java.exe'),'-ea','-cp',str(out),'OpacityProviderTest'],check=True)
