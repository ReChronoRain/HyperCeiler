// SPDX-License-Identifier: AGPL-3.0-or-later
package android.app;

/** 仅供主机编译，不参与 Android 构建。 */
public final class PendingIntent {
    private final String owner;
    private final boolean activity;

    public PendingIntent(String owner, boolean activity) {
        this.owner = owner;
        this.activity = activity;
    }

    public String getCreatorPackage() {
        return owner;
    }

    public boolean isActivity() {
        return activity;
    }
}
