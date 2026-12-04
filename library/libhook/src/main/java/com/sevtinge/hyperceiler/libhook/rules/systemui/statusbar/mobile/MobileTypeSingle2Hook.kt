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

package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.mobile

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telephony.SubscriptionManager
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.RequiresPermission
import androidx.core.view.isVisible
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.mobile.support.MobileTypeRenderStateStore
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.mobile.support.MobileTypeViewRenderer
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.mobile.support.MobileTypeVisibilityResolver
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreAndroidVersion
import com.sevtinge.hyperceiler.libhook.utils.api.DisplayUtils.dp2px
import com.sevtinge.hyperceiler.libhook.utils.hookapi.StateFlowHelper.getStateFlowValue
import com.sevtinge.hyperceiler.libhook.utils.hookapi.StateFlowHelper.newReadonlyStateFlow
import com.sevtinge.hyperceiler.libhook.utils.hookapi.StateFlowHelper.setStateFlowValue
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.DataSimFlowProxy
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.KotlinJob
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MiuiStub
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MobileClass.mOperatorConfig
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MobileClass.miuiCellularIconVM
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MobileClass.miuiMobileIconBinder
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MobileClass.mobileUiAdapter
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MobileClass.modernStatusBarMobileView
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MobilePrefs.bold
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MobilePrefs.fontSize
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MobilePrefs.fontWeight
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MobilePrefs.gaRightMargin
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MobilePrefs.subscriptDrop
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MobilePrefs.subscriptSize
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MobilePrefs.getLocation
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MobilePrefs.hideIndicator
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MobilePrefs.isEnableDouble
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MobilePrefs.leftMargin
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MobilePrefs.mobileNetworkType
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MobilePrefs.rightMargin
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MobilePrefs.showMobileType
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MobilePrefs.verticalOffset
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MobileViewHelper
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.findViewByIdName
import io.github.lingqiqi5211.ezhooktool.core.callMethodAs
import io.github.lingqiqi5211.ezhooktool.core.callMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.callStaticMethod
import io.github.lingqiqi5211.ezhooktool.core.findAllMethods
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.java.Constructors
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.EzXposed
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createInterceptHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getAdditionalInstanceFieldAs
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getBooleanField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getIntField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldAs
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setAdditionalInstanceField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setObjectField
import java.util.concurrent.ConcurrentHashMap
import java.util.function.Consumer

object MobileTypeSingle2Hook : BaseHook() {
    private const val LAST_BOUND_VIEW_MODEL_KEY = "mobile_type_single2_last_bound_vm"
    private const val MODE4_FLOW_KEY = "MobileTypeSingle2Hook.mode4Visible"
    private val useOs4Mode4Flow get() = Build.VERSION.SDK_INT == 37 &&
        mobileNetworkType == 4 && !showMobileType && !isEnableDouble
    private const val DATA_SIM_CONTEXT_KEY = "MobileTypeSingle2Hook.dataSimContext"
    private const val CELL_PROVIDER_METHOD = "getCellProvider"
    private const val ACTIVITY_VISIBLE_FIELD = "inOutVisible"
    private const val ACTIVITY_RESOURCE_FIELD = "inOutResId"
    private val showNameFlowProxy = DataSimFlowProxy("")
    private val inOutVisibleProxy = DataSimFlowProxy(false, keepProxyIdentity = true)
    private val inOutResIdProxy = DataSimFlowProxy(0, keepProxyIdentity = true)
    private val mobileTypeSingleVisibleProxy = DataSimFlowProxy(false)
    private val mobileTypeVisibleProxy = DataSimFlowProxy(false)

    @Volatile
    private var broadcastRegistered = false

    @Volatile
    private var dataChangedCollectorSource: Any? = null

    @Volatile
    private var dataChangedCollectorJob: KotlinJob? = null

    @Volatile
    private var defaultConnectionsCollectorSource: Any? = null

    @Volatile
    private var defaultConnectionsCollectorJob: KotlinJob? = null

    @Volatile
    private var isWifiDefaultConnection: Boolean? = null

    private val boundViews = ConcurrentHashMap<Int, MutableSet<ViewGroup>>()
    private val renderStateStore = MobileTypeRenderStateStore()
    private val visibilityResolver = MobileTypeVisibilityResolver(
        showMobileType = showMobileType,
        mobileNetworkType = mobileNetworkType,
        isEnableDouble = isEnableDouble,
        isSingleSimMode = MobileViewHelper::isSingleSimMode
    )
    private val viewRenderer = MobileTypeViewRenderer(
        showMobileType = showMobileType,
        hideIndicator = hideIndicator,
        mobileNetworkType = mobileNetworkType,
        visibilityResolver = visibilityResolver,
        subscriptSizeRatio = resolveSubscriptSizeRatio(),
        subscriptDropDp = resolveSubscriptDropDp(),
        baseRightMarginDp = rightMargin * 0.5f,
        gaRightMarginOffsetDp = resolveGaRightMarginOffsetDp(),
        updateMobileTypeDrawable = ::updateMobileTypeDrawable
    )

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    @SuppressLint("MissingPermission")
    private val refreshBoundViewsRunnable = Runnable { refreshBoundViewsNow() }

    override fun init() {
        BaseHook.registerHandlerHotReloadCleanup(mainHandler)
        if (isEnableDouble) {
            getHotReloadRuntimeState(DATA_SIM_CONTEXT_KEY, Context::class.java)
                ?.let(::registerDataSimBroadcast)
        }
        hookMobileViewAndVM()
    }

