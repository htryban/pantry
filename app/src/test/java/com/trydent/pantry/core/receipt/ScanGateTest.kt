package com.trydent.pantry.core.receipt

import org.junit.Assert.*
import org.junit.Test

class ScanGateTest {
    private var now = 0L
    private val gate = ScanGate({ now })
    private fun at(ms: Long, code: String, accepting: Boolean = true): Boolean { now = ms; return gate.offer(code, accepting) }

    @Test fun needsTwoReadsWithinASecond() {
        assertFalse(at(0, "A"))
        assertTrue(at(200, "A"))
    }

    @Test fun aSingleMisreadIsNeverAccepted() {
        assertFalse(at(0, "MISREAD"))
        assertFalse(at(100, "A"))
        assertFalse(at(5000, "MISREAD"))   // far too late to count as the second read
    }

    @Test fun twoReadsTooFarApartDoNotCount() {
        assertFalse(at(0, "A"))
        assertFalse(at(1500, "A"))          // the first read has expired, this starts again
        assertTrue(at(1600, "A"))
    }

    @Test fun differentCodesDoNotConfirmEachOther() {
        assertFalse(at(0, "A"))
        assertFalse(at(100, "B"))
        assertTrue(at(200, "A"))
        assertTrue(at(300, "B"))
    }

    @Test fun acceptedCodeIsIgnoredWhileInView() {
        assertFalse(at(0, "A")); assertTrue(at(100, "A"))
        // Still in view: every read refreshes the quiet period, however long it stays.
        for (t in 200..5000 step 300) assertFalse("at $t", at(t.toLong(), "A"))
    }

    @Test fun seenAgainAfterTheQuietPeriodCountsAgain() {
        assertFalse(at(0, "A")); assertTrue(at(100, "A"))
        assertFalse(at(1000, "A"))          // 900 ms after the last sighting: still the same package
        assertFalse(at(2600, "A"))          // 1600 ms after it: a new sighting, needs confirming
        assertTrue(at(2800, "A"))
        assertFalse(at(3000, "A"))
    }

    @Test fun anotherCodeIsAcceptedWhileTheFirstStaysInView() {
        assertFalse(at(0, "A")); assertTrue(at(100, "A"))
        assertFalse(at(200, "B")); assertTrue(at(300, "B"))
        assertFalse(at(400, "A"))
    }

    @Test fun nothingIsAcceptedWhilePaused() {
        assertFalse(at(0, "A")); assertFalse(at(100, "A", accepting = false)); assertFalse(at(200, "A", accepting = false))
        // The reads before the pause don't carry over it.
        assertFalse(at(300, "A")); assertTrue(at(400, "A"))
    }

    @Test fun pausedReadsKeepAnAcceptedCodeInView() {
        assertFalse(at(0, "A")); assertTrue(at(100, "A"))
        assertFalse(at(1500, "A", accepting = false))   // the keyboard is open but the package is still there
        assertFalse(at(2900, "A", accepting = false))
        assertFalse(at(3000, "A"))                      // not a new scan
    }

    @Test fun resetForgetsEverything() {
        assertFalse(at(0, "A")); assertTrue(at(100, "A"))
        gate.reset()
        assertFalse(at(200, "A")); assertTrue(at(300, "A"))
    }
}
