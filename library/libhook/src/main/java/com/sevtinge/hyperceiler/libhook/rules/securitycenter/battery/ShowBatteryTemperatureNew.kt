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
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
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

    private var chargeFormatter: Method? = null

    override fun initDexKit(): Boolean {
        chargeFormatter = findChargeFormatter()
        if (chargeFormatter == null) smartChargeClazz
        return true
    }
    private val smartChargeClazz by lazy<Method> {
        requiredMember("SmartChargeClazz") {
            it.findMethod {
                searchPackages("com.miui.powercenter.nightcharge")
                matcher {
                    // 改动日志 (2026.12.06)：
                    // 旧查询（nightcharge 包 + 1 参 + static + addInvoke(Math.abs(I)I)）在
                    // com.miui.securitycenter 13.6.6（HyperOS 4.0.8）上 0 命中：
                    // 充电保护界面重写后，温度文本改由 ChargeProtectFragment#M0(Context) 直接
                    // 生成，不再用 Math.abs 去掉负号。
                    // M0 是 private static，方法体：registerReceiver(BATTERY_CHANGED) ->
                    // getIntExtra("temperature") / 10 -> append("℃")，与旧锚点“1 个 Context 参数、
                    // 返回温度文本”的语义完全一致（Hook 后结果被替换为同样的“温度+℃”）。
                    // 全 dump 中同时满足 nightcharge 包 + static + 1 参 + 返回 java.lang.String +
                    // 引用字符串 "℃" 的方法只有 M0 一个：旧 0 -> 新 1。
                    paramCount = 1
                    modifiers = Modifier.STATIC
                    returnType = "java.lang.String"

                    addUsingString("℃")
                }
            }.single()
        }
    }

    override fun init() {
        chargeFormatter?.let {
            installChargeTemperature(it)
            return
        }
        try {
            newBatteryTemperature()
        } catch (_: Throwable) {
            oldBatteryTemperature()
        }
    }

    // 13.8.1 在电池保护页显示温度区间。只识别读取四个阈值并返回文案的方法，排除合成转发。
    private fun findChargeFormatter(): Method? {
        val candidates = optionalMemberList<Method>("ChargeProtectTemperature") { bridge ->
            bridge.findMethod {
                searchPackages("com.miui.powercenter.nightcharge")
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
        return BatteryTemperature.formatter(candidates)
    }

    private fun installChargeTemperature(formatter: Method) {
        formatter.createHook {
            after { param ->
                if (!param.hasThrowable && !param.isSkipped) {
                    val context = param.args.firstOrNull() as? Context
                    val value = context?.let(BatteryTemperature::read)
                    if (value != null) param.result = BatteryTemperature.display(value)
                }
            }
        }
        runCatching { bindUpdates(formatter.declaringClass) }
            .onFailure { debugCallbackError("绑定电池保护页温度刷新", it) }
    }

    // 该页只在创建时读取一次温度，销毁或重载时解除订阅。
    private fun bindUpdates(fragmentClass: Class<*>) {
        val create = fragmentClass.getDeclaredMethod("onCreatePreferences", Bundle::class.java, String::class.java)
        val destroy = fragmentClass.getDeclaredMethod("onDestroy")
        val updates = ChargeTemperatureUpdates(
            update = { row, label ->
                if (row.callMethod("getText")?.toString() != label) row.callMethod("setText", label)
            },
            onError = { debugCallbackError("更新电池保护页温度", it) }
        )
        registerHotReloadCleanup { updates.close() }
        destroy.createHook {
            before { param -> updates.unbind(param.thisObject) }
        }
        create.createHook {
            before { param -> updates.unbind(param.thisObject) }
            after { param ->
                if (!param.hasThrowable && !param.isSkipped) {
                    runCatching { subscribe(param.thisObject, updates) }
                        .onFailure { debugCallbackError("订阅电池保护页温度", it) }
                }
            }
        }
    }

    private fun subscribe(fragment: Any, updates: ChargeTemperatureUpdates) {
        val context = (fragment.callMethod("getContext") as? Context)?.applicationContext ?: return
        val row = fragment.callMethod("findPreference", "reference_current_temp") ?: return
        updates.bind(fragment, context, row)
    }

    private fun newBatteryTemperature() {
        smartChargeClazz.createHook {
            after {
                it.result = getBatteryTemperature(it.args[0] as Context).toString() + "℃"
            }
        }
    }

    @SuppressLint("DiscouragedApi")
    private fun oldBatteryTemperature() {
        val batteryFragmentClass = findClassIfExists("com.miui.powercenter.BatteryFragment")
        if (batteryFragmentClass != null) {findClass("com.miui.powercenter.BatteryFragment")} else {findClass("com.miui.powercenter.a")}.findMethod { paramCount(1); returnType(String::class.java); isStatic() }.createHook {
            after {
                it.result = getBatteryTemperature(it.args[0] as Context).toString()
            }
        }

        if (batteryFragmentClass != null) {findClass($$"com.miui.powercenter.BatteryFragment$a")} else {findClass($$"com.miui.powercenter.a$a")}.findMethod { name("run") }.createHook {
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

    private fun getBatteryTemperature(context: Context): Int {
        return context.registerReceiver(
            null as BroadcastReceiver?,
            IntentFilter("android.intent.action.BATTERY_CHANGED")
        )!!.getIntExtra("temperature", 0) / 10
    }
}

