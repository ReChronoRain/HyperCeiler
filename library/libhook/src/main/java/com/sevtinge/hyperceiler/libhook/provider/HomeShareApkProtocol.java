/* SPDX-License-Identifier: AGPL-3.0-or-later */
package com.sevtinge.hyperceiler.libhook.provider;

import java.util.regex.Pattern;

public final class HomeShareApkProtocol {
    public static final int TRANSACTION = 0x00484150;
    public static final int ACK = 0x48415031;
    public static final int VERSION = 1;
    public static final int UNAVAILABLE = 0;
    public static final int EXPORT = 1;
    // Only an empty-package probe can select the launcher's own share callback.
    public static final int LAUNCHER = 2;
    public static final int MAX_PACKAGE_LENGTH = 255;
    public static final String ACTIVITY = "com.sevtinge.hyperceiler.home.share.HomeShareApkActivity";

    private static final Pattern PACKAGE = Pattern.compile("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)*");

    private HomeShareApkProtocol() {
    }

    public static boolean validPackage(String name) {
        return name != null && name.length() <= MAX_PACKAGE_LENGTH && PACKAGE.matcher(name).matches();
    }
}
