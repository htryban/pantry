package com.trydent.pantry.ui.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavLayoutTest {
    @Test fun foldedOuterDisplayIsBottomPill() {
        val l = navLayout(411f, 900f, dockSidePref = true)
        assertFalse(l.rail); assertFalse(l.canToggle); assertFalse(l.dockOnTop)
    }

    @Test fun unfoldedFollowsThePreference() {
        assertEquals(NavLayout(rail = true, side = true, short = false), navLayout(850f, 946f, true))
        val top = navLayout(850f, 946f, false)
        assertTrue(top.dockOnTop); assertTrue(top.canToggle)
    }

    @Test fun phoneOnItsSideAlwaysUsesTheSide() {
        val l = navLayout(850f, 411f, dockSidePref = false)
        assertTrue(l.rail); assertTrue(l.side); assertTrue(l.short); assertFalse(l.canToggle)
    }

    @Test fun listDetailNeedsRoom() {
        assertFalse(listDetail(411f)); assertFalse(listDetail(596f)); assertTrue(listDetail(746f))
    }
}
