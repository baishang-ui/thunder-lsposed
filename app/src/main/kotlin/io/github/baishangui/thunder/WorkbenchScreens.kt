package io.github.baishangui.thunder

import android.os.Bundle
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.*
import io.github.suqi8.coui.kmp.preference.ListPreferenceEntry
import io.github.suqi8.coui.kmp.preference.MultiSelectListPreference
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme

private val WorkbenchParameter.title: String
    @Composable get() = when (key) {
        "status_bar_clock_seconds" -> stringResource(R.string.workbench_seconds)
        "status_bar_icon_style" -> stringResource(R.string.workbench_icon_style)
        "volume_bar_corner" -> stringResource(R.string.workbench_bar_corner)
        "volume_panel_corner" -> stringResource(R.string.workbench_panel_corner)
        "cloud_card_offset_x" -> stringResource(R.string.workbench_offset_x)
        "cloud_card_offset_y" -> stringResource(R.string.workbench_offset_y)
        else -> fieldTitle
    }

@Composable
internal fun FunctionWorkbench(settings: Settings, change: (Settings) -> Unit, open: (SettingsDestination) -> Unit) {
    SettingsMenuGroup(null) {
        item {
            SwitchPreference(checked = settings.enabled, onCheckedChange = { change(settings.copy(enabled = it)) },
                title = stringResource(R.string.workbench_enable),
                summary = if (settings.enabled) null else stringResource(R.string.workbench_paused))
        }
    }
    WorkbenchCatalog.areas.forEach { (title, pages) ->
        SettingsMenuGroup(title) {
            pages.forEach { page ->
                item(page) { SettingsMenuItem(page.title, page.description, page.icon) { open(SettingsDestination(page)) } }
            }
        }
    }
}

@Composable
internal fun WorkbenchEditor(page: SettingsPage, initialTarget: String?, settings: Settings, change: (Settings) -> Unit,
    testNotification: () -> Unit, restart: () -> Unit) {
    val values = remember(settings) { WorkbenchCatalog.displayValues(settings) }
    val sections = remember(page) { WorkbenchCatalog.sections(page) }
    var target by rememberSaveable { mutableStateOf(initialTarget) }
    var expanded by rememberSaveable { mutableStateOf(WorkbenchCatalog.parameter(initialTarget)?.section) }
    if (!settings.enabled) TopTips(stringResource(R.string.workbench_paused_editable))
    val hidden = page == SettingsPage.GestureBar && values.getBoolean("style_gesture") && settings.hideGestureBar
    sections.forEach { (category, entries) ->
        if (hidden && category == R.string.workbench_appearance) {
            TopTips(stringResource(R.string.workbench_gesture_hidden))
            if (WorkbenchCatalog.parameter(target)?.section !in entries) return@forEach
        }
        SettingsMenuGroup(stringResource(category)) {
            entries.forEach { section ->
                val controls = WorkbenchCatalog.controls(section)
                when {
                    section == WorkbenchSection.HiddenIcons -> item(section) {
                        SearchTarget(controls.firstOrNull { it.id == target }, { target = null }) {
                            val selected = controls.indices.filter { controls[it].checked(values) }.toSet()
                            MultiSelectListPreference(
                                title = stringResource(section.label),
                                entries = controls.map { ListPreferenceEntry(it.title.removePrefix("隐藏")) },
                                selectedIndices = selected,
                                onSelectedIndicesChange = { indices -> change(WorkbenchCatalog.selectIcons(settings, indices)) },
                                summary = if (selected.isEmpty()) stringResource(R.string.workbench_system) else null,
                                confirmButtonText = stringResource(R.string.workbench_done),
                                cancelButtonText = stringResource(R.string.coui_cancel),
                            )
                        }
                    }
                    section.expandable -> item(section) {
                        WorkbenchGroup(section, expanded == section, settings, values, change, target, { target = null }) {
                            target = null
                            expanded = if (it) section else null
                        }
                    }
                    else -> controls.forEach { parameter ->
                        item(parameter.id) { WorkbenchControl(parameter, settings, values, change, target) { target = null } }
                    }
                }
            }
        }
    }
    if (page == SettingsPage.Notifications) SettingsMenuGroup(null) {
        item { BasicComponent(title = stringResource(R.string.workbench_test_banner),
            startAction = { SettingsIcon(COUIIcons.Messages) }, onClick = testNotification) }
    }
    if (page == SettingsPage.StatusBar) SettingsMenuGroup(null) {
        item { BasicComponent(title = stringResource(R.string.workbench_restart),
            startAction = { SettingsIcon(COUIIcons.Refresh) }, onClick = restart) }
    }
}

