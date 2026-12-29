// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen

private class Record(@JvmField var mHasShownAfterUnlock: Boolean, val allowed: Boolean)
private class Entry(@JvmField var mSbn: Record?)
private object Filter {
    @JvmStatic fun forceHideOnKeyguard(entry: Entry): Boolean =
        entry.mSbn?.let { !it.allowed || it.mHasShownAfterUnlock } ?: true

    @JvmStatic fun forceHideOnKeyguard(entry: Any): Boolean = entry !is Entry
}
private class InstanceFilter {
    fun forceHideOnKeyguard(entry: Entry): Boolean = entry.mSbn == null
}
private object WrongReturn {
    @JvmStatic fun forceHideOnKeyguard(entry: Entry): Int = entry.hashCode()
}
private class FrozenRecord(@JvmField val mHasShownAfterUnlock: Boolean)
private class FrozenEntry(@JvmField var mSbn: FrozenRecord?)
private object FrozenFilter {
    @JvmStatic fun forceHideOnKeyguard(entry: FrozenEntry): Boolean = entry.mSbn == null
}

fun main() {
    val type = Entry::class.java
    val history = checkNotNull(KeyguardHistory.resolve(Filter::class.java, type))
    check(history.filter.parameterTypes.single() == type)
    check(KeyguardHistory.resolve(InstanceFilter::class.java, type) == null)
    check(KeyguardHistory.resolve(WrongReturn::class.java, type) == null)
    check(KeyguardHistory.resolve(FrozenFilter::class.java, FrozenEntry::class.java) == null)
    check(runCatching { KeyguardHistory.resolve(Any::class.java, type) }.exceptionOrNull() is NoSuchMethodException)
    val entry = Entry(null)
    check(!history.clearIfShown(null) && !history.clearIfShown(entry))
    val blocked = Record(true, false)
    entry.mSbn = blocked
    check(history.clearIfShown(entry) && Filter.forceHideOnKeyguard(entry))
    check(!history.clearIfShown(entry))
    val allowed = Record(true, true)
    entry.mSbn = allowed
    check(Filter.forceHideOnKeyguard(entry))
    check(history.clearIfShown(entry) && !Filter.forceHideOnKeyguard(entry))
    // Feed the same sequence of post-unlock transitions and repeated checks to both strategies.
    val legacy = Record(false, true)
    var oldWrites = 0
    var newWrites = 0
    repeat(10_000) { i ->
        if (i % 10 == 0) {
            legacy.mHasShownAfterUnlock = true
            allowed.mHasShownAfterUnlock = true
        }
        legacy.mHasShownAfterUnlock = false
        oldWrites++
        if (history.clearIfShown(entry)) newWrites++
        check(allowed.mHasShownAfterUnlock == legacy.mHasShownAfterUnlock)
    }
    check(oldWrites == 10_000 && newWrites == 1_000)
    println("PASS JVM keyguard history, writes $oldWrites -> $newWrites on 10000 checks with 1000 transitions")
}
