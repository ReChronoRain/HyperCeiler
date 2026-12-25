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
package com.sevtinge.hyperceiler.libhook.rules.screenrecorder

import android.content.Context
import android.content.Intent
import android.media.MediaMuxer
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Broadcasts screen recording start and stop state to SystemUI for status bar hiding.
 */
object HideStatusBarOnRecord : BaseHook() {
    const val ACTION_RECORD_STATE = "com.sevtinge.hyperceiler.module.action.SCREEN_RECORD_STATE"
    const val EXTRA_RECORDING = "recording"
    private const val RECORDER_SERVICE_CLASS = "com.miui.screenrecorder.service.RecorderService"
    private const val SYSTEMUI_PACKAGE = "com.android.systemui"

    private val recordingActive = AtomicBoolean(false)
    private var serviceContextRef: WeakReference<Context>? = null

    override fun init() {
        registerHotReloadCleanup { sendRecordState(false) }

        val serviceClass = loadClass(RECORDER_SERVICE_CLASS, lpparam.classLoader)
        serviceClass.findMethod { name("onCreate") }.createAfterHook { param ->
            val context = param.thisObject as? Context
            if (context != null) {
                val appContext = context.applicationContext ?: context
                serviceContextRef = WeakReference(appContext)
            }
        }
        serviceClass.findMethod { name("onDestroy") }.createAfterHook {
            sendRecordState(false)
        }

        hookAllConstructors(MediaMuxer::class.java, object : IMethodHook {
            override fun after(param: HookParam) {
                sendRecordState(true)
            }
        })
        MediaMuxer::class.java.findMethod { name("stop") }.createAfterHook {
            sendRecordState(false)
        }
        MediaMuxer::class.java.findMethod { name("release") }.createAfterHook {
            sendRecordState(false)
        }
    }

    private fun sendRecordState(recording: Boolean) {
        if (!recordingActive.compareAndSet(!recording, recording)) return
        val context = serviceContextRef?.get() ?: return
        runCatching {
            val intent = Intent(ACTION_RECORD_STATE).apply {
                setPackage(SYSTEMUI_PACKAGE)
                putExtra(EXTRA_RECORDING, recording)
                addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            }
            context.sendBroadcast(intent)
        }.onFailure { err ->
            XposedLog.w(TAG, packageName, "Failed to broadcast recording state=$recording", err)
        }
    }
}
