package com.eazaz.smartnotes.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** The app's own colours (flat black & white with a soft sage/sand accent). */
@Immutable
data class EzColors(
    val ground: Color,       // app background
    val surface: Color,      // notes, cards, sheets
    val ink: Color,          // main text, filled buttons
    val onInk: Color,        // text on filled buttons
    val muted: Color,        // secondary text
    val line: Color,         // borders
    val chipLine: Color,     // outlined chip border
    val soft: Color,         // label chip fill, segmented track
    val raised: Color,       // dark "ink" card in dark mode
    val activeLine: Color,   // background of the line you are on
    val counted: Color,      // numbers counted in a total
    val yellow: Color,       // accents (totals, Done)
    val keyboardBar: Color,  // symbol bar
    val refs: List<Color>,   // Excel-style reference colours
    val dark: Boolean,
) {
    fun ref(i: Int): Color = refs[((i % refs.size) + refs.size) % refs.size]
}

val LightEz = EzColors(
    ground = Color(0xFFF5F4EF), surface = Color.White, ink = Color(0xFF151515), onInk = Color.White,
    muted = Color(0xFF6B6B66), line = Color(0xFFE2E0D8), chipLine = Color(0xFFD6D3C9), soft = Color(0xFFF0EFE9),
    raised = Color(0xFF151515), activeLine = Color(0xFFFBF4DA), counted = Color(0xFF9A5B00),
    yellow = Color(0xFFF2C94C), keyboardBar = Color(0xFFF5F4EF),
    refs = listOf(Color(0xFF2563EB), Color(0xFFDC2626), Color(0xFF15803D), Color(0xFF7C3AED), Color(0xFFC2410C), Color(0xFF0E7490)),
    dark = false,
)

val DarkEz = EzColors(
    ground = Color(0xFF121211), surface = Color(0xFF1E1E1C), ink = Color(0xFFEDEDE8), onInk = Color(0xFF121211),
    muted = Color(0xFFA3A39C), line = Color(0xFF2E2E2B), chipLine = Color(0xFF3A3A37), soft = Color(0xFF2A2A28),
    raised = Color(0xFF2A2A27), activeLine = Color(0xFF3A321A), counted = Color(0xFFF2C94C),
    yellow = Color(0xFFF2C94C), keyboardBar = Color(0xFF121211),
    refs = listOf(Color(0xFF6FA0FF), Color(0xFFFF7A70), Color(0xFF4ADE80), Color(0xFFB794F6), Color(0xFFFFB066), Color(0xFF5EEAD4)),
    dark = true,
)

val LocalEz = staticCompositionLocalOf { LightEz }

object Ez {
    val colors: EzColors
        @Composable @ReadOnlyComposable get() = LocalEz.current
}

/** Monospace for note text so numbers line up. */
val NoteFont = FontFamily.Monospace

/**
 * Note colours. 0 = plain, 7 = "ink" (black card with light text).
 * Older notes with other numbers show as plain.
 */
object NoteColors {
    const val INK = 7
    private val light = listOf(
        Color.Unspecified, Color(0xFFDDE3D3), Color(0xFFF2E6B8), Color(0xFFF1DCD6),
        Color(0xFFD9E4EC), Color(0xFFE3DDEA), Color(0xFFE6E3DC), Color(0xFF151515),
    )
    private val dark = listOf(
        Color.Unspecified, Color(0xFF2F3A2C), Color(0xFF3D3522), Color(0xFF3F2A27),
        Color(0xFF24323C), Color(0xFF2E2838), Color(0xFF2B2A27), Color(0xFF2A2A27),
    )
    val count get() = light.size

    private fun safe(i: Int) = if (i in light.indices) i else 0

    @Composable
    fun of(index: Int): Color {
        val c = (if (Ez.colors.dark) dark else light)[safe(index)]
        return if (c == Color.Unspecified) Ez.colors.surface else c
    }

    /** Text colour on a note of this colour. */
    @Composable
    fun contentOf(index: Int): Color =
        if (safe(index) == INK && !Ez.colors.dark) Color.White else Ez.colors.ink

    @Composable
    fun mutedOf(index: Int): Color =
        if (safe(index) == INK && !Ez.colors.dark) Color(0xFFA9A9A2) else Ez.colors.muted

