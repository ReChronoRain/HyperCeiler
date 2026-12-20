package com.sevtinge.hyperceiler.libhook.rules.mishare

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.net.Uri
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.BrowserLinks
import io.github.lingqiqi5211.ezhooktool.xposed.EzXposed
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import java.lang.reflect.Method

/** Redirects MiShare received web links to the user's default browser. */
object OpenLinksInDefaultBrowser : BaseHook() {
    private const val TAP_DATA = "com.miui.mishare.tap.TapData"
    private const val TAP_RECEIVE_DATA = "com.miui.mishare.tap.TapRecvData"
    private const val MISHARE_TASK = "com.miui.mishare.MiShareTask"
    private const val RECEIVE_CLICK = "com.miui.mishare.action.FOCUS_NOTIFICATION_RECEIVE_CLICK"
    private const val TYPE_BOOLEAN = "boolean"
    private val DRAWABLE_GETTERS = setOf("c", "d", "e", "f")

    private var buildReceiveIntent: Method? = null
    private var tapData: Class<*>? = null
    private var tapReceiveData: Class<*>? = null

    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        buildReceiveIntent = optionalMember("buildReceiveIntent") { bridge ->
            bridge.findMethod {
                matcher {
                    returnType = "android.content.Intent"
                    paramTypes("android.content.Context", null, TAP_RECEIVE_DATA, TYPE_BOOLEAN, TYPE_BOOLEAN)
                    addUsingString("IntentBuilder")
                    addUsingString("open one file!")
                }
            }.singleOrNull() ?: bridge.findMethod {
                matcher {
                    returnType = "android.content.Intent"
                    paramTypes(
                        "android.content.Context",
                        null,
                        TAP_RECEIVE_DATA,
                        MISHARE_TASK,
                        TYPE_BOOLEAN,
                        TYPE_BOOLEAN
                    )
                    addUsingString("IntentBuilder")
                    addUsingString("open one file!")
                }
            }.singleOrNull()
        }
        return true
    }

    override fun init() {
        tapData = findClassIfExists(TAP_DATA)
        tapReceiveData = findClassIfExists(TAP_RECEIVE_DATA)
        hookBuildReceiveIntent()
        hookTapDataIcons()
        hookFocusNotificationIcon()
    }

    private fun hookBuildReceiveIntent() {
        buildReceiveIntent?.createHook {
            after { param ->
                val context = param.args[0] as? Context
                val files = param.args[1] as? Array<*>
                val original = param.result as? Intent
                val url = if (context != null) {
                    resolveReceivedUrl(original, files, param.args[2])
                } else {
                    null
                }
                if (context != null && url != null) {
                    BrowserLinks.forDefaultBrowser(context, url, original?.flags ?: 0)
                        ?.let { param.result = it }
                }
            }
        }
    }

    private fun resolveReceivedUrl(original: Intent?, files: Array<*>?, data: Any?): Uri? {
        val isTargetPkg = original != null
            && (original.getPackage() == null || BrowserLinks.targetsXiaomiBrowser(original))
        val isViewLink = original?.action == Intent.ACTION_VIEW
            && isTargetPkg
            && !BrowserLinks.isBrowserDownload(original.data)
        if (isViewLink) {
            return BrowserLinks.webUri(original.data)
        }
        val canReadData = files.isNullOrEmpty()
            && (original == null || BrowserLinks.isBrowserDownload(original.data))
        return if (canReadData) receivedWebLink(data) else null
    }

    private fun hookTapDataIcons() {
        tapData?.declaredMethods?.filter { method ->
            method.name in DRAWABLE_GETTERS
                && method.parameterCount == 0
                && method.returnType == Drawable::class.java
        }?.forEach { getter ->
            getter.createHook {
                after { param ->
                    if (receivedWebLink(param.thisObject) != null) {
                        val context = EzXposed.appContextOrNull
                        val browser = context?.let { BrowserLinks.defaultPackage(it) }
                        if (context != null && browser != null) {
                            runCatching { context.packageManager.getApplicationIcon(browser) }
                                .getOrNull()?.let { param.result = it }
                        }
                    }
                }
            }
        }
    }

    private fun hookFocusNotificationIcon() {
        NotificationManager::class.java.getDeclaredMethod(
            "notify", String::class.java, Int::class.javaPrimitiveType, Notification::class.java
        ).createHook {
            before { param ->
                val notification = param.args[2] as? Notification
                val click = notification?.let { BrowserLinks.notificationIntent(it) }
                val dataClass = tapReceiveData
                if (notification != null && click?.action == RECEIVE_CLICK && dataClass != null) {
                    val data = runCatching {
                        click.getParcelableExtra("tap_recv_data", dataClass)
                    }.getOrNull()
                    if (receivedWebLink(data) != null) {
                        val context = EzXposed.appContextOrNull
                        val browser = context?.let { BrowserLinks.defaultPackage(it) }
                        val icon = if (context != null && browser != null) {
                            BrowserLinks.appIcon(context, browser)
                        } else {
                            null
                        }
                        if (icon != null) {
                            BrowserLinks.updateFocusIcon(notification, icon)
                        }
                    }
                }
            }
        }
    }

    private fun receivedWebLink(data: Any?): Uri? {
        if (data == null || tapReceiveData?.isInstance(data) != true) return null
        return runCatching {
            val clazz = data.javaClass
            val isLegacy = runCatching {
                clazz.getMethod("a").returnType == String::class.java
            }.getOrDefault(false)
            val typeMethod = if (isLegacy) "a" else "b"
            val sourceMethod = if (isLegacy) "i" else "k"
            val linkMethod = if (isLegacy) "g" else "i"
            val textMethod = if (isLegacy) "l" else "n"
            val type = clazz.getMethod(typeMethod).invoke(data) as? String
            val source = clazz.getMethod(sourceMethod).invoke(data) as? String
            if (type != "browser" && !BrowserLinks.isXiaomiBrowser(source)) {
                null
            } else {
                val link = clazz.getMethod(linkMethod).invoke(data) as? String
                val text = clazz.getMethod(textMethod).invoke(data) as? String
                BrowserLinks.webUri(link) ?: BrowserLinks.webUri(text)
            }
        }.getOrNull()
    }
}
