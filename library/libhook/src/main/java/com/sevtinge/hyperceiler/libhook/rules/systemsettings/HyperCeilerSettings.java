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
package com.sevtinge.hyperceiler.libhook.rules.systemsettings;

import static com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool.getModuleRes;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.os.Bundle;
import android.os.UserHandle;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.common.utils.api.ProjectApi;
import com.sevtinge.hyperceiler.libhook.R;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import com.sevtinge.hyperceiler.libhook.utils.api.PropUtils;

import java.util.ArrayList;
import java.util.List;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

public class HyperCeilerSettings extends BaseHook {

    private static final long HEADER_ID = 666;

    private int settingsIconResId;
    private Class<?> mPreferenceHeader;
    private final int opt = PrefsBridge.getStringAsInt("prefs_key_settings_icon", 0);
    private final int mIconModeInt = PrefsBridge.getStringAsInt("prefs_key_settings_icon_mode", 0);
    private volatile boolean mTargetIdsResolved = false;
    private volatile int mDeviceId;
    private volatile int mThemesId;
    private volatile int mSpecialId;
    private volatile int mTimerId;
    private volatile boolean mIsLegacyMiui;

    @Override
    public void init() {
        initSettingsIcon();
        hookUpdateHeaderList();
    }

    private void initSettingsIcon() {
        settingsIconResId = mIconModeInt == 0
            ? R.drawable.ic_hyperceiler_settings_v140
            : R.drawable.ic_hyperceiler_settings_v130;
    }

    private void hookUpdateHeaderList() {
        Class<?> mMiuiSettings = findClassIfExists("com.android.settings.MiuiSettings");
        if (mMiuiSettings == null) return;

        findAndHookMethod(mMiuiSettings, "updateHeaderList", List.class, new IMethodHook() {
            @Override
            @SuppressLint("DiscouragedApi")
            public void after(HookParam param) {
                if (param.getArgs()[0] == null || opt == 0) return;

                Activity activity = (Activity) param.getThisObject();
                Context context = activity.getBaseContext();
                List<Object> headers = (List<Object>) param.getArgs()[0];
                if (containsHyperCeilerHeader(headers)) return;

                Object header = createHyperCeilerHeader(context);
                if (header == null) return;

                insertHeaderAtPosition(headers, context, header);
            }
        });
    }

    private Object createHyperCeilerHeader(Context context) {
        if (mPreferenceHeader == null) {
            mPreferenceHeader = findClassIfExists("com.android.settingslib.miuisettings.preference.PreferenceActivity$Header");
        }
        if (mPreferenceHeader == null) return null;

        Resources modRes = getModuleRes(context);
        Object header = newInstance(mPreferenceHeader);

        // 设置基本属性
        setLongField(header, "id", HEADER_ID);
        setIntField(header, "iconRes", settingsIconResId);
        setObjectField(header, "title", modRes.getString(R.string.library_app_name));

        // 设置 Intent
        Intent intent = new Intent();
        intent.putExtra("isDisplayHomeAsUpEnabled", true);
        intent.setClassName(ProjectApi.mAppModulePkg, "com.sevtinge.hyperceiler.ui.SplashActivity");
        setObjectField(header, "intent", intent);

        // 设置用户信息
        Bundle bundle = new Bundle();
        ArrayList<UserHandle> users = new ArrayList<>();
        users.add((UserHandle) newInstance(UserHandle.class, 0));
        bundle.putParcelableArrayList("header_user", users);
        setObjectField(header, "extras", bundle);

        return header;
    }

    private void insertHeaderAtPosition(List<Object> headers, Context context, Object header) {
        int insertPosition = findInsertPosition(headers, context, header);

        if (insertPosition == -1) {
            insertPosition = Math.min(25, headers.size());
            inheritAdjacentGroupId(headers, header, insertPosition);
        }

        headers.add(insertPosition, header);
    }

    private boolean containsHyperCeilerHeader(List<Object> headers) {
        for (Object header : headers) {
            if (getLongField(header, "id") == HEADER_ID) return true;
        }
        return false;
    }

    private void inheritAdjacentGroupId(List<Object> headers, Object header, int insertPosition) {
        if (headers.isEmpty()) return;

        int adjacentPosition = insertPosition > 0 ? insertPosition - 1 : 0;
        int groupId = getIntField(headers.get(adjacentPosition), "groupId");
        setIntField(header, "groupId", groupId);
    }

    private int findInsertPosition(List<Object> headers, Context context, Object header) {
        if (!mTargetIdsResolved) {
            Resources res = context.getResources();
            String pkg = context.getPackageName();
            mDeviceId = res.getIdentifier("my_device", "id", pkg);
            mThemesId = res.getIdentifier("launcher_settings", "id", pkg);
            mSpecialId = res.getIdentifier("other_special_feature_settings", "id", pkg);
            mTimerId = res.getIdentifier("app_timer", "id", pkg);
            mIsLegacyMiui = PropUtils.getProp("ro.miui.ui.version.code", 0) < 14;
            mTargetIdsResolved = true;
        }

        int targetId = switch (opt) {
            case 1 -> mDeviceId;
            case 2 -> mThemesId;
            case 3 -> mIsLegacyMiui ? mSpecialId : mTimerId;
            default -> 0;
        };
        if (targetId == 0) {
            return -1;
        }

        for (int position = 0; position < headers.size(); position++) {
            Object head = headers.get(position);
            long id = getLongField(head, "id");

            if (id == targetId) {
                int groupId = getIntField(head, "groupId");
                setIntField(header, "groupId", groupId);
                return position + 1;
            }
        }

        return -1;
    }
}
