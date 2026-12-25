package dev.madusha.sltv.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme


/** Colours the Material scheme has no slot for. */
object AppColors {
    val Live = Color(0xFFFF7A66)
    /** Amber-orange, kept apart from the gold primary so warnings don't read as focus. */
    val Warn = Color(0xFFFFB454)
    val Star = Color(0xFFFFD166)
    val Scrim = Color(0xF515121C)
    val Stroke = Color(0x22FFFFFF)
    /** Text on solid accent fills (badges, focus). */
    val Ink = Color(0xFF17130A)
    val Background = Color(0xFF15121C)
}

/** Layout tokens. Android TV guidance: keep content ~5% inside the screen edge (overscan-safe). */
object Dimens {
    val SafeH = 48.dp
    val SafeV = 27.dp
    val Rail = 112.dp
    val Gap = 16.dp
    val CardRadius = 2.dp
}

/** Sharp corners everywhere. */
val AppShape = RoundedCornerShape(Dimens.CardRadius)

private val Scheme = darkColorScheme(
    primary = Color(0xFFFFD23F),
    onPrimary = AppColors.Ink,
    secondary = AppColors.Live,
    background = AppColors.Background,
    onBackground = Color(0xFFF2EEF8),
    surface = Color(0xFF201C2A),
    onSurface = Color(0xFFF2EEF8),
    surfaceVariant = Color(0xFF342E47),
    onSurfaceVariant = Color(0xFFB8B0C8),
    /** Hairline edges: >=3:1 against background, surface and surfaceVariant. */
    border = Color(0xFF807AA0),
)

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
fun FreeTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, typography = TvTypography, content = content)
}
