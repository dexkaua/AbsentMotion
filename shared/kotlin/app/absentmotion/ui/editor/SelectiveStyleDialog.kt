package app.absentmotion.ui.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.absentmotion.R
import app.absentmotion.editor.EditorState
import app.absentmotion.editor.StyleChoice
import app.absentmotion.editor.StyleClipboard
import app.absentmotion.editor.StyleEffectMode
import app.absentmotion.editor.StyleGroup
import app.absentmotion.editor.StyleOptions
import app.absentmotion.editor.StyleRow
import app.absentmotion.editor.StyleSelection
import app.absentmotion.editor.StyleTime
import app.absentmotion.editor.applyStylePaste
import app.absentmotion.editor.styleFontMissing
import app.absentmotion.editor.styleGroupLocked
import androidx.compose.ui.res.stringResource
import app.absentmotion.platform.LocalContext
import app.absentmotion.ui.AppDialog
import app.absentmotion.ui.home.DialogPill
import app.absentmotion.ui.theme.Am

@Composable
internal fun StylePasteHost(state: EditorState) {
    val context = LocalContext.current
    val feedback = state.stylePasteFeedback
    LaunchedEffect(feedback) {
        if (feedback != null) {
            styleToast(context, feedback)
            state.stylePasteFeedback = null
        }
    }
    val request = state.stylePasteRequest ?: return
    val scene = state.scene
    val locked = state.styleGroupLocked
    val catalog by state.engine.effects.collectAsState()
    val rows = remember(request, scene.node, catalog, locked) {
        request.snapshot.rows(scene, request.ids, catalog, locked, state.styleFontMissing(request.snapshot))
    }
    val last = StyleClipboard.last
    SelectiveStyleDialog(rows, request.ids.size, last, { catalog.find(it)?.name ?: it }, {
        state.stylePasteRequest = null
    }) { selection, remember ->
        state.stylePasteRequest = null
        val result = state.applyStylePaste(request, selection)
        if (remember && result != null && result.layers > 0) StyleClipboard.remember(selection)
        styleToast(context, result)
    }
}

