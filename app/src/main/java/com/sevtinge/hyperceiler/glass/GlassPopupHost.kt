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
package com.sevtinge.hyperceiler.glass

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.viewinterop.AndroidView
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import android.graphics.Rect as AndroidRect
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.sevtinge.hyperceiler.R
import com.sevtinge.hyperceiler.common.utils.GlassMenuItem
import com.sevtinge.hyperceiler.common.utils.GlassPopupBridge
import com.sevtinge.hyperceiler.common.utils.Os4Appearance
import fan.appcompat.widget.Spinner
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDropdownPopup
import top.yukonga.miuix.kmp.glass.GlassPopup
import top.yukonga.miuix.kmp.glass.GlassPopupAnchor
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.GlassPopupVisuals
import top.yukonga.miuix.kmp.glass.glassPopupAnchorValue
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.material.GlassMaterials
import androidx.compose.runtime.CompositionLocalProvider
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.OnBackInvokedOverlayInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.compose.runtime.key
import java.util.function.Consumer
import java.util.function.IntConsumer
import kotlin.math.roundToInt

/**
 * One miuix 4 glass overlay per activity. The overlay draws the activity window into a
 * backdrop layer so [GlassPopup] can refract it, like the glass floating navigation bar does.
 */
class GlassPopupHost private constructor(private val activity: Activity) {

    private class HostState {
        var popup by mutableStateOf<HostPopup?>(null)
    }

    private sealed class HostPopup {
        var show by mutableStateOf(false)
    }

    private class DropdownPopup(
        val anchor: Rect,
        val value: Rect,
        val entries: List<String>,
        val selectedIndex: Int,
        val onSelected: IntConsumer,
    ) : HostPopup()

    private class MenuPopup(
        val anchor: Rect,
        val value: Rect,
        val items: List<GlassMenuItem>,
    ) : HostPopup()

    private class SheetPopup(val content: View, val dismissible: Boolean, val onClosed: Runnable) : HostPopup()

    fun showSheet(view: View, dismissible: Boolean, onClosed: Runnable): Boolean {
        // The View-based sheet exposes its nested controls directly to touch exploration.
        if (activity.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
                ?.isTouchExplorationEnabled == true) return false
        if (activity.isFinishing || activity.isDestroyed || !canHost(activity.window.decorView) || !attach()) return false
        return present(SheetPopup(view, dismissible, onClosed))
    }

    private class DialogPopup(val title: String, val message: String?, val choices: Array<out String>,
                              val initialSelection: BooleanArray, val multiSelect: Boolean, val showCancel: Boolean, val confirmLabel: String,
                              val onConfirm: Consumer<IntArray>) : HostPopup()

    fun showDialog(title: String, message: String?, choices: Array<out String>, initialSelection: BooleanArray, multiSelect: Boolean, showCancel: Boolean,
                   confirmLabel: String, onConfirm: Consumer<IntArray>): Boolean {
        if (activity.isFinishing || activity.isDestroyed || !canHost(activity.window.decorView) || !attach()) return false
        return present(DialogPopup(title, message, choices, initialSelection, multiSelect, showCancel, confirmLabel, onConfirm))
    }

    private val state = HostState()
    private val overlayView = ComposeView(activity)

    init {
        (activity as? LifecycleOwner)?.lifecycle?.addObserver(object : DefaultLifecycleObserver {
            override fun onPause(owner: LifecycleOwner) {
                dismiss()
            }
        })
    }

    fun showDropdown(anchor: View, entries: List<String>, selectedIndex: Int,
                     onSelected: IntConsumer): Boolean {
        if (entries.isEmpty() || !canHost(anchor) || !attach()) return false
        return present(DropdownPopup(windowBounds(anchor), valueBounds(anchor), entries, selectedIndex, onSelected))
    }

    fun showMenu(anchor: View, items: List<GlassMenuItem>): Boolean {
        if (items.isEmpty() || !canHost(anchor) || !attach()) return false
        return present(MenuPopup(windowBounds(anchor), iconBounds(anchor), items))
    }

    private fun present(popup: HostPopup): Boolean {
        state.popup = popup
        // Mount with show=false so GlassPopup can play its enter animation.
        overlayView.post { if (state.popup === popup) popup.show = true }
        return true
    }

