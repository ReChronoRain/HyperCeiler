/*
 * This file is part of HyperCeiler.
 *
 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.sevtinge.hyperceiler.libhook.rules.passkey;

import android.credentials.CredentialManager;
import android.os.Build;
import android.view.View;
import android.widget.CompoundButton;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

import io.github.libxposed.api.XposedInterface;

/**
 * Source:
 * https://github.com/Howard20181/HyperPasskey
 * (PasskeyHook.java: hookPackage for com.android.settings)
 *
 * <p>Settings part of HyperPasskey. The credential manager picker hides
 * third-party providers on the China ROM by checking
 * miui.os.Build.IS_INTERNATIONAL_BUILD; these hooks flip that flag to true
 * only for the duration of the picker calls. Howard's Android 14-only
 * DefaultAppPreferenceController hook is omitted because HyperCeiler
 * requires Android 15 or newer.
 */
public class HyperPasskeySettings extends BaseHook {
    private List<Method> onLeftSideClickedMethods = Collections.emptyList();
    private List<Method> onCheckChangedMethods = Collections.emptyList();

    @Override
    protected boolean useDexKit() {
        return true;
    }

    @Override
    protected boolean initDexKit() {
        onLeftSideClickedMethods = optionalMemberList("onLeftSideClicked", bridge ->
            bridge.findMethod(FindMethod.create()
                .searchPackages("com.android.settings.applications.credentials")
                .matcher(MethodMatcher.create()
                    .name("onLeftSideClicked")
                    .paramCount(0)
                    .anyOf(
                        MethodMatcher.create()
                            .addInvoke("Lcom/android/settings/applications/credentials/CombinedProviderInfo;->launchSettingsActivityIntent(Landroid/content/Context;Ljava/lang/CharSequence;Ljava/lang/CharSequence;I)Z"),
                        MethodMatcher.create()
                            .addInvoke("Lcom/android/settings/applications/credentials/CombinedProviderInfo;->launchSettingsActivityIntent(Landroid/content/Context;Ljava/lang/CharSequence;Ljava/lang/CharSequence;I)V")))));
        if (Build.VERSION.SDK_INT >= 37) {
            onCheckChangedMethods = optionalMemberList("onCheckChanged", bridge ->
                bridge.findMethod(FindMethod.create()
                    .searchPackages("com.android.settings.applications.credentials")
                    .matcher(MethodMatcher.create()
                        .name("onCheckChanged")
                        .paramCount(2)
                        .anyOf(
                            MethodMatcher.create()
                                .addInvoke("Lcom/android/settings/applications/credentials/CredentialManagerPreferenceController;->togglePackageNameEnabled(Ljava/lang/String;)Z"),
                            MethodMatcher.create()
                                .addInvoke("Lcom/android/settings/applications/credentials/CredentialManagerPreferenceController;->togglePackageNameDisabled(Ljava/lang/String;)V")))));
        }
        return true;
    }

    @Override
    public void init() {
        Field isInternationalBuild = null;
        try {
            Class<?> buildClass = getClassLoader().loadClass("miui.os.Build");
            isInternationalBuild = buildClass.getDeclaredField("IS_INTERNATIONAL_BUILD");
        } catch (ReflectiveOperationException e) {
            XposedLog.e(TAG, getPackageName(), "find IS_INTERNATIONAL_BUILD failed", e);
        }
        IsInternationalBuildHooker hooker = new IsInternationalBuildHooker(isInternationalBuild);
        try {
            hookDefaultCombinedPicker(hooker);
        } catch (Exception e) {
            XposedLog.e(TAG, getPackageName(), "hook DefaultCombinedPicker failed", e);
        }
        try {
            hookDefaultCombinedPreferenceController(hooker);
        } catch (Exception e) {
            XposedLog.e(TAG, getPackageName(), "hook DefaultCombinedPreferenceController failed", e);
        }
        for (Method method : onLeftSideClickedMethods) {
            deoptimize(method);
            chain(method, hooker);
        }
        if (Build.VERSION.SDK_INT >= 37) {
            try {
                hookCredentialManagerPreferenceController();
            } catch (Exception e) {
                XposedLog.e(TAG, getPackageName(), "hook CredentialManagerPreferenceController failed", e);
            }
        }
    }

    private void hookDefaultCombinedPicker(XposedInterface.Hooker hooker)
        throws ReflectiveOperationException {
        Class<?> picker = getClassLoader().loadClass(
            "com.android.settings.applications.credentials.DefaultCombinedPicker");
        try {
            Method setDefaultKey = picker.getDeclaredMethod("setDefaultKey", String.class);
            deoptimize(setDefaultKey);
            chain(setDefaultKey, hooker);
        } catch (NoSuchMethodException ignored) {
        }
    }

