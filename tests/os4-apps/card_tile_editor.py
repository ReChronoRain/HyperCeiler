# SPDX-License-Identifier: AGPL-3.0-or-later
"""Run the real card preference and both real binding callbacks on a host JVM."""
from pathlib import Path
import subprocess
import tempfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2] / 'library/core/src/main'
BASE = 'com.sevtinge.hyperceiler.'
EDITOR = BASE + 'hooker.systemui.prefs'
ADAPTER = BASE + 'model.adapter.'
CHIPS = ET.parse(ROOT / 'res/values/arrays_app.xml').findall("./string-array[@name='card_tile_list']/item")
TILES = ','.join(f'"{i.text}"' for i in CHIPS)
STUBS = {
    'android.R': 'public class R { public static class id { public static int list=1; } }',
    'android.util.AttributeSet': 'public interface AttributeSet {}',
    'android.text.TextUtils': 'public class TextUtils {public static boolean isEmpty(String s){return s==null||s.isEmpty();}}',
    'android.content.Context': '''public class Context {
        public Context getResources(){return this;}
        public String[] getStringArray(int id){return new String[]{%s};}
    }''' % TILES,
    'android.view.View': '''public class View {
        public static final int VISIBLE=0, GONE=8;
        public int state;
        public android.content.Context getContext(){return new android.content.Context();}
        public void setClickable(boolean v){} public void setFocusable(boolean v){}
        public void setLongClickable(boolean v){} public void setPressed(boolean v){}
        public void setOnTouchListener(Object v){} public void setForeground(Object v){}
        public void setVisibility(int v){state=v;}
        public <T> T findViewById(int k){return null;}
    }''',
    'androidx.annotation.NonNull': 'public @interface NonNull {}',
    'androidx.annotation.Nullable': 'public @interface Nullable {}',
    'androidx.preference.Preference': '''public class Preference {
        public Preference(android.content.Context c,android.util.AttributeSet a,int s){}
        public void setLayoutResource(int i){} public void setSelectable(boolean b){}
        public android.content.Context getContext(){return new android.content.Context();}
        public void onBindViewHolder(PreferenceViewHolder h){}
        public void onDependencyChanged(Preference d,boolean b){} public void onDetached(){}
    }''',
    'androidx.preference.PreferenceViewHolder': '''public class PreferenceViewHolder {
        public android.view.View itemView;
    }''',
    'fan.preference.PreferenceStyle': '''public interface PreferenceStyle {
        boolean isCardStyleEnabled(); boolean isTouchAnimationEnable();
    }''',
    'androidx.recyclerview.widget.GridLayoutManager': '''public class GridLayoutManager {
        public GridLayoutManager(Object c,int n){}
    }''',
    'androidx.recyclerview.widget.RecyclerView': '''public class RecyclerView extends android.view.View {
        public static final int NO_POSITION=-1;
        public int helpers;
        public static class ViewHolder {
            public int position;
            public int getBindingAdapterPosition(){return position;}
        }
        public abstract static class Adapter<T> {
            public abstract void onBindViewHolder(T h,int p);
            public void notifyDataSetChanged(){}
            public int moves; public void notifyItemMoved(int a,int b){moves++;}
        }
        Adapter adapter;
        public void setAdapter(Adapter a){adapter=a;} public Adapter getAdapter(){return adapter;}
        public void setLayoutManager(GridLayoutManager g){} public void setNestedScrollingEnabled(boolean b){}
    }''',
    'androidx.recyclerview.widget.ItemTouchHelper': '''public class ItemTouchHelper {
        public static final int UP=1,DOWN=2,START=4,END=8;
        private RecyclerView view;
        public ItemTouchHelper(Callback c){}
        public void attachToRecyclerView(RecyclerView v){
            if(view!=null)view.helpers--;view=v;if(v!=null)v.helpers++;
        }
        public abstract static class Callback {
            public int makeMovementFlags(int d,int s){return d;}
            public abstract int getMovementFlags(RecyclerView v,RecyclerView.ViewHolder h);
            public abstract boolean onMove(RecyclerView v,RecyclerView.ViewHolder a,RecyclerView.ViewHolder b);
            public abstract void onSwiped(RecyclerView.ViewHolder h,int d);
        }
    }''',
    BASE + 'core.R': '''public class R {
        public static class array{public static int card_tile_list;}
        public static class layout{public static int preference_card_tile;}
        public static class id{public static int card_tile_add_list=2;}
    }''',
    BASE + 'common.utils.PrefsBridge': '''public class PrefsBridge {
        public static boolean enabled=true;
        public static String value="";public static int saves;
        public static String getString(String k,String d){return value;}
        public static boolean getBoolean(String k,boolean d){return enabled;}
        public static void putByApp(String k,String v){value=v;saves++;}
    }''',
    ADAPTER + 'CardTileBaseAdapter': '''import java.util.List;
        import com.sevtinge.hyperceiler.model.viewholder.CardTileViewHolder;
        public abstract class CardTileBaseAdapter extends androidx.recyclerview.widget.RecyclerView.Adapter<CardTileViewHolder> {
            protected List<String> mData;
            protected OnDataChangeListener onDataChangeListener;
            public CardTileBaseAdapter(List<String> d){mData=d;}
            public interface OnDataChangeListener {void onDataSetChanged(boolean changed,String tile);}
            public void setOnDataChangeListener(OnDataChangeListener l){onDataChangeListener=l;}
            int getCardIcon(Object c,String s){return 0;} String getCardTitle(Object c,String s){return s;}
        }''',
    BASE + 'model.viewholder.CardTileViewHolder': '''public class CardTileViewHolder {
        public final android.view.View itemView=new android.view.View();
        public final Mark mIcon=new Mark(),mTitle=new Mark(),mTileMark=new Mark();
        public interface Change {void changed(Mark m,boolean b);}
        public static class Mark {
            public boolean checked;Change listener;
            public void setChecked(boolean b){
                if(b==checked)return;
                checked=b;if(listener!=null)listener.changed(this,b);
            }
            public void setOnCheckedChangeListener(Change l){listener=l;}
            public void setText(String s){} public void setBackgroundResource(int i){}
        }
    }''',
}

