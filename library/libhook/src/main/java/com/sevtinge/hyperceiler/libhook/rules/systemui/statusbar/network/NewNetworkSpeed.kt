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
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.network

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.SystemClock
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.RequiresPermission
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.R
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.StatusBarRefreshClock
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion
import com.sevtinge.hyperceiler.libhook.utils.api.ThreadPoolManager
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool.getModuleRes
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHooks
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectField
import java.lang.reflect.Field
import java.util.Collections
import java.util.WeakHashMap
import java.net.NetworkInterface
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToLong

object NewNetworkSpeed : BaseHook() {
    private const val TAG = "NewNetworkSpeed"
    private const val SLOT_TEXT_ICON_TAG = "slot_text_icon"

    private class PreparedSpeed(
        val primary: String,
        val secondary: String,
        val hasCustomText: Boolean,
        val sampledAtMs: Long
    )

    private val sampleLock = Any()
    private val asyncSampleInFlight = AtomicBoolean(false)
    private val preparedSpeedRef = AtomicReference<PreparedSpeed?>()

    //  获取时间点，存储实时速率（仅在 sampleLock 后台采样线程内读写）
    private var measureTimeNanos = 0L
    private var txBytesTotal = 0L
    private var rxBytesTotal = 0L
    private var txSpeed = 0L
    private var rxSpeed = 0L
    private var newTxBytesFixed = 0L
    private var newRxBytesFixed = 0L
    private val sampleTrafficBuf = LongArray(2)

    //  隐藏慢速
    private val hideLow by lazy {
        PrefsBridge.getBoolean("system_ui_statusbar_network_speed_hide")
    }
    // 网速均低于设定值隐藏
    private val allHideLow by lazy {
        PrefsBridge.getBoolean("system_ui_statusbar_network_speed_hide_all")
    }
    // 首次移动滑杆前可能没有配置值，默认值和范围与设置页一致。
    private val lowLevel by lazy {
        PrefsBridge.getInt("system_ui_statusbar_network_speed_hide_slow", 64).coerceIn(1, 2048) * 1024L
    }
    private val options = NetworkSpeedOptions()

    // 网速指示器样式
    private val networkStyle by lazy {
        PrefsBridge.getStringAsInt("system_ui_statusbar_network_speed_style", 0)
    }

    // 澎湃四代由固定宽度规则管理外层参数，文本更新时不再覆盖其宽度。
    private val legacyMeterWidth by lazy { !isMoreHyperOSVersion(4f) }
    private val userFixedWidth by lazy {
        PrefsBridge.getInt("system_ui_statusbar_network_speed_fixedcontent_width", 10)
    }
    private val needTotal by lazy {
        (networkStyle == 1 || networkStyle == 2)
    }
    private val sharedStrArr = arrayOf("", "")

    @Volatile
    private var cachedUnits: CharArray? = null

    @Volatile
    private var cachedUnitSuffix: String? = null

    @Volatile
    private var networkConnected: Boolean = true

    @Volatile
    private var networkCallbackRegistered: Boolean = false

    @Volatile
    private var registeredConnectivityManager: ConnectivityManager? = null

    @Volatile
    private var registeredNetworkCallback: ConnectivityManager.NetworkCallback? = null

    private var mContextField: Field? = null
    private var mNetworkSpeedNumberField: Field? = null
    private var mNetworkSpeedNumberTextField: Field? = null
    private val dirtyMeters = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val visibilitySyncCallback = Runnable { flushDirtyMetersIfVisible() }

    private const val KB = 1024.0
    private const val MB = KB * KB
    private const val GB = MB * 1024.0

    private val nscCls by lazy {
        loadClassOrNull("com.android.systemui.statusbar.policy.NetworkSpeedController", lpparam.classLoader)
    }
    private val nsvCls by lazy {
        loadClassOrNull("com.android.systemui.statusbar.views.NetworkSpeedView", lpparam.classLoader)
    }

