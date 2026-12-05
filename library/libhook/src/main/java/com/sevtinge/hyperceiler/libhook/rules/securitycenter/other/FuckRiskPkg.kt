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
package com.sevtinge.hyperceiler.libhook.rules.securitycenter.other

import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHooks
import java.lang.reflect.Method

object FuckRiskPkg : BaseHook() {

    override fun useDexKit(): Boolean = true

    override fun initDexKit(): Boolean {
        // 改动日志 (2026.12.06)：
        // 旧实现 return pkg.isNotEmpty()：任何一条查询空返回就让 initDexKit()=false，
        // 整条规则被跳过（日志：Skip hook because initDexKit returned false）。
        // 本 ROM 上三个字符串 riskPkgList / key_virus_pkg_list / show_virus_notification
        // 全 dump 均 0 命中（逐串离线复算：riskPkgList 0、key_virus_pkg_list 0、
        // show_virus_notification 0；而且用“单串”与“三串联合”查都是 0），说明
        // securitycenter 13.6.6 已移除该通知实现——升级到会触发通知的版本时本功能本就
        // 无法恢复，改查询只能让日志变干净。查询保留为 optionalMemberList 以便旧 ROM /
        // 未来 ROM 上自动恢复；这里固定返回 true，由 init() 判空跳过。
        pkg
        return true
    }

    private val pkg by lazy<List<Method>> {
        optionalMemberList("FuckRiskPkg") {
            it.findMethod {
                matcher {
                    usingEqStrings(
                        "riskPkgList", "key_virus_pkg_list", "show_virus_notification"
                    )
                }
            }
        }
    }

    override fun init() {
        if (pkg.isEmpty()) {
            XposedLog.w(
                TAG,
                lpparam.packageName,
                "FuckRiskPkg: riskPkgList/key_virus_pkg_list/show_virus_notification are absent in this ROM; skip"
            )
            return
        }
        pkg.createHooks {
            returnConstant(null)
        }
    }
}
