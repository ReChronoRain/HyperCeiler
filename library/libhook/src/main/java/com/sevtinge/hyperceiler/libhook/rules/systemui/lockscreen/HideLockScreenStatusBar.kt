/*
  * This file is part of HyperCeiler.

  * HyperCeiler is free software: you can redistribute it and/or modify
  * it under the terms of the GNU Affero General Public License as
  * published by the Free Software Foundation, either version 3 of the
  * License.

  * This program is distributed in the hope that it will be useful,
  * but WITHOUT ANY WARRANTY; without even the implied warranty of
  * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
  * GNU Affero General Public License for more details.

  * You should have received a copy of the GNU Affero General Public License
  * along with this program.  If not, see <https://www.gnu.org/licenses/>.

  * Copyright (C) 2023-2026 HyperCeiler Contributions
*/
package com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen

import android.os.Handler
import android.os.Looper
import android.view.View
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreAndroidVersion
import com.sevtinge.hyperceiler.libhook.utils.hookapi.StateFlowHelper.newReadonlyStateFlow
import io.github.lingqiqi5211.ezhooktool.core.callMethod
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setObjectField
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import java.util.Collections
import java.util.WeakHashMap

object HideLockScreenStatusBar : BaseHook() {
    override fun init() {
        if (isMoreHyperOSVersion(4f) && hookMiuiHeader()) return
        loadClassOrNull("com.android.systemui.statusbar.phone.CentralSurfacesImpl")!!.findMethod { name("updateIsKeyguard") }.createHook {
                after { param ->
                    val shadeControllerImpl =
                        param.thisObject.getObjectField("mShadeController")

                    val mKeyguardStatusBar =
                        shadeControllerImpl!!.getObjectField("mNpvc")!!
                            .callMethod("get")!!
                            .getObjectField("mKeyguardStatusBarViewController")

                    if (isMoreAndroidVersion(36)) {
                        mKeyguardStatusBar!!.getObjectField("mKeyguardStatusBarViewModel")!!
                            .setObjectField("isVisible", newReadonlyStateFlow(false))
                    } else {
                        mKeyguardStatusBar!!.setObjectField("mKeyguardStatusBarAnimateAlpha", 0.0f)
                    }
                }

            }

    }

    // The existing StateFlow collector keeps its original reference after binding.
    // Leave it in charge of the header, including the privacy and notification hosts.
    private fun hookMiuiHeader(): Boolean {
        val header = loadClassOrNull("com.android.systemui.statusbar.phone.MiuiKeyguardStatusBarView")
            ?: return false
        if (!View::class.java.isAssignableFrom(header)) return false
        val inflate = runCatching { header.getDeclaredMethod("onFinishInflate") }.getOrNull()
            ?: return false
        val live = Collections.newSetFromMap(WeakHashMap<KeyguardBarContent, Boolean>())
        var active = true
        inflate.createAfterHook { param ->
            if (!active || param.hasThrowable || param.isSkipped) return@createAfterHook
            val view = param.thisObject as? View ?: return@createAfterHook
            KeyguardBarContent.bind(view)?.let(live::add)
        }
        registerHotReloadCleanup {
            val dispose = Runnable {
                active = false
                live.forEach { it.dispose() }
                live.clear()
            }
            if (Looper.myLooper() == Looper.getMainLooper()) dispose.run()
            else Handler(Looper.getMainLooper()).post(dispose)
        }
        return true
    }
}
