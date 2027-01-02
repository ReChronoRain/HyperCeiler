// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.voiceassist

import java.util.Collections
import java.util.concurrent.FutureTask

fun main() {
    checkTranslationApis()
    val policy = WeChatTranslationPolicy()
    val wx = "com.tencent.mm"
    val other = "com.tencent.mm.clone"
    val stock = setOf(wx)
    fun blocked(packages: Set<String>, pkg: String = wx) = policy.check(packages) { pkg in packages }

    check(blocked(stock))
    policy.duringAction(true) {
        check(!blocked(stock))
        check(stock == setOf(wx))
        check(!blocked(stock, other))
        check(blocked(setOf(other), other))
        check(blocked(Collections.unmodifiableSet(setOf(wx, other))))
        check(policy.check(null) { true })
        policy.duringAction(false) { check(blocked(stock)) }
        check(!blocked(stock))
        val worker = FutureTask { blocked(stock) }
        Thread(worker).start()
        check(worker.get())

        val mutable = linkedSetOf(wx, other, "old")
        check(blocked(mutable, other))
        check(policy.check(mutable) {
            check(wx in mutable && other in mutable)
            mutable.remove("old")
            mutable.add("new")
            wx in mutable
        })
        check(mutable == setOf(wx, other, "new"))
        val absent = hashSetOf(other)
        check(blocked(absent, other) && absent == setOf(other))
        val caseInsensitive = sortedSetOf(String.CASE_INSENSITIVE_ORDER, wx.uppercase())
        check(blocked(caseInsensitive))
    }
    check(blocked(stock))
    val mutable = hashSetOf(wx)
    policy.duringAction(true) { check(blocked(mutable)) }
    // 同一服务只查一次，失败后重试，不能跨服务复用或扩展到非手动路径。
    val service = Any()
    var queries = 0
    check(!policy.verifiedFor(service) { error("非手动请求不应查询版本") })
    repeat(1000) {
        policy.duringAction(true) { check(policy.verifiedFor(service) { queries++; true }) }
    }
    check(queries == 1)
    policy.duringAction(true) {
        val next = Any()
        check(!policy.verifiedFor(next) { false })
        check(policy.verifiedFor(next) { queries++; true })
        check(policy.verifiedFor(service) { queries++; true })
        check(queries == 3)
        check(blocked(setOf(wx, other)))
    }
    val failure = RuntimeException("模拟回调异常")
    check(runCatching {
        policy.duringAction(true) {
            policy.check(stock) { throw failure }
        }
    }.exceptionOrNull() === failure)
    check(mutable == stock && blocked(stock))
    policy.duringAction(true) {
        policy.retire()
        check(!policy.verifiedFor(service) { error("停用后不能复用服务") })
        check(blocked(stock) && blocked(mutable))
    }
    println("通过。微信手动翻译、服务版本缓存、应用隔离、作用域、清理和资源均已核对")
}
