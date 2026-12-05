/* SPDX-License-Identifier: AGPL-3.0-or-later */
package com.sevtinge.hyperceiler.libhook.rules.weather;

import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.net.Uri;
import java.util.function.Predicate;

/** Registers a ContentObserver for weather/authorization preference updates on Android. */
final class WeatherPrefObserverOS4 {
    private WeatherPrefObserverOS4() {}

    static Object[] register(Context context, String uriText, Predicate<Uri> filter, Runnable onDirty) {
        if (context == null) return null;
        ContentResolver resolver = context.getContentResolver();
        if (resolver == null) return null;
        ContentObserver observer = new ContentObserver(null) {
            @Override
            public void onChange(boolean selfChange, Uri uri) {
                if (filter.test(uri)) {
                    onDirty.run();
                }
            }
        };
        resolver.registerContentObserver(Uri.parse(uriText), true, observer);
        return new Object[]{resolver, observer};
    }

    static void unregister(Object resolver, Object observer) {
        if (resolver instanceof ContentResolver r && observer instanceof ContentObserver o) {
            r.unregisterContentObserver(o);
        }
    }
}
