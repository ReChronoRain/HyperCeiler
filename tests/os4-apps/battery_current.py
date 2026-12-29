#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Unit and I/O contract of the Kotlin current renderer. Uses real function and synthetic providers only."""
from pathlib import Path
import os,shutil,subprocess,sys,tempfile
SOURCE=Path(__file__).resolve().parents[2]/'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/securitycenter/battery/MoreBatteryInfoNew.kt'
FIXTURE=r'''
import kotlin.math.abs
private class BatteryManager(val sample:Int?) {
    companion object { const val BATTERY_PROPERTY_CURRENT_NOW=2 }
    var calls=0
    fun getIntProperty(id:Int):Int {
        calls++
        check(id==BATTERY_PROPERTY_CURRENT_NOW)
        return sample ?: error("unavailable")
    }
}
private const val CAPACITY_EMPTY_TEXT="--"
private const val BATTERY_SYSFS_DIR="first"
private const val BATTERY_BMS_SYSFS_DIR="second"
private var files=mapOf<String,String?>()
private val reads=mutableListOf<String>()
private fun readFirstLine(path:String):String? {
    reads+=path
    return files[path]
}
%SOURCE%
fun main(){
    var total=0
    var failures=0
    fun test(api:Int?,wanted:String,a:String?="1789000",b:String?="-31000",read:Int=0,missing:Boolean=false) {
        val manager=if(missing)null else BatteryManager(api)
        files=mapOf("first/current_now" to a,"second/current_now" to b)
        reads.clear()
        val result=resolveCurrentNowText(manager)
        total++
        val expected=if(wanted=="--")wanted else wanted+" mA"
        if(result!=expected || manager?.calls?.let{ it!=1 }==true || reads!=files.keys.take(read)) {
           if(failures<5)println("sample=$api desired=$expected actual=$result reads=${reads.size}")
           failures++
        }
    }
    test(5000,"5")
    test(-9999,"-9.999")
    test(1,"0.001")
    test(-1,"-0.001")
    test(0,"0")
    test(10000,"10")
    test(-10000,"-10")
    test(Int.MAX_VALUE,"2147483")
    test(Int.MIN_VALUE+1,"-2147483")
    test(Int.MIN_VALUE,"1789",read=1)
    test(null,"-31",null,read=2)
    test(null,"-89"," -89 ",read=1,missing=true)
    test(null,"--",null,null,read=2)
    test(null,"-31",Int.MIN_VALUE.toString(),read=2)
    test(null,"-31","bad",read=2)
    test(null,"0","0",read=1)
    for(v in -9999..9999){
        val s=if(v<0)"-" else ""
        val f=(abs(v)%1000).toString().padStart(3,'0').trimEnd('0')
        test(v,s+(abs(v)/1000).toString()+if(f.isEmpty())"" else "."+f)
    }
    println("tests=$total failures=$failures")
    check(failures==0)
}
'''
def main():
    src=Path(sys.argv[1]) if len(sys.argv)>1 else SOURCE
    doc=src.read_text('utf8')
    fn=doc[doc.index('    private fun resolveCurrentNowText('):doc.index('    private fun resolveCapacityLevelText(')]
    with tempfile.TemporaryDirectory() as td:
        root=Path(td);kt=root/'Render.kt';jar=root/'check.jar'
        kt.write_text(FIXTURE.replace('%SOURCE%',fn),'utf8')
        compiler=os.environ.get('KOTLINC') or shutil.which('kotlinc')
        if not compiler:raise SystemExit('Place kotlinc on PATH or set KOTLINC')
        subprocess.run([compiler,str(kt),'-include-runtime','-d',str(jar)],check=True)
        raise SystemExit(subprocess.run(['java','-jar',str(jar)]).returncode)
if __name__=='__main__':main()
