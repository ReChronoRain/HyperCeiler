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
@file:Suppress("MemberVisibilityCanBePrivate")

package com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.content.res.Resources
import android.os.BatteryManager
import android.os.Bundle
import android.os.Message
import android.widget.Toast
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.BuildConfig
import com.sevtinge.hyperceiler.libhook.R
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool
import io.github.lingqiqi5211.ezhooktool.core.callMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.interceptHookMethod
import java.io.File
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Expanded battery info hook for Security Center.
 * Adds battery capacity, cycles, voltage, technology, and health telemetry.
 */
object MoreBatteryInfoNew : BaseHook() {
    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        // 改动日志 (2026.12.06)：
        // 这 4 个查询都只是“从官方实现里取一个数值”的辅助锚点，规则本身都有 sysfs /
        // BatteryManager / Settings 兜底（见 resolveBatteryDateText、readRawCapacity）。
        // 旧代码全部用 requiredMember + .single()：任何一个查询 0 命中或非唯一命中都会让
        // initDexKit() 抛异常、整条规则不装（本次日志即 MoreBatteryInfoNew.kt:114
        // NonUniqueResultException: unique result: 3）。全部降级为 optionalMember，
        // 缺失时对应值为 null，由兜底路径接手；命中数已逐一离线复核（见各 lazy 注释）。
        manufacturingDateMethod?.let { it.isAccessible = true }
        firstUsageDateMethod?.let { it.isAccessible = true }
        fullCapacityMethod?.let { it.isAccessible = true }
        designCapacityMethod?.let { it.isAccessible = true }

