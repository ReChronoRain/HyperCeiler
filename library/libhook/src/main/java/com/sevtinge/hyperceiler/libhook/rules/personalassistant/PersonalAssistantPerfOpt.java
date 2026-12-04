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

package com.sevtinge.hyperceiler.libhook.rules.personalassistant;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IReplaceHook;

/**
 * Mitigates first-entry jank and continuous main-thread CPU overhead when
 * com.miui.personalassistant runs in LSPosed scope:
 * 1. Prevents MAML string-to-double expressions from throwing NumberFormatException
 *    hundreds of times per second (which triggers LSPosed stack-trace sanitization).
 * 2. Defers UmeTrip CodeSentry APK unzip/scan off the initial minus-screen swipe animation.
 * 3. Defers the first background ServiceCardDataFetchTask APK-asset scan past the
 *    initial swipe-in animation and runs it at background thread priority to avoid GC contention.
 */
public class PersonalAssistantPerfOpt extends BaseHook {
    private static final long UME_SENTRY_DEFER_MS = 2500L;
    private static final long FIRST_SERVICE_CARD_DEFER_MS = 700L;
    private static final Object[] EMPTY_ARGS = new Object[0];

    private final AtomicBoolean mSentryScheduled = new AtomicBoolean(false);
    private volatile boolean mSentryDispatched = false;
    private final AtomicBoolean mFirstServiceCardDeferred = new AtomicBoolean(false);
    private final ThreadLocal<Integer> mSavedThreadPriority = new ThreadLocal<>();

    @Override
    public void init() {
        hookMamlStringExpression("com.miui.maml.data.Expression$StringExpression", true);
        hookMamlStringExpression("com.miui.maml.data.Expression$StringVariableExpression", false);
        hookMamlStringExpression("com.miui.maml.data.Expression$StringArrayVariableExpression", false);
        deferUmeTripCodeSentry();
        throttleInitialServiceCardFetch();
    }

    private void hookMamlStringExpression(String className, boolean directField) {
        Class<?> cls = findClassIfExists(className);
        if (cls == null) {
            return;
        }
        try {
            if (directField) {
                final Field valueField = cls.getDeclaredField("mValue");
                valueField.setAccessible(true);
                findAndHookMethodReplace(cls, "evaluate", new IReplaceHook() {
                    @Override
                    public Object replace(HookParam param) {
                        try {
                            String value = (String) valueField.get(param.getThisObject());
                            return parseDoubleFastOrZero(value);
                        } catch (Throwable ignored) {
                            return 0.0d;
                        }
                    }
                });
            } else {
                final Method evaluateStrMethod = cls.getDeclaredMethod("evaluateStr");
                evaluateStrMethod.setAccessible(true);
                findAndHookMethodReplace(cls, "evaluate", new IReplaceHook() {
                    @Override
                    public Object replace(HookParam param) {
                        try {
                            String value = (String) evaluateStrMethod.invoke(param.getThisObject(), EMPTY_ARGS);
                            return parseDoubleFastOrZero(value);
                        } catch (Throwable ignored) {
                            return 0.0d;
                        }
                    }
                });
            }
        } catch (Throwable ignored) {
        }
    }

