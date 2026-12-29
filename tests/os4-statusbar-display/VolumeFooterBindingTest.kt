// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui

private open class Widget
private class Controls : Widget()
private open class ExpandLayout(var open: Boolean = false) {
    fun isExpanded() = open
}
private class Dialog : ExpandLayout() {
    val controls = Controls()
    var visible = true
    var button = true
    fun getRingerModeLayout(): Widget = controls
    fun updateFooterVisibility(request: Boolean) {
        visible = request
        button = request && !open
    }
    fun showH(ready: Runnable?) {
        visible = true
        ready?.run()
    }
}
@Suppress("UNUSED_PARAMETER", "unused")
private class Legacy : ExpandLayout() {
    private val mRingerModeLayout = Controls()
    fun updateFooterVisibility(request: Boolean) = Unit
    fun showH() = Unit
}
@Suppress("UNUSED_PARAMETER", "unused")
private class Unexpected : ExpandLayout() {
    val mRingerModeLayout = "not a view"
    fun updateFooterVisibility(request: Boolean) = Unit
}
@Suppress("UNUSED_PARAMETER", "unused")
private class DifferentMethod : ExpandLayout() {
    val mRingerModeLayout = Controls()
    fun updateFooterVisibility(request: Int) = Unit
}
@Suppress("UNUSED_PARAMETER", "unused")
private class Faulty : ExpandLayout() {
    fun getRingerModeLayout(): Controls = error("not inflated")
    fun updateFooterVisibility(request: Boolean) = Unit
}

fun main() {
    val d = Dialog()
    val binding = checkNotNull(VolumeFooterBinding.resolve(d.javaClass, Widget::class.java))
    fun apply() {
        val view = binding.collapsedFooter(d)
        if (view != null) {
            check(view === d.controls)
            d.visible = false
        }
    }
    repeat(4) {
        for (open in listOf(false, true, false)) {
            d.open = open
            for (request in listOf(false, true)) {
                binding.update.invoke(d, request)
                apply()
                check(d.visible == (open && request))
                check(d.button == (request && !open))
            }
            checkNotNull(binding.show).invoke(d, *arrayOfNulls<Runnable>(1))
            apply()
            check(d.visible == open)
        }
    }
    val legacy = Legacy()
    val older = checkNotNull(VolumeFooterBinding.resolve(legacy.javaClass, Widget::class.java))
    check(older.show == null && older.collapsedFooter(legacy) is Controls)
    legacy.open = true
    check(older.collapsedFooter(legacy) == null)
    check(binding.collapsedFooter(legacy) == null)
    check(VolumeFooterBinding.resolve(Unexpected::class.java, Widget::class.java) == null)
    check(VolumeFooterBinding.resolve(DifferentMethod::class.java, Widget::class.java) == null)
    val faulty = Faulty()
    check(checkNotNull(VolumeFooterBinding.resolve(faulty.javaClass, Widget::class.java)).collapsedFooter(faulty) == null)
    println("PASS 24 footer transitions, 12 show events, legacy and incompatible shapes")
}
