package dev.madusha.sltv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme


/** Colours the Material scheme has no slot for. */
object AppColors {
    val Live = Color(0xFF37BFA7)
    val Warn = Color(0xFFFFC46B)
    val Star = Color(0xFFFFD166)
    val Scrim = Color(0xE6070B14)
    val Stroke = Color(0x22FFFFFF)
}

/** Layout tokens. Android TV guidance: keep content ~5% inside the screen edge (overscan-safe). */
object Dimens {
    val SafeH = 48.dp
    val SafeV = 27.dp
    val RailCollapsed = 72.dp
    val RailExpanded = 244.dp
    val Gap = 16.dp
    val CardRadius = 14.dp
}

private val Scheme = darkColorScheme(
    primary = Color(0xFFFF5A5F),
    onPrimary = Color.White,
    secondary = AppColors.Live,
    background = Color(0xFF0A0F1A),
    onBackground = Color(0xFFE9EDF5),
    surface = Color(0xFF111A2B),
    onSurface = Color(0xFFE9EDF5),
    surfaceVariant = Color(0xFF1B2740),
    onSurfaceVariant = Color(0xFFA7B3CB),
    border = Color(0xFF2A3A5C),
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
