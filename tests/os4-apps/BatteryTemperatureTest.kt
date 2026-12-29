// SPDX-License-Identifier: AGPL-3.0-or-later
import android.content.Context
import android.content.Intent
import com.miui.powercenter.BatteryFragment
import com.miui.powercenter.OtherFragment
import com.miui.powercenter.nightcharge.ChargeProtectFragment
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery.BatteryTemperature

fun testBatteryTemperature() {
    val battery = BatteryFragment::class.java.declaredMethods.associateBy { it.name }
    val charge = ChargeProtectFragment::class.java.getDeclaredMethod("renamed", Context::class.java)
    val unrelated = OtherFragment::class.java.getDeclaredMethod("N0", Context::class.java)
    val noise = listOf("J0", "wrong", "number", "visible", "member").map { battery.getValue(it) } + unrelated
    check(BatteryTemperature.surfaceMethods(emptyList()).isEmpty())
    check(BatteryTemperature.surfaceMethods(noise).isEmpty())
    val displays = listOf(battery.getValue("N0"), charge)
    check(BatteryTemperature.surfaceMethods(displays + noise) == displays)
    check(BatteryTemperature.surfaceMethods(displays + battery.getValue("other")) == listOf(charge))
    check(BatteryTemperature.read(Context()) == null)
    check(BatteryTemperature.read(Context(Intent(null))) == null)
    check(BatteryTemperature.read(Context(Intent(302), denied = true)) == null)
    check(BatteryTemperature.read(Context(Intent(302))) == 302)
    check(BatteryTemperature.read(Context(Intent(-39))) == -39)
    check(BatteryTemperature.read(Context(Intent(0))) == 0)
    check(BatteryTemperature.fromBattery(Intent(Int.MIN_VALUE)) == null)
    check(BatteryTemperature.fromBattery(Intent(1001)) == null)
    check(BatteryTemperature.display(419, java.util.Locale.CHINA) == "41.9℃")
    check(BatteryTemperature.display(420, java.util.Locale.CHINA) == "42.0℃")
    check(BatteryTemperature.display(-1, java.util.Locale.GERMANY) == "-0,1℃")
    println("PASS: battery and charge labels, ambiguous and synthetic methods, missing and signed temperatures")
}
