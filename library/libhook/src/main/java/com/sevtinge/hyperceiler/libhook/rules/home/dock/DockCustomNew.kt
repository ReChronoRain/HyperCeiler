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
package com.sevtinge.hyperceiler.libhook.rules.home.dock

import android.content.res.Configuration
import android.graphics.Point
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion
import com.sevtinge.hyperceiler.libhook.utils.api.DisplayUtils.dp2px
import com.sevtinge.hyperceiler.libhook.utils.hookapi.blur.MiBlurUtilsKt.addMiBackgroundBlendColor
import com.sevtinge.hyperceiler.libhook.utils.hookapi.blur.MiBlurUtilsKt.clearAllBlur
import com.sevtinge.hyperceiler.libhook.utils.hookapi.blur.MiBlurUtilsKt.clearMiBackgroundBlendColor
import com.sevtinge.hyperceiler.libhook.utils.hookapi.blur.MiBlurUtilsKt.setBlurRoundRect
import com.sevtinge.hyperceiler.libhook.utils.hookapi.blur.MiBlurUtilsKt.setMiBackgroundBlendColors
import com.sevtinge.hyperceiler.libhook.utils.hookapi.blur.MiBlurUtilsKt.setMiViewBlurMode
import io.github.lingqiqi5211.ezhooktool.core.callStaticMethod
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.findMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldAs
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.function.Consumer

object DockCustomNew : BaseHook() {
    private const val DOCK_BLUR_VIEW_TAG = "hc_dock_blur_view"
    private const val HOT_RELOAD_DOCK_VIEW_KEY = "DockCustomNew.dockBlurView"

    override fun useDexKit() = !isMoreHyperOSVersion(4f)

    override fun initDexKit(): Boolean {
        showAnimationLambda
        return true
    }

    private val launcherClass by lazy {
        loadClassOrNull("com.miui.home.launcher.BaseLauncher")
            ?: loadClass("com.miui.home.launcher.Launcher")
    }

    private val animationCompatComplexClass by lazy {
        loadClass("com.miui.home.launcher.compat.UserPresentAnimationCompatComplex")
    }

    private val folderBlurUtilsClass by lazy {
        loadClassOrNull("com.miui.home.common.utils.MiuixMaterialBlurUtilities")
    }