    @RequiresPermission(Manifest.permission.ACCESS_NETWORK_STATE)
    override fun init() {
        // 仅分向显示使用网速图标，原生和合计样式无需监听。
        if (networkStyle in 3..4 && isMoreHyperOSVersion(4f)) {
            runCatching { options.observe(PrefsBridge.getSharedPreferences()) }
                .onFailure { XposedLog.e(TAG, lpparam.packageName, "网速偏好暂不可用", it) }
        }
        StatusBarRefreshClock.registerVisibilitySyncCallback(visibilitySyncCallback)
        registerHotReloadCleanup {
            StatusBarRefreshClock.unregisterVisibilitySyncCallback(visibilitySyncCallback)
            options.close()
            dirtyMeters.clear()
            unregisterNetworkCallback()
            preparedSpeedRef.set(null)
            asyncSampleInFlight.set(false)
            mContextField = null
            mNetworkSpeedNumberField = null
            mNetworkSpeedNumberTextField = null
        }

        // 1. 接管 NetworkSpeedView.updateNetworkSpeed()：
        //    - 仅在文本确实变化时单次 setText（消除 HyperOS 3+ 末尾追加空格后的二次 setText 与双倍 requestLayout）
        //    - 配合宽度迟滞稳定器，让 TextView.setText() 命中 AOSP checkForRelayout() 快速路径（零整窗 requestLayout）
        if (networkStyle != 0) {
            nsvCls?.let { cls ->
                resolveNetworkSpeedViewFields(cls)
                runCatching {
                    cls.declaredMethods.filter {
                        (it.name == "updateNetworkSpeed" || it.name.startsWith("updateNetworkSpeed$")) && it.parameterCount == 0
                    }.createBeforeHooks { param ->
                        val meter = param.thisObject as? View ?: return@createBeforeHooks
                        if (SLOT_TEXT_ICON_TAG == meter.tag) return@createBeforeHooks
                        // 跳过不可见宿主窗口/容器中的隐藏 NetworkSpeedView，同时标记为脏，
                        // 待该宿主窗口恢复可见时立刻补刷最新网速，避免切回桌面后残留在旧速度。
                        if (!StatusBarRefreshClock.isParentAlphaVisible(meter)) {
                            dirtyMeters.add(meter)
                            param.result = null
                            return@createBeforeHooks
                        }
                        dirtyMeters.remove(meter)
                        if (applyNetworkSpeedToMeter(meter)) {
                            param.result = null
                        }
                    }
                }.onFailure { e ->
                    XposedLog.e(TAG, lpparam.packageName, "failed to hook NetworkSpeedView.updateNetworkSpeed: ${e.message}", e)
                }
            }
        }

        // 2. NetworkSpeedController.updateText(String[]) 运行在主线程（Choreographer.doFrame）：
        //    绝不在主线程发起 ConnectivityManager / TrafficStats Binder IPC，直接读取后台预采样结果。
        runCatching {
            val controllerCls = nscCls ?: return
            mContextField = runCatching {
                controllerCls.getDeclaredField("mContext").apply { isAccessible = true }
            }.getOrNull()

            controllerCls.findMethod { name("updateText"); paramCount(1) }.createBeforeHook { param ->
                val mContext = (mContextField?.get(param.thisObject) as? Context)
                    ?: (param.thisObject.getObjectField("mContext") as? Context)
                    ?: return@createBeforeHook

                // 息屏时暂停刷新
                if (!StatusBarRefreshClock.isScreenInteractive(mContext)) {
                    param.result = null
                    return@createBeforeHook
                }

                val nowElapsed = SystemClock.elapsedRealtime()
                val prepared = preparedSpeedRef.get()
                if (prepared == null || nowElapsed - prepared.sampledAtMs > 2000L) {
                    // 未命中后台预采样（冷启动首帧或旧 ROM 路径）时异步补采，绝不阻塞主线程
                    scheduleAsyncSample(mContext)
                }

                if (dirtyMeters.isNotEmpty()) {
                    flushDirtyMetersIfVisible()
                }
                if (prepared != null && prepared.hasCustomText) {
                    sharedStrArr[0] = prepared.primary
                    sharedStrArr[1] = prepared.secondary
                    param.args[0] = sharedStrArr
                } else if (networkStyle != 0) {
                    // 尚未完成首次采样时保持当前文本（或空），避免退回系统单行格式闪烁
                    sharedStrArr[0] = prepared?.primary ?: ""
                    sharedStrArr[1] = prepared?.secondary ?: ""
                    param.args[0] = sharedStrArr
                }
            }
        }.onFailure { e ->
            XposedLog.e(TAG, lpparam.packageName, "hook failed by network speed: ${e.message}", e)
        }
    }

    /**
     * 供 NetworkSpeedSpacing 在 NetworkSpeedController 后台 Handler (mBgHandler) 上于整秒前 35ms 调用，
     * 将全部 ConnectivityManager / TrafficStats 采样与字符串格式化留在后台线程完成。
     */
    @JvmStatic
    @RequiresPermission(Manifest.permission.ACCESS_NETWORK_STATE)
    fun preSampleOnBackground(context: Context?) {
        val ctx = context ?: return
        if (!StatusBarRefreshClock.isScreenInteractive(ctx)) return
        sampleAndFormatLocked(ctx.applicationContext ?: ctx)
    }

