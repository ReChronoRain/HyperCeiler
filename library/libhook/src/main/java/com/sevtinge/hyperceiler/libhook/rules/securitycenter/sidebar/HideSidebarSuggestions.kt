// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar

import android.os.Build
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.getHyperOSVersion
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import org.luckypray.dexkit.result.MethodData
import org.luckypray.dexkit.result.MethodDataList
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

class HideSidebarSuggestions : BaseHook() {
    companion object {
        const val KEY = "disable_security_center_sidebar_show_suggest"
        private const val ALL = "com.miui.dock.allapps."
        private const val BOX = "com.miui.gamebooster.windowmanager.newbox."
        private const val HEIGHT = "getDockAppsForNewDockHeight hadLoadFinished: "

        @JvmStatic
        fun supported(process: String?) = process == "com.miui.securitycenter:ui" &&
            Build.VERSION.SDK_INT >= 37 && getHyperOSVersion().toInt() == 4
    }

    private lateinit var origin: Field
    private lateinit var targets: List<Method>

    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        // 高度列表仅检查一个整数来源，真实图标列表还会读取用户编号，不能按字段顺序猜测。
        origin = optionalMember<Field>("SidebarAppOriginV1") { bridge ->
            val height = bridge.findMethod {
                matcher {
                    usingEqStrings("GDAppManager", HEIGHT)
                    paramCount = 0
                    returnType = "java.util.List"
                }
            }.singleOrNull() ?: return@optionalMember null
            height.usingFields.map { it.field }.distinctBy { it.descriptor }.singleOrNull { field ->
                field.descriptor.endsWith(":I") && field.readers.any {
                    it.name == "toString" && "AppInfo{uid=" in it.usingStrings && ", from='" in it.usingStrings
                }
            }
        } ?: return false
        if (origin.type != Int::class.javaPrimitiveType || !Modifier.isPublic(origin.modifiers) ||
            Modifier.isStatic(origin.modifiers)) return false

