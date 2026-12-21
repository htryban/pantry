package com.trydent.pantry.core.food

import org.junit.Assert.assertEquals
import org.junit.Test

class TimeTextTest {
    @Test fun tidies() {
        assertEquals("20 min", TimeText.tidy("20minutes minutes"))
        assertEquals("20 min", TimeText.tidy("20 mins"))
        assertEquals("1 hr 5 min", TimeText.tidy("1 hour 5 minutes"))
        assertEquals("1 hr 5 min", TimeText.tidy("1 hour and 5 minutes"))
        assertEquals("10 min", TimeText.tidy("10 min"))
        assertEquals("overnight", TimeText.tidy("overnight"))
        assertEquals("10 min plus chilling", TimeText.tidy("10 min plus chilling"))
    }
}
