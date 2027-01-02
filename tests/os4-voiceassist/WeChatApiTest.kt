// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.voiceassist

// 仅模拟声明与类型，不加载任何小爱或微信安装包。
@Suppress("UNUSED_PARAMETER")
private class LegacyService {
    fun B0() = true

    companion object {
        @JvmField val O1 = setOf("com.tencent.mm")
        @JvmStatic fun n0(service: LegacyService, language: zq1.h) = Unit
    }
}

@Suppress("UNUSED_PARAMETER")
private class CurrentService {
    fun y1() = true

    companion object {
        @JvmField val V = setOf("com.tencent.mm")
        @JvmStatic fun j1(service: CurrentService, language: zs0.f) = Unit
    }
}

@Suppress("UNUSED_PARAMETER")
private class WrongService {
    fun y1() = true

    companion object {
        @JvmField var V = setOf("com.tencent.mm")
        @JvmStatic fun j1(service: WrongService, language: zs0.f) = Unit
    }
}

@Suppress("UNUSED_PARAMETER")
private class LegacyBottom {
    fun onTransBtnClick(on: Boolean) = Unit
    fun onRetryBtnClick() = Unit
}

@Suppress("UNUSED_PARAMETER")
private class LegacySide {
    fun onSideTransBtnClick(on: Boolean) = Unit
}

@Suppress("UNUSED_PARAMETER")
private class CurrentBottom {
    fun c(on: Boolean) = Unit
    fun e() = Unit
}

@Suppress("UNUSED_PARAMETER")
private class CurrentSide {
    fun b(on: Boolean) = Unit
}

@Suppress("UNUSED_PARAMETER")
private class WrongSide {
    fun b(on: Boolean) = on
}

internal fun checkTranslationApis() {
    val older = WeChatTranslationApi.V82
    val current = WeChatTranslationApi.V84
    val oldBottom = LegacyBottom::class.java
    val oldSide = LegacySide::class.java
    val newBottom = CurrentBottom::class.java
    val newSide = CurrentSide::class.java
    val oldService = LegacyService::class.java
    val newService = CurrentService::class.java
    val oldLang = zq1.h::class.java
    val newLang = zs0.f::class.java
    check(older.accepts(508002100L, "8.2.100.12415"))
    check(current.accepts(508004031L, "8.4.31.1515"))
    for (api in listOf(older, current)) {
        check(!api.accepts(508004031L, "8.2.100.12415"))
        check(!api.accepts(508002100L, "8.4.31.1515"))
        check(!api.accepts(508004032L, "8.4.31.1515"))
        check(!api.accepts(508004031L, null))
        check(!api.accepts(508004031L, "8.4.31.1516"))
    }
    check(older.verify(oldService, oldBottom, oldSide, oldLang)?.name == "O1")
    check(current.verify(newService, newBottom, newSide, newLang)?.name == "V")
    check(older.verify(newService, newBottom, newSide, newLang) == null)
    check(current.verify(oldService, oldBottom, oldSide, oldLang) == null)
    check(current.verify(newService, oldBottom, newSide, newLang) == null)
    check(current.verify(newService, newBottom, oldSide, newLang) == null)
    check(current.verify(newService, newBottom, newSide, oldLang) == null)
    check(current.verify(newService, newBottom, WrongSide::class.java, newLang) == null)
    check(current.verify(WrongService::class.java, newBottom, newSide, newLang) == null)
}
