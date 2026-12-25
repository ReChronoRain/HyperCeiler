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
package com.sevtinge.hyperceiler.libhook.rules.screenshot

import android.view.WindowManager
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectField
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.util.Collections
import java.util.WeakHashMap

/**
 * 让截屏预览小窗不参与截图合成。
 *
 * 预览小窗是当前屏幕的一部分，所以连拍时后一张图很容易把前一张的预览卡片拍进去。
 * 这里给预览窗打上 `SurfaceControl.Transaction.setSkipScreenshot(true)`：
 * SurfaceFlinger 在合成截图/录屏时会跳过该层，而本地显示完全不受影响。
 *
 * 与 zjkkzk/-HideScreen 的思路一致，区别是本规则只处理截屏应用自身的浮层窗口
 * （`LayoutParams.type ∈ [2000, 2999]`），不会影响编辑界面等普通 Activity 窗口。
 */
object PreviewSkipScreenshot : BaseHook() {

    private const val WINDOW_TYPE_MIN = 2000
    private const val WINDOW_TYPE_MAX = 2999

    private val applied: MutableSet<Any> =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Any, Boolean>()))

    private var surfaceControlClass: Class<*>? = null
    private var transactionClass: Class<*>? = null
    private var surfaceControlField: String? = null

    override fun init() {
        surfaceControlClass = runCatching { Class.forName("android.view.SurfaceControl") }.getOrNull()
        transactionClass = runCatching { Class.forName("android.view.SurfaceControl\$Transaction") }.getOrNull()
        if (surfaceControlClass == null || transactionClass == null) {
            XposedLog.w(TAG, packageName, "SurfaceControl unavailable, skip")
            return
        }

        val viewRootImpl = findClassIfExists("android.view.ViewRootImpl") ?: return

        // 窗口第一次挂上时标记
        hookAllMethods(viewRootImpl, "setView", object : IMethodHook {
            override fun after(param: HookParam) = applySkipScreenshot(param.thisObject)
        })

        // Surface 重建后需要重新标记
        hookAllMethods(viewRootImpl, "relayoutWindow", object : IMethodHook {
            override fun after(param: HookParam) {
                val root = param.thisObject
                applied.remove(root)
                applySkipScreenshot(root)
            }
        })
    }

    private fun applySkipScreenshot(viewRootImpl: Any?) {
        viewRootImpl ?: return
        if (applied.contains(viewRootImpl)) return

        val attrs = viewRootImpl.getObjectField("mWindowAttributes") as? WindowManager.LayoutParams
            ?: return
        if (attrs.type !in WINDOW_TYPE_MIN..WINDOW_TYPE_MAX) return

        val surfaceControl = findSurfaceControl(viewRootImpl) ?: return
        val txnClass = transactionClass ?: return
        val transaction = runCatching { HiddenApiBypass.newInstance(txnClass) }
            .onFailure { XposedLog.w(TAG, packageName, "create transaction failed: $it") }
            .getOrNull() ?: return

        if (markSkipScreenshot(txnClass, transaction, surfaceControl)) {
            runCatching { HiddenApiBypass.invoke(txnClass, transaction, "apply") }
                .onFailure { XposedLog.w(TAG, packageName, "apply transaction failed: $it") }
            applied.add(viewRootImpl)
            XposedLog.d(TAG, packageName, "preview window excluded from screenshot")
        } else {
            XposedLog.w(TAG, packageName, "setSkipScreenshot unavailable")
        }

        runCatching { HiddenApiBypass.invoke(txnClass, transaction, "close") }
            .onFailure { XposedLog.w(TAG, packageName, "close transaction failed: $it") }
    }

    // 新版本按 (SurfaceControl, boolean) 打标记，旧版本只接受 (boolean)，依次尝试
    private fun markSkipScreenshot(txnClass: Class<*>, transaction: Any, surfaceControl: Any): Boolean {
        val withSurface = runCatching {
            HiddenApiBypass.invoke(txnClass, transaction, "setSkipScreenshot", surfaceControl, true)
        }.onFailure { XposedLog.d(TAG, packageName, "setSkipScreenshot(SurfaceControl): $it") }
        if (withSurface.isSuccess) return true

        return runCatching { HiddenApiBypass.invoke(txnClass, transaction, "setSkipScreenshot", true) }
            .onFailure { XposedLog.w(TAG, packageName, "setSkipScreenshot unsupported: $it") }
            .isSuccess
    }

    // 不同版本里 SurfaceControl 摆放的位置不同，逐个探测可用的那个
    private fun findSurfaceControl(viewRootImpl: Any): Any? {
        val clazz = surfaceControlClass ?: return null
        surfaceControlField?.let { name ->
            val candidate = viewRootImpl.getObjectField(name)
            if (isValidSurface(clazz, candidate)) return candidate
            surfaceControlField = null
        }
        for (name in FIELD_CANDIDATES) {
            val candidate = viewRootImpl.getObjectField(name) ?: continue
            if (isValidSurface(clazz, candidate)) {
                surfaceControlField = name
                return candidate
            }
        }
        return null
    }

    private fun isValidSurface(clazz: Class<*>, candidate: Any?): Boolean {
        if (candidate == null || !clazz.isInstance(candidate)) return false
        return runCatching { HiddenApiBypass.invoke(clazz, candidate, "isValid") as Boolean }
            .onFailure { XposedLog.w(TAG, packageName, "SurfaceControl.isValid failed: $it") }
            .getOrDefault(false)
    }

    private val FIELD_CANDIDATES = arrayOf(
        "mSurfaceControl",
        "mLeash",
        "mSurfaceControlLocked",
        "mSurface"
    )
}