    /** Shared images/PDFs always use the light version. */
    fun shareArgb(index: Int): Int {
        val c = light[safe(index)]
        return if (c == Color.Unspecified) 0xFFFFFFFF.toInt() else c.toArgb()
    }

    fun shareTextArgb(index: Int): Int = if (safe(index) == INK) 0xFFFFFFFF.toInt() else 0xFF151515.toInt()
    fun shareMutedArgb(index: Int): Int = if (safe(index) == INK) 0xFFA9A9A2.toInt() else 0xFF6B6B66.toInt()
}

private fun scheme(e: EzColors) = if (e.dark) darkColorScheme(
    primary = e.ink, onPrimary = e.onInk, primaryContainer = e.soft, onPrimaryContainer = e.ink,
    secondaryContainer = e.soft, onSecondaryContainer = e.ink,
    background = e.ground, onBackground = e.ink, surface = e.surface, onSurface = e.ink,
    surfaceContainer = e.surface, surfaceContainerHigh = e.surface, surfaceContainerHighest = e.soft,
    surfaceContainerLow = e.ground, surfaceContainerLowest = e.ground,
    onSurfaceVariant = e.muted, outline = e.chipLine, outlineVariant = e.line,
) else lightColorScheme(
    primary = e.ink, onPrimary = e.onInk, primaryContainer = e.soft, onPrimaryContainer = e.ink,
    secondaryContainer = e.soft, onSecondaryContainer = e.ink,
    background = e.ground, onBackground = e.ink, surface = e.surface, onSurface = e.ink,
    surfaceContainer = e.surface, surfaceContainerHigh = e.surface, surfaceContainerHighest = e.soft,
    surfaceContainerLow = e.ground, surfaceContainerLowest = e.ground,
    onSurfaceVariant = e.muted, outline = e.chipLine, outlineVariant = e.line,
)

private val AppTypography = Typography().let { t ->
    t.copy(
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.ExtraBold, fontSize = 32.sp, letterSpacing = (-0.5).sp),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.ExtraBold, fontSize = 25.sp),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 20.sp),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.Bold, fontSize = 16.sp),
        bodyLarge = TextStyle(fontFamily = NoteFont, fontSize = 15.5.sp, lineHeight = 30.sp),
        labelSmall = t.labelSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp),
    )
}

/** Light / dark / follow the phone, chosen in Settings (and the PDF reader's moon button). */
object ThemePref {
    const val SYSTEM = 0
    const val LIGHT = 1
    const val DARK = 2

    var mode by androidx.compose.runtime.mutableIntStateOf(SYSTEM)
        private set
    /** Show PDF pages darkened in dark theme. */
    var darkPages by androidx.compose.runtime.mutableStateOf(true)
        private set
    private var loaded = false

    private fun prefs(context: android.content.Context) =
        context.applicationContext.getSharedPreferences("theme", android.content.Context.MODE_PRIVATE)

    fun load(context: android.content.Context) {
        if (loaded) return
        val p = prefs(context)
        mode = p.getInt("mode", SYSTEM)
        darkPages = p.getBoolean("dark_pages", true)
        loaded = true
    }

    fun setMode(context: android.content.Context, value: Int) {
        mode = value
        prefs(context).edit().putInt("mode", value).apply()
    }

    fun setDarkPages(context: android.content.Context, value: Boolean) {
        darkPages = value
        prefs(context).edit().putBoolean("dark_pages", value).apply()
    }
}

/** True when the app is showing its dark theme. */
@Composable
fun isAppDark(): Boolean = when (ThemePref.mode) {
    ThemePref.LIGHT -> false
    ThemePref.DARK -> true
    else -> isSystemInDarkTheme()
}

@Composable
fun SmartNotesTheme(content: @Composable () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    ThemePref.load(context)
    val dark = isAppDark()
    val ez = if (dark) DarkEz else LightEz
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) {
        androidx.compose.runtime.SideEffect {
            (view.context as? android.app.Activity)?.window?.let { w ->
                androidx.core.view.WindowCompat.getInsetsController(w, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
    }
    CompositionLocalProvider(LocalEz provides ez) {
        MaterialTheme(colorScheme = scheme(ez), typography = AppTypography, content = content)
    }
}
