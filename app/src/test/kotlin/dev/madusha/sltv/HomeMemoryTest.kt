package dev.madusha.sltv

import dev.madusha.sltv.ui.HomeMemoryViewModel
import dev.madusha.sltv.ui.nav.Tab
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
        memory.of(Tab.Guide).focusKey = "guide-show-9-1000"

        assertEquals("grid-7", memory.of(Tab.Live).focusKey)
        assertEquals(3, memory.of(Tab.Live).index)
        assertEquals(120, memory.of(Tab.Live).offset)
        assertEquals("guide-show-9-1000", memory.of(Tab.Guide).focusKey)
        assertNull(memory.of(Tab.Search).focusKey)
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
}