    @SuppressLint("MissingPermission")
    private fun hookMobileViewAndVM() {
        if (showMobileType || mobileNetworkType == 3) {
            if (isMoreAndroidVersion(36)) {
                loadClass("com.miui.systemui.statusbar.views.MobileTypeDrawable")
            } else {
                loadClass("com.android.systemui.statusbar.views.MobileTypeDrawable")
            }.findMethod { name("measure") }.createHook {
                returnConstant(null)
            }
        }

        if (isMoreAndroidVersion(37)) {
            // Exact SystemUI 17.03.260226.r:
            // MobileIconsViewModel.createViewModel(I) returns a Triple whose
            // THIRD member is MiuiMobileIconVMImpl. Capture both subscriptions
            // at creation, regardless of whether their views are displayed.
            if (isEnableDouble && !hideIndicator) {
                loadClass("com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.MobileIconsViewModel")
                    .findMethod { name("createViewModel") }
                    .createAfterHook { param ->
                        val outerVm = runCatching {
                            param.result?.callMethodOrNull("getThird")
                        }.getOrNull()
                        runCatching { prepareOs4ActivityBeforeBind(outerVm) }
                            .onFailure {
                                XposedLog.w(TAG, lpparam.packageName, "Activity factory preparation failed: ${it.message}")
                            }
                    }
            }
            // Keep the existing pre-bind fallback for previously-created VMs.
            // Prepare only fields the native binder must see on its first collection.
            miuiMobileIconBinder.findMethod { name("bind") }
                .createInterceptHook { chain ->
                    if (isEnableDouble && !hideIndicator) {
                        runCatching { prepareOs4ActivityBeforeBind(chain.args.getOrNull(2)) }
                            .onFailure { XposedLog.w(TAG, lpparam.packageName, "Activity pre-bind failed: ${it.message}") }
                    }
                    if (useOs4Mode4Flow) {
                        runCatching { prepareMode4BeforeBind(chain.args.getOrNull(2)) }
                            .onFailure { XposedLog.w(TAG, lpparam.packageName, "Mode 4 pre-bind failed: ${it.message}") }
                    }
                    val result = chain.proceed() // Native bind must run exactly once.
                    runCatching { applyOs4ViewModelAfterBind(chain.args.getOrNull(2)) }
                        .onFailure { XposedLog.w(TAG, lpparam.packageName, "OS4 post-bind failed: ${it.message}") }
                    result
                }
        } else {
            Constructors.find(miuiCellularIconVM).first().createAfterHook { param ->
                val viewModel = param.thisObject
                val interactor = param.args[1]
                val miuiInteractor = param.args[2]

                viewModel.setAdditionalInstanceField("interactor", interactor)
                viewModel.setObjectField(
                    "wifiAvailable",
                    miuiInteractor?.getObjectField("wifiAvailable")
                )

                val subId = runCatching {
                    miuiInteractor?.getObjectFieldAs<Int>("subId")
                }.getOrNull() ?: runCatching {
                    interactor?.getObjectFieldAs<Int>("subId")
                }.getOrNull() ?: runCatching {
                    viewModel.getObjectFieldAs<Int>("subId")
                }.getOrNull() ?: return@createAfterHook

                applyViewModelState(viewModel, interactor, subId)
            }
        }

        modernStatusBarMobileView.findAllMethods { name("constructAndBind") }
            .forEach { method ->
                method.createInterceptHook { chain ->
                    val result = chain.proceed()
                    val rootView = result as? ViewGroup ?: return@createInterceptHook result
                    val viewModel = resolveConstructAndBindViewModel(chain.args.toList())
                        ?: return@createInterceptHook result
                    bindConstructedMobileViewIfNeeded(rootView, viewModel)
                    result
                }
            }

        if (!showMobileType && mobileNetworkType == 4) {
            Constructors.find(mobileUiAdapter).first().createAfterHook {
                setOnDataChangedListener(it.thisObject)
            }
        }

        if (showMobileType && isEnableDouble && (mobileNetworkType == 0 || mobileNetworkType == 2)) {
            Constructors.find(mobileUiAdapter).first().createAfterHook {
                setOnDefaultConnectionsListener(it.thisObject)
            }
        }

        if (showMobileType && mobileNetworkType == 4) {
            showMobileTypeSingle()
        }
    }

    private fun isActivityProxyBoundToCurrentSources(viewModel: Any, subId: Int, slot: Int): Boolean {
        // Compare actual Flow identities, not a flag from a prior
        // LSPosed hot-reload generation.
        val visibleSource = inOutVisibleProxy.originalFlows[subId] ?: return false
        val resourceSource = inOutResIdProxy.originalFlows[subId] ?: return false
        val visibleNow = viewModel.getObjectField(ACTIVITY_VISIBLE_FIELD) ?: return false
        val resourceNow = viewModel.getObjectField(ACTIVITY_RESOURCE_FIELD) ?: return false
        return if (slot == 0) {
            visibleNow === inOutVisibleProxy.proxy && resourceNow === inOutResIdProxy.proxy
        } else {
            visibleNow === visibleSource && resourceNow === resourceSource
        }
    }