    @RequiresPermission(Manifest.permission.ACCESS_NETWORK_STATE)
    private fun scheduleAsyncSample(context: Context) {
        if (!asyncSampleInFlight.compareAndSet(false, true)) return
        val appCtx = context.applicationContext ?: context
        ThreadPoolManager.execute {
            try {
                if (StatusBarRefreshClock.isScreenInteractive(appCtx)) {
                    sampleAndFormatLocked(appCtx)
                }
            } catch (_: Throwable) {
            } finally {
                asyncSampleInFlight.set(false)
            }
        }
    }

    @RequiresPermission(Manifest.permission.ACCESS_NETWORK_STATE)
    private fun sampleAndFormatLocked(mContext: Context) {
        synchronized(sampleLock) {
            ensureNetworkCallback(mContext)
            updateNetworkSpeed(mContext)

            val format = options.current()
            val txLow = txSpeed < lowLevel
            val rxLow = rxSpeed < lowLevel
            val txArrow = when (format.icon) {
                2 -> if (txLow) "△" else "▲"
                3 -> if (txLow) " ▵" else " ▴"
                4 -> if (txLow) " ☖" else " ☗"
                5 -> "↑"
                6 -> "⇧"
                else -> ""
            }
            val rxArrow = when (format.icon) {
                2 -> if (rxLow) "▽" else "▼"
                3 -> if (rxLow) " ▿" else " ▾"
                4 -> if (rxLow) " ⛉" else " ⛊"
                5 -> "↓"
                6 -> "⇩"
                else -> ""
            }

            val txStr = if (hideLow && !allHideLow && txLow) "" else {
                val v = humanReadableByteCount(mContext, txSpeed)
                if (format.swap) "$txArrow$v" else "$v$txArrow"
            }
            val rxStr = if (hideLow && !allHideLow && rxLow) "" else {
                val v = humanReadableByteCount(mContext, rxSpeed)
                if (format.swap) "$rxArrow$v" else "$v$rxArrow"
            }
            val totalStr = if (needTotal) humanReadableByteCount(mContext, txSpeed + rxSpeed) else ""

            val isLowSpeed = hideLow && (txSpeed + rxSpeed) < lowLevel
            val isAllLowSpeed = hideLow && allHideLow && txLow && rxLow

            var out0 = ""
            val out1 = ""
            var hasCustom = true
            when (networkStyle) {
                1, 2 -> {
                    out0 = if (isLowSpeed) "" else totalStr
                }
                3 -> {
                    out0 = if (isAllLowSpeed) "" else joinDirections(txStr, rxStr)
                }
                4 -> {
                    out0 = if (isAllLowSpeed) "" else "$txStr\n$rxStr"
                }
                else -> {
                    if (isLowSpeed) {
                        out0 = ""
                    } else {
                        hasCustom = false
                    }
                }
            }

            preparedSpeedRef.set(PreparedSpeed(out0, out1, hasCustom, SystemClock.elapsedRealtime()))
        }
    }

    // 单行仅显示一个方向时复用该方向的文字，不为隐藏的一侧留空格。
    private fun joinDirections(upload: String, download: String): String = when {
        upload.isEmpty() -> download
        download.isEmpty() -> upload
        else -> "$upload $download"
    }

    @RequiresPermission(Manifest.permission.ACCESS_NETWORK_STATE)
    private fun ensureNetworkCallback(context: Context) {
        if (networkCallbackRegistered) return
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        // 初始化一次当前连接态（此时已在后台线程）
        networkConnected = queryConnectedState(cm)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                networkConnected = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
            }

