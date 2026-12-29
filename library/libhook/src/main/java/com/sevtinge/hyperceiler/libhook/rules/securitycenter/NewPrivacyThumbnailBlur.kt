package com.sevtinge.hyperceiler.libhook.rules.securitycenter

import android.content.Context
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method

object NewPrivacyThumbnailBlur : BaseHook() {
    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        thumbnailBlur
        return true
    }

    private val thumbnailBlur by lazy<List<Method>> {
        requiredMemberList("newPtb") {
            it.findClass {
                matcher {
                    addUsingString("miui_recents_privacy_thumbnail_blur", StringMatchType.Contains)
                }
            }.findMethod {
                matcher {
                    paramTypes(Context::class.java, String::class.java, Boolean::class.java)
                }
            }
        }
    }

    // 两版手机管家的手动入口均位于有包名的类中。保留旧版简名，避免吞掉用户手动开关及隐私保护请求。
    private fun manualChoice(name: String): Boolean = when (name.substringBefore('$')) {
        "PrivacyThumbnailBlurSettings",
        "com.miui.permcenter.privacyblur.PrivacyThumbnailBlurSettings",
        "com.miui.privacyapps.ui.PrivacyAppsManageFragment",
        "com.miui.securitycenter.osbot.handler.PrivacyAppProtectionHandler" -> true
        else -> false
    }

    override fun init() {
        thumbnailBlur.forEach { method ->
            method.createBeforeHook { param ->
                if (Thread.currentThread().stackTrace.none {
                    manualChoice(it.className)
                }) {
                    param.result = null
                }
            }
        }
    }
}
