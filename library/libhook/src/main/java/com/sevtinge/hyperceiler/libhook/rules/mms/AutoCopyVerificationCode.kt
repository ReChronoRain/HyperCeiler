/*
 * This file is part of HyperCeiler.

 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.

 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.

 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.

 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.sevtinge.hyperceiler.libhook.rules.mms

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.PersistableBundle
import android.os.SystemClock
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook

object AutoCopyVerificationCode : BaseHook() {
    private const val EXTRA_TEXT = "extra_text"
    private const val EXTRA_IS_VERIFICATION_CODE = "is_verification_code"
    private const val EXTRA_FUNCTION_TYPE = "function_type"
    private const val FUNCTION_COPY = "function_copy"
    private const val COPY_RECEIVER = "com.android.mms.transaction.VerificationCodeCopyReceiver"
    private const val SAME_CODE_WINDOW_MS = 60_000L

    @Volatile
    private var lastCopiedCode: String? = null

    @Volatile
    private var lastCopiedAt = 0L

    override fun init() {
        // MiuiMms 18.x（HyperOS 4）把验证码通知里的「复制」从 Activity 型
        // PendingIntent 改成了 Broadcast 型（VerificationCodeCopyReceiver），
        // 只 hook getActivity 会一直拿不到 extra_text。
        // 「已读 / 删除 / 稍后处理」同样携带 extra_text，strict 只认验证码标记，
        // 避免把普通短信内容塞进剪贴板。
        debugProtect("hook PendingIntent.getBroadcast/4") {
            PendingIntent::class.java.findMethod {
                name("getBroadcast")
                parameterTypes(Context::class.java, Int::class.java, Intent::class.java, Int::class.java)
            }.createAfterHook { handlePendingIntent(it.args, true) }
        }
        debugProtect("hook PendingIntent.getBroadcast/5") {
            PendingIntent::class.java.findMethod {
                name("getBroadcast")
                parameterTypes(
                    Context::class.java, Int::class.java, Intent::class.java,
                    Int::class.java, Bundle::class.java
                )
            }.createAfterHook { handlePendingIntent(it.args, true) }
        }
        debugProtect("hook PendingIntent.getService/4") {
            PendingIntent::class.java.findMethod {
                name("getService")
                parameterTypes(Context::class.java, Int::class.java, Intent::class.java, Int::class.java)
            }.createAfterHook { handlePendingIntent(it.args, true) }
        }
        debugProtect("hook PendingIntent.getService/5") {
            PendingIntent::class.java.findMethod {
                name("getService")
                parameterTypes(
                    Context::class.java, Int::class.java, Intent::class.java,
                    Int::class.java, Bundle::class.java
                )
            }.createAfterHook { handlePendingIntent(it.args, true) }
        }
        debugProtect("hook PendingIntent.getActivity/4") {
            PendingIntent::class.java.findMethod {
                name("getActivity")
                parameterTypes(Context::class.java, Int::class.java, Intent::class.java, Int::class.java)
            }.createAfterHook { handlePendingIntent(it.args, false) }
        }
        debugProtect("hook PendingIntent.getActivity/5") {
            PendingIntent::class.java.findMethod {
                name("getActivity")
                parameterTypes(
                    Context::class.java, Int::class.java, Intent::class.java,
                    Int::class.java, Bundle::class.java
                )
            }.createAfterHook { handlePendingIntent(it.args, false) }
        }
    }

    private fun handlePendingIntent(args: Array<out Any?>, strict: Boolean) {
        val context = args.getOrNull(0) as? Context
        val intent = args.getOrNull(2) as? Intent
        if (context == null || intent == null) return
        val code = intent.verificationCode(strict)
        if (code == null || isRepeatedCopy(code)) return
        context.copyVerificationCodeToClipboard(code)
        XposedLog.d(TAG, "New verification code: $code")
    }

    private fun Intent.verificationCode(strict: Boolean): String? {
        val text = getStringExtra(EXTRA_TEXT)?.trim().orEmpty()
        return when {
            text.isEmpty() -> null
            hasVerificationCodeMark() -> text
            !strict && text.looksLikeVerificationCode() -> text
            else -> null
        }
    }

    private fun Intent.hasVerificationCodeMark(): Boolean {
        val functionType = getStringExtra(EXTRA_FUNCTION_TYPE)
        return getBooleanExtra(EXTRA_IS_VERIFICATION_CODE, false) ||
                functionType == FUNCTION_COPY ||
                component?.className == COPY_RECEIVER
    }

    private fun String.looksLikeVerificationCode(): Boolean {
        val normalized = replace(" ", "").replace("-", "")
        return normalized.length in 4..8 &&
                normalized.any { it.isDigit() } &&
                normalized.all { it.isLetterOrDigit() }
    }

    private fun isRepeatedCopy(code: String): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (code == lastCopiedCode && now - lastCopiedAt < SAME_CODE_WINDOW_MS) return true
        lastCopiedCode = code
        lastCopiedAt = now
        return false
    }

    @SuppressLint("ServiceCast")
    private fun Context.copyVerificationCodeToClipboard(text: CharSequence) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = ClipData.newPlainText("verification_code", text)
        val extras = PersistableBundle()
        extras.putBoolean("mms_is_ververification_code", true)
        clip.description.extras = extras
        clipboard.setPrimaryClip(clip)
    }
}