@Composable
internal fun SelectiveStyleDialog(
    rows: List<StyleRow>,
    targets: Int,
    last: StyleSelection?,
    effectName: (String) -> String,
    onDismiss: () -> Unit,
    onPaste: (StyleSelection, Boolean) -> Unit,
) {
    val enabled = remember(rows) { rows.filter { it.availability.targets > 0 }.mapTo(linkedSetOf()) { it.choice } }
    val groups = remember(rows) { rows.groupBy { it.group }.toSortedMap() }
    var selected by remember { mutableStateOf(last?.choices ?: enabled) }
    var expanded by remember { mutableStateOf(emptySet<StyleGroup>()) }
    var options by remember { mutableStateOf(last?.options ?: StyleOptions()) }
    var persist by remember { mutableStateOf(last != null) }
    var advanced by remember { mutableStateOf(false) }
    val active = selected.intersect(enabled)

    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.style_selective)) },
        confirmButton = {
            DialogPill(stringResource(R.string.style_paste_selected), enabled = active.isNotEmpty(), editor = true) {
                onPaste(StyleSelection(active, options), persist)
            }
        },
        dismissButton = { DialogPill(stringResource(R.string.cancel), primary = false, editor = true, onClick = onDismiss) },
        containerColor = Am.Field,
        titleContentColor = Am.OnDark,
        textContentColor = Am.OnDark,
        text = {
            Column {
                Text(stringResource(R.string.style_selection_count, active.size, targets), fontSize = 13.sp, color = Am.OnDarkDim)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { selected = enabled }, enabled = active != enabled) {
                        Text(stringResource(R.string.style_select_all), color = Am.OnDark)
                    }
                    TextButton(onClick = { selected = emptySet() }, enabled = active.isNotEmpty()) {
                        Text(stringResource(R.string.style_deselect_all), color = Am.OnDark)
                    }
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    for ((group, items) in groups) {
                        val children = items.map { it.choice }.filter { it in enabled }.toSet()
                        val on = children.count { it in active }
                        val checked = when {
                            on == 0 -> ToggleableState.Off
                            on == children.size -> ToggleableState.On
                            else -> ToggleableState.Indeterminate
                        }
                        val open = group in expanded
                        val label = stringResource(group.label)
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            val colors = CheckboxDefaults.colors(checkedColor = Am.Accent, uncheckedColor = Am.OnDarkDim)
                            val toggle = {
                                selected = if (checked == ToggleableState.On) selected - children else selected + children
                            }
                            Row(
                                Modifier.size(48.dp).testTag("style-group-${group.name}")
                                    .triStateToggleable(checked, enabled = children.isNotEmpty(), role = Role.Checkbox, onClick = toggle),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) { TriStateCheckbox(checked, null, enabled = children.isNotEmpty(), colors = colors) }
                            Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Button) {
                                expanded = if (open) expanded - group else expanded + group
                            }.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(label, Modifier.weight(1f), fontSize = 14.sp)
                                Icon(if (open) ChromeIcons.ChevronDown else ChromeIcons.ChevronRight,
                                    stringResource(if (open) R.string.style_collapse else R.string.style_expand, label), Modifier.size(18.dp))
                            }
                        }
                        if (open) for ((choice, availability) in items) {
                            val labelText = choice.effect?.let(effectName) ?: stringResource(choice.field.label)
                            val detail = availability.reason?.let { stringResource(it.label) } ?:
                                if (availability.targets < targets) stringResource(R.string.style_partial_property, availability.targets, targets) else null
                            StyleCheckbox(labelText, choice in active, Modifier.padding(start = 24.dp)
                                .testTag("style-field-${choice.field.name}-${choice.occurrence}"), availability.targets > 0, detail) {
                                selected = selected.toggle(choice)
                            }
                        }
                    }
                    TextButton(onClick = { advanced = !advanced }) {
                        Text(stringResource(R.string.style_advanced), color = Am.OnDark)
                        Icon(if (advanced) ChromeIcons.ChevronDown else ChromeIcons.ChevronRight, null, Modifier.size(18.dp), tint = Am.OnDark)
                    }
                    if (advanced) {
                        StyleOption(stringResource(R.string.style_keyframe_timing), StyleTime.entries.map { stringResource(it.label) },
                            options.time.ordinal) { options = options.copy(time = StyleTime.entries[it]) }
                        StyleOption(stringResource(R.string.style_property_mode), listOf(stringResource(R.string.style_replace),
                            stringResource(R.string.style_merge)), if (options.merge) 1 else 0) { options = options.copy(merge = it == 1) }
                        StyleOption(stringResource(R.string.edit_panel_effects), StyleEffectMode.entries.map { stringResource(it.label) },
                            options.effects.ordinal) { options = options.copy(effects = StyleEffectMode.entries[it]) }
                        Text(stringResource(R.string.style_conflict_help), Modifier.padding(horizontal = 8.dp, vertical = 4.dp), fontSize = 12.sp, color = Am.OnDarkDim)
                    }
                }
                StyleCheckbox(stringResource(R.string.style_remember), persist) { persist = !persist }
            }
        },
    )
}

@Composable
private fun StyleOption(label: String, choices: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { open = true }
            .padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(0.45f), fontSize = 13.sp)
            Text(choices[selected], Modifier.weight(0.55f), fontSize = 13.sp, color = Am.OnDarkDim)
            Icon(ChromeIcons.ChevronDown, null, Modifier.size(16.dp), tint = Am.OnDarkDim)
        }
        DropdownMenu(open, onDismissRequest = { open = false }, containerColor = Am.Field) {
            choices.forEachIndexed { index, name ->
                DropdownMenuItem(text = { Text(name, color = if (index == selected) Am.Accent else Am.OnDark) },
                    onClick = { open = false; onSelect(index) })
            }
        }
    }
}

@Composable
private fun StyleCheckbox(
    label: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    detail: String? = null,
    onToggle: () -> Unit,
) {
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp)
        .toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle() })
        .padding(start = 12.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null, enabled = enabled, colors = CheckboxDefaults.colors(checkedColor = Am.Accent, uncheckedColor = Am.OnDarkDim))
        Column(Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp)) {
            Text(label, color = if (enabled) Am.OnDark else Am.OnDarkDim, fontSize = 14.sp)
            if (detail != null) Text(detail, color = Am.OnDarkDim, fontSize = 12.sp)
        }
    }
}

private fun Set<StyleChoice>.toggle(choice: StyleChoice): Set<StyleChoice> =
    if (choice in this) this - choice else this + choice
