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
package com.sevtinge.hyperceiler.libhook.rules.tsmclient

import android.app.Activity
import android.nfc.NfcAdapter
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.sevtinge.hyperceiler.libhook.R
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool
import io.github.lingqiqi5211.ezhooktool.core.callMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.afterHookMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.beforeHookMethod
import org.lsposed.hiddenapibypass.HiddenApiBypass

object AutoNfc : BaseHook() {
    private const val CARD_PAGE = "com.miui.tsmclient.ui.quick.DoubleClickActivity"

    override fun init() {
        val session = CardSession()
        registerHotReloadCleanup(session::close)
        // 同一实例从后台返回也会再次启动。短暂弹窗导致的暂停不算离开刷卡页。
        Activity::class.java.afterHookMethod("onStart") { param ->
            val page = param.thisObject as? Activity ?: return@afterHookMethod
            if (page.javaClass.name == CARD_PAGE) session.enter(page)
        }
        Activity::class.java.beforeHookMethod("onStop") { param ->
            val page = param.thisObject as? Activity ?: return@beforeHookMethod
            if (page.javaClass.name == CARD_PAGE) session.leave(page)
        }
        setResReplacement(
            "com.miui.tsmclient", "string", "nfc_off_hint", R.string.tsmclient_nfc_turning_on
        )
        setResReplacement(
            "com.miui.tsmclient", "string", "immediately_open", R.string.tsmclient_nfc_turn_on_manually
        )
    }

    private class CardSession : Runnable {
        private val handler = Handler(Looper.getMainLooper())
        private val pages = linkedSetOf<Activity>()
        private var owned: NfcAdapter? = null
        private var attempts = 0
        private var closed = false

        @Synchronized
        fun enter(page: Activity) {
            if (closed || page.isFinishing || page.isDestroyed || !pages.add(page) || pages.size > 1) return
            val adapter = runCatching {
                NfcAdapter.getDefaultAdapter(page.applicationContext)
            }.getOrNull() ?: return
            // 正在切换的 NFC 也不归模块管理。无法读出初始状态时，保留系统手动入口。
            if (adapter.request("getAdapterState") != NfcAdapter.STATE_OFF) return
            if (adapter.request("enable") != true) {
                showFailure(page)
                return
            }
            owned = adapter
            attempts = 0
            handler.postDelayed(this, 300)
        }

        @Synchronized
        override fun run() {
            val adapter = owned ?: return
            val page = pages.lastOrNull() ?: return
            if (page.isFinishing || page.isDestroyed) return
            if (!runCatching { adapter.isEnabled }.getOrDefault(false)) {
                if (++attempts < 15) handler.postDelayed(this, 300) else {
                    if (adapter.request("getAdapterState") == NfcAdapter.STATE_OFF) owned = null
                    showFailure(page)
                }
                return
            }
            // 复用刷卡页自身检查。字段可能随版本重排，不能按顺序清除布尔值。
            runCatching {
                val helper = page.javaClass.declaredFields.singleOrNull {
                    it.type.name == "com.miui.tsmclient.entity.CTAHelper"
                } ?: return
                helper.isAccessible = true
                helper.get(page)?.callMethod("check")
            }
        }

        @Synchronized
        fun leave(page: Activity) {
            if (pages.remove(page) && pages.isEmpty()) restore()
        }

        @Synchronized
        fun close() {
            closed = true
            pages.clear()
            restore()
        }

        private fun restore() {
            handler.removeCallbacks(this)
            val adapter = owned ?: return
            owned = null
            adapter.request("disable")
        }

        private fun NfcAdapter.request(method: String): Any? = runCatching {
            HiddenApiBypass.invoke(NfcAdapter::class.java, this, method)
        }.getOrNull()

        private fun showFailure(page: Activity) {
            runCatching {
                val text = AppsTool.getModuleRes(page).getString(R.string.tsmclient_nfc_turn_on_failed)
                Toast.makeText(page, text, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
