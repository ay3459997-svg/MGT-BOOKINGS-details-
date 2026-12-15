package com.mgtravels.desktop.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mgtravels.shared.core.AppLanguage

val LocalDesktopLanguage = compositionLocalOf { AppLanguage.EN }

// Brand & Primary Palette — Matching MG TRAVELS Android Branding
val RoyalCobalt = Color(0xFF1D63DC)
val BrightAzure = Color(0xFF2176FF)
val DeepNavySidebar = Color(0xFF0E2239)
val DeepNavyCard = Color(0xFF102A43)
val OceanTeal = Color(0xFF0D9488)
val WarmGold = Color(0xFFF59E0B)
val WhatsAppGreen = Color(0xFF16A34A)
val SoftEmeraldBg = Color(0xFFE8FAF0)
val SoftBlueBg = Color(0xFFEEF4FF)
val SoftAmberBg = Color(0xFFFFF5E6)
val SoftRoseBg = Color(0xFFFFECEF)
val SoftTealBg = Color(0xFFE6F7F5)

val LightBackground = Color(0xFFF4F7FB)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFEAF0F8)
val LightOnSurface = Color(0xFF0F172A)
val LightOnSurfaceVariant = Color(0xFF475569)
val LightOutline = Color(0xFFD5DFEC)

val DarkBackground = Color(0xFF09111E)
val DarkSurface = Color(0xFF111C2E)
val DarkSurfaceVariant = Color(0xFF1A2942)
val DarkOnSurface = Color(0xFFF1F5F9)
val DarkOnSurfaceVariant = Color(0xFF94A3B8)
val DarkOutline = Color(0xFF273954)

val StatusConfirmed = Color(0xFF16A34A)
val StatusOngoing = Color(0xFF2563EB)
val StatusCompleted = Color(0xFF0D9488)
val StatusCancelled = Color(0xFFDC2626)
val StatusPending = Color(0xFFD97706)

val DisplayFontFamily = FontFamily(
    Font(resource = "fonts/space_grotesk.ttf", weight = FontWeight.Normal),
    Font(resource = "fonts/space_grotesk.ttf", weight = FontWeight.SemiBold),
    Font(resource = "fonts/space_grotesk.ttf", weight = FontWeight.Bold)
)

val BodyFontFamily = FontFamily(
    Font(resource = "fonts/plus_jakarta_sans.ttf", weight = FontWeight.Normal),
    Font(resource = "fonts/plus_jakarta_sans.ttf", weight = FontWeight.Medium),
    Font(resource = "fonts/plus_jakarta_sans.ttf", weight = FontWeight.SemiBold),
    Font(resource = "fonts/plus_jakarta_sans.ttf", weight = FontWeight.Bold)
)

val MonoFontFamily = FontFamily(
    Font(resource = "fonts/jetbrains_mono.ttf", weight = FontWeight.Normal),
    Font(resource = "fonts/jetbrains_mono.ttf", weight = FontWeight.Medium)
)

val DesktopTypography = Typography(
    displaySmall = TextStyle(fontFamily = DisplayFontFamily, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 36.sp),
    headlineMedium = TextStyle(fontFamily = DisplayFontFamily, fontWeight = FontWeight.Bold, fontSize = 23.sp, lineHeight = 29.sp),
    headlineSmall = TextStyle(fontFamily = DisplayFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 25.sp),
    titleLarge = TextStyle(fontFamily = DisplayFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 23.sp),
    titleMedium = TextStyle(fontFamily = BodyFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 21.sp),
    titleSmall = TextStyle(fontFamily = BodyFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, lineHeight = 19.sp),
    bodyLarge = TextStyle(fontFamily = BodyFontFamily, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodyMedium = TextStyle(fontFamily = BodyFontFamily, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
    bodySmall = TextStyle(fontFamily = BodyFontFamily, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = BodyFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp),
    labelMedium = TextStyle(fontFamily = BodyFontFamily, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = MonoFontFamily, fontWeight = FontWeight.Medium, fontSize = 10.sp, lineHeight = 14.sp)
)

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
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

@Composable
fun MgTravelsDesktopTheme(
    themeMode: String = "LIGHT",
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        "DARK" -> true
        "LIGHT" -> false
        else -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = DesktopTypography,
        shapes = MgShapes,
        content = content
    )
}
