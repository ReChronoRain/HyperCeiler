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

import android.app.NotificationChannel;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

public class MoreNotificationSettings extends BaseHook {

    // 澎湃系统的渠道设置使用 setting_badge，旧版保留 badge。
    private static final String[] VISIBLE_PREF_KEYS = {
        "importance", "badge", "setting_badge", "allow_keyguard"
    };

    @Override
    public void init() {
        if ("com.android.systemui".equals(getPackageName())) {
            hookOnClickInfoItem();
            return;
        }

        Class<?> baseNotificationSettings = findClassIfExists(
            "com.android.settings.notification.BaseNotificationSettings", getClassLoader());

        if (baseNotificationSettings != null) {
            hookSetPrefVisible(baseNotificationSettings);
        } else {
            XposedLog.w(TAG, getPackageName(), "BaseNotificationSettings not found");
        }

        // OS4 在同一台设备上可能由系统设置和通知栏分别打开不同的渠道页面。
        boolean found = false;
        for (String name : new String[]{
            "com.android.settings.notification.ChannelNotificationSettings",
            "com.android.settings.notification.app.ChannelNotificationSettings"
        }) {
            Class<?> fragment = findClassIfExists(name, getClassLoader());
            if (fragment == null) continue;
            try {
                fragment.getDeclaredMethod("setupChannelDefaultPrefs");
                hookAllMethods(fragment, "setupChannelDefaultPrefs", new SetupChannelDefaultPrefsHook());
                found = true;
            } catch (NoSuchMethodException ignored) {
                // 继承方法由实际声明该方法的类处理。
            } catch (Throwable t) {
                XposedLog.e(TAG, getPackageName(), "无法注册渠道设置回调 " + name, t);
            }
        }
        if (!found) XposedLog.w(TAG, getPackageName(), "未找到渠道设置回调");
    }

    private void hookSetPrefVisible(Class<?> clazz) {
        hookAllMethods(clazz, "setPrefVisible", new IMethodHook() {
            @Override
            public void before(HookParam param) {
                Object pref = param.getArgs()[0];
                if (pref == null) return;

                String prefKey = (String) callMethod(pref, "getKey");
                for (String key : VISIBLE_PREF_KEYS) {
                    if (key.equals(prefKey)) {
                        param.getArgs()[1] = true;
                        break;
                    }
                }
            }
        });
    }

