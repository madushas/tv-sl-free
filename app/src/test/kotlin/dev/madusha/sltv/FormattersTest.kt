package dev.madusha.sltv

import dev.madusha.sltv.ui.util.fmtDuration
import org.junit.Assert.assertEquals
import org.junit.Test

class FormattersTest {
    @Test fun duration_minutesAndHours() {
        assertEquals("0:00", fmtDuration(0))
        assertEquals("1:15", fmtDuration(75_000))
        assertEquals("59:59", fmtDuration(3_599_000))
        assertEquals("1:02:05", fmtDuration(3_725_000))
    }

    @Test fun duration_neverNegative() {
        assertEquals("0:00", fmtDuration(-5_000))
    }
}
