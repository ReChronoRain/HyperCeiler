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
package com.sevtinge.hyperceiler.libhook.rules.soundrecorder

import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook
import java.lang.reflect.Method

object UnlockRecordingScene : BaseHook() {
    private var unlockMethod: Method? = null
    private var unlockHdMethod: Method? = null

    // 只接管与“录音场景”直接相关的 FeatureParser 开关；其他 key（is_xiaomi_device、
    // support_voip_record、support_24bit_record、support_interview_record_param 等）原样放行，
    // 避免把“解锁录音场景”扩大成“解锁全部录音特性”而影响无关功能。
    private val RECORD_SCENE_KEYS = setOf(
        "support_record_param",     // 场景选择入口（RecSettingProvider / SoundRecorder 界面）
        "support_hd_record_param",  // 8.2.0 内联到 j0()/x2.m，决定 record_preset=hd
        "support_stereo_record",    // 8.2.0 内联到 x2.m，决定 AudioFormat 是否使用双声道
    )

    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        // 改动日志 (2026.12.06)：
        // 8.2.0-99d630057 里原先“support_hd_record_param + boolean”的方法已不存在（内联进调用点），
        // 旧查询 0 命中，requiredMember 抛 NoResultException 让整条规则（含仍在的 v0 hook）一起被跳过
        // （设备日志 modules_2026-12-05T23:23:30.053718.log 23:23:46 / 23:34:58）。
        // 因此两个旧查询都降为 optionalMember：命中就继续用（兼容旧版 SoundRecorderSettings.v0()Z 与
        // 旧版 HD 布尔方法），0 命中也不再中断规则。v0()Z 在本版仍是唯一命中：
        //   Lcom/android/soundrecorder/SoundRecorderSettings;->v0()Z（内部调用 FeatureParser "support_record_param"）。
        unlockMethod = optionalMember("recordScene") {
            it.findMethod {
                matcher {
                    usingEqStrings("support_record_param")
                    returnType = "boolean"
                }
            }.singleOrNull()
        }
        unlockHdMethod = optionalMember("recordScene2") {
            it.findMethod {
                matcher {
                    usingEqStrings("support_hd_record_param")
                    returnType = "boolean"
                }
            }.singleOrNull()
        }
        return true
    }

    override fun init() {
        unlockMethod?.createHook {
            returnConstant(true)
        }

        unlockHdMethod?.createHook {
            returnConstant(true)
        }

        // 改动日志 (2026.12.06)：
        // 8.2.0 把“HD/立体声”门槛从独立布尔方法内联成了 FeatureParser.getBoolean(key, false)：
        //   - SoundRecorderSettings.j0(Context)String 用它选 pref_key_extra_param 的默认值（true 才能得到 "4"）
        //   - x2.m.b(...) 用它把 "4" 映射成 record_preset=hd，并按 "support_stereo_record" 设置双声道 ChannelMask
        // 所以直接对 FeatureParser 的这两个 key 强制 true，等价于旧版“HD 布尔方法 returnConstant(true)”：
        // 旧版那个方法本身也只是把同一个 key 的结果返回，改 key 与改方法对调用方完全等价。
        // 过滤只针对上面 RECORD_SCENE_KEYS 白名单，其余 FeatureParser 调用（is_xiaomi_device 等）不受影响；
        // w0()Z 故意不 hook：它控制的是“录音音质”偏好项（pref_key_enable_recording_quality，默认 true）的可见性，
        // 不是场景门槛，强制 true 只会在白名单机型上暴露一个与固件不匹配的音质下拉。
        findAndHookMethod(
            "miui.util.FeatureParser",
            "getBoolean",
            String::class.java,
            Boolean::class.javaPrimitiveType,
            object : IMethodHook {
                override fun before(param: HookParam) {
                    val key = param.args[0] as? String ?: return
                    if (key in RECORD_SCENE_KEYS) param.result = true
                }
            }
        )
    }
}
