package com.sevtinge.hyperceiler.glass

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.sevtinge.hyperceiler.common.utils.Os4Appearance
import com.sevtinge.hyperceiler.core.R
import fan.appcompat.internal.app.widget.ActionBarView
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

internal fun installGlassBackButton(activity: Activity) {
    if (activity !is ComponentActivity || activity.isFinishing || activity.isDestroyed) return
    if (!Os4Appearance.isActive(activity)) return
    val decor = activity.window?.decorView as? ViewGroup ?: return
    ensureComposeOwners(activity, decor)

    val bars = mutableListOf<ActionBarView>()
    collectActionBars(decor, bars)
    for (bar in bars) installOnBar(activity, bar)
}

internal fun ensureComposeOwners(activity: ComponentActivity, decor: ViewGroup) {
    // fan.appcompat does not install the ViewTree owners ComposeView needs.
    decor.setViewTreeLifecycleOwner(activity)
    (activity as? ViewModelStoreOwner)?.let(decor::setViewTreeViewModelStoreOwner)
    (activity as? SavedStateRegistryOwner)?.let(decor::setViewTreeSavedStateRegistryOwner)
}

internal fun collectActionBars(view: View, out: MutableList<ActionBarView>) {
    if (view is ActionBarView) out.add(view)
    if (view is ViewGroup) {
        for (index in 0 until view.childCount) collectActionBars(view.getChildAt(index), out)
    }
}

private fun installOnBar(activity: ComponentActivity, bar: ActionBarView) {
    allowGlassShadow(bar)
    if (bar.startView != null) return
    val up = bar.findViewById<View>(fan.appcompat.R.id.up) ?: return
    if (up.visibility != View.VISIBLE) return

    val button = ComposeView(activity).apply {
        clipChildren = false
        clipToPadding = false
        setContent {
            val night = isSystemInDarkTheme()
            MiuixTheme(remember { ThemeController() }) {
                GlassIconButton(
                    onClick = { activity.onBackPressedDispatcher.onBackPressed() },
                    size = 44.dp,
                    style = GlassDefaults.style(night),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_ationbar_back),
                        contentDescription = up.contentDescription?.toString(),
                        modifier = Modifier.size(36.dp),
                        tint = MiuixTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
    bar.setDisplayOptions(bar.displayOptions and android.app.ActionBar.DISPLAY_HOME_AS_UP.inv())
    bar.setStartView(button)
    // The up container and its parents must not clip the glass shadow.
    allowGlassShadow(button)
}
