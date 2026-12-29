# SPDX-License-Identifier: AGPL-3.0-or-later
"""用 JDK 17 以上版本运行首页内外两层适配器，检查行映射、滚动和迟到的图标回调。"""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile


APP = 'com.sevtinge.hyperceiler'
HOME = APP + '.home'
ADAPTER = HOME + '.adapter'

# 只模拟适配器会触达的平台接口。行数据、缓存命中和回调顺序由用例控制。
STUBS = {
    'androidx.annotation.NonNull': 'public @interface NonNull {}',
    'android.R': 'public class R { public static class id { public static final int title=1,summary=2,icon=3; } }',
    'fan.preference.R': '''public class R {
        public static class layout { public static final int miuix_preference_category_layout=4; }
        public static class id { public static final int text_right=5; }
    }''',
    'fan.appcompat.R': 'public class R { public static class attr { public static final int cardGroupItemForegroundEffect=6; } }',
    APP + '.R': '''public class R {
        public static class dimen { public static final int header_icon_size=7; }
        public static class layout { public static final int miuix_preference_settings_main_layout=8; }
        public static class id { public static final int arrow_right=9,hyperos_runtime_label=10,various=11,system_framework=12; }
        public static class drawable {
            public static final int settings_preference_category_bg_no_title=13,
                settings_preference_category_bg_first=14,settings_preference_category_bg=15;
        }
    }''',
    'android.content.Context': '''import android.content.res.*;
    public class Context {
        public Resources getResources(){return new Resources();}
        public Resources.Theme getTheme(){return new Resources.Theme();}
    }''',
    'android.content.res.Resources': '''public class Resources {
        public int getDimensionPixelSize(int id){return 48;}
        public static class Theme {public TypedArray obtainStyledAttributes(int[] ids){return new TypedArray();}}
    }''',
    'android.content.res.TypedArray': '''public class TypedArray {
        public android.graphics.drawable.Drawable getDrawable(int i){return null;}
        public void recycle(){}
    }''',
    'android.text.TextUtils': '''public class TextUtils {
        public static boolean isEmpty(CharSequence s){return s==null||s.length()==0;}
    }''',
    'android.graphics.Bitmap': '''public class Bitmap {
        public enum Config {ARGB_8888}
        public static Bitmap createBitmap(int w,int h,Config c){throw new AssertionError();}
        public int getByteCount(){return 0;}
    }''',
    'android.graphics.Canvas': '''public class Canvas {
        public Canvas(Bitmap b){} public int getWidth(){return 0;} public int getHeight(){return 0;}
    }''',
    'android.graphics.drawable.Drawable': '''public class Drawable {
        public void setBounds(int a,int b,int c,int d){} public void draw(android.graphics.Canvas c){}
    }''',
    'android.graphics.drawable.BitmapDrawable': 'public class BitmapDrawable extends Drawable {}',
    'androidx.collection.LruCache': '''public class LruCache<K,V> {
        public LruCache(int n){} protected int sizeOf(K k,V v){return 1;}
        public V get(K k){return null;} public V put(K k,V v){throw new AssertionError();}
    }''',
    'android.view.View': '''import android.content.Context;
    import android.widget.*;
    public class View {
        public static final int VISIBLE=0,INVISIBLE=4,GONE=8;
        public interface OnClickListener {void onClick(View v);}
        private OnClickListener click;
        private int visibility;
        private Object tag;
        public int writes;
        public ViewGroup.LayoutParams params=new ViewGroup.MarginLayoutParams();
        private final Context context=new Context();
        public Context getContext(){return context;}
        public Object getParent(){return null;}
        public void setTag(Object t){tag=t;}
        public Object getTag(){return tag;}
        public void setOnClickListener(OnClickListener c){click=c;}
        public void performClick(){click.onClick(this);}
        public void setVisibility(int v){visibility=v;}
        public int getVisibility(){return visibility;}
        public void setEnabled(boolean b){}
        public void setImportantForAccessibility(int n){}
        public void setBackgroundResource(int n){}
        public void setForeground(android.graphics.drawable.Drawable d){}
        public ViewGroup.LayoutParams getLayoutParams(){return params;}
        public void setLayoutParams(ViewGroup.LayoutParams p){params=p;writes++;}
        @SuppressWarnings("unchecked")
        public <T extends View> T findViewById(int id){
            return (T)(id==android.R.id.icon||id==com.sevtinge.hyperceiler.R.id.arrow_right
                ? new ImageView() : new TextView());
        }
    }''',
    'android.view.ViewGroup': '''public class ViewGroup extends View {
        public static class LayoutParams {}
        public static class MarginLayoutParams extends LayoutParams {
            public int topMargin=7,bottomMargin=11,leftMargin=13,rightMargin=17;
        }
    }''',
    'android.view.LayoutInflater': '''public class LayoutInflater {
        public static LayoutInflater from(android.content.Context c){return new LayoutInflater();}
        public View inflate(int id,ViewGroup parent,boolean attach){return new View();}
    }''',
    'android.widget.LinearLayout': 'public class LinearLayout extends android.view.ViewGroup {public void setMinimumWidth(int w){}}',
    'android.widget.TextView': '''public class TextView extends android.view.View {
        private CharSequence text;
        public void setText(CharSequence s){text=s;} public CharSequence getText(){return text;}
    }''',
    'android.widget.ImageView': '''import android.graphics.drawable.Drawable;
    public class ImageView extends android.view.View {
        public enum ScaleType {FIT_XY}
        private Drawable drawable;
        public void setMaxHeight(int h){} public void setScaleType(ScaleType s){}
        public void setImageBitmap(android.graphics.Bitmap b){}
        public void setImageResource(int id){drawable=null;}
        public void setImageDrawable(Drawable d){drawable=d;} public Drawable getDrawable(){return drawable;}
    }''',
    'androidx.recyclerview.widget.RecyclerView': '''import java.util.*;
    import android.view.*;
    public class RecyclerView extends ViewGroup {
        public static final int NO_POSITION=-1,SCROLL_STATE_IDLE=0,SCROLL_STATE_DRAGGING=1,SCROLL_STATE_SETTLING=2;
        public final List<ViewHolder> children=new ArrayList<>();
        public final List<OnScrollListener> listeners=new ArrayList<>();
        public static abstract class OnScrollListener {public abstract void onScrollStateChanged(RecyclerView rv,int state);}
        public void addOnScrollListener(OnScrollListener l){listeners.add(l);}
        public void removeOnScrollListener(OnScrollListener l){if(!listeners.remove(l))throw new AssertionError();}
        public void scroll(int state){for(var l:listeners)l.onScrollStateChanged(this,state);}
        public int getChildCount(){return children.size();}
        public View getChildAt(int i){return children.get(i).itemView;}
        public ViewHolder getChildViewHolder(View v){
            for(var h:children)if(h.itemView==v)return h;
            throw new AssertionError();
        }
        public static class ViewHolder {
            public final View itemView;
            public int position=NO_POSITION;
            public boolean recyclable=true;
            public ViewHolder(View v){itemView=Objects.requireNonNull(v);}
            public int getBindingAdapterPosition(){return position;}
            public void setIsRecyclable(boolean value){recyclable=value;}
        }
        public static abstract class Adapter<T extends ViewHolder> {
            public boolean stable;
            public int attached,detached,mounted,recycled;
            public final List<String> events=new ArrayList<>();
            public abstract int getItemCount();
            public abstract int getItemViewType(int pos);
            public abstract long getItemId(int pos);
            public abstract T onCreateViewHolder(ViewGroup parent,int type);
            public abstract void onBindViewHolder(T row,int pos);
            public void setHasStableIds(boolean value){stable=value;}
            public void notifyDataSetChanged(){events.add("刷新");}
            public void notifyItemInserted(int pos){events.add("增"+pos);}
            public void notifyItemRemoved(int pos){events.add("删"+pos);}
            public void onAttachedToRecyclerView(RecyclerView list){attached++;}
            public void onDetachedFromRecyclerView(RecyclerView list){detached++;}
            public void onViewAttachedToWindow(T holder){mounted++;}
            public void onViewRecycled(T holder){recycled++;}
        }
    }''',
    'fan.recyclerview.card.CardGroupAdapter': '''import androidx.recyclerview.widget.RecyclerView;
    public abstract class CardGroupAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        public int bindings;
        public abstract int getItemViewGroup(int position);
        public abstract void setHasStableIds();
        public void setNeedItemPressEffect(boolean b){}
        public void onBindViewHolder(RecyclerView.ViewHolder row,int pos){bindings++;}
    }''',
    HOME + '.Header': '''import android.content.res.Resources;
    public class Header {
        public int groupId,iconRes;
        public final int id;
        public String fragment,summary;
        public Object intent;
        public Header(int key,int group,String pkg){
            id=key;groupId=group;summary=pkg;
            if(pkg!=null){fragment="详情";iconRes=1;}
        }
        public int hashCode(){return id;}
        public CharSequence getTitle(Resources r){return "原题"+id;}
        public CharSequence getSummary(Resources r){return summary;}
    }''',
    HOME + '.base.BasePreferenceFragment': '''import android.content.Context;
    import com.sevtinge.hyperceiler.home.Header;
    public class BasePreferenceFragment {
        public int index=-1;
        public Header clicked;
        public Context getThemedContext(){return null;} public Context getContext(){return new Context();}
        public void onHeaderClick(Header h,int pos){clicked=h;index=pos;}
    }''',
    HOME + '.HomePageHeaderHelper': '''import android.content.Context;
    public class HomePageHeaderHelper {
        public static int created;
        public static Context last;
        public static android.view.View createCantSeeAppsGuideView(Context c){
            created++;last=c;return new android.view.View();
        }
    }''',
    HOME + '.IconTitleLoader': '''import android.content.Context;
    import android.graphics.drawable.Drawable;
    import java.util.*;
    public class IconTitleLoader {
        public record AppInfo(Drawable icon,CharSequence label,boolean hyperOsRuntime){}
        public interface LoadCallback {void onReady(AppInfo value);}
        public static final List<String> requests=new ArrayList<>();
        public static final List<LoadCallback> waiting=new ArrayList<>();
        public static final Map<String,AppInfo> cached=new HashMap<>();
        public static AppInfo getCached(Context c,String key,int size){return cached.get(key);}
        public static void load(Context c,String key,int size,LoadCallback cb){
            requests.add(key);waiting.add(cb);
        }
        public static void reset(){requests.clear();waiting.clear();cached.clear();}
    }''',
}