    private fun prepareOs4ActivityBeforeBind(vmImpl: Any?) {
        if (vmImpl == null) return
        val viewModel = runCatching {
            vmImpl.callMethodAs<Any>(CELL_PROVIDER_METHOD)
        }.getOrNull() ?: return
        val interactor = runCatching {
            vmImpl.getObjectFieldAs<Any>("iconInteractor")
        }.getOrNull() ?: return
        val subId = runCatching {
            interactor.getObjectFieldAs<Int>("subId")
        }.getOrNull() ?: return
        val slot = SubscriptionManager.getSlotIndex(subId)
        if (slot < 0) return

        // Verify the actual Flow identity, not a flag left on a ViewModel
        // from an earlier LSPosed hot-reload generation.
        if (!isActivityProxyBoundToCurrentSources(viewModel, subId, slot)) {
            val visible = viewModel.getObjectField(ACTIVITY_VISIBLE_FIELD) ?: return
            val resource = viewModel.getObjectField(ACTIVITY_RESOURCE_FIELD) ?: return
            inOutVisibleProxy.setupForSlot(slot, subId, visible, MobileViewHelper::isSingleSimMode)
            inOutResIdProxy.setupForSlot(slot, subId, resource, MobileViewHelper::isSingleSimMode)
            if (slot == 0) {
                viewModel.setObjectField(ACTIVITY_VISIBLE_FIELD, inOutVisibleProxy.proxy!!)
                viewModel.setObjectField(ACTIVITY_RESOURCE_FIELD, inOutResIdProxy.proxy!!)
            }
        }

        if (slot == 0) {
            // Native factory already cached inOutResId in the OUTER VM.
            // Repoint this Flow-typed field before the binder subscribes.
            inOutResIdProxy.proxy?.let { proxy ->
                if (vmImpl.getObjectField(ACTIVITY_RESOURCE_FIELD) !== proxy) {
                    vmImpl.setObjectField(ACTIVITY_RESOURCE_FIELD, proxy)
                }
            }
        }
    }

    @Synchronized
    private fun prepareMode4BeforeBind(outer: Any?) {
        // The outer flatMapLatest asks the selected provider for mobileTypeVisible.
        // Replace only the cellular branch, before either HOME or QS can collect it.
        val cell = outer?.callMethodAs<Any>(CELL_PROVIDER_METHOD) ?: return
        val field = cell.javaClass.getDeclaredField("mobileTypeVisible").apply { isAccessible = true }
        val original = requireNotNull(field.get(cell))
        if (cell.getAdditionalInstanceFieldAs<Any?>(MODE4_FLOW_KEY) === original) return

        val wifi = outer.getObjectFieldAs<Any>("iconInteractor").getObjectFieldAs<Any>("wifiAvailable")
        val origin = cell.getObjectFieldAs<Any>("originIconInteractor")
        val data = requireNotNull(origin.callMethodAs<Any>("isDataConnected"))
        // The interactor API promises Flow, not synchronous access to its first emission.
        var connected = runCatching { getStateFlowValue(data) == true }.getOrDefault(false)
        val flow = newReadonlyStateFlow(connected && getStateFlowValue(wifi) == false)
        check(field.type.isInstance(flow)) { "Unexpected mobileTypeVisible type: ${field.type.name}" }
        fun refresh(dataUpdate: Boolean?) = synchronized(flow) {
            if (dataUpdate != null) connected = dataUpdate
            setStateFlowValue(flow, connected && getStateFlowValue(wifi) == false)
        }
        fun restore() {
            if (field.get(cell) === flow) field.set(cell, original)
            if (cell.getAdditionalInstanceFieldAs<Any?>(MODE4_FLOW_KEY) === flow) {
                BaseHook.removeAdditionalInstanceField(cell, MODE4_FLOW_KEY)
            }
        }
        var wifiJob: KotlinJob? = null
        var dataJob: KotlinJob? = null
        try {
            field.set(cell, flow)
            check(field.get(cell) === flow) { "mobileTypeVisible was not replaced" }
            wifiJob = MiuiStub.javaAdapter.alwaysCollectFlow(wifi, Consumer<Boolean> { refresh(null) })
            dataJob = MiuiStub.javaAdapter.alwaysCollectFlow(data, Consumer<Boolean> { refresh(it) })
            cell.setAdditionalInstanceField(MODE4_FLOW_KEY, flow)
            // JavaAdapter registers both jobs for cancellation on hot reload.
            BaseHook.registerHotReloadCleanup { restore() }
        } catch (e: Throwable) {
            runCatching { dataJob?.cancel() }
            runCatching { wifiJob?.cancel() }
            restore()
            throw e
        }
    }

    private fun applyOs4ViewModelAfterBind(vmImpl: Any?) {
        if (vmImpl == null) return
        val viewModel = runCatching {
            vmImpl.callMethodAs<Any>(CELL_PROVIDER_METHOD)
        }.getOrNull() ?: return
        val interactor = runCatching {
            vmImpl.getObjectFieldAs<Any>("iconInteractor")
        }.getOrNull() ?: return
        val subId = runCatching {
            interactor.getObjectFieldAs<Int>("subId")
        }.getOrNull() ?: return

        if (viewModel.getAdditionalInstanceFieldAs<Any?>("interactor") === interactor) return
        viewModel.setAdditionalInstanceField("interactor", interactor)
        viewModel.setObjectField("wifiAvailable", interactor.getObjectField("wifiAvailable"))
        applyViewModelState(viewModel, interactor, subId)
    }

