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
package com.sevtinge.hyperceiler.libhook.rules.systemframework.volume;

import android.content.Context;
import android.content.ContentResolver;
import android.net.Uri;
import android.os.Handler;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.common.utils.prefs.PrefType;
import com.sevtinge.hyperceiler.common.utils.prefs.PrefsChangeObserver;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

public class VolumeDefaultStream extends BaseHook {

    private static final String PREF_KEY = "prefs_key_system_framework_default_volume_stream";
    private volatile int mDefaultVolumeStream;
    private volatile boolean mReleased;
    private PrefsChangeObserver mObserver;
    private ContentResolver mResolver;

    @Override
    public void init() {
        Class<?> mAudioService = findClassIfExists("com.android.server.audio.AudioService");
        if (mAudioService == null) return;
        mDefaultVolumeStream = PrefsBridge.getStringAsInt(PREF_KEY, 0);
        registerHotReloadCleanup(this::releaseObserver);

        findAndHookMethod(mAudioService, "getActiveStreamType", int.class, new IMethodHook() {
            @Override
            public void before(HookParam param) {

                if (mReleased) return;
                ensureObserver((Context) getObjectField(param.getThisObject(), "mContext"));
                int stream = mDefaultVolumeStream;
                if (stream != 0) param.setResult(stream);

            }
        });
    }

    private synchronized void ensureObserver(Context context) {
        if (mReleased || mObserver != null) return;
        Context appContext = context.getApplicationContext();
        if (appContext == null) appContext = context;
        mResolver = appContext.getContentResolver();
        mObserver = new PrefsChangeObserver(appContext, new Handler(appContext.getMainLooper()),
            true, PrefType.String, PREF_KEY, "0") {
            @Override
            public void onChange(PrefType type, Uri uri, String name, Object def) {
                mDefaultVolumeStream = PrefsBridge.getStringAsInt(PREF_KEY, 0);
            }
        };
        mDefaultVolumeStream = PrefsBridge.getStringAsInt(PREF_KEY, 0);
    }

    private synchronized void releaseObserver() {
        mReleased = true;
        if (mObserver != null) mObserver.unregister(mResolver);
        mObserver = null;
        mResolver = null;
    }
}
