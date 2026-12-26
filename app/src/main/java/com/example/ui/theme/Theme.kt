package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val SnaporaLightScheme = lightColorScheme(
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

private val SnaporaDarkScheme = darkColorScheme(
    primary = TerracottaGlow,
    onPrimary = DarkroomBg,
    primaryContainer = Color(0xFF4D2A20),
    onPrimaryContainer = TerracottaSoft,
    secondary = Color(0xFF8FB096),
    onSecondary = DarkroomBg,
    secondaryContainer = Color(0xFF28372B),
    onSecondaryContainer = SageSoft,
    tertiary = MustardGold,
    onTertiary = DarkroomBg,
    background = DarkroomBg,
    onBackground = DarkroomText,
    surface = DarkroomSurface,
    onSurface = DarkroomText,
    surfaceVariant = DarkroomSurfaceHigh,
    onSurfaceVariant = DarkroomMuted,
    surfaceContainerLowest = DarkroomBg,
    surfaceContainerLow = DarkroomSurface,
    surfaceContainer = DarkroomSurface,
    surfaceContainerHigh = DarkroomSurfaceHigh,
    outline = DarkroomBorder,
    outlineVariant = Color(0xFF332D28),
    error = Color(0xFFE07A7A),
    onError = DarkroomBg
)

val SnaporaShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun SnaporaTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) SnaporaDarkScheme else SnaporaLightScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = SnaporaTypography,
        shapes = SnaporaShapes,
        content = content
    )
}