        // The formatter moved from ChargeProtectFragment$c.d() in 13.5.8 to
        // ChargeProtectFragment$d.c() in 13.8.1. Both call the same plural resource API.
        val handlerName = chargeHandlerClass?.name ?: return true
        chargeCountCallbacks = optionalMemberList("TodayChargeCountCallbacks.$handlerName") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass = handlerName
                    modifiers = Modifier.PRIVATE
                    paramCount = 0
                    returnType = "void"
                    addInvoke("Landroid/content/res/Resources;->getQuantityString(II[Ljava/lang/Object;)Ljava/lang/String;")
                    addInvoke("Lmiuix/preference/TextPreference;->setText(Ljava/lang/String;)V")
                }
            }
        }
        return true
    }

    private const val METHOD_GET_KEY = "getKey"
    private const val METHOD_FIND_PREFERENCE = "findPreference"
    private const val METHOD_SET_TITLE = "setTitle"
    private const val METHOD_SET_ORDER = "setOrder"
    private const val METHOD_SET_TEXT = "setText"
    private const val METHOD_GET_TEXT = "getText"
    private const val METHOD_SET_KEY = "setKey"
    private const val METHOD_SET_CLICKABLE = "setClickable"
    private const val METHOD_SET_TOUCH_ANIM = "setTouchAnimationEnable"
    private const val METHOD_ADD_PREFERENCE = "addPreference"
    private const val METHOD_SET_VISIBLE = "setVisible"
    private const val METHOD_SET_SELECTABLE = "setSelectable"
    private const val METHOD_SET_SHOW_RIGHT_ARROW = "setShowRightArrow"
    private const val METHOD_SET_ON_PREF_CLICK = "setOnPreferenceClickListener"

    // 改动日志 (2026.12.06)：以下 4 个 Getter 查询在本 ROM（securitycenter 13.6.6）离线复算：
    //   manufacturing_date   -> com.miui.powercenter 里 yh.o#e()Ljava/lang/String; 1 命中
    //   first_usage_date     -> yh.o#m()Ljava/lang/String; 1 命中
    //   getBatteryChargeFull -> yh.i#i()I 1 命中
    //   charge_full_design   -> 旧查询 3 命中（设计容量 getter + ChargeProtectFragment$b#setString
    //                           组装 Map + onCreatePreferencesPatch 引用 reference_ 键），已收窄
    // 均改为 optionalMember：任一锚点缺失只丢该行数据的官方来源，不拖死整条规则。
    private val manufacturingDateMethod by lazy<Method?> {
        optionalMember("manufacturingDate") {
            it.findMethod {
                matcher {
                    addUsingString("manufacturing_date")
                }
            }.single()
        }
    }

    private val firstUsageDateMethod by lazy<Method?> {
        optionalMember("firstUsageDate") {
            it.findMethod {
                matcher {
                    addUsingString("first_usage_date")
                }
            }.single()
        }
    }

    private val fullCapacityMethod by lazy<Method?> {
        optionalMember("chargeFull") {
            it.findMethod {
                matcher {
                    addUsingString("getBatteryChargeFull")
                }
            }.single()
        }
    }

    private val designCapacityMethod by lazy<Method?> {
        optionalMember("chargeFullDesign") {
            it.findMethod {
                matcher {
                    // 改动日志 (2026.12.06)：
                    // 旧查询 addUsingString("charge_full_design") 在本 ROM 上 3 命中
                    // （Lyh.i#j()I 设计容量 getter、ChargeProtectFragment$b#setString 组装
                    // Map、ChargeProtectFragment#onCreatePreferencesPatch 引用
                    // reference_battery_charge_full_design 键），.single() 抛
                    // NonUniqueResultException，整条规则被跳过。
                    // 新查询改用结构不变量：0 参 + static + 返回 int + 引用
                    // /sys/class/power_supply/battery/charge_full_design。
                    // 命中 Lyh.i#j()I（public static，方法体：yh.o#q("charge_full_design") ->
                    // yh.c#L(sysfs 路径) -> Integer.parseInt -> Log "getFullCapacity:"），
                    // 正是“读设计容量并返回 int”的官方实现；旧 3 -> 新 1。
                    paramCount = 0
                    modifiers = Modifier.STATIC
                    returnType = "int"

                    addUsingString("/sys/class/power_supply/battery/charge_full_design")
                }
            }.single()
        }
    }

    private const val CHARGE_PROTECT_FRAGMENT_CLASS =
        "com.miui.powercenter.nightcharge.ChargeProtectFragment"
    private val chargeHandlerClass by lazy {
        ChargeInfoRefresh.selectHandler(listOf("c", "d").mapNotNull {
            findClassIfExists("$CHARGE_PROTECT_FRAGMENT_CLASS\$$it")
        })
    }
    private const val BATTERY_HEALTH_KEY = "reference_battery_health"
    private const val CURRENT_TEMP_KEY = "reference_current_temp"
    private const val TODAY_CHARGE_KEY = "reference_toady_charge_time"
    private const val CYCLE_COUNT_KEY = "reference_cycle_count"
    private const val PRODUCTION_DATE_KEY = "reference_production_date"
    private const val FIRST_USE_DATE_KEY = "reference_first_use_date"
    private const val DESIGN_CAPACITY_KEY = "reference_battery_design_capacity"
    private const val FULL_CAPACITY_KEY = "reference_battery_full_capacity"
    private const val MAX_CAPACITY_KEY = "reference_battery_max_capacity"
    private const val VOLTAGE_KEY = "reference_battery_voltage"
    private const val TECHNOLOGY_KEY = "reference_battery_technology"
    private const val STATUS_KEY = "reference_battery_status"
    private const val CURRENT_NOW_KEY = "reference_battery_current_now"
    private const val CAPACITY_LEVEL_KEY = "reference_battery_capacity_level"
    private const val TIME_TO_FULL_KEY = "reference_battery_time_to_full"
    private const val DAYS_TO_FULL_CHARGE_KEY = "reference_days_to_full_charge"
    private const val BATTERY_PROTECT_MODE_KEY = "security_pc_secure_protect_mode_key"
    private const val BATTERY_LAST_FULLY_CHARGE_TIME_KEY = "pc_security_center_last_fully_charge_time"
    private const val PROTECT_MODE_ALWAYS = 2
    private const val FULL_CHARGE_CYCLE_MS = 2592000000L
    private const val ONE_DAY_MS = 86400000L

    private const val CAPACITY_EMPTY_TEXT = "--"
    private const val BATTERY_DATE_FORMAT = "yyyyMMdd"
    private const val BATTERY_PROPERTY_MANUFACTURING_DATE = 7
    private const val BATTERY_PROPERTY_FIRST_USAGE_DATE = 8
    private const val BATTERY_SYSFS_DIR = "/sys/class/power_supply/battery"
    private const val BATTERY_BMS_SYSFS_DIR = "/sys/class/power_supply/bms"

    private val DESIGN_CAPACITY_PATHS = listOf(
        "$BATTERY_SYSFS_DIR/charge_full_design",
        "$BATTERY_BMS_SYSFS_DIR/charge_full_design"
    )
    private val FULL_CAPACITY_PATHS = listOf(
        "$BATTERY_SYSFS_DIR/charge_full",
        "$BATTERY_BMS_SYSFS_DIR/charge_full"
    )
    private val PRODUCTION_DATE_PATHS = listOf(
        "$BATTERY_SYSFS_DIR/manufacturing_date",
        "$BATTERY_SYSFS_DIR/production_date",
        "$BATTERY_BMS_SYSFS_DIR/manufacturing_date"
    )
    private val FIRST_USE_DATE_PATHS = listOf(
        "$BATTERY_SYSFS_DIR/first_usage_date",
        "$BATTERY_BMS_SYSFS_DIR/first_usage_date"
    )
    private val VOLTAGE_PATHS = listOf(
        "$BATTERY_SYSFS_DIR/voltage_now",
        "$BATTERY_BMS_SYSFS_DIR/voltage_now"
    )
    private val SOH_PATHS = listOf(
        "$BATTERY_SYSFS_DIR/soh",
        "/sys/class/power_supply/mtk-gauge/soh",
        "$BATTERY_BMS_SYSFS_DIR/soh"
    )
    private val CYCLE_COUNT_PATHS = listOf(
        "$BATTERY_SYSFS_DIR/cycle_count",
        "/sys/class/power_supply/mtk-gauge/cycle_count",
        "$BATTERY_SYSFS_DIR/battery_cycle",
        "/sys/class/power_supply/mtk-gauge/battery_cycle",
        "$BATTERY_BMS_SYSFS_DIR/cycle_count",
        "$BATTERY_BMS_SYSFS_DIR/battery_cycle",
        "$BATTERY_SYSFS_DIR/cycles",
        "$BATTERY_SYSFS_DIR/device/cycle_count"
    )

    private val keepPreferenceKeys = setOf(
        BATTERY_HEALTH_KEY,
        CURRENT_TEMP_KEY,
        TODAY_CHARGE_KEY,
        CYCLE_COUNT_KEY,
        PRODUCTION_DATE_KEY,
        FIRST_USE_DATE_KEY,
        DESIGN_CAPACITY_KEY,
        FULL_CAPACITY_KEY,
        MAX_CAPACITY_KEY,
        VOLTAGE_KEY,
        TECHNOLOGY_KEY,
        STATUS_KEY,
        CURRENT_NOW_KEY,
        CAPACITY_LEVEL_KEY,
        TIME_TO_FULL_KEY,
        DAYS_TO_FULL_CHARGE_KEY
    )

    private var rowConfiguration: Configuration? = null
    private var batteryInfoCategory: Any? = null
    private var batteryHealthPreference: Any? = null
    private var productionDatePreference: Any? = null
    private var firstUseDatePreference: Any? = null
    private var designCapacityPreference: Any? = null
    private var fullCapacityPreference: Any? = null
    private var maxCapacityPreference: Any? = null
    private var voltagePreference: Any? = null
    private var technologyPreference: Any? = null
    private var statusPreference: Any? = null
    private var currentNowPreference: Any? = null
    private var capacityLevelPreference: Any? = null
    private var timeToFullPreference: Any? = null
    private var cycleCountPreference: Any? = null
    private var todayChargePreference: Any? = null
    private var currentTempPreference: Any? = null
    private var daysToFullChargePreference: Any? = null
    private var batteryFragment: Any? = null
    private var chargeCountCallbacks = emptyList<Method>()

    @SuppressLint("StaticFieldLeak")
    private var batteryContext: Context? = null

    override fun init() {
        hookPreferenceRemoval()
        hookChargeProtectFragment()
        hookChargeProtectHandler()
    }

    private fun hookPreferenceRemoval() {
        val preferenceGroupClass = findClassIfExists("androidx.preference.PreferenceGroup")
        val preferenceClass = findClassIfExists("androidx.preference.Preference")
        if (preferenceGroupClass == null || preferenceClass == null) return

        runCatching {
            preferenceGroupClass.interceptHookMethod(
                "removePreference",
                preferenceClass
            ) { chain ->
                val preference = chain.getArg(0)
                val key = runCatching {
                    preference?.callMethod(METHOD_GET_KEY) as? String
                }.getOrNull()
                if (key != null && key in keepPreferenceKeys) {
                    false
                } else {
                    chain.proceed()
                }
            }
        }.onFailure {
            XposedLog.e(TAG, packageName, "Failed to hook PreferenceGroup.removePreference(Preference)", it)
        }
    }

    private fun hookChargeProtectFragment() {
        val fragmentClass = findClassIfExists(CHARGE_PROTECT_FRAGMENT_CLASS) ?: return
        val preferenceClass = findClassIfExists("androidx.preference.Preference")

        // 页面销毁时只释放本页的观察器，热重载时使全部旧回调失效。
        registerHotReloadCleanup {
            pageAccess = null
            clearCapturedPreferences()
        }
        if (fragmentClass.declaredMethods.any { it.name == "onDestroy" && it.parameterCount == 0 }) {
            runCatching {
                fragmentClass.interceptHookMethod("onDestroy") { chain ->
                    if (batteryFragment === chain.thisObject) clearCapturedPreferences()
                    chain.proceed()
                }
                // 只在能拦截销毁且具备完整可见性接口时使用定时更新。
                if (android.os.Build.VERSION.SDK_INT >= 37) pageAccess = PageAccess(fragmentClass)
            }.onFailure { debugCallbackError("Release battery preferences", it) }
        }

        runCatching {
            fragmentClass.interceptHookMethod("onCreatePreferences", Bundle::class.java, String::class.java) { chain ->
                clearCapturedPreferences()
                val result = chain.proceed()
                if (BuildConfig.DEBUG) android.util.Log.i("HCTargetPath", "BATTERY_PAGE_V4")
                captureBatteryPreferences(chain.thisObject)
                refreshDynamicBatteryRows()
                result
            }
        }.onFailure {
            XposedLog.e(TAG,
                packageName, "Failed to hook $CHARGE_PROTECT_FRAGMENT_CLASS#onCreatePreferences", it)
        }

        if (preferenceClass != null) {
            runCatching {
                fragmentClass.interceptHookMethod(
                    "onPreferenceChange",
                    preferenceClass,
                    Any::class.java
                ) { chain ->
                    val result = chain.proceed()
                    refreshDynamicBatteryRows()
                    result
                }
            }.onFailure {
                XposedLog.e(
                    TAG,
                    packageName,
                    "Failed to hook $CHARGE_PROTECT_FRAGMENT_CLASS#onPreferenceChange",
                    it
                )
            }

            runCatching {
                fragmentClass.interceptHookMethod(
                    "onPreferenceClick",
                    preferenceClass
                ) { chain ->
                    val pref = chain.getArg(0)
                    val key = runCatching { pref?.callMethod(METHOD_GET_KEY) as? String }.getOrNull()
                    if (key == DAYS_TO_FULL_CHARGE_KEY) {
                        showScheduleFullChargeDialog(chain.thisObject)
                        true
                    } else {
                        chain.proceed()
                    }
                }
            }.onFailure {
                XposedLog.e(
                    TAG,
                    packageName,
                    "Failed to hook $CHARGE_PROTECT_FRAGMENT_CLASS#onPreferenceClick",
                    it
                )
            }

            runCatching {
                fragmentClass.interceptHookMethod(
                    "onPreferenceTreeClick",
                    preferenceClass
                ) { chain ->
                    val pref = chain.getArg(0)
                    val key = runCatching { pref?.callMethod(METHOD_GET_KEY) as? String }.getOrNull()
                    if (key == DAYS_TO_FULL_CHARGE_KEY) {
                        showScheduleFullChargeDialog(chain.thisObject)
                        true
                    } else {
                        chain.proceed()
                    }
                }
            }.onFailure {
                XposedLog.e(
                    TAG,
                    packageName,
                    "Failed to hook $CHARGE_PROTECT_FRAGMENT_CLASS#onPreferenceTreeClick",
                    it
                )
            }
        }
    }

    private fun hookChargeProtectHandler() {
        val handlerClass = chargeHandlerClass ?: return

        runCatching {
            val refresh = ChargeInfoRefresh(handlerClass, chargeCountCallbacks)
            handlerClass.interceptHookMethod("handleMessage", Message::class.java) { chain ->
                val result = chain.proceed()
                val handler = chain.thisObject ?: return@interceptHookMethod result
                val message = chain.getArg(0) as? Message ?: return@interceptHookMethod result
                val fragment = batteryFragment ?: return@interceptHookMethod result
                if (!refresh.isCurrent(handler, fragment)) return@interceptHookMethod result
                if (runCatching { fragment.callMethod("getActivity") }.getOrNull() == null) {
                    return@interceptHookMethod result
                }
                runCatching {
                    // The ROM populates either dates/cycles or temperature/count. We keep
                    // both sets of rows, so fill only what the original handler left blank.
                    refresh.fillMissing(handler, message.what, message.obj,
                        showTemperature = { label ->
                            if (isEmptyRow(currentTempPreference)) setPreferenceText(currentTempPreference, label)
                        },
                        needsChargeCount = { isEmptyRow(todayChargePreference) }
                    )
                }.onFailure {
                    XposedLog.e(TAG, packageName, "Failed to populate retained charge rows", it)
                }
                if (message.what == 1 || message.what == 2) {
                    refreshDynamicBatteryRows()
                }
                result
            }
        }.onFailure {
            XposedLog.e(TAG,
                packageName, "Failed to hook ${handlerClass.name}#handleMessage", it)
        }
    }

    private fun isEmptyRow(preference: Any?): Boolean {
        if (preference == null) return false
        return runCatching {
            (preference.callMethod(METHOD_GET_TEXT) as? CharSequence).isNullOrBlank()
        }.getOrDefault(false)
    }

    private fun captureBatteryPreferences(fragment: Any?) {
        if (fragment == null) {
            clearCapturedPreferences()
            return
        }

        batteryFragment = fragment
        batteryContext = runCatching {
            fragment.callMethod("getContext") as? Context
        }.getOrNull() ?: runCatching {
            fragment.callMethod("requireContext") as? Context
        }.getOrNull()
        val findPreferenceByKey: (String) -> Any? = { key ->
            runCatching {
                fragment.callMethod(METHOD_FIND_PREFERENCE, key)
            }.getOrNull()
        }

        batteryInfoCategory = findPreferenceByKey("preference_key_category_battery_info")
        batteryHealthPreference = findPreferenceByKey(BATTERY_HEALTH_KEY)
        productionDatePreference = findPreferenceByKey(PRODUCTION_DATE_KEY)
        firstUseDatePreference = findPreferenceByKey(FIRST_USE_DATE_KEY)
        cycleCountPreference = findPreferenceByKey(CYCLE_COUNT_KEY)
        todayChargePreference = findPreferenceByKey(TODAY_CHARGE_KEY)
        currentTempPreference = findPreferenceByKey(CURRENT_TEMP_KEY)
        designCapacityPreference = findPreferenceByKey(DESIGN_CAPACITY_KEY)
        fullCapacityPreference = findPreferenceByKey(FULL_CAPACITY_KEY)
        maxCapacityPreference = findPreferenceByKey(MAX_CAPACITY_KEY)
        voltagePreference = findPreferenceByKey(VOLTAGE_KEY)
        technologyPreference = findPreferenceByKey(TECHNOLOGY_KEY)
        statusPreference = findPreferenceByKey(STATUS_KEY)
        currentNowPreference = findPreferenceByKey(CURRENT_NOW_KEY)
        capacityLevelPreference = findPreferenceByKey(CAPACITY_LEVEL_KEY)
        timeToFullPreference = findPreferenceByKey(TIME_TO_FULL_KEY)
        daysToFullChargePreference = findPreferenceByKey(DAYS_TO_FULL_CHARGE_KEY)
    }

    private fun newBatteryRow(context: Context, key: String): Any? {
        val cls = findClassIfExists("miuix.preference.TextPreference") ?: return null
        val row = runCatching { newInstance(cls, context) }
            .recoverCatching { newInstance(cls, context, null) }
            .getOrElse {
                XposedLog.e(TAG, packageName, "Unable to create TextPreference for $key", it)
                return null
            }
        runCatching { row.callMethod(METHOD_SET_KEY, key) }
        return row
    }

    private fun updateOrEnsurePref(
        existing: Any?,
        category: Any,
        context: Context,
        key: String,
        title: String,
        order: Int
    ): Any? {
        val row = existing ?: newBatteryRow(context, key) ?: return null
        val schedule = key == DAYS_TO_FULL_CHARGE_KEY
        runCatching { row.callMethod(METHOD_SET_TITLE, title) }
        runCatching { row.callMethod(METHOD_SET_ORDER, order) }
        if (existing == null || schedule) {
            runCatching { row.callMethod(METHOD_SET_CLICKABLE, schedule) }
            runCatching { row.callMethod(METHOD_SET_TOUCH_ANIM, schedule) }
        }
        if (schedule) {
            runCatching { row.callMethod(METHOD_SET_SELECTABLE, true) }
            runCatching { row.callMethod(METHOD_SET_SHOW_RIGHT_ARROW, true) }
            batteryFragment?.let { owner ->
                runCatching { row.callMethod(METHOD_SET_ON_PREF_CLICK, owner) }
            }
        }
        if (existing == null) {
            runCatching { category.callMethod(METHOD_ADD_PREFERENCE, row) }.onFailure {
                XposedLog.e(TAG, packageName, "Failed to add dynamic preference $key", it)
                return null
            }
        }
        return row
    }

    private fun setPrefOrder(pref: Any?, order: Int) {
        if (pref != null) {
            runCatching { pref.callMethod(METHOD_SET_ORDER, order) }
        }
    }

    private fun ensureDynamicBatteryPreferences(modRes: Resources) {
        val category = batteryInfoCategory ?: return
        val context = batteryContext ?: return

        // Titles, order and listeners belong to the screen. Telemetry still refreshes every time.
        val configuration = modRes.configuration
        if (rowConfiguration == configuration) return

        designCapacityPreference = updateOrEnsurePref(
            designCapacityPreference, category, context, DESIGN_CAPACITY_KEY,
            modRes.getString(R.string.security_center_battery_design_capacity), 10
        )
        fullCapacityPreference = updateOrEnsurePref(
            fullCapacityPreference, category, context, FULL_CAPACITY_KEY,
            modRes.getString(R.string.security_center_battery_full_capacity), 20
        )
        maxCapacityPreference = updateOrEnsurePref(
            maxCapacityPreference, category, context, MAX_CAPACITY_KEY,
            modRes.getString(R.string.security_center_battery_max_capacity), 30
        )
        cycleCountPreference = updateOrEnsurePref(
            cycleCountPreference, category, context, CYCLE_COUNT_KEY,
            modRes.getString(R.string.security_center_battery_cycle_count), 40
        )
        statusPreference = updateOrEnsurePref(
            statusPreference, category, context, STATUS_KEY,
            modRes.getString(R.string.security_center_battery_status), 50
        )
        currentNowPreference = updateOrEnsurePref(
            currentNowPreference, category, context, CURRENT_NOW_KEY,
            modRes.getString(R.string.security_center_battery_current_now), 60
        )
        voltagePreference = updateOrEnsurePref(
            voltagePreference, category, context, VOLTAGE_KEY,
            modRes.getString(R.string.security_center_battery_voltage), 70
        )
        timeToFullPreference = updateOrEnsurePref(
            timeToFullPreference, category, context, TIME_TO_FULL_KEY,
            modRes.getString(R.string.security_center_battery_time_to_full), 90
        )
        capacityLevelPreference = updateOrEnsurePref(
            capacityLevelPreference, category, context, CAPACITY_LEVEL_KEY,
            modRes.getString(R.string.security_center_battery_capacity_level), 100
        )
        technologyPreference = updateOrEnsurePref(
            technologyPreference, category, context, TECHNOLOGY_KEY,
            modRes.getString(R.string.security_center_battery_technology), 110
        )
        daysToFullChargePreference = updateOrEnsurePref(
            daysToFullChargePreference, category, context, DAYS_TO_FULL_CHARGE_KEY,
            modRes.getString(R.string.security_center_battery_days_to_full_charge), 150
        )

        setPrefOrder(currentTempPreference, 80)
        setPrefOrder(todayChargePreference, 120)
        setPrefOrder(firstUseDatePreference, 130)
        setPrefOrder(productionDatePreference, 140)

        // A failed insertion must still be retried on the next handler update.
        rowConfiguration = if (designCapacityPreference != null && fullCapacityPreference != null &&
            maxCapacityPreference != null && cycleCountPreference != null && statusPreference != null &&
            currentNowPreference != null && voltagePreference != null && timeToFullPreference != null &&
            capacityLevelPreference != null && technologyPreference != null && daysToFullChargePreference != null
        ) Configuration(configuration) else null
    }

    private fun refreshDynamicBatteryRows() {
        val context = batteryContext ?: return
        val modRes = AppsTool.getModuleRes(context)

        ensureDynamicBatteryPreferences(modRes)

        val batteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val batteryManager = runCatching {
            context.getSystemService(BatteryManager::class.java)
        }.getOrNull()

        updateDatePreference(
            productionDatePreference,
            resolveBatteryDateText(
                officialMethod = manufacturingDateMethod,
                fallbackProperty = BATTERY_PROPERTY_MANUFACTURING_DATE,
                batteryManager = batteryManager,
                label = "production"
            )
        )

        updateDatePreference(
            firstUseDatePreference,
            resolveBatteryDateText(
                officialMethod = firstUsageDateMethod,
                fallbackProperty = BATTERY_PROPERTY_FIRST_USAGE_DATE,
                batteryManager = batteryManager,
                label = "first use"
            )
        )

        val rawDesignCapacity = readRawCapacity(designCapacityMethod, DESIGN_CAPACITY_PATHS)
        val rawFullCapacity = readRawCapacity(fullCapacityMethod, FULL_CAPACITY_PATHS)

        setPreferenceText(
            designCapacityPreference,
            formatCapacityText(rawDesignCapacity, modRes)
        )

        setPreferenceText(
            fullCapacityPreference,
            formatCapacityText(rawFullCapacity, modRes)
        )

        val ratio = capacityPercent(rawDesignCapacity, rawFullCapacity)
        // Only consult sysfs if a row needs the fallback. Never reuse telemetry across refreshes.
        val fallbackSoh = if (ratio == null) readFirstNumber(SOH_PATHS, maximum = 100) else null
        val maxCapacity = ratio ?: fallbackSoh
        setPreferenceText(maxCapacityPreference, maxCapacity?.let { "$it%" } ?: CAPACITY_EMPTY_TEXT)

        val cycleCountText = resolveCycleCountText(batteryIntent)
        setPreferenceText(cycleCountPreference, cycleCountText)

        updateBatteryHealthText(ratio, fallbackSoh)

        showReading(voltagePreference, resolveVoltageText(batteryIntent))

        setPreferenceText(
            technologyPreference,
            resolveTechnologyText(batteryIntent)
        )

        setPreferenceText(
            statusPreference,
            resolveStatusText(batteryIntent, modRes)
        )

        // 旧版没有可用窗口时仍使用原来的单次刷新。
        if (currentNowPreference != null && !ensureCurrentUpdates(batteryManager)) {
            showReading(currentNowPreference, resolveCurrentNowText(batteryManager))
        }

        setPreferenceText(
            capacityLevelPreference,
            resolveCapacityLevelText(batteryIntent, modRes)
        )

        setPreferenceText(
            timeToFullPreference,
            resolveTimeToFullText(batteryManager)
        )

        val daysToFullText = if (isAlwaysProtectMode(context)) {
            resolveDaysToFullChargeText(context, modRes)
        } else {
            null
        }
        updateDatePreference(daysToFullChargePreference, daysToFullText)
    }

    private fun isAlwaysProtectMode(context: Context): Boolean {
        return runCatching {
            android.provider.Settings.Secure.getInt(
                context.contentResolver,
                BATTERY_PROTECT_MODE_KEY,
                0
            ) == PROTECT_MODE_ALWAYS
        }.getOrDefault(false)
    }

    private fun isNextFullChargeScheduled(context: Context): Boolean {
        val lastFullyChargeTime = runCatching {
            android.provider.Settings.Secure.getLong(
                context.contentResolver,
                BATTERY_LAST_FULLY_CHARGE_TIME_KEY,
                0L
            )
        }.getOrDefault(0L)
        if (lastFullyChargeTime <= 0L) return true
        val nextFullyChargeTime = lastFullyChargeTime + FULL_CHARGE_CYCLE_MS
        val remainingMs = nextFullyChargeTime - System.currentTimeMillis()
        return remainingMs <= 0L
    }

    private fun resolveDaysToFullChargeText(context: Context, modRes: Resources): String {
        val lastFullyChargeTime = runCatching {
            android.provider.Settings.Secure.getLong(
                context.contentResolver,
                BATTERY_LAST_FULLY_CHARGE_TIME_KEY,
                0L
            )
        }.getOrDefault(0L)

        if (lastFullyChargeTime <= 0L) {
            return modRes.getString(R.string.security_center_battery_days_ready)
        }

        val nextFullyChargeTime = lastFullyChargeTime + FULL_CHARGE_CYCLE_MS
        val remainingMs = nextFullyChargeTime - System.currentTimeMillis()

        return if (remainingMs <= 0L) {
            modRes.getString(R.string.security_center_battery_days_ready)
        } else {
            val days = remainingMs / ONE_DAY_MS
            if (days > 0L) {
                modRes.getString(R.string.security_center_battery_days_format, days)
            } else {
                modRes.getString(R.string.security_center_battery_days_less_than_one)
            }
        }
    }

    private fun showScheduleFullChargeDialog(fragment: Any?) {
        val targetFragment = fragment ?: batteryFragment
        val context = runCatching {
            targetFragment?.callMethod("getContext") as? Context
        }.getOrNull() ?: runCatching {
            targetFragment?.callMethod("requireContext") as? Context
        }.getOrNull() ?: batteryContext ?: return

        val activity = runCatching {
            targetFragment?.callMethod("getActivity") as? Activity
        }.getOrNull() ?: runCatching {
            targetFragment?.callMethod("requireActivity") as? Activity
        }.getOrNull() ?: (context as? Activity) ?: return

        val modRes = AppsTool.getModuleRes(context)
        val isScheduled = isNextFullChargeScheduled(context)

        val title = if (isScheduled) {
            modRes.getString(R.string.security_center_battery_dialog_cancel_title)
        } else {
            modRes.getString(R.string.security_center_battery_dialog_schedule_title)
        }

        val message = if (isScheduled) {
            modRes.getString(R.string.security_center_battery_dialog_cancel_message)
        } else {
            modRes.getString(R.string.security_center_battery_dialog_schedule_message)
        }

        val positiveBtnText = if (isScheduled) {
            modRes.getString(R.string.security_center_battery_dialog_cancel_confirm)
        } else {
            modRes.getString(R.string.security_center_battery_dialog_schedule_confirm)
        }

        val negativeBtnText = modRes.getString(R.string.security_center_battery_dialog_dismiss)

        val positiveClickListener = DialogInterface.OnClickListener { _, _ ->
            if (isScheduled) {
                android.provider.Settings.Secure.putLong(
                    context.contentResolver,
                    BATTERY_LAST_FULLY_CHARGE_TIME_KEY,
                    System.currentTimeMillis()
                )
                Toast.makeText(
                    context,
                    modRes.getString(R.string.security_center_battery_toast_cancelled),
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                android.provider.Settings.Secure.putLong(
                    context.contentResolver,
                    BATTERY_LAST_FULLY_CHARGE_TIME_KEY,
                    1L
                )
                Toast.makeText(
                    context,
                    modRes.getString(R.string.security_center_battery_toast_scheduled),
                    Toast.LENGTH_SHORT
                ).show()
            }
            refreshDynamicBatteryRows()
        }

        val miuixBuilderClass = findClassIfExists("miuix.appcompat.app.AlertDialog\$Builder")
        if (miuixBuilderClass != null) {
            val shown = runCatching {
                val builder = miuixBuilderClass.getConstructor(Context::class.java).newInstance(activity)
                builder.callMethod("setTitle", title as CharSequence)
                builder.callMethod("setMessage", message as CharSequence)
                builder.callMethod("setPositiveButton", positiveBtnText as CharSequence, positiveClickListener)
                builder.callMethod("setNegativeButton", negativeBtnText as CharSequence, null as DialogInterface.OnClickListener?)
                builder.callMethod("show")
                true
            }.getOrDefault(false)
            if (shown) return
        }

        runCatching {
            android.app.AlertDialog.Builder(activity)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(positiveBtnText, positiveClickListener)
                .setNegativeButton(negativeBtnText, null)
                .show()
        }.onFailure {
            XposedLog.e(TAG, packageName, "Failed to create AlertDialog", it)
        }
    }

    private fun resolveBatteryDateText(
        officialMethod: Method?,
        fallbackProperty: Int,
        batteryManager: BatteryManager?,
        label: String
    ): String? {
        val officialCandidate = (callDexKitStaticValue(officialMethod) as? String)?.trim()
        val officialFormatted = formatBatteryDateCandidate(officialCandidate)
        if (!officialFormatted.isNullOrBlank()) return officialFormatted

        val fallbackSeconds = readBatteryManagerDateSeconds(batteryManager, fallbackProperty)
        val fallbackCandidate = fallbackSeconds?.let { secondsToYyyyMMdd(it) }
        val fallbackFormatted = formatBatteryDateCandidate(fallbackCandidate)
        if (!fallbackFormatted.isNullOrBlank()) return fallbackFormatted

        val rawSysfsCandidate = readDateFromSysfs(label)
        return formatBatteryDateCandidate(rawSysfsCandidate)
    }

    private fun formatBatteryDateCandidate(candidate: String?): String? {
        val value = candidate?.trim()
        if (
            value == null ||
            value.length != 8 ||
            !value.all { it in '0'..'9' } ||
            value == "00000000" ||
            value == "99999999"
        ) {
            return null
        }

        return try {
            val parser = SimpleDateFormat(BATTERY_DATE_FORMAT, Locale.US).apply {
                isLenient = false
            }
            val parsed = parser.parse(value)
            if (parsed != null) {
                val pattern = android.text.format.DateFormat.getBestDateTimePattern(
                    Locale.getDefault(),
                    "yMMM"
                )
                SimpleDateFormat(pattern, Locale.getDefault()).format(parsed).takeIf { it.isNotBlank() }
            } else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun readBatteryManagerDateSeconds(batteryManager: BatteryManager?, propertyId: Int): Long? =
        runCatching { batteryManager?.getLongProperty(propertyId)?.takeIf { it > 0 } }.getOrNull()

    private fun secondsToYyyyMMdd(seconds: Long): String? {
        if (seconds <= 0) {
            return null
        }
        return try {
            SimpleDateFormat(BATTERY_DATE_FORMAT, Locale.US).format(Date(seconds * 1000L))
        } catch (_: Throwable) {
            null
        }
    }

    private fun readRawCapacity(
        method: Method?,
        sysfsPaths: List<String>
    ): Long? {
        val rawCapacity = when (val value = callDexKitStaticValue(method)) {
            is Number -> value.toLong()
            is String -> value.toLongOrNull()
            else -> null
        }
        return rawCapacity?.takeIf { it > 0 } ?: readFirstNumber(sysfsPaths)?.toLong()
    }

    private fun formatCapacityText(rawCapacity: Long?, modRes: Resources): String {
        return if (rawCapacity != null && rawCapacity > 0) {
            modRes.getString(
                R.string.security_center_battery_capacity_format,
                rawCapacity / 1000L
            )
        } else {
            CAPACITY_EMPTY_TEXT
        }
    }

    private fun capacityPercent(design: Long?, full: Long?): Int? {
        if (design == null || full == null || design <= 0 || full <= 0) return null
        return kotlin.math.round(full.toDouble() / design * 100.0).toInt().coerceAtMost(100)
    }

    private fun resolveVoltageText(batteryIntent: Intent?): String {
        var voltage = batteryIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: -1
        if (voltage <= 0) {
            voltage = readFirstNumber(VOLTAGE_PATHS)?.let { if (it > 100000) it / 1000 else it } ?: -1
        }
        return if (voltage > 0) "$voltage mV" else CAPACITY_EMPTY_TEXT
    }

    private fun resolveTechnologyText(batteryIntent: Intent?): String {
        val tech = batteryIntent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)
        if (!tech.isNullOrBlank()) {
            return tech
        }
        val sysfsTech = readFirstLine("$BATTERY_SYSFS_DIR/technology")
            ?: readFirstLine("$BATTERY_BMS_SYSFS_DIR/technology")
        return if (!sysfsTech.isNullOrBlank()) sysfsTech.trim() else "Li-poly"
    }

    private fun resolveStatusText(batteryIntent: Intent?, modRes: Resources): String {
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        return when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING -> modRes.getString(R.string.security_center_battery_status_charging)
            BatteryManager.BATTERY_STATUS_DISCHARGING -> modRes.getString(R.string.security_center_battery_status_discharging)
            BatteryManager.BATTERY_STATUS_FULL -> modRes.getString(R.string.security_center_battery_status_full)
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> modRes.getString(R.string.security_center_battery_status_not_charging)
            else -> {
                val sysfsStatus = readFirstLine("$BATTERY_SYSFS_DIR/status")
                    ?: readFirstLine("$BATTERY_BMS_SYSFS_DIR/status")
                if (!sysfsStatus.isNullOrBlank()) sysfsStatus.trim() else "Discharging"
            }
        }
    }

    // 一代挂钩只校验一次公开签名，采样期间不重复按名字查找方法。
    private class PageAccess(type: Class<*>) {
        val activity = type.getMethod("getActivity")
        val view = type.getMethod("getView")
        val resumed = type.getMethod("isResumed")

        init {
            check(Activity::class.java.isAssignableFrom(activity.returnType))
            check(android.view.View::class.java.isAssignableFrom(view.returnType))
            check(resumed.returnType == Boolean::class.javaPrimitiveType)
        }
    }

    @Volatile private var pageAccess: PageAccess? = null
    private var currentUpdates: ChargeCurrentUpdates? = null

    private fun showReading(row: Any?, value: String) {
        if (row == null) return
        if (runCatching { row.callMethod(METHOD_GET_TEXT)?.toString() }.getOrNull() != value) {
            setPreferenceText(row, value)
        }
    }

    @Synchronized
    private fun ensureCurrentUpdates(manager: BatteryManager?): Boolean {
        val access = pageAccess ?: return false
        if (currentUpdates != null) return true
        val fragment = batteryFragment ?: return false
        val activity = runCatching { access.activity.invoke(fragment) as? Activity }.getOrNull() ?: return false
        if (activity.isFinishing || activity.isDestroyed) return false
        var firstSample = true
        var firstVoltage = true
        val updates = ChargeCurrentUpdates(
            window = activity.window?.decorView ?: return false,
            visible = {
                val view = access.view.invoke(fragment) as? android.view.View
                batteryFragment === fragment && currentNowPreference != null &&
                    !activity.isFinishing && !activity.isDestroyed &&
                    view != null && view.isAttachedToWindow && view.isShown &&
                    access.resumed.invoke(fragment) == true
            },
            read = { resolveCurrentNowText(manager) },
            display = {
                if (batteryFragment === fragment) {
                    showReading(currentNowPreference, it)
                    if (BuildConfig.DEBUG && firstSample) {
                        firstSample = false
                        android.util.Log.i("HCTargetPath", "BATTERY_SAMPLE_V4")
                    }
                }
            },
            displayVoltage = {
                if (batteryFragment === fragment) {
                    showReading(voltagePreference, "$it mV")
                    if (BuildConfig.DEBUG && firstVoltage) {
                        firstVoltage = false
                        android.util.Log.i("HCTargetPath", "BATTERY_VOLTAGE_V4")
                    }
                }
            }
        )
        return runCatching {
            updates.start()
            currentUpdates = updates
            if (BuildConfig.DEBUG) android.util.Log.i("HCTargetPath", "BATTERY_BOUND_V4")
            true
        }.getOrElse {
            updates.close()
            false
        }
    }

    private fun resolveCurrentNowText(batteryManager: BatteryManager?): String {
        val microamps = try {
            batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        } catch (_: Throwable) {
            null
        }
        // Android reports signed µA even near zero. Do not replace a valid zero at full charge.
        if (microamps != null && microamps != Int.MIN_VALUE) {
            if (microamps in -9999..9999 && microamps % 1000 != 0) {
                val value = java.math.BigDecimal.valueOf(microamps.toLong(), 3).stripTrailingZeros()
                return "${value.toPlainString()} mA"
            }
            return "${microamps / 1000} mA"
        }
        // Preserve the existing device-specific fallback for unlabelled vendor nodes.
        fun readCurrent(dir: String) = readFirstLine("$dir/current_now")
            ?.trim()?.toIntOrNull()?.takeUnless { it == Int.MIN_VALUE }
        val current = readCurrent(BATTERY_SYSFS_DIR) ?: readCurrent(BATTERY_BMS_SYSFS_DIR)
            ?: return CAPACITY_EMPTY_TEXT
        val currentMa = if (abs(current) >= 10000) current / 1000 else current
        return "$currentMa mA"
    }

    private fun resolveCapacityLevelText(batteryIntent: Intent?, modRes: Resources): String {
        val sysfsLevel = readFirstLine("$BATTERY_SYSFS_DIR/capacity_level")
            ?: readFirstLine("$BATTERY_BMS_SYSFS_DIR/capacity_level")
        if (!sysfsLevel.isNullOrBlank()) {
            return sysfsLevel.trim()
        }
        val health = batteryIntent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1
        return when (health) {
            BatteryManager.BATTERY_HEALTH_GOOD -> modRes.getString(R.string.security_center_battery_health_good)
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> modRes.getString(R.string.security_center_battery_health_overheat)
            BatteryManager.BATTERY_HEALTH_DEAD -> modRes.getString(R.string.security_center_battery_health_dead)
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> modRes.getString(R.string.security_center_battery_health_over_voltage)
            BatteryManager.BATTERY_HEALTH_COLD -> modRes.getString(R.string.security_center_battery_health_cold)
            else -> "Normal"
        }
    }

    private fun resolveTimeToFullText(batteryManager: BatteryManager?): String {
        val remainingMs = try {
            batteryManager?.computeChargeTimeRemaining()
        } catch (_: Throwable) {
            null
        } ?: -1L

        if (remainingMs > 0) {
            val minutes = remainingMs / 60000L
            return "$minutes min"
        }
        return "0 min"
    }

    private fun setPreferenceText(preference: Any?, text: String) {
        if (preference == null) {
            return
        }

        runCatching {
            preference.callMethod(METHOD_SET_TEXT, text)
        }.onFailure {
            XposedLog.e(TAG, packageName, "Failed to set text for ${preference.javaClass.name}", it)
        }
    }

    private fun updateDatePreference(preference: Any?, text: String?) {
        if (preference == null) {
            return
        }

        runCatching {
            preference.callMethod(METHOD_SET_VISIBLE, !text.isNullOrBlank())
        }.onFailure {
            XposedLog.e(
                TAG,
                packageName,
                "Failed to set visibility=${!text.isNullOrBlank()} for ${preference.javaClass.name}",
                it
            )
        }
        text?.let { setPreferenceText(preference, it) }
    }

    private fun callDexKitStaticValue(method: Method?): Any? {
        if (method == null) return null
        return try {
            method.invoke(null)
        } catch (_: Throwable) {
            null
        }
    }

    private fun readDateFromSysfs(label: String): String? {
        val candidates = when (label) {
            "production" -> PRODUCTION_DATE_PATHS
            "first use" -> FIRST_USE_DATE_PATHS
            else -> emptyList()
        }

        for (path in candidates) {
            val value = readFirstLine(path)
            if (!value.isNullOrBlank()) {
                return value.trim()
            }
        }
        return null
    }

    private fun readFirstNumber(paths: List<String>, minimum: Int = 1, maximum: Int = Int.MAX_VALUE): Int? {
        for (path in paths) {
            val value = readFirstLine(path)?.trim()?.toIntOrNull() ?: continue
            if (value in minimum..maximum) return value
        }
        return null
    }

    private fun readFirstLine(path: String): String? {
        return try {
            val file = File(path)
            if (file.exists()) {
                file.bufferedReader().use { reader ->
                    reader.readLine()
                }
            } else null
        } catch (_: Throwable) {
            null
        }
    }

    @Synchronized
    private fun clearCapturedPreferences() {
        currentUpdates?.close()
        currentUpdates = null
        rowConfiguration = null
        batteryInfoCategory = null
        batteryHealthPreference = null
        productionDatePreference = null
        firstUseDatePreference = null
        designCapacityPreference = null
        fullCapacityPreference = null
        maxCapacityPreference = null
        voltagePreference = null
        technologyPreference = null
        statusPreference = null
        currentNowPreference = null
        capacityLevelPreference = null
        timeToFullPreference = null
        cycleCountPreference = null
        todayChargePreference = null
        currentTempPreference = null
        daysToFullChargePreference = null
        batteryFragment = null
        batteryContext = null
    }

    private fun resolveCycleCountText(batteryIntent: Intent?): String {
        // BatteryManager property 10 is state of health (%), never a cycle count.
        val count = readMiChargeCycleCount()
            ?: readIntentCycleCount(batteryIntent)
            ?: readFirstNumber(CYCLE_COUNT_PATHS, minimum = 0)
        return count?.toString() ?: CAPACITY_EMPTY_TEXT
    }

    private fun readMiChargeCycleCount(): Int? {
        return try {
            val miChargeClass = findClassIfExists("miui.util.IMiCharge")
            val instance = miChargeClass?.getMethod("getInstance")?.invoke(null)
            if (instance != null) {
                val raw = instance.javaClass.getMethod("getBatteryCycleCount").invoke(instance)
                when (raw) {
                    is Int -> if (raw >= 0) raw else null
                    is Number -> if (raw.toInt() >= 0) raw.toInt() else null
                    is String -> raw.trim().toIntOrNull()?.takeIf { it >= 0 }
                    null -> null
                    else -> null
                }
            } else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun readIntentCycleCount(batteryIntent: Intent?): Int? {
        if (batteryIntent == null) return null
        val c1 = batteryIntent.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1)
        if (c1 >= 0) return c1
        val c2 = batteryIntent.getIntExtra("cycle_count", -1)
        return if (c2 >= 0) c2 else null
    }

    private fun updateBatteryHealthText(ratio: Int?, fallbackSoh: Int?) {
        val pref = batteryHealthPreference ?: return
        val currentText = runCatching {
            pref.callMethod(METHOD_GET_TEXT)?.toString()?.trim()
        }.getOrNull()

        if (currentText.isNullOrBlank() || currentText.contains("null", ignoreCase = true) || currentText.contains(" %")) {
            val health = readMiChargeSoh()
                ?: (if (ratio == null) fallbackSoh else readFirstNumber(SOH_PATHS, maximum = 100))
                ?: ratio
            if (health != null && health in 1..100) setPreferenceText(pref, "$health%")
        }
    }

    private fun readMiChargeSoh(): Int? {
        return try {
            val miChargeClass = findClassIfExists("miui.util.IMiCharge")
            val instance = miChargeClass?.getMethod("getInstance")?.invoke(null)
            if (instance != null) {
                val soh = instance.javaClass.getMethod("getBatterySoh").invoke(instance)
                when (soh) {
                    is Int -> if (soh in 1..100) soh else null
                    is Number -> if (soh.toInt() in 1..100) soh.toInt() else null
                    is String -> soh.trim().toIntOrNull()?.takeIf { it in 1..100 }
                    null -> null
                    else -> null
                }
            } else null
        } catch (_: Throwable) {
            null
        }
    }
}
