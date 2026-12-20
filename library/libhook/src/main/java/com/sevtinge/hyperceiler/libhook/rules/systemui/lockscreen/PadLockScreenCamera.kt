/*
 * This file is part of HyperCeiler.
 *
 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.provider.MediaStore
import android.view.MotionEvent
import android.view.View
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.callMethod
import io.github.lingqiqi5211.ezhooktool.core.callMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.callStaticMethod
import io.github.lingqiqi5211.ezhooktool.core.findMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getBooleanFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getFloatField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getIntField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getStaticObjectFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setBooleanField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setFloatField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setObjectField
import java.lang.ref.WeakReference
import java.lang.reflect.Proxy
import java.util.WeakHashMap

object PadLockScreenCamera : BaseHook() {
    private const val SHORTCUT_PLUGIN_CLASS = "com.miui.keyguard.shortcuts.ShortcutPluginImpl"
    private const val CAMERA_PACKAGE = "com.android.camera"
    private const val CAMERA_TAG = "CAMERA_CAPTURE"

    private val inPluginOnCreate = ThreadLocal<Boolean>()
    private val hookedPluginLoaders = WeakHashMap<ClassLoader, Boolean>()
    private val registeredControllers = WeakHashMap<Any, Boolean>()

    @Volatile
    private var shortcutControllerRef: WeakReference<Any>? = null

    @Volatile
    private var panelViewInjectorRef: WeakReference<Any>? = null

    @Volatile
    private var isTouchShortcutIcon: Boolean = false

    @Volatile
    private var isShortcutMoving: Boolean = false

    override fun init() {
        registerHotReloadCleanup {
            synchronized(hookedPluginLoaders) {
                hookedPluginLoaders.clear()
            }
            synchronized(registeredControllers) {
                registeredControllers.clear()
            }
            inPluginOnCreate.remove()
            shortcutControllerRef = null
            panelViewInjectorRef = null
            isTouchShortcutIcon = false
            isShortcutMoving = false
        }

        val shortcutControllerClass =
            loadClassOrNull("com.android.keyguard.shortcut.MiuiShortcutController") ?: return

        hookPluginFactory()
        hookShortcutController(shortcutControllerClass)
        hookTouchRouting()
    }

    private fun hookPluginFactory() {
        val pluginFactoryClass =
            loadClassOrNull("com.android.systemui.shared.plugins.PluginInstance\$PluginFactory")
                ?: return

        pluginFactoryClass.findMethodOrNull { name("createPluginContext") }
            ?.createAfterHook { param ->
                runCatching {
                    val componentName = (param.thisObject.getObjectFieldOrNull("componentName")
                        ?: param.thisObject.getObjectFieldOrNull("mComponentName")) as? ComponentName
                        ?: return@createAfterHook
                    if (componentName.className != SHORTCUT_PLUGIN_CLASS) {
                        return@createAfterHook
                    }
                    val pluginCtx = param.result as? ContextWrapper ?: return@createAfterHook
                    val pluginClassLoader = pluginCtx.classLoader ?: return@createAfterHook
                    hookShortcutPluginClassLoader(pluginClassLoader)
                }.onFailure {
                    XposedLog.w(TAG, lpparam.packageName, "Failed to inspect shortcut plugin context", it)
                }
            }
    }

    private fun hookShortcutPluginClassLoader(classLoader: ClassLoader) {
        val shouldHook = synchronized(hookedPluginLoaders) {
            if (hookedPluginLoaders.containsKey(classLoader)) {
                false
            } else {
                hookedPluginLoaders[classLoader] = true
                true
            }
        }
        if (!shouldHook) return

        val pluginImplClass = loadClassOrNull(SHORTCUT_PLUGIN_CLASS, classLoader) ?: return
        val deviceHelperClass = loadClassOrNull("miuix.os.DeviceHelper", classLoader)

        pluginImplClass.findMethodOrNull {
            name("onCreate")
            paramCount(2)
        }?.createHook {
            before {
                inPluginOnCreate.set(true)
            }
            after {
                inPluginOnCreate.remove()
            }
        }

        deviceHelperClass?.findMethodOrNull {
            name("isTablet")
            paramCount(0)
        }?.createBeforeHook { param ->
            if (inPluginOnCreate.get() == true) {
                param.result = false
            }
        }

        val dataUtilsClass =
            loadClassOrNull("com.miui.keyguard.shortcuts.utils.DataUtils", classLoader)
        val shortcutEntityClass =
            loadClassOrNull("com.miui.keyguard.shortcuts.data.ShortcutEntity", classLoader)
        val repoClass =
            loadClassOrNull("com.miui.keyguard.shortcuts.manager.ShortcutRepositoryImpl", classLoader)
        val layoutControllerClass = loadClassOrNull(
            "com.miui.keyguard.shortcuts.controller.ShortcutViewLayoutController",
            classLoader
        )

        // Keep bottom-left shortcut hidden on Pad so only the bottom-right camera entry is added.
        repoClass?.findMethodOrNull {
            name("updateShortcutWhenFirstLoad")
            paramCount(2)
        }?.createHook {
            before { param ->
                val isLeft = param.args[1] as? Boolean ?: return@before
                if (isLeft) {
                    val emptyEntity = dataUtilsClass?.getStaticObjectFieldOrNull("EMPTY_ENTITY")
                    if (emptyEntity != null) {
                        param.result = emptyEntity
                    }
                }
            }
            after { param ->
                val isLeft = param.args[1] as? Boolean ?: return@after
                if (isLeft) return@after
                val entity = param.result
                if (isShortcutEntityUsable(entity)) return@after
                val context = param.thisObject.getObjectFieldOrNull("context") as? Context
                    ?: return@after
                buildFallbackCameraEntity(context, shortcutEntityClass)?.let { fallback ->
                    param.result = fallback
                }
            }
        }

        layoutControllerClass?.findMethodOrNull {
            name("onShortcutDataChanged")
            paramCount(2)
        }?.createBeforeHook { param ->
            val isLeft = param.args[1] as? Boolean ?: return@createBeforeHook
            if (isLeft) {
                val emptyEntity = dataUtilsClass?.getStaticObjectFieldOrNull("EMPTY_ENTITY")
                if (emptyEntity != null) {
                    param.args[0] = emptyEntity
                }
            }
        }

        dataUtilsClass?.findMethodOrNull {
            name("buildShortcutDataRightDefault")
            paramCount(1)
        }?.createAfterHook { param ->
            if (isShortcutEntityUsable(param.result)) return@createAfterHook
            val context = param.args[0] as? Context ?: return@createAfterHook
            buildFallbackCameraEntity(context, shortcutEntityClass)?.let { fallback ->
                param.result = fallback
            }
        }

        shortcutEntityClass?.findMethodOrNull {
            name("buildShortcutNameAndDrawable")
            paramCount(1)
        }?.createAfterHook { param ->
            runCatching {
                val entity = param.thisObject
                val tag = entity.getObjectFieldOrNull("tag") as? String ?: return@createAfterHook
                if (tag != CAMERA_TAG) return@createAfterHook
                if (entity.getObjectFieldOrNull("drawable") == null) {
                    val context = param.args[0] as? Context ?: return@createAfterHook
                    val fallbackDrawable =
                        loadSystemUiCameraDrawable(context) ?: return@createAfterHook
                    entity.setObjectField("drawable", fallbackDrawable)
                    if ((entity.getObjectFieldOrNull("shortcutName") as? String).isNullOrEmpty()) {
                        entity.setObjectField("shortcutName", resolveCameraLabel(context))
                    }
                    entity.setBooleanField("isAvailable", true)
                } else if (entity.getBooleanFieldOrNull("isAvailable") == false) {
                    entity.setBooleanField("isAvailable", true)
                }
            }
        }
    }

    private fun hookShortcutController(shortcutControllerClass: Class<*>) {
        shortcutControllerClass.findMethodOrNull {
            name("onPluginLoaded")
            paramCount(3)
        }?.createAfterHook { param ->
            runCatching {
                val controller = param.thisObject
                shortcutControllerRef = WeakReference(controller)
                val plugin = param.args[0] ?: return@createAfterHook
                if (controller.getObjectFieldOrNull("miuiShortcutPlugin") == null) {
                    controller.callMethod("setMiuiShortcutPlugin", plugin)
                }
                ensureShortcutCallbackRegistered(controller)
            }.onFailure {
                XposedLog.w(TAG, lpparam.packageName, "Failed to bind shortcut plugin on Pad", it)
            }
        }

        shortcutControllerClass.findMethodOrNull {
            name("updateShortcutContentViewVisible")
            paramCount(0)
        }?.createAfterHook { param ->
            runCatching {
                val controller = param.thisObject
                shortcutControllerRef = WeakReference(controller)
                ensureShortcutCallbackRegistered(controller)
                val plugin = controller.getObjectFieldOrNull("miuiShortcutPlugin")
                    ?: return@createAfterHook
                val contentView = plugin.callMethodOrNull("getShortcutContentView") as? View
                    ?: return@createAfterHook
                val visible = shouldShowShortcutContentView(controller)
                contentView.visibility = if (visible) View.VISIBLE else View.GONE
            }.onFailure {
                XposedLog.w(TAG, lpparam.packageName, "Failed to update shortcut visibility on Pad", it)
            }
        }
    }

    private fun shouldShowShortcutContentView(controller: Any): Boolean {
        val isDefaultTheme = controller.getBooleanFieldOrNull("isDefaultTheme") ?: false
        if (!isDefaultTheme) return false

        val keyguardUpdateMonitor = getLazyValue(controller, "keyguardUpdateMonitor\$delegate")
        val deviceProvisioned =
            keyguardUpdateMonitor?.getBooleanFieldOrNull("mDeviceProvisioned") ?: true
        if (!deviceProvisioned) return false

        val superSaveController = getLazyValue(controller, "superSaveModeController\$delegate")
        val superSaveActive = (superSaveController?.callMethodOrNull("isActive") as? Boolean) ?: false
        if (superSaveActive) return false

        val userId = getCurrentUserId()
        val userManager = keyguardUpdateMonitor?.getObjectFieldOrNull("mUserManager")
        val userUnlocked =
            (userManager?.callMethodOrNull("isUserUnlocked", userId) as? Boolean) ?: true
        if (!userUnlocked) return false

        val deviceProvisionedController =
            getLazyValue(controller, "deviceProvisionedController\$delegate")
        val userSetup =
            (deviceProvisionedController?.callMethodOrNull("isUserSetup", userId) as? Boolean)
                ?: true
        return userSetup
    }

    private fun ensureShortcutCallbackRegistered(controller: Any) {
        val shouldRegister = synchronized(registeredControllers) {
            if (registeredControllers.containsKey(controller)) {
                false
            } else {
                registeredControllers[controller] = true
                true
            }
        }
        if (!shouldRegister) return

        val callbackInterface = loadClassOrNull(
            "com.miui.interfaces.keyguard.IMiuiShortcutController\$SystemUIShortcutPluginCallback"
        ) ?: return

        val proxy = Proxy.newProxyInstance(
            callbackInterface.classLoader,
            arrayOf(callbackInterface)
        ) { self, method, args ->
            when (method.name) {
                "onMoveDistanceUpdate" -> {
                    val distance = (args?.firstOrNull() as? Number)?.toFloat() ?: 0f
                    dispatchHorizontalMove(distance)
                    null
                }

                "onBackAnimationEnd",
                "onDismissAnimationEnd",
                "onOccludedAnimationEnd" -> {
                    isShortcutMoving = false
                    isTouchShortcutIcon = false
                    null
                }

                "equals" -> self === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(self)
                "toString" -> "PadLockScreenCameraShortcutCallback"
                else -> defaultReturnValue(method.returnType)
            }
        }

        controller.callMethodOrNull("registerSystemUIShortcutPluginCallback", proxy)
    }

    private fun dispatchHorizontalMove(distance: Float) {
        val panelInjector = panelViewInjectorRef?.get() ?: return
        runCatching {
            val doubleTapHelper = panelInjector.getObjectFieldOrNull("doubleTapHelper")
            val listener = doubleTapHelper?.getObjectFieldOrNull("mDoubleTapListener")
            if (listener != null) {
                val method = listener.javaClass.methods.firstOrNull {
                    it.name == "onHorizontalMove" && it.parameterTypes.size == 1 &&
                        it.parameterTypes[0] == Float::class.javaPrimitiveType
                }
                if (method != null) {
                    method.invoke(listener, distance)
                    return
                }
            }
            panelInjector.callMethodOrNull("onHorizontalMove", distance)
        }
    }

    private fun hookTouchRouting() {
        val touchHandlerClass =
            loadClassOrNull("com.android.systemui.shade.NotificationPanelViewController\$TouchHandler")
        val panelInjectorClass =
            loadClassOrNull("com.android.keyguard.injector.KeyguardPanelViewInjector")

        touchHandlerClass?.findMethodOrNull {
            name("onInterceptTouchEvent")
            paramCount(1)
        }?.createAfterHook { param ->
            runCatching {
                val event = param.args[0] as? MotionEvent ?: return@createAfterHook
                if (event.actionMasked != MotionEvent.ACTION_DOWN) return@createAfterHook

                val npvc = param.thisObject.getObjectFieldOrNull("this\$0") ?: return@createAfterHook
                val touchHandlerInjector = npvc.getObjectFieldOrNull("mTouchHandlerInjector")
                    ?: return@createAfterHook
                val kgTouchInjector =
                    touchHandlerInjector.getObjectFieldOrNull("keyguardPanelViewTouchHandlerInjector")
                        ?: return@createAfterHook

                if (kgTouchInjector.getIntField("barState") != 1) return@createAfterHook
                val qsExpanded = (kgTouchInjector.getObjectFieldOrNull("qsController")
                    ?.callMethodOrNull("getExpanded") as? Boolean) ?: false
                if (qsExpanded) return@createAfterHook

                val panelInjector = kgTouchInjector.getObjectFieldOrNull("keyguardPanelViewInjector")
                    ?: return@createAfterHook
                if (panelInjector.getObjectFieldOrNull("keyguardMoveHelper") != null) {
                    return@createAfterHook
                }
                panelViewInjectorRef = WeakReference(panelInjector)

                if ((panelInjector.callMethodOrNull("isShowEditLoading") as? Boolean) == true) {
                    return@createAfterHook
                }
                val bottomAreaInjector =
                    getLazyValue(panelInjector, "keyguardBottomAreaInjector\$delegate")
                val inEditorMode = (bottomAreaInjector?.getObjectFieldOrNull("keyguardEditor")
                    ?.callMethodOrNull("isInEnterAndExitEditorMode") as? Boolean) ?: false
                if (inEditorMode) return@createAfterHook

                val kpvc = panelInjector.callMethodOrNull("getKeyguardPanelViewController")
                    ?: return@createAfterHook
                if (kpvc.getBooleanFieldOrNull("isDefaultTheme") != true) return@createAfterHook

                val plugin = getActiveShortcutPlugin() ?: return@createAfterHook
                val touched = (plugin.callMethodOrNull("onTouchEvent", event) as? Boolean) ?: false
                isTouchShortcutIcon = touched
                if (touched && bottomAreaInjector != null) {
                    bottomAreaInjector.setFloatField("mTouchDownX", event.x)
                    bottomAreaInjector.setFloatField("mTouchDownY", event.y)
                    bottomAreaInjector.setBooleanField("mTouchAtKeyguardBottomArea", true)
                }
            }.onFailure {
                XposedLog.w(TAG, lpparam.packageName, "Failed to forward shortcut touch down", it)
            }
        }

        panelInjectorClass?.findMethodOrNull {
            name("onTouchEvent")
            paramCount(7)
        }?.createBeforeHook { param ->
            runCatching {
                val panelInjector = param.thisObject
                if (panelInjector.getObjectFieldOrNull("keyguardMoveHelper") != null) {
                    return@createBeforeHook
                }
                panelViewInjectorRef = WeakReference(panelInjector)

                val event = param.args[0] as? MotionEvent ?: return@createBeforeHook
                val action = event.actionMasked
                if (!isShortcutMoving && !isTouchShortcutIcon && action != MotionEvent.ACTION_DOWN) {
                    return@createBeforeHook
                }

                val plugin = getActiveShortcutPlugin() ?: return@createBeforeHook
                val kpvc = panelInjector.callMethodOrNull("getKeyguardPanelViewController")
                    ?: return@createBeforeHook
                if (kpvc.getBooleanFieldOrNull("isDefaultTheme") != true) {
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        isShortcutMoving = false
                        isTouchShortcutIcon = false
                    }
                    return@createBeforeHook
                }

                val isExpandingOrCollapsing = param.args[4] as? Boolean ?: false
                val qsExpanded = param.args[5] as? Boolean ?: false
                val dozing = param.args[6] as? Boolean ?: false
                val bouncerShowing = kpvc.getBooleanFieldOrNull("keyguardBouncerShowing") ?: false
                val editor = panelInjector.getObjectFieldOrNull("safemodeKeyguardEditor")
                    ?.callMethodOrNull("getEditor")
                val inEditorMode =
                    (editor?.callMethodOrNull("isInEnterAndExitEditorMode") as? Boolean) ?: false
                val magazineVisible =
                    panelInjector.getObjectFieldOrNull("lockScreenMagazineController")
                        ?.getBooleanFieldOrNull("mLockScreenMagazinePreViewVisible") ?: false

                val blocked = (!isShortcutMoving && isExpandingOrCollapsing) ||
                    qsExpanded || dozing || bouncerShowing || editor == null ||
                    inEditorMode || magazineVisible || isSafemodeLevel()

                if (blocked) {
                    if (isShortcutMoving &&
                        (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)
                    ) {
                        plugin.callMethodOrNull("onTouchEvent", event)
                        isShortcutMoving = false
                        isTouchShortcutIcon = false
                    }
                    return@createBeforeHook
                }

                val npvc = panelInjector.callMethodOrNull("getNotificationPanelViewController")
                val expandedFraction = runCatching {
                    npvc?.getFloatField("mExpandedFraction") ?: 1.0f
                }.getOrDefault(1.0f)
                val flinging = (npvc?.callMethodOrNull("isFlinging") as? Boolean) ?: false
                val canHandle = expandedFraction >= 1.0f && !flinging

                if (isShortcutMoving || canHandle) {
                    val handled =
                        (plugin.callMethodOrNull("onTouchEvent", event) as? Boolean) ?: false
                    isTouchShortcutIcon = handled
                    isShortcutMoving = handled
                    if (handled) {
                        editor.callMethodOrNull("cancelLongPressAction", true)
                        param.result = true
                        return@createBeforeHook
                    }
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        isTouchShortcutIcon = false
                        isShortcutMoving = false
                    }
                }
            }.onFailure {
                XposedLog.w(TAG, lpparam.packageName, "Failed to handle shortcut touch event", it)
            }
        }

        panelInjectorClass?.findMethodOrNull {
            name("resetWindowAnimationAlpha")
            paramCount(1)
        }?.createBeforeHook { param ->
            runCatching {
                val panelInjector = param.thisObject
                if (panelInjector.getObjectFieldOrNull("keyguardMoveHelper") != null) {
                    return@createBeforeHook
                }
                if (!isShortcutMoving) return@createBeforeHook

                val wakefulness = panelInjector.getObjectFieldOrNull("wakefulnessLifecycle")
                    ?.getIntField("mWakefulness") ?: return@createBeforeHook
                val kpvc = panelInjector.callMethodOrNull("getKeyguardPanelViewController")
                    ?: return@createBeforeHook
                val bouncerShowing = kpvc.getBooleanFieldOrNull("keyguardBouncerShowing") ?: false
                val occluded = kpvc.getBooleanFieldOrNull("keyguardOccluded") ?: false
                if (wakefulness == 2 && !bouncerShowing && !occluded) {
                    param.result = null
                }
            }
        }
    }

    private fun getActiveShortcutPlugin(): Any? {
        val controller = shortcutControllerRef?.get() ?: return null
        return controller.getObjectFieldOrNull("miuiShortcutPlugin")
    }

    private fun isShortcutEntityUsable(entity: Any?): Boolean {
        if (entity == null) return false
        val emptyOrUnknown = (entity.callMethodOrNull("isEmptyOrUnknown") as? Boolean) ?: true
        if (emptyOrUnknown) return false
        return entity.callMethodOrNull("getDrawableWithAvailable") != null
    }

    private fun buildFallbackCameraEntity(
        context: Context,
        shortcutEntityClass: Class<*>?
    ): Any? {
        if (shortcutEntityClass == null) return null
        return runCatching {
            val (cameraPkg, action) = resolveCameraIntentTarget(context) ?: return null
            val drawable = loadSystemUiCameraDrawable(context) ?: return null
            val label = resolveCameraLabel(context)
            val ctor = shortcutEntityClass.getDeclaredConstructor(
                Int::class.javaPrimitiveType,
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                String::class.java,
                String::class.java,
                Drawable::class.java,
                Boolean::class.javaPrimitiveType
            )
            ctor.isAccessible = true
            ctor.newInstance(
                0,
                cameraPkg,
                null,
                action,
                null,
                null,
                CAMERA_TAG,
                null,
                cameraPkg,
                true,
                false,
                label,
                label,
                drawable,
                true
            )
        }.onFailure {
            XposedLog.w(TAG, lpparam.packageName, "Failed to build fallback camera shortcut", it)
        }.getOrNull()
    }

    private fun resolveCameraIntentTarget(context: Context): Pair<String, String>? {
        val pm = context.packageManager
        val actions = arrayOf(
            MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE,
            MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA
        )
        for (action in actions) {
            val explicit = Intent(action).setPackage(CAMERA_PACKAGE)
            if (pm.resolveActivity(explicit, PackageManager.MATCH_DEFAULT_ONLY) != null) {
                return CAMERA_PACKAGE to action
            }
        }
        for (action in actions) {
            val resolved = pm.resolveActivity(Intent(action), PackageManager.MATCH_DEFAULT_ONLY)
            val pkg = resolved?.activityInfo?.packageName
            if (!pkg.isNullOrEmpty()) {
                return pkg to action
            }
        }
        return null
    }

    private fun loadSystemUiCameraDrawable(context: Context): Drawable? {
        val res = context.resources
        val candidates = arrayOf("camera_icon", "ic_camera")
        for (name in candidates) {
            val id = res.getIdentifier(name, "drawable", "com.android.systemui")
            if (id != 0) {
                val drawable = runCatching {
                    res.getDrawable(id, context.theme)
                }.getOrNull()
                if (drawable != null) return drawable
            }
        }
        return null
    }

    private fun resolveCameraLabel(context: Context): String {
        return runCatching {
            val pm = context.packageManager
            val appInfo = pm.getApplicationInfo(CAMERA_PACKAGE, 0)
            pm.getApplicationLabel(appInfo).toString()
        }.getOrDefault("Camera")
    }

    private fun getLazyValue(target: Any, fieldName: String): Any? {
        val lazyObj = target.getObjectFieldOrNull(fieldName) ?: return null
        return lazyObj.callMethodOrNull("getValue")
    }

    private fun getCurrentUserId(): Int {
        return runCatching {
            val userUtils = loadClassOrNull("com.miui.systemui.utils.UserUtils")
            (userUtils?.callStaticMethod("getCurrentUserId") as? Int) ?: 0
        }.getOrDefault(0)
    }

    private fun isSafemodeLevel(): Boolean {
        return runCatching {
            val depClass = loadClassOrNull("com.miui.systemui.safemode.dagger.SafemodeDependency")
                ?: return false
            val ctrlClass = loadClassOrNull("com.miui.systemui.safemode.SafemodeController")
                ?: return false
            val ctrl = depClass.callStaticMethod("get", ctrlClass) ?: return false
            (ctrl.callMethodOrNull("isSafemodeLevel") as? Boolean) ?: false
        }.getOrDefault(false)
    }

    private fun defaultReturnValue(returnType: Class<*>): Any? {
        return when (returnType) {
            Boolean::class.javaPrimitiveType -> false
            Int::class.javaPrimitiveType -> 0
            Long::class.javaPrimitiveType -> 0L
            Float::class.javaPrimitiveType -> 0f
            Double::class.javaPrimitiveType -> 0.0
            Byte::class.javaPrimitiveType -> 0.toByte()
            Short::class.javaPrimitiveType -> 0.toShort()
            Char::class.javaPrimitiveType -> '\u0000'
            else -> null
        }
    }
}