CHECK = '''import java.util.*;
import android.view.*;
import android.widget.LinearLayout;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.RecyclerView.ViewHolder;
import static androidx.recyclerview.widget.RecyclerView.*;
import com.sevtinge.hyperceiler.home.*;
import com.sevtinge.hyperceiler.home.base.BasePreferenceFragment;
import com.sevtinge.hyperceiler.home.adapter.HeaderAdapter.HeaderViewHolder;
import static com.sevtinge.hyperceiler.home.IconTitleLoader.*;

public final class Check {
    final List<Header> data = new ArrayList<>();
    final BasePreferenceFragment page = new BasePreferenceFragment();
    final HeaderAdapter base = new HeaderAdapter(page, data);
    final ProxyHeaderViewAdapter proxy = new ProxyHeaderViewAdapter(base);
    final RecyclerView list = new RecyclerView();

    Check() {
        reset();
        HomePageHeaderHelper.created = 0;
    }

    void bind(ViewHolder holder, int index) {
        holder.position = index;
        proxy.onBindViewHolder(holder, index);
    }

    ViewHolder row(int index) {
        var holder = proxy.onCreateViewHolder(list, proxy.getItemViewType(index));
        bind(holder, index);
        return holder;
    }

    void empty() {
        proxy.setHeader(null);
        proxy.setFooterVisible(false);
        assert proxy.getItemCount() == 0 && proxy.events.isEmpty();
        proxy.setFooterVisible(true);
        proxy.setFooterVisible(true);
        assert proxy.events.equals(List.of("增0"));
        assert proxy.getItemCount() == 1;
        long id = proxy.getItemId(0);
        int type = proxy.getItemViewType(0);
        assert id != -1 && proxy.getItemViewGroup(0) == Integer.MIN_VALUE;
        assert HomePageHeaderHelper.created == 0;
        var footer = row(0);
        bind(footer, 0);
        assert HomePageHeaderHelper.created == 1 && HomePageHeaderHelper.last == list.getContext();
        assert footer.itemView.writes == 1 && proxy.bindings == 2;
        var params = (ViewGroup.MarginLayoutParams) footer.itemView.params;
        assert params.topMargin == 0 && params.bottomMargin == 0;
        assert params.leftMargin == 13 && params.rightMargin == 17;

        proxy.setHeader(new LinearLayout());
        assert proxy.getItemCount() == 2;
        assert proxy.getItemId(1) == id && proxy.getItemViewType(1) == type;
        proxy.setHeader(null);
        proxy.setHeader(null);
        assert proxy.getItemId(0) == id;
        proxy.setFooterVisible(false);
        proxy.setFooterVisible(false);
        assert proxy.getItemCount() == 0;
        assert proxy.events.equals(List.of("增0","增0","删0","删0"));
    }

    void mapping() {
        var original = List.of(new Header(Integer.MIN_VALUE, 2, null),
            new Header(256, 5, "甲"), new Header(Integer.MAX_VALUE, 5, "乙"));
        data.addAll(original);
        var head = new LinearLayout();
        proxy.setHeader(head);
        proxy.setHeader(head);
        proxy.setFooterVisible(true);
        proxy.setFooterVisible(true);
        assert proxy.events.equals(List.of("增0","增4"));
        assert proxy.stable && proxy.getItemCount() == 5;
        var first = row(0);
        assert first.itemView == head && !first.recyclable && proxy.getHeader() == head;
        assert proxy.getItemViewGroup(0) == Integer.MIN_VALUE;
        long headId = proxy.getItemId(0), tailId = proxy.getItemId(4);
        assert headId != tailId && headId < Integer.MIN_VALUE && tailId < Integer.MIN_VALUE;
        for (int i = 0; i < data.size(); i++) {
            var item = data.get(i);
            assert proxy.getItemViewType(i+1) == base.getItemViewType(i);
            assert proxy.getItemId(i+1) == item.hashCode();
            assert proxy.getItemViewGroup(i+1) == item.groupId;
            var cell = (HeaderViewHolder) row(i+1);
            assert cell.itemView.writes == 0 && cell.title.getText().equals("原题"+item.id);
            cell.itemView.performClick();
            assert page.clicked == item && page.index == i;
        }
        assert HomePageHeaderHelper.created == 0;
        var replacement = new LinearLayout();
        proxy.setHeader(replacement);
        assert row(0).itemView == replacement && proxy.getItemId(0) == headId;
        proxy.setHeader(null);
        assert proxy.getItemCount() == 4 && proxy.getItemId(3) == tailId;
        var category = row(0);
        assert category.itemView.writes == 1;
        category.itemView.params = new ViewGroup.LayoutParams();
        bind(category, 0);
        assert category.itemView.writes == 1;
        row(1).itemView.performClick();
        assert page.index == 1 && page.clicked == data.get(1);
        proxy.setFooterVisible(false);
        assert proxy.events.equals(List.of("增0","增4","刷新","删0","删3"));
        data.clear();
        assert proxy.getItemCount() == 0;
        data.addAll(original);
        proxy.setHeader(head);
        proxy.setFooterVisible(true);
        assert proxy.getItemCount() == 5 && proxy.getItemId(4) == tailId;
        assert proxy.getItemId(1) == Integer.MIN_VALUE && proxy.getItemViewGroup(1) == 2;
    }

    AppInfo result(String title) {
        return new AppInfo(new android.graphics.drawable.Drawable(), title, true);
    }

    void scroll() {
        data.addAll(List.of(new Header(21,1,"甲"), new Header(22,1,"乙"), new Header(23,1,"丙")));
        cached.put("丙", result("命中"));
        proxy.setHeader(new LinearLayout());
        proxy.setFooterVisible(true);
        proxy.onAttachedToRecyclerView(list);
        assert list.listeners.size() == 1 && proxy.attached == 1 && base.attached == 1;
        list.scroll(SCROLL_STATE_SETTLING);
        var head = row(0);
        var visible = (HeaderViewHolder) row(1);
        var prefetch = (HeaderViewHolder) row(2);
        var hit = (HeaderViewHolder) row(3);
        var tail = row(4);
        list.children.addAll(List.of(head, visible, hit, tail));
        proxy.onViewAttachedToWindow(visible);
        assert requests.isEmpty() && hit.title.getText().equals("命中");
        list.scroll(SCROLL_STATE_IDLE);
        list.scroll(SCROLL_STATE_IDLE);
        assert requests.equals(List.of("甲"));
        proxy.onViewAttachedToWindow(prefetch);
        proxy.onViewAttachedToWindow(prefetch);
        assert requests.equals(List.of("甲","乙")) && proxy.mounted == 3;

        // 固定行跳过内部回收。普通行回收后即使位置仍然有效也要忽略迟到结果。
        proxy.onViewRecycled(head);
        proxy.onViewRecycled(tail);
        assert proxy.recycled == 2 && base.recycled == 0;
        proxy.onViewRecycled(visible);
        assert proxy.recycled == 3 && base.recycled == 1;
        waiting.get(0).onReady(result("迟到"));
        waiting.get(1).onReady(result("当前"));
        assert visible.title.getText().equals("原题21") && prefetch.title.getText().equals("当前");

        list.scroll(SCROLL_STATE_SETTLING);
        bind(visible, 1);
        bind(prefetch, 2);
        proxy.onViewRecycled(prefetch);
        list.scroll(SCROLL_STATE_DRAGGING);
        proxy.onViewAttachedToWindow(prefetch);
        assert requests.equals(List.of("甲","乙","甲"));
        list.scroll(SCROLL_STATE_SETTLING);
        proxy.onDetachedFromRecyclerView(list);
        assert list.listeners.isEmpty() && base.detached == 1 && proxy.detached == 1;
        var next = new RecyclerView();
        proxy.onAttachedToRecyclerView(next);
        bind(visible, 2);
        assert requests.equals(List.of("甲","乙","甲","乙")) && next.listeners.size() == 1;
        waiting.get(2).onReady(result("旧绑定"));
        assert visible.title.getText().equals("原题22");
        visible.position = NO_POSITION;
        waiting.get(3).onReady(result("失效"));
        assert visible.title.getText().equals("原题22");
        proxy.onDetachedFromRecyclerView(next);
        assert next.listeners.isEmpty();
    }

    public static void main(String[] args) {
        new Check().empty();
        new Check().mapping();
        new Check().scroll();
        System.out.println("首页适配器主机回归通过，覆盖空列表、页首、末项、位置与标识、滚动、挂载、回收和迟到回调。");
    }
}
'''


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source', type=Path, default=Path(__file__).resolve().parents[2])
    args = parser.parse_args()
    src = args.source.resolve() / 'app/src/main/java' / ADAPTER.replace('.', '/')
    with tempfile.TemporaryDirectory(prefix='hc-rows-') as tmp:
        work = Path(tmp).resolve()
        files = [src / 'HeaderAdapter.java', src / 'ProxyHeaderViewAdapter.java']
        for name, body in {**STUBS, ADAPTER + '.Check': CHECK}.items():
            package, _, cls = name.rpartition('.')
            path = work / package.replace('.', '/') / (cls + '.java')
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(f'package {package};\n{body}', encoding='utf-8')
            files.append(path)
        env = dict(os.environ, JAVA_TOOL_OPTIONS='-XX:-UsePerfData -Duser.home=. -Djava.io.tmpdir=.')
        subprocess.run(['javac', '--release', '17', '-encoding', 'UTF-8', '-d', '.', *files],
                       cwd=work, env=env, check=True, timeout=60)
        subprocess.run(['java', '-ea', '-cp', '.', ADAPTER + '.Check'],
                       cwd=work, env=env, check=True, timeout=30)


if __name__ == '__main__':
    main()
