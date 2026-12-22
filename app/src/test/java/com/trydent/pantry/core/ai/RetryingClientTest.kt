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
        for (r in listOf(AiResult.RateLimited("429"), AiResult.Auth("401"), AiResult.Network("x"), AiResult.BadResponse("x"), AiResult.Success("{}"))) {
            val f = Fake(r)
            assertEquals(r, run(f)); assertEquals(1, f.calls)
        }
    }
}
