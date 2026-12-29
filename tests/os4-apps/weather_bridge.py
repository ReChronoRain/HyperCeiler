#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""JVM-only Weather registration lifecycle. Run python -B weather_bridge.py with JDK 21+."""
from pathlib import Path
import os
import subprocess
import tempfile
from run import JAVA, SRC, HERE

bin_dir = Path(os.environ["JAVA_HOME"]) / "bin" if os.getenv("JAVA_HOME") else None
def jdk(name):
    path = bin_dir / (name + (".exe" if os.name=="nt" else "")) if bin_dir else None
    return path if path and path.is_file() else name

FILES = ["rules/weather/WeatherNativeBridgeOS4.java", "rules/weather/WeatherNativeEndpointOS4.java",
         "rules/weather/WeatherPrefObserverOS4.java", "rules/weather/WeatherDisplayLevelOS4.java",
         "base/FrameworkHookGate.java", "provider/WeatherPrefsSnapshot.java"]
stubs = dict(JAVA)
stubs["android.util.Log"] = """
    public static final java.util.concurrent.atomic.AtomicInteger count = new java.util.concurrent.atomic.AtomicInteger();
    public static final java.util.List<String> events = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
    public static int d(String tag,String event) {
        if (!tag.equals("HCWeather")) throw new AssertionError(tag);
        events.add(event);
        return count.incrementAndGet();
    }
"""
stubs["android.os.Parcel"] = """
    private int position = 7;
    public int extra;
    public boolean invalid;
    public final java.nio.ByteBuffer bytes = java.nio.ByteBuffer.allocate(48).order(java.nio.ByteOrder.LITTLE_ENDIAN);
    public int dataPosition(){return position;}
    public void enforceInterface(String name){
        if (!"android.view.IWindowManager".equals(name)) throw new AssertionError();
        position++;
        if (invalid) throw new SecurityException("synthetic descriptor error");
    }
    public int dataAvail(){return extra;}
    public void setDataPosition(int n){position=n; bytes.position(n);}
    public void setDataSize(int n){if(n!=0) throw new AssertionError(); bytes.clear();}
    public void writeInt(int n){bytes.putInt(n);}
    public void writeLong(long n){bytes.putLong(n);}
"""
stubs["android.os.Looper"] = " public static Looper getMainLooper(){return new Looper();}"
stubs["android.os.Handler"] = """
    private static final java.util.Queue<Runnable> pending = new java.util.ArrayDeque<>();
    public Handler(Looper main){}
    public boolean post(Runnable action){return pending.add(action);}
    public void removeCallbacks(Runnable action){pending.removeIf(r -> r==action);}
    public static void drain(){while(!pending.isEmpty()) pending.remove().run();}
    public static int count(){return pending.size();}
"""
stubs["android.content.SharedPreferences"] += """
    public interface OnSharedPreferenceChangeListener {
        void onSharedPreferenceChanged(SharedPreferences p,String key);
    }
    public final java.util.List<OnSharedPreferenceChangeListener> callbacks = new java.util.ArrayList<>();
    public boolean fail;
    public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener f){
        if(fail) throw new UnsupportedOperationException();
        callbacks.add(f);
    }
    public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener f){
        if(!callbacks.remove(f)) throw new AssertionError("stale listener");
    }
    public void changed(String key){
        for(var listener:java.util.List.copyOf(callbacks)) listener.onSharedPreferenceChanged(this,key);
    }
"""
stubs["com.sevtinge.hyperceiler.common.utils.PrefsBridge"] = """
    public static final java.util.Map<String,Object> prefs = new java.util.HashMap<>();
    public static final android.content.SharedPreferences remote = new android.content.SharedPreferences();
    public static android.content.SharedPreferences current = remote;
    public static boolean failRead;
    public static android.content.SharedPreferences getSharedPreferences(){return current;}
    public static java.util.Map<String,?> getAll(){
        if(failRead) throw new IllegalStateException("read unavailable");
        return current==null ? java.util.Map.of() : new java.util.TreeMap<>(prefs);
    }
"""
stubs["io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam"] = """
 private Object result;
 private Object[] args;
 public HookParam(Object[] args,Object result){this.args=args; this.result=result;}
 public boolean getHasThrowable(){return false;}
 public boolean isSkipped(){return false;}
 public Object[] getArgs(){return args;}
 public Object getResult(){return result;}
 public void setResult(Object result){this.result=result;}
"""
stubs["io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook"] = """
 public void before(io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam p){}
 public void after(io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam p){}
"""
stubs["com.sevtinge.hyperceiler.libhook.base.BaseHook"] = """
 public static final java.util.Map<String,io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook> slots = new java.util.HashMap<>();
 public static final java.util.List<Runnable> cleanup = new java.util.ArrayList<>();
 public static void registerHotReloadCleanup(Runnable runnable){cleanup.add(runnable);}
 public void init(){}
 public static Object findAndHookMethod(String cls,String method,Object...args){
   var hook=(io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook)args[args.length-1];
   if(slots.putIfAbsent(cls+"."+method,hook)!=null) throw new AssertionError("duplicate registration");
   return hook;
 }
 public static void clear(){for(var task:cleanup.reversed()) task.run(); cleanup.clear(); slots.clear();}
 public void debugCallbackError(String name,Throwable error){
    if(!(error instanceof UnsupportedOperationException || error instanceof IllegalStateException))
        throw new AssertionError(name,error);
 }
"""

def test_build(folder, debug):
    out = Path(folder)
    stubs["com.sevtinge.hyperceiler.libhook.BuildConfig"] = f"public static final boolean DEBUG={str(debug).lower()};"
    for name,body in stubs.items():
        package,cls = name.rsplit(".",1)
        (out/(cls.split()[0]+".java")).write_text(f"package {package}; public class {cls} {{\n{body}\n}}",encoding="utf8")
    sources = [SRC/f for f in FILES]
    subprocess.run([jdk("javac"),"--release","21","-encoding","UTF-8","-d",out,
                    *out.glob("*.java"),HERE/"WeatherBridgeTest.java",*sources],check=True)
    subprocess.run([jdk("java"),"-ea","-cp",out,
                    "com.sevtinge.hyperceiler.libhook.rules.weather.WeatherBridgeTest", str(debug).lower()],check=True)

for debug in (True, False):
    with tempfile.TemporaryDirectory() as folder:
        test_build(folder, debug)
