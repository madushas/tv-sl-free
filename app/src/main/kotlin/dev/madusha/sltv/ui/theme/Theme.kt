package dev.madusha.sltv.ui.theme

import androidx.annotation.StringRes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import dev.madusha.sltv.R

/**
 * Colours the Material scheme has no slot for. Every preset keeps these pairs >= 4.5:1 for text
 * and icons and >= 3:1 for border hairlines (enforced by ThemePaletteTest).
 */
data class AppPalette(
    val background: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val primary: Color,
    /** Text/icons on solid accent fills (primary, badges). */
    val ink: Color,
    val onBackground: Color,
    val onSurfaceVariant: Color,
    val border: Color,
    val live: Color,
    val warn: Color,
    val star: Color,
    val error: Color,
    val scrim: Color,
    val stroke: Color,
    /** Fill or ring of whatever the remote is on: neutral near-white in the Google TV look. */
    val focus: Color,
)

private fun palette(
    background: Long, surface: Long, surfaceVariant: Long, primary: Long, ink: Long,
    onBackground: Long, onSurfaceVariant: Long, border: Long,
    live: Long, warn: Long, star: Long, error: Long, scrim: Long,
) = AppPalette(
    background = Color(background), surface = Color(surface), surfaceVariant = Color(surfaceVariant),
    primary = Color(primary), ink = Color(ink), onBackground = Color(onBackground),
    onSurfaceVariant = Color(onSurfaceVariant), border = Color(border),
    live = Color(live), warn = Color(warn), star = Color(star), error = Color(error),
    scrim = Color(scrim), stroke = Color(0x22FFFFFF), focus = Color(0xFFF4F1F8),
)

enum class ThemePreset(@StringRes val labelRes: Int, val palette: AppPalette) {
    /** Default: Google TV-style aubergine surfaces, gold accent, white focus, coral Live. */
    AUBERGINE(R.string.theme_aubergine, palette(
        background = 0xFF121016, surface = 0xFF201E27, surfaceVariant = 0xFF2C2935,
        primary = 0xFFFFD23F, ink = 0xFF17151C, onBackground = 0xFFF2EEF8,
        onSurfaceVariant = 0xFFB8B4C4, border = 0xFF7A7590,
        live = 0xFFFF7A66, warn = 0xFFFFC46B, star = 0xFFFFD166, error = 0xFFFF8A80,
        scrim = 0xF5121016,
    )),

    /** OLED-friendly: true black background, teal focus accent, coral Live. */
    MIDNIGHT(R.string.theme_midnight, palette(
        background = 0xFF000000, surface = 0xFF0B0F14, surfaceVariant = 0xFF17202B,
        primary = 0xFF5EEAD4, ink = 0xFF06211D, onBackground = 0xFFF3F7FB,
        onSurfaceVariant = 0xFFAAB6C4, border = 0xFF768698,
        live = 0xFFFF7A66, warn = 0xFFFFB454, star = 0xFFFFD166, error = 0xFFFF8A80,
        scrim = 0xF5000000,
    )),

    /** Neutral graphite with warm orange accent. */
    CHARCOAL(R.string.theme_charcoal, palette(
        background = 0xFF111214, surface = 0xFF1B1D21, surfaceVariant = 0xFF2B2E35,
        primary = 0xFFFF9F43, ink = 0xFF1F1200, onBackground = 0xFFF3F4F6,
        onSurfaceVariant = 0xFFB4B8C2, border = 0xFF838A96,
        live = 0xFFFF6B6B, warn = 0xFFFFD166, star = 0xFFFFD166, error = 0xFFFF8A80,
        scrim = 0xF5111214,
    )),

    /** Deep maroon-black with a red accent; gold marks Live/upcoming. */
    CRIMSON(R.string.theme_crimson, palette(
        background = 0xFF150A0C, surface = 0xFF211014, surfaceVariant = 0xFF371A21,
        primary = 0xFFFF5C5C, ink = 0xFF210808, onBackground = 0xFFFCF2F2,
        onSurfaceVariant = 0xFFC4B0B4, border = 0xFF96747B,
        live = 0xFFFFD166, warn = 0xFFFFB454, star = 0xFFFFE08A, error = 0xFFFF8A80,
        scrim = 0xF5150A0C,
    )),

    /** Deep navy with a sky-blue accent. */
    COBALT(R.string.theme_cobalt, palette(
        background = 0xFF07101E, surface = 0xFF0D1A2E, surfaceVariant = 0xFF182944,
        primary = 0xFF4DA3FF, ink = 0xFF041224, onBackground = 0xFFF2F7FF,
        onSurfaceVariant = 0xFFA9BEDB, border = 0xFF6887B0,
        live = 0xFFFFB454, warn = 0xFFFFC46B, star = 0xFFFFD166, error = 0xFFFF8A80,
        scrim = 0xF507101E,
    ));

    val next: ThemePreset get() = entries[(ordinal + 1) % entries.size]
}

val LocalAppPalette = staticCompositionLocalOf { ThemePreset.AUBERGINE.palette }

/** Layout tokens. Android TV guidance: keep content ~5% inside the screen edge (overscan-safe). */
object Dimens {
    val SafeH = 48.dp
    val SafeV = 27.dp
    val Gap = 16.dp
    val CardRadius = 16.dp
}

/** Rounded, Google TV style: cards and panels use [AppShape], buttons and tabs [PillShape]. */
val AppShape = RoundedCornerShape(Dimens.CardRadius)
val PillShape = RoundedCornerShape(50)

// 10-foot UI: TV Material's default small styles are phone-sized. At ~3 m nothing informational
// goes below 16 sp, and labelLarge (programme titles, player key hints) carries 18 sp.
private val base = Typography()
private val TvTypography = base.copy(
    bodySmall = base.bodySmall.copy(fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = base.bodyMedium.copy(fontSize = 16.sp),
    labelSmall = base.labelSmall.copy(fontSize = 16.sp, lineHeight = 22.sp),
    labelMedium = base.labelMedium.copy(fontSize = 16.sp, lineHeight = 22.sp),
    labelLarge = base.labelLarge.copy(fontSize = 18.sp, lineHeight = 24.sp),
    titleSmall = base.titleSmall.copy(fontSize = 16.sp),
)

@Composable
fun FreeTvTheme(preset: ThemePreset = ThemePreset.AUBERGINE, content: @Composable () -> Unit) {
    val palette = preset.palette
    val scheme = remember(preset) {
        darkColorScheme(
            primary = palette.primary,
            onPrimary = palette.ink,
            secondary = palette.live,
            error = palette.error,
            onError = palette.ink,
            background = palette.background,
            onBackground = palette.onBackground,
            surface = palette.surface,
            onSurface = palette.onBackground,
            surfaceVariant = palette.surfaceVariant,
            onSurfaceVariant = palette.onSurfaceVariant,
            border = palette.border,
        )
    }
    CompositionLocalProvider(LocalAppPalette provides palette) {
        MaterialTheme(colorScheme = scheme, typography = TvTypography, content = content)
    }
}
