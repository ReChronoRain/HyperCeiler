// SPDX-License-Identifier: AGPL-3.0-or-later
import android.widget.TextView
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.rules.fileexplorer.SelectName
import com.sevtinge.hyperceiler.libhook.rules.screenshot.DeviceShellCustomize
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.Param
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.afterHooks

open class FileListItem(private val mFileNameTextView: TextView?) {
    fun onFinishInflate() {}
}
class InheritedLabel(label: TextView) : FileListItem(label)
open class FileGridItem(private val mFileNameTextView: TextView) {
    fun onFinishInflate() {}
}
class FileGridItemWithFav(label: TextView) : FileGridItem(label)
class DocsGridItemWithFav(private val mFileNameTextView: TextView) {
    fun onFinishInflate() {}
}
class ListItemView(private val mFileName: TextView?) {
    fun onFinishInflate() {}
}
class GridItemView(private val mFileName: TextView?) {
    fun onFinishInflate() {}
}
class MissingField { fun onFinishInflate() {} }
class WrongType(private val mFileNameTextView: String) { fun onFinishInflate() {} }
class ShellResourceFetcher {
    companion object {
        @JvmField val sResIdMap = mapOf("houji_PK" to 20876911292383488L,
            "shennong_GY" to 20876885459075296L, "zero" to 0L,
            "negative" to Long.MIN_VALUE, "wrong" to "7")
        @JvmStatic fun getResId() = 52L
        @JvmStatic fun getResId(key: String) = key.length.toLong()
    }
}

fun main() {
    testPowerRankDuration()
    testBatteryTemperature()
    testChargeTemperatureUpdates()
    testBatteryTemperatureRows()
    testMoreBatteryInfo()
    val owners = BaseHook.owners
    val prefix = "com.android.fileexplorer.view."
    val layouts = mapOf<Class<*>, (TextView) -> Any>(
        FileListItem::class.java to ::InheritedLabel,
        FileGridItem::class.java to ::FileGridItemWithFav,
        DocsGridItemWithFav::class.java to ::DocsGridItemWithFav,
        ListItemView::class.java to ::ListItemView,
        GridItemView::class.java to ::GridItemView
    )
    for (owner in layouts.keys) {
        owners[prefix + owner.simpleName] = owner
    }
    SelectName.init()
    check(afterHooks.size == layouts.size)
    for ((owner, createItem) in layouts) {
        val hook = afterHooks.getValue(owner.getDeclaredMethod("onFinishInflate"))
        for (selection in listOf(false, true)) for (single in listOf(false, true)) {
            PrefsBridge.selectable = selection
            PrefsBridge.singleLine = single
            val view = TextView()
            val item = createItem(view)
            hook(Param(item, hasThrowable = true))
            check(!view.selected && !view.isSingleLine)
            hook(Param(item))
            check(view.selected == selection && view.isSingleLine == single)
            view.selected = true
            view.isSingleLine = true
            hook(Param(item))
            check(view.selected && view.isSingleLine)
        }
    }
    afterHooks.getValue(FileListItem::class.java.getDeclaredMethod("onFinishInflate"))(Param(FileListItem(null)))
    afterHooks.getValue(ListItemView::class.java.getDeclaredMethod("onFinishInflate"))(Param(ListItemView(null)))
    afterHooks.getValue(GridItemView::class.java.getDeclaredMethod("onFinishInflate"))(Param(GridItemView(null)))
    afterHooks.clear()
    owners.remove(prefix + "ListItemView")
    owners.remove(prefix + "GridItemView")
    SelectName.init()
    check(afterHooks.size == 3)
    for (unsupported in listOf(null, MissingField::class.java, WrongType::class.java)) {
        afterHooks.clear()
        if (unsupported == null) owners.remove(prefix + "FileGridItem")
        else owners[prefix + "FileGridItem"] = unsupported
        SelectName.init()
        check(afterHooks.size == 2)
    }
    afterHooks.clear()
    val fetcher = "com.miui.gallery.editor.photo.screen.shell.res.ShellResourceFetcher"
    owners[fetcher] = ShellResourceFetcher::class.java
    DeviceShellCustomize.init()
    check(afterHooks.size == 1)
    val hook = afterHooks.getValue(ShellResourceFetcher::class.java.getDeclaredMethod("getResId"))
    for (key in listOf("", "unknown", "zero", "negative", "wrong", "houji_PK", " shennong_GY ")) {
        PrefsBridge.model = key
        val param = Param(null, 52L)
        hook(param)
        val expected = when (key.trim()) {
            "houji_PK" -> 20876911292383488L
            "shennong_GY" -> 20876885459075296L
            else -> 52L
        }
        check(param.result == expected)
    }
    for (param in listOf(Param(null, 52L, isSkipped = true), Param(null, 52L, hasThrowable = true))) {
        hook(param)
        check(param.result == 52L)
    }
    println("PASS: five filename layouts including Recent, independent toggles, unsupported layouts, exact shell overload and color keys")
}
