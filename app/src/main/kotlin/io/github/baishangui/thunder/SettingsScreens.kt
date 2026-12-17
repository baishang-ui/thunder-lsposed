package io.github.baishangui.thunder

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.*
import io.github.suqi8.coui.kmp.layout.BottomSheetDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayBottomSheet
import io.github.suqi8.coui.kmp.preference.SwitchPreference

internal enum class SettingsPage(val stylePage: String? = null, private val managementTitle: String? = null) {
    Panel("center"),
    Notifications("notifications"),
    StatusBar("status"),
    Cloud("cloud"),
    Volume("volume"),
    GestureBar("gesture"),
    Appearance(managementTitle = "界面外观"),
    Configuration(managementTitle = "配置管理"),
    Runtime(managementTitle = "运行报告"),
    About(managementTitle = "关于 thunder");

    val title: String get() = managementTitle ?: SystemSettingsCatalog.pages.getValue(requireNotNull(stylePage))
    val icon: ImageVector get() = when (this) {
        Cloud -> COUIIcons.CloudFill
        Panel -> COUIIcons.Layers
        Volume -> COUIIcons.VolumeUp
        Notifications -> COUIIcons.Messages
        StatusBar -> COUIIcons.HorizontalSplit
        GestureBar -> COUIIcons.Hide
        Appearance -> COUIIcons.Theme
        Configuration -> COUIIcons.Backup; About -> COUIIcons.Info
        Runtime -> COUIIcons.Report
    }
    val description: String get() = when (this) {
        Cloud, Panel, Notifications, Volume, StatusBar, GestureBar -> SystemSettingsCatalog.areaDescriptions.getValue(requireNotNull(stylePage))
        Appearance -> "明暗模式、壁纸取色与自定义配色"
        Configuration -> "备份、迁移与恢复你的配置"
        About -> "thunder · ColorOS 17 外观调整"
        Runtime -> "模块连接、Root 权限和配置同步状态"
    }
}

@Composable
internal fun ManagementSheet(show: Boolean, dismiss: () -> Unit, canRestart: Boolean,
    open: (SettingsPage) -> Unit, restart: () -> Unit) {
    val blur = settingsPanelBlur(MaterialBlurDefaults::bottomSheet)
    OverlayBottomSheet(show = show, title = stringResource(R.string.workbench_management),
        showDragHandle = true, onDismissRequest = dismiss, backgroundModifier = blur ?: Modifier,
        backgroundColor = if (blur == null) BottomSheetDefaults.backgroundColor() else Color.Transparent,
        materialStroke = blur != null) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            CardListGroup {
                SettingsPage.entries.filter { it.stylePage == null }.forEach { page ->
                    item(page) { SettingsMenuItem(page.title, page.description, page.icon) { open(page) } }
                }
                item {
                    BasicComponent(title = stringResource(R.string.workbench_restart), enabled = canRestart,
                        startAction = { SettingsIcon(COUIIcons.Refresh) }, onClick = restart)
                }
            }
        }
    }
}

@Composable internal fun AppearanceSettings(settings: Settings, appearance: AppAppearance, change: (Settings) -> Unit) {
    SettingsMenuGroup("外观模式") {
        item {
            SettingsChoice("主题模式", listOf("跟随系统", "浅色", "深色").map { SettingOption(it) }, settings.theme) {
                change(settings.copy(theme = it))
            }
        }
    }
    SettingsMenuGroup(stringResource(R.string.coui_interaction)) {
        item("material-blur") {
            SwitchPreference(checked = appearance.materialBlur, onCheckedChange = appearance::changeMaterialBlur,
                title = stringResource(R.string.coui_material_blur), summary = stringResource(R.string.coui_material_blur_summary))
        }
        item("scroll-edge-haptics") {
            SwitchPreference(checked = appearance.scrollEdgeHaptics, onCheckedChange = appearance::changeScrollEdgeHaptics,
                title = stringResource(R.string.coui_scroll_haptics), summary = stringResource(R.string.coui_scroll_haptics_summary))
        }
    }
    SettingsMenuGroup("界面配色") {
        item("source") {
            SettingsChoice("配色来源", listOf(
                SettingOption("自定义", "分别设置强调色和背景底色"),
                SettingOption("壁纸取色", "跟随系统壁纸的动态配色"),
                SettingOption("自选取色", "从种子色生成配色")
            ), settings.colorMode) { change(settings.copy(colorMode = it)) }
        }
        when (settings.colorMode) {
            0 -> {
                item("accent") { SettingColor("强调色", settings.accent, opaque = true) { change(settings.copy(accent = it)) } }
                if (settings.theme != 2) item("background") {
                    SettingColor("浅色背景底色", settings.backdropColor, opaque = true) { change(settings.copy(backdropColor = it)) }
                }
            }
            2 -> item("seed") { SettingColor("Monet 种子色", settings.accent, opaque = true) { change(settings.copy(accent = it)) } }
        }
    }
}
