package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = SaffronAmber,
    onPrimary = SaffronAmberDark,
    primaryContainer = SaffronAmberContainer,
    onPrimaryContainer = OnSaffronAmberContainer,
    secondary = JadeTeal,
    onSecondary = JadeTealDark,
    secondaryContainer = JadeTealContainer,
    onSecondaryContainer = OnJadeTealContainer,
    tertiary = CoralAlert,
    onTertiary = OnCoralAlert,
    tertiaryContainer = CoralContainer,
    onTertiaryContainer = OnCoralContainer,
    background = ObsidianBackground,
    onBackground = ObsidianOnBackground,
    surface = ObsidianSurface,
    onSurface = ObsidianOnSurface,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = ObsidianOnSurfaceVariant,
    surfaceContainerLowest = ObsidianBackground,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceVariant,
    surfaceContainerHigh = ObsidianSurfaceHigh,
    surfaceContainerHighest = Color(0xFF2D3546),
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineVariant,
    error = CoralAlert,
    onError = OnCoralAlert,
    errorContainer = CoralContainer,
    onErrorContainer = OnCoralContainer
)

private val LightColorScheme = lightColorScheme(
    primary = SaffronDeep,
    onPrimary = Color.White,
    primaryContainer = SaffronLightContainer,
    onPrimaryContainer = OnSaffronLightContainer,
    secondary = JadeDeep,
    onSecondary = Color.White,
    secondaryContainer = JadeLightContainer,
    onSecondaryContainer = OnJadeLightContainer,
    tertiary = CoralDeep,
    onTertiary = Color.White,
    tertiaryContainer = CoralLightContainer,
    onTertiaryContainer = OnCoralLightContainer,
    background = IvoryBackground,
    onBackground = IvoryOnBackground,
    surface = IvorySurface,
    onSurface = IvoryOnSurface,
    surfaceVariant = IvorySurfaceVariant,
    onSurfaceVariant = IvoryOnSurfaceVariant,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFDFBF8),
    surfaceContainer = IvorySurfaceVariant,
    surfaceContainerHigh = IvorySurfaceHigh,
    surfaceContainerHighest = Color(0xFFE1D8CA),
    outline = IvoryOutline,
    outlineVariant = IvoryOutlineVariant,
    error = CoralDeep,
    onError = Color.White,
    errorContainer = CoralLightContainer,
    onErrorContainer = OnCoralLightContainer
)

val RJShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

enum class AppThemeMode(val label: String) {
    DARK("Dark"),
    LIGHT("Light"),
    SYSTEM("Auto");

    companion object {
        fun fromRaw(raw: String?): AppThemeMode =
            entries.firstOrNull { it.name == raw } ?: DARK
    }
}

@Composable
fun RJAssistantTheme(
    themeMode: AppThemeMode = AppThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colors = if (useDark) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colors,
        typography = RJTypography,
        shapes = RJShapes,
        content = content
    )
}
