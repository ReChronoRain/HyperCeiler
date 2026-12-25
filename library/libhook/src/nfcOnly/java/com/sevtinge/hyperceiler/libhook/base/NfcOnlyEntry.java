// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.base;

/** Test build only. Also reject stale framework scopes before any launcher/native bootstrap. */
public final class NfcOnlyEntry extends XposedInitEntry {
    private static final String NFC = "com.android.nfc";
    private boolean accepted;

    @Override public void onModuleLoaded(ModuleLoadedParam param) {
        accepted = NFC.equals(param.getProcessName());
        if (accepted) super.onModuleLoaded(param);
    }

    @Override public void onPackageReady(PackageReadyParam param) {
        if (accepted && NFC.equals(param.getPackageName())) super.onPackageReady(param);
    }

    @Override public void onSystemServerStarting(SystemServerStartingParam param) {}

    @Override public boolean onHotReloading(HotReloadingParam param) {
        return false;
    }

    @Override public void onHotReloaded(HotReloadedParam param) {}
}
