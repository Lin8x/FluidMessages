package org.fluidmessages

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

internal val Appearance.uiColors: MessageStyle.UiColors
    get() = MessageStyle.uiColors(theme, canvas, controls, contrast)

internal val LocalControlTint = compositionLocalOf { 0xff007aff.toInt() }

/** The appearance AppTheme draws with, for protocol colors outside a conversation (server badges and the like). */
internal val LocalAppearance = staticCompositionLocalOf<Appearance?> { null }

@Composable
internal fun AppTheme(appearance: Appearance, content: @Composable () -> Unit) {
    val palette = remember(appearance) { appearance.uiColors }
    // The Messages look's measurements are a 393-point phone's; this screen's width scales them (MessagesLook).
    appleScale = (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp / 393f).coerceIn(.9f, 1.12f)
    val canvas = Color(appearance.canvas)
    val ink = Color(palette.ink())
    val muted = Color(palette.muted())
    val surface = Color(palette.surface())
    val raised = Color(palette.raised())
    val action = Color(palette.action())
    val onAction = Color(MessageStyle.textOn(palette.action()))
    val dark = palette.ink() == android.graphics.Color.WHITE
    val base = if (dark) darkColorScheme() else lightColorScheme()
    // Errors and Remove use the theme's red, shaded on light canvases so it reads as text, never Material's own.
    val red = Color(MessageStyle.Swatch.RED.color(dark, appearance.contrast))
    val error = if (dark) red else accessibleBubbleFill(red)
    val scheme = base.copy(
        primary = action, onPrimary = onAction,
        primaryContainer = raised, onPrimaryContainer = ink,
        secondary = action, onSecondary = onAction,
        secondaryContainer = raised, onSecondaryContainer = ink,
        tertiary = action, onTertiary = onAction,
        tertiaryContainer = raised, onTertiaryContainer = ink,
        background = canvas, onBackground = ink,
        surface = canvas, onSurface = ink,
        surfaceVariant = raised, onSurfaceVariant = muted, surfaceTint = Color.Transparent,
        surfaceDim = surface, surfaceBright = raised,
        surfaceContainerLowest = canvas, surfaceContainerLow = surface, surfaceContainer = surface,
        surfaceContainerHigh = raised, surfaceContainerHighest = raised,
        outline = Color(palette.outline()), outlineVariant = Color(palette.divider()),
        error = error, onError = Color(MessageStyle.textOn(error.toArgb())),
        errorContainer = raised, onErrorContainer = error,
        inverseSurface = ink, inverseOnSurface = canvas, inversePrimary = action, scrim = Color.Black.copy(alpha = .4f),
    )
    MaterialTheme(colorScheme = scheme, typography = AppleTypography) {
        // Pages are ComposeViews without a Surface at their root, so text with no color of its own would fall back to
        // Material's black (unreadable on dark themes). The palette's ink is the default instead.
        CompositionLocalProvider(LocalControlTint provides appearance.controls, LocalAppearance provides appearance,
            LocalContentColor provides ink) { PrivateKeyboard.Provide(content) }
    }
}

/**
 * The app's type: the system sans with the tracking a familiar phone's own font uses at each size (tight at body sizes,
 * open at the smallest), instead of Material's wide default letter spacing. No downloaded fonts.
 */
internal fun appleTracking(size: Float): Float = when {
    size <= 11f -> .06f
    size <= 12f -> 0f
    size <= 13f -> -.08f
    size <= 14f -> -.15f
    size <= 15f -> -.23f
    size <= 16f -> -.31f
    size <= 17f -> -.43f
    size <= 20f -> -.45f
    size <= 22f -> -.26f
    size <= 24f -> .07f
    size <= 28f -> .36f
    else -> .37f
}

/**
 * Inter (SIL Open Font License 1.1, assets/licenses/Inter-OFL.txt), bundled: close to a familiar phone's own font, so
 * that font's tracking values fit it as they are.
 */
internal val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

private fun TextStyle.apple(): TextStyle = copy(fontFamily = Inter, letterSpacing = appleTracking(fontSize.value).sp)

internal val AppleTypography: Typography = Typography().run {
    copy(
        displayLarge = displayLarge.apple(), displayMedium = displayMedium.apple(), displaySmall = displaySmall.apple(),
        headlineLarge = headlineLarge.apple(), headlineMedium = headlineMedium.apple(), headlineSmall = headlineSmall.apple(),
        titleLarge = titleLarge.apple(), titleMedium = titleMedium.apple(), titleSmall = titleSmall.apple(),
        // Text with no style of its own uses bodyLarge: tracked in em so it stays right at whatever size it's given.
        bodyLarge = bodyLarge.copy(fontFamily = Inter, lineHeight = 1.29.em, letterSpacing = (-.022f).em),
        bodyMedium = bodyMedium.apple(), bodySmall = bodySmall.apple(),
        labelLarge = labelLarge.apple(), labelMedium = labelMedium.apple(), labelSmall = labelSmall.apple(),
    )
}

@Composable
internal fun AppButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val tint = LocalControlTint.current
    Button(onClick = onClick, modifier = modifier, enabled = enabled, colors = ButtonDefaults.buttonColors(
        containerColor = Color(MessageStyle.filledControl(tint)),
        contentColor = Color(MessageStyle.filledControlInk(tint)),
    ), content = content)
}