    private val showAnimationLambda by lazy {
        requiredMember("ShowAnimationLambda") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass(
                        "com.miui.home.launcher.compat.UserPresentAnimationCompat",
                        StringMatchType.StartsWith
                    )
                    addInvoke {
                        name = "conversionValueFrom3DTo2D"
                    }
                    addInvoke {
                        name = "setTranslationZ"
                    }
                }
            }.singleOrNull()
        } as Method?
    }

    private var isSupportHyperMaterialBlur = false
    private var dockBlurViewRef: WeakReference<View>? = null
    private var lastAppliedDarkMode: Boolean? = null
    private var lastAppliedHyperMaterial: Boolean? = null

    private fun resolveHyperMaterialBlurSupport(): Boolean {
        return if (isMoreHyperOSVersion(3f)) {
            runCatching {
                folderBlurUtilsClass?.callStaticMethod("isSupportHyperMaterialBlur") as? Boolean ?: false
            }.getOrDefault(false)
        } else {
            false
        }
    }

    private fun rememberDockBlurView(view: View) {
        if (view.tag != DOCK_BLUR_VIEW_TAG) {
            view.tag = DOCK_BLUR_VIEW_TAG
        }
        val ref = WeakReference(view)
        dockBlurViewRef = ref
        putHotReloadRuntimeState(HOT_RELOAD_DOCK_VIEW_KEY, ref)
    }

    private fun findDockBlurViewInHotSeats(hotSeats: FrameLayout): View? {
        for (i in hotSeats.childCount - 1 downTo 0) {
            val child = hotSeats.getChildAt(i)
            if (child.tag == DOCK_BLUR_VIEW_TAG) {
                return child
            }
        }
        // Fallback for a dock blur view created by an older generation before tagging was added
        for (i in hotSeats.childCount - 1 downTo 0) {
            val child = hotSeats.getChildAt(i)
            if (child.javaClass == View::class.java && child.id == View.NO_ID) {
                return child
            }
        }
        return null
    }

    private fun resolveDockBlurView(launcher: Any? = null): View? {
        dockBlurViewRef?.get()?.let { return it }

        val savedRef = getHotReloadRuntimeState(HOT_RELOAD_DOCK_VIEW_KEY, WeakReference::class.java)
        (savedRef?.get() as? View)?.let { view ->
            dockBlurViewRef = WeakReference(view)
            return view
        }

        if (launcher != null) {
            val hotSeats = runCatching { launcher.getObjectFieldAs<FrameLayout>("mHotSeats") }.getOrNull()
            if (hotSeats != null) {
                findDockBlurViewInHotSeats(hotSeats)?.let { view ->
                    rememberDockBlurView(view)
                    return view
                }
            }
        }

        return null
    }

    private fun isDockBlurView(view: View): Boolean {
        return view === resolveDockBlurView() || view.tag == DOCK_BLUR_VIEW_TAG
    }

    private fun attachBlurLifecycleListener(view: View) {
        val listener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                isSupportHyperMaterialBlur = resolveHyperMaterialBlurSupport()
                v.addBlur(force = true)
            }

            override fun onViewDetachedFromWindow(v: View) {
                v.clearAllBlur()
                lastAppliedDarkMode = null
                lastAppliedHyperMaterial = null
            }
        }
        view.addOnAttachStateChangeListener(listener)
        registerHotReloadCleanup { view.removeOnAttachStateChangeListener(listener) }
        if (view.isAttachedToWindow) {
            isSupportHyperMaterialBlur = resolveHyperMaterialBlurSupport()
            view.addBlur(force = true)
        }
    }

    @Suppress("UNCHECKED_CAST")
    override fun init() {
        if (isMoreHyperOSVersion(4f)) {
            XposedLog.w(TAG, lpparam.packageName, "OS4 dock background is owned by HomeDockWindow in system_server")
            return
        }

        val dockBgStyle = PrefsBridge.getStringAsInt("home_dock_add_blur", 0)
        isSupportHyperMaterialBlur = false
        lastAppliedDarkMode = null
        lastAppliedHyperMaterial = null

        // 热重载后恢复既有 dockBlurView 的监听与材质配色
        if (dockBgStyle == 1) {
            resolveDockBlurView()?.let { existingView ->
                existingView.post {
                    if (existingView.isAttachedToWindow) {
                        isSupportHyperMaterialBlur = resolveHyperMaterialBlurSupport()
                        existingView.addBlur(force = true)
                    }
                }
            }
        }

        launcherClass.findMethod {
            name("setupViews")
        }.createAfterHook {
            val isAllApp = PrefsBridge.getBoolean("home_dock_bg_all_app")
            val dockBgColor = PrefsBridge.getInt("home_dock_bg_color", 0)
            val dockRadius = dp2px(PrefsBridge.getInt("home_dock_bg_radius", 30))
            val dockHeight = dp2px(PrefsBridge.getInt("home_dock_bg_height", 80))
            val dockMargin = dp2px(PrefsBridge.getInt("home_dock_bg_margin_horizontal", 30) - 6)
            val dockBottomMargin = dp2px(PrefsBridge.getInt("home_dock_bg_margin_bottom", 30) - 92)

            isSupportHyperMaterialBlur = resolveHyperMaterialBlurSupport()

            val hotSeats = it.thisObject.getObjectFieldAs<FrameLayout>("mHotSeats")
            findDockBlurViewInHotSeats(hotSeats)?.let { stale ->
                hotSeats.removeView(stale)
            }

            val dockBlurView = View(hotSeats.context).apply {
                tag = DOCK_BLUR_VIEW_TAG
                if (dockBgStyle == 0) {
                    setBackgroundColor(dockBgColor)
                } else if (dockBgStyle == 1) {
                    attachBlurLifecycleListener(this)
                }

                setBlurRoundRect(dockRadius)
            }

            rememberDockBlurView(dockBlurView)

            hotSeats.addView(
                dockBlurView,
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dockHeight).apply {
                    gravity = if (isAllApp) {
                        Gravity.TOP
                    } else {
                        Gravity.BOTTOM
                    }
                    setMargins(
                        dockMargin,
                        0,
                        dockMargin,
                        dockBottomMargin
                    )
                }
            )
        }

        if (dockBgStyle == 1) {
            launcherClass.findMethodOrNull {
                name("onDarkModeChanged")
            }?.createAfterHook {
                isSupportHyperMaterialBlur = resolveHyperMaterialBlurSupport()
                resolveDockBlurView(it.thisObject)?.addBlur(force = true)
            }

            launcherClass.findMethodOrNull {
                name("onConfigurationChanged")
                parameterTypes(Configuration::class.java)
            }?.createAfterHook {
                val newConfig = it.args.firstOrNull() as? Configuration
                val view = resolveDockBlurView(it.thisObject) ?: return@createAfterHook
                isSupportHyperMaterialBlur = resolveHyperMaterialBlurSupport()
                view.addBlur(force = false, config = newConfig)
            }
        }

        // 添加动画
        animationCompatComplexClass.findMethod {
            name("operateAllPresentAnimationRelatedViews")
        }.createAfterHook {
            resolveDockBlurView()?.run {
                val consumer = it.args[0] as Consumer<View>
                consumer.accept(this)
            }
        }

        showAnimationLambda?.createAfterHook {
            val view = it.args[2] as View
            if (isDockBlurView(view)) {
                view.translationZ = 0F
            }
        } ?: XposedLog.d(TAG, lpparam.packageName, $$"can't find lambda$showUserPresentAnimation")
    }

    private fun View.addBlur(force: Boolean = true, config: Configuration? = null) {
        val isDarkMode = isDarkDockMode(config)
        val hyperMaterial = isSupportHyperMaterialBlur
        if (!force && lastAppliedDarkMode == isDarkMode && lastAppliedHyperMaterial == hyperMaterial) {
            return
        }

        clearMiBackgroundBlendColor()
        setMiViewBlurMode(1)

        if (hyperMaterial) {
            val list: ArrayList<Point> = ArrayList()

            if (isDarkMode) {
                list.add(Point(1719105399, 19))
                list.add(Point(863270004, 15))
                list.add(Point(855638016, 3))
            } else {
                list.add(Point(-428575628, 15))
                list.add(Point(-1722658222, 18))
                list.add(Point(869388753, 3))
            }

            setMiBackgroundBlendColors(list)
        } else {
            if (isDarkMode) {
                addMiBackgroundBlendColor(0xB3767676.toInt(), 100)
                addMiBackgroundBlendColor(0xFF149400.toInt(), 106)
            } else {
                addMiBackgroundBlendColor(0x66B4B4B4, 100)
                addMiBackgroundBlendColor(0xFF2EF200.toInt(), 106)
            }
        }

        lastAppliedDarkMode = isDarkMode
        lastAppliedHyperMaterial = hyperMaterial
    }

    private fun View.isDarkDockMode(config: Configuration? = null): Boolean {
        return when (PrefsBridge.getStringAsInt("home_other_home_mode", 0)) {
            1 -> false
            2 -> true
            else -> {
                val cfg = config ?: context.resources.configuration
                (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            }
        }
    }
}
