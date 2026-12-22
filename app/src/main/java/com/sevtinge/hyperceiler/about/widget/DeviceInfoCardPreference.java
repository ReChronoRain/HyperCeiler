package com.sevtinge.hyperceiler.about.widget;

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.getSystemVersionIncremental;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreAndroidVersion;
import static com.sevtinge.hyperceiler.libhook.utils.api.PropUtils.getProp;
import static com.sevtinge.hyperceiler.libhook.utils.api.PropUtils.getPropSu;

import android.content.Context;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;

import android.content.Context;
import android.text.TextUtils;
import android.view.View;
import android.widget.TextView;

import androidx.preference.PreferenceViewHolder;

import com.sevtinge.hyperceiler.R;
import com.sevtinge.hyperceiler.utils.AboutPhoneUtils;
import com.sevtinge.hyperceiler.utils.ThreadUtils;

import java.util.Objects;

import fan.preference.FolmeAnimationController;
import fan.preference.PreferenceStyle;

public class DeviceInfoCardPreference extends Preference implements PreferenceStyle {

    private static volatile String sCachedPrivateDeviceName;
    private static volatile boolean sPrivateDeviceNameLoading;

    private View mRootView;
    private TextView mDeviceNameTitle;
    private TextView mDeviceInfoDeviceTitle, mDeviceInfoDeviceSummary;
    private TextView mDeviceInfoAndroidTitle, mDeviceInfoAndroidSummary;
    private TextView mDeviceInfoOSTitle, mDeviceInfoOSSummary;

    public DeviceInfoCardPreference(@NonNull Context context) {
        this(context, null);
    }

    public DeviceInfoCardPreference(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public DeviceInfoCardPreference(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setLayoutResource(R.layout.app_device_info_item2);
    }

    @Override
    public void onBindViewHolder(@NonNull PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        mRootView = holder.itemView;
        mRootView.setFocusable(false);
        mRootView.setClickable(false);
        mDeviceNameTitle = mRootView.findViewById(R.id.device_name);
        mDeviceInfoDeviceTitle = mRootView.findViewById(R.id.device_info_device_title);
        mDeviceInfoDeviceSummary = mRootView.findViewById(R.id.device_info_device_summary);
        mDeviceInfoAndroidTitle = mRootView.findViewById(R.id.device_info_android_title);
        mDeviceInfoAndroidSummary = mRootView.findViewById(R.id.device_info_android_summary);
        mDeviceInfoOSTitle = mRootView.findViewById(R.id.device_info_os_title);
        mDeviceInfoOSSummary = mRootView.findViewById(R.id.device_info_os_summary);

        refreshDeviceInfo();
    }

    public void refreshDeviceInfo() {
        if (mDeviceNameTitle == null) return;

        String marketName = getProp("ro.product.marketname");
        String androidVersion = getProp("ro.build.version.release");
        String osVersion = AboutPhoneUtils.addVersionSuffix(getContext());

        if (Objects.equals(marketName, "")) marketName = android.os.Build.MODEL;
        if (Objects.equals(osVersion, "")) osVersion = getSystemVersionIncremental();
        if (Objects.equals(osVersion, "")) osVersion = androidVersion;

        String deviceName;
        if (isMoreAndroidVersion(36)) {
            deviceName = sCachedPrivateDeviceName;
            if (TextUtils.isEmpty(deviceName)) {
                deviceName = getProp("persist.sys.device_name");
                loadPrivateDeviceNameAsync();
            }
        } else {
            deviceName = getProp("persist.sys.device_name");
        }

        if (Objects.equals(deviceName, "")) deviceName = marketName;

        mDeviceNameTitle.setText(deviceName);
        mDeviceInfoDeviceTitle.setText(marketName);
        mDeviceInfoDeviceSummary.setText(com.sevtinge.hyperceiler.core.R.string.about_device_info_device);
        mDeviceInfoAndroidTitle.setText(androidVersion);
        mDeviceInfoAndroidSummary.setText(com.sevtinge.hyperceiler.core.R.string.about_device_info_android);
        mDeviceInfoOSTitle.setText(osVersion);
        mDeviceInfoOSSummary.setText(com.sevtinge.hyperceiler.core.R.string.about_device_info_os);
    }

    private void loadPrivateDeviceNameAsync() {
        if (sPrivateDeviceNameLoading) return;
        sPrivateDeviceNameLoading = true;
        ThreadUtils.getBackgroundExecutor().execute(() -> {
            try {
                String resolved = getPropSu("persist.private.device_name");
                if (!TextUtils.isEmpty(resolved)) {
                    sCachedPrivateDeviceName = resolved;
                    View root = mRootView;
                    if (root != null) {
                        root.post(() -> {
                            if (mDeviceNameTitle != null) {
                                mDeviceNameTitle.setText(resolved);
                            }
                        });
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                sPrivateDeviceNameLoading = false;
            }
        });
    }

    @Override
    public boolean isTouchAnimationEnable() {
        return false;
    }

    @Override
    public boolean isCardStyleEnabled() {
        return true;
    }
}
