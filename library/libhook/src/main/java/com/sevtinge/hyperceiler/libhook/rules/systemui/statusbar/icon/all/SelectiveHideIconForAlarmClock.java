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
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all;

import android.app.AlarmManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.os.Handler;
import android.provider.Settings;
import android.text.TextUtils;
import android.text.format.DateFormat;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper;

import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

import java.lang.ref.WeakReference;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.Objects;
import java.util.TimeZone;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

public class SelectiveHideIconForAlarmClock extends BaseHook {

    private static final String STATE_POLICY = "SelectiveHideIconForAlarmClock.policy";
    private static final String STATE_CONTEXT = "SelectiveHideIconForAlarmClock.context";
    private static final String STATE_ALARM_STATE = "SelectiveHideIconForAlarmClock.alarmState";
    private boolean lastAlarmState = false;
    private boolean os4;
    private WeakReference<Object> boundPolicy = new WeakReference<>(null);
    private long systemAlarmTime;

    @Override
    public void init() {
        os4 = DeviceHelper.System.isMoreHyperOSVersion(4f);
        Boolean restoredAlarmState = getHotReloadRuntimeState(STATE_ALARM_STATE, Boolean.class);
        if (restoredAlarmState != null) {
            lastAlarmState = restoredAlarmState;
        }
        Object restoredPolicy = getHotReloadRuntimeState(STATE_POLICY, Object.class);
        Context restoredContext = getHotReloadRuntimeState(STATE_CONTEXT, Context.class);
        if (restoredPolicy != null && restoredContext != null) {
            setupPolicy(restoredPolicy, restoredContext);
            if (os4) updateAlarmVisibility(restoredPolicy, lastAlarmState);
        }

        Class<?> phonePolicy = findClassIfExists("com.android.systemui.statusbar.phone.PhoneStatusBarPolicy$4");
        findAndHookMethod(phonePolicy, "onAlarmChanged", boolean.class, new AlarmChangedHook());

        // OS4 的部分系统界面已将构造过程内联，策略类没有独立构造方法。
        // 首次分发闹钟状态时图标槽和上下文均已就绪，旧版保留构造时初始化。
        if (!os4) {
            Class<?> miuiPolicy = findClassIfExists("com.android.systemui.statusbar.phone.MiuiPhoneStatusBarPolicy");
            hookAllConstructors(miuiPolicy, new ConstructorHook());
        }
    }

    private class ConstructorHook implements IMethodHook {
        @Override
        public void after(HookParam param) {
            setupPolicy(param.getThisObject(), null);
        }
    }

    private class AlarmChangedHook implements IMethodHook {
        @Override
        public void after(HookParam param) {
            Object policy = getObjectField(param.getThisObject(), "this$0");
            if (os4) setupPolicy(policy, null);
            lastAlarmState = os4 ? (boolean) param.getArgs()[0] : (boolean) getObjectField(policy, "mHasAlarm");
            putHotReloadRuntimeState(STATE_ALARM_STATE, lastAlarmState);
            updateAlarmVisibility(policy, lastAlarmState);
        }
    }

    private void setupPolicy(Object policy, Context restoredContext) {
        // 监听器绑定到具体的策略实例。同一实例重复分发时不再读取上下文或注册监听。
        if (policy == null || boundPolicy.refersTo(policy)) return;
        Context context = restoredContext != null ? restoredContext : (Context) getObjectField(policy, "mContext");
        if (context == null) return;
        initAlarmTime(policy, context);
        if (os4) refreshSystemAlarm(context);
        registerAlarmObserver(policy, context);
        registerTimeReceiver(policy, context);
        boundPolicy = new WeakReference<>(policy);
        putHotReloadRuntimeState(STATE_POLICY, policy);
        putHotReloadRuntimeState(STATE_CONTEXT, context);
        if (os4) XposedLog.d(TAG, getPackageName(), "已注册限时闹钟监听");
    }

    private void initAlarmTime(Object policy, Context context) {
        com.sevtinge.hyperceiler.libhook.base.BaseHook.setAdditionalInstanceField(
            policy, "mNextAlarmTime", getNextMIUIAlarmTime(context)
        );
    }

    private void registerAlarmObserver(Object policy, Context context) {
        ContentObserver observer = new ContentObserver(new Handler(context.getMainLooper())) {
            @Override
            public void onChange(boolean selfChange) {
                if (selfChange) return;
                com.sevtinge.hyperceiler.libhook.base.BaseHook.setAdditionalInstanceField(
                    policy, "mNextAlarmTime", getNextMIUIAlarmTime(context)
                );
                updateAlarmVisibility(policy, lastAlarmState);
            }
        };
        context.getContentResolver().registerContentObserver(
            Settings.System.getUriFor("next_alarm_clock_formatted"), false, observer
        );
        registerContentObserverHotReloadCleanup(context.getContentResolver(), observer);
    }

