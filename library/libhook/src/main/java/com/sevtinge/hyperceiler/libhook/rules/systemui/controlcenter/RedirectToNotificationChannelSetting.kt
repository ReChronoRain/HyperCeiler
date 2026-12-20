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
package com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter

import android.content.Context
import android.content.Intent
import android.os.UserHandle
import android.provider.Settings
import android.service.notification.StatusBarNotification
import android.widget.ImageView
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreAndroidVersion
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.Dependency
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.findMethodOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.EzXposed.appContext
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getIntField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNullAs

object RedirectToNotificationChannelSetting : BaseHook() {
    // by starVoyager
    private var statusBarNotification: StatusBarNotification? = null
    private var menuContext: Context? = null
    private val clazzMiuiNotificationMenuRow by lazy {
        findClass(
            "com.android.systemui.statusbar.notification.row.MiuiNotificationMenuRow",
            lpparam.classLoader
        )
    }

    override fun init() {
        // hyperos fix by yife
        val clazzModalController = if (!isMoreAndroidVersion(36)) {
            findClassIfExists("com.android.systemui.statusbar.notification.modal.ModalController")
        } else {
            null
        }
        val clazzCommandQueue = findClassIfExists("com.android.systemui.statusbar.CommandQueue")
        clazzMiuiNotificationMenuRow.findMethod { name("createMenuViews") }
            .createHook {
                after { param ->
                    val menuRow = param.thisObject
                    val mSbn = menuRow.getObjectFieldOrNullAs<StatusBarNotification>("mSbn")
                    val mInfoItem = menuRow.getObjectFieldOrNull("mInfoItem")
                    val mIcon = mInfoItem?.getObjectFieldOrNullAs<ImageView>("mIcon")
                    if (mSbn != null && mIcon != null) {
                        mIcon.setOnClickListener {
                            val currentSbn =
                                menuRow.getObjectFieldOrNullAs<StatusBarNotification>("mSbn") ?: mSbn
                            val context = resolveMenuContext(menuRow)
                            runCatching {
                                menuRow.getObjectFieldOrNull("mBlendBlurController")?.let {
                                    callMethod(it, "onShadeActivityTransition")
                                }
                            }
                            startChannelNotificationSettings(context, currentSbn)
                            runCatching {
                                val modalController =
                                    menuRow.getObjectFieldOrNull("mModalController")
                                        ?: clazzModalController?.let { Dependency.getDependencyInner(it) }
                                if (modalController != null) {
                                    callMethod(
                                        modalController, "animExitModal", 50L, true, "MORE", false
                                    )
                                }
                                val commandQueue =
                                    modalController?.getObjectFieldOrNull("commandQueue")
                                        ?: clazzCommandQueue?.let { Dependency.getDependencyInner(it) }
                                if (commandQueue != null) {
                                    callMethod(
                                        commandQueue, "animateCollapsePanels", 0, false
                                    )
                                }
                            }.onFailure {
                                XposedLog.w(TAG, lpparam.packageName, "RedirectToNotificationChannelSetting: ", it)
                            }
                        }
                    }
                }
            }
        clazzMiuiNotificationMenuRow.findMethodOrNull { name("onClickInfoItem") }
            ?.createHook {
                before { param ->
                    menuContext = resolveMenuContext(param.thisObject)
                    statusBarNotification =
                        param.thisObject.getObjectFieldOrNullAs<StatusBarNotification>("mSbn")
                }
                after {
                    statusBarNotification = null
                    menuContext = null
                }
            }

        val notificationSettingsHelper =
            findClassIfExists("com.miui.systemui.notification.NotificationSettingsHelper")
                ?: findClassIfExists("com.android.systemui.statusbar.notification.NotificationSettingsHelper")
        notificationSettingsHelper?.findMethodOrNull { name("startAppNotificationSettings") }?.createHook {
            before { param ->
                statusBarNotification?.let { notification ->
                    val context = (param.args.firstOrNull() as? Context) ?: menuContext ?: appContext
                    startChannelNotificationSettings(context, notification)
                    param.result = null
                }
            }
        }
    }

    private fun resolveMenuContext(menuRow: Any): Context {
        val userContext = runCatching {
            menuRow.getObjectFieldOrNull("mUserTracker")?.let {
                callMethod(it, "getUserContext") as? Context
            }
        }.getOrNull()
        return userContext
            ?: menuRow.getObjectFieldOrNullAs<Context>("mContext")
            ?: appContext
    }

    private fun startChannelNotificationSettings(
        context: Context,
        statusBarNotification: StatusBarNotification
    ) {
        val targetPkg = runCatching {
            callMethod(statusBarNotification, "getTargetPackageName") as? String
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: statusBarNotification.packageName
        val appUid = runCatching {
            statusBarNotification.getIntField("mAppUid")
        }.getOrNull()?.takeIf { it >= 0 } ?: statusBarNotification.uid
        val channelId = runCatching {
            val opPkg = callMethod(statusBarNotification, "getOpPkg") as? String
            if ("com.miui.systemAdSolution" == opPkg) {
                statusBarNotification.notification.extras?.getString("xmsf_msa_channel_id")
            } else {
                null
            }
        }.getOrNull() ?: statusBarNotification.notification.channelId

        val intent = Intent(Intent.ACTION_MAIN).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

            setClassName(
                "com.android.settings",
                "com.android.settings.SubSettings"
            )

            putExtra(
                ":android:show_fragment",
                "com.android.settings.notification.ChannelNotificationSettings"
            )
            putExtra(
                Settings.EXTRA_APP_PACKAGE,
                targetPkg
            )
            putExtra(
                Settings.EXTRA_CHANNEL_ID,
                channelId
            )
            putExtra("app_uid", appUid)
            putExtra(
                Settings.EXTRA_CONVERSATION_ID,
                statusBarNotification.notification.shortcutId
            )
        }
        val startedAsUser = runCatching {
            val userHandleCurrent = getStaticObjectField(UserHandle::class.java, "CURRENT") as? UserHandle
            if (userHandleCurrent != null) {
                callMethod(context, "startActivityAsUser", intent, userHandleCurrent)
                true
            } else {
                false
            }
        }.getOrDefault(false)
        if (!startedAsUser) {
            context.startActivity(intent)
        }
    }
}
