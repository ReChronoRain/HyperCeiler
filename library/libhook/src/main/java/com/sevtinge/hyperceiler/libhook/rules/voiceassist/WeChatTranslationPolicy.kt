// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.voiceassist

import java.lang.ref.WeakReference
import java.util.Collections

internal class WeChatTranslationPolicy {
    private val manual = ThreadLocal<Boolean>()
    @Volatile private var retired = false

    @Volatile private var verified: WeakReference<Any>? = null

    fun retire() {
        retired = true
        verified = null
    }

    // 只复用同一服务实例的成功校验。服务重建或校验失败时重新读取，停止后不再放行。
    fun verifiedFor(service: Any, verify: () -> Boolean): Boolean {
        if (!isManual()) return false
        if (verified?.get() === service) return true
        if (!verify() || retired) return false
        verified = WeakReference(service)
        return true
    }

    fun isManual() = !retired && manual.get() == true

    fun <T> duringAction(requested: Boolean, original: () -> T): T {
        val previous = manual.get()
        manual.set(requested)
        return try {
            original()
        } finally {
            if (previous == null) manual.remove() else manual.set(previous)
        }
    }

    fun check(packages: Set<*>?, original: () -> Boolean): Boolean {
        // 已核对的小爱版本只检查前台包是否在原集合中。每次重新校验该集合，
        // 仅当它仍是只含微信的原生只读集合时，才处理当前线程的手动请求。
        if (!isManual() || packages == null) return original()
        if (packages.javaClass != SINGLETON || WECHAT != packages.single()) {
            return original()
        }
        val blocked = original()
        return blocked && retired
    }

    companion object {
        private const val WECHAT = "com.tencent.mm"
        private val SINGLETON = Collections.singleton(WECHAT).javaClass
    }
}
