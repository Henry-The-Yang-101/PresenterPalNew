package com.presenterpal.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.presenterpal.app.pairing.PairingPhase
import com.presenterpal.app.pairing.PairingState

val PresenterAccent = Color(0xFFEEB267)
val PanelShape = RoundedCornerShape(7.dp)
val PanelGap = 6.dp

/** Pairing and a live desktop alone do not imply an active slideshow. */
val PairingState.usesDarkTheme: Boolean
    get() = presentationOpen && ((phase == PairingPhase.PRESENTING && desktopConnected && presentationStarted) ||
        (connectionInterrupted && lastPresentationStarted))

internal val PresenterLightColors = lightColorScheme(
    primary = PresenterAccent, onPrimary = Color(0xFF2C1C09),
    primaryContainer = Color(0xFFF5DFC3), onPrimaryContainer = Color(0xFF684016),
    secondary = Color(0xFF79501E), onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE7DF), onSecondaryContainer = Color(0xFF252320),
    tertiary = Color(0xFF79501E), onTertiary = Color.White,
    background = Color(0xFFF4F2EE), onBackground = Color(0xFF242321),
    surface = Color(0xFFFFFEFB), onSurface = Color(0xFF242321),
    surfaceVariant = Color(0xFFEAE6DF), onSurfaceVariant = Color(0xFF625D55),
    surfaceContainerLowest = Color(0xFFFFFEFB), surfaceContainerLow = Color(0xFFF4F2EE),
    surfaceContainer = Color(0xFFFFFEFB), surfaceContainerHigh = Color(0xFFEAE6DF),
    surfaceContainerHighest = Color(0xFFE3DDD4), surfaceBright = Color(0xFFFFFEFB), surfaceDim = Color(0xFFE3DDD4),
    outline = Color(0xFF847B6F), outlineVariant = Color(0xFFD5CEC4),
    error = Color(0xFFAD302D), onError = Color.White,
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF6C1614),
    surfaceTint = Color.Transparent,
)

internal val PresenterDarkColors = darkColorScheme(
    primary = PresenterAccent, onPrimary = Color(0xFF2C1C09),
    primaryContainer = Color(0xFF42301C), onPrimaryContainer = Color(0xFFF5DFC3),
    secondary = PresenterAccent, onSecondary = Color(0xFF2C1C09),
    secondaryContainer = Color(0xFF302D28), onSecondaryContainer = Color(0xFFF5F4EE),
    tertiary = PresenterAccent, onTertiary = Color(0xFF2C1C09),
    background = Color(0xFF101113), onBackground = Color(0xFFF5F4EE),
    surface = Color(0xFF1C1E21), onSurface = Color(0xFFF5F4EE),
    surfaceVariant = Color(0xFF292B2F), onSurfaceVariant = Color(0xFFB3B3AD),
    surfaceContainerLowest = Color(0xFF101113), surfaceContainerLow = Color(0xFF17191C),
    surfaceContainer = Color(0xFF1C1E21), surfaceContainerHigh = Color(0xFF292B2F),
    surfaceContainerHighest = Color(0xFF34363A), surfaceBright = Color(0xFF34363A), surfaceDim = Color(0xFF101113),
    outline = Color(0xFF898982), outlineVariant = Color(0xFF35373B),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    errorContainer = Color(0xFF6C2523), onErrorContainer = Color(0xFFFFDAD6),
    surfaceTint = Color.Transparent,
)

private val PresenterTypography = Typography().let { t ->
    t.copy(
        displayLarge = t.displayLarge.copy(fontFamily = FontFamily.SansSerif),
        displayMedium = t.displayMedium.copy(fontFamily = FontFamily.SansSerif),
        displaySmall = t.displaySmall.copy(fontFamily = FontFamily.SansSerif),
        headlineLarge = t.headlineLarge.copy(fontFamily = FontFamily.SansSerif),
        headlineMedium = t.headlineMedium.copy(fontFamily = FontFamily.SansSerif),
        headlineSmall = t.headlineSmall.copy(fontFamily = FontFamily.SansSerif),
        titleLarge = t.titleLarge.copy(fontFamily = FontFamily.SansSerif),
        titleMedium = t.titleMedium.copy(fontFamily = FontFamily.SansSerif),
        titleSmall = t.titleSmall.copy(fontFamily = FontFamily.SansSerif),
        bodyLarge = t.bodyLarge.copy(fontFamily = FontFamily.SansSerif),
        bodyMedium = t.bodyMedium.copy(fontFamily = FontFamily.SansSerif),
        bodySmall = t.bodySmall.copy(fontFamily = FontFamily.SansSerif),
        labelLarge = t.labelLarge.copy(fontFamily = FontFamily.SansSerif),
        labelMedium = t.labelMedium.copy(fontFamily = FontFamily.SansSerif),
        labelSmall = t.labelSmall.copy(fontFamily = FontFamily.SansSerif),
    )
}

@Composable
fun PresenterTheme(dark: Boolean, content: @Composable () -> Unit) {
    // Animate the palette in place: layout/widget identity and touch targets stay stable.
    val fraction by animateFloatAsState(if (dark) 1f else 0f, tween(220), label = "Presentation appearance")
    val light = PresenterLightColors
    val night = PresenterDarkColors
    fun blend(select: (ColorScheme) -> Color) = lerp(select(light), select(night), fraction)
    val colors = (if (dark) night else light).copy(
        background = blend { it.background }, onBackground = blend { it.onBackground },
        surface = blend { it.surface }, onSurface = blend { it.onSurface },
        surfaceVariant = blend { it.surfaceVariant }, onSurfaceVariant = blend { it.onSurfaceVariant },
        primaryContainer = blend { it.primaryContainer }, onPrimaryContainer = blend { it.onPrimaryContainer },
        secondary = blend { it.secondary }, onSecondary = blend { it.onSecondary },
        secondaryContainer = blend { it.secondaryContainer }, onSecondaryContainer = blend { it.onSecondaryContainer },
        surfaceContainer = blend { it.surfaceContainer }, surfaceContainerLow = blend { it.surfaceContainerLow },
        surfaceContainerHigh = blend { it.surfaceContainerHigh }, surfaceContainerHighest = blend { it.surfaceContainerHighest },
        outline = blend { it.outline }, outlineVariant = blend { it.outlineVariant },
        error = blend { it.error }, onError = blend { it.onError },
        errorContainer = blend { it.errorContainer }, onErrorContainer = blend { it.onErrorContainer },
    )
    MaterialTheme(colorScheme = colors,
        shapes = Shapes(PanelShape, PanelShape, PanelShape, PanelShape, PanelShape),
        typography = PresenterTypography, content = content)
}

/** Beige fills stay identical; text-only actions use a readable tone on light surfaces. */
@Composable
fun PresenterTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    cue: HapticCue = HapticCue.Light,
    content: @Composable RowScope.() -> Unit,
) {
    val feedback = LocalPresenterFeedback.current
    TextButton({ feedback.haptic(cue); onClick() }, modifier, enabled, shape = PanelShape,
    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.secondary),
    contentPadding = contentPadding, content = content)
}
