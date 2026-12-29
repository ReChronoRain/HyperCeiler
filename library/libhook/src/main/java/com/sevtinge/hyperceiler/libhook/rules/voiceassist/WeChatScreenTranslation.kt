// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.voiceassist

import android.app.Service
import android.content.Intent
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.interceptHookMethod
import java.lang.reflect.Modifier

object WeChatScreenTranslation : BaseHook() {
    private const val SERVICE = "com.xiaomi.voiceassist.ScreenTranslationService"

    override fun init() {
        val service = findClassIfExists(SERVICE) ?: return
        val bottom = findClassIfExists("$SERVICE\$d") ?: return
        val side = findClassIfExists("$SERVICE\$j") ?: return
        val language = findClassIfExists("zq1.h") ?: return
        val field = runCatching {
            val method = service.getDeclaredMethod("B0")
            require(method.returnType == Boolean::class.javaPrimitiveType && !Modifier.isStatic(method.modifiers))
            val menu = service.getDeclaredMethod("n0", service, language)
            require(menu.returnType == Void.TYPE && Modifier.isStatic(menu.modifiers))
            service.getDeclaredField("O1").also {
                require(it.type == Set::class.java && Modifier.isPublic(it.modifiers) &&
                    Modifier.isStatic(it.modifiers) && Modifier.isFinal(it.modifiers))
            }
        }.getOrNull() ?: return
        val policy = WeChatTranslationPolicy()
        registerHotReloadCleanup { policy.retire() }

        // 只处理明确的手动请求，保留切换应用、滚动、自动重启和无障碍检查的原有行为。
        service.interceptHookMethod("onStartCommand", Intent::class.java,
            Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!) { chain ->
            val intent = chain.getArg(0) as? Intent
            val menu = chain.getArg(1) == 0 && runCatching {
                intent?.getBooleanExtra("extra_from_internal_menu", false) == true
            }.getOrDefault(false)
            policy.duringAction(menu) { chain.proceed() }
        }
        // 服务已运行时，菜单请求会投递到这个界面回调。
        service.interceptHookMethod("n0", service, language) { chain ->
            policy.duringAction(true) { chain.proceed() }
        }
        bottom.interceptHookMethod("onTransBtnClick", Boolean::class.javaPrimitiveType!!) { chain ->
            policy.duringAction(chain.getArg(0) == true) { chain.proceed() }
        }
        side.interceptHookMethod("onSideTransBtnClick", Boolean::class.javaPrimitiveType!!) { chain ->
            policy.duringAction(chain.getArg(0) == true) { chain.proceed() }
        }
        bottom.interceptHookMethod("onRetryBtnClick") { chain ->
            policy.duringAction(true) { chain.proceed() }
        }
        service.interceptHookMethod("B0") { chain ->
            if (!policy.isManual()) return@interceptHookMethod chain.proceed()
            val target = chain.thisObject as? Service
            val packages = runCatching {
                if (target == null || target.packageName != "com.miui.voiceassist") return@runCatching null
                val supported = policy.verifiedFor(target) {
                    val info = target.packageManager.getPackageInfo(target.packageName, 0)
                    info.longVersionCode == 508002100L && info.versionName == "8.2.100.12415"
                }
                if (!supported) return@runCatching null
                field.get(null) as? Set<*>
            }.getOrNull()
            policy.check(packages) { chain.proceed() as Boolean }
        }
    }
}
