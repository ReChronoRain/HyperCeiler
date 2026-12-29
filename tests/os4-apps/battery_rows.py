#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Run real battery preference setup and fallback methods against in-memory Kotlin doubles."""
import os
from pathlib import Path
import re
import subprocess
import tempfile

source = Path(__file__).resolve().parents[2] / 'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/securitycenter/battery/MoreBatteryInfoNew.kt'
src = source.read_text('utf-8')


def section(start, end):
    pos = src.index('    private fun ' + start + '(')
    return src[pos:src.index('    private fun ' + end + '(', pos)]


def method(name):
    pos = src.index('    private fun ' + name + '(')
    return src[pos:src.index('\n    }', pos)+6] + '\n'


constants = '\n'.join(re.findall('^    private const val (?:METHOD_\\w+|\\w+_KEY|CAPACITY_EMPTY_TEXT) = ".*"', src, re.M))
prefs = '\n'.join(re.findall('^    private var (?:\\w+Preference|batteryContext|batteryInfoCategory|batteryFragment|rowConfiguration): .*', src, re.M))
setup = section('captureBatteryPreferences', 'refreshDynamicBatteryRows') + method('clearCapturedPreferences')
labels = sorted(set(re.findall(r'R\.string\.(\w+)', setup)))
assert len(labels) == 11
ids = '\n'.join(f'const val {key} = {idx}' for idx, key in enumerate(labels))
helpers = method('readRawCapacity') + method('capacityPercent') + method('readFirstNumber')
helpers += method('resolveCycleCountText') + method('readIntentCycleCount') + method('updateBatteryHealthText')
assert 'getIntProperty(10)' not in src
assert src.count('getSystemService(BatteryManager::class.java)') == 1
fixture = """
import java.lang.reflect.Method
private var currentUpdates: AutoCloseable? = null
private const val TAG = "test"
private const val packageName = "test"
private object XposedLog { fun e(vararg args: Any?) {} }
private data class Configuration(var language: String) {
    constructor(other: Configuration): this(other.language)
}
private class Resources {
    val configuration = Configuration("zh")
    var reads=0
    fun getString(id: Int): String { reads++; return configuration.language+id }
}
private object R { object string {
%IDS%
} }
private class Context
private class Row {
    val props = mutableMapOf<String,Any?>()
}
private var metadata=0
private var failAdd=false
private var initial = mutableMapOf<String,Row>()
private var added = mutableListOf<Row>()
private fun findClassIfExists(name: String): Class<*>? = Row::class.java
private fun newInstance(cls: Class<*>, vararg args: Any?) = Row()
private fun Any.callMethod(name: String, vararg args: Any?): Any? {
    if (name=="requireContext") return Context()
    if (name==METHOD_FIND_PREFERENCE) return initial[args.first()]
    if (name==METHOD_ADD_PREFERENCE) {
        if (failAdd) { failAdd=false; error("transient add failure") }
        added.add(args.first() as Row)
        return true
    }
    check(this is Row)
    if (name==METHOD_GET_TEXT) return props[METHOD_SET_TEXT]
    metadata++
    props[name] = args.first()
    return null
}
private fun screen() {
    clearCapturedPreferences()
    initial=mutableMapOf("preference_key_category_battery_info" to Row(),
        CURRENT_TEMP_KEY to Row(), TODAY_CHARGE_KEY to Row(),
        FIRST_USE_DATE_KEY to Row(), PRODUCTION_DATE_KEY to Row(),
        BATTERY_HEALTH_KEY to Row())
    added.clear()
    captureBatteryPreferences(Any())
}
%CONSTANTS%
%PREFS%
%SETUP%

private object BatteryManager { const val EXTRA_CYCLE_COUNT="android.os.extra.CYCLE_COUNT" }
private class Intent(val cycles: Int, val vendor: Int) {
    fun getIntExtra(name:String, fallback:Int):Int = when(name) {
        BatteryManager.EXTRA_CYCLE_COUNT -> cycles
        "cycle_count" -> vendor
        else -> fallback
    }
}
private val CYCLE_COUNT_PATHS=listOf("cycles")
private val SOH_PATHS=listOf("soh1","soh2")
private var files=mapOf<String,String>()
private var reads=0
private fun readFirstLine(path:String):String? { reads++; return files[path] }
private var official: Any?=null
private fun callDexKitStaticValue(method:Method?): Any?=official
private var miCycles:Int?=null
private fun readMiChargeCycleCount():Int?=miCycles
private var miHealth:Int?=null
private fun readMiChargeSoh():Int?=miHealth
private fun setPreferenceText(pref:Any?, text:String) { pref?.callMethod(METHOD_SET_TEXT,text) }
%HELPERS%

fun main() {
    val res=Resources()
    screen()
    ensureDynamicBatteryPreferences(res)
    check(added.size==11 && added.map { it.props[METHOD_SET_KEY] }.toSet().size==11)
    val action=added.single { it.props[METHOD_SET_CLICKABLE]==true }
    check(action.props[METHOD_SET_ON_PREF_CLICK]===batteryFragment)
    check(action.props[METHOD_SET_KEY]==DAYS_TO_FULL_CHARGE_KEY)
    metadata=0
    res.reads=0
    repeat(5) { ensureDynamicBatteryPreferences(res) }
    println("5 repeated setup passes: setters=$metadata labels=${res.reads} rows=${added.size}")
    check(added.size==11 && metadata==0 && res.reads==0)
    res.configuration.language="en"
    ensureDynamicBatteryPreferences(res)
    check(added.size==11 && res.reads==11 && added.all { (it.props[METHOD_SET_TITLE] as String).startsWith("en") })
    var closed=0
    currentUpdates=AutoCloseable { closed++ }
    screen()
    check(currentUpdates==null && closed==1)
    clearCapturedPreferences()
    check(closed==1)
    screen()
    failAdd=true
    ensureDynamicBatteryPreferences(res)
    check(added.size==10)
    ensureDynamicBatteryPreferences(res)
    check(added.size==11)
    files=mapOf("cycles" to "0", "soh1" to "101", "soh2" to "92", "full" to "4020000")
    check(resolveCycleCountText(Intent(0,31))=="0")
    check(resolveCycleCountText(Intent(-1,31))=="31")
    miCycles=28
    check(resolveCycleCountText(Intent(22,31))=="28" && reads==0)
    miCycles=null
    check(resolveCycleCountText(null)=="0" && reads==1)
    for (invalid in listOf(null,"bad",0, -10L)) {
        official=invalid
        check(readRawCapacity(null,listOf("full"))==4020000L)
    }
    official=4400000L
    reads=0
    check(readRawCapacity(null,listOf("full"))==4400000L && reads==0)
    check(capacityPercent(null,100)==null && capacityPercent(0,100)==null)
    check(capacityPercent(4000,4100)==100 && capacityPercent(4000,3850)==96)
    check(readFirstNumber(SOH_PATHS, maximum=100)==92)
    val health=batteryHealthPreference as Row
    reads=0
    updateBatteryHealthText(null,92)
    check(health.props[METHOD_SET_TEXT]=="92%" && reads==0)
    updateBatteryHealthText(84,null)
    check(health.props[METHOD_SET_TEXT]=="92%" && reads==0)
    health.props.clear()
    miHealth=99
    updateBatteryHealthText(84,null)
    check(health.props[METHOD_SET_TEXT]=="99%" && reads==0)
    files=emptyMap()
    check(resolveCycleCountText(null)==CAPACITY_EMPTY_TEXT)
    println("PASS reconfiguration, failed insertion retry, recreation, cycle count, capacities and health")
}
"""
for key, value in [('IDS', ids), ('CONSTANTS', constants), ('PREFS', prefs), ('SETUP', setup), ('HELPERS', helpers)]:
    fixture = fixture.replace('%'+key+'%', value)

with tempfile.TemporaryDirectory() as tmp:
    kt = Path(tmp)/'Rows.kt'
    jar = Path(tmp)/'rows.jar'
    kt.write_text(fixture, encoding='utf-8')
    subprocess.run([os.environ.get('KOTLINC', 'kotlinc'), '-nowarn', kt, '-include-runtime', '-d', jar], check=True)
    subprocess.run(['java', '-jar', jar], check=True)
