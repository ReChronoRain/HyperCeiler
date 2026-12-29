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
package com.sevtinge.hyperceiler.libhook.rules.downloads

import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findAllMethods
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHooks
import java.io.IOException
import java.lang.reflect.Modifier

// https://github.com/YifePlayte/WOMMO/blob/6069e7d/app/src/main/java/com/yifeplayte/wommo/hook/hooks/singlepackage/downloadprovider/RemoveXlDownload.kt
object RemoveXlDownload : BaseHook() {
    override fun init() {
        loadClass("com.android.providers.downloads.config.XLConfig").findAllMethods {
            filter {
                (name == "setDebug" || name == "setSoDebug") && !Modifier.isAbstract(modifiers)
            }
        }.createHooks {
            returnConstant(null)
        }

        loadClass("com.android.providers.downloads.util.FileUtil").findMethod {
            name("createFile")
        }.createHook {
            before {
                if (isLogPath(it.args.firstOrNull() as? String)) {
                    it.throwable = IOException("已阻止创建迅雷日志文件")
                }
            }
        }
    }
}

// 仅匹配完整的日志目录名。相似文件名、备份目录和普通下载路径必须原样传给系统。
private fun isLogPath(path: String?): Boolean {
    if (path == null) return false
    val name = ".xlDownload"
    var start = path.indexOf(name)
    while (start >= 0) {
        val end = start + name.length
        if ((start == 0 || path[start - 1] == '/') && (end == path.length || path[end] == '/')) return true
        start = path.indexOf(name, end)
    }
    return false
}
