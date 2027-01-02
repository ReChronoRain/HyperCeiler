// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.voiceassist

import java.util.Collections
import java.util.concurrent.FutureTask

/** 在主机上核对资源、两版小爱接口以及微信手动翻译的作用域和清理行为。 */
fun main() {
    checkTranslationResources()
    checkTranslationApis()
    val policy = WeChatTranslationPolicy()
    checkActionScope(policy)
    checkServiceLifecycle(policy)
    println("通过。微信手动翻译、服务版本缓存、应用隔离、作用域、清理和资源均已核对")
}

private fun WeChatTranslationPolicy.blocked(packages: Set<String>, pkg: String = TEST_WECHAT_PACKAGE) =
    check(packages) { pkg in packages }

private fun checkActionScope(policy: WeChatTranslationPolicy) {
    val wx = TEST_WECHAT_PACKAGE
    val other = "$wx.clone"
    val stock = setOf(wx)
    check(policy.blocked(stock))
    policy.duringAction(true) {
        check(!policy.blocked(stock))
        check(stock == setOf(wx))
        check(!policy.blocked(stock, other))
        check(policy.blocked(setOf(other), other))
        check(policy.blocked(Collections.unmodifiableSet(setOf(wx, other))))
        check(policy.check(null) { true })
        policy.duringAction(false) { check(policy.blocked(stock)) }
        check(!policy.blocked(stock))
        val worker = FutureTask { policy.blocked(stock) }
        Thread(worker).start()
        check(worker.get())

        val mutable = linkedSetOf(wx, other, "old")
        check(policy.blocked(mutable, other))
        check(policy.check(mutable) {
            check(wx in mutable && other in mutable)
            mutable.remove("old")
            mutable.add("new")
            wx in mutable
        })
        check(mutable == setOf(wx, other, "new"))
        val absent = hashSetOf(other)
        check(policy.blocked(absent, other) && absent == setOf(other))
        val caseInsensitive = sortedSetOf(String.CASE_INSENSITIVE_ORDER, wx.uppercase())
        check(policy.blocked(caseInsensitive))
    }
    check(policy.blocked(stock))
}

private fun checkServiceLifecycle(policy: WeChatTranslationPolicy) {
    val wx = TEST_WECHAT_PACKAGE
    val stock = setOf(wx)
    val mutable = hashSetOf(wx)
    policy.duringAction(true) { check(policy.blocked(mutable)) }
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
        check(policy.blocked(setOf(wx, "$wx.clone")))
    }
    val failure = RuntimeException("模拟回调异常")
    check(runCatching {
        policy.duringAction(true) {
            policy.check(stock) { throw failure }
        }
    }.exceptionOrNull() === failure)
    check(mutable == stock && policy.blocked(stock))
    policy.duringAction(true) {
        policy.retire()
        check(!policy.verifiedFor(service) { error("停用后不能复用服务") })
        check(policy.blocked(stock) && policy.blocked(mutable))
    }
}
