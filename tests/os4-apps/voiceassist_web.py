#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""用真实识屏规则和网页解析代码跑离线 JVM 对照，无需 APK、网络或设备。"""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile


STUBS = {
    'Hooks.kt': '''
package io.github.lingqiqi5211.ezhooktool.xposed.dsl
import java.lang.reflect.Method

class Param(val result: Any?, val args: Array<Any?> = emptyArray(),
            val hasThrowable: Boolean = false, val isSkipped: Boolean = false)
typealias Callback = (Param) -> Unit
val hooks = mutableListOf<Triple<Method, String, Callback>>()
class Hook(private val m: Method) {
    fun before(block: Callback) { hooks.add(Triple(m, "before", block)) }
    fun after(block: Callback) { hooks.add(Triple(m, "after", block)) }
}
fun Method.createHook(body: Hook.() -> Unit) { Hook(this).body() }
''',
    'Context.kt': '''
package io.github.lingqiqi5211.ezhooktool.xposed
import android.content.Context
object EzXposed {
    var host: Context? = null
    val appContext: Context get() = checkNotNull(host)
}
''',
    'BaseHook.kt': '''
package com.sevtinge.hyperceiler.libhook.base
import java.lang.reflect.Method
open class BaseHook {
    companion object {
        var actionClass: Class<*>? = null
        var queries = 0
        var legacy: List<Method> = emptyList()
    }
    open fun useDexKit() = true
    open fun initDexKit() = true
    open fun init() {}
    fun findClassIfExists(name: String): Class<*>? {
        check(name == "com.xiaomi.voiceassistant.screenrecognition.bubble.OpenAppAction")
        return actionClass
    }
    @Suppress("UNCHECKED_CAST")
    fun <M> optionalMemberList(key: String, search: (Bridge) -> Unit): List<M>? {
        check(key == "checkRecognizedIntent")
        queries++
        search(Bridge())
        return legacy as List<M>
    }
}
class Bridge {
    var name = ""
    var returnType = ""
    fun findMethod(block: Bridge.() -> Unit) = block()
    fun searchPackages(pkg: String) = check(pkg == "com.xiaomi.voiceassistant.utils")
    fun matcher(block: Bridge.() -> Unit) {
        block()
        check(name == "isIntentAvailable" && returnType == "boolean")
    }
    fun paramTypes(a: String, b: String) = check(a == "android.content.Intent" && b == "android.content.Context")
}
''',
    'Intent.kt': '''
package android.content
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
class Context(val packageManager: PackageManager)
class ComponentName(val packageName: String)
class Intent(var action: String?, var data: Uri? = null) {
    companion object {
        const val ACTION_VIEW = "android.intent.action.VIEW"
        const val CATEGORY_BROWSABLE = "android.intent.category.BROWSABLE"
        const val CATEGORY_DEFAULT = "android.intent.category.DEFAULT"
        const val EXTRA_REFERRER = "android.intent.extra.REFERRER"
        const val EXTRA_REFERRER_NAME = "android.intent.extra.REFERRER_NAME"
        const val FLAG_GRANT_READ_URI_PERMISSION = 1
        const val FLAG_GRANT_WRITE_URI_PERMISSION = 2
        const val FLAG_GRANT_PERSISTABLE_URI_PERMISSION = 64
        const val FLAG_GRANT_PREFIX_URI_PERMISSION = 128
        const val URI_INTENT_SCHEME = 1
        fun parseUri(uri: String, flags: Int): Intent = error("不应处理嵌套请求")
    }
    @JvmField var flags = 0
    var type: String? = null
    var clipData: Any? = null
    var selector: Intent? = null
    var component: ComponentName? = null
    var extras: Bundle? = null
    var categories: MutableSet<String>? = null
    private var pkg: String? = null
    fun setFlags(value: Int) = apply { flags = value }
    fun getPackage() = pkg
    fun setPackage(value: String?) = apply { pkg = value }
    fun getStringExtra(key: String) = extras?.values?.get(key) as? String
    fun setDataAndType(uri: Uri?, value: String?) = apply { data = uri; type = value }
    fun removeCategory(value: String) { categories?.remove(value) }
    fun addCategory(value: String) = apply {
        if (categories == null) categories = mutableSetOf()
        categories!!.add(value)
    }
}
''',
    'Uri.kt': '''
package android.net
import java.net.URI
import java.net.URLDecoder
class Uri private constructor(private val value: URI) {
    companion object { fun parse(input: String) = Uri(URI.create(input)) }
    val isHierarchical get() = !value.isOpaque
    val host get() = value.host
    val scheme get() = value.scheme
    val path get() = value.path
    val userInfo get() = value.userInfo
    fun normalizeScheme() = this
    override fun toString() = value.toString()
    fun getQueryParameter(name: String): String? {
        val item = value.rawQuery?.split("&")?.firstOrNull { it.substringBefore("=") == name }
        return item?.let { URLDecoder.decode(it.substringAfter("="), "UTF-8") }
    }
}
''',
    'Bundle.kt': '''
package android.os
class Bundle(vararg entries: Pair<String, Any?>) {
    val values = entries.toMap()
    fun get(key: String) = values[key]
    fun keySet() = values.keys
    fun getBundle(key: String): Bundle? = null
    fun putParcelable(key: String, value: Any) {}
    fun putBundle(key: String, value: Bundle) {}
}
''',
    'App.kt': '''
package android.app
class Notification(val extras: android.os.Bundle?, val contentIntent: PendingIntent?)
class PendingIntent
''',
    'Icon.kt': '''
package android.graphics.drawable
class Icon {
    companion object { fun createWithBitmap(value: Any) = Icon() }
}
''',
    'Bitmap.kt': '''
package com.sevtinge.hyperceiler.libhook.utils.api
object BitmapUtils { fun drawableToBitmap(value: Any) = value }
''',
    'Pm.kt': '''
package android.content.pm
import android.content.Intent
class PackageManager {
    companion object { const val MATCH_DEFAULT_ONLY = 65536 }
    var available = true
    var queries = 0
    fun resolveActivity(intent: Intent, flags: Int): ResolveInfo? {
        queries++
        return if (available) ResolveInfo() else null
    }
    fun getApplicationIcon(name: String) = Any()
}
class ResolveInfo { val activityInfo = ActivityInfo() }
class ActivityInfo {
    val packageName = "example.reader"
    val name = "example.reader.Web"
}
''',
    'Verify.kt': '''
import com.sevtinge.hyperceiler.libhook.rules.voiceassist.OpenRecognizedLinksInDefaultBrowser as rule
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.EzXposed
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle

class Good { fun parseUri(input: String): Intent? = null }
class Static { companion object { @JvmStatic fun parseUri(input: String): Intent? = null } }
class Wrong { fun parseUri(input: String) = input }
class Overload { fun parseUri(input: Int): Intent? = null }
class Old { fun isIntentAvailable(i: Intent, c: Context) = true }
const val mi = "com.android.browser"
const val url = "https://example.invalid/"
val ctx = Context(PackageManager())
val pm = ctx.packageManager
fun sample(s: String = url) = Intent(Intent.ACTION_VIEW, Uri.parse(s)).setPackage(mi).setFlags(0x10000000)
fun snapshot(i: Intent) = listOf(i.action, i.data?.toString(), i.flags, i.type, i.clipData,
    i.selector, i.component, i.getPackage(), i.categories?.toSet(), i.extras?.values)
fun main() {
    val old = Old::class.java.getDeclaredMethod("isIntentAvailable", Intent::class.java, Context::class.java)
    BaseHook.legacy = listOf(old)
    BaseHook.actionClass = Good::class.java
    check(rule.initDexKit())
    rule.init()
    check(BaseHook.queries == 0 && hooks.size == 1) { "已识别专用入口时不得挂通用检查" }
    val (target, stage, hook) = hooks.single()
    check(stage == "after" && target.declaringClass == Good::class.java)
    val plain = sample()
    hook(Param(plain))
    check(plain.getPackage() == mi)
    EzXposed.host = ctx
    hook(Param(null)); hook(Param(plain, hasThrowable = true)); hook(Param(plain, isSkipped = true))
    check(plain.getPackage() == mi && pm.queries == 0)
    val ref = Uri.parse("https://source.invalid/")
    val withQuery = "https://example.invalid/a?from=demo#part"
    val cases = listOf(
        sample() to url,
        sample("http://example.invalid/") to "http://example.invalid/",
        sample("mibrowser://home?web_url=https%3A%2F%2Fexample.invalid%2F").setPackage(null) to url,
        sample("mibrowser://home?target_url=example.invalid%2F") to url,
        sample().setPackage(null).apply { component = ComponentName(mi) } to url,
        sample(withQuery).apply { extras=Bundle(Intent.EXTRA_REFERRER to ref, Intent.EXTRA_REFERRER_NAME to ref.toString()) } to withQuery,
        sample().apply { data = null; extras = Bundle("web_url" to url) } to url
    )
    for ((input, address) in cases) {
        val orig = input.extras
        hook(Param(input))
        check(input.getPackage() == "example.reader" && input.component == null)
        check(input.flags == 0x10000000 && input.data.toString() == address && input.extras === orig)
        check(input.categories == setOf(Intent.CATEGORY_BROWSABLE))
    }
    val negative = listOf(
        sample().setPackage(null), sample().setPackage("example.other"), sample("content://example.invalid/"),
        sample().apply { action = "other" }, sample().apply { type = "image/png" },
        sample().apply { clipData = Any() }, sample().apply { selector = sample() },
        sample().addCategory("other"), sample().apply { extras = Bundle("headers" to null) },
        sample("https://app.mi.com/details?id=com.android.browser&web_url=example.invalid"),
        sample("mibrowser://home?web_url="), sample("mibrowser://home?web_url=example.invalid").setPackage("example.other"),
        sample().apply { component = ComponentName("example.other") },
        sample().apply { data = null }, sample("https://demo@example.invalid/")
    ) + listOf(1, 2, 64, 128).map { sample().setFlags(it) }
    val reads = pm.queries
    negative.forEach { val before = snapshot(it); hook(Param(it)); check(snapshot(it) == before) }
    check(pm.queries == reads)
    pm.available = false
    val untouched = snapshot(plain)
    hook(Param(plain))
    check(snapshot(plain) == untouched && pm.queries > reads)
    pm.available = true
    for (other in listOf(null, Wrong::class.java, Overload::class.java, Static::class.java)) {
        hooks.clear()
        BaseHook.actionClass = other
        check(rule.initDexKit())
        rule.init()
        check(hooks.size == 1 && hooks.single().first == old && hooks.single().second == "before")
        val req = sample()
        hooks.single().third(Param(null, arrayOf(req, ctx)))
        check(req.getPackage() == "example.reader")
    }
    BaseHook.legacy = emptyList()
    check(!rule.initDexKit())
    println("识屏独立入口通过，网页 " + cases.size + "，原样保留 " + negative.size + "，旧入口 4，缺失目标与异常回退通过。")
}
''',
}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--source', type=Path, help='指定待测试的 Kotlin 规则')
    parser.add_argument('--root', type=Path, default=Path(__file__).resolve().parents[2], help='项目根目录')
    args = parser.parse_args()
    pkg = args.root / 'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook'
    rule = args.source or pkg / 'rules/voiceassist/OpenRecognizedLinksInDefaultBrowser.kt'
    links = pkg / 'utils/hookapi/tool/BrowserLinks.kt'
    with tempfile.TemporaryDirectory() as tmp:
        out = Path(tmp)
        for name, data in STUBS.items():
            (out / name).write_text(data, encoding='utf8')
        jar = out / 'test.jar'
        subprocess.run([os.environ.get('KOTLINC', 'kotlinc'), '-nowarn', str(rule), str(links),
                        *map(str, sorted(out.glob('*.kt'))), '-include-runtime', '-d', str(jar)], check=True)
        subprocess.run(['java', '-jar', str(jar)], check=True)


if __name__ == '__main__':
    main()