TEST = '''import java.util.*;
import android.view.View;
import androidx.preference.PreferenceViewHolder;
import androidx.recyclerview.widget.RecyclerView;
import com.sevtinge.hyperceiler.model.viewholder.CardTileViewHolder;
import static com.sevtinge.hyperceiler.common.utils.PrefsBridge.*;
public class EditorTest {
    static class Root extends View {
        final RecyclerView active=new RecyclerView(), available=new RecyclerView();
        @SuppressWarnings("unchecked") public <T> T findViewById(int id){return (T)(id==1?active:available);}
    }
    public static void main(String[] args){
        var c=new android.content.Context();
        var editor=new CardTileEditPreference(c);
        var holder=new PreferenceViewHolder();
        var root=new Root();holder.itemView=root;
        var all=List.of(c.getStringArray(0));
        for(int n=0;n<4;n++){
            editor.onBindViewHolder(holder);
            assert editor.mCardData.equals(List.of("wifi","cell")) : "default duplicate on bind "+n;
            assert editor.mAddCardData.equals(all.subList(2,all.size()));
            assert root.active.helpers==1;
        }
        assert saves==0;
        var mark=new CardTileViewHolder();
        editor.mAddCardTileAdapter.onBindViewHolder(mark,0);
        mark.mTileMark.setChecked(true);
        assert value.equals("List_wifi|cell|bt|") && saves==1;
        editor.onBindViewHolder(holder);
        editor.mCardTileAdapter.onBindViewHolder(mark,2);
        mark.mTileMark.setChecked(false);
        assert value.equals("List_wifi|cell|") && saves==2;
        var move=editor.new ItemTouchHelperCallback();
        var src=new RecyclerView.ViewHolder();var dst=new RecyclerView.ViewHolder();
        src.position=-1;dst.position=0;assert !move.onMove(root.active,src,dst);
        src.position=1;dst.position=5;assert !move.onMove(root.active,src,dst);
        dst.position=1;assert !move.onMove(root.active,src,dst);
        dst.position=0;assert !move.onMove(root.available,src,dst);
        assert saves==2 && move.onMove(root.active,src,dst) && saves==3;
        assert value.equals("List_cell|wifi|") && root.active.getAdapter().moves==1;
        value="List_";editor.onBindViewHolder(holder);
        assert editor.mCardData.isEmpty() && editor.mAddCardData.equals(all);
        value="List_bt||cell|bt|vendor_tile|";editor.onBindViewHolder(holder);
        assert editor.mCardData.equals(List.of("bt","cell","vendor_tile"));
        assert editor.mAddCardData.contains("wifi") && !editor.mAddCardData.contains("bt");
        enabled=false;value="";var next=new Root();holder.itemView=next;
        editor.onBindViewHolder(holder);
        assert next.state==View.GONE && next.active.helpers==1 && root.active.helpers==0;
        assert editor.mCardData.equals(List.of("wifi","cell")) && saves==3;
        editor.onDependencyChanged(null,false);assert next.state==View.VISIBLE;
        editor.onDetached();assert next.active.helpers==0;
        System.out.println("PASS card tile binding, selection, saved order, empty list, stale positions, detach");
    }
}
'''

def main():
    with tempfile.TemporaryDirectory() as path:
        out = Path(path)
        files = []
        for name, body in {**STUBS, EDITOR + '.EditorTest': TEST}.items():
            p = out / (name.replace('.', '/') + '.java')
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_text('package ' + name.rsplit('.', 1)[0] + ';\n' + body, encoding='utf8')
            files.append(p)
        for name in (EDITOR + '.CardTileEditPreference', ADAPTER + 'CardTileAdapter', ADAPTER + 'CardTileAddAdapter'):
            files.append(ROOT / 'java' / (name.replace('.', '/') + '.java'))
        subprocess.run(['javac', '--release', '17', '-encoding', 'UTF-8', '-d', out, *files], check=True)
        subprocess.run(['java', '-ea', '-cp', out, EDITOR + '.EditorTest'], check=True)

if __name__ == '__main__':
    main()
