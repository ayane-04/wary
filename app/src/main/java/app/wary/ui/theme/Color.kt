package app.wary.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

val Iris = Color(0xFF8B7CFF)
val IrisDeep = Color(0xFF5B4BDB)
val Mint = Color(0xFF3DDBB0)
val MintDeep = Color(0xFF0E8A6A)

val Night0 = Color(0xFF0A0C11)
val Night1 = Color(0xFF11141B)
val Night2 = Color(0xFF181C25)
val Night3 = Color(0xFF222836)
val NightOutline = Color(0xFF2E3546)
val NightText = Color(0xFFE8EBF2)
val NightTextMuted = Color(0xFF9AA3B5)

val Day0 = Color(0xFFF6F7FB)
val Day1 = Color(0xFFFFFFFF)
val Day2 = Color(0xFFEEF0F6)
val Day3 = Color(0xFFE3E6EF)
val DayOutline = Color(0xFFCDD2DE)
val DayText = Color(0xFF11141B)
val DayTextMuted = Color(0xFF5B6475)

@Immutable
data class VerdictColors(
    val danger: Color,
    val dangerContainer: Color,
    val onDangerContainer: Color,
    val caution: Color,
    val cautionContainer: Color,
    val onCautionContainer: Color,
    val clear: Color,
    val clearContainer: Color,
    val onClearContainer: Color,
    val unknown: Color,
    val unknownContainer: Color,
    val onUnknownContainer: Color,
    val gain: Color,
    val loss: Color,
)

val DarkVerdictColors = VerdictColors(
    danger = Color(0xFFFF6B6E),
    dangerContainer = Color(0xFF3A1519),
    onDangerContainer = Color(0xFFFFD9DA),
    caution = Color(0xFFFFB648),
    cautionContainer = Color(0xFF3A2A10),
    onCautionContainer = Color(0xFFFFE3B8),
    clear = Color(0xFF41D98D),
    clearContainer = Color(0xFF0F3324),
    onClearContainer = Color(0xFFC8F5DD),
    unknown = Color(0xFF9AA3B5),
    unknownContainer = Color(0xFF232937),
    onUnknownContainer = Color(0xFFDDE2EC),
    gain = Color(0xFF41D98D),
    loss = Color(0xFFFF6B6E),
)

val LightVerdictColors = VerdictColors(
    danger = Color(0xFFC62833),
    dangerContainer = Color(0xFFFFE4E5),
    onDangerContainer = Color(0xFF5C0A11),
    caution = Color(0xFFA35F00),
    cautionContainer = Color(0xFFFFEFD6),
    onCautionContainer = Color(0xFF4A2B00),
    clear = Color(0xFF0E7A4F),
    clearContainer = Color(0xFFDDF6E8),
    onClearContainer = Color(0xFF053A24),
    unknown = Color(0xFF5B6475),
    unknownContainer = Color(0xFFE9ECF3),
    onUnknownContainer = Color(0xFF232937),
    gain = Color(0xFF0E7A4F),
    loss = Color(0xFFC62833),
)

val LocalVerdictColors = staticCompositionLocalOf { DarkVerdictColors }