    private void registerTimeReceiver(Object policy, Context context) {
        IntentFilter filter = new IntentFilter();
        filter.addAction("android.intent.action.TIME_TICK");
        filter.addAction("android.intent.action.TIME_SET");
        filter.addAction("android.intent.action.TIMEZONE_CHANGED");
        filter.addAction("android.intent.action.LOCALE_CHANGED");
        // 澎湃 OS4 的小米闹钟标记可能为空。普通应用改期或取消时，系统仍会发出这个广播。
        if (os4) filter.addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED);
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context receiverContext, Intent intent) {
                // 每分钟只判断缓存的时间，避免反复跨进程读取闹钟。
                if (os4 && !Intent.ACTION_TIME_TICK.equals(intent.getAction())) {
                    refreshSystemAlarm(context);
                    if (AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED.equals(intent.getAction())) {
                        XposedLog.d(TAG, getPackageName(), "已刷新标准闹钟图标状态");
                    } else {
                        initAlarmTime(policy, context);
                    }
                }
                updateAlarmVisibility(policy, lastAlarmState);
            }
        };
        context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        registerReceiverHotReloadCleanup(context, receiver);
    }

    private void updateAlarmVisibility(Object policy, boolean hasAlarm) {
        try {
            Object iconController = getObjectField(policy, "mIconController");

            // OS4 的 onAlarmChanged 只表示小米时钟的状态，不能用它否决标准闹钟。
            boolean shouldShow = os4 && withinThreshold(systemAlarmTime, System.currentTimeMillis());
            if (!shouldShow && hasAlarm) {
                Context context = (Context) getObjectField(policy, "mContext");
                shouldShow = shouldShowAlarmIcon(getNextAlarmTime(policy, context));
            }
            callMethod(iconController, "setIconVisibility", "alarm_clock", shouldShow);
        } catch (Throwable t) {
            XposedLog.e(TAG, getPackageName(), "updateAlarmVisibility failed", t);
        }
    }

    private void refreshSystemAlarm(Context context) {
        try {
            systemAlarmTime = getNextStockAlarmTime(context);
        } catch (RuntimeException ignored) {
            // 无法获得标准闹钟时继续使用小米时钟，避免沿用已取消的旧时间。
            systemAlarmTime = 0;
        }
    }

    private boolean withinThreshold(long triggerTime, long now) {
        if (triggerTime <= now) return false;
        int hours = PrefsBridge.getInt("system_ui_status_bar_icon_alarm_clock_n", 0);
        return triggerTime - now <= hours * 3_600_000L;
    }

    private long getNextAlarmTime(Object policy, Context context) {
        try {
            return (long) com.sevtinge.hyperceiler.libhook.base.BaseHook.getAdditionalInstanceField(policy, "mNextAlarmTime");
        } catch (Throwable t) {
            long miuiTime = getNextMIUIAlarmTime(context);
            return miuiTime != 0 ? miuiTime : getNextStockAlarmTime(context);
        }
    }

    private boolean shouldShowAlarmIcon(long nextAlarmTime) {
        if (nextAlarmTime == 0) return false;

        long diffMSec = nextAlarmTime - System.currentTimeMillis();
        if (diffMSec < 0) diffMSec += 7 * 24 * 60 * 60 * 1000L;

        float diffHours = (diffMSec - 59 * 1000) / (1000f * 60f * 60f);
        int thresholdHours = PrefsBridge.getInt("system_ui_status_bar_icon_alarm_clock_n", 0);

        return diffHours <= thresholdHours;
    }

    private long getNextMIUIAlarmTime(Context context) {
        String nextAlarm = Settings.System.getString(context.getContentResolver(), "next_alarm_clock_formatted");
        if (TextUtils.isEmpty(nextAlarm)) return 0;

        try {
            return parseMIUIAlarmString(context, nextAlarm);
        } catch (Throwable t) {
            XposedLog.e(TAG, getPackageName(), "Parse MIUI alarm failed", t);
            return 0;
        }
    }

    private long parseMIUIAlarmString(Context context, String alarmStr) throws Exception {
        TimeZone utc = TimeZone.getTimeZone("UTC");
        String pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(),
            DateFormat.is24HourFormat(context) ? "EHm" : "Ehma");

        SimpleDateFormat dateFormat = new SimpleDateFormat(pattern, Locale.getDefault());
        dateFormat.setTimeZone(utc);

        long nextTimePart = Objects.requireNonNull(dateFormat.parse(alarmStr)).getTime();

        Calendar utcCal = Calendar.getInstance(utc);
        utcCal.setFirstDayOfWeek(Calendar.MONDAY);
        utcCal.setTimeInMillis(nextTimePart);

        int targetDay = utcCal.get(Calendar.DAY_OF_WEEK);
        int targetHour = utcCal.get(Calendar.HOUR_OF_DAY);
        int targetMinute = utcCal.get(Calendar.MINUTE);

        Calendar localCal = Calendar.getInstance();
        int dayDiff = targetDay - localCal.get(Calendar.DAY_OF_WEEK);
        if (dayDiff < 0) dayDiff += 7;

        localCal.add(Calendar.DAY_OF_MONTH, dayDiff);
        localCal.set(Calendar.HOUR_OF_DAY, targetHour);
        localCal.set(Calendar.MINUTE, targetMinute);
        localCal.clear(Calendar.SECOND);
        localCal.clear(Calendar.MILLISECOND);

        return localCal.getTimeInMillis();
    }

    private long getNextStockAlarmTime(Context context) {
        AlarmManager alarmMgr = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmMgr == null) return 0;

        AlarmManager.AlarmClockInfo alarmInfo = alarmMgr.getNextAlarmClock();
        return alarmInfo == null ? 0 : alarmInfo.getTriggerTime();
    }
}
