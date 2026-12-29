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
package com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.core.graphics.toColorInt
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DisplayUtils.dp2px
import io.github.lingqiqi5211.ezhooktool.core.callMethod
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldAs
import io.github.lingqiqi5211.ezhooktool.xposed.EzXposed
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import java.lang.reflect.Method
import java.lang.reflect.Modifier

object ShowBatteryTemperatureNew : BaseHook() {
    override fun useDexKit() = true

    private var displayMethods = emptyList<Method>()
    private var legacyChargeMethod: Method? = null

    override fun initDexKit(): Boolean {
        // 13.8.1 formats the temperature category separately for current_temperature_state
        // and reference_current_temp. Both fragments also have a synthetic Context -> String
        // forwarder. Only the real formatters compare the four thresholds and read strings.
        val candidates = optionalMemberList<Method>("SurfaceTemperatureLabels") { bridge ->
            bridge.findMethod {
                searchPackages("com.miui.powercenter")
                matcher {
                    modifiers = Modifier.PRIVATE or Modifier.STATIC
                    paramTypes("android.content.Context")
                    returnType = "java.lang.String"
                    addInvoke("Ljava/lang/Math;->abs(I)I")
                    addInvoke("Landroid/content/Context;->getString(I)Ljava/lang/String;")
                    usingNumbers(10, 31, 43, 46)
                }
            }
        }
        displayMethods = BatteryTemperature.surfaceMethods(candidates)
        legacyChargeMethod = if (displayMethods.any { it.declaringClass.name == BatteryTemperature.CHARGE_FRAGMENT }) {
            null
        } else {
            findLegacyChargeMethod()
        }
        return displayMethods.isNotEmpty() || legacyChargeMethod != null
    }

    private fun findLegacyChargeMethod(): Method? {
        // 13.6.6 builds the value directly in the nightcharge package.
        val candidates = optionalMemberList<Method>("SmartChargeTemperature") { bridge ->
            bridge.findMethod {
                searchPackages("com.miui.powercenter.nightcharge")
                matcher {
                    paramTypes("android.content.Context")
                    modifiers = Modifier.STATIC
                    returnType = "java.lang.String"
                    addUsingString("℃")
                }
            }
        }
        return candidates.singleOrNull(BatteryTemperature::isFormatter)
    }

    override fun init() {
        displayMethods.forEach {
            hookLabel(it, includeUnit = true, tenths = true)
            if (it.declaringClass.name == BatteryTemperature.CHARGE_FRAGMENT) {
                runCatching { bindUpdates(it.declaringClass) }
                    .onFailure { error -> debugCallbackError("Temperature lifecycle", error) }
            } else {
                runCatching { bindBatteryTab(it.declaringClass) }
                    .onFailure { error -> debugCallbackError("Battery tab lifecycle", error) }
            }
        }
        val legacy = legacyChargeMethod ?: return
        try {
            hookLabel(legacy, includeUnit = true)
        } catch (_: Throwable) {
            if (displayMethods.isEmpty()) oldBatteryTemperature()
        }
    }

    private fun bindBatteryTab(fragment: Class<*>) {
        val created = fragment.getDeclaredMethod("onViewCreated", View::class.java, Bundle::class.java)
        if (Modifier.isStatic(created.modifiers) || created.returnType != Void.TYPE) return
        val rows = BatteryTemperatureRows { debugCallbackError("Update battery tab temperature", it) }
        registerHotReloadCleanup { rows.close() }
        created.createHook {
            after { param ->
                if (param.hasThrowable || param.isSkipped) return@after
                val root = param.args.firstOrNull() as? View ?: return@after
                rows.afterViewCreated(root)
            }
        }
    }

    private fun hookLabel(method: Method, includeUnit: Boolean, tenths: Boolean = false) {
        method.createHook {
            after { param ->
                if (param.hasThrowable || param.isSkipped) return@after
                val context = param.args.firstOrNull() as? Context ?: return@after
                val value = BatteryTemperature.read(context) ?: return@after
                param.result = when {
                    tenths -> BatteryTemperature.display(value)
                    includeUnit -> "${value / 10}℃"
                    else -> (value / 10).toString()
                }
            }
        }
    }

    // On 13.8.1 the stock worker calculates the text once at page creation.
    // Subscribe only for the lifetime of this fragment. Never replace the OEM
    // handler or update a different preference when the page is recreated.
    private fun bindUpdates(fragmentClass: Class<*>) {
        val create = fragmentClass.getDeclaredMethod("onCreatePreferences", Bundle::class.java, String::class.java)
        val destroy = fragmentClass.getDeclaredMethod("onDestroy")
        val updates = ChargeTemperatureUpdates(
            update = { row, label ->
                if (row.callMethod("getText")?.toString() != label) row.callMethod("setText", label)
            },
            onError = { debugCallbackError("Update charge temperature", it) }
        )
        registerHotReloadCleanup { updates.close() }
        destroy.createHook {
            before { param -> updates.unbind(param.thisObject) }
        }
        create.createHook {
            before { param -> updates.unbind(param.thisObject) }
            after { param ->
                if (param.hasThrowable || param.isSkipped) return@after
                val fragment = param.thisObject
                runCatching {
                    val context = (fragment.callMethod("getContext") as? Context)?.applicationContext
                        ?: return@runCatching
                    val row = fragment.callMethod("findPreference", "reference_current_temp") ?: return@runCatching
                    updates.bind(fragment, context, row)
                }.onFailure { debugCallbackError("Bind charge temperature", it) }
            }
        }
    }