    fun dismiss() {
        val popup = state.popup ?: return
        if (!popup.show) return
        popup.show = false
        if (popup is SheetPopup || popup is DialogPopup) return
        overlayView.postDelayed({
            if (state.popup === popup && !popup.show) state.popup = null
        }, POPUP_EXIT_MS)
    }

    private fun canHost(anchor: View): Boolean {
        if (!Os4Appearance.isActive(activity)) return false
        if (!anchor.isAttachedToWindow) return false
        return anchor.rootView === activity.window.decorView
    }

    private fun attach(): Boolean {
        if (overlayView.parent != null) return true
        val decor = activity.window.decorView as? ViewGroup ?: return false

        // fan.appcompat does not install the ViewTree owners ComposeView needs.
        (activity as? LifecycleOwner)?.let {
            decor.setViewTreeLifecycleOwner(it)
            overlayView.setViewTreeLifecycleOwner(it)
        }
        (activity as? ViewModelStoreOwner)?.let {
            decor.setViewTreeViewModelStoreOwner(it)
            overlayView.setViewTreeViewModelStoreOwner(it)
        }
        (activity as? SavedStateRegistryOwner)?.let {
            decor.setViewTreeSavedStateRegistryOwner(it)
            overlayView.setViewTreeSavedStateRegistryOwner(it)
        }

        overlayView.setContent { MiuixTheme(remember { ThemeController() }) { HostLayer() } }
        overlayView.isClickable = false
        overlayView.isFocusable = false
        overlayView.isFocusableInTouchMode = false
        decor.addView(overlayView, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return true
    }

    @Composable
    private fun HostLayer() {
        val popup = state.popup
        val night = isSystemInDarkTheme()
        val backdrop = rememberLayerBackdrop()
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier.fillMaxSize()
                    .layerBackdrop(backdrop)
                    .drawBehind {
                        if (state.popup != null) drawWindowContent(this)
                    }
            )
            when (popup) {
                null -> Unit
                is SheetPopup, is DialogPopup -> key(popup) {
                    if (popup.show) BackHandlerEffect(activity) { if (popup !is DialogPopup || popup.showCancel) dismiss() }
                    val dispatcher = remember { NavigationEventDispatcher() }
                    val owner = remember { NavigationEventDispatcherOwner(dispatcher) }
                    DisposableEffect(dispatcher) {
                        dispatcher.addInput(OnBackInvokedOverlayInput(activity.onBackInvokedDispatcher))
                        onDispose { dispatcher.dispose() }
                    }
                    CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                        val finish: () -> Unit = { if (state.popup === popup && !popup.show) state.popup = null }
                        if (popup is SheetPopup) {
                            DisposableEffect(popup) { onDispose { popup.onClosed.run() } }
                            Scaffold(containerColor = Color.Transparent) {
                                GlassBottomSheet(show = popup.show, backdrop = backdrop, onDismissRequest = ::dismiss,
                                    allowDismiss = popup.dismissible, enableNestedScroll = popup.dismissible,
                                    onDismissFinished = finish, insideMargin = DpSize.Zero) {
                                    AndroidView(factory = { popup.content }, modifier = Modifier.fillMaxWidth())
                                }
                            }
                        } else if (popup is DialogPopup) RestartGlassDialog(popup.show, backdrop, popup.title, popup.message,
                            popup.choices, popup.initialSelection, popup.multiSelect, popup.showCancel, popup.confirmLabel, ::dismiss, finish) { indices ->
                            if (state.popup === popup && popup.show) {
                                dismiss()
                                popup.onConfirm.accept(indices)
                            }
                        }
                    }
                }
                is DropdownPopup -> {
                    if (popup.show) BackHandlerEffect(activity, ::dismiss)
                    DropdownContent(popup, backdrop, night)
                }
                is MenuPopup -> {
                    if (popup.show) BackHandlerEffect(activity, ::dismiss)
                    MenuContent(popup, backdrop, night)
                }
            }
        }
    }

    @Composable
    private fun BoxScope.DropdownContent(
        popup: DropdownPopup,
        backdrop: Backdrop,
        night: Boolean,
    ) {
        val anchor = remember(popup) { GlassPopupAnchor() }
        val visuals = popupVisuals(night)
        Box(Modifier.fillMaxSize()) {
            ValueAnchorProbe(popup.value, anchor)
            GlassDropdownPopup(
                show = popup.show,
                onDismissRequest = ::dismiss,
                anchorBounds = popup.anchor,
                backdrop = backdrop,
                anchor = anchor,
                visuals = visuals,
            ) {
                popup.entries.forEachIndexed { index, text ->
                    GlassPopupItem(
                        text = text,
                        onClick = {
                            popup.onSelected.accept(index)
                            dismiss()
                        },
                        selected = index == popup.selectedIndex,
                    )
                }
            }
        }
    }

    @Composable
    private fun BoxScope.MenuContent(
        popup: MenuPopup,
        backdrop: Backdrop,
        night: Boolean,
    ) {
        var path by remember(popup) { mutableStateOf<List<GlassMenuItem>>(emptyList()) }
        val anchor = remember(popup) { GlassPopupAnchor() }
        val visuals = popupVisuals(night)
        Box(Modifier.fillMaxSize()) {
            ValueAnchorProbe(popup.value, anchor)
            GlassDropdownPopup(
                show = popup.show,
                onDismissRequest = ::dismiss,
                anchorBounds = popup.anchor,
                backdrop = backdrop,
                anchor = anchor,
                visuals = visuals,
            ) {
                if (path.isNotEmpty()) {
                    GlassPopupItem(
                        text = "‹ " + path.last().title,
                        onClick = { path = path.dropLast(1) },
                    )
                }
                val items = path.lastOrNull()?.children ?: popup.items
                items.forEach { item ->
                    GlassPopupItem(
                        text = item.title,
                        enabled = item.enabled,
                        selected = item.selected,
                        showArrow = item.children != null,
                        onClick = {
                            if (item.children != null) {
                                path = path + item
                            } else {
                                dismiss()
                                item.onClick?.run()
                            }
                        },
                    )
                }
            }
        }
    }

    /** Marks where the popup came from so the exit animation lands on the value/trigger. */
    @Composable
    private fun ValueAnchorProbe(rect: Rect, anchor: GlassPopupAnchor) {
        val density = LocalDensity.current
        Box(
            Modifier
                .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
                .size(
                    with(density) { rect.width.toDp() },
                    with(density) { rect.height.toDp() },
                )
                .glassPopupAnchorValue(anchor)
        )
    }

    @Composable
    private fun popupVisuals(night: Boolean): GlassPopupVisuals = GlassPopupDefaults.visuals(
        style = GlassDefaults.style(night),
        stroke = GlassEdgeStrokes.forTheme(night),
        material = GlassMaterials.popupViewGlass(night),
    )

    /** Draws the real window content into the Compose backdrop layer. */
    private fun drawWindowContent(scope: DrawScope) {
        val decor = activity.window.decorView as? ViewGroup ?: return
        val overlay = overlayView
        if (!overlay.isAttachedToWindow) return

        val origin = IntArray(2)
        overlay.getLocationInWindow(origin)
        val size = scope.size

        scope.drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val checkpoint = native.save()
            try {
                native.clipRect(0f, 0f, size.width, size.height)
                val saved = native.save()
                native.translate(-origin[0].toFloat(), -origin[1].toFloat())
                decor.background?.let { background ->
                    val bounds = AndroidRect()
                    background.copyBounds(bounds)
                    background.setBounds(0, 0, decor.width, decor.height)
                    background.draw(native)
                    background.setBounds(bounds)
                }
                val location = IntArray(2)
                for (index in 0 until decor.childCount) {
                    val child = decor.getChildAt(index)
                    if (child === overlay || child.visibility != View.VISIBLE) continue
                    child.getLocationInWindow(location)
                    val childCheckpoint = native.save()
                    native.translate(
                        (location[0] - origin[0]).toFloat(),
                        (location[1] - origin[1]).toFloat(),
                    )
                    child.draw(native)
                    native.restoreToCount(childCheckpoint)
                }
                native.restoreToCount(saved)
            } finally {
                native.restoreToCount(checkpoint)
            }
        }
    }

    private fun windowBounds(view: View): Rect {
        val origin = IntArray(2)
        overlayView.getLocationInWindow(origin)
        val location = IntArray(2)
        view.getLocationInWindow(location)
        return Rect(
            (location[0] - origin[0]).toFloat(),
            (location[1] - origin[1]).toFloat(),
            (location[0] - origin[0] + view.width).toFloat(),
            (location[1] - origin[1] + view.height).toFloat(),
        )
    }

    /** The OS4 drop-down row displays its value through the spinner next to the chevron. */
    private fun valueBounds(anchor: View): Rect {
        val spinner = findView(anchor) { it is Spinner }
        if (spinner != null && spinner.isShown && spinner.width > 0 && spinner.height > 0) {
            return windowBounds(spinner)
        }
        val summary = anchor.findViewById<View>(android.R.id.summary)
        if (summary != null && summary.isShown && summary.width > 0 && summary.height > 0) {
            return windowBounds(summary)
        }
        return windowBounds(anchor)
    }

    private fun iconBounds(anchor: View): Rect {
        val icon = findView(anchor) { it is android.widget.ImageView }
        if (icon != null && icon.isShown && icon.width > 0 && icon.height > 0) {
            return windowBounds(icon)
        }
        val rect = windowBounds(anchor)
        val side = minOf(rect.width, rect.height)
        val cx = rect.center.x
        val cy = rect.center.y
        return Rect(cx - side / 2, cy - side / 2, cx + side / 2, cy + side / 2)
    }

    private fun findView(view: View, predicate: (View) -> Boolean): View? {
        if (predicate(view)) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                val found = findView(view.getChildAt(index), predicate)
                if (found != null) return found
            }
        }
        return null
    }

    companion object {
        private const val POPUP_EXIT_MS = 320L
        private const val POPUP_EXIT_FALLBACK_MS = 1200L

        @JvmStatic
        fun of(activity: Activity): GlassPopupHost? {
            if (!Os4Appearance.isActive(activity)) return null
            val decor = activity.window.decorView
            (decor.getTag(R.id.tag_glass_popup_host) as? GlassPopupHost)?.let { return it }
            return GlassPopupHost(activity).also { decor.setTag(R.id.tag_glass_popup_host, it) }
        }
    }
}