    private void hookDefaultCombinedPreferenceController(XposedInterface.Hooker hooker)
        throws ReflectiveOperationException {
        Class<?> controller = getClassLoader().loadClass(
            "com.android.settings.applications.credentials.DefaultCombinedPreferenceController");
        try {
            Method getCombinedProviderInfos = controller.getDeclaredMethod(
                "getCombinedProviderInfos", CredentialManager.class, int.class);
            deoptimize(getCombinedProviderInfos);
            chain(getCombinedProviderInfos, hooker);
        } catch (NoSuchMethodException ignored) {
        }
    }

    private void hookCredentialManagerPreferenceController() throws ReflectiveOperationException {
        ClassLoader classLoader = getClassLoader();
        Class<?> combiPreferenceClass = classLoader.loadClass(
            "com.android.settings.applications.credentials.CredentialManagerPreferenceController$CombiPreference");
        Method onBindViewHolder = combiPreferenceClass.getDeclaredMethod("onBindViewHolder",
            classLoader.loadClass("androidx.preference.PreferenceViewHolder"));
        Field mChecked = combiPreferenceClass.getDeclaredField("mChecked");
        mChecked.setAccessible(true);
        Field mOnClickListener = combiPreferenceClass.getDeclaredField("mOnClickListener");
        mOnClickListener.setAccessible(true);
        Field mSwitch = combiPreferenceClass.getDeclaredField("mSwitch");
        mSwitch.setAccessible(true);
        Method maybeUpdateContentDescription =
            combiPreferenceClass.getDeclaredMethod("maybeUpdateContentDescription");
        Class<?> viewHolderClass =
            classLoader.loadClass("androidx.recyclerview.widget.RecyclerView$ViewHolder");
        Field itemViewField = viewHolderClass.getDeclaredField("itemView");
        itemViewField.setAccessible(true);
        Class<?> rIdClass = classLoader.loadClass("com.android.settingslib.R$id");
        Field switchWidget = rIdClass.getDeclaredField("switchWidget");
        switchWidget.setAccessible(true);

        for (Method onCheckChanged : onCheckChangedMethods) {
            chain(onBindViewHolder, chain -> {
                Object result = chain.proceed();
                Object combiPreference = chain.getThisObject();
                if (mSwitch.get(combiPreference) == null
                    && itemViewField.get(chain.getArg(0)) instanceof View itemView) {
                    View checkableView = itemView.findViewById(switchWidget.getInt(null));
                    if (checkableView instanceof CompoundButton switchView) {
                        switchView.setChecked(mChecked.getBoolean(combiPreference));
                        switchView.setOnClickListener(buttonView -> {
                            try {
                                Object clickListener = mOnClickListener.get(combiPreference);
                                if (clickListener == null) return;
                                boolean isChecked = switchView.isChecked();
                                boolean accepted = (Boolean) xposed().getInvoker(onCheckChanged)
                                    .invoke(clickListener, combiPreference, isChecked);
                                if (!accepted) {
                                    PasskeyFieldUtils.setBooleanField(mChecked, combiPreference, false);
                                    switchView.setChecked(false);
                                }
                            } catch (ReflectiveOperationException e) {
                                XposedLog.e(TAG, getPackageName(),
                                    "Failed setOnCheckedChangeListener", e);
                            }
                        });
                        PasskeyFieldUtils.setObjectField(mSwitch, combiPreference, switchView);
                        xposed().getInvoker(maybeUpdateContentDescription).invoke(combiPreference);
                    }
                }
                return result;
            });
        }
    }

    /**
     * Temporarily reports an international build while the hooked picker
     * code runs, then restores the original value.
     */
    private record IsInternationalBuildHooker(
        @Nullable Field field) implements XposedInterface.Hooker {
        private static final ReentrantLock LOCK = new ReentrantLock(true);
        private static final ThreadLocal<Integer> DEPTH = ThreadLocal.withInitial(() -> 0);
        private static final ThreadLocal<Boolean> PREV_VALUE = new ThreadLocal<>();

        @Nullable
        @Override
        public Object intercept(@NonNull XposedInterface.Chain chain) throws Throwable {
            if (field == null) return chain.proceed();
            LOCK.lock();
            try {
                int depth = DEPTH.get();
                if (depth == 0) {
                    boolean prev = field.getBoolean(null);
                    PREV_VALUE.set(prev);
                    if (!prev) {
                        PasskeyFieldUtils.setStaticBooleanField(field, true);
                    }
                }
                DEPTH.set(depth + 1);
                try {
                    return chain.proceed();
                } finally {
                    int d = DEPTH.get() - 1;
                    if (d == 0) {
                        Boolean prev = PREV_VALUE.get();
                        PREV_VALUE.remove();
                        DEPTH.remove();
                        if (prev != null) {
                            PasskeyFieldUtils.setStaticBooleanField(field, prev);
                        }
                    } else {
                        DEPTH.set(d);
                    }
                }
            } finally {
                LOCK.unlock();
            }
        }
    }
}
