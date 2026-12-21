package dev.madusha.sltv

import dev.madusha.sltv.core.prefs.StartupHint
import dev.madusha.sltv.ui.nav.Screen
import dev.madusha.sltv.ui.nav.Tab
import dev.madusha.sltv.ui.nav.screens
import dev.madusha.sltv.ui.nav.shouldApplyValidated
import dev.madusha.sltv.ui.nav.toTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupRouteTest {
    @Test
    fun hintDrawsTheLastScreenBeforeTheSessionIsKnown() {
        assertEquals(listOf<Screen>(Screen.Home(Tab.Guide)), StartupHint(signedIn = true, lastTab = "Guide").screens(Screen.Login))
        assertEquals(listOf<Screen>(Screen.Login), StartupHint(signedIn = false, lastTab = "Guide").screens(Screen.Login))
        assertEquals(listOf<Screen>(Screen.PeoLogin), StartupHint(signedIn = false, lastTab = null).screens(Screen.PeoLogin))
    }

    @Test
    fun storedTabFallsBackToLiveWhenUnknownOrMissing() {
        assertEquals(Tab.Live, StartupHint(signedIn = true, lastTab = null).toTab())
        assertEquals(Tab.Live, StartupHint(signedIn = true, lastTab = "Gone").toTab())
        assertEquals(Tab.Settings, StartupHint(signedIn = true, lastTab = "Settings").toTab())
    }

    @Test
    fun validatedRouteAppliesWhenTheScreenIsStillTheHintOrTheSessionDied() {
        val hinted = listOf<Screen>(Screen.Home(Tab.Live))
        // Still on the hinted screen: apply (a corrected session, or the resumed channel on top).
        assertTrue(shouldApplyValidated(hinted, hinted, hinted + Screen.Player(7)))
        assertTrue(shouldApplyValidated(hinted, hinted, listOf(Screen.Login)))
        // The user opened something while validating and the session is fine: leave it alone.
        assertFalse(shouldApplyValidated(hinted + Screen.Player(3), hinted, hinted))
        // A dead session wins over anything the user opened meanwhile.
        assertTrue(shouldApplyValidated(hinted + Screen.Player(3), hinted, listOf(Screen.Login)))
        // No hint yet: today's behaviour, always apply.
        assertTrue(shouldApplyValidated(emptyList(), null, hinted))
    }
}
