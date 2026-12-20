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
package com.sevtinge.hyperceiler.libhook.rules.securitycenter.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.verify.domain.DomainVerificationManager
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.net.toUri
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.R
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.getIdByName
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import java.lang.reflect.Method


@SuppressLint("DiscouragedApi")
// from https://github.com/chsbuffer/MIUIQOL
class OpenByDefaultSetting : BaseHook() {
    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        appDetailsViewClass
        onLoadDataFinishMethod
        return true
    }

    private fun getOpenDefaultState(context: Context, pkgName: String): String {
        val hostContext = context.applicationContext ?: context
        val domainVerificationManager =
            hostContext.getSystemService(DomainVerificationManager::class.java)
        val isLinkHandlingAllowed = runCatching {
            domainVerificationManager?.getDomainVerificationUserState(pkgName)?.isLinkHandlingAllowed
        }.getOrNull() ?: false
        val subTextId =
            if (isLinkHandlingAllowed) R.string.app_link_open_always else R.string.app_link_open_never
        return AppsTool.getModuleRes(hostContext).getString(subTextId)
    }

    private fun getOpenDefaultTitle(context: Context): String {
        val hostContext = context.applicationContext ?: context
        return AppsTool.getModuleRes(hostContext).getString(R.string.open_by_default)
    }

    private val appDetailsViewClass by lazy<Class<*>>(LazyThreadSafetyMode.NONE) {
        // getClassData 很便宜，不需要前置
        requiredMember("appDetailsViewClass") { bridge ->
            bridge.getClassData("com.miui.appmanager.fragment.ApplicationsDetailsFragment") ?:
            bridge.getClassData("com.miui.appmanager.ApplicationsDetailsActivity")
                ?: throw IllegalStateException("OpenByDefaultSetting: appDetailsView class not found")
        }
    }

    /** LiveData 读取后更新 View 的方法 */
    private val onLoadDataFinishMethod by lazy<Method>(LazyThreadSafetyMode.NONE) {
        //
        //  public void a(a.j.b.c<Boolean> cVar, Boolean bool) {                      // <- a
        //      ……
        //      if (this.k0) {
        //          appDetailTextBannerView = this.p;
        //          i2 = R.string.app_manager_default_open_summary;
        //      } else {
        //          appDetailTextBannerView = this.p;
        //          i2 = R.string.app_manager_default_close_summary;
        //      }
        requiredMember("onLoadDataFinished") { bridge ->
            val appDetailsViewData = bridge.getClassData(appDetailsViewClass)
                ?: throw IllegalStateException("OpenByDefaultSetting: appDetailsView classData not found")
            appDetailsViewData.findMethod {
                matcher {
                    addEqString("enter_way")
                    returnType = "void"
                    paramCount = 2
                }
                findFirst = true
            }.single()
        }
    }

    companion object {
        private const val EXTRA_PACKAGE_NAME = "package_name"

        @JvmStatic
        private fun openDefaultOnClick(activity: Activity): Boolean {
            val pkgName = activity.intent?.getStringExtra(EXTRA_PACKAGE_NAME)
                ?.takeIf { it.isNotEmpty() }
                ?: return false
            XposedLog.d("OpenByDefaultSetting open default: $pkgName")
            val intent = Intent().apply {
                action = Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS
                addCategory(Intent.CATEGORY_DEFAULT)
                data = "package:${pkgName}".toUri()
                addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY)
                addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
            }
            activity.startActivity(intent)
            return true
        }
    }

    /*private val idAmDetailDefault by lazy {
        appContext.resources.getIdentifier("am_detail_default", "id", lpparam.packageName)
    }
    private val idAmDetailDefaultTitle by lazy {
        appContext.resources.getIdentifier("am_detail_default_title", "id", lpparam.packageName)
    }
    private val drawableAmCardBgSelector by lazy {
        appContext.resources.getIdentifier("am_card_bg_selector", "drawable", lpparam.packageName)
    }
    private val dimenAmDetailsItemHeight by lazy {
        appContext.resources.getIdentifier("am_details_item_height", "dimen", lpparam.packageName)
    }
    private val dimenAmMainPageMarginSe by lazy {
        appContext.resources.getIdentifier("am_main_page_margin_se", "dimen", lpparam.packageName)
    }*/

    override fun init() {
        val appDetailsView = appDetailsViewClass

        if (Activity::class.java.isAssignableFrom(appDetailsView)) {
            // v1, v2
            hookMethod(onLoadDataFinishMethod, object : IMethodHook {
                override fun after(param: HookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    handleActivityOnLoadDataFinish(activity)
                }
            })
        } else {
            // v3
            hookMethod(onLoadDataFinishMethod, object : IMethodHook {
                override fun after(param: HookParam) {
                    val fragment = param.thisObject ?: return
                    handleFragmentOnLoadDataFinish(fragment)
                }
            })

            // injectClassLoader()
            findAndHookMethod(appDetailsView,
                "onPreferenceClick",
                "androidx.preference.Preference",
                object : IMethodHook {
                    override fun before(param: HookParam) {
                        val pref = param.args[0] ?: return
                        if (callMethod(pref, "getKey") == "app_default_pref") {
                            val fragment = param.thisObject ?: return
                            val activity = callMethod(fragment, "getActivity") as? Activity ?: return
                            if (openDefaultOnClick(activity)) {
                                param.result = true
                            }
                        }
                    }
                })
        }
    }

    // v1, v2
    fun handleActivityOnLoadDataFinish(activity: Activity) {
        val pkgName = activity.intent?.getStringExtra(EXTRA_PACKAGE_NAME)
            ?.takeIf { it.isNotEmpty() }
            ?: return
        var openDefaultView: View? = null
        val default_id =
            activity.getIdByName("am_detail_default", "id", activity.packageName)
        if (default_id != 0) {
            openDefaultView = activity.findViewById(default_id)
        }
        // v2
        openDefaultView = openDefaultView ?: createOpenDefaultView(activity) ?: return
        openDefaultView.setOnClickListener { openDefaultOnClick(activity) }

        // 加载完毕数据后，修改“清除默认操作”按钮标题和描述为“默认打开”
        setOpenDefaultViewText(activity, openDefaultView, pkgName)
    }

    // v2
    private fun createOpenDefaultView(activity: Activity): View? {
        val appmanagerTextBannerViewClass =
            findClassIfExists("com.miui.appmanager.widget.AppDetailTextBannerView", classLoader)
                ?: return null

        val anotherTextBannerId =
            activity.getIdByName("am_global_perm", "id", activity.packageName)
        if (anotherTextBannerId == 0) return null
        val anotherTextBanner = activity.findViewById<LinearLayout>(anotherTextBannerId) ?: return null

        val attributeSet = null
        val defaultView =
            newInstance(appmanagerTextBannerViewClass, activity, attributeSet) as? LinearLayout
                ?: return null
        copyLinearLayoutStyle(defaultView, anotherTextBanner)

        val insertAfterViewId =
            activity.getIdByName("am_full_screen", "id", activity.packageName)
        if (insertAfterViewId == 0) return null
        val insertAfterView = activity.findViewById<View>(insertAfterViewId) ?: return null
        val viewGroup = insertAfterView.parent as? ViewGroup ?: return null
        viewGroup.addView(defaultView, viewGroup.indexOfChild(insertAfterView) + 1)

        return defaultView
    }

    // v2
    private fun copyLinearLayoutStyle(thiz: LinearLayout, that: LinearLayout) {
        thiz.layoutParams = that.layoutParams
        thiz.minimumHeight = that.minimumHeight
        thiz.background = that.background

        thiz.setPadding(
            that.paddingLeft, that.paddingTop, that.paddingRight, that.paddingBottom
        )
        thiz.gravity = that.gravity
        thiz.orientation = that.orientation
    }

    // v1, v2
    private fun setOpenDefaultViewText(context: Context, cleanDefaultView: View, pkgName: String) {
        // set title
        // 因为 AppDetailTextBannerView 没有 setTitle 方法，
        // 所以先将分别作为 Title 和 Summary 的两个 TextView 的文本都设为 "Open by default"
        // 之后再调用 setSummary 设置 Summary 的 TextView
        val title = getOpenDefaultTitle(context)
        cleanDefaultView::class.java.declaredFields.forEach {
            val textView = getObjectField(cleanDefaultView, it.name)
            if (textView !is TextView) return@forEach

            callMethod(
                textView, "setText", arrayOf(CharSequence::class.java), title
            )
        }

        // set summary
        callMethod(
            cleanDefaultView, "setSummary", getOpenDefaultState(context, pkgName)
        )
    }

    // v3
    fun handleFragmentOnLoadDataFinish(prefFrag: Any) {
        val activity = callMethod(prefFrag, "getActivity") as? Activity ?: return
        val pkgName = activity.intent?.getStringExtra(EXTRA_PACKAGE_NAME)
            ?.takeIf { it.isNotEmpty() }
            ?: return
        val pref = callMethod(prefFrag, "findPreference", "app_default_pref") ?: return
        callMethod(pref, "setTitle", getOpenDefaultTitle(activity))
        callMethod(pref, "setSummary", getOpenDefaultState(activity, pkgName))
    }

    // v3, 为了模块加载宿主 androidx 和 miuix
    @SuppressLint("DiscouragedPrivateApi")
    fun injectClassLoader() {
        val self = this::class.java.classLoader!!
        val loader = self.parent
        val host = classLoader
        val sBootClassLoader: ClassLoader = Context::class.java.classLoader!!

        val fParent = ClassLoader::class.java.getDeclaredField("parent")
        fParent.isAccessible = true
        fParent.set(self, object : ClassLoader(sBootClassLoader) {

            override fun findClass(name: String?): Class<*> {
                XposedLog.d(TAG, lpparam.packageName, "OpenByDefaultSetting findClass $name")
                try {
                    return sBootClassLoader.loadClass(name)
                } catch (_: ClassNotFoundException) {
                }

                try {
                    return loader.loadClass(name)
                } catch (_: ClassNotFoundException) {
                }
                try {
                    return host.loadClass(name)
                } catch (_: ClassNotFoundException) {
                }

                throw ClassNotFoundException(name)
            }
        })
    }
}
