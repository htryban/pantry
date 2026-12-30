package com.trydent.pantry.core.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class RetryingClientTest {
    private class Fake(vararg replies: AiResult) : AiClient {
        val left = ArrayDeque(replies.toList())
        var calls = 0
        override suspend fun complete(req: AiRequest): AiResult { calls++; return left.removeFirst() }
        override suspend fun listModels() = emptyList<AiModel>()
    }
    private val req = AiRequest("s", "u", schemaName = "x", schema = SchemaUtil.obj("ok" to SchemaUtil.str()))
    private val waits = ArrayList<Long>()
    private fun run(f: Fake) = runBlocking { RetryingClient(f, listOf(1, 2), pause = { waits.add(it) }).complete(req) }

    @Test fun asksAgainWhileBusy() {
        val f = Fake(AiResult.Busy("503"), AiResult.Busy("503"), AiResult.Success("{}"))
        assertEquals(AiResult.Success("{}"), run(f))
        assertEquals(listOf(1L, 2L), waits)
    }
    @Test fun givesUpAfterTheLastWait() {
        val f = Fake(AiResult.Busy("a"), AiResult.Busy("b"), AiResult.Busy("c"), AiResult.Success("{}"))
        assertEquals(AiResult.Busy("c"), run(f))
        assertEquals(3, f.calls)
    }
    @Test fun otherFailuresAreNotRetried() {
        for (r in listOf(AiResult.RateLimited("429"), AiResult.Auth("401"), AiResult.Network("x"), AiResult.BadResponse("HTTP 400: x"), AiResult.Refused("SAFETY"), AiResult.Success("{}"))) {
            val f = Fake(r)
            assertEquals(r, run(f)); assertEquals(1, f.calls)
        }
    }
    @Test fun aSpoiledReplyGetsOneMoreTry() {
        for (r in listOf(AiResult.BadResponse("The reply was cut off (token limit)."), AiResult.Refused("The reply was blocked (RECITATION)."))) {
            val f = Fake(r, AiResult.Success("{}")); assertEquals(AiResult.Success("{}"), run(f))
            val g = Fake(r, r, AiResult.Success("{}")); assertEquals(r, run(g)); assertEquals(2, g.calls)
        }
    }
    @Test fun waitsOutAShortLimit() {
        val f = Fake(AiResult.RateLimited("Quota exceeded. Please retry in 3.5s."), AiResult.Success("{}"))
        assertEquals(AiResult.Success("{}"), run(f)); assertEquals(listOf(4000L), waits)
        assertEquals(null, RetryingClient.limitWait("Please retry in 58s."))
        assertEquals(null, RetryingClient.limitWait("Out of quota"))
    }

    private fun both(main: Fake, spare: Fake) = runBlocking { RetryingClient(main, listOf(1, 2, 3), spare, pause = { waits.add(it) }).complete(req) }

    @Test fun theStandbyAnswersWhileTheModelIsBusy() {
        val m = Fake(AiResult.Busy("a")); val s = Fake(AiResult.Success("{}"))
        assertEquals(AiResult.Success("{}"), both(m, s)); assertEquals(1, m.calls); assertEquals(listOf(1L), waits)
    }
    @Test fun bothBusyTakesTurnsThenGivesUp() {
        val m = Fake(AiResult.Busy("a"), AiResult.Success("{}")); val s = Fake(AiResult.Busy("b"))
        assertEquals(AiResult.Success("{}"), both(m, s)); assertEquals(listOf(1L, 2L), waits)
        val m2 = Fake(AiResult.Busy("a"), AiResult.Busy("a")); val s2 = Fake(AiResult.Busy("b"), AiResult.Busy("b"))
        assertEquals(true, both(m2, s2) is AiResult.Busy); assertEquals(2, m2.calls); assertEquals(2, s2.calls)
    }
    @Test fun aStandbyThatCannotBeUsedIsLeftAlone() {
        val m = Fake(AiResult.Busy("a"), AiResult.Busy("a"), AiResult.Success("{}")); val s = Fake(AiResult.BadResponse("HTTP 404: no such model"))
        assertEquals(AiResult.Success("{}"), both(m, s)); assertEquals(1, s.calls); assertEquals(3, m.calls)
    }
    @Test fun theStandbyIsNotAskedOtherwise() {
        val m = Fake(AiResult.Auth("401")); val s = Fake()
        assertEquals(AiResult.Auth("401"), both(m, s)); assertEquals(0, s.calls)
        assertEquals("gemini-3.1-flash-lite", Ai.geminiStandby("gemini-3.5-flash-lite")); assertEquals(null, Ai.geminiStandby("gemini-3.1-pro"))
    }

    private class Slow(val ms: Long, val reply: AiResult) : AiClient {
        var calls = 0; var finished = 0
        override suspend fun complete(req: AiRequest): AiResult { calls++; kotlinx.coroutines.delay(ms); finished++; return reply }
        override suspend fun listModels() = emptyList<AiModel>()
    }
    private fun race(a: AiClient, b: AiClient) = runBlocking { RetryingClient(a, listOf(1, 2, 3), b, patienceMs = 50, pause = { waits.add(it) }).complete(req) }

    @Test fun aHangingModelIsOvertaken() {
        val a = Slow(5_000, AiResult.Success("late")); val b = Slow(5, AiResult.Success("b"))
        assertEquals(AiResult.Success("b"), race(a, b)); assertEquals(0, a.finished)
    }
    @Test fun aSlowAnswerStillCountsWhenTheOtherFails() {
        val a = Slow(300, AiResult.Success("a")); val b = Slow(5, AiResult.Busy("b"))
        assertEquals(AiResult.Success("a"), race(a, b)); assertEquals(1, a.calls); assertEquals(1, b.calls)
    }
    @Test fun aQuickAnswerLeavesTheOtherAlone() {
        val a = Slow(1, AiResult.Success("a")); val b = Slow(1, AiResult.Success("b"))
        assertEquals(AiResult.Success("a"), race(a, b)); assertEquals(0, b.calls)
    }
}
