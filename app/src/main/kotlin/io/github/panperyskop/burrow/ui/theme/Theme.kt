package io.github.panperyskop.burrow.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.panperyskop.burrow.R

private val Night = darkColorScheme(
    primary = Color(0xFFA99BFF),
    onPrimary = Color(0xFF1E1258),
    primaryContainer = Color(0xFF4A3BB8),
    onPrimaryContainer = Color(0xFFE6E0FF),
    inversePrimary = Color(0xFF5440D6),
    secondary = Color(0xFFC6BEE8),
    onSecondary = Color(0xFF2A2448),
    secondaryContainer = Color(0xFF3B3557),
    onSecondaryContainer = Color(0xFFE7E1FF),
    tertiary = Color(0xFF7FDCA4),
    onTertiary = Color(0xFF00391C),
    tertiaryContainer = Color(0xFF1C5235),
    onTertiaryContainer = Color(0xFFB4F5CC),
    error = Color(0xFFFF8A75),
    onError = Color(0xFF5A1003),
    errorContainer = Color(0xFF5B2A24),
    onErrorContainer = Color(0xFFFFDAD2),
    background = Color(0xFF16141F),
    onBackground = Color(0xFFEAE6F5),
    surface = Color(0xFF16141F),
    onSurface = Color(0xFFEAE6F5),
    surfaceVariant = Color(0xFF353145),
    onSurfaceVariant = Color(0xFFBDB6D0),
    outline = Color(0xFF8A839E),
    outlineVariant = Color(0xFF433E57),
    inverseSurface = Color(0xFFEAE6F5),
    inverseOnSurface = Color(0xFF2C2939),
    surfaceBright = Color(0xFF3D394E),
    surfaceDim = Color(0xFF16141F),
    surfaceContainerLowest = Color(0xFF100E17),
    surfaceContainerLow = Color(0xFF1C1A27),
    surfaceContainer = Color(0xFF221F2F),
    surfaceContainerHigh = Color(0xFF2B283A),
    surfaceContainerHighest = Color(0xFF363247),
)

private val Day = lightColorScheme(
    primary = Color(0xFF5440D6),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDED7FF),
    onPrimaryContainer = Color(0xFF1B0A6B),
    inversePrimary = Color(0xFFA99BFF),
    secondary = Color(0xFF5C5480),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCFC5F3),
    onSecondaryContainer = Color(0xFF1F1A35),
    tertiary = Color(0xFF12704A),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFB9F0D0),
    onTertiaryContainer = Color(0xFF00351F),
    error = Color(0xFFB7331B),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD2),
    onErrorContainer = Color(0xFF5A1003),
    background = Color(0xFFF5F3FC),
    onBackground = Color(0xFF1B1828),
    surface = Color(0xFFF5F3FC),
    onSurface = Color(0xFF1B1828),
    surfaceVariant = Color(0xFFD9D3EC),
    onSurfaceVariant = Color(0xFF514B64),
    outline = Color(0xFF7A738E),
    outlineVariant = Color(0xFFCBC4DD),
    inverseSurface = Color(0xFF302D3E),
    inverseOnSurface = Color(0xFFF2EEFC),
    surfaceBright = Color(0xFFF5F3FC),
    surfaceDim = Color(0xFFD9D3EC),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFEFECF9),
    surfaceContainer = Color(0xFFE9E5F6),
    surfaceContainerHigh = Color(0xFFE2DDF2),
    surfaceContainerHighest = Color(0xFFDAD4ED),
)

private fun display(weight: Int) =
    Font(R.font.funnel_display, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

private fun sans(weight: Int) =
    Font(R.font.funnel_sans, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

val FunnelDisplay = FontFamily(display(500), display(600), display(700), display(800))
val FunnelSans = FontFamily(sans(400), sans(500), sans(600), sans(700))
val Mono = FontFamily(
    Font(R.font.jetbrains_mono_regular),
    Font(R.font.jetbrains_mono_bold, FontWeight.Bold),
    Font(R.font.jetbrains_mono_italic, FontWeight.Normal, FontStyle.Italic),
)

private fun loud(size: Int, line: Int, weight: Int, tight: Double) = TextStyle(
    fontFamily = FunnelDisplay,
    fontWeight = FontWeight(weight),
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tight.em,
)

private fun plain(size: Int, line: Int, weight: Int) = TextStyle(
    fontFamily = FunnelSans,
    fontWeight = FontWeight(weight),
    fontSize = size.sp,
    lineHeight = line.sp,
)

private val Type = Typography(
    displayLarge = loud(60, 58, 700, -0.035),
    displayMedium = loud(46, 46, 700, -0.03),
    displaySmall = loud(36, 38, 700, -0.025),
    headlineLarge = loud(32, 36, 700, -0.02),
    headlineMedium = loud(27, 31, 700, -0.015),
    headlineSmall = loud(23, 28, 600, -0.01),
    titleLarge = loud(21, 26, 600, -0.005),
    titleMedium = plain(17, 23, 600),
    titleSmall = plain(15, 20, 600),
    bodyLarge = plain(17, 24, 400),
    bodyMedium = plain(15, 21, 400),
    bodySmall = plain(13, 18, 400),
    labelLarge = plain(15, 20, 600),
    labelMedium = plain(13, 17, 600),
    labelSmall = plain(12, 15, 600),
)

private val Corners = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

val LocalDark = staticCompositionLocalOf { true }

enum class Look { System, Light, Dark }

@Composable
fun BurrowTheme(look: Look, wallpaper: Boolean, content: @Composable () -> Unit) {
    val dark = when (look) {
        Look.System -> isSystemInDarkTheme()
        Look.Light -> false
        Look.Dark -> true
    }
    val context = LocalContext.current
    val colors: ColorScheme = when {
        wallpaper && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Night
        else -> Day
    }
    CompositionLocalProvider(LocalDark provides dark) {
        MaterialExpressiveTheme(
            colorScheme = colors,
            motionScheme = MotionScheme.expressive(),
            shapes = Corners,
            typography = Type,
            content = content,
        )
    }
}
