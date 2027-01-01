package com.kodra.ide.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

private val ColorContainerCyan = androidx.compose.ui.graphics.Color(0xFF0E2A36)
private val ColorElevatedHighest = androidx.compose.ui.graphics.Color(0xFF253244)

private val KodraDarkColorScheme = darkColorScheme(
    primary = CyanAccent,
    onPrimary = ObsidianBg,
    primaryContainer = ColorContainerCyan,
    onPrimaryContainer = CyanAccent,
    secondary = IndigoAccent,
    onSecondary = ObsidianBg,
    secondaryContainer = IndigoContainer,
    onSecondaryContainer = IndigoAccent,
    tertiary = EmeraldAccent,
    onTertiary = ObsidianBg,
    tertiaryContainer = EmeraldContainer,
    onTertiaryContainer = EmeraldAccent,
    error = RoseError,
    onError = ObsidianBg,
    errorContainer = RoseContainer,
    onErrorContainer = RoseError,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceElevated,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    surfaceContainerHighest = ColorElevatedHighest,
    outline = ObsidianBorder,
    outlineVariant = ObsidianBorderSubtle
)

val KodraShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(22.dp)
)

val LocalEditorSyntaxTheme = staticCompositionLocalOf { ObsidianDarkSyntaxTheme }

@Composable
fun KodraIdeTheme(
    editorThemeId: String = "obsidian",
    content: @Composable () -> Unit
) {
    val syntaxTheme = editorThemeById(editorThemeId)
    CompositionLocalProvider(LocalEditorSyntaxTheme provides syntaxTheme) {
        MaterialTheme(
            colorScheme = KodraDarkColorScheme,
            typography = KodraTypography,
            shapes = KodraShapes,
            content = content
        )
    }
}
