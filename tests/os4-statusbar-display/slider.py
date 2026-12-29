# SPDX-License-Identifier: AGPL-3.0-or-later
"""只编译生产滑杆方法，避免加载任何灯光、配置或硬件操作。"""
from pathlib import Path
import argparse, os, subprocess, tempfile

FILE = Path("library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/systemui/controlcenter/tiles/NewFlashLight.kt")
PRELUDE = """package com.android.systemui.plugins.miui.controlcenter
import java.lang.reflect.Method
import java.lang.reflect.Modifier
interface ToggleSliderBase { fun setValue(value: Int) }
class Child: ToggleSliderBase {
    val values=mutableListOf<Int>()
    override fun setValue(value: Int) {values.add(value)}
}
open class FieldOnly {
    @JvmField var sliderValue=0
    @JvmField val toggleSliders=arrayListOf(Child(),Child())
}
class Broken {
    fun setValue(value: Int): Unit = error("故意失败")
}
class Mixed(@JvmField val toggleSliders:Any?) {@JvmField var sliderValue=0}
class Unusual(val items:List<Child>){fun iterator()=items.iterator()}
class Current: FieldOnly() {
    var calls=0
    fun setValue(value: Int, source: ToggleSliderBase?) {
        calls++
        check(source==null)
        sliderValue=value
        toggleSliders.forEach { if (it!==source) it.setValue(value) }
    }
}
open class Legacy {
    var valueSeen=0
    fun setValue(value: Int, animate: Boolean){check(!animate);valueSeen=value}
}
class Single {var valueSeen=0;fun setValue(value: Int){valueSeen=value}}
class Throwing: Legacy(){fun setValue(value: Int, source: ToggleSliderBase?): Unit = error("故意失败")}
class WrongResult: Legacy(){fun setValue(value: Int, source: ToggleSliderBase?)=1}
class WrongArgument: Legacy(){fun setValue(value: Long, source: ToggleSliderBase?){}}
class WrongSource: Legacy(){fun setValue(value: Int, source: String?){}}
class Static: Legacy(){companion object {@JvmStatic fun setValue(value: Int, source: ToggleSliderBase?){}}}
class Host(@JvmField var mToggleSlidersController: Any?) {
    @JvmField var isUserSliding=false
    @JvmField var mControlValueInitialized=false
}
object XposedLog {
    fun d(tag:String,msg:String) {}
    fun e(tag:String,msg:String,error:Throwable) {}
}
object Fixture {
    val TAG="测试"
    var calls=0
    fun getObjectField(o:Any,key:String): Any? = o.javaClass.getField(key).get(o)
    fun setObjectField(o:Any,key:String,value:Any) = o.javaClass.getField(key).set(o,value)
    fun callMethod(o:Any,key:String,vararg args:Any): Any? {
        calls++
        val types=args.map{when(it){is Int->Integer.TYPE;is Boolean->java.lang.Boolean.TYPE;else->it.javaClass}}.toTypedArray()
        return o.javaClass.getMethod(key,*types).invoke(o,*args)
    }
    fun update(host:Host,n:Int)=setSliderValue(host,n)
"""
CASES = """
}
fun main(){
    val c=Current()
    val host=Host(c)
    val missing=Host(null)
    Fixture.update(missing,20)
    check(!missing.mControlValueInitialized)
    host.isUserSliding=true
    Fixture.update(host,25)
    check(!host.mControlValueInitialized && c.sliderValue==0)
    host.isUserSliding=false
    Fixture.update(host,65)
    Fixture.update(host,45)
    check(host.mControlValueInitialized && c.sliderValue==65 && c.toggleSliders.all{it.values==listOf(65)})
    val attempts=Fixture.calls
    val retry=Host(Any())
    Fixture.update(retry,50)
    val retryable=!retry.mControlValueInitialized
    val single=Single()
    retry.mToggleSlidersController=single
    Fixture.update(retry,35)
    for(old in listOf(Legacy(),Throwing(),Static(),WrongArgument(),WrongResult(),WrongSource())) {
        val h=Host(old)
        Fixture.update(h,20)
        check(h.mControlValueInitialized && old.valueSeen==20)
    }
    val child=FieldOnly()
    Fixture.update(Host(child),80)
    check(child.sliderValue==80 && child.toggleSliders.all{it.values==listOf(80)})
    println("来源方法调用数="+c.calls+"，备用反射调用数="+attempts+"，失败后可重试="+retryable)
    check(c.calls==1 && attempts==0 && retryable && retry.mControlValueInitialized && single.valueSeen==35)
    for(list in listOf(null,emptyList<Any>(),listOf(null),listOf(Broken()),Any())) {
        val unavailable=Host(Mixed(list))
        Fixture.update(unavailable,52)
        check(!unavailable.mControlValueInitialized)
    }
    val healthy=Child()
    val items=arrayListOf<Any>(Broken(),healthy)
    val mixed=Host(Mixed(items))
    Fixture.update(mixed,67)
    check(!mixed.mControlValueInitialized && healthy.values==listOf(67))
    val newChild=Child()
    items[0]=newChild
    Fixture.update(mixed,69)
    check(mixed.mControlValueInitialized && healthy.values==listOf(67,69) && newChild.values==listOf(69))
    val older=Host(Mixed(Unusual(listOf(newChild))))
    Fixture.update(older,18)
    check(older.mControlValueInitialized && newChild.values==listOf(69,18))
    repeat(50){Fixture.update(Host(c),it)}
    check(c.calls==51 && c.sliderValue==49)
    println("通过。双滑杆同步、保护条件、旧签名、拒绝误匹配、抛错回退、空列表、部分失败后重试及旧迭代器")
}
"""
def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("--file", type=Path, default=Path(__file__).resolve().parents[2]/FILE)
    data=parser.parse_args().file.read_text(encoding="utf8")
    start=data.find("    private val sourceSliderSetter")
    if start<0:start=data.index("    private fun setSliderValue")
    end=data.index("\n    }",data.index("    private fun refreshSliders",start))+6
    actual=data[start:end]
    assert actual.count("private fun setSliderValue")==1 and "writeFile" not in actual
    with tempfile.TemporaryDirectory() as loc:
        base=Path(loc)
        src=base/"Test.kt"
        src.write_text(PRELUDE+actual+CASES,encoding="utf8")
        jar=base/"test.jar"
        if os.environ.get("KOTLIN_CP"):
            runtime=os.environ["KOTLIN_CP"]
            compiler=["java","-cp",runtime,"org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
                      "-no-reflect","-no-stdlib","-cp",runtime]
        else:
            compiler=["kotlinc","-include-runtime"]
            runtime=""
        subprocess.run([*compiler,"-nowarn","-jvm-target","17",str(src),"-d",str(jar)],check=True)
        subprocess.run(["java","-cp",str(jar)+(os.pathsep+runtime if runtime else ""),
                        "com.android.systemui.plugins.miui.controlcenter.TestKt"],check=True)
if __name__=="__main__":
    main()
