package dev.madusha.sltv

import dev.madusha.sltv.ui.HomeMemoryViewModel
import dev.madusha.sltv.ui.nav.Tab
import dev.madusha.sltv.ui.screens.guideOpenX
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeMemoryTest {
    @Test
    fun tabsKeepTheirOwnFocusAndPosition() {
        val memory = HomeMemoryViewModel()
        memory.of(Tab.Live).focusKey = "grid-7"
        memory.of(Tab.Live).index = 3
        memory.of(Tab.Live).offset = 120
        memory.of(Tab.Guide).focusKey = "block-9-1000"

        assertEquals("grid-7", memory.of(Tab.Live).focusKey)
        assertEquals(3, memory.of(Tab.Live).index)
        assertEquals(120, memory.of(Tab.Live).offset)
        assertEquals("block-9-1000", memory.of(Tab.Guide).focusKey)
        assertNull(memory.of(Tab.Rewind).focusKey)
    }

    @Test
    fun aRestoreThatFoundNothingHandsFocusBackToTheContent() {
        val memory = HomeMemoryViewModel().of(Tab.Live)
        memory.focusKey = "grid-7"
        memory.restoreKey = "grid-7"
        // Nothing consumed the key: the content should take focus, and the key must not linger.
        assertTrue(memory.endRestore())
        assertNull(memory.restoreKey)

        memory.restoreKey = "grid-7"
        memory.focusKey = "grid-9" // the user already moved somewhere else
        // Never steal focus back from where the user is now.
        assertFalse(memory.endRestore())
        assertNull(memory.restoreKey)

        memory.restoreKey = null // the item restored in the meantime
        assertFalse(memory.endRestore())
    }

    @Test
    fun guideOpensOnNowUntilItHasBeenVisited() {
        // First open: "now" minus the 120 dp lead-in.
        assertEquals(480, guideOpenX(rememberedX = null, nowX = 480, maxX = 900))
        // A "now" before the window start must not scroll negative.
        assertEquals(0, guideOpenX(rememberedX = null, nowX = -40, maxX = 900))
        // Returning: the remembered offset wins over "now".
        assertEquals(120, guideOpenX(rememberedX = 120, nowX = 480, maxX = 900))
        // The window changed while away: clamp into what is actually scrollable.
        assertEquals(900, guideOpenX(rememberedX = 2000, nowX = 480, maxX = 900))
        assertEquals(0, guideOpenX(rememberedX = 50, nowX = 480, maxX = 0))
    }
}
