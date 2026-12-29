# SPDX-License-Identifier: AGPL-3.0-or-later
"""Reproduce the real adapter order and OS4 title packet. Pure JDK 17+, no device."""
import shutil
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

STUBS = {
    'TextView':'''package android.widget; public class TextView {
        public String text; public void setText(CharSequence s){text=s.toString();}
    }''',
    'Drawable':'package android.graphics.drawable; public abstract class Drawable {}',
    'SharedPreferences':'package android.content; public interface SharedPreferences { java.util.Map<String,?> getAll(); }',
    'Cursor':'package android.database; public interface Cursor {}',
    'MatrixCursor':'''package android.database; public class MatrixCursor implements Cursor {
        public MatrixCursor(String[] cols){} public static class RowBuilder {public RowBuilder add(Object v){return this;}}
        public RowBuilder newRow(){return new RowBuilder();} public void setExtras(android.os.Bundle b){}
    }''',
    'Bundle':'''package android.os; public class Bundle {
        public void putInt(String k,int v){} public void putString(String k,String v){}
        public int getInt(String k,int d){return d;}
    }''',
    'Log':'package android.util; public class Log {public static int i(String a,String b){return 0;}}',
    'AndroidLog':'''package com.sevtinge.hyperceiler.common.log;
        public class AndroidLog{public static void e(String a,String b,Exception e){throw new AssertionError(e);}}''',
    'PrefsBridge':'''package com.sevtinge.hyperceiler.common.utils; import java.util.*;
    public class PrefsBridge {
        public static Set<String> stored = new LinkedHashSet<>();
        public static List<Set<String>> writes = new ArrayList<>();
        public static Set<String> getStringSet(String k){return stored;}
        public static void putByApp(String k,Set<String> value){
            if(!"prefs_key_home_title_title_icontitlecustomization".equals(k))throw new AssertionError();
            stored = new LinkedHashSet<>(value);writes.add(new LinkedHashSet<>(stored));
        }
    }''',
    'Trial':'''import com.sevtinge.hyperceiler.model.data.*;
    import static com.sevtinge.hyperceiler.common.utils.PrefsBridge.*;
    import static com.sevtinge.hyperceiler.libhook.provider.HomeLayoutPrefsSnapshot.*;
    import android.widget.TextView;
    import java.util.*;
    public final class Trial {
        static final String PKG="org.demo", K="prefs_key_home_title_title_icontitlecustomization";
        static final String RECORD="org.demo฿A฿Abcde", EXT="org.demo.plus฿A฿Abcde", SUFF="test.org.demo฿Other฿Abcde";
        static final String CONTAINS="org.other฿org.demo฿Abcde", BAD="org.demo฿broken";
        static TextView view;
        static AppEditManager start(String... records){
            stored.clear();writes.clear();Collections.addAll(stored,records);
            return new AppEditManager(K);
        }
        static void bind(AppEditManager m){
            AppData d=new AppData();d.packageName=PKG;d.label="Original";view=new TextView();
            // AppDataAdapter.bind calls updateAppName before setupEditMode.
            String prior=m.getEdit(PKG);
            view.setText(prior.isEmpty()?d.label:prior);
            m.addOrUpdateApp(d,view);
        }
        static String packetTitle(){
            for(String[] entry:customTitles(encodeTitleRecords(stored)))
                if(PKG.equals(entry[0]))return entry[1];
            return "";
        }
        static void need(boolean ok){if(!ok)throw new AssertionError();}
        static void edit(AppEditManager m,String next){m.editCallback("Original",PKG,next);}
        public static void main(String[] argv){
            AppEditManager m=start(RECORD);bind(m);edit(m,"Z");
            need(view.text.equals("Z"));
            System.out.println("first bind records="+stored.size()+" provider="+packetTitle());
            need(stored.size()==1 && packetTitle().equals("Z"));
            m=start(SUFF,CONTAINS);
            need(m.getEdit(PKG).equals(""));
            m=start(RECORD,EXT,SUFF,CONTAINS,BAD);bind(m);edit(m,"Original");
            System.out.println("reset non-target records retained="+stored.size());
            need(stored.equals(Set.of(EXT,SUFF,CONTAINS,BAD)));
            m=start(RECORD,EXT);bind(m);bind(m);edit(m,"Z");
            System.out.println("rebind writes="+writes.size()+" sibling="+stored.contains(EXT));
            need(writes.size()==1 && stored.contains(EXT) && packetTitle().equals("Z"));
            m=start(EXT,RECORD,"org.demo฿C฿Klmno",SUFF,CONTAINS,BAD);bind(m);
            edit(m,"新฿标题");need(packetTitle().equals("新฿标题") && m.getEdit(PKG).equals("新฿标题"));
            need(stored.size()==5 && stored.containsAll(Set.of(EXT,SUFF,CONTAINS,BAD)));
            need(stored.stream().anyMatch(row->row.matches("org[.]demo฿新฿标题฿[a-zA-Z]{5}")));
            edit(m,"Z");need(writes.size()==2 && packetTitle().equals("Z"));
            edit(m,"Original");need(writes.size()==3 && packetTitle().equals("") && view.text.equals("Original"));
            need(stored.equals(Set.of(EXT,SUFF,CONTAINS,BAD)));
            m=start();bind(m);
            m.editCallback("Original",null,"X");m.editCallback("Original",PKG,null);
            m.editCallback("Original","org.unbound","X");need(writes.isEmpty());
            edit(m,"正常");need(stored.size()==1 && packetTitle().equals("正常"));
            System.out.println("PASS exact owner, first bind, rebind, malformed single separator, Unicode, duplicates, reset and no-op");
        }
    }'''
}


def main():
    core = ROOT / 'library/core/src/main/java/com/sevtinge/hyperceiler'
    provider = ROOT / 'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/provider'
    sources = [
        core / 'model/data/AppEditManager.java',
        core / 'model/data/AppData.java',
        core / 'callback/IEditCallback.java',
        provider / 'HomeLayoutPrefsSnapshot.java',
    ]
    with tempfile.TemporaryDirectory() as directory:
        tmp = Path(directory)
        for name, content in STUBS.items():
            (tmp / (name + '.java')).write_text(content, encoding='utf-8')
        for path in sources:
            shutil.copyfile(path, tmp / path.name)
        subprocess.run(['javac', '--release', '17', '-sourcepath', 'empty', '-encoding', 'UTF-8', '-d', '.',
                        *(x.name for x in tmp.glob('*.java'))], cwd=tmp, check=True)
        subprocess.run(['java', '-cp', '.', 'Trial'], cwd=tmp, check=True)


if __name__ == '__main__':
    main()
