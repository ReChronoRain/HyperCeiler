package com.sevtinge.hyperceiler.utils;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;

import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

public final class NetworkStateMonitor {

    private static final long DEBOUNCE_MS = 1500L;
    private static volatile NetworkStateMonitor sInstance;

    /** 只有一个回调：网络状态可能已变化（已防抖，主线程触发） */
    public interface Listener {
        void onNetworkChanged();
    }

    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final Set<Listener> mListeners = new CopyOnWriteArraySet<>();
    private final ConnectivityManager mConnectivityManager;

    private ConnectivityManager.NetworkCallback mCallback;
    private long mLastNotifyTime;
    private boolean mRegistered;

    private NetworkStateMonitor(Context appContext) {
        mConnectivityManager = (ConnectivityManager)
            appContext.getSystemService(Context.CONNECTIVITY_SERVICE);
    }

    public static NetworkStateMonitor get(Context context) {
        if (sInstance == null) {
            synchronized (NetworkStateMonitor.class) {
                if (sInstance == null) {
                    sInstance = new NetworkStateMonitor(context.getApplicationContext());
                }
            }
        }
        return sInstance;
    }

    // ---- 对外 API ----

    public void addListener(Listener l) {
        if (l == null) return;
        boolean wasEmpty = mListeners.isEmpty();
        mListeners.add(l);
        if (wasEmpty) register();
    }

    public void removeListener(Listener l) {
        if (l == null) return;
        mListeners.remove(l);
        if (mListeners.isEmpty()) unregister();
    }

    /** 主动触发一次带防抖的检查（与系统回调共用同一份防抖状态） */
    public void checkNetworkDebounced() {
        long now = System.currentTimeMillis();
        if (now - mLastNotifyTime < DEBOUNCE_MS) return;
        mLastNotifyTime = now;
        mMainHandler.post(() -> {
            for (Listener l : mListeners) l.onNetworkChanged();
        });
    }

    // ---- 内部 ----

    private void register() {
        if (mRegistered || mConnectivityManager == null) return;

        mCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(@NonNull Network network) {
                checkNetworkDebounced();
            }
            @Override
            public void onLost(@NonNull Network network) {
                checkNetworkDebounced();
            }
            @Override
            public void onCapabilitiesChanged(@NonNull Network network,
                                              @NonNull NetworkCapabilities caps) {
                // 有无 INTERNET 能力都走同一路径，使用方自查 isNetworkConnected 即可
                checkNetworkDebounced();
            }
        };

        try {
            NetworkRequest request = new NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build();
            mConnectivityManager.registerNetworkCallback(request, mCallback);
            mRegistered = true;
        } catch (Exception e) {
            mCallback = null;
            mRegistered = false;
        }
    }

    private void unregister() {
        if (mConnectivityManager != null && mCallback != null) {
            try {
                mConnectivityManager.unregisterNetworkCallback(mCallback);
            } catch (Exception ignored) {}
        }
        mCallback = null;
        mRegistered = false;
    }
}
