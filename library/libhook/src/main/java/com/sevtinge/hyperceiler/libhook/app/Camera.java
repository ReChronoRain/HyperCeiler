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
package com.sevtinge.hyperceiler.libhook.app;

import com.hchen.database.HookBase;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.BuildConfig;
import com.sevtinge.hyperceiler.libhook.base.BaseLoad;
import com.sevtinge.hyperceiler.libhook.rules.camera.BlackLeica;
import com.sevtinge.hyperceiler.libhook.rules.camera.CameraAccentTrace;
import com.sevtinge.hyperceiler.libhook.rules.camera.CloudWatermark;
import com.sevtinge.hyperceiler.libhook.rules.camera.CustomCameraColor;
import com.sevtinge.hyperceiler.libhook.rules.camera.CustomWatermark;
import com.sevtinge.hyperceiler.libhook.rules.camera.EnableLabOptions;
import com.sevtinge.hyperceiler.libhook.rules.camera.MaxScreenBrightness;
import com.sevtinge.hyperceiler.libhook.rules.camera.Unlock4k60;
import com.sevtinge.hyperceiler.libhook.rules.camera.UnlockLeica;
import com.sevtinge.hyperceiler.libhook.rules.camera.UnlockSuperHighQuality;
import com.sevtinge.hyperceiler.libhook.rules.camera.UnlockTrackEyes;

@HookBase(targetPackage = "com.android.camera")
public class Camera extends BaseLoad {


    @Override
    public void onPackageLoaded() {
        if (BuildConfig.DEBUG) CameraAccentTrace.install();

        // 新相机在构建设置标签前缓存实验室开关，旧版仍由 DexKit 解析。
        initHook(new EnableLabOptions(), PrefsBridge.getBoolean("camera_settings_lab_options"));

        // 非 DexKit 规则
        initHook(new UnlockTrackEyes(), PrefsBridge.getBoolean("camera_settings_track_eyes"));

        // DexKit 规则（集中入队，统一并行解析）
        initHook(new CustomWatermark(), PrefsBridge.getBoolean("camera_custom_watermark"));
        initHook(new BlackLeica(), PrefsBridge.getBoolean("camera_black_leica"));
        initHook(new MaxScreenBrightness(), PrefsBridge.getBoolean("camera_max_brightness"));
        initHook(new CustomCameraColor(), PrefsBridge.getBoolean("camera_custom_theme_color"));
        initHook(UnlockSuperHighQuality.INSTANCE, PrefsBridge.getBoolean("camera_super_high_quality"));
        initHook(Unlock4k60.INSTANCE, PrefsBridge.getBoolean("camera_unlock_4k60"));
        initHook(UnlockLeica.INSTANCE, PrefsBridge.getBoolean("camera_unlock_leica"));
        initHook(CloudWatermark.INSTANCE, PrefsBridge.getBoolean("camera_cloud_watermark"));
    }
}
