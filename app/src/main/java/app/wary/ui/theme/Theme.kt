package app.wary.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkScheme = darkColorScheme(
    primary = Iris,
    onPrimary = Night0,
    primaryContainer = Color(0xFF2A2463),
    onPrimaryContainer = Color(0xFFE3DFFF),
    secondary = Mint,
    onSecondary = Night0,
    secondaryContainer = Color(0xFF0F3A30),
    onSecondaryContainer = Color(0xFFBFF5E4),
    tertiary = Color(0xFFFFB648),
    background = Night0,
    onBackground = NightText,
    surface = Night0,
    onSurface = NightText,
    surfaceVariant = Night2,
    onSurfaceVariant = NightTextMuted,
    surfaceContainerLowest = Night0,
    surfaceContainerLow = Night1,
    surfaceContainer = Night1,
    surfaceContainerHigh = Night2,
    surfaceContainerHighest = Night3,
    outline = NightOutline,
    outlineVariant = Color(0xFF232937),
    error = Color(0xFFFF6B6E),
    onError = Night0,
)

private val LightScheme = lightColorScheme(
    primary = IrisDeep,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6E2FF),
    onPrimaryContainer = Color(0xFF1C1360),
    secondary = MintDeep,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCFF5E9),
    onSecondaryContainer = Color(0xFF00382B),
    tertiary = Color(0xFFA35F00),
    background = Day0,
    onBackground = DayText,
    surface = Day0,
    onSurface = DayText,
    surfaceVariant = Day2,
    onSurfaceVariant = DayTextMuted,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Day1,
    surfaceContainer = Day1,
    surfaceContainerHigh = Day2,
    surfaceContainerHighest = Day3,
    outline = DayOutline,
    outlineVariant = Color(0xFFE1E4EC),
    error = Color(0xFFC62833),
    onError = Color.White,
)

val WaryShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun WaryTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val scheme = if (darkTheme) DarkScheme else LightScheme
    val verdict = if (darkTheme) DarkVerdictColors else LightVerdictColors
    CompositionLocalProvider(LocalVerdictColors provides verdict) {
        MaterialTheme(
            colorScheme = scheme,
            typography = WaryTypography,
            shapes = WaryShapes,
            content = content,
        )
    }
}

object WaryThemeExt {
    val verdict: VerdictColors
        @Composable @ReadOnlyComposable get() = LocalVerdictColors.current
}
