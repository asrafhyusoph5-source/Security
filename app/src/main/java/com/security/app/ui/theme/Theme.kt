package com.security.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val SecurityDarkColorScheme = darkColorScheme(
    primary = CrimsonPrimary,
    onPrimary = PureWhite,
    primaryContainer = CrimsonContainer,
    onPrimaryContainer = OnCrimsonContainer,
    secondary = PureWhite,
    onSecondary = SecurityBlack,
    secondaryContainer = SecuritySurfaceHigh,
    onSecondaryContainer = PureWhite,
    tertiary = ProtectedGreen,
    onTertiary = SecurityBlack,
    tertiaryContainer = ProtectedGreenContainer,
    onTertiaryContainer = ProtectedGreen,
    background = SecurityBlack,
    onBackground = PureWhite,
    surface = SecuritySurface,
    onSurface = PureWhite,
    surfaceVariant = SecuritySurfaceElevated,
    onSurfaceVariant = MutedSlate,
    surfaceContainerLowest = SecurityBlack,
    surfaceContainerLow = SecuritySurface,
    surfaceContainer = SecuritySurfaceElevated,
    surfaceContainerHigh = SecuritySurfaceHigh,
    outline = SecurityBorder,
    outlineVariant = SecurityBorder,
    error = CrimsonBright,
    onError = SecurityBlack,
    errorContainer = CrimsonDeep,
    onErrorContainer = OnCrimsonContainer
)

private val SecurityLightColorScheme = lightColorScheme(
    primary = CrimsonPrimary,
    onPrimary = PureWhite,
    primaryContainer = OnCrimsonContainer,
    onPrimaryContainer = CrimsonDeep,
    secondary = SecuritySurfaceHigh,
    onSecondary = PureWhite,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurface,
    onSurfaceVariant = DimSlate,
    error = CrimsonDeep,
    onError = PureWhite
)

val SecurityShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun SecurityTheme(
    darkTheme: Boolean = true, // Dark-first tactical security theme
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) SecurityDarkColorScheme else SecurityLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = SecurityTypography,
        shapes = SecurityShapes,
        content = content
    )
}
