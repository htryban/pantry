package com.trydent.pantry.core.ai

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Asks again when the provider answers that it is overloaded ([AiResult.Busy], usually a passing 503), waiting a
 * little longer each time. A reply that was cut off, empty or garbled, or stopped by the provider's copy check
 * (recipes set that off now and then), gets one more try: the next answer is written afresh. So does a per-minute
 * limit when the provider says it clears within [MAX_LIMIT_WAIT_MS]. Everything else is returned as is.
 * With a [standby] (a similar model of the same provider), every other try while overloaded goes there: one model can
 * be swamped for minutes while its neighbour answers at once. If the standby can't be used, it is left alone.
 * A swamped model can also just hang, so after [patienceMs] without an answer the other one is asked too, and the first
 * good answer counts.
 * Claude isn't wrapped, its SDK already does this.
 */
class RetryingClient(
    private val inner: AiClient,
    private val waitsMs: List<Long> = listOf(1500, 4000, 8000),
    private val standby: AiClient? = null,
    private val patienceMs: Long = 15_000,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) : AiClient {
    override suspend fun complete(req: AiRequest): AiResult {
        var spare = standby
        var r = ask(req, inner, spare)
        var again = true
        var busy = 0
        while (true) {
            when {
                r is AiResult.Busy && busy < waitsMs.size -> {
                    pause(waitsMs[busy++])
                    if (spare != null && busy % 2 == 1) {
                        val s = ask(req, spare, inner)
                        if (s is AiResult.Success) return s
                        if (s !is AiResult.Busy) spare = null
                        // still overloaded: the loop waits again, then asks the chosen model
                        if (s is AiResult.Busy) continue
                    }
                }
                again && r is AiResult.BadResponse && !r.message.startsWith("HTTP ") -> again = false
                again && r is AiResult.Refused && "RECITATION" in r.message -> again = false
                again && r is AiResult.RateLimited -> { again = false; pause(limitWait(r.message) ?: return r) }
                else -> return r
            }
            r = ask(req, inner, spare)
        }
    }

    private suspend fun ask(req: AiRequest, first: AiClient, other: AiClient?): AiResult {
        if (other == null) return first.complete(req)
        return coroutineScope {
            val a = async { first.complete(req) }
            withTimeoutOrNull(patienceMs) { a.await() }?.let { return@coroutineScope it }
            val b = async { other.complete(req) }
            val early = select { a.onAwait { it }; b.onAwait { it } }
            if (early is AiResult.Success) { a.cancel(); b.cancel(); return@coroutineScope early }
            val ra = a.await(); val rb = b.await()
            if (rb is AiResult.Success) rb else ra
        }
    }

    override suspend fun listModels(): List<AiModel> = inner.listModels()

    companion object {
        const val MAX_LIMIT_WAIT_MS = 20_000L
        private val RETRY_IN = Regex("(?:retry|try again) in (\\d+(?:\\.\\d+)?)\\s*(ms|s)", RegexOption.IGNORE_CASE)

        /** How long the provider's message asks to wait, or null when it doesn't say or it is too long to sit through. */
        fun limitWait(message: String): Long? {
            val m = RETRY_IN.find(message) ?: return null
            val ms = m.groupValues[1].toDouble() * if (m.groupValues[2].equals("ms", true)) 1 else 1000
            return (ms.toLong() + 500).takeIf { it <= MAX_LIMIT_WAIT_MS }
        }
    }
}
