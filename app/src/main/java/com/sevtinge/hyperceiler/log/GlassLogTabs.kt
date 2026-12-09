package com.sevtinge.hyperceiler.log

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import android.widget.FrameLayout
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.sevtinge.hyperceiler.R
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassTabRow
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import java.util.function.IntConsumer

internal class GlassLogTabs(activity: ComponentActivity, initial: Int, onSelect: IntConsumer) : FrameLayout(activity) {
    var selectedIndex by mutableIntStateOf(initial)

    init {
        activity.window.decorView.setViewTreeLifecycleOwner(activity)
        activity.window.decorView.setViewTreeSavedStateRegistryOwner(activity)
        addView(ComposeView(activity).apply {
            setContent {
                MiuixTheme(remember { ThemeController() }) {
                    val backdrop = rememberLayerBackdrop()
                    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Box(Modifier.matchParentSize().layerBackdrop(backdrop)
                            .background(colorResource(com.sevtinge.hyperceiler.common.R.color.hc_os4_page)))
                        GlassTabRow(listOf(stringResource(R.string.log_type_app), stringResource(R.string.log_type_xposed)),
                            selectedIndex, onSelect::accept, backdrop, Modifier.fillMaxWidth(),
                            style = GlassDefaults.style(isSystemInDarkTheme()))
                    }
                }
            }
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
}
