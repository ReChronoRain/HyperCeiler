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
package com.sevtinge.hyperceiler.libhook.appbase.mihome

import android.content.res.Resources
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.Miui.isPad
import com.sevtinge.hyperceiler.libhook.utils.api.DisplayUtils
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool.getPackageVersionCode
import com.sevtinge.hyperceiler.libhook.utils.pkg.DebugModeUtils
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.hookAllMethods
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

abstract class HomeBaseHookNew : BaseHook() {

    /**
     * 如果需要跳过部分版本的匹配，可以在子类中设置该范围
     * 例如: isSkip = 701021135..702021135
     */
    var isSkip: IntRange? = null

    /**
     * 子类请实现原有的默认 init 逻辑，命名为 initBase()
     * 不要再直接 override init()，本类 final override init() 并负责分发到合适的方法。
     */
    protected abstract fun initBase()

    /**
     * 子类或 BaseHook 可重写以提供真实的版本号/是否平板信息
     */
    protected open fun appVersion(): Int {
        ensureCacheCleanupRegistered()
        val pkg = lpparam.packageName
        val debugMode = cachedDebugMode ?: PrefsBridge.getBoolean("development_debug_mode").also {
            cachedDebugMode = it
        }
        val cacheKey = if (debugMode) "$pkg#debug" else pkg
        cachedVersionByPkg[cacheKey]?.let { return it }
        // A zero selection means "default", including when debugging another app.
        val overrideVersion = if (debugMode) DebugModeUtils.getChooseResult(pkg) else 0
        val resolved = overrideVersion.takeIf { it > 0 } ?: getPackageVersionCode(lpparam)
        cachedVersionByPkg[cacheKey] = resolved
        return resolved
    }

    protected open fun isPadDevice(): Boolean {
        ensureCacheCleanupRegistered()
        return cachedIsPad ?: isPad().also { cachedIsPad = it }
    }

    final override fun init() {
        val version = appVersion()
        val isPadCached = isPadDevice()

        // 针对修改版的检测不在于此处，避免调用过多
        // 针对目标版本进行筛选
        // RELEASE-6.01.02.1135-09051745 (601021135) 手机端桌面
        // RELEASE-4.50.0.592-0821-09051648 (450000592) 平板端桌面
        // 如果注解显式指定 isPad，则按指定值匹配；未显式指定则忽略 isPad 条件
        // 都匹配不上则走原有实现
        when {
            version < 600000000 && !isPadCached || version < 450000000 && isPadCached -> {
                initBase()
                XposedLog.d(TAG, lpparam.packageName, "is load old hook")
                return
            }

            version >= 900000000 -> {
                XposedLog.d(TAG, lpparam.packageName, "version $version is too high, skip hook")
                return
            }

            version <= 0 -> {
                XposedLog.w(TAG, lpparam.packageName, "version is unknown, skip hook")
                return
            }

            else -> {
                // 优先匹配 isSkip：如果在跳过范围内，直接返回不处理
                val skip = isSkip
                if (skip != null && version in skip) {
                    return
                }

                // 寻找带 @Version 注解且无参数的方法并逐一匹配
                val methods = this::class.java.declaredMethods
                for (m in methods) {
                    if (m.parameterCount != 0) continue
                    val anno = m.getAnnotation(Version::class.java) ?: continue
                    val isPadSpecified = anno.isPad != DEFAULT_IS_PAD

                    if (version >= anno.min && version <= anno.max && (!isPadSpecified || anno.isPad == isPadCached)) {
                        try {
                            XposedLog.d(
                                TAG,
                                lpparam.packageName,
                                "Check method ${m.name} for version $version, select ${anno.min} to ${anno.max}, isPad = ${anno.isPad}"
                            )
                            m.isAccessible = true
                            m.invoke(this)
                            return
                        } catch (t: Throwable) {
                            XposedLog.e(TAG, lpparam.packageName, "Invoke method ${m.name} failed", t)
                        }
                    }
                }

                // 都匹配不上则走原有实现
                initBase()
                XposedLog.d(TAG, lpparam.packageName, "load nothing, so load old hook")
            }
        }
    }

    protected fun setDimensionPixelSizeFormPrefs(className: String, methodName: String, key: String, defaultValue: Int = 0) {
        val dp = PrefsBridge.getInt(key, defaultValue).toFloat()
        var lastDensity = Float.NaN
        var cachedPx = 0
        className.hookAllMethods(methodName) {
            before {
                val density = Resources.getSystem().displayMetrics.density
                if (density != lastDensity) {
                    cachedPx = DisplayUtils.dp2px(dp)
                    lastDensity = density
                }
                it.result = cachedPx
            }
        }
    }

    companion object {
        const val DEVICE_CONFIG_OLD = "com.miui.home.launcher.DeviceConfig"
        const val DEVICE_CONFIG_NEW = "com.miui.home.common.device.DeviceConfigs"
        const val GRID_CONFIG_OLD = "com.miui.home.launcher.GridConfig"
        const val GRID_CONFIG_NEW = "com.miui.home.common.gridconfig.GridConfig"

        private val DEFAULT_IS_PAD: Boolean = try {
            Version::class.java.getMethod("isPad").defaultValue as? Boolean ?: false
        } catch (_: Exception) {
            false
        }

        private val cachedVersionByPkg = ConcurrentHashMap<String, Int>()
        @Volatile
        private var cachedDebugMode: Boolean? = null
        @Volatile
        private var cachedIsPad: Boolean? = null
        private val cleanupRegistered = AtomicBoolean(false)

        private fun ensureCacheCleanupRegistered() {
            if (cleanupRegistered.compareAndSet(false, true)) {
                registerHotReloadCleanup {
                    cachedVersionByPkg.clear()
                    cachedDebugMode = null
                    cachedIsPad = null
                    cleanupRegistered.set(false)
                }
            }
        }
    }
}