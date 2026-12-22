package com.sevtinge.hyperceiler.about;

import static com.sevtinge.hyperceiler.provision.utils.NetworkManager.isInternetAvailable;
import static com.sevtinge.hyperceiler.provision.utils.NetworkManager.isNetworkConnected;
import static com.sevtinge.hyperceiler.utils.GithubUserContentGetter.getUserAvatar;
import static com.sevtinge.hyperceiler.utils.GithubUserContentGetter.getUserName;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;

import com.sevtinge.hyperceiler.R;
import com.sevtinge.hyperceiler.about.widget.AboutHeader;
import com.sevtinge.hyperceiler.common.base.BasePreferenceFragment;
import com.sevtinge.hyperceiler.common.log.AndroidLog;
import com.sevtinge.hyperceiler.utils.NetworkStateMonitor;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Keep the PreferenceFragment's own view, adapter and preference lifecycle. */
public final class AboutPageFragment extends BasePreferenceFragment {

    private Preference mAuthor;

    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();

    private final AtomicBoolean mUserInfoLoaded = new AtomicBoolean(false);

    private final NetworkStateMonitor.Listener mNetworkListener = this::checkNetwork;

    @NonNull
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View content = super.onCreateView(inflater, container, savedInstanceState);
        return AboutHeader.inflateRoot(inflater, container, content);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        AboutHeader header = AboutHeader.init(this);
        header.setUpdateAvailable(false);
    }

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.prefs_about;
    }

    @Override
    public void initPrefs() {
        mAuthor = findPreference("prefs_key_about_author");

        if (mAuthor == null) {
            AndroidLog.e("AboutSettingsFragment", "mAuthor is null! Check XML key.");
        }
    }


    @Override
    public void onResume() {
        super.onResume();
        attachNetworkMonitor();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        detachNetworkMonitor();
    }

    private void attachNetworkMonitor() {
        Context context = getSafeContext();
        if (context != null) {
            NetworkStateMonitor.get(context).addListener(mNetworkListener);
        }
    }

    private void detachNetworkMonitor() {
        Context context = getSafeContext();
        if (context != null) {
            NetworkStateMonitor.get(context).removeListener(mNetworkListener);
        }
    }

    private void checkNetwork() {
        if (mUserInfoLoaded.get()) return;
        Context context = getSafeContext();
        if (context == null || mExecutor.isShutdown()) return;

        Context appContext = context.getApplicationContext();
        try {
            mExecutor.execute(() -> {
                if (!isNetworkConnected(appContext) || !isInternetAvailable()) return;
                if (!mUserInfoLoaded.compareAndSet(false, true)) return;
                loadInfoFromNetwork();
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // The view may have been destroyed while a network callback was arriving.
        }
    }


    /** 已在后台线程,直接加载 + 切主线程刷新 UI */
    private void loadInfoFromNetwork() {
        try {
            Bitmap bitmap = getUserAvatar("89193494", "256");
            String name = getUserName("Sevtinge");
            runOnUiThreadIfAlive(() -> {
                if (mAuthor == null) return;
                mAuthor.setIcon(new BitmapDrawable(getResources(), bitmap));
                mAuthor.setTitle(name != null ? name : "Sevtinge");
            });
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