    private void hookOnClickInfoItem() {
        hookAllMethods("com.android.systemui.statusbar.notification.row.MiuiNotificationMenuRow",
            "onClickInfoItem", new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    try {
                        Context context = (Context) param.getArgs()[0];
                        Object parent = getObjectField(param.getThisObject(), "mParent");
                        Object entry = callMethod(parent, "getEntry");
                        Object channel = callMethod(entry, "getChannel");
                        String channelId = (String) callMethod(channel, "getId");

                        if ("miscellaneous".equals(channelId)) return;

                        Object notification = callMethod(entry, "getSbn");

                        Class<?> notifUtil = findClassIfExists(
                            "com.android.systemui.miui.statusbar.notification.NotificationUtil",
                            context.getClassLoader());
                        if (notifUtil != null) {
                            Boolean isHybrid = (Boolean) callStaticMethod(notifUtil, "isHybrid", notification);
                            if (Boolean.TRUE.equals(isHybrid)) return;
                        }

                        Intent intent = createIntent(notification, channelId);
                        callMethod(context, "startActivityAsUser", intent, android.os.Process.myUserHandle());
                        param.setResult(null);// 关闭面板
                        ClassLoader cl = context.getClassLoader();
                        Class<?> dependencyClass = findClass("com.android.systemui.Dependency", cl);
                        Class<?> modalControllerClass = findClass(
                            "com.android.systemui.statusbar.notification.modal.ModalController", cl);
                        Object modalController = callStaticMethod(dependencyClass, "get", modalControllerClass);
                        callMethod(modalController, "animExitModelCollapsePanels");

                    } catch (Throwable t) {
                        XposedLog.e(TAG, getPackageName(), "onClickInfoItem hook error", t);
                    }
                }
            });
    }

    private class SetupChannelDefaultPrefsHook implements IMethodHook {
        @Override
        public void after(HookParam param) {
            Object settings = param.getThisObject();
            bindPreference(settings, "importance", "mImportance");
            bindPreference(settings, "setting_badge", "mBadge");
            bindPreference(settings, "badge", "mBadge");
            bindPreference(settings, "allow_keyguard", "mAllowKeyguard");
        }
    }

    // OS4 可能只创建控件而未绑定更新回调。保留原厂监听器，跳过旧版不存在的控件。
    private void bindPreference(Object settings, String key, String field) {
        try {
            Object pref = callMethod(settings, "findPreference", key);
            if (pref == null || callMethod(pref, "getOnPreferenceChangeListener") != null) return;
            setObjectField(settings, field, pref);
            if ("importance".equals(key)) {
                Object backup = getObjectField(settings, "mBackupImportance");
                if (!(backup instanceof Integer value) || value <= 0) return;
                int index;
                try {
                    index = (int) pref.getClass().getMethod("findIndexOfValue", String.class)
                        .invoke(pref, value.toString());
                } catch (NoSuchMethodException legacy) {
                    index = (int) callMethod(pref, "findSpinnerIndexOfValue", value.toString());
                }
                if (index >= 0) callMethod(pref, "setValueIndex", index);
            }
            Object listener = createChannelListener(settings, key);
            if (listener != null) callMethod(pref, "setOnPreferenceChangeListener", listener);
        } catch (Throwable t) {
            XposedLog.e(TAG, getPackageName(), "无法绑定通知渠道设置项 " + key, t);
        }
    }

    private Object createChannelListener(Object settings, String key) {
        Class<?> listenerClass = findClassIfExists(
            "androidx.preference.Preference$OnPreferenceChangeListener", getClassLoader());
        if (listenerClass == null) return null;
        InvocationHandler handler = (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> listenerClass.getName() + "@" + Integer.toHexString(System.identityHashCode(proxy));
                    default -> null;
                };
            }
            if (!"onPreferenceChange".equals(method.getName()) || args == null || args.length != 2) return false;
            try {
                return applyChannelChange(settings, key, args[1]);
            } catch (Throwable t) {
                XposedLog.e(TAG, getPackageName(), "无法应用通知渠道设置项 " + key, t);
                return false;
            }
        };
        return Proxy.newProxyInstance(getClassLoader(), new Class[]{listenerClass}, handler);
    }

    private boolean applyChannelChange(Object settings, String key, Object value) {
        NotificationChannel channel = (NotificationChannel) getObjectField(settings, "mChannel");
        if (channel == null || channel.getImportance() == 0 ||
            Boolean.TRUE.equals(callMethod(settings, "isChannelBlocked", channel)) ||
            !Boolean.TRUE.equals(callMethod(settings, "isChannelConfigurable", channel))) return false;

        if ("allow_keyguard".equals(key)) return applyKeyguardChange(settings, channel, value);
        return updateChannelPreference(settings, channel, key, value);
    }

    // 锁屏通知使用目标应用的独立策略，不依赖渠道后端。写入后按渠道编号回读。
    private boolean applyKeyguardChange(Object settings, NotificationChannel channel, Object value) {
        if (!(value instanceof Boolean show) || !Boolean.TRUE.equals(callMethod(settings, "canShowKeyguard"))) return false;
        Class<?> helper = findClassIfExists(
            "com.android.settings.notification.NotificationSettingsHelper", getClassLoader());
        Object pkg = getObjectField(settings, "mTargetPkg");
        Object context = callMethod(settings, "getContext");
        if (helper == null || !(pkg instanceof String target) || target.isEmpty() || context == null) return false;
        callStaticMethod(helper, "setShowKeyguard", context, target, channel.getId(), show);
        return show.equals(callMethod(settings, "canShowKeyguard", channel.getId()));
    }

    // 重要程度和角标由同一后端保存。先核对包名与用户编号，再修改渠道对象。
    private boolean updateChannelPreference(Object settings, NotificationChannel channel, String key, Object value) {
        Object backend = getObjectField(settings, "mBackend");
        Object pkg = getObjectField(settings, "mPkg");
        Object uid = getObjectField(settings, "mUid");
        if (backend == null || !(pkg instanceof String name) || name.isEmpty() ||
            !(uid instanceof Integer userId) || userId < 0) return false;

        if ("importance".equals(key)) {
            if (!(value instanceof String text) || !text.matches("[1-5]")) return false;
            int importance = Integer.parseInt(text);
            channel.setImportance(importance);
            callMethod(channel, "lockFields", 4); // 用户已指定重要程度
            callMethod(backend, "updateChannel", name, userId, channel);
            setObjectField(settings, "mBackupImportance", importance);
            callMethod(settings, "updateDependents", false);
        } else {
            if (!(value instanceof Boolean show)) return false;
            channel.setShowBadge(show);
            callMethod(channel, "lockFields", 128); // 用户已指定角标显示状态
            callMethod(backend, "updateChannel", name, userId, channel);
            callMethod(settings, "refreshNotificationShade", false);
        }
        return true;
    }

    private Intent createIntent(Object notification, String channelId) {
        String pkgName = (String) callMethod(notification, "getPackageName");
        int uid = (int) callMethod(notification, "getAppUid");

        Bundle bundle = new Bundle();
        bundle.putString("android.provider.extra.CHANNEL_ID", channelId);
        bundle.putString("package", pkgName);
        bundle.putInt("uid", uid);
        bundle.putString("miui.targetPkg", pkgName);

        Intent intent = new Intent("android.intent.action.MAIN");
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.putExtra(":android:show_fragment", "com.android.settings.notification.ChannelNotificationSettings");
        intent.putExtra(":android:show_fragment_args", bundle);
        intent.setClassName("com.android.settings", "com.android.settings.SubSettings");

        return intent;
    }
}
