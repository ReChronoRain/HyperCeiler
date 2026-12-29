package com.sevtinge.hyperceiler.libhook.rules.voiceassist

import android.content.Context
import android.content.Intent
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.BrowserLinks
import io.github.lingqiqi5211.ezhooktool.xposed.EzXposed
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import java.lang.reflect.Method
import java.lang.reflect.Modifier

object OpenRecognizedLinksInDefaultBrowser : BaseHook() {
    private var parser: Method? = null
    private var checks: List<Method> = emptyList()
    private val webExtras = setOf(
        Intent.EXTRA_REFERRER, Intent.EXTRA_REFERRER_NAME,
        "web_url", "url", "browser_fallback_url", "target_url", "link"
    )

    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        // 新版小爱的通用可用性查询也用于卡片等场景，优先只处理识屏动作解析出的请求。
        parser = runCatching {
            findClassIfExists("com.xiaomi.voiceassistant.screenrecognition.bubble.OpenAppAction")
                ?.getDeclaredMethod("parseUri", String::class.java)
                ?.takeIf {
                    it.returnType == Intent::class.java && Modifier.isPublic(it.modifiers) &&
                        !Modifier.isStatic(it.modifiers)
                }
        }.getOrNull()
        if (parser != null) {
            checks = emptyList()
            return true
        }
        checks = optionalMemberList<Method>("checkRecognizedIntent") { bridge ->
            bridge.findMethod {
                searchPackages("com.xiaomi.voiceassistant.utils")
                matcher {
                    name = "isIntentAvailable"
                    returnType = "boolean"
                    paramTypes("android.content.Intent", "android.content.Context")
                }
            }
        }.orEmpty()
        return checks.isNotEmpty()
    }

    override fun init() {
        val method = parser
        if (method != null) {
            method.createHook {
                after { param ->
                    if (param.hasThrowable || param.isSkipped) return@after
                    val original = param.result as? Intent ?: return@after
                    val context = runCatching { EzXposed.appContext }.getOrNull() ?: return@after
                    redirect(original, context)
                }
            }
            return
        }
        // 没有独立识屏解析器的旧版本保留原入口，不重复挂载。
        checks.forEach { check ->
            check.createHook {
                before { param ->
                    val original = param.args[0] as? Intent ?: return@before
                    val context = param.args[1] as? Context ?: return@before
                    redirect(original, context)
                }
            }
        }
    }

    private fun redirect(original: Intent, context: Context) {
        // 仅处理普通网页。文件、授权、带请求头及其他业务参数的请求继续由小爱处理。
        if (original.action != Intent.ACTION_VIEW || original.type != null ||
            original.clipData != null || original.selector != null ||
            original.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                Intent.FLAG_GRANT_PREFIX_URI_PERMISSION) != 0) return
        if (original.categories?.any { it != Intent.CATEGORY_BROWSABLE && it != Intent.CATEGORY_DEFAULT } == true) return
        original.getPackage()?.let { if (!BrowserLinks.isXiaomiBrowser(it)) return }
        original.component?.let { if (!BrowserLinks.isXiaomiBrowser(it.packageName)) return }
        when (original.data?.scheme?.lowercase()) {
            null, "https", "http", "mibrowser" -> Unit
            else -> return
        }
        val url = runCatching {
            if (!BrowserLinks.targetsXiaomiBrowser(original) || BrowserLinks.isBrowserDownload(original.data)) return
            if (original.extras?.keySet()?.any { it !in webExtras } == true) return
            BrowserLinks.recoverWebUri(original)
        }.getOrNull() ?: return
        if (url.userInfo != null || BrowserLinks.isBrowserDownload(url)) return
        val target = BrowserLinks.forDefaultBrowser(context, url, original.flags) ?: return

        // 小爱随后仍会检查并启动同一个请求。保留来源、查询参数和原有窗口标志。
        original.setDataAndType(target.data, null)
        original.component = null
        original.setPackage(target.getPackage())
        original.addCategory(Intent.CATEGORY_BROWSABLE)
    }
}
