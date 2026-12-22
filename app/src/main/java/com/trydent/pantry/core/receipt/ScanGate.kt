package com.trydent.pantry.core.receipt

/**
 * Decides which camera reads count as a scan. 1D barcodes are sometimes misread for one frame, so a code is
 * accepted only when the same code is read twice within [confirmMs]. After that it is ignored while it stays in
 * view and for [quietMs] after it was last seen; seen again after that, it is a new scan (the count goes up by one).
 * Pure; the clock is injectable for tests.
 */
class ScanGate(
    private val clock: () -> Long = System::currentTimeMillis,
    private val confirmMs: Long = 1000,
    private val quietMs: Long = 1500,
) {
    private class Pending(val first: Long, var hits: Int)
    private val pending = HashMap<String, Pending>()
    private val accepted = HashMap<String, Long>()

    /**
     * One decoded read of [code]. True when it is a new accepted scan. With [accepting] false (keyboard or dialog
     * open) nothing is accepted, but a code already accepted counts as still in view.
     */
    fun offer(code: String, accepting: Boolean = true): Boolean {
        val now = clock()
        pending.entries.removeAll { now - it.value.first > confirmMs }
        val last = accepted[code]
        if (last != null && now - last <= quietMs) { accepted[code] = now; return false }
        if (!accepting) { pending.clear(); return false }
        if (last != null) accepted.remove(code)
        val p = pending[code]
        if (p == null) { pending[code] = Pending(now, 1); return false }
        p.hits++
        if (p.hits < 2) return false
        pending.remove(code)
        accepted[code] = now
        return true
    }

    fun reset() { pending.clear(); accepted.clear() }
}
