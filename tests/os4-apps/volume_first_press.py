#!/usr/bin/env python3
"""通过真实注册的回调做离线对照。需要 Python 3 和 JDK 17 以上，不访问设备。"""
from pathlib import Path
import argparse
import subprocess
import tempfile

parser = argparse.ArgumentParser()
parser.add_argument('--source', type=Path, help='指定候选 VolumeFirstPress.java')
parser.add_argument('--compare', type=Path, help='可选，指定优化前的同名文件')
args = parser.parse_args()
source = args.source or (Path(__file__).resolve().parents[2] /
    'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/systemframework/volume/VolumeFirstPress.java')

stubs = {
'AudioManager': '''package android.media;
public final class AudioManager { public static final int STREAM_MUSIC = 3; }
''',
'IMethodHook': '''package io.github.lingqiqi5211.ezhooktool.xposed.java;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
public interface IMethodHook { void after(HookParam p); }
''',
'HookParam': '''package io.github.lingqiqi5211.ezhooktool.xposed.common;
public final class HookParam {
    public Object[] args;
    public Object self, result;
    public Throwable error;
    public int writes;
    public Object[] getArgs(){return args;}
    public Object getThisObject(){return self;}
    public Throwable getThrowable(){return error;}
    public Object getResult(){return result;}
    // 与生产调用参数的后置阶段一致，写结果会清除原异常。
    public void setResult(Object value){writes++; error=null; result=value;}
}
''',
'BaseHook': '''package com.sevtinge.hyperceiler.libhook.base;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
public abstract class BaseHook {
    public static class Box { public Object mController; }
    public static IMethodHook callback;
    public static int reads;
    public abstract void init();
    public Class<?> findClassIfExists(String name){
        if(!"com.android.server.audio.AudioService$VolumeController".equals(name))throw new AssertionError();
        return Box.class;
    }
    public void findAndHookMethod(Class<?> owner,String name,Class<?> a,Class<?> b,Class<?> c,IMethodHook hook){
        if(callback!=null||owner!=Box.class||!"suppressAdjustment".equals(name)||
            a!=int.class||b!=int.class||c!=boolean.class)throw new AssertionError();
        callback=hook;
    }
    public static Object getObjectField(Object o,String key){
        if(!"mController".equals(key))throw new AssertionError();
        reads++;
        try{return o.getClass().getField(key).get(o);}
        catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
    }
}
''',
'Check': '''import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.rules.systemframework.volume.VolumeFirstPress;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
public final class Check {
    static boolean old;
    static int calls, writes;
    static StringBuilder trace = new StringBuilder();
    static void check(boolean ok){if(!ok)throw new AssertionError("第 "+calls+" 项不符");}
    static boolean test(int stream,int flags,boolean mute,boolean present,Object input,boolean error){
        calls++;
        BaseHook.Box receiver=new BaseHook.Box();
        if(present)receiver.mController=new Object();
        HookParam p=new HookParam();
        p.self=receiver; p.args=new Object[]{stream,flags,mute};
        Throwable fault=error?new IllegalArgumentException():null;
        p.result=input; p.error=fault;
        int before=BaseHook.reads;
        BaseHook.callback.after(p);
        boolean target=stream==3&&!mute;
        boolean skip=!old&&!error&&input==Boolean.FALSE;
        boolean replace=target&&present;
        // 输出按原语义独立校验；仅工作次数受优化影响。
        check(p.result==(replace?Boolean.FALSE:input));
        check(p.error==(replace?null:fault));
        check(BaseHook.reads-before==(target&&!skip?1:0));
        check(p.writes==(replace&&!skip?1:0));
        writes+=p.writes;
        trace.append(p.result==Boolean.FALSE?'F':p.result==Boolean.TRUE?'T':p.result==null?'N':'X');
        trace.append(p.error==null?'0':'1');
        return Boolean.TRUE.equals(p.result);
    }
    static void report(String label){
        System.out.println(label+" "+calls+" "+BaseHook.reads+" "+writes);
        calls=0; BaseHook.reads=0; writes=0;
    }
    public static void main(String[] args){
        old=args.length>0;
        new VolumeFirstPress().init();
        // 普通、静音、铃声、无控制器、面板已显示，含额外的真初值保护对照。
        for(int repeat=0;repeat<2;repeat++){
            int mask=0, guard=0;
            for(int i=0;i<5;i++){
                if(test(i==2?2:3,1,i==1,i!=3,i==0,false))mask|=1<<i;
                if(test(i==2?2:3,1,i==1,i!=3,true,false))guard|=1<<i;
            }
            check(mask==0&&guard==14);
        }
        report("回放");
        boolean[] bits={false,true};
        for(int stream:new int[]{-1,2,3,4}) for(int flag:new int[]{0,1,65537})
            for(boolean mute:bits) for(boolean controller:bits)
                for(Object input:new Object[]{Boolean.TRUE,Boolean.FALSE,null,new Object()})
                    for(boolean fault:bits)test(stream,flag,mute,controller,input,fault);
        report("交叉");
        // 非目标不读取任何字段；正常真值和异常仍经过原反射路径，反射错误不得吞掉。
        for(boolean fault:bits){
            HookParam p=new HookParam();
            p.self=new Object();p.args=new Object[]{3,1,false};
            p.result=fault?Boolean.FALSE:Boolean.TRUE;
            p.error=fault?new IllegalStateException():null;
            try{BaseHook.callback.after(p);throw new AssertionError();}
            catch(IllegalStateException expected){check(expected.getCause() instanceof NoSuchFieldException&&p.writes==0);}
        }
        check(BaseHook.reads==2);
        System.out.println(trace);
    }
}
'''}

def run(file, baseline):
    with tempfile.TemporaryDirectory() as name:
        d = Path(name)
        for cls, java in stubs.items():
            (d/(cls+'.java')).write_text(java,encoding='utf8')
        subprocess.run(['javac','--release','17','-encoding','UTF-8','-d',d,
                        *sorted(d.glob('*.java')),file.resolve()],check=True,timeout=45)
        out = subprocess.run(['java','-Dfile.encoding=UTF-8','-cp',d,'Check',*(['old'] if baseline else [])],
                             encoding='utf8',stdout=subprocess.PIPE,check=True,timeout=20)
    first, matrix, trace = out.stdout.splitlines()
    print(('原版' if baseline else '候选') + '（调用、反射、写入）',first,matrix)
    return trace

prior = run(args.compare, True) if args.compare else None
trace = run(source, False)
if prior is not None and prior != trace:
    raise AssertionError('同输入的结果或异常不一致')
print('回放和交叉组合通过，已核对空值、异常、非目标与反射错误。')