        targets = optionalMemberList<Method>("SidebarDisplayListsV1") { bridge ->
            // 只沿系统开关的调用关系找展示层。设置、统计、服务和缓存读写都不挂接。
            val reader = bridge.findMethod {
                matcher {
                    usingEqStrings("toolbox_show_recommend")
                    paramTypes("android.content.Context")
                    returnType = "boolean"
                    modifiers = Modifier.STATIC
                }
            }.singleOrNull() ?: return@optionalMemberList MethodDataList()
            resolve(reader) ?: MethodDataList()
        }
        if (targets.size != 4 || targets.distinct().size != 4) return false
        val (height, icons, model, group) = targets
        return height.declaringClass == icons.declaringClass && listOf(height, icons).all {
            it.parameterCount == 0 && it.returnType == List::class.java && !Modifier.isStatic(it.modifiers)
        } && model.parameterCount == 0 && model.returnType == origin.declaringClass &&
            Modifier.isPublic(model.modifiers) && !Modifier.isStatic(model.modifiers) &&
            group.declaringClass.name.startsWith(ALL) && group.isSynthetic && Modifier.isStatic(group.modifiers) &&
            group.returnType == Void.TYPE && group.parameterTypes.contentEquals(arrayOf(group.declaringClass, List::class.java))
    }

    private fun resolve(reader: MethodData): MethodDataList? {
        val uses = reader.callers.distinctBy { it.descriptor }
        val lists = uses.filter { it.descriptor.endsWith("()Ljava/util/List;") }
        val height = lists.singleOrNull { HEIGHT in it.usingStrings && "GDAppManager" in it.usingStrings } ?: return null
        val icons = lists.singleOrNull {
            it.declaredClass?.name == height.declaredClass?.name &&
                "cache.dock_app_list" in it.usingStrings && "pkg_icon://" in it.usingStrings
        } ?: return null
        if (height.callers.isEmpty() || height.callers.any {
                it.declaredClass?.name?.startsWith(BOX) != true &&
                    !it.descriptor.contains("Lcom/miui/gamebooster/windowmanager/newbox/TurboLayout;")
            }) return null
        if (icons.callers.isEmpty() || icons.callers.any { it.declaredClass?.name?.startsWith(BOX) != true }) return null
        val info = origin.declaringClass.name.replace('.', '/')
        val row = height.invokes.singleOrNull { it.descriptor.endsWith("-><init>(L$info;)V") } ?: return null
        if (icons.invokes.none { it.descriptor == row.descriptor }) return null
        val model = row.declaredClass?.methods?.singleOrNull {
            it.descriptor.endsWith("()L$info;") && it.opNames == listOf("iget-object", "return-object")
        } ?: return null

        val loader = uses.singleOrNull {
            it.declaredClass?.name?.startsWith(ALL) == true && it.name == "invokeSuspend" &&
                "loadContent: allAppList size = " in it.usingStrings && "loadContent: shortcutList size = " in it.usingStrings
        } ?: return null
        // 三个分组中，只有推荐组不参与搜索。确认其展示、加载、编辑引用及配对的唯一写入口。
        val methods = loader.invokes.distinctBy { it.descriptor }
        val sections = methods.filter {
            it.declaredClass?.name?.startsWith(ALL) == true && Modifier.isStatic(it.modifiers) &&
                it.descriptor.endsWith("(" + it.declaredClass?.descriptor + ")Ljava/util/List;") &&
                it.opNames == listOf("iget-object", "return-object")
        }
        if (sections.size != 3) return null
        val calls = sections.associateWith { getter -> getter.callers.distinctBy { it.descriptor } }
        val section = sections.singleOrNull { calls.getValue(it).size == 3 } ?: return null
        val peers = sections.filterNot { it === section }
        val callers = calls.getValue(section)
        if (peers.any { calls.getValue(it).size != 5 || !calls.getValue(it).containsAll(callers) } ||
            callers.none { "AppsViewModel" in it.usingStrings && "buildContent: app = " in it.usingStrings }) return null
        val field = section.usingFields.singleOrNull()?.field ?: return null
        val write = methods.singleOrNull {
            it.declaredClass?.name == section.declaredClass?.name && it.opNames == listOf("iput-object", "return-void") &&
                it.usingFields.singleOrNull()?.field?.descriptor == field.descriptor &&
                it.callers.distinctBy { c -> c.descriptor }.singleOrNull()?.descriptor == loader.descriptor
        } ?: return null
        return MethodDataList(listOf(height, icons, model, write))
    }

    override fun init() {
        val (height, icons, model, group) = targets
        // 高度和内容必须成对安装，任何一个入口不可用时撤销本次注册。
        val undo = ArrayList<() -> Unit>(2)
        try {
            for (target in listOf(height, icons)) {
                val handle = checkNotNull(target.createHook {
                    after { param ->
                        val input = param.result as? List<*> ?: return@after
                        val filtered = withoutSuggestions(input, model)
                        if (filtered !== input) param.result = filtered
                    }
                })
                undo.add { handle.unhook() }
            }
            checkNotNull(group.createHook {
                before { param ->
                    // 仅给展开页的临时推荐分组传空列表，标题和分隔由原生布局计算。
                    if (param.args[1] is List<*>) param.args[1] = emptyList<Any>()
                }
            })
        } catch (failure: Throwable) {
            for (remove in undo.asReversed()) {
                try { remove() } catch (rollback: Throwable) { failure.addSuppressed(rollback) }
            }
            throw failure
        }
    }

    private fun withoutSuggestions(input: List<*>, model: Method): List<*> {
        var result: ArrayList<Any?>? = null
        try {
            for ((index, row) in input.withIndex()) {
                // 缓存占位行不含来源，保持原样。只看来源数字，不取应用名、图标或其他字段。
                val item = if (row?.javaClass == model.declaringClass) model.invoke(row) else null
                if (item?.javaClass == origin.declaringClass && origin.getInt(item) != 0) {
                    if (result == null) result = ArrayList(input.subList(0, index))
                } else {
                    result?.add(row)
                }
            }
        } catch (_: ReflectiveOperationException) {
            return input
        } catch (_: RuntimeException) {
            return input
        }
        return result ?: input
    }
}
