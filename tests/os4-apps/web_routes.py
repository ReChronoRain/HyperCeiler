#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""搜索和互传的实际 Kotlin 回调对照。用同目录 voiceassist_web.py 的安卓桩，不读取设备或用户数据。"""
import argparse
import os
from pathlib import Path
import runpy
import subprocess
import tempfile


EXTRA = {
    'Hooks.kt': '''
package io.github.lingqiqi5211.ezhooktool.xposed.dsl
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import java.lang.reflect.Method
typealias Callback = (HookParam) -> Unit
val hooks = mutableListOf<Triple<Method, String, Callback>>()
class Hook(private val m: Method) {
    fun before(block: Callback) { hooks.add(Triple(m, "before", block)) }
    fun after(block: Callback) { hooks.add(Triple(m, "after", block)) }
}
fun Method.createHook(body: Hook.() -> Unit) { Hook(this).body() }
''',
    'Param.kt': '''
package io.github.lingqiqi5211.ezhooktool.xposed.common
class HookParam(val args: Array<Any?>, initial: Any? = null, val hasThrowable: Boolean = false,
                val isSkipped: Boolean = false, val thisObject: Any? = null) {
    var updates = 0
    var result: Any? = initial
        set(value) { field = value; updates++ }
}
''',
    'HookInterface.kt': '''
package io.github.lingqiqi5211.ezhooktool.xposed.java
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
interface IMethodHook { fun before(param: HookParam) }
''',
    'Context.kt': '''
package io.github.lingqiqi5211.ezhooktool.xposed
object EzXposed { val appContextOrNull: android.content.Context? = null }
''',
    'Graphics.kt': '''
package android.graphics.drawable
class Drawable
''',
    'BaseHook.kt': '''
package com.sevtinge.hyperceiler.libhook.base
import java.lang.reflect.Method
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook

class Tag {
    fun oldSearch() {}
    fun newSearch() {}
    fun oldShare() {}
    fun newShare() {}
}
class Received {
    fun a() = "browser"
    fun i() = "com.android.browser"
    fun g() = "https://example.invalid/"
    fun l() = ""
}
open class BaseHook {
    companion object {
        var old = false
        var modern = false
        var alternate = false
        var ambiguous = false
    }
    open fun useDexKit() = true
    open fun initDexKit() = true
    open fun init() {}
    fun findClassIfExists(name: String): Class<*>? =
        if (name == "com.miui.mishare.tap.TapRecvData") Received::class.java else null
    fun hookAllMethods(type: Class<*>, name: String, hook: IMethodHook) {}
    fun optionalMember(key: String, block: (Bridge) -> Method?): Method? {
        // 旧版查不到新签名，原查询键已缓存为未命中。仅升级模块时宿主版本不会变化。
        if (key == "buildReceiveIntent" || key == "startFullSearch") return null
        return block(Bridge())
    }
}
class Bridge {
    var declaredClass = ""
    var name = ""
    var returnType = ""
    val text = mutableSetOf<String>()
    var types = listOf<String?>()
    fun matcher(block: Bridge.() -> Unit) = block()
    fun addUsingString(value: String) { text.add(value) }
    fun addInvoke(value: String) {}
    fun paramTypes(vararg p: String?) { types = p.toList() }
    fun findMethod(block: Bridge.() -> Unit): List<Method> {
        val q = Bridge().apply(block)
        val context = "android.content.Context"
        val intent = "android.content.Intent"
        val str = "java.lang.String"
        val map = "java.util.HashMap"
        val recv = "com.miui.mishare.tap.TapRecvData"
        val file = "com.miui.mishare.file.FileInfo[]"
        val task = "com.miui.mishare.MiShareTask"
        val full = "com.android.browser.fullsearch.FullSearchActivity"
        val found = mutableListOf<Method>()
        fun offer(id: String, ret: String, params: List<String>, strings: Set<String>) {
            if (ret != q.returnType || q.types.size != params.size || !strings.containsAll(q.text)) return
            if (params.indices.any { q.types[it] != null && q.types[it] != params[it] }) return
            val m = Tag::class.java.getDeclaredMethod(id)
            found.add(m)
            if (BaseHook.ambiguous) found.add(m)
        }
        if (BaseHook.old) {
            offer("oldSearch", "void", listOf(context, intent, str, map), setOf(full, "urlTemp"))
            offer("oldShare", intent, listOf(context, file, recv, "boolean", "boolean"),
                  setOf("IntentBuilder", "open one file!"))
        }
        if (BaseHook.modern) {
            // 本机的五参转发器没有构造请求所用的字符串。
            offer("oldShare", intent, listOf(context, file, recv, "boolean", "boolean"), emptySet())
            offer("newSearch", "void", listOf(context, intent, str, str, map),
                  setOf(full, "urlTemp", "search_query"))
            offer("newShare", intent, listOf(context, file, recv, task, "boolean", "boolean"),
                  setOf("IntentBuilder", "open one file!"))
        }
        if (BaseHook.alternate) {
            offer("newSearch", "void", listOf(context, intent, str, str, map), setOf(full, "urlTemp"))
            offer("newShare", intent, listOf(context, file, recv, str, "boolean", "boolean"),
                  setOf("IntentBuilder", "open one file!"))
        }
        return found
    }
}
''',
    'App.kt': '''
package android.app
import android.content.Context
import android.content.pm.PackageManager
class Notification(val extras: android.os.Bundle?, val contentIntent: PendingIntent?)
class PendingIntent
class NotificationManager { fun notify(tag: String?, id: Int, value: Notification) {} }
class Activity : Context(PackageManager())
class Instrumentation
object SearchManager { const val QUERY = "query" }
''',
    'Verify.kt': '''
import com.sevtinge.hyperceiler.libhook.rules.quicksearchbox.OpenSearchesInDefaultBrowser as search
import com.sevtinge.hyperceiler.libhook.rules.mishare.OpenLinksInDefaultBrowser as share
import com.sevtinge.hyperceiler.libhook.base.*
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.*
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import android.content.*
import android.net.Uri

const val addr = "https://example.invalid/a?q=hello#abc"
const val mi = "com.android.browser"
val ctx = Context(android.content.pm.PackageManager())

fun page() = Intent(Intent.ACTION_VIEW, Uri.parse(addr)).setFlags(0x10000000)
fun install(old: Boolean, modern: Boolean, ambiguous: Boolean = false): Map<String, Callback> {
    hooks.clear()
    BaseHook.old = old
    BaseHook.modern = modern
    BaseHook.alternate = true
    BaseHook.ambiguous = ambiguous
    check(search.initDexKit() && share.initDexKit())
    search.init()
    share.init()
    val tags = hooks.filter { it.first.declaringClass == Tag::class.java }
    val expected = when {
        ambiguous -> emptyList()
        old -> listOf("oldSearch", "oldShare")
        modern -> listOf("newSearch", "newShare")
        else -> emptyList()
    }
    check(tags.map { it.first.name } == expected) { "入口选择不符，预期 $expected" }
    if (expected.isNotEmpty()) check(tags.map { it.second } == listOf("before","after"))
    return tags.associate { it.first.name to it.third }
}
fun main() {
    install(false,false)
    install(false,true,true)
    install(true,true)
    for (old in listOf(true,false)) {
        val route = install(old,!old)
        val full = route.getValue(if (old) "oldSearch" else "newSearch")
        val receive = route.getValue(if (old) "oldShare" else "newShare")
        fun query(i: Intent, address: String = addr): HookParam {
            val params = if (old) arrayOf<Any?>(ctx,i,address,hashMapOf<String,String>())
                         else arrayOf<Any?>(ctx,i,address,"示例",hashMapOf<String,String>())
            ctx.calls = 0
            return HookParam(params).also(full)
        }
        fun message(i: Intent?, files: Any? = null, failure: Boolean = false, skipped: Boolean = false): HookParam {
            val params = if (old) arrayOf<Any?>(ctx,files,Received(),false,false)
                         else arrayOf<Any?>(ctx,files,Received(),null,false,false)
            return HookParam(params,i,failure,skipped).also(receive)
        }
        for (orig in listOf(page(),page().setPackage(mi))) {
            check(query(orig).updates == 1 && ctx.calls == 1)
            check(ctx.target?.data.toString() == addr && ctx.target?.getPackage() == "example.reader")
            val recv = message(orig, emptyArray<Any>())
            check(recv.updates == 1 && (recv.result as Intent).data.toString() == addr)
            check((recv.result as Intent).flags == orig.flags && orig.categories == null)
            ctx.reject = true
            check(query(orig).updates == 0 && ctx.calls == 1)
            ctx.reject = false
            ctx.packageManager.available = false
            check(query(orig).updates == 0 && ctx.calls == 0)
            check(message(orig).updates == 0)
            ctx.packageManager.available = true
        }
        check(message(page(),arrayOf(Any())).updates == 0) { "不能改写文件传输" }
        check(message(page(),Any()).updates == 0)
        check(message(page(),failure=true).updates == 0)
        check(message(page(),skipped=true).updates == 0)
        check(message(null).updates == if (old) 1 else 0)
        val hint = page().apply { extras = android.os.Bundle("isAppleDevice" to false) }
        val handled = message(hint)
        check(handled.updates == 1 && (handled.result as Intent).extras == null)
        if (!old) check(query(hint).updates == 0 && ctx.calls == 0)
        val negative = listOf(
            page().apply { extras = android.os.Bundle("headers" to "example") },
            page().apply { extras = android.os.Bundle(Intent.EXTRA_REFERRER_NAME to "source") },
            page().apply { extras = android.os.Bundle("isAppleDevice" to "false") },
            page().apply { extras = android.os.Bundle("isAppleDevice" to true, "headers" to null) },
            page().apply { action = "send" }, page().apply { type = "text/html" },
            page().apply { clipData = Any() }, page().apply { selector = page() },
            page().setPackage("sample.other"), page().apply { component = ComponentName("sample.other") },
            page().apply { data = Uri.parse("https://demo@example.invalid/") },
            page().apply { data = Uri.parse("content://example.invalid/") },
            page().addCategory("custom")
        ) + listOf(1,2,64,128).map { page().setFlags(it) }
        for (i in negative) {
            check(message(i).updates == 0)
            if (!old) check(query(i,i.data.toString()).updates == 0 && ctx.calls == 0)
        }
        if (!old) {
            check(query(page(),"示例").updates == 0 && ctx.calls == 0)
            check(query(page().apply { data=null }).updates == 0 && ctx.calls == 0)
        }
    }
    println("网页回调通过。新旧匹配、同签名多目标、错误转发器、无目标、回退、文件、异常与非网页均已核验。")
}
''',
}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--root', type=Path, default=Path(__file__).resolve().parents[2])
    parser.add_argument('--fixture', type=Path, help='可选，包含规则源码的单独目录')
    args = parser.parse_args()
    pkg = args.root / 'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook'
    files = [pkg / f for f in (
        'rules/mishare/OpenLinksInDefaultBrowser.kt',
        'rules/quicksearchbox/OpenSearchesInDefaultBrowser.kt',
        'utils/hookapi/tool/BrowserLinks.kt',
    )]
    if args.fixture:
        files = [args.fixture / f.name for f in files]
    stubs = runpy.run_path(str(args.root / 'tests/os4-apps/voiceassist_web.py'))['STUBS']
    stubs.update(EXTRA)
    stubs['Uri.kt'] = stubs['Uri.kt'].replace('companion object {', 'companion object { fun encode(s: String) = java.net.URLEncoder.encode(s, "UTF-8");')
    stubs['Pm.kt'] = stubs['Pm.kt'].replace('getApplicationIcon(name: String) = Any()', 'getApplicationIcon(name: String) = android.graphics.drawable.Drawable()')
    stubs['Intent.kt'] = stubs['Intent.kt'].replace(
        'class Context(val packageManager: PackageManager)', '''
open class Context(val packageManager: PackageManager) {
    var calls = 0
    var target: Intent? = null
    var reject = false
    val classLoader get() = javaClass.classLoader
    fun startActivity(i: Intent) {
        calls++
        target = i
        if (reject) error("模拟没有接收方")
    }
}''').replace('const val ACTION_VIEW', 'const val FLAG_ACTIVITY_NEW_TASK = 0x10000000; const val ACTION_VIEW')
    stubs['Intent.kt'] += '\n'
    stubs['Intent.kt'] = stubs['Intent.kt'].replace('    var type:', '    fun <T> getParcelableExtra(name: String, type: Class<T>): T? = null\n    var type:')
    with tempfile.TemporaryDirectory() as tmp:
        path = Path(tmp)
        for name, data in stubs.items():
            (path / name).write_text(data, encoding='utf8')
        jar = path / 'test.jar'
        subprocess.run([os.environ.get('KOTLINC', 'kotlinc'), '-nowarn', *map(str, files),
                        *map(str, sorted(path.glob('*.kt'))), '-include-runtime', '-d', str(jar)], check=True)
        subprocess.run(['java', '-jar', str(jar)], check=True)


if __name__ == '__main__':
    main()
