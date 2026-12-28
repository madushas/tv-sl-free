package dev.madusha.sltv

import androidx.compose.ui.graphics.Color
import dev.madusha.sltv.ui.theme.ThemePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every colour preset is shipped art direction, so contrast is enforced rather than eyeballed:
 * text/icons sit at >= 4.5:1 on every surface, and hairline borders at >= 3:1.
 */
class ThemePaletteTest {
    private fun argb(c: Color): Int = (c.value shr 32).toInt()

    private fun channel(v: Int): Double {
        val s = v / 255.0
        return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
    }

    private fun luminance(c: Color): Double {
        val v = argb(c)
        return 0.2126 * channel((v shr 16) and 0xFF) +
            0.7152 * channel((v shr 8) and 0xFF) +
            0.0722 * channel(v and 0xFF)
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private fun check(preset: ThemePreset, name: String, a: Color, b: Color, min: Double) {
        val ratio = contrast(a, b)
        assertTrue(
            "${preset.name}: $name is %.2f:1, needs %.1f:1".format(ratio, min),
            ratio >= min,
        )
    }

    @Test
    fun everyPresetKeepsTextIconsAndBordersReadable() {
        for (preset in ThemePreset.entries) {
            val p = preset.palette
            val surfaces = listOf("background" to p.background, "surface" to p.surface, "surfaceVariant" to p.surfaceVariant)
            for ((surfaceName, surface) in surfaces) {
                check(preset, "onBackground on $surfaceName", p.onBackground, surface, 4.5)
                check(preset, "border on $surfaceName", p.border, surface, 3.0)
            }
            check(preset, "onSurfaceVariant on surface", p.onSurfaceVariant, p.surface, 4.5)
            check(preset, "onSurfaceVariant on surfaceVariant", p.onSurfaceVariant, p.surfaceVariant, 4.5)
            check(preset, "onSurfaceVariant on background", p.onSurfaceVariant, p.background, 4.5)
            for ((surfaceName, surface) in surfaces) {
                check(preset, "primary on $surfaceName", p.primary, surface, 4.5)
            }
            check(preset, "ink on primary", p.ink, p.primary, 4.5)
            check(preset, "ink on live badge", p.ink, p.live, 4.5)
            check(preset, "ink on warning badge", p.ink, p.warn, 4.5)
            check(preset, "ink on focus fill", p.ink, p.focus, 4.5)
            check(preset, "star icon on surface", p.star, p.surface, 4.5)
            check(preset, "star icon on surfaceVariant", p.star, p.surfaceVariant, 4.5)
            check(preset, "live on surface", p.live, p.surface, 4.5)
            check(preset, "live on surfaceVariant", p.live, p.surfaceVariant, 4.5)
            check(preset, "warn on surface", p.warn, p.surface, 4.5)
            check(preset, "warn on surfaceVariant", p.warn, p.surfaceVariant, 4.5)
            for ((surfaceName, surface) in surfaces) {
                check(preset, "error on $surfaceName", p.error, surface, 4.5)
            }
        }
    }

    @Test
    fun nextCyclesThroughEveryPresetBackToTheDefault() {
        var preset = ThemePreset.AUBERGINE
        val seen = mutableListOf(preset)
        repeat(ThemePreset.entries.size - 1) {
            preset = preset.next
            seen += preset
        }
        assertEquals(ThemePreset.entries.toList(), seen)
        assertEquals(ThemePreset.AUBERGINE, preset.next)
    }
}
