package io.github.baishangui.thunder

import android.os.Bundle
import androidx.annotation.StringRes
import io.github.suqi8.coui.kmp.nav.core.NavKey

internal enum class WorkbenchSection(
    val page: SettingsPage,
    @StringRes val category: Int,
    @StringRes val label: Int = 0,
) {
    Background(SettingsPage.Panel, R.string.workbench_panel, R.string.workbench_background),
    SmallTile(SettingsPage.Panel, R.string.workbench_tiles, R.string.workbench_small_tile),
    WideTile(SettingsPage.Panel, R.string.workbench_tiles, R.string.workbench_wide_tile),
    SliderTile(SettingsPage.Panel, R.string.workbench_tiles, R.string.workbench_slider_tile),
    MusicTile(SettingsPage.Panel, R.string.workbench_tiles, R.string.workbench_music_tile),
    Notification(SettingsPage.Notifications, R.string.workbench_appearance, R.string.workbench_notification),
    Banner(SettingsPage.Notifications, R.string.workbench_appearance, R.string.workbench_banner),
    VolumeMotion(SettingsPage.Volume, R.string.workbench_motion),
    VolumeSize(SettingsPage.Volume, R.string.workbench_appearance, R.string.workbench_volume_size),
    VolumeMaterial(SettingsPage.Volume, R.string.workbench_appearance, R.string.workbench_volume_material),
    CloudCapsule(SettingsPage.Cloud, R.string.workbench_appearance, R.string.workbench_capsule),
    CloudCard(SettingsPage.Cloud, R.string.workbench_appearance, R.string.workbench_expanded_card),
    CloudPosition(SettingsPage.Cloud, R.string.workbench_appearance, R.string.workbench_position),
    CloudMotion(SettingsPage.Cloud, R.string.workbench_motion, R.string.workbench_cloud_motion),
    CloudLock(SettingsPage.Cloud, R.string.workbench_locations, R.string.workbench_lockscreen),
    CloudNotification(SettingsPage.Cloud, R.string.workbench_locations, R.string.workbench_notification_center),
    StatusLayout(SettingsPage.StatusBar, R.string.workbench_layout, R.string.workbench_spacing),
    StatusCompression(SettingsPage.StatusBar, R.string.workbench_layout),
    StatusClock(SettingsPage.StatusBar, R.string.workbench_layout, R.string.workbench_clock),
    StatusIcons(SettingsPage.StatusBar, R.string.workbench_icons),
    HiddenIcons(SettingsPage.StatusBar, R.string.workbench_icons, R.string.workbench_hidden_icons),
    GestureDisplay(SettingsPage.GestureBar, R.string.workbench_display),
    GestureSize(SettingsPage.GestureBar, R.string.workbench_appearance, R.string.workbench_gesture_size),
    GestureMaterial(SettingsPage.GestureBar, R.string.workbench_appearance, R.string.workbench_material),
    GestureColors(SettingsPage.GestureBar, R.string.workbench_appearance, R.string.workbench_colors);

    val expandable get() = label != 0 && this != HiddenIcons
}

internal data class SettingsDestination(val page: SettingsPage, val parameterId: String? = null) : NavKey

internal class WorkbenchParameter(field: Bundle, val section: WorkbenchSection, val adjustment: String?) {
    val key = requireNotNull(field.getString("key"))
    val bit = field.getInt("bit")
    val id = if (bit == 0) key else "$key:$bit"
    val group = requireNotNull(field.getString("style_group"))
    val fieldTitle = requireNotNull(field.getString("title"))
    val description = field.getString("description").orEmpty()
    val unit = field.getString("unit").orEmpty().let { if (it.isEmpty() || it == "%") it else " $it" }
    val color = field.getBoolean("color")
    val range = if (field.containsKey("min")) field.getInt("min")..field.getInt("max") else null
    val choices = field.getStringArray("choices")?.toList()
    val choiceValues = field.getIntArray("choice_values")?.toList() ?: choices?.indices?.toList().orEmpty()
    val destination get() = SettingsDestination(section.page, id)

    fun applied(values: Bundle) = values.getBoolean("style_$group") && when {
        adjustment != null -> values.getBoolean(adjustment)
        key == "cloud_app_color_strength" -> !values.getBoolean("cloud_app_color") || values.getBoolean("cloud_app_color_strength_enabled")
        section == WorkbenchSection.GestureSize -> values.getBoolean("gesture_style") ||
            WorkbenchCatalog.controls(section).any { it.number(values) != it.number(defaults) }
        else -> true
    }
    fun checked(values: Bundle) = when {
        adjustment != null -> values.getBoolean(key)
        !applied(values) -> false
        bit != 0 -> values.getInt(key) and bit != 0
        else -> values.getBoolean(key)
    }
    fun number(values: Bundle) = values.getInt(key)
    fun selected(values: Bundle) = if (applied(values)) choiceValues.indexOf(number(values)).coerceAtLeast(0) else 0

    fun customized(values: Bundle): Boolean = when {
        adjustment != null || section == WorkbenchSection.GestureSize || key == "cloud_app_color_strength" -> applied(values)
        range != null -> applied(values) && number(values) != number(defaults)
        else -> checked(values)
    }

    fun reset(values: Bundle) {
        when {
            adjustment != null -> values.putBoolean(adjustment, false)
            key == "cloud_app_color_strength" -> {
                values.putBoolean("cloud_app_color", true)
                values.putBoolean("cloud_app_color_strength_enabled", false)
            }
            bit != 0 || range != null -> values.putInt(key, number(defaults))
            else -> values.putBoolean(key, defaults.getBoolean(key))
        }
    }

    private companion object {
        val defaults by lazy { Settings().bundle() }
    }
}

