@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package online.vikou.ripstream.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import online.vikou.ripstream.R
import online.vikou.ripstream.Settings
import online.vikou.ripstream.ThemeMode

@Immutable
data class Palette(
    val bg: Color, val fg: Color, val surface: Color, val muted: Color,
    val line: Color, val accent: Color, val empty: Color, val isDark: Boolean,
)

private val NeutralLight = Palette(Color(0xFFF4F4F2), Color(0xFF0A0A0A), Color.White, Color(0xFF5C5C5A),
    Color(0xFFE2E2DF), Color(0xFFE5202E), Color(0xFFD4D4D1), false)
private val NeutralDark = Palette(Color(0xFF000000), Color(0xFFF2F2F0), Color(0xFF111111), Color(0xFFA3A3A0),
    Color(0xFF1F1F1F), Color(0xFFE5202E), Color(0xFF262626), true)

data class Preset(val id: String, val name: String, val light: Palette, val dark: Palette)

val Presets = listOf(
    Preset("mono", "Mono", NeutralLight, NeutralDark),
    Preset("signal", "Signal", NeutralLight.copy(accent = Color(0xFFFF6A00)), NeutralDark.copy(accent = Color(0xFFFF6A00))),
    Preset("paper", "Paper",
        Palette(Color(0xFFEFE9DF), Color(0xFF1B1916), Color(0xFFF8F4EC), Color(0xFF5F574B), Color(0xFFDDD4C4), Color(0xFFB4441C), Color(0xFFD3C9B8), false),
        Palette(Color(0xFF171511), Color(0xFFEFE9DF), Color(0xFF201D18), Color(0xFFA39A8B), Color(0xFF2C2822), Color(0xFFE0763F), Color(0xFF332E27), true)),
    Preset("ocean", "Ocean",
        Palette(Color(0xFFEEF2F6), Color(0xFF0B1622), Color.White, Color(0xFF4F5D6C), Color(0xFFD9E0E8), Color(0xFF2563EB), Color(0xFFCBD5E1), false),
        Palette(Color(0xFF060B12), Color(0xFFE8EEF5), Color(0xFF0E1620), Color(0xFF93A2B3), Color(0xFF1A2532), Color(0xFF5B8CFF), Color(0xFF1E2A38), true)),
)

/** Backgrounds the custom theme can pick from; the accent is free. */
val CustomBackgrounds = listOf(
    "light" to NeutralLight,
    "warm" to Presets[2].light,
    "slate" to Palette(Color(0xFF12161C), Color(0xFFEEF1F4), Color(0xFF1A2028), Color(0xFF9AA4B1), Color(0xFF252D37), Color.Unspecified, Color(0xFF2A333E), true),
    "black" to NeutralDark,
)
val CustomAccents = listOf(0xFFE5202E, 0xFFFF6A00, 0xFFF5C400, 0xFF16A34A, 0xFF2563EB, 0xFF9333EA, 0xFFDB2777)

@Composable
fun paletteFor(s: Settings): Palette {
    if (s.theme == "custom") {
        val base = CustomBackgrounds.firstOrNull { it.first == s.customBg }?.second ?: NeutralLight
        return base.copy(accent = Color(s.customAccent))
    }
    val dark = when (s.mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val p = Presets.firstOrNull { it.id == s.theme } ?: Presets[0]
    return if (dark) p.dark else p.light
}

val Inter = FontFamily(
    Font(R.font.inter, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.inter, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.inter, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
)
val Doto = FontFamily(
    Font(R.font.doto, FontWeight.ExtraBold, variationSettings = FontVariation.Settings(FontVariation.weight(800))),
)

object Type {
    val display = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 38.sp, lineHeight = 40.sp, letterSpacing = (-0.035).em)
    val title = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, letterSpacing = (-0.02).em)
    val body = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 15.sp)
    val small = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp)
    val label = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 13.sp)
    val dots = TextStyle(fontFamily = Doto, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, letterSpacing = 0.12.em)
    val bigDots = TextStyle(fontFamily = Doto, fontWeight = FontWeight.ExtraBold, fontSize = 92.sp, lineHeight = 80.sp)
}

val LocalPalette = staticCompositionLocalOf { NeutralLight }

@Composable
fun RipTheme(settings: Settings, content: @Composable () -> Unit) {
    val target = paletteFor(settings)
    val anim = tween<Color>(250)
    val bg by animateColorAsState(target.bg, anim, label = "bg")
    val fg by animateColorAsState(target.fg, anim, label = "fg")
    val surface by animateColorAsState(target.surface, anim, label = "surface")
    val muted by animateColorAsState(target.muted, anim, label = "muted")
    val line by animateColorAsState(target.line, anim, label = "line")
    val accent by animateColorAsState(target.accent, anim, label = "accent")
    CompositionLocalProvider(
        LocalPalette provides target.copy(bg = bg, fg = fg, surface = surface, muted = muted, line = line, accent = accent),
        content = content,
    )
}
