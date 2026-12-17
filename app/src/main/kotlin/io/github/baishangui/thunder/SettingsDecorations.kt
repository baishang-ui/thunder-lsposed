package io.github.baishangui.thunder

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.theme.COUITheme

@Composable
internal fun SettingsIcon(icon: ImageVector, active: Boolean = true) {
    val colors = COUITheme.colorScheme
    Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp),
        tint = if (active) colors.primary else colors.labelTertiary)
}