/** Connects View-based popup callers to the per-activity glass host. */
class GlassPopupBridgeImpl : GlassPopupBridge.Host {
    override fun bindBackButton(activity: Activity) = installGlassBackButton(activity)

    override fun bindToolbarActions(activity: Activity) = installGlassToolbarActions(activity)

    override fun showDialog(context: Context, title: String, message: String?, choices: Array<out String>,
                            initialSelection: BooleanArray, multiSelect: Boolean, showCancel: Boolean, confirmLabel: String, onConfirm: Consumer<IntArray>): Boolean {
        val activity = context.findActivity() ?: return false
        return GlassPopupHost.of(activity)?.showDialog(title, message, choices, initialSelection, multiSelect, showCancel, confirmLabel, onConfirm) == true
    }

    override fun showDropdown(anchor: View, entries: Array<out CharSequence>,
                              selectedIndex: Int, onSelected: IntConsumer): Boolean {
        val activity = anchor.context.findActivity() ?: return false
        val host = GlassPopupHost.of(activity) ?: return false
        return host.showDropdown(
            anchor,
            entries.map { it.toString() },
            selectedIndex,
            onSelected,
        )
    }

    override fun showMenu(anchor: View, items: List<GlassMenuItem>): Boolean {
        val activity = anchor.context.findActivity() ?: return false
        val host = GlassPopupHost.of(activity) ?: return false
        return host.showMenu(anchor, items)
    }
}

private fun Context.findActivity(): Activity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}

@Composable
private fun BackHandlerEffect(activity: Activity, onBack: () -> Unit) {
    val owner = activity as? LifecycleOwner ?: return
    val dispatcher = (activity as? ComponentActivity)?.onBackPressedDispatcher ?: return
    DisposableEffect(activity) {
        val callback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = onBack()
        }
        dispatcher.addCallback(owner, callback)
        onDispose { callback.remove() }
    }
}