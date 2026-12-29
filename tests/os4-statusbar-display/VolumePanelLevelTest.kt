// SPDX-License-Identifier: AGPL-3.0-or-later
// Compile together with VolumePanelLevel.kt using a JDK and Kotlin.
package com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui

private class ControlCenter
private class NoLevels(val stream: Int, val ss: String)
private class Mismatch {
    fun getActiveColumn() = NoLevels(3, "")
}
private class StreamState(
    @JvmField var level: Int, @JvmField var levelMin: Int, @JvmField var levelMax: Int
)
private class VolumeColumn(val stream: Int, var ss: StreamState?)
private class Panel(var activeColumn: VolumeColumn?)

fun main() {
    check(VolumePanelLevel.resolve(ControlCenter::class.java) == null)
    check(VolumePanelLevel.resolve(Mismatch::class.java) == null)
    val levels = checkNotNull(VolumePanelLevel.resolve(Panel::class.java))
    val panel = Panel(null)
    check(levels.active(panel) == null)
    val music = VolumeColumn(3, null)
    panel.activeColumn = music
    check(levels.active(panel) === music)
    check(levels.percent(music, false) == null)
    val state = StreamState(7, 0, 15)
    music.ss = state
    check(levels.percent(music, true) == 46)
    check(levels.percent(music, true, 0, 15000) == 0)
    check(levels.percent(music, true, 1000, 15000) == 6)
    check(levels.percent(music, true, 15000, 15000) == 200)
    check(levels.percent(music, false, 15100, 15000) == 100)
    check(levels.percent(music, true, 3, 0) == null)
    state.level = 15
    check(levels.percent(music, false) == 100 && levels.percent(music, true) == 200)
    val call = VolumeColumn(0, state)
    panel.activeColumn = call
    check(levels.active(panel) === call && levels.percent(call, true) == 100)
    check(levels.percent(VolumeColumn(10, state), false) == null)
    state.level = 0
    state.levelMin = 1
    check(levels.percent(call, false) == 6 && levels.percent(call, false, 0, 15000) == 6)
    state.levelMax = 0
    check(levels.percent(call, false) == null)
    state.levelMax = Int.MAX_VALUE
    check(levels.percent(call, false, Int.MAX_VALUE - 1, Int.MAX_VALUE) in 99..100)
    println("PASS OS4 volume panel initial level, stream switch, slider, minimum, boost and incompatible panels")
}
