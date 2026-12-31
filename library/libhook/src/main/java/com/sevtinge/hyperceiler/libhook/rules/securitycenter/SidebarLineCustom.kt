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
package com.sevtinge.hyperceiler.libhook.rules.securitycenter

import android.app.Application
import android.content.Context
import android.content.res.Resources
import android.graphics.Paint
import android.util.Log
import com.sevtinge.hyperceiler.libhook.BuildConfig
import android.graphics.drawable.Drawable
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion

private const val COLOR_RESOURCE_TYPE = "color"

/** 设置页和手机管家共用相同的资源判定。 */
object SidebarLineColors {
    /** 提供原始颜色的手机管家包名。 */
    const val PACKAGE = "com.miui.securitycenter"

    /** 默认色资源名，深浅两种颜色共用该前缀。 */
    const val BASE = "sidebar_line_color"

    /** 三种颜色都归当前手机管家所有且可读时才支持自定义。 */
    @JvmStatic
    fun supported(res: Resources): Boolean = read(res) != null

    /** 注册前一次读完原色，避免读到已经替换过的值。 */
    fun read(res: Resources): IntArray? {
        return try {
            val names = arrayOf(BASE, "${BASE}_dark", "${BASE}_light")
            IntArray(names.size) { index ->
                val id = res.getIdentifier(names[index], COLOR_RESOURCE_TYPE, PACKAGE)
                if (id == 0 || res.getResourcePackageName(id) != PACKAGE) return null
                res.getColor(id, null)
            }
        } catch (_: RuntimeException) {
            null
        }
    }
}

/**
 * 在手机管家初始化侧栏提示线时同步画笔和动画颜色。
 *
 * 只使用提示线自身的访问器，避免误改描边和其他同色控件。仅当画笔仍用原色时同步换色，
 * 以保留宿主的透明状态。注册失败时允许按资源名回退，其他错误继续交给调用方。
 * 调试版仅记录固定阶段，不记录颜色、设置内容、包名或异常文本。
 */
object SidebarLineCustom : BaseHook() {
    private fun stage(code: String) {
        if (BuildConfig.DEBUG) Log.i("HCTargetPath", "LINE $code")
    }

    private fun declined(code: String): Boolean {
        stage(code)
        return false
    }

    private const val SIDEBAR = "com.miui.dock.sidebar."

    /** 同一套映射只处理手机管家原色，未知颜色保持不变。 */
    private class Palette(
        val original: IntArray,
        val selected: IntArray
    ) {
        /** 按宿主原色选择用户配置，其他颜色原样返回。 */
        fun replace(color: Int): Int = when (color) {
            original[0] -> selected[0]
            original[1] -> selected[1]
            original[2] -> selected[2]
            else -> color
        }
    }

    private fun Palette.syncInitialPaintAndAnimationColor(line: Any?, getColor: Method, setColor: Method, getPaint: Method) {
        try {
            val color = getColor.invoke(null, line) as Int
            val paint = getPaint.invoke(null, line) as? Paint ?: return
            val replacement = replace(color)
            if (color == replacement) return
            stage("INITIAL_REPLACE")
            setColor.invoke(null, line, replacement)
            if (paint.color == color) paint.color = replacement
        } catch (error: ReflectiveOperationException) {
            XposedLog.e(TAG, SidebarLineColors.PACKAGE, "读取提示线初始颜色失败", error)
        }
    }

    private fun findUniqueStaticAccessor(owner: Class<*>, result: Class<*>, vararg args: Class<*>): Method? =
        owner.declaredMethods.singleOrNull {
            Modifier.isStatic(it.modifiers) && it.returnType == result && it.parameterTypes.contentEquals(args)
        }?.apply { isAccessible = true }