    @SuppressLint("MissingPermission")
    private fun applyViewModelState(viewModel: Any, interactor: Any?, subId: Int) {
        val slotIndex = SubscriptionManager.getSlotIndex(subId)
        if (isEnableDouble) {
            viewModel.getObjectField("showName")?.let { originalFlow ->
                showNameFlowProxy.setupForSlot(
                    slotIndex,
                    subId,
                    originalFlow,
                    MobileViewHelper::isSingleSimMode
                )
                if (slotIndex == 0) {
                    viewModel.setObjectField("showName", showNameFlowProxy.proxy!!)
                }
            }
            if (!hideIndicator && !(isMoreAndroidVersion(37) && isActivityProxyBoundToCurrentSources(viewModel, subId, slotIndex))) {
                viewModel.getObjectField(ACTIVITY_VISIBLE_FIELD)?.let { originalFlow ->
                    inOutVisibleProxy.setupForSlot(
                        slotIndex,
                        subId,
                        originalFlow,
                        MobileViewHelper::isSingleSimMode
                    )
                    if (slotIndex == 0) {
                        viewModel.setObjectField(ACTIVITY_VISIBLE_FIELD, inOutVisibleProxy.proxy!!)
                    }
                }
                viewModel.getObjectField(ACTIVITY_RESOURCE_FIELD)?.let { originalFlow ->
                    inOutResIdProxy.setupForSlot(
                        slotIndex,
                        subId,
                        originalFlow,
                        MobileViewHelper::isSingleSimMode
                    )
                    if (slotIndex == 0) {
                        viewModel.setObjectField(ACTIVITY_RESOURCE_FIELD, inOutResIdProxy.proxy!!)
                    }
                }
            }
            viewModel.getObjectField("mobileTypeSingleVisible")?.let { originalFlow ->
                mobileTypeSingleVisibleProxy.setupForSlot(
                    slotIndex,
                    subId,
                    originalFlow,
                    MobileViewHelper::isSingleSimMode
                )
                if (slotIndex == 0) {
                    viewModel.setObjectField(
                        "mobileTypeSingleVisible",
                        mobileTypeSingleVisibleProxy.proxy!!
                    )
                }
            }
            viewModel.getObjectField("mobileTypeVisible")?.let { originalFlow ->
                mobileTypeVisibleProxy.setupForSlot(
                    slotIndex,
                    subId,
                    originalFlow,
                    MobileViewHelper::isSingleSimMode
                )
                if (slotIndex == 0) {
                    viewModel.setObjectField("mobileTypeVisible", mobileTypeVisibleProxy.proxy!!)
                }
            }
        }

        registerMobileStateCollectors(
            viewModel,
            interactor,
            subId,
            slotIndex
        )

        if (isEnableDouble) {
            syncDataSimProxiesNow()
            registerDataSimBroadcast()
        }
        scheduleRefreshBoundViews()
    }

    private fun showMobileTypeSingle() {
        mOperatorConfig.constructors[0].createAfterHook {
            it.thisObject.setObjectField("showMobileDataTypeSingle", true)
        }
    }

    private fun unwrapCellProviderViewModel(viewModel: Any?): Any? {
        if (viewModel == null) return null
        return if (viewModel.javaClass.simpleName == "MiuiMobileIconVMImpl") {
            viewModel.callMethodAs(CELL_PROVIDER_METHOD)
        } else {
            viewModel
        }
    }

