package com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen

import android.os.Handler
import com.android.systemui.keyguard.KeyguardIndication
import com.android.systemui.statusbar.KeyguardIndicationController
import java.util.Locale

fun checkChargeHooks() {
    Locale.setDefault(Locale.US)
    ChargingInfoOS4.init()
    val owner = KeyguardIndicationController()
    val view = owner.mLockScreenIndicationView
    val battery = view.context.battery
    val rotate = owner.mRotateTextViewController
    val stock = "快速充电97%"
    fun publish(text: String = stock, listener: Any? = Any()): CharSequence {
        owner.next = KeyguardIndication(text, listener)
        owner.updateDeviceEntryIndication(false)
        return owner.next.mMessage
    }

    // Replay the earlier two-line reading and the newer level/status mismatch.
    check(publish("快速充电99%") == "快速充电99% · 38.3 ℃\n737 mA · 4.4 V · 3.22 W")
    check(!view.isSingleLine && view.maxLines == 2)
    owner.mBatteryLevel = 97
    battery.current = 0
    val charging = publish()
    check(charging == "$stock · 38.3 ℃\n0 mA · 4.4 V · 0.00 W")
    owner.mPowerCharged = true
    val zero = publish()
    check(zero == charging)
    rotate.updateIndication(3, owner.next, true)
    check(owner.next.mMessage == zero)
    check(Handler.tasks.values.single() == 3000L)
    owner.next = KeyguardIndication(stock)
    battery.current = -40000
    Handler.tasks.keys.single().run()
    check(owner.next.mMessage == "$stock · 38.3 ℃\n40 mA · 4.4 V · 0.17 W")
    val updates = owner.updates
    owner.mBatteryLevel = 100
    Handler.tasks.keys.single().run()
    check(owner.updates == updates)
    check(publish("已充满电") == "已充满电" && Handler.tasks.isEmpty())

    owner.mBatteryLevel = 97
    owner.mBatteryDefender = true
    check(publish("限制充电") == "限制充电")
    owner.mBatteryDefender = false
    check(publish("反向充电", null) == "反向充电")
    owner.mPowerPluggedIn = false
    check(publish() == stock)
    owner.mPowerPluggedIn = true
    owner.mDozing = true
    check(publish() == stock)
    owner.mDozing = false
    owner.mVisible = false
    check(publish() == stock)
    owner.mVisible = true
    check(Handler.tasks.isEmpty())
    battery.current = Int.MIN_VALUE
    check(publish() == stock)
    battery.current = 737000
    check(publish() != stock)
    ChargingInfoOS4.cleanup()
    check(Handler.tasks.isEmpty() && publish() == stock)
    println("PASS charge rule, 99/97/100%, zero, refresh, guard conditions and cleanup (JVM stand-ins)")
}
