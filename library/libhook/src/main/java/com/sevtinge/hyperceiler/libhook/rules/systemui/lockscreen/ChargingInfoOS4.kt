/*
 * This file is part of HyperCeiler, licensed under AGPL-3.0-or-later.
 */
package com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen

import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.widget.TextView
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import java.lang.ref.WeakReference

/** OS4 builds the text inline in updateDeviceEntryIndication. Type 3 is also
 * used for error messages, so only decorate the normal clickable charge item. */
object ChargingInfoOS4 : BaseHook() {
    override fun init() {
        val controller = findClass("com.android.systemui.statusbar.KeyguardIndicationController")
        val rotate = findClass("com.android.systemui.keyguard.KeyguardIndicationRotateTextViewController")
        val item = findClass("com.android.systemui.keyguard.KeyguardIndication")
        fun Class<*>.field(name: String) = getDeclaredField(name).apply { isAccessible = true }
        val plugged = controller.field("mPowerPluggedIn")
        val visible = controller.field("mVisible")
        val dozing = controller.field("mDozing")
        val charged = controller.field("mPowerCharged")
        // OS4 selects "charged" by level, while mPowerCharged also includes
        // STATUS_FULL. Some controllers report the latter below 100 percent.
        val level = runCatching { controller.field("mBatteryLevel") }.getOrNull()
            ?.takeIf { it.type == Int::class.javaPrimitiveType }
        val defender = controller.field("mBatteryDefender")
        val view = controller.field("mLockScreenIndicationView")
        val rotation = controller.field("mRotateTextViewController")
        val message = item.field("mMessage")
        val action = item.field("mOnClickListener")
        val update = controller.getDeclaredMethod("updateDeviceEntryIndication", Boolean::class.javaPrimitiveType)
            .apply { isAccessible = true }
        val publish = rotate.getDeclaredMethod("updateIndication", Int::class.javaPrimitiveType, item,
            Boolean::class.javaPrimitiveType)
        val timed = PrefsBridge.getBoolean("system_ui_lock_screen_show_spacing_value")
        val interval = ChargeReadingOS4.intervalMillis(PrefsBridge.getInt("system_ui_lock_screen_show_spacing", 6))
        val showTemp = PrefsBridge.getBoolean("system_ui_show_battery_temperature")
        val showMa = PrefsBridge.getBoolean("system_ui_show_charging_c_more")
        val main = Handler(Looper.getMainLooper())
        var current = WeakReference<Any>(null)
        var lastItem = WeakReference<Any>(null)
        var stopped = false
        fun active(owner: Any) = visible.getBoolean(owner) && !dozing.getBoolean(owner) &&
            plugged.getBoolean(owner) && !defender.getBoolean(owner) &&
            ChargeReadingOS4.isChargingHint(level?.getInt(owner), charged.getBoolean(owner))

        val refresh = Runnable {
            val owner = current.get() ?: return@Runnable
            runCatching {
                if (!stopped && active(owner) && (view.get(owner) as? TextView)?.isShown == true)
                    update.invoke(owner, false)
            }
        }
        registerHotReloadCleanup {
            stopped = true
            main.removeCallbacks(refresh)
            current.clear()
        }
        update.createBeforeHook {
            if (!stopped && Looper.myLooper() === main.looper) {
                current = WeakReference(it.thisObject)
                main.removeCallbacks(refresh)
            }
        }
        publish.createBeforeHook { param ->
            if (stopped || param.isSkipped || param.args[0] != 3 || Looper.myLooper() !== main.looper)
                return@createBeforeHook
            val owner = current.get() ?: return@createBeforeHook
            val indication = param.args[1] ?: return@createBeforeHook
            runCatching {
                if (rotation.get(owner) !== param.thisObject || !active(owner) ||
                    action.get(indication) == null || lastItem.get() === indication) return@runCatching
                val textView = view.get(owner) as? TextView ?: return@runCatching
                val stock = message.get(indication) as? String ?: return@runCatching
                val context = textView.context
                val manager = context.getSystemService(BatteryManager::class.java) ?: return@runCatching
                val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                    ?: return@runCatching
                val result = ChargeReadingOS4.append(
                    stock, manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW),
                    battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0),
                    if (showTemp) battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) else null,
                    showMa
                )
                if (result != stock) {
                    if (textView.maxLines == 1) {
                        textView.isSingleLine = false
                        textView.maxLines = 2
                    }
                    message.set(indication, result)
                    lastItem = WeakReference(indication)
                }
                if (timed) {
                    main.removeCallbacks(refresh)
                    main.postDelayed(refresh, interval)
                }
            }
        }
    }
}
