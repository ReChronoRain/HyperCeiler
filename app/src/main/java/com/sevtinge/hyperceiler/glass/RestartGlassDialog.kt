package com.sevtinge.hyperceiler.glass

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.sevtinge.hyperceiler.R
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun RestartGlassDialog(show: Boolean, backdrop: Backdrop, title: String, message: String?,
                               choices: Array<out String>, initialSelection: BooleanArray, multiSelect: Boolean, showCancel: Boolean, confirmLabel: String,
                               dismiss: () -> Unit, onDismissFinished: () -> Unit, confirm: (IntArray) -> Unit) {
    var selected by remember { mutableStateOf(initialSelection.indices.filter { initialSelection[it] }.toSet()) }
    Scaffold(containerColor = Color.Transparent) {
        GlassDialog(show = show, onDismissRequest = { if (showCancel) dismiss() }, backdrop = backdrop,
            onDismissFinished = onDismissFinished, title = title, summary = if (showCancel) message else null) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!showCancel && !message.isNullOrEmpty()) {
                    Text(message, Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        color = MiuixTheme.colorScheme.onSurface)
                }
                if (choices.isNotEmpty()) {
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(if (multiSelect) 0.dp else 10.dp)) {
                        if (multiSelect) {
                            val all = selected.size == choices.size
                            ChoiceRow(stringResource(R.string.miuix_appcompat_action_mode_select_all), all) {
                                selected = if (all) emptySet() else choices.indices.toSet()
                            }
                        }
                        choices.forEachIndexed { index, label ->
                            if (multiSelect) {
                                ChoiceRow(label, index in selected) {
                                    selected = if (index in selected) selected - index else selected + index
                                }
                            } else {
                                GlassDialogButton({ confirm(intArrayOf(index)) }, Modifier.fillMaxWidth()) { Text(label) }
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (showCancel) GlassDialogButton(dismiss, Modifier.weight(1f)) { Text(stringResource(android.R.string.cancel)) }
                    if (multiSelect || choices.isEmpty()) {
                        GlassDialogButton({ confirm(selected.sorted().toIntArray()) }, Modifier.weight(1f),
                            enabled = !multiSelect || selected.isNotEmpty(), role = GlassDialogButtonRole.Primary) {
                            Text(confirmLabel)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChoiceRow(label: String, checked: Boolean, toggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .clip(RoundedCornerShape(16.dp))
        .toggleable(checked, role = Role.Checkbox) { toggle() }
        .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = MiuixTheme.colorScheme.onSurface)
        Checkbox(ToggleableState(checked), onClick = null)
    }
}
