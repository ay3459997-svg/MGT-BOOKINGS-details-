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
    primary = BrightAzure,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF163B70),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = OceanTeal,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF0E3E3B),
    onSecondaryContainer = Color(0xFFCCFBF1),
    tertiary = WarmGold,
    onTertiary = Color(0xFF1F1600),
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline,
    error = Color(0xFFF87171)
)

private val LightColorScheme = lightColorScheme(
    primary = RoyalCobalt,
    onPrimary = Color.White,
    primaryContainer = SoftBlueBg,
    onPrimaryContainer = DeepNavyCard,
    secondary = OceanTeal,
    onSecondary = Color.White,
    secondaryContainer = SoftTealBg,
    onSecondaryContainer = Color(0xFF0A4742),
    tertiary = WarmGold,
    onTertiary = Color(0xFF2B1C00),
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    error = StatusCancelled
)

val MgShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MgTravelsTheme(
    themeMode: String = "SYSTEM",
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        "DARK" -> true
        "LIGHT" -> false
        else -> isSystemInDarkTheme()
    }

    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = Typography,
        shapes = MgShapes,
        content = content
    )
}
