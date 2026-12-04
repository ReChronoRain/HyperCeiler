package com.sevtinge.hyperceiler.libhook.rules.packageinstaller

import android.content.Context
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import java.lang.reflect.Method
import java.lang.ref.WeakReference

/** Filter only the warning models caused by deliberately skipping the cloud request. */
object InstallerWarningFilter : BaseHook() {
    private const val HINT = "com.miui.packageInstaller.ui.listcomponets.FullSafeInstallHintViewObject"
    private const val NETWORK = "com.miui.packageInstaller.ui.listcomponets.NetworkErrorObject"
    private var builders: List<Method> = emptyList()

    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        builders = listOf(HINT, NETWORK).flatMap { className ->
            optionalMemberList<Method>("WarningBuilders.$className") { bridge ->
                bridge.findMethod {
                    matcher {
                        addInvoke {
                            declaredClass = className
                            name = "<init>"
                        }
                    }
                }.apply { removeIf { it.name == "<init>" || it.name == "<clinit>" } }
            }
        }.filter { !it.returnType.isPrimitive }.distinct()
        return true
    }

    override fun init() {
        val skipNetwork = PrefsBridge.getBoolean("miui_package_installer_upload_appinfo")
        val hideReview = PrefsBridge.getBoolean("miui_package_installer_hide_safe_review_tip")
        XposedLog.d(TAG, lpparam.packageName, "Warning builders: ${builders.size}; skipNetwork=$skipNetwork; hideReview=$hideReview")
        builders.forEach { method ->
            method.createAfterHook { param ->
                val result = param.result ?: return@createAfterHook
                if (skipNetwork && result.javaClass.name == NETWORK) {
                    param.result = null
                } else if (result.javaClass.name == HINT && matchesWarning(result, skipNetwork, hideReview)) {
                    // These builders already return null when there is no hint to add to the list.
                    param.result = null
                    XposedLog.d(TAG, lpparam.packageName, "Filtered selected installation reminder")
                }
            }
        }
    }

    private fun matchesWarning(result: Any, skipNetwork: Boolean, hideReview: Boolean): Boolean {
        val fields = generateSequence(result.javaClass) { it.superclass }.flatMap { it.declaredFields.asSequence() }.toList()
        val context = fields.firstNotNullOfOrNull { field ->
            if (!Context::class.java.isAssignableFrom(field.type) && !WeakReference::class.java.isAssignableFrom(field.type)) null
            else runCatching {
                field.isAccessible = true
                when (val value = field.get(result)) {
                    is Context -> value
                    is WeakReference<*> -> value.get() as? Context
                    else -> null
                }
            }.getOrNull()
        } ?: return false
        val names = buildList {
            if (skipNetwork) add("install_hint_network_error_msg")
            if (hideReview) add("install_hint_not_checked_hint")
        }
        val warnings = names.mapNotNull { name ->
            val id = context.resources.getIdentifier(name, "string", "com.miui.packageinstaller")
            if (id == 0) null else context.getString(id).takeIf { it.isNotBlank() }
        }
        if (warnings.isEmpty()) return false
        return fields.any { field ->
            if (!field.type.name.startsWith("$HINT\$")) return@any false
            runCatching {
                field.isAccessible = true
                val data = field.get(result) ?: return@runCatching false
                data.javaClass.declaredFields.any { textField ->
                    if (!CharSequence::class.java.isAssignableFrom(textField.type)) false
                    else {
                        textField.isAccessible = true
                        val text = textField.get(data) as? CharSequence
                        text != null && warnings.any { text.contains(it) }
                    }
                }
            }.getOrDefault(false)
        }
    }
}