@Composable
private fun WorkbenchGroup(section: WorkbenchSection, expanded: Boolean, settings: Settings, values: Bundle,
    change: (Settings) -> Unit, target: String?, dismiss: () -> Unit, toggle: (Boolean) -> Unit) {
    val controls = WorkbenchCatalog.controls(section)
    val active = controls.filter { it.applied(values) }
    val requester = remember { BringIntoViewRequester() }
    var reveal by remember { mutableStateOf(false) }
    var fullHeight by remember { mutableIntStateOf(0) }
    var visibleHeight by remember { mutableIntStateOf(0) }
    if (expanded && reveal && fullHeight > 0 && visibleHeight == fullHeight) {
        LaunchedEffect(Unit) {
            requester.bringIntoView()
            reveal = false
        }
    }
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(requester)) {
        ExpandableGroupHeader(title = stringResource(section.label), expanded = expanded,
            modifier = Modifier.animateContentSize(),
            arrowColor = COUITheme.colorScheme.labelSecondary,
            summary = section.summary(active, values),
            onExpandedChange = { reveal = it; toggle(it) })
        ExpandableGroupContent(expanded, Modifier.onSizeChanged { visibleHeight = it.height }) {
            Column(Modifier.fillMaxWidth().onSizeChanged { fullHeight = it.height }.animateContentSize()) {
                CardListGroup {
                    controls.forEach { parameter ->
                        item(parameter.id) { WorkbenchControl(parameter, settings, values, change, target, dismiss) }
                    }
                    if (active.isNotEmpty()) item {
                        BasicComponent(title = stringResource(R.string.workbench_restore),
                            startAction = { SettingsIcon(COUIIcons.Reset) },
                            onClick = { change(WorkbenchCatalog.restore(settings, section)) })
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkbenchSection.summary(active: List<WorkbenchParameter>, values: Bundle): String? {
    if (active.isEmpty()) return when (this) {
        WorkbenchSection.CloudMotion -> stringResource(R.string.workbench_motion_hint)
        WorkbenchSection.CloudCapsule -> stringResource(R.string.workbench_capsule_hint)
        WorkbenchSection.VolumeSize -> stringResource(R.string.workbench_volume_hint)
        WorkbenchSection.Notification -> stringResource(R.string.workbench_notification_hint)
        else -> null
    }
    if (this == WorkbenchSection.StatusClock) {
        return active.filter { it.choices != null || it.range != null }.map { it.currentValue(values) }.joinToString(" · ")
    }
    return active.take(3).map { parameter ->
        when {
            parameter.color -> parameter.title
            parameter.range != null && parameter.choices == null -> "${parameter.title} ${parameter.currentValue(values)}"
            else -> parameter.currentValue(values)
        }
    }.joinToString(" · ")
}

@Composable
private fun SearchTarget(parameter: WorkbenchParameter?, dismiss: () -> Unit, content: @Composable () -> Unit) {
    val requester = remember { BringIntoViewRequester() }
    var placed by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(requester).onGloballyPositioned { placed = true }) {
        if (parameter != null) {
            LaunchedEffect(placed) { if (placed) requester.bringIntoView() }
            TopTips(stringResource(R.string.workbench_search_target, parameter.title), onClose = dismiss)
        }
        content()
    }
}

@Composable
private fun WorkbenchControl(parameter: WorkbenchParameter, settings: Settings, values: Bundle,
    change: (Settings) -> Unit, target: String?, dismiss: () -> Unit) {
    val applied = parameter.applied(values)
    val summary = parameter.description.takeIf(String::isNotBlank)
    val system = if (applied) null else stringResource(R.string.workbench_system)
    val restore: (() -> Unit)? = if (applied && parameter.adjustment != null &&
        WorkbenchCatalog.controls(parameter.section).count { it.adjustment == parameter.adjustment } == 1) {
        { change(WorkbenchCatalog.restore(settings, parameter.section, parameter.adjustment)) }
    } else null
    fun commit(value: Any) {
        dismiss()
        change(WorkbenchCatalog.edit(settings, parameter, value))
    }
    SearchTarget(parameter.takeIf { it.id == target }, dismiss) {
        CompositionLocalProvider(LocalControlScope provides "workbench:${parameter.id}") {
            when {
                parameter.color -> SettingColor(parameter.title, parameter.number(values), system = system, restore = restore) { commit(it) }
                parameter.choices != null -> SettingsChoice(parameter.title, parameter.choices.map { SettingOption(it) },
                    parameter.selected(values), summary = summary) { commit(parameter.choiceValues[it]) }
                parameter.range != null -> SettingSlider(parameter.title, parameter.number(values).coerceIn(parameter.range),
                    parameter.range, parameter.unit, summary, system, restore) { commit(it) }
                else -> SettingSwitch(parameter.title, summary.orEmpty(), parameter.checked(values)) { commit(it) }
            }
        }
    }
}

@Composable
internal fun WorkbenchSearchResults(query: String, settings: Settings, open: (SettingsDestination) -> Unit) {
    val terms = query.trim().split(Regex("\\s+")).filter(String::isNotBlank)
    val values = remember(settings) { WorkbenchCatalog.displayValues(settings) }
    val modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 16.dp)
    val pageResults = SettingsPage.entries.filter { it.stylePage != null && matches(terms, it.title, it.description) }
    val parameterResults = if (terms.isEmpty()) emptyList() else WorkbenchCatalog.parameters.mapNotNull { parameter ->
        val section = parameter.section
        val path = "${section.page.title} / ${stringResource(section.label.takeIf { it != 0 } ?: section.category)}"
        val title = parameter.title
        if (matches(terms, title, parameter.fieldTitle, path, parameter.description, parameter.key, parameter.key.replace("_", ""))) {
            Triple(parameter, path, title)
        } else null
    }.sortedByDescending { (_, _, title) -> terms.any { title.contains(it, ignoreCase = true) } }.take(24)
    if (pageResults.isEmpty() && parameterResults.isEmpty()) {
        val prompt = stringResource(R.string.coui_search_prompt)
        EmptyState(title = if (terms.isEmpty()) prompt else stringResource(R.string.coui_search_empty),
            subtitle = prompt.takeIf { terms.isNotEmpty() }, modifier = modifier.fillMaxHeight())
    } else {
        val scroll = rememberScrollState()
        val focus = LocalFocusManager.current
        LaunchedEffect(query) { scroll.scrollTo(0) }
        LaunchedEffect(scroll.isScrollInProgress) { if (scroll.isScrollInProgress) focus.clearFocus() }
        Column(modifier.verticalScroll(scroll).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (pageResults.isNotEmpty()) SettingsMenuGroup(stringResource(R.string.workbench_features)) {
                pageResults.forEach { page ->
                    item(page) { SettingsMenuItem(page.title, page.description, page.icon) { open(SettingsDestination(page)) } }
                }
            }
            if (parameterResults.isNotEmpty()) SettingsMenuGroup(stringResource(R.string.workbench_parameters)) {
                parameterResults.forEach { (parameter, path, title) ->
                    item(parameter.id) {
                        SettingsMenuItem(title, "$path · ${parameter.currentValue(values)}", parameter.section.page.icon) {
                            open(parameter.destination)
                        }
                    }
                }
            }
        }
    }
}

private fun matches(terms: List<String>, vararg text: String) =
    terms.isNotEmpty() && terms.all { term -> text.any { it.contains(term, ignoreCase = true) } }

@Composable
private fun WorkbenchParameter.currentValue(values: Bundle): String = when {
    !applied(values) -> stringResource(R.string.workbench_system)
    color -> "#%08X".format(number(values))
    choices != null -> choices[selected(values)]
    range != null -> "${number(values)}$unit"
    else -> stringResource(if (checked(values)) R.string.workbench_on else R.string.workbench_off)
}
