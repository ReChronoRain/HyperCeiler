// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.voiceassist

import android.app.Service
import android.content.Intent
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.interceptHookMethod

/** 仅为已匹配的小爱版本处理用户在微信前台主动发起的屏幕翻译。 */
object WeChatScreenTranslation : BaseHook() {
    private const val SERVICE = "com.xiaomi.voiceassist.ScreenTranslationService"

    private const val SCENE_REQUEST = "com.sevtinge.hyperceiler.extra.USER_SCREEN_TRANSLATION"

    override fun init() {
        val service = findClassIfExists(SERVICE) ?: return
        val bottom = findClassIfExists("$SERVICE\$d") ?: return
        val side = findClassIfExists("$SERVICE\$j") ?: return
        // 先核实本机整组方法。启动时不查询包管理器，首次手动请求再核对完整版本。
        val (api, language, field) = WeChatTranslationApi.entries.mapNotNull { candidate ->
            val type = findClassIfExists(candidate.language)
            val packages = type?.let { candidate.verify(service, bottom, side, it) }
            if (type == null || packages == null) null else Triple(candidate, type, packages)
        }.singleOrNull() ?: return
        val policy = WeChatTranslationPolicy()
        registerHotReloadCleanup { policy.retire() }

        if (api == WeChatTranslationApi.V84) markAssistantRequest(language)

        // 只处理明确的手动请求，保留切换应用、滚动、自动重启和无障碍检查的原有行为。
        service.interceptHookMethod("onStartCommand", Intent::class.java,
            Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!) { chain ->
            val intent = chain.getArg(0) as? Intent
            val menu = chain.getArg(1) == 0 && runCatching {
                intent != null && !intent.getBooleanExtra("extra_is_external_call", false) &&
                    (intent.getBooleanExtra("extra_from_internal_menu", false) ||
                        (api == WeChatTranslationApi.V84 && intent.getBooleanExtra(SCENE_REQUEST, false)))
            }.getOrDefault(false)
            policy.duringAction(menu) { chain.proceed() }
        }
        // 服务已运行时，菜单请求会投递到这个界面回调。
        service.interceptHookMethod(api.actions.menu, service, language) { chain ->
            policy.duringAction(true) { chain.proceed() }
        }
        bottom.interceptHookMethod(api.actions.bottomClick, Boolean::class.javaPrimitiveType!!) { chain ->
            policy.duringAction(chain.getArg(0) == true) { chain.proceed() }
        }
        side.interceptHookMethod(api.actions.sideClick, Boolean::class.javaPrimitiveType!!) { chain ->
            policy.duringAction(chain.getArg(0) == true) { chain.proceed() }
        }
        bottom.interceptHookMethod(api.actions.retry) { chain ->
            policy.duringAction(true) { chain.proceed() }
        }
        service.interceptHookMethod(api.packageCheck) { chain ->
            if (policy.isManual()) {
                val target = chain.thisObject as? Service
                val packages = runCatching {
                    if (target != null && api.supports(target, policy)) field.get(null) as? Set<*> else null
                }.getOrNull()
                policy.check(packages) { chain.proceed() as Boolean }
            } else {
                chain.proceed()
            }
        }
    }

    private fun WeChatTranslationApi.supports(target: Service, policy: WeChatTranslationPolicy): Boolean {
        if (target.packageName != "com.miui.voiceassist") return false
        return policy.verifiedFor(target) {
            val info = target.packageManager.getPackageInfo(target.packageName, 0)
            accepts(info.longVersionCode, info.versionName)
        }
    }

    // 小爱 8.4 的悬浮菜单经场景指令启动翻译，和内部菜单用的是不同的入口。
    // 只随本次请求传递标记，不改变小爱的内部菜单标志，也不把普通服务启动视为手动操作。
    private fun markAssistantRequest(language: Class<*>) {
        val bridge = findClassIfExists("gr0.a0") ?: return
        val method = bridge.declaredMethods.singleOrNull {
            it.name == "Q" && it.returnType == Void.TYPE && it.parameterTypes.let { args ->
                args.size == 3 && args[0] == language && args[1] == String::class.java &&
                    args[2].componentType?.name == "kotlin.Pair"
            }
        } ?: return
        // 宿主与模块的 Kotlin 类加载器可能不同，沿用宿主实际声明的数组元素类型。
        val signature = method.parameterTypes
        val item = signature[2].componentType ?: return
        val marker = runCatching {
            item.getConstructor(Any::class.java, Any::class.java).newInstance(SCENE_REQUEST, true)
        }.getOrNull() ?: return
        bridge.interceptHookMethod(method.name, signature[0], signature[1], signature[2]) { chain ->
            val extras = chain.getArg(2) as? Array<*>
            if (chain.getArg(1) == "startScreenTranslationService" && extras?.isEmpty() == true) {
                val args = chain.args.toTypedArray()
                args[2] = java.lang.reflect.Array.newInstance(item, 1).also {
                    java.lang.reflect.Array.set(it, 0, marker)
                }
                chain.proceed(args)
            } else {
                chain.proceed()
            }
        }
    }
}
