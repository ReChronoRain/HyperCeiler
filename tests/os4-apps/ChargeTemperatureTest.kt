// SPDX-License-Identifier: AGPL-3.0-or-later
package com.miui.powercenter.nightcharge

import android.content.Context
import android.content.Intent
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery.BatteryTemperature
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery.ChargeTemperatureUpdates
import java.util.Locale
import kotlin.concurrent.thread

/** 用同名测试类模拟混淆后的温度方法及干扰方法。 */
object ChargeProtectFragment {
    @JvmStatic private fun renamed(c: Context) = c.toString()
    @JvmStatic private fun other(c: Context) = c.toString()
    @JvmStatic @JvmSynthetic private fun wrapper(c: Context) = renamed(c)

    /** 公开方法即使参数相同也不应被选中。 */
    @JvmStatic fun exposed(c: Context) = c.toString()
    @JvmStatic private fun wrong(c: String) = c
    private fun member(c: Context) = c.toString()
}

private fun checkSelection() {
    val methods = ChargeProtectFragment::class.java.declaredMethods.associateBy { it.name }
    val target = methods.getValue("renamed")
    val noise = listOf("wrapper", "exposed", "wrong", "member").map { methods.getValue(it) }
    check(BatteryTemperature.formatter(noise) == null)
    check(BatteryTemperature.formatter(noise + target) == target)
    check(BatteryTemperature.formatter(noise + target + methods.getValue("other")) == null)
}

private fun checkReading() {
    check(BatteryTemperature.read(Context()) == null)
    check(BatteryTemperature.read(Context(Intent(null))) == null)
    check(BatteryTemperature.read(Context(Intent(400), denied = true)) == null)
    check(BatteryTemperature.read(Context(Intent(404))) == 404)
    check(BatteryTemperature.display(404, Locale.CHINA) == "40.4℃")
    check(BatteryTemperature.display(-39, Locale.CHINA) == "-3.9℃")
    check(BatteryTemperature.fromBattery(Intent(-501)) == null)
    check(BatteryTemperature.fromBattery(Intent(1001)) == null)
}

private fun checkLifecycle() {
    // 内容相同的两个页面也应独立订阅，关闭一个页面不应影响另一个。
    data class Screen(val id: Int)
    val first = Screen(1)
    val second = Screen(1)
    val context = Context()
    val oldRow = Any()
    val row = Any()
    val writes = mutableListOf<Pair<Any, String>>()
    val errors = mutableListOf<Throwable>()
    fun generation() = ChargeTemperatureUpdates(
        update = { target, label -> writes.add(target to label) },
        onError = { errors.add(it) }
    )
    val updates = generation()
    repeat(50) {
        updates.bind(first, context, oldRow)
        val retired = context.receivers.single()
        updates.bind(first, context, row)
        val live = context.receivers.single()
        retired.onReceive(context, Intent(257))
        live.onReceive(context, Intent(211, "unrelated"))
        live.onReceive(context, Intent(null))
        live.onReceive(context, Intent(319))
        check(writes.single() == row to BatteryTemperature.display(319))
        writes.clear()
        updates.unbind(first)
        updates.unbind(first)
        live.onReceive(context, Intent(219))
        check(writes.isEmpty() && context.receivers.isEmpty())
    }
    check(context.registrations == 100 && context.removals == 100)

    context.denied = true
    check(runCatching { updates.bind(first, context, oldRow) }.exceptionOrNull() is SecurityException)
    context.denied = false
    updates.bind(first, context, oldRow)
    updates.bind(second, context, row)
    check(context.receivers.size == 2)
    updates.unbind(first)
    val live = context.receivers.single()
    live.onReceive(context, Intent(320))
    check(writes.single() == row to BatteryTemperature.display(320))
    updates.bind(first, context, oldRow)
    val delayed = context.receivers.toList()
    thread { updates.close() }.join()
    check(context.receivers.isEmpty() && context.removals == context.registrations)
    updates.close()
    updates.bind(first, context, oldRow)
    check(context.receivers.isEmpty())
    val replacement = generation()
    replacement.bind(second, context, row)
    delayed.forEach { it.onReceive(context, Intent(201)) }
    check(writes.size == 1)
    context.receivers.single().onReceive(context, Intent(345))
    check(writes.last() == row to BatteryTemperature.display(345))
    replacement.close()
    val draining = generation()
    draining.bind(second, context, row)
    val inFlight = Intent(369).apply { whileReading = { thread { draining.close() }.join() } }
    val beforeClose = writes.size
    context.receivers.single().onReceive(context, inFlight)
    check(writes.size == beforeClose) { "关闭后仍写入旧行" }
    check(context.receivers.isEmpty() && context.removals == context.registrations && errors.isEmpty())
}

/** 检查温度方法识别、读数边界和页面订阅的释放。 */
fun main() {
    checkSelection()
    checkReading()
    checkLifecycle()
    println("测试通过")
}