            override fun onLost(network: Network) {
                networkConnected = queryConnectedState(cm)
            }
        }
        runCatching {
            cm.registerDefaultNetworkCallback(cb)
            registeredConnectivityManager = cm
            registeredNetworkCallback = cb
            networkCallbackRegistered = true
        }
    }

    private fun unregisterNetworkCallback() {
        val cm = registeredConnectivityManager
        val cb = registeredNetworkCallback
        registeredConnectivityManager = null
        registeredNetworkCallback = null
        networkCallbackRegistered = false
        if (cm != null && cb != null) {
            runCatching { cm.unregisterNetworkCallback(cb) }
        }
    }

    @RequiresPermission(Manifest.permission.ACCESS_NETWORK_STATE)
    private fun queryConnectedState(cm: ConnectivityManager): Boolean {
        return runCatching {
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        }.getOrDefault(true)
    }

    private fun applyNetworkSpeedToMeter(meter: View): Boolean {
        val numberField = mNetworkSpeedNumberField ?: return false
        val numberTextField = mNetworkSpeedNumberTextField ?: return false
        val number = numberField.get(meter) as? CharSequence ?: return false
        val numberText = numberTextField.get(meter) as? TextView ?: return false
        // 确保非固定宽度模式下保持原生 WRAP_CONTENT，避免热重载遗留宽度导致截断省略号
        val fixedW = userFixedWidth
        if (fixedW <= 10) {
            val mLp = meter.layoutParams
            if (legacyMeterWidth && mLp != null && mLp.width != ViewGroup.LayoutParams.WRAP_CONTENT) {
                mLp.width = ViewGroup.LayoutParams.WRAP_CONTENT
                meter.layoutParams = mLp
            }
            val container = numberText.parent as? View
            if (container != null && container !== meter) {
                val cLp = container.layoutParams
                if (cLp != null && cLp.width != ViewGroup.LayoutParams.WRAP_CONTENT) {
                    cLp.width = ViewGroup.LayoutParams.WRAP_CONTENT
                    container.layoutParams = cLp
                }
            }
            val nLp = numberText.layoutParams
            if (nLp != null && nLp.width != ViewGroup.LayoutParams.WRAP_CONTENT) {
                nLp.width = ViewGroup.LayoutParams.WRAP_CONTENT
                numberText.layoutParams = nLp
            }
        }
        StatusBarRefreshClock.setTextPreservingLayout(numberText, number)
        return true
    }

    private fun flushDirtyMetersIfVisible() {
        if (dirtyMeters.isEmpty()) return
        val iter = dirtyMeters.iterator()
        while (iter.hasNext()) {
            val meter = iter.next()
            if (!meter.isAttachedToWindow) {
                iter.remove()
                continue
            }
            if (!StatusBarRefreshClock.isParentAlphaVisible(meter)) continue
            iter.remove()
            runCatching { applyNetworkSpeedToMeter(meter) }
        }
    }

    private fun resolveNetworkSpeedViewFields(cls: Class<*>) {
        mNetworkSpeedNumberField = findFieldInHierarchy(cls, "mNetworkSpeedNumber")
        mNetworkSpeedNumberTextField = findFieldInHierarchy(cls, "mNetworkSpeedNumberText")
    }

    private fun findFieldInHierarchy(cls: Class<*>, name: String): Field? {
        var c: Class<*>? = cls
        while (c != null && c != Any::class.java) {
            try {
                return c.getDeclaredField(name).apply { isAccessible = true }
            } catch (_: NoSuchFieldException) {
                c = c.superclass
            }
        }
        return null
    }

    private val getTxBytesMethod by lazy {
        runCatching {
            TrafficStats::class.java.getDeclaredMethod("getTxBytes", String::class.java).apply {
                isAccessible = true
            }
        }.getOrNull()
    }

    private val getRxBytesMethod by lazy {
        runCatching {
            TrafficStats::class.java.getDeclaredMethod("getRxBytes", String::class.java).apply {
                isAccessible = true
            }
        }.getOrNull()
    }

    @Volatile
    private var cachedInterfaceNames: Array<String> = emptyArray()

    @Volatile
    private var lastInterfaceScanMs: Long = 0L
    private val interfaceScanInFlight = AtomicBoolean(false)

    private fun scheduleInterfaceRefreshIfNeeded(nowMs: Long) {
        if (cachedInterfaceNames.isNotEmpty() && nowMs - lastInterfaceScanMs < 10000L) {
            return
        }
        if (!interfaceScanInFlight.compareAndSet(false, true)) return
        ThreadPoolManager.execute {
            try {
                val names = ArrayList<String>(4)
                val list = NetworkInterface.getNetworkInterfaces()
                if (list != null) {
                    while (list.hasMoreElements()) {
                        val iFace = list.nextElement()
                        if (iFace.isUp && !iFace.isVirtual && !iFace.isLoopback && !iFace.isPointToPoint) {
                            val name = iFace.name
                            if (!name.isNullOrEmpty()) {
                                names.add(name)
                            }
                        }
                    }
                }
                cachedInterfaceNames = names.toTypedArray()
                lastInterfaceScanMs = SystemClock.elapsedRealtime()
            } catch (_: Throwable) {
            } finally {
                interfaceScanInFlight.set(false)
            }
        }
    }

    private fun getTrafficBytes(out: LongArray) {
        out[0] = 0L // tx
        out[1] = 0L // rx

        runCatching {
            val txMethod = getTxBytesMethod
            val rxMethod = getRxBytesMethod
            if (txMethod == null || rxMethod == null) {
                out[0] = TrafficStats.getTotalTxBytes()
                out[1] = TrafficStats.getTotalRxBytes()
                return
            }
            scheduleInterfaceRefreshIfNeeded(SystemClock.elapsedRealtime())
            val names = cachedInterfaceNames
            if (names.isEmpty()) {
                out[0] = TrafficStats.getTotalTxBytes()
                out[1] = TrafficStats.getTotalRxBytes()
                return
            }
            for (name in names) {
                out[0] += txMethod.invoke(null, name) as Long
                out[1] += rxMethod.invoke(null, name) as Long
            }
        }.onFailure { t ->
            cachedInterfaceNames = emptyArray()
            lastInterfaceScanMs = 0L
            XposedLog.e(TAG, this.lpparam.packageName, t)
            out[0] = TrafficStats.getTotalTxBytes()
            out[1] = TrafficStats.getTotalRxBytes()
        }
    }

    //  网速计算与隐藏相关
    @SuppressLint("DefaultLocale")
    private fun humanReadableByteCount(ctx: Context, bytes: Long): String {
        try {
            if (cachedUnits == null) {
                val modRes = getModuleRes(ctx)
                cachedUnitSuffix = if (PrefsBridge.getBoolean("system_ui_statusbar_network_speed_sec_unit")) "" else modRes.getString(R.string.system_ui_statusbar_network_speed_Bs)
                val unitsStr = modRes.getString(R.string.system_ui_statusbar_network_speed_speedunits)
                cachedUnits = when {
                    unitsStr.isNotEmpty() -> unitsStr.toCharArray()
                    else -> charArrayOf('K', 'M', 'G')
                }
            }

            val units = cachedUnits!!
            val unitSuffix = cachedUnitSuffix ?: ""

            val value: Double
            val expIndex: Int

            if (bytes >= GB) {
                value = bytes / GB
                expIndex = 2
            } else if (bytes >= MB) {
                value = bytes / MB
                expIndex = 1
            } else {
                value = bytes / KB
                expIndex = 0
            }

            val valueStr = if (value < 100.0f) String.format("%.1f", value) else String.format("%.0f", value)
            val pre = units.getOrElse(expIndex) { if (expIndex >= 2) 'G' else if (expIndex == 1) 'M' else 'K' }
            return if (networkStyle == 2) {
                "$valueStr\n${pre}$unitSuffix"
            } else {
                "$valueStr${pre}$unitSuffix"
            }
        } catch (t: Throwable) {
            XposedLog.e(TAG, this.lpparam.packageName, t)
            return ""
        }
    }

    @RequiresPermission(Manifest.permission.ACCESS_NETWORK_STATE)
    private fun updateNetworkSpeed(mContext: Context) {
        val isConnected = if (networkCallbackRegistered) {
            networkConnected
        } else {
            val cm = mContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            if (cm != null) queryConnectedState(cm) else true
        }

        if (!isConnected) {
            if (txSpeed != 0L || rxSpeed != 0L) {
                txSpeed = 0L
                rxSpeed = 0L
            }
            return
        }

        val nowNanos = System.nanoTime()
        var interval = nowNanos - measureTimeNanos

        if (measureTimeNanos == 0L || interval <= 0L) {
            measureTimeNanos = nowNanos
            getTrafficBytes(sampleTrafficBuf)
            txBytesTotal = sampleTrafficBuf[0]
            rxBytesTotal = sampleTrafficBuf[1]
            txSpeed = 0L
            rxSpeed = 0L
            return
        }

        if (interval < 150_000_000L) {
            measureTimeNanos = nowNanos
            return
        }
        if (interval > 10_000_000_000L) {
            interval = 10_000_000_000L
        }
        measureTimeNanos = nowNanos

        getTrafficBytes(sampleTrafficBuf)
        val newTxBytes = sampleTrafficBuf[0]
        val newRxBytes = sampleTrafficBuf[1]

        if (txBytesTotal != 0L || rxBytesTotal != 0L) {
            newTxBytesFixed = (newTxBytes - txBytesTotal).takeIf { it >= 0 } ?: 0
            newRxBytesFixed = (newRxBytes - rxBytesTotal).takeIf { it >= 0 } ?: 0

            val seconds = interval / 1_000_000_000.0
            txSpeed = (newTxBytesFixed / seconds).roundToLong()
            rxSpeed = (newRxBytesFixed / seconds).roundToLong()
        } else {
            txSpeed = 0L
            rxSpeed = 0L
        }

        txBytesTotal = newTxBytes
        rxBytesTotal = newRxBytes
    }
}