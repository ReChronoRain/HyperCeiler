// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.base;

import android.util.Log;

import com.sevtinge.hyperceiler.common.utils.NfcPayment;

/** Test build only. Also reject stale framework scopes before any launcher/native bootstrap. */
public final class NfcOnlyEntry extends XposedInitEntry {
    private boolean accepted;

    @Override public void onModuleLoaded(ModuleLoadedParam param) {
        accepted = NfcPayment.PACKAGE.equals(param.getProcessName());
        if (!accepted) return;
        Log.i(NfcPayment.TAG, "Isolated NFC module loaded");
        super.onModuleLoaded(param);
    }

    @Override public void onPackageReady(PackageReadyParam param) {
        if (!accepted || !NfcPayment.PACKAGE.equals(param.getPackageName())) return;
        Log.i(NfcPayment.TAG, "NFC package ready");
        super.onPackageReady(param);
    }

    @Override public void onSystemServerStarting(SystemServerStartingParam param) {}

    @Override public boolean onHotReloading(HotReloadingParam param) {
        return false;
    }

    @Override public void onHotReloaded(HotReloadedParam param) {}
}