internal object WorkbenchCatalog {
    val areas = SystemSettingsCatalog.areaSections.mapValues { (_, keys) ->
        keys.map { key -> SettingsPage.entries.single { it.stylePage == key } }
    }

    private fun section(key: String, group: String) = when (group) {
        "panel" -> WorkbenchSection.Background
        "notification" -> WorkbenchSection.Notification
        "banner" -> WorkbenchSection.Banner
        "qs_small" -> WorkbenchSection.SmallTile
        "qs_wide" -> WorkbenchSection.WideTile
        "qs_slider" -> WorkbenchSection.SliderTile
        "qs_music" -> WorkbenchSection.MusicTile
        "volume" -> when {
            key.startsWith("volume_bar_") || key.startsWith("volume_panel_") -> WorkbenchSection.VolumeMaterial
            key in setOf("volume_compact", "volume_liquid_entrance") -> WorkbenchSection.VolumeMotion
            else -> WorkbenchSection.VolumeSize
        }
        "cloud" -> when {
            key.startsWith("cloud_animation_") -> WorkbenchSection.CloudMotion
            key.startsWith("cloud_card_offset_") -> WorkbenchSection.CloudPosition
            key.startsWith("cloud_card_") -> WorkbenchSection.CloudCard
            else -> WorkbenchSection.CloudCapsule
        }
        "cloud_lock" -> WorkbenchSection.CloudLock
        "cloud_notification" -> WorkbenchSection.CloudNotification
        "status_layout" -> if (key == "status_bar_compress_clock") WorkbenchSection.StatusCompression else WorkbenchSection.StatusLayout
        "status_clock" -> WorkbenchSection.StatusClock
        "status_icons" -> if (key == "status_bar_hidden_icons") WorkbenchSection.HiddenIcons else WorkbenchSection.StatusIcons
        "gesture" -> when (key) {
            "gesture_bar_hidden", "gesture_bar_remove_inset" -> WorkbenchSection.GestureDisplay
            "gesture_length", "gesture_thickness", "gesture_bottom" -> WorkbenchSection.GestureSize
            "gesture_auto_color", "gesture_light_color", "gesture_dark_color" -> WorkbenchSection.GestureColors
            else -> WorkbenchSection.GestureMaterial
        }
        else -> error("Unknown style group: $group")
    }

    val parameters: List<WorkbenchParameter> by lazy {
        val schema = SystemSettingsCatalog.schema().filter { it.containsKey("style_group") && !it.getString("key")!!.startsWith("style_") }
        val controls = schema.map { it.getString("key") }.toSet()
        val dependencies = schema.associateWith { field ->
            val keys = field.getStringArray("visibility_keys").orEmpty()
            val expected = requireNotNull(field.getBooleanArray("visibility_values"))
            keys.indices.singleOrNull { expected[it] && keys[it] in controls }?.let { keys[it] }
        }
        val adjustments = dependencies.values.filterNotNull().toSet()
        schema.mapNotNull { field ->
            val key = requireNotNull(field.getString("key"))
            if (key in adjustments) return@mapNotNull null
            val group = requireNotNull(field.getString("style_group"))
            WorkbenchParameter(field, section(key, group), dependencies[field])
        }
    }
    private val byId by lazy { parameters.associateBy(WorkbenchParameter::id) }
    private val bySection by lazy { parameters.groupBy(WorkbenchParameter::section) }
    fun parameter(id: String?) = byId[id]
    fun controls(section: WorkbenchSection) = bySection.getValue(section)
    fun sections(page: SettingsPage) = WorkbenchSection.entries.filter { it.page == page }.groupBy { it.category }

    fun displayValues(settings: Settings) = settings.bundle().apply {
        putInt("cloud_app_color_strength", settings.cloudLock.maskStrength)
    }

    private fun beginEdit(settings: Settings, group: String): Bundle = settings.bundle().apply {
        if (!getBoolean("style_$group")) {
            parameters.filter { it.group == group }.forEach { it.reset(this) }
            if (group == "gesture") putBoolean("gesture_style", false)
        }
        putBoolean("style_$group", true)
    }

    private fun finishEdit(values: Bundle, group: String): Settings {
        val active = parameters.any { it.group == group && it.customized(values) }
        values.putBoolean("style_$group", active)
        if (!active && group == "cloud_lock") values.putInt("cloud_lock_style", 0)
        return Settings.from(values)
    }

    fun edit(settings: Settings, parameter: WorkbenchParameter, value: Any): Settings {
        val values = beginEdit(settings, parameter.group)
        if (parameter.section == WorkbenchSection.GestureSize) values.putBoolean("gesture_style", true)
        parameter.adjustment?.let { values.putBoolean(it, true) }
        SystemSettingsCatalog.write(values, parameter.key, value, parameter.bit)
        return finishEdit(values, parameter.group)
    }

    fun selectIcons(settings: Settings, selected: Set<Int>): Settings {
        val icons = controls(WorkbenchSection.HiddenIcons)
        val group = icons.first().group
        val values = beginEdit(settings, group)
        icons.forEachIndexed { index, parameter ->
            if (parameter.checked(values) != (index in selected)) {
                SystemSettingsCatalog.write(values, parameter.key, index in selected, parameter.bit)
            }
        }
        return finishEdit(values, group)
    }

    fun restore(settings: Settings, section: WorkbenchSection, adjustment: String? = null): Settings {
        val values = settings.bundle()
        val group = controls(section).first().group
        if (adjustment != null) values.putBoolean(adjustment, false)
        else {
            controls(section).forEach { it.reset(values) }
            if (section == WorkbenchSection.GestureSize) values.putBoolean("gesture_style", false)
        }
        return finishEdit(values, group)
    }
}