    private void deferUmeTripCodeSentry() {
        Class<?> umeJniCls = findClassIfExists("com.umetrip.android.sdk.net.UmeJni");
        if (umeJniCls == null) {
            return;
        }
        Method initSentryMethod;
        try {
            initSentryMethod = umeJniCls.getDeclaredMethod("initSentry", Context.class, String.class);
            initSentryMethod.setAccessible(true);
        } catch (NoSuchMethodException ignored) {
            return;
        }

        final Method targetMethod = initSentryMethod;
        hookMethod(targetMethod, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                if (mSentryDispatched) {
                    return;
                }
                param.setResult(null);
                if (!mSentryScheduled.compareAndSet(false, true)) {
                    return;
                }
                final Object thiz = param.getThisObject();
                Object[] args = param.getArgs();
                final Object ctxArg = (args != null && args.length > 0 && args[0] instanceof Context ctx && ctx.getApplicationContext() != null)
                        ? ctx.getApplicationContext()
                        : (args != null && args.length > 0 ? args[0] : null);
                final Object strArg = (args != null && args.length > 1) ? args[1] : null;

                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    mSentryDispatched = true;
                    try {
                        targetMethod.invoke(thiz, ctxArg, strArg);
                    } catch (Throwable ignored) {
                    }
                }, UME_SENTRY_DEFER_MS);
            }
        });
    }

    private void throttleInitialServiceCardFetch() {
        Class<?> taskCls = findClassIfExists("com.miui.personalassistant.service.servicedelivery.repository.ServiceCardDataFetchTask");
        if (taskCls == null) {
            return;
        }
        Method getServiceCardMethod;
        try {
            getServiceCardMethod = taskCls.getDeclaredMethod("getServiceCard", String.class, String.class);
        } catch (NoSuchMethodException ignored) {
            return;
        }

        hookMethod(getServiceCardMethod, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    return;
                }
                try {
                    int tid = Process.myTid();
                    mSavedThreadPriority.set(Process.getThreadPriority(tid));
                    Process.setThreadPriority(tid, Process.THREAD_PRIORITY_BACKGROUND);
                } catch (Throwable ignored) {
                }
                if (mFirstServiceCardDeferred.compareAndSet(false, true)) {
                    SystemClock.sleep(FIRST_SERVICE_CARD_DEFER_MS);
                }
            }

            @Override
            public void after(HookParam param) {
                Integer saved = mSavedThreadPriority.get();
                if (saved != null) {
                    mSavedThreadPriority.remove();
                    try {
                        Process.setThreadPriority(Process.myTid(), saved);
                    } catch (Throwable ignored) {
                    }
                }
            }
        });
    }

    /**
     * Semantically identical to MAML's try { Double.parseDouble(s) } catch (NumberFormatException) { 0.0 },
     * while rejecting non-numeric strings without allocating/throwing NumberFormatException.
     */
    private static double parseDoubleFastOrZero(String s) {
        if (s == null) return 0.0d;
        int len = s.length();
        int start = 0;
        while (start < len && s.charAt(start) <= ' ') {
            start++;
        }
        int end = len;
        while (end > start && s.charAt(end - 1) <= ' ') {
            end--;
        }
        if (start >= end) return 0.0d;

        int i = start;
        char first = s.charAt(i);
        if (first == '+' || first == '-') {
            i++;
            if (i >= end) return 0.0d;
            first = s.charAt(i);
        }

        if (first == 'N' || first == 'I') {
            int rem = end - i;
            if ((rem == 3 && s.regionMatches(i, "NaN", 0, 3))
                    || (rem == 8 && s.regionMatches(i, "Infinity", 0, 8))) {
                try {
                    return Double.parseDouble(s);
                } catch (NumberFormatException ignored) {
                    return 0.0d;
                }
            }
            return 0.0d;
        }

        if (first == '0' && i + 1 < end && (s.charAt(i + 1) == 'x' || s.charAt(i + 1) == 'X')) {
            try {
                return Double.parseDouble(s);
            } catch (NumberFormatException ignored) {
                return 0.0d;
            }
        }

        boolean hasDigits = false;
        boolean seenDot = false;
        boolean seenExp = false;
        boolean expHasDigits = false;
        int lastIdx = end - 1;
        char lastChar = s.charAt(lastIdx);
        if (lastChar == 'f' || lastChar == 'F' || lastChar == 'd' || lastChar == 'D') {
            end = lastIdx;
            if (i >= end) return 0.0d;
        }

        for (int p = i; p < end; p++) {
            char c = s.charAt(p);
            if (c >= '0' && c <= '9') {
                if (seenExp) {
                    expHasDigits = true;
                } else {
                    hasDigits = true;
                }
            } else if (c == '.') {
                if (seenDot || seenExp) return 0.0d;
                seenDot = true;
            } else if (c == 'e' || c == 'E') {
                if (seenExp || !hasDigits) return 0.0d;
                seenExp = true;
                if (p + 1 < end) {
                    char next = s.charAt(p + 1);
                    if (next == '+' || next == '-') {
                        p++;
                    }
                }
            } else {
                return 0.0d;
            }
        }

        if (!hasDigits || (seenExp && !expHasDigits)) {
            return 0.0d;
        }
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException ignored) {
            return 0.0d;
        }
    }
}