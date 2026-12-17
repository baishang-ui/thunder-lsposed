package io.github.baishangui.thunder

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.COUIThemeColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun ModuleHome(modifier: Modifier = Modifier) {
    val colors = COUITheme.colorScheme
    val textStyles = COUITheme.textStyles
    BoxWithConstraints(modifier, contentAlignment = Alignment.TopCenter) {
        val viewportHeight = maxHeight
        Column(
            Modifier.widthIn(max = 456.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .heightIn(min = viewportHeight).padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            Icon(painterResource(R.drawable.ic_launcher), contentDescription = null,
                modifier = Modifier.size(84.dp), tint = Color.Unspecified)
            Text(stringResource(R.string.app_name), Modifier.semantics { heading() },
                style = textStyles.display, color = colors.labelPrimary, textAlign = TextAlign.Center)
            Text(stringResource(R.string.workbench_home_tagline), style = textStyles.headlineS,
                color = colors.labelPrimary, textAlign = TextAlign.Center)
            Text(stringResource(R.string.workbench_home_intro), style = textStyles.bodyL,
                color = colors.labelPrimaryVariant, textAlign = TextAlign.Center)
            Text(stringResource(R.string.workbench_home_meta, BuildConfig.VERSION_NAME), style = textStyles.bodyS,
                color = colors.labelSecondary, textAlign = TextAlign.Center)
        }
    }
}

@Composable
internal fun ModuleHomeBackground(modifier: Modifier = Modifier) {
    val colors = COUITheme.colorScheme
    val accent = colors.primary.copy(alpha = if (colors.isDark) 0.34f else 0.24f)
    val sky = COUIThemeColors.SkyBlueDefault.tokens(colors.isDark).primary.copy(alpha = if (colors.isDark) 0.24f else 0.19f)
    val accentGlow = remember(accent) { Brush.radialGradient(listOf(accent, accent.copy(alpha = 0f))) }
    val skyGlow = remember(sky) { Brush.radialGradient(listOf(sky, sky.copy(alpha = 0f))) }
    val transition = rememberInfiniteTransition(label = "Home background")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(20000, easing = LinearEasing)),
        label = "Light drift",
    )
    Box(modifier.fillMaxSize().clipToBounds()) {
        Box(Modifier.matchParentSize().graphicsLayer {
            translationX = size.width * (-0.34f + 0.24f * cos(angle))
            translationY = size.height * (-0.23f + 0.18f * sin(angle))
            scaleX = 2.1f
            scaleY = 1.5f
        }.background(accentGlow))
        Box(Modifier.matchParentSize().graphicsLayer {
            translationX = size.width * (0.35f - 0.23f * cos(angle))
            translationY = size.height * (0.30f - 0.17f * sin(angle))
            scaleX = 1.9f
            scaleY = 1.6f
        }.background(skyGlow))
    }
}
