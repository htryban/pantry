package com.trydent.pantry.core.ai

import kotlinx.coroutines.delay

/**
 * Asks again when the provider answers that it is overloaded ([AiResult.Busy], usually a passing 503), waiting a
 * little longer each time. Every other failure is returned as is: asking again wouldn't help, or would cost quota.
 * Claude isn't wrapped, its SDK already does this.
 */
class RetryingClient(
    private val inner: AiClient,
    private val waitsMs: List<Long> = listOf(1500, 4000, 8000),
    private val pause: suspend (Long) -> Unit = { delay(it) },
) : AiClient {
    override suspend fun complete(req: AiRequest): AiResult {
        var r = inner.complete(req)
        for (w in waitsMs) {
            if (r !is AiResult.Busy) return r
            pause(w)
            r = inner.complete(req)
        }
        return r
    }

    override suspend fun listModels(): List<AiModel> = inner.listModels()
}
