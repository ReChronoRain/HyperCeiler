/*
 * This file is part of HyperCeiler.
 *
 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.sevtinge.hyperceiler.libhook.rules.subscreencenter

import android.content.pm.ApplicationInfo
import org.luckypray.dexkit.DexKitBridge
import java.io.File
import java.util.Properties
import java.util.zip.ZipFile

/** Each host opens its own APK once on a cache miss. */
internal fun scanApk(
    loader: ClassLoader,
    app: ApplicationInfo?,
    discover: (DexKitBridge) -> Map<String, String>,
): Map<String, String> {
    System.loadLibrary("dexkit")
    val bridge = if (app != null) DexKitBridge.create(app.sourceDir) else DexKitBridge.create(loader, false)
    return bridge.use(discover)
}

/** Keep only strings in the host's private code cache, never classes or native handles. */
internal class TargetCache(apk: File, directory: File) {
    private val file = File(directory, "subscreencenter-music-targets.properties")
    private val stamp = ZipFile(apk).use { zip ->
        val dex = Regex("classes[0-9]*[.]dex")
        val entries = zip.entries().asSequence()
            .filter { it.name == "AndroidManifest.xml" || it.name.matches(dex) }
            .map { "${it.name}=${it.crc}" }.toList()
        check(entries.isNotEmpty())
        "2:" + entries.joinToString(",")
    }

    fun read(): Map<String, String>? {
        if (!file.isFile) return null
        val props = Properties()
        file.inputStream().use { props.load(it) }
        if (props.remove("stamp") != stamp) return null
        return props.stringPropertyNames().associateWith { props.getProperty(it) }
    }

    fun write(names: Map<String, String>) {
        val props = Properties().apply {
            putAll(names)
            setProperty("stamp", stamp)
        }
        val parent = requireNotNull(file.parentFile)
        if (!parent.isDirectory) check(parent.mkdirs() || parent.isDirectory)
        val tmp = File.createTempFile("lyrics-", ".tmp", parent)
        try {
            tmp.outputStream().use { props.store(it, null) }
            check(tmp.renameTo(file)) { "Unable to replace target cache" }
        } finally {
            tmp.delete()
        }
    }
}
