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

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import java.lang.reflect.Method

object ScreenUsedTime : BaseHook() {
    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        method1
        method2
        bindRank
        return true
    }

    // Match the row binder by its input model and format, not a version-specific holder name.
    private val bindRank by lazy<Method?> {
        optionalMember("PowerRankRowBinder") {
            it.findMethod {
                searchPackages("com.miui.powercenter.batteryhistory")
                matcher {
                    paramTypes = listOf("com.miui.powercenter.bean.PowerMainBaseBean")
                    returnType = "void"
                    usingEqStrings("%.2f", " | ")
                }
            }.singleOrNull()
        }
    }

    private val method1 by lazy<Method?> {
        optionalMember("ScreenUsedTime1") {
            it.findMethod {
                matcher {
                    // 改动日志 (2026.12.06)：
                    // 旧查询（usingEqStrings("ishtar","nuwa","fuxi") + returnType boolean +
                    // paramCount 0）在 com.miui.securitycenter 13.6.6（HyperOS 4.0.8）上 0 命中：
                    // 机型白名单门（原 PowerRankHelperHolder 内的 SdkHelper，按 Build.DEVICE
                    // 命中 ishtar/nuwa/fuxi 三个机型放行）已从方法体内移除；三个机型串现在只出现在
                    // 其他类的 <clinit> 常量列表里，且没有对应的 boolean 无参方法。
                    // 该门在 OS4.8 改由 PowerRankHelper.<clinit> 的 SDK_INT 判断（静态字段 k）
                    // 决定，方法级白名单检查已不存在，故降级为 optionalMember：
                    // 本 ROM 命中 0 -> 仍为 0（optionalMember 会捕获 single() 的
                    // NoResultException 并返回 null），不再让 initDexKit 抛异常；命中 0 时
                    // init() 里 method1 == null，method2 全部按原逻辑返回 false
                    //（不再强制放行白名单分支）。
                    usingEqStrings("ishtar", "nuwa", "fuxi")
                    returnType = "boolean"
                    paramCount = 0
                }
            }.single()
        }
    }
    private val method2 by lazy<List<Method>> {
        requiredMemberList("ScreenUsedTime2") {
            it.findMethod {
                matcher {
                    // 改动日志 (2026.12.06)：
                    // 类级锚点（declaredClass 同时引用 "not support screenPowerSplit" 和
                    // "PowerRankHelperHolder"）在 OS4.8 仍唯一指向
                    // com.miui.powercenter.legacypowerrank.f（t() 同时引用两串）；该类内
                    // boolean 无参方法现在是 n()/o()/p() 三个（n()/p() 返回
                    // SDK_INT>=99 计算的静态字段 k，o() 恒 true）。张开全部为 false 正好放开
                    // r() 里由 p()/o() 控制的过滤（不在白名单/被判定隐藏的条目也会进入列表），
                    // 即“显示详细耗电数据”的意图，所以保留 requiredMemberList 接受多命中。
                    declaredClass {
                        usingEqStrings("not support screenPowerSplit", "PowerRankHelperHolder")
                    }
                    returnType = "boolean"
                    paramCount = 0
                }
            }
        }
    }

    override fun init() {
        XposedLog.d(TAG, lpparam.packageName, "methods2 :$method2")
        method2.forEach {
            it.createHook {
                returnConstant(
                    when (it) {
                        method1 -> true
                        else -> false
                    }
                )
            }
        }

        bindRank?.createAfterHook { param ->
            val holder = param.thisObject ?: return@createAfterHook
            val model = param.args.firstOrNull() ?: return@createAfterHook
            // Keep the host output intact when a ROM changes its data or layout contract.
            runCatching { showCpuTime(holder, model) }
        }
    }

    private fun showCpuTime(holder: Any, model: Any) {
        if (model.javaClass.name != "com.miui.powercenter.bean.PowerRankBean") return
        val root = holder.javaClass.getField("itemView").get(holder) as? View ?: return
        val label = root.findViewById<TextView>(android.R.id.text1) ?: return
        val parent = label.parent as? LinearLayout ?: return
        if (parent.orientation != LinearLayout.VERTICAL ||
            label.layoutParams.height != ViewGroup.LayoutParams.WRAP_CONTENT) return

        val text = label.text as? String ?: return
        val battery = model.javaClass.getMethod("getBatteryBean").invoke(model) ?: return
        val type = battery.javaClass.getField("drainType").getInt(battery)
        val cpu = battery.javaClass.getField("cpuTime").getLong(battery)
        PowerRankDuration.append(text, type, cpu)?.let { label.text = it }
    }
}

