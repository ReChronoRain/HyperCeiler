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
import android.view.View
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.callMethod
import io.github.lingqiqi5211.ezhooktool.core.callMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.findMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getBooleanFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getStaticObjectFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setBooleanField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setObjectField
import java.lang.ref.WeakReference
import java.lang.reflect.Proxy
import java.util.WeakHashMap

/** Enables the bottom-right lock screen camera shortcut on tablet default themes. */
object PadLockScreenCamera : BaseHook() {
    private const val SHORTCUT_PLUGIN_CLASS = "com.miui.keyguard.shortcuts.ShortcutPluginImpl"
    private const val FIELD_PLUGIN = "miuiShortcutPlugin"
    private const val FIELD_DRAWABLE = "drawable"
    private const val FIELD_IS_AVAILABLE = "isAvailable"
    private const val FIELD_EMPTY_ENTITY = "EMPTY_ENTITY"

    private val inPluginOnCreate = ThreadLocal<Boolean>()
    private val hookedPluginLoaders = WeakHashMap<ClassLoader, Boolean>()
    private val registeredControllers = WeakHashMap<Any, Boolean>()

    @Volatile
    private var shortcutControllerRef: WeakReference<Any>? = null

    @Volatile
    internal var panelViewInjectorRef: WeakReference<Any>? = null

    @Volatile
    internal var isTouchShortcutIcon: Boolean = false

    @Volatile
    internal var isShortcutMoving: Boolean = false

