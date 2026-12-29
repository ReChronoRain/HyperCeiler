package com.sevtinge.hyperceiler.home.base;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sevtinge.hyperceiler.home.Header;
import com.sevtinge.hyperceiler.home.SubSettingLauncher;
import com.sevtinge.hyperceiler.home.utils.HeaderUtils;
import com.sevtinge.hyperceiler.home.widget.SwitchManager;
import com.sevtinge.hyperceiler.tab.PagerFragment;
import com.sevtinge.hyperceiler.ui.HomePageActivity;

import java.util.ArrayList;
import java.util.List;

public abstract class BasePreferenceFragment extends PagerFragment {

    protected List<Header> mHeaders;

    protected int getHeadersResourceId() {
        return 0;
    }

    protected PackageManager getPackageManager() {
        return requireActivity().getPackageManager();
    }

    public void buildAdapter() {
        List<Header> headers = new ArrayList<>();
        int resource = getHeadersResourceId();
        if (resource > 0) {
            HeaderUtils.loadHeadersFromResource(requireContext(), resource, headers);
            updateHeaderList(headers);
        }
        mHeaders = headers;
    }

    @Override
    public void onViewInflated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        buildAdapter();
        super.onViewInflated(view, savedInstanceState);
    }

    public void onHeaderClick(Header header, int i) {
        if (header.fragment != null) {
            new SubSettingLauncher(requireContext())
                .setDestination(header.fragment)
                .setTitleText(header.title)
                .setTitleRes(header.titleRes)
                .setArguments(header.fragmentArguments)
                .setInflatedXml(header.inflatedXml)
                .setIsSecondLayerPage(true)
                .launch();
        }
    }

    public void updateHeaderList(List<Header> headers) {}

    public SwitchManager getSwitchManager() {
        if (getActivity() instanceof HomePageActivity) {
           return ((HomePageActivity) getActivity()).getSwitchManager();
        }
        return null;
    }

    protected final boolean isActivityAlive() {
        Activity activity = getActivity();
        return activity != null && !activity.isFinishing() && !activity.isDestroyed();
    }

    protected final boolean isFragmentContextAvailable() {
        return isAdded() && getContext() != null && isActivityAlive();
    }

    protected final boolean isFragmentUiAvailable() {
        return isFragmentContextAvailable() && getView() != null;
    }

    @Nullable
    protected final Context getSafeContext() {
        return isFragmentContextAvailable() ? getContext() : null;
    }

    protected final void runOnUiThreadIfAlive(@NonNull Runnable action) {
        if (!isFragmentContextAvailable()) {
            return;
        }
        Activity activity = getActivity();
        if (activity == null) {
            return;
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (isFragmentContextAvailable()) {
                action.run();
            }
            return;
        }
        activity.runOnUiThread(() -> {
            if (isFragmentContextAvailable()) {
                action.run();
            }
        });
    }

    protected final void postIfViewAlive(@Nullable View view, @NonNull Runnable action) {
        if (view == null) {
            return;
        }
        view.post(() -> {
            if (isFragmentUiAvailable()) {
                action.run();
            }
        });
    }
}
