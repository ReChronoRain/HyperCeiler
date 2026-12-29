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
package com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui

import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.view.View
import android.widget.FrameLayout
import android.widget.SeekBar
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.mSupportSV
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool.initPct
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool.mPct
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool.removePct
import io.github.lingqiqi5211.ezhooktool.core.callMethod
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getIntField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNullAs
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import java.util.WeakHashMap

object NewShowVolumePct {

    private val streamCache = WeakHashMap<Any, Int>()
    @JvmStatic
    fun initLoader(classLoader: ClassLoader) {
        val volumePanelViewControllerClazz by lazy {
            loadClass("com.android.systemui.miui.volume.VolumePanelViewController", classLoader)
        }
        if (isMoreHyperOSVersion(4f)) {
            VolumePanelLevel.resolve(volumePanelViewControllerClazz)?.let { level ->
                hookPanel(volumePanelViewControllerClazz, level)
                return
            }
        }
        val volumePanelViewControllerListener by lazy {
            if (isMoreHyperOSVersion(3f)) {
                loadClass($$"miui.systemui.controlcenter.panel.main.volume.VolumeSliderController$seekBarListener$1", classLoader)
            } else {
                loadClass($$"com.android.systemui.miui.volume.VolumePanelViewController$VolumeSeekBarChangeListener", classLoader)
            }
        }

        volumePanelViewControllerClazz.findMethod { name("showVolumePanelH") }.createAfterHook {
                val mVolumeView =
                    it.thisObject.getObjectField("mVolumeView") as View
                val windowView = mVolumeView.parent as FrameLayout
                initPct(windowView, 3)
            }

        mVolumeDisable(volumePanelViewControllerClazz)
        onProgressChanged(volumePanelViewControllerListener, mSupportSV)
    }

    private fun hookPanel(type: Class<*>, level: VolumePanelLevel) {
        // ADJUST_SAME opens the panel without a slider event. Read the actual active stream on show.
        val show = type.findMethod { name("showVolumePanelH") }
        val dismiss = type.findMethod { name("dismissH") }
        show.createAfterHook { param ->
            val panel = param.thisObject ?: return@createAfterHook
            val host = panel.getObjectFieldOrNull("mVolumePanelView") as? FrameLayout
                ?: (panel.getObjectFieldOrNull("mVolumeView") as? View)?.parent as? FrameLayout
                ?: return@createAfterHook
            if (mPct != null && (mPct.tag != 3 || mPct.parent !== host)) return@createAfterHook
            initPct(host, 3)
            updatePanel(panel, level)
        }
        dismiss.createAfterHook { param ->
            val panel = param.thisObject ?: return@createAfterHook
            val label = mPct ?: return@createAfterHook
            if (label.tag == 3 && label.parent != null &&
                (label.parent === panel.getObjectFieldOrNull("mVolumePanelView") ||
                    label.parent === (panel.getObjectFieldOrNull("mVolumeView") as? View)?.parent)
            ) removePct(label)
        }
        type.declaredMethods.firstOrNull {
            it.name == "updateVolumeColumnSliderH" && it.parameterCount == 3
        }?.createAfterHook { param ->
            val panel = param.thisObject ?: return@createAfterHook
            updatePanel(panel, level, param.args[0])
        }
        val listener = type.declaredClasses.firstOrNull { it.simpleName == "VolumeSeekBarChangeListener" }
        listener?.declaredMethods?.firstOrNull {
            it.name == "onProgressChanged" && it.parameterCount == 3
        }?.createAfterHook { param ->
            if (param.args[2] != true) return@createAfterHook
            val panel = param.thisObject.getObjectFieldOrNull("this$0") ?: return@createAfterHook
            val column = param.thisObject.getObjectFieldOrNull("mColumn") ?: return@createAfterHook
            val bar = param.args[0] as? SeekBar ?: return@createAfterHook
            updatePanel(panel, level, column, param.args[1] as? Int, bar.max)
        }
    }

    @SuppressLint("SetTextI18n")
    private fun updatePanel(
        panel: Any, level: VolumePanelLevel, changed: Any? = null,
        progress: Int? = null, maximum: Int = 0
    ) {
        val label = mPct ?: return
        if (label.tag != 3) return
        val percent = runCatching {
            val active = level.active(panel) ?: return@runCatching null
            if (changed != null && changed !== active) return
            level.percent(active, mSupportSV, progress, maximum)
        }.getOrNull()
        if (percent == null) {
            label.visibility = View.GONE
            return
        }
        val text = "$percent%"
        if (label.text != text) label.text = text
        label.visibility = View.VISIBLE
    }

    private fun mVolumeDisable(clazz: Class<*>) {
        clazz.findMethod { name("dismissH") }.createAfterHook {
                removePct(mPct)
            }
    }

    private fun getOrCacheStream(volumeColumn: Any): Int {
        streamCache[volumeColumn]?.let { return it }
        val stream = try {
            volumeColumn.getObjectFieldOrNullAs<Int>("stream")
                ?: (volumeColumn.callMethod("getStream") as? Int)
                ?: -1
        } catch (_: Throwable) {
            -1
        }
        streamCache[volumeColumn] = stream
        return stream
    }

    @SuppressLint("SetTextI18n")
    private fun onProgressChanged(clazz: Class<*>, mSupportSV: Boolean) {
        clazz.findMethod { name("onProgressChanged") }.createAfterHook {
                var nowLevel = -233
                var mTag = 0
                var currentLevel: Int
                val seekBar = it.args[0] as SeekBar
                val arg1 = it.args[1] as Int
                val arg2 = it.args[2] as Boolean
                val isObj: Any = if (isMoreHyperOSVersion(3f)) {
                    it.thisObject.getObjectFieldOrNull("this$0")
                } else {
                    it.thisObject
                } ?: return@createAfterHook

                if (mPct != null && mPct.tag != null) {
                    mTag = mPct.tag as Int
                }

                if (nowLevel == arg1 || mTag != 3 || mPct == null) return@createAfterHook

                val mColumn =
                    isObj.getObjectFieldOrNull("mColumn") ?: return@createAfterHook
                val ss = mColumn.getObjectFieldOrNull("ss") ?: return@createAfterHook

                if (getOrCacheStream(mColumn) == 10) return@createAfterHook

                currentLevel = if (arg2) {
                    arg1
                } else {
                    val anim = mColumn.getObjectFieldOrNullAs<ObjectAnimator>("anim")
                    if (anim == null || !anim.isRunning) return@createAfterHook
                    mColumn.getIntField("animTargetProgress")
                }

                nowLevel = currentLevel
                mPct.visibility = View.VISIBLE

                val levelMin = ss.getIntField("levelMin")
                if (levelMin > 0 && currentLevel < levelMin * 1000) {
                    currentLevel = levelMin * 1000
                }

                val max = seekBar.max
                val maxLevel = max / 1000
                if (currentLevel != 0) {
                    val i3 = maxLevel - 1
                    currentLevel =
                        if (currentLevel == max) maxLevel else (currentLevel * i3 / max) + 1
                }

                mPct.text = if (((currentLevel * 100) / maxLevel) == 100 && mSupportSV) {
                    "200%"
                } else {
                    ((currentLevel * 100) / maxLevel).toString() + "%"
                }
            }
    }
}
