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
package com.sevtinge.hyperceiler.libhook.rules.screenrecorder

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setStaticObjectField

object SaveToMovies : BaseHook() {
    override fun init() {
        // 部分版本直接写入相对路径，不依赖目录常量。先注册这一入口，避免常量不可写时丢失保存规则。
        ContentValues::class.java.getDeclaredMethod("put", String::class.java, String::class.java)
            .createBeforeHook { param ->
                if (param.args[0] != "relative_path") return@createBeforeHook
                val path = param.args[1] as? String ?: return@createBeforeHook
                val redirected = RecorderStorage.redirect(path)
                if (redirected !== path) param.args[1] = redirected
            }

        if (isMoreHyperOSVersion(4f)) {
            // 录屏 4.16.3.4.1 写入后仍按旧目录检查是否有录制内容。只补齐此查询，保留历史录像。
            ContentResolver::class.java.getDeclaredMethod(
                "query", Uri::class.java, Array<String>::class.java, String::class.java,
                Array<String>::class.java, String::class.java
            ).createBeforeHook { param ->
                if (RecorderStorage.isRecordingCheck(param.args)) param.args[2] = RecorderStorage.BOTH
            }
        }

        // 另一条路径使用目录常量创建录像目录。保留录屏进程内原有的兼容处理。
        Environment::class.java.setStaticObjectField("DIRECTORY_DCIM", "Movies")
    }
}

internal object RecorderStorage {
    private const val CAMERA = "DCIM"
    private const val ORIGINAL = "is_pending=0 AND _data LIKE '%/DCIM/ScreenRecorder/%'"
    const val BOTH = "is_pending=0 AND (_data LIKE '%/DCIM/ScreenRecorder/%' OR _data LIKE '%/Movies/ScreenRecorder/%')"

    // 只替换首段目录。保留自定义子目录、尾部斜线和路径中其余同名片段。
    fun redirect(path: String): String = when {
        path == CAMERA -> "Movies"
        path.startsWith("DCIM/") -> "Movies" + path.substring(CAMERA.length)
        else -> path
    }

    fun isRecordingCheck(args: Array<out Any?>): Boolean {
        if (args.size != 5 || args[3] != null || args[4] != null) return false
        val selection = args[2] as? String ?: return false
        if (selection.trimEnd() != ORIGINAL) return false
        val columns = args[1] as? Array<*> ?: return false
        return columns.size == 1 && columns[0] == "_id" &&
            args[0] == MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    }
}
