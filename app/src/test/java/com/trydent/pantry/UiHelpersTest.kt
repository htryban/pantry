package com.trydent.pantry

import com.trydent.pantry.ui.common.formatDuration
import com.trydent.pantry.ui.dev.FoodSafe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiHelpersTest {
    @Test fun headers() {
        assertTrue(FoodSafe.isHeaderLine("For the sauce:"))
        assertTrue(FoodSafe.isHeaderLine("#Dough#"))
        assertFalse(FoodSafe.isHeaderLine("1 cup flour"))
        assertEquals("For the sauce", FoodSafe.headerText("For the sauce:"))
        assertEquals("Dough", FoodSafe.headerText("#Dough#"))
    }

    @Test fun duration() {
        assertEquals("05:07", formatDuration(307))
        assertEquals("1:00:00", formatDuration(3600))
        assertEquals("00:00", formatDuration(-4))
    }
}
