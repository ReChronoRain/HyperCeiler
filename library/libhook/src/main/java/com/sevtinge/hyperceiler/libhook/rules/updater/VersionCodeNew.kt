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
package com.sevtinge.hyperceiler.libhook.rules.updater

import android.os.Build
import android.text.TextUtils
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHooks
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setStaticObjectField
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook
import java.lang.reflect.Method

object VersionCodeNew : BaseHook() {
    private var mBigMethod: Method? = null
    private var mOSMethod: List<Method> = emptyList()
    private var mOSCode: Method? = null

    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        mBigMethod = optionalMember("VersionCodeNew1") { bridge ->
            val candidates = bridge.findMethod {
                matcher {
                    usingEqStrings("ro.miui.ui.version.name")
                    returnType = "java.lang.String"
                    paramCount = 0
                }
            }
            candidates.singleOrNull()
                ?: candidates.firstOrNull { data ->
                    data.invokes.none { it.name == "startsWith" }
                }
        }
        mOSMethod = optionalMemberList<Method>("VersionCodeNew2") {
            it.findMethod {
                matcher {
                    usingEqStrings("ro.mi.os.version.incremental")
                    returnType = "java.lang.String"
                }
            }
        }.orEmpty()
        mOSCode = optionalMember("VersionCodeNew3") {
            it.findMethod {
                matcher {
                    usingEqStrings("ro.mi.os.version.name", "OS")
                }
            }.singleOrNull()
        }
        return true
    }

    private val mOldVersionCode: String
        get() = PrefsBridge.getString("various_updater_big_version", "OS2")

    private val mVersionCode: String
        get() = PrefsBridge.getString("various_updater_miui_version", "OS2.0.200.0.VOCCNXM")

    private val mXmsVersion: String
        get() = PrefsBridge.getString("various_updater_xms_version", "")

    private fun spoofSystemProperty(param: HookParam) {
        val key = param.args[0] as? String ?: return
        when (key) {
            "persist.sys.xms.version",
            "ro.mi.xms.version.incremental" -> {
                val xmsVersion = mXmsVersion
                if (!TextUtils.isEmpty(xmsVersion)) {
                    param.result = xmsVersion
                }
            }

            "ro.mi.os.version.incremental",
            "ro.build.version.incremental" -> {
                val versionCode = mVersionCode
                if (!TextUtils.isEmpty(versionCode)) {
                    param.result = versionCode
                }
            }
        }
    }

    override fun init() {
        val originalIncremental = Build.VERSION.INCREMENTAL
        val initialVersionCode = mVersionCode
        if (!TextUtils.isEmpty(initialVersionCode)) {
            Build.VERSION::class.java.setStaticObjectField("INCREMENTAL", initialVersionCode)
            registerHotReloadCleanup {
                Build.VERSION::class.java.setStaticObjectField("INCREMENTAL", originalIncremental)
            }
        }

        // 原始修改版本名
        findClassIfExists("com.android.updater.Application")
            ?.findMethod { name("onCreate") }
            ?.createBeforeHook {
                val versionCode = mVersionCode
                if (!TextUtils.isEmpty(versionCode)) {
                    Build.VERSION::class.java.setStaticObjectField("INCREMENTAL", versionCode)
                }
            }

        // 大版本名字修改
        mBigMethod?.createBeforeHook {
            val oldVersionCode = mOldVersionCode
            if (!TextUtils.isEmpty(oldVersionCode)) {
                it.result = oldVersionCode
            }
        }

        // OS 版本名修改
        if (mOSMethod.isNotEmpty()) {
            mOSMethod.createHooks {
                before {
                    val versionCode = mVersionCode
                    if (!TextUtils.isEmpty(versionCode)) {
                        it.result = versionCode
                    }
                }
            }
        }

        // OS 版本修改
        mOSCode?.createBeforeHook {
            val versionCode = mVersionCode
            if (!TextUtils.isEmpty(versionCode)) {
                val parts = versionCode.split(".")
                if (parts.size >= 3) {
                    it.result = "${parts[0]}.${parts[1]}.${parts[2]}"
                }
            }
        }

        val propHook = object : IMethodHook {
            override fun before(param: HookParam) {
                spoofSystemProperty(param)
            }
        }
        findAndHookMethod("android.os.SystemProperties", "get", String::class.java, propHook)
        findAndHookMethod("android.os.SystemProperties", "get", String::class.java, String::class.java, propHook)
    }
}
