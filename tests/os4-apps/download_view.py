# SPDX-License-Identifier: AGPL-3.0-or-later
"""在主机上使用固定的空白下载任务核对显示与复用，不连接网络。"""
from pathlib import Path as P
import subprocess
import tempfile
stubs={}
def stub(pkg,cls,s):
    stubs[cls+'.java']='package '+pkg+';\n'+s+'\n'
dex='org.luckypray.dexkit.'
hc='com.sevtinge.hyperceiler.'
for part in ('Class','Method','Field'):
    n='Find'+part
    stub(dex+'query',n,f'''public class {n} {{
    public static {n} create(){{return new {n}();}}
    public {n} matcher(Object x){{return this;}}
    public {n} excludePackages(String... x){{return this;}}
}}''')
    n=part+'Matcher'
    s=f'public class {n} {{\n    public static {n} create(){{return new {n}();}}\n'
    for query in ['usingStrings','usingEqStrings','usingNumbers','declaredClass','paramTypes','returnType','type','addReadMethod','name','addWriteMethod','paramCount','modifiers']:
        s+=f'    public {n} {query}(Object... x){{return this;}}\n'
    stub(dex+'query.matchers',n,s+'}')
stub('android.os','Looper','''public final class Looper {
    static final Looper main=new Looper();
    public static boolean active=true;
    public static Looper getMainLooper(){return main;}
    public static Looper myLooper(){return active?main:null;}
}''')
stub('android.text','TextUtils','''public class TextUtils{public enum TruncateAt {END,MIDDLE}}''')
stub('android.content.res','Resources','''public final class Resources {
    public static int lookups;
    public String pkg="com.android.providers.downloads.ui";
    public int getIdentifier(String name,String kind,String owner) {
        lookups++;if(!owner.equals(pkg)||!kind.equals("id"))return 0;
        return switch(name){case "from_layout" -> 3; case "from_uri" -> 4; case "from_label" -> 5; case "from_content" -> 6;default -> 0;};
    }
}''')
stub('android.view','View','''import android.content.res.Resources;
public class View {
    public boolean shown=true;
    public final Resources res=new Resources();
    public final java.util.Map<Integer,View> ids=new java.util.HashMap<>();
    public Resources getResources(){return res;}
    public View findViewById(int id){return ids.get(id);}
    public static final int VISIBLE=0; public int getVisibility(){return shown?VISIBLE:8;}
}''')
stub('android.widget','TextView','''import android.text.TextUtils.TruncateAt;
public class TextView extends android.view.View {
    public int writes,max=1,lines,styles;public String current="from fixture";
    public boolean compact=true;public TruncateAt ell=TruncateAt.MIDDLE;
    public boolean isSingleLine(){return compact;}
    public TruncateAt getEllipsize(){return ell;}
    public void setEllipsize(TruncateAt x){ell=x;styles++;}
    public void setSingleLine(boolean y){lines++;compact=y;max=y?1:Integer.MAX_VALUE;}
    public int getMaxLines(){return max;}
    public void setText(CharSequence text){current=text.toString();writes++;}
    public CharSequence getText(){return current;}
}''')
stub(hc+'libhook.base','BaseHook','''import java.lang.reflect.*;
import java.util.function.Function;
import android.view.View;
import android.widget.TextView;
public abstract class BaseHook {
    public static class Task {
        public String uri="https://example.invalid/file", description="fixture", source="example.app";
        public int number=0;
        public static String common="unused";
    }
    public static class Screen {
        public View root=new View(),row=new View();
        public TextView link=new TextView(),label=new TextView(),copy=new TextView();
        public Task task;
        public Screen(){root.ids.put(3,row);row.ids.put(4,link);row.ids.put(5,label);row.ids.put(6,copy);}
        public static void staticBind(Task item){} public int nonVoid(Task item){return 1;}
        public void bind(Task item){this.task=item;}
        public View getView(){return root;}
    }
    public static final class Bridge {
        public Bridge findField(Object matcher){return this;}
        public Bridge findMethod(Object matcher){return this;}
        public Bridge findClass(Object matcher){return this;}
        public Object singleOrNull(){return null;}
    }
    public interface Chain {
        Object getThisObject();Object getArg(int i); Object proceed() throws Throwable;
    }
    public interface Callback {Object call(Chain chain)throws Throwable;}
    public static Callback callback;
    public static String method="bind",fail="",url="uri",bound="task";
    public abstract void init();protected abstract boolean initDexKit();protected abstract boolean useDexKit();
    public static void chain(Method m,Callback c){callback=c;}
    @SuppressWarnings("unchecked")
    public <T> T requiredMember(String key, Function<Bridge,Object> query){
        query.apply(new Bridge());if(fail.equals(key))return null;
        try{return (T)switch(key){
            case "DownloadInfo"->Task.class;
            case "ShowTaskDetailMatcher"->Screen.class.getMethod(method,Task.class);
            case "DownloadBoundTask"->Screen.class.getField(bound);
            case "DownloadBoundUrl"->Task.class.getField(url);
            default ->throw new AssertionError();
        };}catch(Exception e){throw new AssertionError(e);}
    }
}''')
stub('fixtures','Check','''import com.sevtinge.hyperceiler.libhook.rules.downloadsui.AlwaysShowDownloadLink;
import com.sevtinge.hyperceiler.libhook.base.BaseHook.*;
import android.widget.TextView;
import android.text.TextUtils.TruncateAt;
public class Check extends AlwaysShowDownloadLink {
    static int checks;
    static void need(boolean ok){if(!ok)throw new AssertionError("检查未通过，序号 "+checks);checks++;}
    static void apply(Screen s,Task t,Task current,Throwable error)throws Throwable {
        String before=t.uri,desc=t.description,src=t.source;
        int[] calls={0};
        Object token=new Object();
        Object result=callback.call(new Chain(){
            public Object getThisObject(){return s;}
            public Object getArg(int i){need(i==0);return t;}
            public Object proceed()throws Throwable{
                calls[0]++;need(before==t.uri&&desc==t.description&&src==t.source);
                if(error!=null)throw error;
                s.bind(current);return token;
            }
        });
        need(result==token&&calls[0]==1&&s.task==current);
        need(before==t.uri&&desc==t.description&&src==t.source);
        need(s.copy.writes==0&&s.label.writes==0);
    }
    static void unchanged(Screen s,Task task)throws Throwable{
        apply(s,task,task,null);need(s.link.writes==0&&s.link.compact);
    }
    public static void main(String[] unused)throws Throwable{
        for(String name:new String[]{"DownloadInfo","ShowTaskDetailMatcher","DownloadBoundUrl","DownloadBoundTask"}){
            fail=name;need(!new Check().initDexKit());
        }
        fail="";for(String bad:new String[]{"common","number"}){url=bad;need(!new Check().initDexKit());}
        url="uri";bound="root";need(!new Check().initDexKit());bound="task";
        Check hook=new Check();need(hook.initDexKit()&&hook.useDexKit());hook.init();
        for(String address:new String[]{"https://example.invalid/path?q=x","http://example.invalid","HTTPS://example.invalid/"+"a".repeat(512)}){
            Screen s=new Screen();Task t=new Task();t.uri=address;
            apply(s,t,t,null);
            need(s.link.current.equals(address)&&!s.link.compact&&s.link.ell==null&&s.link.writes==1);
            apply(s,t,t,null);need(s.link.writes==1&&!s.link.compact);
            Task other=new Task();other.uri="content://example.invalid/demo";
            s.link.current="from fixture";apply(s,other,other,null);
            need(s.link.writes==1&&s.link.compact&&s.link.ell==TruncateAt.MIDDLE);
            need(s.link.current.equals("from fixture"));
        }
        for(String address:new String[]{null,"","file:///demo","content://example.invalid/demo","data:text/plain,example","https://no host","https://sample@example.invalid/file","/no-scheme"}){
            Task t=new Task();t.uri=address;unchanged(new Screen(),t);
        }
        Task t=new Task();
        for(int i:new int[]{4,5,6}){
            Screen s=new Screen();s.row.ids.remove(i);unchanged(s,t);
        }
        Screen s=new Screen();s.link.shown=false;unchanged(s,t);
        s=new Screen();s.root.res.pkg="org.example.invalid";unchanged(s,t);
        s=new Screen();s.root=null;unchanged(s,t);
        s=new Screen();s.link.ell=TruncateAt.END;unchanged(s,t);
        s=new Screen();s.row.shown=false;unchanged(s,t);
        s=new Screen();s.root.shown=false;unchanged(s,t);
        s=new Screen();s.link=new TextView(){};s.row.ids.put(4,s.link);apply(s,t,t,null);
        need(s.link.current.equals(t.uri)&&s.link.writes==1&&!s.link.compact);
        s=new Screen();apply(s,t,new Task(),null);need(s.link.writes==0);
        android.os.Looper.active=false;unchanged(new Screen(),t);android.os.Looper.active=true;
        Throwable e=new Error();s=new Screen();
        try{apply(s,t,t,e);throw new AssertionError();}catch(Throwable x){need(x==e&&s.link.writes==0);}
        // 连续绑定时仍要核对对象身份，不能重新写入相同文字或反复更改布局。
        s=new Screen();t=new Task();
        android.content.res.Resources.lookups=0;
        for(int n=0;n<100;n++)apply(s,t,t,null);
        System.out.println("连续绑定一百次，资源解析 "+android.content.res.Resources.lookups+
            " 次，单行及省略设置各 "+s.link.lines+"、"+s.link.styles+" 次，文字写入 "+s.link.writes+" 次");
        need(s.link.writes==1&&s.link.lines==1&&s.link.styles==1);
        need(android.content.res.Resources.lookups==4);
        // 相同控件绑定另一条普通下载，文字应更新，样式不用切换。
        t.uri="https://example.invalid/second";apply(s,t,t,null);
        need(s.link.current.equals(t.uri)&&s.link.writes==2&&s.link.lines==1&&s.link.styles==1);
        for(String bad:new String[]{"staticBind","nonVoid"}){
            method=bad;need(!new Check().initDexKit());
        }
        method="bind";
        for(int n=0;n<8;n++){
            s=new Screen();t=new Task();apply(s,t,t,null);
            Task next=new Task();s.link.current="新样本";
            switch(n){
                case 0->next.uri="https://no host";
                case 1->next.uri="content://example.invalid/demo";
                case 2->next.uri="https://test@example.invalid/file";
                case 3->next=new Task(){};
                case 4->s.row.shown=false;
                case 5->s.link.shown=false;
                case 6->s.root.shown=false;
                case 7->s.row.ids.remove(6);
            }
            apply(s,next,next,null);
            need(s.link.writes==1&&s.link.current.equals("新样本")&&s.link.compact);
            need(s.link.ell==TruncateAt.MIDDLE&&s.link.max==1&&s.link.lines==2&&s.link.styles==2);
        }
        // 原厂改变显示方式后不抢写，不把其他任务的迟到回调套给当前页面。
        s=new Screen();apply(s,t,t,null);
        s.link.max=3;s.link.current="原厂";apply(s,t,t,null);
        need(s.link.max==3&&s.link.current.equals("原厂")&&s.link.lines==1);
        s=new Screen();s.link.max=2;unchanged(s,t);
        s=new Screen();s.root.res.pkg="其他";unchanged(s,t);
        s.root.res.pkg="com.android.providers.downloads.ui";apply(s,t,t,null);
        need(s.link.current.equals(t.uri)&&!s.link.compact);
        s=new Screen();s.link.current=t.uri;apply(s,t,t,null);
        need(s.link.writes==0&&!s.link.compact);
        System.out.println("通过 "+checks+" 项下载详情显示检查");
    }
}''')

def main():
    import argparse
    p=argparse.ArgumentParser()
    p.add_argument('--source-root',type=P,default=P(__file__).resolve().parents[2])
    real=p.parse_args().source_root.resolve()/'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/downloadsui/AlwaysShowDownloadLink.java'
    src=real.read_text('utf8')
    for forbidden in ('XposedLog','setObjectField','setVisibility(','setOnClickListener','getClipboard','setPrimaryClip'):
        if forbidden in src:raise AssertionError('检测到改写原任务、记录日志或更改交互')
    with tempfile.TemporaryDirectory(prefix='download-view-') as d:
        root=P(d)
        for name,data in stubs.items():(root/name).write_text(data,'utf8')
        subprocess.run(['javac','--release','17','-encoding','UTF-8','-d',root,*stubs,real],cwd=root,check=True,timeout=40)
        subprocess.run(['java','-Dstdout.encoding=UTF-8','-cp',root,'fixtures.Check'],cwd=root,check=True,timeout=20)
if __name__=='__main__':main()
