package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.island

import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook

class UnlockFocus : BaseHook() {

    private val mPkg by lazy {
        PrefsBridge.getStringSet("system_ui_focus_notification_list")
    }

    override fun init() {

        XposedLog.d(TAG, "UnlockFocus init")
        // HyperOS 4：com.miui.systemui.notification.NotificationSettingsManager
        val NotificationSettingsManager =
            loadClassOrNull("com.miui.systemui.notification.NotificationSettingsManager")

        NotificationSettingsManager?.findMethodOrNull {
            name("canShowFocusState")
        }
            ?.createAfterHook {
                val pkg = it.args[1].toString()
                if (mPkg.contains(pkg)) {
                    it.result = 1
                }
            }

        NotificationSettingsManager?.findMethodOrNull {
            name("canShowFocusStateApp")
        }
            ?.createAfterHook {
                val pkg = it.args[1].toString()
                if (mPkg.contains(pkg)) {
                    it.result = 1
                }
            }

        // HyperOS 3：同形 API 在 miui.systemui（无 com 前缀）包下，方法名与签名不同
        // （canCustomFocus(String)Z，单参、boolean 返回）。按名候选，在位才挂。
        val os3SettingsManager =
            loadClassOrNull("miui.systemui.notification.NotificationSettingsManager")
        os3SettingsManager?.findMethodOrNull {
            name("canCustomFocus")
        }
            ?.createAfterHook {
                val pkg = it.args[0].toString()
                if (mPkg.contains(pkg)) {
                    it.result = true
                }
            }
    }
}
