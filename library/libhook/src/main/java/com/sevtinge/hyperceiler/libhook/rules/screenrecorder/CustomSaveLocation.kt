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
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import org.luckypray.dexkit.query.enums.StringMatchType
import java.io.File
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Locale

/**
 * Redirects ScreenRecorder MediaStore relative path and optional mounted volume to a custom directory.
 */
object CustomSaveLocation : BaseHook() {
    const val PREF_KEY = "screenrecorder_custom_save_path"
    private const val RELATIVE_PATH_KEY = "relative_path"
    private const val MKDIR_LOG_STRING = "Method - mkdir() : screen recorder directory is created: "
    private const val STORAGE_PREFIX = "/storage/"
    private const val EMULATED_PREFIX = "/storage/emulated/0/"
    private const val SDCARD_PREFIX = "/sdcard/"
    private val ALLOWED_COLLECTIONS = mapOf(
        "dcim" to Environment.DIRECTORY_DCIM,
        "movies" to Environment.DIRECTORY_MOVIES,
        "pictures" to Environment.DIRECTORY_PICTURES
    )
    private val DEFAULT_RELATIVE_PATHS = setOf(
        "DCIM/ScreenRecorder",
        "Movies/ScreenRecorder",
        "Pictures/Screenshots"
    )

    private var baseDirMethod: Method? = null

    /** Normalized target parsed from the user-configured path. */
    private class SaveTarget(
        val volumeDirName: String?,
        val volumeName: String?,
        val relativePath: String
    )

    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        baseDirMethod = optionalMember<Method>("screenRecorderBaseDir") { bridge ->
            bridge.findMethod {
                matcher {
                    modifiers = Modifier.STATIC
                    returnType = File::class.java.name
                    paramTypes(Context::class.java)
                    addUsingString(MKDIR_LOG_STRING, StringMatchType.Contains)
                }
            }.singleOrNull()
        }
        return true
    }

    override fun init() {
        val rawPath = PrefsBridge.getString(PREF_KEY, "").orEmpty().trim()
        val target = parseTarget(rawPath) ?: run {
            if (rawPath.isNotEmpty()) {
                XposedLog.w(TAG, packageName, "Unsupported custom save path: $rawPath")
            }
            return
        }
        hookContentValuesPut(target.relativePath)
        hookContentResolverInsert(target)
        hookBaseDirMethod(target)
    }

    private fun hookContentValuesPut(relativePath: String) {
        loadClass("android.content.ContentValues", lpparam.classLoader)
            .findMethod {
                name("put")
                parameterTypes(String::class.java, String::class.java)
            }.createBeforeHook { param ->
                val key = param.args[0] as? String
                val value = (param.args[1] as? String)?.trimEnd('/')
                val isTargetKey = key == RELATIVE_PATH_KEY
                if (isTargetKey && value in DEFAULT_RELATIVE_PATHS) {
                    param.args[1] = relativePath
                }
            }
    }

    private fun hookContentResolverInsert(target: SaveTarget) {
        val volumeName = target.volumeName ?: return
        ContentResolver::class.java.findMethod {
            name("insert")
            parameterTypes(Uri::class.java, ContentValues::class.java)
        }.createBeforeHook { param ->
            val uri = param.args[0] as? Uri
            val values = param.args[1] as? ContentValues
            val isVideoUri = uri == MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            val matchesPath = values?.getAsString(RELATIVE_PATH_KEY) == target.relativePath
            if (isVideoUri && matchesPath) {
                val context = runCatching {
                    getObjectField(param.thisObject, "mContext") as? Context
                }.getOrNull()
                if (context != null) {
                    val mountedVolumes = MediaStore.getExternalVolumeNames(context)
                    if (volumeName in mountedVolumes) {
                        param.args[0] = MediaStore.Video.Media.getContentUri(volumeName)
                    } else {
                        XposedLog.w(TAG, packageName, "Volume not mounted in MediaStore: $volumeName")
                    }
                }
            }
        }
    }

    private fun hookBaseDirMethod(target: SaveTarget) {
        val method = baseDirMethod ?: return
        method.createBeforeHook { param ->
            val rootDir = if (target.volumeDirName == null) {
                Environment.getExternalStorageDirectory()
            } else {
                File(STORAGE_PREFIX + target.volumeDirName)
            }
            val dir = File(rootDir, target.relativePath)
            if (dir.exists() || dir.mkdirs()) {
                param.result = dir
            }
        }
    }

    private fun parseTarget(rawPath: String): SaveTarget? {
        val cleaned = rawPath.trim().replace('\\', '/').trimEnd('/')
        val invalid = cleaned.isEmpty() || cleaned.split("/").any { it == ".." }
        if (invalid) return null
        val (volumeDirName, relativeCandidate) = splitVolumeAndRelative(cleaned)
        val normalizedRelative = normalizeCollectionPath(relativeCandidate) ?: return null
        val volumeName = volumeDirName?.lowercase(Locale.US)
        return SaveTarget(volumeDirName, volumeName, normalizedRelative)
    }

    private fun splitVolumeAndRelative(path: String): Pair<String?, String> {
        val lower = path.lowercase(Locale.US)
        return when {
            lower.startsWith(EMULATED_PREFIX) -> null to path.substring(EMULATED_PREFIX.length)
            lower.startsWith(SDCARD_PREFIX) -> null to path.substring(SDCARD_PREFIX.length)
            lower.startsWith(STORAGE_PREFIX) -> {
                val remainder = path.substring(STORAGE_PREFIX.length)
                val slashIdx = remainder.indexOf('/')
                if (slashIdx <= 0) null to path
                else remainder.substring(0, slashIdx) to remainder.substring(slashIdx + 1)
            }
            else -> null to path.trimStart('/')
        }
    }

    private fun normalizeCollectionPath(relative: String): String? {
        val segments = relative.split("/").filter { it.isNotEmpty() }
        if (segments.isEmpty()) return null
        val rootCanonical = ALLOWED_COLLECTIONS[segments[0].lowercase(Locale.US)] ?: return null
        return if (segments.size == 1) {
            rootCanonical
        } else {
            rootCanonical + "/" + segments.drop(1).joinToString("/")
        }
    }
}
