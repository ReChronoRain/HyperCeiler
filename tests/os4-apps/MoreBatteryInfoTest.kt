// SPDX-License-Identifier: AGPL-3.0-or-later
import android.os.Handler
import android.os.Message
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery.ChargeInfoRefresh
import java.lang.ref.WeakReference

private class ChargeHandler(fragment: Any) : Handler() {
    override fun handleMessage(message: Message) {}
    val owner = WeakReference(fragment)
    var chargeUpdates = 0
    private fun a(flag: Any, fragment: Any) { error("health must remain system-owned") }
    private fun b() { error("cycle/date callback must not be invoked again") }
    private fun c() { chargeUpdates++ }
    private fun other() { error("ambiguous count callback") }
    private fun wrongReturn() = 1
    companion object { @JvmStatic private fun wrongStatic() { error("static callback") } }
}

private class OlderChargeHandler : Handler() {
    override fun handleMessage(message: Message) {}
}
private class OtherHandler : Handler()

fun testMoreBatteryInfo() {
    val fragment = Any()
    val handler = ChargeHandler(fragment)
    val owner = handler.javaClass
    val older = OlderChargeHandler::class.java
    val other = OtherHandler::class.java
    check(ChargeInfoRefresh.selectHandler(listOf(Runnable::class.java, owner)) == owner)
    check(ChargeInfoRefresh.selectHandler(listOf(older, other)) == older)
    check(ChargeInfoRefresh.selectHandler(listOf(older, owner)) == null)
    check(ChargeInfoRefresh.selectHandler(listOf(Any::class.java, other)) == null)
    val methods = owner.declaredMethods.associateBy { it.name }
    val noise = listOf("a", "wrongReturn", "wrongStatic").map { methods.getValue(it) }
    val count = methods.getValue("c")
    val refresh = ChargeInfoRefresh(owner, noise + count)
    check(refresh.isCurrent(handler, fragment))
    check(!refresh.isCurrent(handler, Any()))
    handler.owner.clear()
    check(!refresh.isCurrent(handler, fragment))
    val active = ChargeHandler(fragment)
    var text = ""
    val display = { label: String -> text = label }
    for ((what, payload) in listOf(2 to true, 2 to "32℃", 3 to "32℃", 1 to false, 1 to null, 1 to "")) {
        refresh.fillMissing(active, what, payload, display) { true }
    }
    check(text.isEmpty() && active.chargeUpdates == 0)
    refresh.fillMissing(active, 1, "31.7℃", display) { true }
    check(text == "31.7℃" && active.chargeUpdates == 1)
    refresh.fillMissing(active, 1, "正常", display) { false }
    check(text == "正常" && active.chargeUpdates == 1)
    for (candidates in listOf(noise, listOf(count, methods.getValue("other")))) {
        val unknown = ChargeInfoRefresh(owner, candidates)
        unknown.fillMissing(active, 1, "36℃", display) { true }
        check(text == "36℃" && active.chargeUpdates == 1)
    }
    println("PASS: retained charge rows, typed messages, single callback, ambiguous matches and stale fragments")
}
