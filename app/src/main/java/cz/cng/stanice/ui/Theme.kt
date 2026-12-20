package cz.cng.stanice.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val light = lightColorScheme(
    primary = Color(0xFF00677F), onPrimary = Color.White,
    primaryContainer = Color(0xFFB7EAFF), onPrimaryContainer = Color(0xFF001F28),
    secondary = Color(0xFF4C626B), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3E5EE), onSecondaryContainer = Color(0xFF0A1F27),
    tertiary = Color(0xFF8A5100), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDCBD), onTertiaryContainer = Color(0xFF2C1600),
    background = Color(0xFFF4F7F9), onBackground = Color(0xFF171C1F),
    surface = Color(0xFFF4F7F9), onSurface = Color(0xFF171C1F),
    surfaceVariant = Color(0xFFDCE4E9), onSurfaceVariant = Color(0xFF465157),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFE3E9ED),
    surfaceContainerHighest = Color(0xFFDDE4E8),
    outline = Color(0xFF70797E), outlineVariant = Color(0xFFDFE6EA),
)

private val dark = darkColorScheme(
    primary = Color(0xFF6FD2F3), onPrimary = Color(0xFF003543),
    primaryContainer = Color(0xFF004E61), onPrimaryContainer = Color(0xFFB7EAFF),
    secondary = Color(0xFFB7C9D2), onSecondary = Color(0xFF22333B),
    secondaryContainer = Color(0xFF384A52), onSecondaryContainer = Color(0xFFD3E5EE),
    tertiary = Color(0xFFFFB86E), onTertiary = Color(0xFF492900),
    tertiaryContainer = Color(0xFF693C00), onTertiaryContainer = Color(0xFFFFDCBD),
    background = Color(0xFF0B1114), onBackground = Color(0xFFDEE3E6),
    surface = Color(0xFF0B1114), onSurface = Color(0xFFDEE3E6),
    surfaceVariant = Color(0xFF3F484D), onSurfaceVariant = Color(0xFFBFC8CD),
    surfaceContainerLowest = Color(0xFF090F11), surfaceContainerLow = Color(0xFF141C20),
    surfaceContainer = Color(0xFF10181B), surfaceContainerHigh = Color(0xFF1E282D),
    surfaceContainerHighest = Color(0xFF28343A),
    outline = Color(0xFF899297), outlineVariant = Color(0xFF263237),
)

/** Digits of equal width keep columns of numbers aligned. */
private val appTypography = Typography().run {
    val n = "tnum"
    copy(
        displayMedium = displayMedium.copy(fontFeatureSettings = n, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp),
        displaySmall = displaySmall.copy(fontFeatureSettings = n, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        titleLarge = titleLarge.copy(fontFeatureSettings = n, fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontFeatureSettings = n, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        bodyLarge = bodyLarge.copy(fontFeatureSettings = n, letterSpacing = 0.1.sp),
        bodyMedium = bodyMedium.copy(fontFeatureSettings = n, letterSpacing = 0.1.sp),
    )
}

/** Background of the main card, dark enough for white text in both modes. */
@Composable
fun heroBrush() = Brush.linearGradient(
    if (isDark()) listOf(Color(0xFF0C4150), Color(0xFF0A2A36)) else listOf(Color(0xFF00708A), Color(0xFF004B5E)),
)

@Composable
fun isDark() = MaterialTheme.colorScheme.background.luminanceIsDark()

/** Fixed chart colours: the colour belongs to the person, never to the order. */
val seriesLight = listOf(Color(0xFF257DE0), Color(0xFFF47230), Color(0xFF00B894), Color(0xFFF2A600), Color(0xFFEE7FAC), Color(0xFF008A17))
val seriesDark = listOf(Color(0xFF338CED), Color(0xFFE76624), Color(0xFF00A888), Color(0xFFD28E05), Color(0xFFE24D8B), Color(0xFF0AAC23))

@Composable
fun seriesColors() = if (isDark()) seriesDark else seriesLight

private fun Color.luminanceIsDark() = red * 0.3f + green * 0.6f + blue * 0.1f < 0.5f

@Composable
fun AppTheme(dynamic: Boolean = false, darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme = when {
        dynamic && Build.VERSION.SDK_INT >= 31 ->
            if (darkTheme) dynamicDarkColorScheme(LocalContext.current) else dynamicLightColorScheme(LocalContext.current)
        darkTheme -> dark
        else -> light
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = appTypography,
        shapes = Shapes(medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(20.dp)),
        content = content,
    )
}
