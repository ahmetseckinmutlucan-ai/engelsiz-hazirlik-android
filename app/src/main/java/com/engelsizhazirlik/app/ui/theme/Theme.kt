package com.engelsizhazirlik.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.engelsizhazirlik.app.domain.model.AppThemeMode

private val StandardLightColors: ColorScheme = lightColorScheme(
    primary = BrandBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E6F2),
    onPrimaryContainer = Color(0xFF001D33),
    secondary = SafeGreen,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFC8F0D6),
    onSecondaryContainer = Color(0xFF00210D),
    tertiary = BrandAmber,
    onTertiary = Color.White,
    background = Color(0xFFFBFDFE),
    onBackground = Color(0xFF12161A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF12161A),
    surfaceVariant = Color(0xFFE7EDF2),
    onSurfaceVariant = Color(0xFF2D3842),
    outline = Color(0xFF536270),
    error = AlertRed,
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002)
)

private val StandardDarkColors: ColorScheme = darkColorScheme(
    primary = Color(0xFF8CCBF2),
    onPrimary = Color(0xFF00273F),
    primaryContainer = Color(0xFF0B466C),
    onPrimaryContainer = Color(0xFFE0F1FF),
    secondary = SafeGreenLight,
    onSecondary = Color(0xFF003819),
    secondaryContainer = Color(0xFF0B522A),
    onSecondaryContainer = Color(0xFFD6F9E1),
    tertiary = BrandGold,
    onTertiary = Color(0xFF2E2300),
    background = Color(0xFF0E1318),
    onBackground = Color(0xFFF0F4F8),
    surface = Color(0xFF161D24),
    onSurface = Color(0xFFF0F4F8),
    surfaceVariant = Color(0xFF24303B),
    onSurfaceVariant = Color(0xFFD0DCE6),
    outline = Color(0xFF8FA2B2),
    error = AlertRedLight,
    onError = Color(0xFF5F000A),
    errorContainer = Color(0xFF8A0016),
    onErrorContainer = Color(0xFFFFDAD6)
)

private val HighContrastLightColors: ColorScheme = lightColorScheme(
    primary = HcLightPrimary,
    onPrimary = HcLightOnPrimary,
    primaryContainer = Color(0xFFD6E4FF),
    onPrimaryContainer = Color(0xFF000000),
    secondary = HcLightSecondary,
    onSecondary = HcLightOnSecondary,
    secondaryContainer = Color(0xFFC2F0D3),
    onSecondaryContainer = Color(0xFF000000),
    tertiary = Color(0xFF5D3A00),
    onTertiary = Color.White,
    background = HcLightBg,
    onBackground = HcLightOnBg,
    surface = HcLightSurface,
    onSurface = HcLightOnBg,
    surfaceVariant = Color(0xFFE2E8EF),
    onSurfaceVariant = HcLightOnBg,
    outline = HcLightOutline,
    error = HcLightError,
    onError = Color.White,
    errorContainer = Color(0xFFFFD8D8),
    onErrorContainer = Color(0xFF000000)
)

private val HighContrastDarkColors: ColorScheme = darkColorScheme(
    primary = HcDarkPrimary,
    onPrimary = HcDarkOnPrimary,
    primaryContainer = Color(0xFF003B5C),
    onPrimaryContainer = Color.White,
    secondary = HcDarkSecondary,
    onSecondary = HcDarkOnSecondary,
    secondaryContainer = Color(0xFF0B4624),
    onSecondaryContainer = Color.White,
    tertiary = BrandGold,
    onTertiary = Color.Black,
    background = HcDarkBg,
    onBackground = HcDarkOnBg,
    surface = HcDarkSurface,
    onSurface = HcDarkOnBg,
    surfaceVariant = Color(0xFF202020),
    onSurfaceVariant = Color.White,
    outline = HcDarkOutline,
    error = HcDarkError,
    onError = Color.Black,
    errorContainer = Color(0xFF690005),
    onErrorContainer = Color.White
)

private val HighContrastYellowBlackColors: ColorScheme = darkColorScheme(
    primary = YellowBlackFg,
    onPrimary = YellowBlackOnPrimary,
    primaryContainer = Color(0xFF332D00),
    onPrimaryContainer = YellowBlackFg,
    secondary = YellowBlackSecondary,
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF2B2B00),
    onSecondaryContainer = YellowBlackFg,
    tertiary = YellowBlackFg,
    onTertiary = Color.Black,
    background = YellowBlackBg,
    onBackground = YellowBlackFg,
    surface = YellowBlackSurface,
    onSurface = YellowBlackFg,
    surfaceVariant = Color(0xFF242200),
    onSurfaceVariant = YellowBlackFg,
    outline = YellowBlackFg,
    error = YellowBlackError,
    onError = Color.Black,
    errorContainer = Color(0xFF5A0000),
    onErrorContainer = YellowBlackFg
)

@Composable
fun EngelsizHazirlikTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM_DEFAULT,
    fontScalePercent: Int = 100,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val colorScheme = when (themeMode) {
        AppThemeMode.SYSTEM_DEFAULT -> if (systemDark) StandardDarkColors else StandardLightColors
        AppThemeMode.HIGH_CONTRAST_LIGHT -> HighContrastLightColors
        AppThemeMode.HIGH_CONTRAST_DARK -> HighContrastDarkColors
        AppThemeMode.HIGH_CONTRAST_YELLOW_BLACK -> HighContrastYellowBlackColors
    }

    val clampedMultiplier = (fontScalePercent.coerceIn(85, 200)) / 100f
    val currentDensity = LocalDensity.current
    val scaledDensity = Density(
        density = currentDensity.density,
        fontScale = (currentDensity.fontScale * clampedMultiplier).coerceIn(0.85f, 3.5f)
    )

    CompositionLocalProvider(LocalDensity provides scaledDensity) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = EngelsizTypography,
            content = content
        )
    }
}
