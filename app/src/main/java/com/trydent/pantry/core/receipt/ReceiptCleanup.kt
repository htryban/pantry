package com.trydent.pantry.core.receipt

import com.trydent.pantry.model.PantryLocation
import kotlinx.coroutines.CancellationException

/**
 * The receipt cleanup pipeline: barcode lookup first, then AI for what the barcodes couldn't identify
 * (or for the whole receipt when nothing was identified). Pure Kotlin so it can be tested without Android.
 */
object ReceiptCleanup {
    class Result(
        val items: List<ReceiptItem>,
        /** Items identified by barcode. */
        val foundCount: Int = 0,
        /** Items whose barcode was sent to the lookup. */
        val askedCount: Int = 0,
        val lookupError: Throwable? = null,
        val aiError: Throwable? = null,
        /** The full AI pass found nothing, so [items] is the basic reading. */
        val aiEmpty: Boolean = false,
    )

    private fun norm(s: String) = s.lowercase().replace(Regex("\\s+"), " ").trim()

    /**
     * @param lookup barcode lookup (13-digit EANs -> products), null = off. Only barcodes of lines not marked non-food are passed.
     * @param aiLines AI cleanup of just the given receipt lines (text, no photo), null = no AI.
     * @param aiFull AI cleanup of the whole receipt (text and photo), null = no AI.
     */
    suspend fun run(
        items: List<ReceiptItem>,
        lookup: (suspend (Collection<String>) -> Map<String, Product>)?,
        aiLines: (suspend (String) -> List<ReceiptItem>)?,
        aiFull: (suspend () -> List<ReceiptItem>)?,
    ): Result {
        val cur = items.toMutableList()
        val gone = HashSet<Int>()
        var lookupError: Throwable? = null
        var aiError: Throwable? = null
        var aiEmpty = false
        val matched = HashSet<Int>()
        var asked = 0

        if (lookup != null) {
            val eans = HashMap<Int, String>()
            for ((i, it) in items.withIndex()) if (it.food != false) Barcode.normalize(it.upc)?.let { e -> eans[i] = e }
            asked = eans.size
            if (eans.isNotEmpty()) {
                var found: Map<String, Product> = emptyMap()
                try { found = lookup(eans.values.toSet()) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    lookupError = e
                    (e as? ProductLookupException)?.let { found = it.partial }
                }
                for ((i, e) in eans) {
                    val p = found[e] ?: continue
                    val it = items[i]
                    // "FRO" on the receipt beats the database, which often doesn't say how a meal is sold.
                    val place = if (it.location == PantryLocation.FREEZER) it.location else p.location
                    cur[i] = it.copy(name = p.name, size = p.size.ifBlank { it.size }, location = place, confidence = 0.9f)
                    matched.add(i)
                }
            }
        }

        if (aiLines != null && matched.isNotEmpty()) {
            val left = items.indices.filter { it !in matched && items[it].food != false }
            if (left.isNotEmpty()) try {
                val reply = aiLines(left.joinToString("\n") { items[it].raw })
                val free = left.toMutableList()
                for (r in reply) {
                    val i = free.firstOrNull { items[it].upc.isNotEmpty() && items[it].upc in r.raw } ?: free.firstOrNull { norm(items[it].raw) == norm(r.raw) } ?: continue
                    free.remove(i)
                    val it = items[i]
                    cur[i] = it.copy(
                        name = r.name, size = r.size.ifBlank { it.size }, location = r.location, confidence = r.confidence,
                        food = if (r.confidence < ReceiptItem.CONFIDENT) null else it.food,
                    )
                }
                // The AI dropped these lines: keep the ones the receipt says are food.
                for (i in free) if (items[i].food != true) gone.add(i)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { aiError = e }
            // Lines the receipt marks non-food are not part of this pass.
            for (i in items.indices) if (i !in matched && items[i].food == false) gone.add(i)
        } else if (aiFull != null && matched.isEmpty()) {
            try {
                val ai = aiFull()
                if (ai.isNotEmpty()) return Result(ai, 0, asked, lookupError, null, false) else aiEmpty = true
            } catch (e: CancellationException) { throw e } catch (e: Exception) { aiError = e }
        }
        return Result(cur.filterIndexed { i, _ -> i !in gone }, matched.size, asked, lookupError, aiError, aiEmpty)
    }
}
