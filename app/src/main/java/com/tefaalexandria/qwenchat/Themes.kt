package com.tefaalexandria.qwenchat

import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow

/** Colors the whole UI is drawn from; one palette per theme per light/dark. */
data class Palette(
    val bg: Color,
    val text: Color,
    val muted: Color,
    val userBubble: Color,
    val inputBg: Color,
    val inputBorder: Color,
    val sendBg: Color,
    val sendIcon: Color,
    val sendDisabledBg: Color,
    val drawerBg: Color,
    val selectedRow: Color,
    val error: Color,
    val accent: Color = Color(0xFF0D0D0D)
)

/**
 * One look for the app. Each theme keeps the feel of the assistant it is
 * named after: ChatGPT's neutral monochrome, Gemini's blue tints and pill
 * shapes, a code editor's slate and monospace accent, Instinct's deep green,
 * and a plain dark.
 */
data class AppTheme(
    val id: String,
    val label: String,
    val light: Palette,
    val dark: Palette
)

val AppThemes: List<AppTheme> = listOf(
    AppTheme(
        id = "chatgpt",
        label = "ChatGPT",
        light = Palette(
            bg = Color(0xFFFFFFFF), text = Color(0xFF0D0D0D), muted = Color(0xFF5D5D5D),
            userBubble = Color(0xFFF4F4F4), inputBg = Color(0xFFF4F4F4),
            inputBorder = Color(0xFFE5E5E5), sendBg = Color(0xFF0D0D0D),
            sendIcon = Color(0xFFFFFFFF), sendDisabledBg = Color(0xFFD7D7D7),
            drawerBg = Color(0xFFF9F9F9), selectedRow = Color(0xFFECECEC),
            error = Color(0xFFB3261E), accent = Color(0xFF0D0D0D)
        ),
        dark = Palette(
            bg = Color(0xFF212121), text = Color(0xFFECECEC), muted = Color(0xFFB4B4B4),
            userBubble = Color(0xFF2F2F2F), inputBg = Color(0xFF2F2F2F),
            inputBorder = Color(0xFF424242), sendBg = Color(0xFFFFFFFF),
            sendIcon = Color(0xFF0D0D0D), sendDisabledBg = Color(0xFF424242),
            drawerBg = Color(0xFF171717), selectedRow = Color(0xFF2F2F2F),
            error = Color(0xFFF2B8B5), accent = Color(0xFFFFFFFF)
        )
    ),
    AppTheme(
        id = "gemini",
        label = "Gemini",
        light = Palette(
            bg = Color(0xFFFFFFFF), text = Color(0xFF1F1F1F), muted = Color(0xFF5F6368),
            userBubble = Color(0xFFE8F0FE), inputBg = Color(0xFFF0F4F9),
            inputBorder = Color(0xFFD2E3FC), sendBg = Color(0xFF4285F4),
            sendIcon = Color(0xFFFFFFFF), sendDisabledBg = Color(0xFFC6DAFC),
            drawerBg = Color(0xFFF8FAFD), selectedRow = Color(0xFFE3EDFB),
            error = Color(0xFFD93025), accent = Color(0xFF4285F4)
        ),
        dark = Palette(
            bg = Color(0xFF131314), text = Color(0xFFE3E3E3), muted = Color(0xFF9AA0A6),
            userBubble = Color(0xFF1F2A3A), inputBg = Color(0xFF1E1F20),
            inputBorder = Color(0xFF2A3B52), sendBg = Color(0xFF8AB4F8),
            sendIcon = Color(0xFF0B1B33), sendDisabledBg = Color(0xFF2F3A46),
            drawerBg = Color(0xFF0E0F10), selectedRow = Color(0xFF1F2A3A),
            error = Color(0xFFF28B82), accent = Color(0xFF8AB4F8)
        )
    ),
    AppTheme(
        id = "code",
        label = "كود",
        light = Palette(
            bg = Color(0xFFFFFFFF), text = Color(0xFF1F2328), muted = Color(0xFF57606A),
            userBubble = Color(0xFFEAEEF2), inputBg = Color(0xFFF6F8FA),
            inputBorder = Color(0xFFD0D7DE), sendBg = Color(0xFF1F883D),
            sendIcon = Color(0xFFFFFFFF), sendDisabledBg = Color(0xFFB9C0C8),
            drawerBg = Color(0xFFF6F8FA), selectedRow = Color(0xFFEAEEF2),
            error = Color(0xFFCF222E), accent = Color(0xFF0969DA)
        ),
        dark = Palette(
            bg = Color(0xFF0D1117), text = Color(0xFFE6EDF3), muted = Color(0xFF8B949E),
            userBubble = Color(0xFF161B22), inputBg = Color(0xFF161B22),
            inputBorder = Color(0xFF30363D), sendBg = Color(0xFF238636),
            sendIcon = Color(0xFFFFFFFF), sendDisabledBg = Color(0xFF21262D),
            drawerBg = Color(0xFF010409), selectedRow = Color(0xFF161B22),
            error = Color(0xFFF85149), accent = Color(0xFF58A6FF)
        )
    ),
    AppTheme(
        id = "instinct",
        label = "Instinct",
        light = Palette(
            bg = Color(0xFFF7FAF8), text = Color(0xFF0E1B16), muted = Color(0xFF5A6B62),
            userBubble = Color(0xFFE2F0E8), inputBg = Color(0xFFEFF6F2),
            inputBorder = Color(0xFFD3E4DA), sendBg = Color(0xFF0E7A5F),
            sendIcon = Color(0xFFFFFFFF), sendDisabledBg = Color(0xFFC3D6CB),
            drawerBg = Color(0xFFF2F8F5), selectedRow = Color(0xFFDFEEE7),
            error = Color(0xFFB3261E), accent = Color(0xFF0E7A5F)
        ),
        dark = Palette(
            bg = Color(0xFF0B0F0E), text = Color(0xFFE6F1EC), muted = Color(0xFF8FA79C),
            userBubble = Color(0xFF15221D), inputBg = Color(0xFF131B18),
            inputBorder = Color(0xFF22322C), sendBg = Color(0xFF34D399),
            sendIcon = Color(0xFF04140E), sendDisabledBg = Color(0xFF22322C),
            drawerBg = Color(0xFF070A09), selectedRow = Color(0xFF15221D),
            error = Color(0xFFF2B8B5), accent = Color(0xFF34D399)
        )
    ),
    AppTheme(
        id = "dark",
        label = "دارك",
        light = Palette(
            bg = Color(0xFFF2F2F2), text = Color(0xFF1A1A1A), muted = Color(0xFF666666),
            userBubble = Color(0xFFE4E4E4), inputBg = Color(0xFFEAEAEA),
            inputBorder = Color(0xFFD5D5D5), sendBg = Color(0xFF333333),
            sendIcon = Color(0xFFFFFFFF), sendDisabledBg = Color(0xFFC4C4C4),
            drawerBg = Color(0xFFECECEC), selectedRow = Color(0xFFDEDEDE),
            error = Color(0xFFB3261E), accent = Color(0xFF333333)
        ),
        dark = Palette(
            bg = Color(0xFF121212), text = Color(0xFFE0E0E0), muted = Color(0xFF9E9E9E),
            userBubble = Color(0xFF1E1E1E), inputBg = Color(0xFF1E1E1E),
            inputBorder = Color(0xFF2C2C2C), sendBg = Color(0xFFE0E0E0),
            sendIcon = Color(0xFF121212), sendDisabledBg = Color(0xFF2C2C2C),
            drawerBg = Color(0xFF0A0A0A), selectedRow = Color(0xFF1E1E1E),
            error = Color(0xFFF2B8B5), accent = Color(0xFFE0E0E0)
        )
    )
)

fun themeById(id: String?): AppTheme =
    AppThemes.firstOrNull { it.id == id } ?: AppThemes.first()

fun paletteFor(id: String?, dark: Boolean): Palette {
    val theme = themeById(id)
    return if (dark) theme.dark else theme.light
}

/** Selected theme id, shared with the composables. */
object ThemeBus {
    val selected = MutableStateFlow("chatgpt")

    /** "auto", "light" or "dark". */
    val darkMode = MutableStateFlow("auto")
}

/** Look-and-feel settings that are not colors. */
object UiPrefs {
    /** Multiplier for message text: 0.85 small, 1 normal, 1.2 large. */
    val fontScale = MutableStateFlow(1f)
}