    private fun installDrawable(selected: IntArray): Boolean {
        if (Application.getProcessName() != "${SidebarLineColors.PACKAGE}:ui") return declined("WRONG_PROCESS")
        val loader = getClassLoader()
        var active: Palette? = null
        fun read(context: Context): Palette? {
            if (context.packageName != SidebarLineColors.PACKAGE) return null
            val colors = SidebarLineColors.read(context.resources) ?: return null
            if (colors[0] == colors[1] || colors[1] == colors[2] || colors[2] == colors[0]) {
                stage("SAME_COLORS")
                return null
            }
            return Palette(colors, selected).also { active = it }
        }
        val params = findClassIfExists(SIDEBAR + "SidebarColorParams", loader) ?: return declined("NO_PARAMS")
        val owner = sequenceOf("SidebarLineDrawable", "f")
            .mapNotNull { findClassIfExists(SIDEBAR + it, loader) }
            .singleOrNull { type ->
                Drawable::class.java.isAssignableFrom(type) && type.declaredFields.count { it.type == params } == 1
            } ?: return declined("NO_DRAWABLE")
        val int = Int::class.javaPrimitiveType!!
        val constructor = owner.declaredConstructors.singleOrNull { member ->
            val args = member.parameterTypes
            val hasContext = args.size == 3 && args[0] == Context::class.java
            hasContext && args[1] == int && args[2].name.startsWith(SIDEBAR)
        } ?: return declined("NO_CONSTRUCTOR")
        val getColor = findUniqueStaticAccessor(owner, int, owner) ?: return declined("NO_GET_COLOR")
        val setColor = findUniqueStaticAccessor(owner, Void.TYPE, owner, int) ?: return declined("NO_SET_COLOR")
        val getPaint = findUniqueStaticAccessor(owner, Paint::class.java, owner) ?: return declined("NO_GET_PAINT")
        // 颜色动画仅在目标改变时启动。排除 Drawable.setAlpha，不拦截逐帧绘制。
        val update = owner.declaredMethods.singleOrNull {
            val instanceMethod = !Modifier.isStatic(it.modifiers) && it.name != "setAlpha"
            instanceMethod && it.returnType == Void.TYPE && it.parameterTypes.singleOrNull() == int
        } ?: return declined("NO_UPDATE")

        stage("SHAPE_MATCH")
        val initial = findAndHookConstructor(owner, Context::class.java, int, constructor.parameterTypes[2],
            object : IMethodHook {
                override fun after(param: HookParam) {
                    stage("DRAWABLE_NEW")
                    // 使用绘制对象实际收到的宿主资源。只在初次构造时查表。
                    val context = param.args.firstOrNull() as? Context ?: return
                    val palette = active ?: read(context) ?: run {
                        stage("NO_TABLE")
                        return
                    }
                    palette.syncInitialPaintAndAnimationColor(param.thisObject, getColor, setColor, getPaint)
                }
            }) ?: return declined("NO_HANDLE")
        var installed = false
        try {
            installed = hookMethod(update, object : IMethodHook {
                override fun before(param: HookParam) {
                    val color = param.args[0] as? Int ?: return
                    val mapped = active?.replace(color) ?: return
                    stage(if (mapped != color) "REPLACE" else "KEEP")
                    if (mapped != color) param.args[0] = mapped
                }
            }) != null
            stage(if (installed) "BOUND" else "NO_UPDATE_HANDLE")
            return installed
        } finally {
            if (!installed) initial.unhook()
        }
    }

    /** 旧系统保留原路径，四代优先用目标类加载器注册，避免错过应用挂载。 */
    override fun init() {
        val default = PrefsBridge.getInt("security_center_sidebar_line_color_default", -1294740525)
        val dark = PrefsBridge.getInt("security_center_sidebar_line_color_dark", -6842473)
        val light = PrefsBridge.getInt("security_center_sidebar_line_color_light", -872415232)
        val pkg = SidebarLineColors.PACKAGE
        val base = SidebarLineColors.BASE
        if (!isHyperOSVersion(4f)) {
            stage("OLD_OS")
            setResReplacement(pkg, COLOR_RESOURCE_TYPE, base, default)
            setResReplacement(pkg, COLOR_RESOURCE_TYPE, "${base}_dark", light)
            setResReplacement(pkg, COLOR_RESOURCE_TYPE, "${base}_light", dark)
            return
        }

        if (installDrawableOrAllowFallback(intArrayOf(default, dark, light))) return
        stage("WAIT_APP")
        var registered = false
        runOnApplicationAttach { context ->
            stage(if (context.packageName == pkg) "APP" else "OTHER_APP")
            if (!registered && context.packageName == pkg) {
                val original = SidebarLineColors.read(context.resources)
                stage(if (original != null) "TABLE" else "NO_TABLE")
                if (original != null) {
                    registered = true
                    // 未识别的组件保留按资源名称替换的路径。
                    setObjectReplacement(pkg, COLOR_RESOURCE_TYPE, base, default)
                    setObjectReplacement(pkg, COLOR_RESOURCE_TYPE, "${base}_dark", dark)
                    setObjectReplacement(pkg, COLOR_RESOURCE_TYPE, "${base}_light", light)
                }
            }
        }
    }

    private fun installDrawableOrAllowFallback(selected: IntArray): Boolean =
        runCatching { installDrawable(selected) }.getOrElse { failure ->
            when (failure) {
                is LinkageError -> declined("TYPE_ERROR")
                is Exception -> declined("REFLECTION_ERROR")
                else -> throw failure
            }
        }
}