    override fun init() {
        registerHotReloadCleanup {
            synchronized(hookedPluginLoaders) { hookedPluginLoaders.clear() }
            synchronized(registeredControllers) { registeredControllers.clear() }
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
        PadLockScreenCameraTouch.install(TAG, lpparam.packageName)
    }

    internal fun getActiveShortcutPlugin(): Any? =
        shortcutControllerRef?.get()?.getObjectFieldOrNull(FIELD_PLUGIN)

    private fun hookPluginFactory() {
        val pluginFactoryClass =
            loadClassOrNull("com.android.systemui.shared.plugins.PluginInstance\$PluginFactory")
                ?: return
        pluginFactoryClass.findMethodOrNull { name("createPluginContext") }
            ?.createAfterHook { param ->
                runCatching {
                    val componentName = (param.thisObject.getObjectFieldOrNull("componentName")
                        ?: param.thisObject.getObjectFieldOrNull("mComponentName")) as? ComponentName
                    val pluginCtx = param.result as? ContextWrapper
                    val pluginClassLoader = pluginCtx?.classLoader
                    if (componentName?.className == SHORTCUT_PLUGIN_CLASS && pluginClassLoader != null) {
                        hookShortcutPluginClassLoader(pluginClassLoader)
                    }
                }.onFailure {
                    XposedLog.w(TAG, lpparam.packageName, "Failed to inspect shortcut plugin context", it)
                }
            }
    }

    private fun hookShortcutPluginClassLoader(classLoader: ClassLoader) {
        val shouldHook = synchronized(hookedPluginLoaders) {
            hookedPluginLoaders.put(classLoader, true) == null
        }
        val pluginImplClass = if (shouldHook) loadClassOrNull(SHORTCUT_PLUGIN_CLASS, classLoader) else null
        if (pluginImplClass == null) return

        hookPluginOnCreate(pluginImplClass, classLoader)
        val dataUtilsClass =
            loadClassOrNull("com.miui.keyguard.shortcuts.utils.DataUtils", classLoader)
        val shortcutEntityClass =
            loadClassOrNull("com.miui.keyguard.shortcuts.data.ShortcutEntity", classLoader)
        hookPluginRepositories(classLoader, dataUtilsClass, shortcutEntityClass)
        shortcutEntityClass?.findMethodOrNull {
            name("buildShortcutNameAndDrawable")
            paramCount(1)
        }?.createAfterHook { param ->
            runCatching {
                val entity = param.thisObject
                if (entity.getObjectFieldOrNull("tag") == PadLockScreenCameraSupport.CAMERA_TAG) {
                    patchCameraEntity(entity, param.args[0] as? Context)
                }
            }
        }
    }

    private fun hookPluginOnCreate(pluginImplClass: Class<*>, classLoader: ClassLoader) {
        pluginImplClass.findMethodOrNull {
            name("onCreate")
            paramCount(2)
        }?.createHook {
            before { inPluginOnCreate.set(true) }
            after { inPluginOnCreate.remove() }
        }
        loadClassOrNull("miuix.os.DeviceHelper", classLoader)?.findMethodOrNull {
            name("isTablet")
            paramCount(0)
        }?.createBeforeHook { param ->
            if (inPluginOnCreate.get() == true) {
                param.result = false
            }
        }
    }

    private fun hookPluginRepositories(
        classLoader: ClassLoader,
        dataUtilsClass: Class<*>?,
        shortcutEntityClass: Class<*>?
    ) {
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
                val isLeft = param.args[1] as? Boolean
                val emptyEntity = dataUtilsClass?.getStaticObjectFieldOrNull(FIELD_EMPTY_ENTITY)
                if (isLeft == true && emptyEntity != null) param.result = emptyEntity
            }
            after { param ->
                val isLeft = param.args[1] as? Boolean
                val context = param.thisObject.getObjectFieldOrNull("context") as? Context
                val needsFallback =
                    isLeft == false && !PadLockScreenCameraSupport.isShortcutEntityUsable(param.result)
                if (needsFallback && context != null) {
                    PadLockScreenCameraSupport.buildFallbackCameraEntity(
                        context, shortcutEntityClass, TAG, lpparam.packageName
                    )?.let { param.result = it }
                }
            }
        }
        layoutControllerClass?.findMethodOrNull {
            name("onShortcutDataChanged")
            paramCount(2)
        }?.createBeforeHook { param ->
            val isLeft = param.args[1] as? Boolean
            val emptyEntity = dataUtilsClass?.getStaticObjectFieldOrNull(FIELD_EMPTY_ENTITY)
            if (isLeft == true && emptyEntity != null) param.args[0] = emptyEntity
        }
        dataUtilsClass?.findMethodOrNull {
            name("buildShortcutDataRightDefault")
            paramCount(1)
        }?.createAfterHook { param ->
            val context = param.args[0] as? Context
            if (!PadLockScreenCameraSupport.isShortcutEntityUsable(param.result) && context != null) {
                PadLockScreenCameraSupport.buildFallbackCameraEntity(
                    context, shortcutEntityClass, TAG, lpparam.packageName
                )?.let { param.result = it }
            }
        }
    }

    private fun patchCameraEntity(entity: Any, context: Context?) {
        if (entity.getObjectFieldOrNull(FIELD_DRAWABLE) == null && context != null) {
            val fallbackDrawable = PadLockScreenCameraSupport.loadSystemUiCameraDrawable(context)
            if (fallbackDrawable != null) {
                entity.setObjectField(FIELD_DRAWABLE, fallbackDrawable)
                if ((entity.getObjectFieldOrNull("shortcutName") as? String).isNullOrEmpty()) {
                    entity.setObjectField(
                        "shortcutName",
                        PadLockScreenCameraSupport.resolveCameraLabel(context)
                    )
                }
                entity.setBooleanField(FIELD_IS_AVAILABLE, true)
            }
        } else if (entity.getBooleanFieldOrNull(FIELD_IS_AVAILABLE) == false) {
            entity.setBooleanField(FIELD_IS_AVAILABLE, true)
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
                val plugin = param.args[0]
                if (plugin != null) {
                    if (controller.getObjectFieldOrNull(FIELD_PLUGIN) == null) {
                        controller.callMethod("setMiuiShortcutPlugin", plugin)
                    }
                    ensureShortcutCallbackRegistered(controller)
                }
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
                val contentView = controller.getObjectFieldOrNull(FIELD_PLUGIN)
                    ?.callMethodOrNull("getShortcutContentView") as? View
                if (contentView != null) {
                    val visible = PadLockScreenCameraSupport.shouldShowShortcutContentView(controller)
                    contentView.visibility = if (visible) View.VISIBLE else View.GONE
                }
            }.onFailure {
                XposedLog.w(TAG, lpparam.packageName, "Failed to update shortcut visibility on Pad", it)
            }
        }
    }

    private fun ensureShortcutCallbackRegistered(controller: Any) {
        val shouldRegister = synchronized(registeredControllers) {
            registeredControllers.put(controller, true) == null
        }
        val callbackInterface = if (shouldRegister) {
            loadClassOrNull(
                "com.miui.interfaces.keyguard.IMiuiShortcutController\$SystemUIShortcutPluginCallback"
            )
        } else {
            null
        }
        if (callbackInterface == null) return

        val proxy = Proxy.newProxyInstance(
            callbackInterface.classLoader,
            arrayOf(callbackInterface)
        ) { self, method, args ->
            when (method.name) {
                "onMoveDistanceUpdate" -> {
                    dispatchHorizontalMove((args?.firstOrNull() as? Number)?.toFloat() ?: 0f)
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
                else -> PadLockScreenCameraSupport.defaultReturnValue(method.returnType)
            }
        }
        controller.callMethodOrNull("registerSystemUIShortcutPluginCallback", proxy)
    }

    private fun dispatchHorizontalMove(distance: Float) {
        val panelInjector = panelViewInjectorRef?.get() ?: return
        runCatching {
            val listener = panelInjector.getObjectFieldOrNull("doubleTapHelper")
                ?.getObjectFieldOrNull("mDoubleTapListener")
            val method = listener?.javaClass?.methods?.firstOrNull {
                it.name == "onHorizontalMove" && it.parameterTypes.size == 1 &&
                    it.parameterTypes[0] == Float::class.javaPrimitiveType
            }
            if (listener != null && method != null) {
                method.invoke(listener, distance)
            } else {
                panelInjector.callMethodOrNull("onHorizontalMove", distance)
            }
        }
    }
}
