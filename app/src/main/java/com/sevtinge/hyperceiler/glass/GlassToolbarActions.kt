package com.sevtinge.hyperceiler.glass

import android.app.Activity
import android.graphics.drawable.Drawable
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.sevtinge.hyperceiler.common.utils.Os4Appearance
import fan.appcompat.internal.app.widget.ActionBarView
import fan.appcompat.internal.view.menu.MenuItemImpl
import fan.appcompat.internal.view.menu.MenuView
import fan.appcompat.internal.view.menu.action.ActionMenuView
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/**
 * Replaces the visible icon actions of a fan action bar with glass icon buttons. Menu semantics
 * (click dispatch, enabled state, overflow) stay with the original MenuItemImpl; only its view
 * changes through MenuItem.setActionView, which ActionMenuPresenter renders in place.
 */
internal fun installGlassToolbarActions(activity: Activity) {
    if (activity !is ComponentActivity || activity.isFinishing || activity.isDestroyed) return
    if (!Os4Appearance.isActive(activity)) return
    val decor = activity.window?.decorView as? ViewGroup ?: return
    ensureComposeOwners(activity, decor)

    val bars = mutableListOf<ActionBarView>()
    collectActionBars(decor, bars)
    for (bar in bars) installActionsOnBar(activity, bar)
}

private fun installActionsOnBar(activity: ComponentActivity, bar: ActionBarView) {
    allowGlassShadow(bar)
    // The bar is rebuilt whenever the activity invalidates its options menu, so the binding has
    // to follow new item views instead of running once.
    val enabledStates = java.util.WeakHashMap<MenuItemImpl, MutableState<Boolean>>()
    var menuNeedsBinding = true
    val barLayoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> menuNeedsBinding = true }
    bar.addOnLayoutChangeListener(barLayoutListener)
    val listener = object : ViewTreeObserver.OnGlobalLayoutListener {
        override fun onGlobalLayout() {
            if (!bar.isAttachedToWindow || activity.isFinishing || activity.isDestroyed) {
                bar.removeOnLayoutChangeListener(barLayoutListener)
                bar.viewTreeObserver.removeOnGlobalLayoutListener(this)
                return
            }
            for ((item, state) in enabledStates) {
                if (state.value != item.isEnabled) state.value = item.isEnabled
            }
            if (!menuNeedsBinding) return
            menuNeedsBinding = false
            visitActionItemViews(bar) { itemView ->
                if (isEligible(itemView)) bindActionView(activity, itemView, enabledStates)
            }
        }
    }
    bar.viewTreeObserver.addOnGlobalLayoutListener(listener)
    if (bar.isLaidOut) listener.onGlobalLayout()
}

private fun visitActionItemViews(view: View, visit: (MenuView.ItemView) -> Unit) {
    if (view is MenuView.ItemView) visit(view)
    if (view is ViewGroup) {
        for (index in 0 until view.childCount) {
            visitActionItemViews(view.getChildAt(index), visit)
        }
    }
}

private fun isEligible(view: MenuView.ItemView): Boolean {
    val item = view.itemData ?: return false
    return item.isVisible && item.showAsAction != MenuItem.SHOW_AS_ACTION_NEVER &&
        item.icon != null && item.actionView == null
}

private fun bindActionView(
    activity: ComponentActivity,
    view: MenuView.ItemView,
    enabledStates: MutableMap<MenuItemImpl, MutableState<Boolean>>,
) {
    val item = view.itemData ?: return
    val icon = item.icon ?: return
    val enabledState = enabledStates.getOrPut(item) { mutableStateOf(item.isEnabled) }
    // The menu lays items out inside its padding, so the last cell and the glass shadow would be
    // cut at that edge; the shared view also clips the shadow to the action cell.
    allowGlassShadow(view as View)
    item.actionView = buildGlassActionView(activity, item, icon, enabledState)
}

private fun buildGlassActionView(
    activity: ComponentActivity,
    item: MenuItemImpl,
    icon: Drawable,
    enabledState: MutableState<Boolean>,
): View {
    val density = activity.resources.displayMetrics.density
    // The home sliders occupy 18.3 units of their 40-unit vector canvas.
    val iconSize = if (item.itemId == com.sevtinge.hyperceiler.R.id.function_setting) 40.dp else 24.dp
    val cellWidth = (52 * density).toInt()
    val cellHeight = (48 * density).toInt()
    return ComposeView(activity).apply {
        // ActionMenuView keeps its own LayoutParams type and would otherwise reset a generic one.
        layoutParams = ActionMenuView.LayoutParams(cellWidth, cellHeight)
        clipChildren = false
        clipToPadding = false
        setContent {
            val night = isSystemInDarkTheme()
            MiuixTheme(remember { ThemeController() }) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    GlassIconButton(
                        onClick = { if (item.isEnabled) item.invoke() },
                        modifier = Modifier.alpha(if (enabledState.value) 1f else 0.4f),
                        size = 44.dp,
                        style = GlassDefaults.style(night),
                    ) {
                        Icon(
                            painter = remember(icon) {
                                DrawablePainter(icon.constantState?.newDrawable()?.mutate() ?: icon)
                            },
                            contentDescription = item.title?.toString(),
                            modifier = Modifier.size(iconSize),
                            tint = MiuixTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Glass shadows are painted outside the button; any clipping ancestor would cut them at the
 * action bar's top edge.
 */
internal fun allowGlassShadow(view: View) {
    var current: View? = view
    while (current != null) {
        if (current is ViewGroup) {
            current.clipChildren = false
            current.clipToPadding = false
        }
        current.clipToOutline = false
        current = current.parent as? View
    }
}

private class DrawablePainter(private val drawable: Drawable) : Painter() {
    override val intrinsicSize: Size
        get() = Size(
            drawable.intrinsicWidth.coerceAtLeast(1).toFloat(),
            drawable.intrinsicHeight.coerceAtLeast(1).toFloat(),
        )

    override fun DrawScope.onDraw() {
        drawable.setBounds(0, 0, size.width.toInt(), size.height.toInt())
        drawable.draw(drawContext.canvas.nativeCanvas)
    }
}