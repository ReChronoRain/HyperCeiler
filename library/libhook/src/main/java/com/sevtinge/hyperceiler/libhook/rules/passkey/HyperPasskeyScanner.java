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

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Method;

/**
 * Source:
 * https://github.com/Howard20181/HyperPasskey
 * (PasskeyHook.java: hookMiFiDoBean)
 *
 * <p>Scanner part of HyperPasskey.
 */
public class HyperPasskeyScanner extends BaseHook {
    @Override
    public void init() {
        try {
            Class<?> miFiDoBean = getClassLoader().loadClass(
                "com.xiaomi.scanner.module.code.utils.bean.MiFiDoBean");
            Method getAppPackageName = miFiDoBean.getDeclaredMethod("getAppPackageName");
            chain(getAppPackageName, chain -> "");
        } catch (ReflectiveOperationException e) {
            XposedLog.e(TAG, getPackageName(), "hook MiFiDoBean failed", e);
        }
    }
}
