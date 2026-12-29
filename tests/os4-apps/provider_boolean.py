# SPDX-License-Identifier: AGPL-3.0-or-later
"""Exercise the actual provider and observer boolean readers against AppSettingsStore. JDK 17+."""
from pathlib import Path
import argparse
import os
import subprocess
import tempfile


HERE = Path(__file__).resolve().parent
ROOT = next((p for p in HERE.parents if (p/'app/src/main/java/fan/provider').is_dir()), None)


def method(source, name):
    start = source.index(name)
    depth = 0
    for i in range(source.index('{',start),len(source)):
        if source[i]=='{':
            depth += 1
        elif source[i]=='}':
            depth -= 1
            if not depth:
                return source[start:i+1]
    raise AssertionError(name)


HARNESS = '''
public class Case {
    static class ContentResolver {}
    static class Context {}
    static class Uri {}
    static String value;
    static class Settings {
        String getString(ContentResolver c,String key){return value;}
        @PARSE@
        @GET@
    }
    static class SettingsLiveData<T> {
        interface Fetcher<T>{T fetch(String key,T fallback);}
        T result;
        SettingsLiveData(Context ctx,Uri uri,String key,T def,Fetcher<T> f){result=f.fetch(key,def);}
        static String queryRawValue(Context c,Uri u,String k,String def){return value;}
        @LIVE@
    }
    static class AppSettingsStore {
        @interface Nullable {}
        static class TextUtils {static boolean isEmpty(String s){return s==null||s.isEmpty();}}
        static class PrefsBridge {static boolean getBoolean(String k,boolean d){return d;}}
        static String getGlobalString(Context c,String k){return value;}
        static void putGlobalString(Context c,String k,String v){}
        @STORE@
    }
    public static void main(String[] args){
        int count=0;
        for(String input:new String[]{"1","0","true","True","TRUE","false","False",null,""," 1 ","01","2","yes"," true "}){
            for(boolean def:new boolean[]{true,false}){
                value=input;
                boolean initial=AppSettingsStore.getBoolean(null,"settings_float_nav","prefs_key_settings_float_nav",def);
                boolean read=new Settings().getBoolean(null,"settings_float_nav",def);
                boolean live=SettingsLiveData.getBoolean(null,null,"settings_float_nav",def).result;
                boolean expected=input==null?def:"1".equals(input)||Boolean.parseBoolean(input);
                // AppSettingsStore treats an empty string as absent. Provider fallback semantics stay unchanged.
                if(read!=expected||live!=expected||(!"".equals(input)&&initial!=expected))
                    throw new AssertionError("input="+input+" store="+initial+" direct="+read+" live="+live);
                count++;
            }
        }
        System.out.println("PASS "+count+" cases: initial, direct and LiveData reads of numeric 1 agree; old fallback semantics intact");
    }
}
'''


def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('--root',type=Path,default=ROOT)
    parser.add_argument('--candidate',type=Path)
    args=parser.parse_args()
    assert args.root,'Provide --root /path/to/HyperCeiler'
    base=args.candidate or args.root/'app/src/main/java/fan/provider'
    settings=(base/'Settings.java').read_text('utf8')
    observer=(base/'SettingsLiveData.java').read_text('utf8')
    store=(args.root/'library/common/src/main/java/com/sevtinge/hyperceiler/common/utils/AppSettingsStore.java').read_text('utf8')
    text=HARNESS.replace('@GET@',method(settings,'public boolean getBoolean('))
    text=text.replace('@LIVE@',method(observer,'public static SettingsLiveData<Boolean> getBoolean('))
    text=text.replace('@STORE@',method(store,'private static boolean getBoolean('))
    parser_name='static boolean parseBoolean('
    text=text.replace('@PARSE@',method(settings,parser_name) if parser_name in settings else '')
    with tempfile.TemporaryDirectory(dir=HERE) as tmp:
        env=dict(os.environ,JAVA_TOOL_OPTIONS='-XX:-UsePerfData -Djava.io.tmpdir='+tmp)
        (Path(tmp)/'Case.java').write_text(text,encoding='utf8')
        subprocess.run(['javac','--release','17','-encoding','UTF-8','Case.java'],cwd=tmp,env=env,check=True)
        return subprocess.run(['java','-cp','.','Case'],cwd=tmp,env=env).returncode


if __name__=='__main__':
    raise SystemExit(main())