    private fun resolveConstructAndBindViewModel(args: List<Any?>): Any? {
        args.asReversed().forEach { arg ->
            val candidate = unwrapCellProviderViewModel(arg) ?: return@forEach
            val simpleName = candidate.javaClass.simpleName
            if (simpleName.contains("MobileIconVM", ignoreCase = true) ||
                simpleName.contains("CellularIcon", ignoreCase = true)
            ) {
                return candidate
            }
            val hasShowName = runCatching { candidate.getObjectField("showName") != null }.getOrDefault(false)
            val hasLargeVisible = runCatching { candidate.getObjectField("mobileTypeSingleVisible") != null }.getOrDefault(false)
            val hasSmallVisible = runCatching { candidate.getObjectField("mobileTypeVisible") != null }.getOrDefault(false)
            if (hasShowName && (hasLargeVisible || hasSmallVisible)) {
                return candidate
            }
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private fun safeIsWifiConnected(): Boolean? {
        return runCatching { MobileViewHelper.isWifiConnected() }.getOrNull()
    }

    private fun normalizeWifiDefaultConnection(rawIsWifiDefault: Boolean?, wifiConnectedNow: Boolean?): Boolean? {
        return when {
            rawIsWifiDefault == true && wifiConnectedNow == false -> false
            rawIsWifiDefault != null -> rawIsWifiDefault
            else -> wifiConnectedNow
        }
    }

    /**
     * 应用"移动网络类型图标"的字重。
     *
     * 旧版本只有"加粗"开关，这里保留向后兼容：没有单独设置过字重时，
     * 加粗 = 700，否则 400（常规）。
     */
    private fun applyMobileTypeFontWeight(textView: TextView) {
        val weight = when {
            fontWeight in 100..1000 -> fontWeight
            bold -> 700
            else -> 400
        }
        // Typeface.create(family, weight, italic) 需要 API 28+；项目 minSdk 为 35，安全。
        // 但它的 weight 合法范围只有 1..1000，超出会抛 IllegalArgumentException 把
        // SystemUI 打崩，所以必须先钳住。标准字重最粗是 900（Black），
        // 因此 1001..1500 实际等同于 1000。
        textView.typeface = Typeface.create(Typeface.DEFAULT, weight.coerceIn(1, 1000), false)
    }

    /**
     * 下标 A 的缩放比例。
     *
     * 尺寸设置和字号设置用的是同一套「存储值 = 实际值 × 2」的约定，
     * 所以比例可以直接写成 下标存储值 / 字号存储值，两边的 ×2 相互抵消。
     */
    private fun resolveSubscriptSizeRatio(): Float {
        val sub = subscriptSize
        if (sub <= 0 || fontSize <= 0) return 0.8f
        return (sub.toFloat() / fontSize).coerceIn(0.3f, 1.2f)
    }

    /**
     * 下标 A 的下沉量（dp）。存储值同样是实际 dp 的两倍。
     */
    private fun resolveSubscriptDropDp(): Float {
        val drop = subscriptDrop
        return if (drop >= 0) drop / 2f else 3.5f
    }

    /**
     * 5GA 专用右间距修正量（dp）。
     *
     * 与「上下偏移量」同一约定：存储值 10 是中性点，实际值 = (存储值 - 10) / 2。
     * 默认返回 0，即在原有「右侧间距」上不做任何改变。
     */
    private fun resolveGaRightMarginOffsetDp(): Float {
        return (gaRightMargin - 10) / 2f
    }

    @RequiresPermission(Manifest.permission.READ_PHONE_STATE)
    private fun bindConstructedMobileViewIfNeeded(rootView: ViewGroup, viewModel: Any) {
        val lastBoundViewModel = runCatching {
            rootView.getAdditionalInstanceFieldAs<Any>(LAST_BOUND_VIEW_MODEL_KEY)
        }.getOrNull()
        if (lastBoundViewModel === viewModel) return
        rootView.setAdditionalInstanceField(LAST_BOUND_VIEW_MODEL_KEY, viewModel)
        bindConstructedMobileView(rootView, viewModel)
    }

    @RequiresPermission(Manifest.permission.READ_PHONE_STATE)
    private fun bindConstructedMobileView(rootView: ViewGroup, viewModel: Any) {
        val interactor = viewModel.getAdditionalInstanceFieldAs<Any>("interactor")
        val subId = rootView.getIntField("subId")
        val slotIndex = SubscriptionManager.getSlotIndex(subId)
        if (slotIndex == -1) return
        cacheBoundView(subId, rootView)

        val mobileGroup = rootView.findViewByIdName("mobile_group") as LinearLayout
        val containerLeft = mobileGroup.findViewByIdName("mobile_signal_container") as ViewGroup

        // 大 5G 样式：移除小 5G ImageView，配置大 5G TextView
        if (showMobileType) {
            containerLeft.findViewByIdName("mobile_type")?.let { containerLeft.removeView(it) }
            val textView = mobileGroup.findViewByIdName("mobile_type_single") as TextView
            if (!getLocation) {
                mobileGroup.removeView(textView)
                mobileGroup.addView(textView)
            }
            if (fontSize != 27) textView.textSize = fontSize * 0.5f
            applyMobileTypeFontWeight(textView)
            textView.setPadding(
                dp2px(leftMargin * 0.5f),
                if (verticalOffset != 40) dp2px((verticalOffset - 40) * 0.1f) else 0,
                dp2px(rightMargin * 0.5f),
                0
            )
        }

        if (showMobileType) {
            // ===== 大 5G 可见性 =====
            // 双排模式下 slot 1+ 整个视图已被 MobilePublicHookV 隐藏，跳过避免无效 Flow 订阅
            if (isEnableDouble && slotIndex != 0) {
                return
            }
            if ((mobileNetworkType == 0 || mobileNetworkType == 2) && isEnableDouble) {
                syncWifiDefaultConnectionSnapshot(interactor)
            }

            when (mobileNetworkType) {
                0, 2 -> {
                    viewModel.setObjectField("mobileTypeSingleVisible", newReadonlyStateFlow(false))

                    val defaultConnections = runCatching {
                        interactor?.getObjectFieldAs<Any>("connectRepo")
                            ?.getObjectFieldAs<Any>("defaultConnections")
                    }.getOrNull()

                    if (defaultConnections != null) {
                        bindMobileTypeSingleVisibilityWithDefaultConnections(
                            viewModel = viewModel,
                            defaultConnections = defaultConnections,
                            subId = subId
                        )
                    } else {
                        bindMobileTypeSingleVisibilityWithWifiFlow(
                            viewModel = viewModel,
                            wifiFlow = viewModel.getObjectFieldAs("wifiAvailable"),
                            subId = subId
                        )
                    }
                }
                1 -> viewModel.setObjectField("mobileTypeSingleVisible", newReadonlyStateFlow(true))
                3 -> viewModel.setObjectField("mobileTypeSingleVisible", newReadonlyStateFlow(false))
                else -> Unit
            }
            applyBoundViewState(rootView)
            return
        }

        // ===== 小 5G 可见性 =====
        // 双排的 slot 1+ 整个视图已被 MobilePublicHookV 隐藏
        if (isEnableDouble && slotIndex != 0) {
            return
        }

        when (mobileNetworkType) {
            2 -> {
                val wifiFlow = viewModel.getObjectFieldAs<Any>("wifiAvailable")
                val initWifiOn = runCatching { getStateFlowValue(wifiFlow) as Boolean }
                    .getOrElse { safeIsWifiConnected() ?: false }
                val flow = newReadonlyStateFlow(!initWifiOn)
                viewModel.setObjectField("mobileTypeVisible", flow)
                MiuiStub.javaAdapter.alwaysCollectFlow(
                    wifiFlow,
                    Consumer<Boolean> { wifiOn -> setStateFlowValue(flow, !wifiOn) }
                )
            }
            1 -> viewModel.setObjectField("mobileTypeVisible", newReadonlyStateFlow(true))
            3 -> viewModel.setObjectField("mobileTypeVisible", newReadonlyStateFlow(false))
            4 -> if (!useOs4Mode4Flow) {
                val wifiFlow = viewModel.getObjectFieldAs<Any>("wifiAvailable")
                val dataConnectedFlow = interactor?.getObjectFieldAs<Any>("isDataConnected")

                // 先读当前值
                val initWifiOn = runCatching { getStateFlowValue(wifiFlow) as Boolean }.getOrDefault(false)
                val initDataConnected = runCatching { getStateFlowValue(dataConnectedFlow) as Boolean }.getOrDefault(false)

                val flow = newReadonlyStateFlow(!initWifiOn && initDataConnected)
                viewModel.setObjectField("mobileTypeVisible", flow)

                var wifiOn = initWifiOn
                var dataConnected = initDataConnected

                MiuiStub.javaAdapter.alwaysCollectFlow(
                    wifiFlow,
                    Consumer<Boolean> { on ->
                        wifiOn = on
                        setStateFlowValue(flow, !wifiOn && dataConnected)
                    }
                )

                dataConnectedFlow?.let {
                    MiuiStub.javaAdapter.alwaysCollectFlow(
                        it,
                        Consumer<Boolean> { connected ->
                            dataConnected = connected
                            setStateFlowValue(flow, !wifiOn && dataConnected)
                        }
                    )
                }
            }
            else -> Unit
        }

        applyBoundViewState(rootView)
    }

    private fun bindMobileTypeSingleVisibilityWithWifiFlow(viewModel: Any, wifiFlow: Any, subId: Int) {
        val visibleFlow = viewModel.getObjectField("mobileTypeSingleVisible")
        val wifiFromFlow = runCatching { getStateFlowValue(wifiFlow) as Boolean }.getOrNull()
        val wifiConnectedNow = safeIsWifiConnected() ?: wifiFromFlow ?: false
        val initialVisible = !wifiConnectedNow
        setStateFlowValue(visibleFlow, initialVisible)
        renderStateStore.updateMobileTypeSingleVisible(subId, initialVisible)
        MiuiStub.javaAdapter.alwaysCollectFlow(
            wifiFlow,
            Consumer<Boolean> { wifiOn ->
                val visible = !wifiOn
                setStateFlowValue(visibleFlow, visible)
                renderStateStore.updateMobileTypeSingleVisible(subId, visible)
            }
        )
    }

    private fun bindMobileTypeSingleVisibilityWithDefaultConnections(viewModel: Any, defaultConnections: Any, subId: Int) {
        val visibleFlow = viewModel.getObjectField("mobileTypeSingleVisible")
        val initialIsWifiDefault = runCatching {
            getStateFlowValue(defaultConnections)
                ?.getObjectField("wifi")
                ?.getBooleanField("isDefault")
        }.getOrNull() ?: (safeIsWifiConnected() ?: false)
        val initialVisible = !initialIsWifiDefault
        setStateFlowValue(visibleFlow, initialVisible)
        renderStateStore.updateMobileTypeSingleVisible(subId, initialVisible)
        MiuiStub.javaAdapter.alwaysCollectFlow(
            defaultConnections,
            Consumer<Any> { conn ->
                val isWifiDefault = runCatching {
                    conn.getObjectField("wifi")?.getBooleanField("isDefault")
                }.getOrNull() ?: (safeIsWifiConnected() ?: false)
                val visible = !isWifiDefault
                setStateFlowValue(visibleFlow, visible)
                renderStateStore.updateMobileTypeSingleVisible(subId, visible)
            }
        )
    }

    private fun syncWifiDefaultConnectionSnapshot(interactor: Any?) {
        val wifiConnectedNow = safeIsWifiConnected()
        val currentIsWifiDefault = runCatching {
            interactor?.getObjectFieldAs<Any>("connectRepo")
                ?.getObjectFieldAs<Any>("defaultConnections")
                ?.let { defaultConnections ->
                    getStateFlowValue(defaultConnections)
                        ?.getObjectField("wifi")
                        ?.getBooleanField("isDefault")
                }
        }.getOrNull()
        isWifiDefaultConnection = normalizeWifiDefaultConnection(currentIsWifiDefault, wifiConnectedNow)
    }

    /** 监听上网卡切换 + SIM 变化，刷新已绑定的官方 mobile 布局 */
    @Synchronized
    private fun registerDataSimBroadcast(context: Context = EzXposed.appContext) {
        if (broadcastRegistered) return

        val filter = IntentFilter().apply {
            addAction("android.intent.action.ACTION_DEFAULT_DATA_SUBSCRIPTION_CHANGED")
            addAction("android.intent.action.SIM_STATE_CHANGED")
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                syncDataSimProxiesNow()
                scheduleRefreshBoundViews()
            }
        }
        context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        broadcastRegistered = true
        BaseHook.registerReceiverHotReloadCleanup(context, receiver)
        BaseHook.putHotReloadRuntimeState(DATA_SIM_CONTEXT_KEY, context)
    }

    private fun syncDataSimProxiesNow() {
        val slot0SubId = renderStateStore.findSlot0SubId()
        showNameFlowProxy.syncFromBroadcast(slot0SubId)
        inOutVisibleProxy.syncFromBroadcast(slot0SubId)
        inOutResIdProxy.syncFromBroadcast(slot0SubId)
        mobileTypeSingleVisibleProxy.syncFromBroadcast(slot0SubId)
        mobileTypeVisibleProxy.syncFromBroadcast(slot0SubId)
    }

    @SuppressLint("NewApi")
    private fun setOnDefaultConnectionsListener(mobileUiAdapter: Any) {
        val miuiInt = runCatching {
            mobileUiAdapter.getObjectFieldAs<Any>("mobileIconsViewModel")
                .getObjectFieldAs<Any>("miuiIntsLazy")
                .callMethodOrNull("get")
        }.recoverCatching {
            mobileUiAdapter.getObjectFieldAs<Any>("mobileIconsViewModel")
                .getObjectFieldAs<Any>("miuiInt")
        }.getOrNull() ?: return

        val defaultConnections = miuiInt.getObjectFieldAs<Any>("connectRepo")
            .getObjectFieldAs<Any>("defaultConnections")

        if (defaultConnectionsCollectorSource !== miuiInt) {
            defaultConnectionsCollectorJob?.cancel()
            val initialRawIsWifiDefault = runCatching {
                getStateFlowValue(defaultConnections)
                    ?.getObjectField("wifi")
                    ?.getBooleanField("isDefault")
            }.getOrNull()
            isWifiDefaultConnection = normalizeWifiDefaultConnection(initialRawIsWifiDefault, safeIsWifiConnected())
            scheduleRefreshBoundViews()
            defaultConnectionsCollectorJob = MiuiStub.javaAdapter.alwaysCollectFlow(
                defaultConnections,
                Consumer<Any> { conn ->
                    val rawIsWifiDefault = runCatching {
                        conn.getObjectField("wifi")?.getBooleanField("isDefault")
                    }.getOrNull()
                    isWifiDefaultConnection = normalizeWifiDefaultConnection(rawIsWifiDefault, safeIsWifiConnected())
                    scheduleRefreshBoundViews()
                }
            )
            defaultConnectionsCollectorSource = miuiInt
        }
    }

    @SuppressLint("NewApi")
    private fun setOnDataChangedListener(mobileUiAdapter: Any) {
        val miuiInt = runCatching {
            mobileUiAdapter.getObjectFieldAs<Any>("mobileIconsViewModel")
                .getObjectFieldAs<Any>("miuiIntsLazy")
                .callMethodOrNull("get")
        }.recoverCatching {
            mobileUiAdapter.getObjectFieldAs<Any>("mobileIconsViewModel")
                .getObjectFieldAs<Any>("miuiInt")
        }.getOrNull() ?: return

        val dataConnected = miuiInt.getObjectFieldAs<Any>("dataConnected")

        if (dataChangedCollectorSource !== miuiInt) {
            dataChangedCollectorJob?.cancel()
            dataChangedCollectorJob = MiuiStub.javaAdapter.alwaysCollectFlow(dataConnected, Consumer<BooleanArray> { states ->
                renderStateStore.updateDataConnectedBySlots(states)
                scheduleRefreshBoundViews()
            })
            dataChangedCollectorSource = miuiInt
        }
    }

    private fun registerMobileStateCollectors(viewModel: Any, interactor: Any?, subId: Int, slotIndex: Int) {
        renderStateStore.onCollectorAttached(subId, slotIndex)

        collectRenderState(
            viewModel.getObjectField("showName")
        ) { value ->
            renderStateStore.updateShowName(subId, value as? String ?: "")
        }
        collectRenderState(
            viewModel.getObjectField(ACTIVITY_VISIBLE_FIELD)
        ) { value ->
            coerceBooleanState(value)?.let { renderStateStore.updateInOutVisible(subId, it) }
        }
        collectRenderState(
            runCatching { interactor?.getObjectField("isDataConnected") }.getOrNull()
        ) { value ->
            coerceBooleanState(value)?.let { renderStateStore.updateDataConnected(subId, it) }
        }
        collectRenderState(
            viewModel.getObjectField("wifiAvailable")
        ) { value ->
            coerceBooleanState(value)?.let { renderStateStore.updateWifiAvailable(subId, it) }
        }
        collectRenderState(
            viewModel.getObjectField("mobileTypeSingleVisible")
        ) { value ->
            coerceBooleanState(value)?.let { renderStateStore.updateMobileTypeSingleVisible(subId, it) }
        }
        collectRenderState(
            viewModel.getObjectField("mobileTypeVisible")
        ) { value ->
            coerceBooleanState(value)?.let { renderStateStore.updateMobileTypeVisible(subId, it) }
        }
    }

    private fun coerceBooleanState(value: Any?): Boolean? {
        return when (value) {
            null -> null
            is Boolean -> value
            else -> {
                runCatching { value.getObjectFieldAs<Boolean>("first") }.getOrNull()
                    ?: runCatching { value.callMethodAs<Boolean>("component1") }.getOrNull()
                    ?: runCatching { value.getBooleanField("value") }.getOrNull()
            }
        }
    }

    private fun collectRenderState(flow: Any?, update: (Any?) -> Unit) {
        if (flow == null) return
        runCatching { update(getStateFlowValue(flow)) }
        MiuiStub.javaAdapter.alwaysCollectFlow(flow, Consumer<Any?> { value ->
            update(value)
            scheduleRefreshBoundViews()
        })
    }

    private fun cacheBoundView(subId: Int, rootView: ViewGroup) {
        val views = boundViews.computeIfAbsent(subId) { linkedSetOf() }
        val iter = views.iterator()
        while (iter.hasNext()) {
            val view = iter.next()
            if (!view.isAttachedToWindow || view === rootView) {
                iter.remove()
            }
        }
        views.add(rootView)
    }

    private fun scheduleRefreshBoundViews() {
        mainHandler.removeCallbacks(refreshBoundViewsRunnable)
        mainHandler.post(refreshBoundViewsRunnable)
    }

    @RequiresPermission(Manifest.permission.READ_PHONE_STATE)
    private fun refreshBoundViewsNow() {
        if (boundViews.isEmpty()) return
        val wifiConnectedNow = safeIsWifiConnected()
        boundViews.values.forEach { viewSet ->
            val iter = viewSet.iterator()
            while (iter.hasNext()) {
                val rootView = iter.next()
                if (!rootView.isAttachedToWindow) {
                    iter.remove()
                    continue
                }
                applyBoundViewState(rootView, wifiConnectedNow)
            }
        }
    }

    @RequiresPermission(Manifest.permission.READ_PHONE_STATE)
    private fun applyBoundViewState(
        rootView: ViewGroup,
        precomputedWifiConnected: Boolean? = null
    ) {
        val viewSubId = runCatching { rootView.getIntField("subId") }.getOrDefault(-1)
        if (viewSubId == -1) return

        val targetSubId = renderStateStore.resolveRenderSubId(
            viewSubId = viewSubId,
            isEnableDouble = isEnableDouble,
            isSingleSimMode = MobileViewHelper.isSingleSimMode()
        )
        val renderState = renderStateStore.snapshot(targetSubId)

        val mobileTypeSingleView = rootView.findViewByIdName("mobile_type_single") as? TextView
        val mobileTypeSmallView = rootView.findViewByIdName("mobile_type") as? ImageView
        val inOutView = rootView.findViewByIdName("mobile_left_mobile_inout") as? ImageView

        val wifiConnectedNow = precomputedWifiConnected ?: safeIsWifiConnected()
        val normalizedWifiDefaultConnection = normalizeWifiDefaultConnection(isWifiDefaultConnection, wifiConnectedNow)
        val effectiveWifiDefaultConnection = normalizedWifiDefaultConnection ?: wifiConnectedNow
        val resolvedLargeVisible = visibilityResolver.resolveLargeMobileTypeVisibility(
            mobileTypeSingleVisible = renderState.mobileTypeSingleVisible,
            isWifiDefaultConnection = effectiveWifiDefaultConnection,
            fallbackVisible = mobileTypeSingleView?.isVisible ?: false,
            forceDualMode = isEnableDouble && (mobileNetworkType == 0 || mobileNetworkType == 2)
        )
        viewRenderer.applyLargeMobileType(
            textView = mobileTypeSingleView,
            showName = renderState.showName,
            largeTypeVisible = resolvedLargeVisible
        )
        if (!visibilityResolver.shouldUseDualRowDataSimSync()) {
            viewRenderer.applyInOut(
                indicatorView = inOutView,
                inOutVisible = renderState.inOutVisible
            )
        }
        if (useOs4Mode4Flow) {
            // $15 owns visibility, including when the outer VM selects a non-cellular provider.
            if (mobileTypeSmallView != null && renderState.showName.isNotEmpty()) {
                updateMobileTypeDrawable(mobileTypeSmallView, renderState.showName)
            }
            return
        }
        val effectiveWifiConnected = if (!showMobileType && mobileNetworkType == 2) {
            wifiConnectedNow ?: renderState.wifiConnected
        } else {
            renderState.wifiConnected ?: wifiConnectedNow
        }
        val resolvedSmallVisible = visibilityResolver.resolveSmallMobileTypeVisibility(
            mobileTypeVisible = renderState.mobileTypeVisible,
            wifiConnected = effectiveWifiConnected,
            dataConnected = renderState.dataConnected,
            fallbackVisible = mobileTypeSmallView?.isVisible ?: false
        )

        viewRenderer.applySmallMobileType(
            imageView = mobileTypeSmallView,
            smallVisible = resolvedSmallVisible,
            showName = renderState.showName
        )
    }

    private fun updateMobileTypeDrawable(imageView: ImageView, showName: String) {
        val drawable = imageView.drawable ?: return
        runCatching {
            val currentName = drawable.getObjectFieldAs<String>("mMobileType")
            if (currentName != showName) {
                drawable.setObjectField("mMobileType", showName)
                drawable.callMethodOrNull("measure")
                miuiMobileIconBinder.callStaticMethod("updateMobileTypeLayoutParams", drawable, showName, imageView)
                drawable.callMethodOrNull("invalidateSelf")
            }
        }.onFailure {
            XposedLog.w(TAG, lpparam.packageName, "updateMobileTypeDrawable failed: ${it.message}")
        }
    }
}