    @SuppressLint("DiscouragedApi")
    private fun oldBatteryTemperature() {
        val batteryFragmentClass = findClassIfExists("com.miui.powercenter.BatteryFragment")
        val fragment = batteryFragmentClass ?: findClass("com.miui.powercenter.a")
        val method = fragment.declaredMethods.singleOrNull(BatteryTemperature::isFormatter) ?: return
        hookLabel(method, includeUnit = false)

        val runnable = findClass("${fragment.name}\$a")
        runnable.findMethod { name("run") }.createHook {
            after { hookParam ->
                val context = EzXposed.appContext
                val isDarkMode =
                    context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
                val currentTemperatureState =
                    context.resources.getIdentifier(
                        "current_temperature_state",
                        "id",
                        "com.miui.securitycenter"
                    )
                val view = hookParam.thisObject.getObjectFieldAs<View>("a")

                val textView = view.findViewById<TextView>(currentTemperatureState)
                textView.apply {
                    when (layoutParams) {
                        is LinearLayout.LayoutParams -> {
                            (layoutParams as LinearLayout.LayoutParams).topMargin = 0
                            setPadding(0, dp2px(4f), 0, 0)
                            height = dp2px(49f)
                        }
                    }
                    setTextSize(TypedValue.COMPLEX_UNIT_DIP, 36.4f)
                    gravity = Gravity.NO_GRAVITY
                    typeface = Typeface.create(null, 700, false)
                    textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                }

                val temperatureContainer =
                    context.resources.getIdentifier(
                        "temperature_container",
                        "id",
                        "com.miui.securitycenter"
                    )
                when (val childView =
                    view.findViewById<LinearLayout>(temperatureContainer).getChildAt(1)) {
                    is LinearLayout -> {
                        childView.orientation = LinearLayout.VERTICAL
                        val l1 = childView.getChildAt(0)
                        val l2 = childView.getChildAt(1)
                        val linearLayout = LinearLayout(context)
                        val linearLayout1 =
                            LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                        val tempView = TextView(context).apply {
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            )
                            (layoutParams as LinearLayout.LayoutParams).marginStart =
                                dp2px(3.6f)
                            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.1f)
                            setTextColor(if (isDarkMode) "#e6e6e6".toColorInt() else "#333333".toColorInt())
                            setPadding(0, dp2px(26f), 0, 0)
                            text = "℃"
                            gravity = Gravity.NO_GRAVITY
                            typeface = Typeface.create(null, 700, false)
                            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                        }
                        childView.removeAllViews()
                        linearLayout.addView(l1)
                        linearLayout1.addView(l2)
                        linearLayout1.addView(tempView)
                        childView.addView(linearLayout)
                        childView.addView(linearLayout1)
                    }

                    is RelativeLayout -> {
                        val relativeLayout = RelativeLayout(context)
                        val l1 = childView.getChildAt(0)
                        val l2 = childView.getChildAt(1).apply {
                            layoutParams = RelativeLayout.LayoutParams(
                                RelativeLayout.LayoutParams.WRAP_CONTENT,
                                RelativeLayout.LayoutParams.WRAP_CONTENT
                            ).also {
                                it.addRule(RelativeLayout.BELOW, l1.id)
                                it.addRule(RelativeLayout.ALIGN_START, l1.id)
                            }
                            (layoutParams as RelativeLayout.LayoutParams).topMargin =
                                -dp2px(0.78f)
                        }
                        val tempView = TextView(context).apply {
                            layoutParams = RelativeLayout.LayoutParams(
                                RelativeLayout.LayoutParams.WRAP_CONTENT,
                                RelativeLayout.LayoutParams.WRAP_CONTENT
                            ).also {
                                it.addRule(RelativeLayout.END_OF, l2.id)
                                it.addRule(RelativeLayout.ALIGN_BOTTOM, l2.id)
                            }
                            setPadding(dp2px(3.6f), 0, 0, dp2px(5.9f))
                            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.1f)
                            setTextColor(if (isDarkMode) "#e6e6e6".toColorInt() else "#333333".toColorInt())
                            text = "℃"
                            gravity = Gravity.NO_GRAVITY
                            typeface = Typeface.create(null, 700, false)
                            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                        }
                        childView.removeAllViews()
                        relativeLayout.addView(l1)
                        relativeLayout.addView(l2)
                        relativeLayout.addView(tempView)
                        childView.addView(relativeLayout)
                    }
                }
            }
        }
    }
}

