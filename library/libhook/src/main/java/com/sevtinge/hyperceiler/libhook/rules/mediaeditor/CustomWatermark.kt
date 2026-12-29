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
package com.sevtinge.hyperceiler.libhook.rules.mediaeditor

import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method

/** Overrides the device model name used by MediaEditor watermarks. */
object CustomWatermark : BaseHook() {
    private var legacyMethod: Method? = null
    private var newMethod: Method? = null

    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        legacyMethod = optionalMember("CustomWatermark") { bridge ->
            bridge.findMethod {
                matcher {
                    addUsingString("K30 Pro Zoom E", StringMatchType.Equals)
                    returnType = "java.lang.String"
                }
            }.singleOrNull()
        }
        newMethod = if (legacyMethod == null) {
            optionalMember("CustomWatermarkNew") { bridge ->
                bridge.findClass {
                    matcher {
                        addUsingString("check geocode selectable", StringMatchType.Contains)
                    }
                }.findMethod {
                    matcher {
                        addInvoke("Ljava/lang/String;->hashCode()I")
                        returnType = "java.lang.String"
                        paramCount = 3
                    }
                }.singleOrNull()
            }
        } else {
            null
        }
        return true
    }

    private val name by lazy {
        PrefsBridge.getString("mediaeditor_custom_watermark", "")
    }

    override fun init() {
        val target = legacyMethod ?: newMethod ?: return
        target.createHook {
            returnConstant(name)
        }
    }
}

