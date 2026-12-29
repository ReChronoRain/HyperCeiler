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
package com.sevtinge.hyperceiler.libhook.rules.camera

import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool.getPackageVersionCode
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import org.json.JSONObject
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method
import java.lang.reflect.Modifier

// 感谢 HolyBear
object CloudWatermark : BaseHook() {

    private var cloudCheck: Method? = null

    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        // 仅在预解析阶段允许查找方法。优先按版本选用特征，未匹配时再查另一套，避免重复扫描。
        cloudCheck = if (getPackageVersionCode(lpparam) >= 630040000) {
            cloudMethod ?: cloudOld
        } else {
            cloudOld ?: cloudMethod
        }
        // 旧版清理入口可能不存在，不能因此跳过独立的本地水印元数据解析。
        cloudDelete
        return true
    }

    private val cloudOld by lazy<Method?> {
        // 6.2 版判断入口。与新版使用不同的缓存键，避免交叉复用。
        optionalMember("cloudLegacy") {
            it.findMethod {
                searchPackages("com.xiaomi.camera")
                matcher {
                    addInvoke {
                        modifiers = Modifier.FINAL
                        paramTypes(Long::class.java)
                        returnType = "boolean"
                    }
                    returnType = "boolean"
                }
            }.single()
        }
    }
    private val cloudMethod by lazy<Method?> {
        // 6.3 起的机型判断入口。6.6、6.7 上实际匹配到滤镜判断，不能据此认定完整水印效果。
        optionalMember("cloudDevice") {
            it.findMethod {
                searchPackages("com.xiaomi.camera")
                matcher {
                    addUsingField("Landroid/os/Build;->DEVICE:Ljava/lang/String;")
                    returnType = "boolean"
                    modifiers = Modifier.FINAL
                }
            }.single()
        }
    }

    private val cloudDelete by lazy<Method?> {
        // 6.2 起部分版本具有清理入口，保留已有水印时才需要该匹配。
        optionalMember("deleteCloud") {
            it.findClass {
                matcher {
                    addUsingString("watermark_enable", StringMatchType.Equals)
                }
            }.findMethod {
                matcher {
                    addInvoke("Ljava/util/List;->isEmpty()Z")
                    addInvoke("Ljava/lang/Boolean;->booleanValue()Z")
                    returnType = "void"
                }
            }.single()
        }
    }

    override fun init() {
        val check = cloudCheck
        if (check != null) {
            runCatching {
                check.createHook {
                    returnConstant(true)
                }
            }.onFailure {
                XposedLog.w(TAG, packageName, "相机水印判断入口注册失败", it)
            }
        }

        runCatching {
            cloudDelete?.createHook {
                before {
                    it.result = null
                }
            }
        }.onFailure {
            XposedLog.w(TAG, packageName, "相机水印清理入口注册失败", it)
        }

        JSONObject::class.java.findMethod {
            name("optJSONObject")
        }.createHook {
            before {
                // 6.6 与 6.7 相机按完整键名读取水印限制。近似名称可能属于其他配置，须原样保留。
                if ("limitation" == it.args.firstOrNull()) {
                    it.result = null
                }
            }
        }
    }
}

