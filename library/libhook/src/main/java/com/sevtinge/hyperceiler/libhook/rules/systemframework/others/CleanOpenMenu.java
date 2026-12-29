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
package com.sevtinge.hyperceiler.libhook.rules.systemframework.others;

import android.content.Intent;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool;

public class CleanOpenMenu extends BaseHook {
    @Override
    public void init() {
        new ChooserFilter(ChooserFilter.Menu.OPEN).install();
    }

    static String contentType(Intent intent, Object resolvedType) {
        String explicit = intent.getType();
        if (explicit != null) return explicit;
        String scheme = intent.getScheme();
        if ("http".equals(scheme) || "https".equals(scheme) || "vnd.youtube".equals(scheme)) {
            return "link/*";
        }
        // ComputerEngine already resolved content URIs. Never call the provider here.
        return resolvedType instanceof String type && type.indexOf('/') > 0 ? type : null;
    }

    static boolean matches(String appAndUser, String type) {
        String key = ChooserFilter.Menu.OPEN.key + "_" + appAndUser;
        return hideMimeType(PrefsBridge.getInt(key, AppsTool.MimeType.ALL), type);
    }

    private static boolean hideMimeType(int mimeFlags, String mimeType) {
        int dataType = AppsTool.MimeType.OTHERS;
        if (mimeType.startsWith("image/")) dataType = AppsTool.MimeType.IMAGE;
        else if (mimeType.startsWith("audio/")) dataType = AppsTool.MimeType.AUDIO;
        else if (mimeType.startsWith("video/")) dataType = AppsTool.MimeType.VIDEO;
        else if (mimeType.startsWith("text/") ||
                mimeType.startsWith("application/pdf") ||
                mimeType.startsWith("application/msword") ||
                mimeType.startsWith("application/vnd.ms-") ||
                mimeType.startsWith("application/vnd.openxmlformats-"))
            dataType = AppsTool.MimeType.DOCUMENT;
        else if (mimeType.startsWith("application/vnd.android.package-archive") ||
                mimeType.startsWith("application/zip") ||
                mimeType.startsWith("application/x-zip") ||
                mimeType.startsWith("application/octet-stream") ||
                mimeType.startsWith("application/rar") ||
                mimeType.startsWith("application/x-rar") ||
                mimeType.startsWith("application/x-tar") ||
                mimeType.startsWith("application/x-bzip") ||
                mimeType.startsWith("application/gzip") ||
                mimeType.startsWith("application/x-lz") ||
                mimeType.startsWith("application/x-compress") ||
                mimeType.startsWith("application/x-7z") ||
                mimeType.startsWith("application/java-archive"))
            dataType = AppsTool.MimeType.ARCHIVE;
        else if (mimeType.startsWith("link/")) dataType = AppsTool.MimeType.LINK;
        return (mimeFlags & dataType) == dataType;
    }
}
