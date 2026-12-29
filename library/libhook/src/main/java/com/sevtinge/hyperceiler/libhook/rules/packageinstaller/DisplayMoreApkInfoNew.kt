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
package com.sevtinge.hyperceiler.libhook.rules.packageinstaller

import android.annotation.SuppressLint
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.res.Configuration
import android.content.res.Resources
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.sevtinge.hyperceiler.libhook.R
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DisplayUtils.dp2px
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool.getModuleRes
import io.github.lingqiqi5211.ezhooktool.core.callMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import org.luckypray.dexkit.query.enums.StringMatchType
import java.io.File
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.text.DecimalFormat

object DisplayMoreApkInfoNew : BaseHook() {
    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        viewExcludeMethod2
        viewExcludeMethod1
        viewMethod
        entryMethod
        viewHolderField
        return true
    }

    // 旧版的版本名字符串在部分新版安装器中已移除。找不到对应方法或字段时，改用基类带视图参数的绑定方法。
    private val viewExcludeMethod2 by lazy<Method?> {
        optionalMember("ViewExcludeMethod2") {
            it.findClass {
                matcher {
                    addUsingString("context.ge…ta.versionName", StringMatchType.Contains)
                }
            }.findMethod {
                matcher {
                    modifiers = Modifier.PRIVATE or Modifier.FINAL
                    returnType = "void"
                    paramCount = 0
                    addUsingNumber(1)
                }
            }.singleOrNull()
        }
    }

    private val viewExcludeMethod1 by lazy<Method?> {
        optionalMember("ViewExcludeMethod1") {
            it.findClass {
                matcher {
                    addUsingString("context.ge…ta.versionName", StringMatchType.Contains)
                }
            }.findMethod {
                matcher {
                    modifiers = Modifier.PRIVATE or Modifier.FINAL
                    returnType = "void"
                    paramCount = 0
                    addUsingString("")
                }
            }.singleOrNull()
        }
    }

    private val viewMethod by lazy<List<Method>> {
        optionalMemberList("ViewMethod") {
            it.findClass {
                matcher {
                    addUsingString("context.ge…ta.versionName", StringMatchType.Contains)
                }
            }.findMethod {
                matcher {
                    modifiers = Modifier.PRIVATE or Modifier.FINAL
                    returnType = "void"
                    paramCount = 0
                }
            }
        }
    }

    private val entryMethod by lazy<Method?> {
        optionalMember("EntryMethod") {
            it.findClass {
                matcher {
                    addUsingString("context.ge…ta.versionName", StringMatchType.Contains)
                }
            }.findMethod {
                matcher {
                    modifiers = Modifier.PUBLIC
                    returnType = "void"
                    paramTypes = listOf($$"com.miui.packageInstaller.ui.listcomponets.AppInfoViewObject$ViewHolder")
                }
            }.singleOrNull()
        }
    }

    private val viewHolderField by lazy<Field?> {
        optionalMember("ViewHolder") { bridge ->
            bridge.findClass {
                matcher {
                    addUsingString("context.ge…ta.versionName", StringMatchType.Contains)
                }
            }.findField {
                matcher {
                    type =
                        $$"com.miui.packageInstaller.ui.listcomponets.AppInfoViewObject$ViewHolder"
                    modifiers = Modifier.PRIVATE
                }
            }.singleOrNull()
        }
    }

    @SuppressLint("SetTextI18n")
    override fun init() {
        val holderField = viewHolderField
        val reallyViewMethod = if (holderField != null) {
            viewMethod.firstOrNull { it != viewExcludeMethod1 && it != viewExcludeMethod2 }
        } else null

        reallyViewMethod?.let { method ->
            entryMethod?.createBeforeHook {
                callMethod(method.name)
            }
        }

        val apkInfoClass = findClassIfExists("com.miui.packageInstaller.model.ApkInfo") ?: return
        val viewClass = findClassIfExists("com.miui.packageInstaller.ui.listcomponets.AppInfoViewObject") ?: return
        val apkInfoFieldName = viewClass.declaredFields.firstOrNull { apkInfoClass.isAssignableFrom(it.type) }?.name
            ?: return

        // 仅在旧版定位失败时再反射查找。多个同签名候选无法判定绑定顺序时保留系统布局。
        val methodToHook = reallyViewMethod ?: run {
            val holderClass = findClassIfExists($$"com.miui.packageInstaller.ui.listcomponets.AppInfoViewObject$ViewHolder")
                ?: return
            findMethodsByExactParameters(viewClass, Void.TYPE, holderClass).singleOrNull() ?: return
        }

        methodToHook.createAfterHook { hookParam ->
            val holderInstance: Any? = if (reallyViewMethod != null && holderField != null) {
                hookParam.thisObject.getObjectField(holderField.name)
            } else {
                // 挂的是基类 AppInfoViewObject 的 (ViewHolder)V 方法（OS3 叫 E、OS4.0.5 叫 D，
                // 两版都是除构造器外唯一该方法），holder 直接取第一个参数；args 可能为空
                // （挂在无参的 view 方法上时），用 getOrNull 避免越界。
                hookParam.args.getOrNull(0)
            }
            if (holderInstance == null) return@createAfterHook

            val mAppSizeTv = runCatching { holderInstance.callMethod("getTvAppVersion") as? TextView }.getOrNull()
                ?: runCatching { holderInstance.callMethod("getAppSize") as? TextView }.getOrNull()
                ?: return@createAfterHook

            val mContext = mAppSizeTv.context
            val isDarkMode =
                mContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

            val apkInfo = hookParam.thisObject.getObjectField(apkInfoFieldName) ?: return@createAfterHook
            val mAppInfo = runCatching {
                apkInfo.callMethod("getInstalledPackageInfo") as? ApplicationInfo
            }.getOrNull()
            val mPkgInfo = apkInfo.callMethod("getPackageInfo") as? PackageInfo ?: return@createAfterHook

            val modRes = getModuleRes(mContext) as Resources

            val layout = mAppSizeTv.parent as? LinearLayout ?: return@createAfterHook
            val mContainerView = (BaseHook.getAdditionalInstanceField(holderInstance, ORIGINAL_CONTAINER) as? ViewGroup)
                ?: (layout.parent as? ViewGroup)?.also {
                    BaseHook.setAdditionalInstanceField(holderInstance, ORIGINAL_CONTAINER, it)
                } ?: return@createAfterHook

            val mRoundImageView = runCatching { holderInstance.callMethod("getIvAppIcon") as? ImageView }.getOrNull()
                ?: (mContainerView.getChildAt(0) as? ImageView)
            val mAppNameView = runCatching { holderInstance.callMethod("getTvAppName") as? TextView }.getOrNull()
                ?: (mContainerView.getChildAt(1) as? TextView)
            if (mAppNameView == null) return@createAfterHook

            val root = LinearLayout(mContext).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.MATCH_PARENT
                )
            }

            val infoCard = LinearLayout(mContext).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp2px(18f), dp2px(15f), dp2px(18f), dp2px(15f))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.MATCH_PARENT
                ).also { it.setMargins(0, dp2px(13f), 0, 0) }
                background = modRes.getDrawable(
                    if (isDarkMode) R.drawable.ic_packageinstaller_background_dark else R.drawable.ic_packageinstaller_background_light,
                    mContext.theme
                )
            }

            val mAppPackageNameView = TextView(mContext).apply { gravity = Gravity.CENTER }
            fun detailView() = TextView(mContext).apply {
                setTextAppearance(this, mAppSizeTv)
                gravity = Gravity.START
            }
            val mAppVersionNameView = detailView()
            val mAppVersionCodeView = detailView()
            val mAppSdkView = detailView()
            val mAppSizeView = detailView()

            val mPackageName = mPkgInfo.packageName ?: mPkgInfo.applicationInfo?.packageName
            val fileSize = runCatching { apkInfo.callMethod("getFileSize") as? Number }.getOrNull()
            val mNewAppSize = format(fileSize?.toLong() ?: -1L)

            val (mAppVersionName, mAppVersionCode, mAppSdk, mOldAppSize) = if (mAppInfo != null) {
                val name = (apkInfo.callMethod("getInstalledVersionName") as String) + " ➟ " + mPkgInfo.versionName
                val code = apkInfo.callMethod("getInstalledVersionCode").toString() + " ➟ " + mPkgInfo.longVersionCode
                val sdk = mAppInfo.minSdkVersion.toString() + "-" + mAppInfo.targetSdkVersion + " ➟ " +
                    (mPkgInfo.applicationInfo?.minSdkVersion ?: "") + "-" + (mPkgInfo.applicationInfo?.targetSdkVersion ?: "")
                val oldSize = format(mAppInfo.sourceDir?.let { File(it).length() } ?: -1L) + " ➟ "
                Quad(name, code, sdk, oldSize)
            } else {
                val name = mPkgInfo.versionName.toString()
                val code = mPkgInfo.longVersionCode.toString()
                val sdk = (mPkgInfo.applicationInfo?.minSdkVersion.toString() + "-" + mPkgInfo.applicationInfo?.targetSdkVersion)
                Quad(name, code, sdk, "")
            }

            mAppVersionNameView.text = modRes.getString(R.string.various_install_app_info_version_name) + ": " + mAppVersionName
            mAppVersionCodeView.text = modRes.getString(R.string.various_install_app_info_version_code) + ": " + mAppVersionCode
            mAppSdkView.text = modRes.getString(R.string.various_install_app_info_sdk) + ": " + mAppSdk
            mAppSizeView.text = modRes.getString(R.string.various_install_app_size) + ": " + mOldAppSize + mNewAppSize
            mAppPackageNameView.text = mPackageName

            infoCard.addView(mAppVersionNameView, 0)
            infoCard.addView(mAppVersionCodeView, 1)
            infoCard.addView(mAppSdkView, 2)
            infoCard.addView(mAppSizeView, 3)

            // 先准备好详情再移动原视图，复用同一个容器。缺少图标时从首位追加名称，避免下标越界。
            mRoundImageView?.let { (it.parent as? ViewGroup)?.removeView(it) }
            (mAppNameView.parent as? ViewGroup)?.removeView(mAppNameView)
            (layout.parent as? ViewGroup)?.removeView(layout)
            mContainerView.removeAllViews()
            mAppNameView.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            ).also { it.setMargins(0, dp2px(10f), 0, 0) }
            mAppNameView.gravity = Gravity.CENTER

            mRoundImageView?.let { root.addView(it) }
            root.addView(mAppNameView)
            root.addView(mAppPackageNameView)
            root.addView(infoCard)
            layout.visibility = View.GONE
            root.addView(layout)

            mContainerView.addView(root)
        }
    }
}

private const val ORIGINAL_CONTAINER = "hyperceiler.packageinstaller.original_container"

private fun setTextAppearance(textView: TextView, textView2: TextView) {
    textView.textSize = 17f
    textView.setTextColor(textView2.textColors)
    textView.ellipsize = TextUtils.TruncateAt.MARQUEE
    textView.isHorizontalFadingEdgeEnabled = true
    textView.setSingleLine()
    textView.marqueeRepeatLimit = -1
    textView.isSelected = true
    textView.setHorizontallyScrolling(true)
}

// 新旧安装包均以完整字节数计算，单位统一按十进制换算。负数表示安装器未提供大小。
private fun format(bytes: Long): String {
    if (bytes < 0) return "—"
    val decimal = DecimalFormat("0.00")
    return when {
        bytes >= 1_000_000_000L -> decimal.format(bytes / 1_000_000_000.0) + "GB"
        bytes >= 1_000_000L -> decimal.format(bytes / 1_000_000.0) + "MB"
        else -> decimal.format(bytes / 1_000.0) + "KB"
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
