package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

val SnaporaLightColorScheme = lightColorScheme(
    primary = TerracottaCoral,
    onPrimary = Color.White,
    primaryContainer = TerracottaSoft,
    onPrimaryContainer = TerracottaDeep,
    secondary = BotanicalSage,
    onSecondary = Color.White,
    secondaryContainer = SageSoft,
    onSecondaryContainer = EspressoCharcoal,
    tertiary = MustardGold,
    onTertiary = EspressoCharcoal,
    background = WarmCream,
    onBackground = EspressoCharcoal,
    surface = SoftBeige,
    onSurface = EspressoCharcoal,
    surfaceVariant = LinenSurface,
    onSurfaceVariant = WarmSlateInk,
    surfaceContainerLowest = PaperIvory,
    surfaceContainerLow = WarmCream,
    surfaceContainer = SoftBeige,
    surfaceContainerHigh = LinenSurface,
    outline = SandBorder,
    outlineVariant = Color(0xFFE4DACD),
    error = Color(0xFFBA4949),
    onError = Color.White
)

val SnaporaShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

/**
 * Permanent Light Mode theme for RetroGrade.
 * Intentionally ignores Android system Dark Mode and dynamic color switching
 * to preserve RetroGrade's signature warm cream, vintage charcoal, and terracotta palette.
 */
@Composable
fun SnaporaTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = SnaporaLightColorScheme,
        typography = SnaporaTypography,
        shapes = SnaporaShapes,
        content = content
    )
}
