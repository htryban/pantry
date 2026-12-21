package com.trydent.pantry.sync

import com.trydent.pantry.model.Category
import com.trydent.pantry.model.GroceryItem
import com.trydent.pantry.model.PantryItem
import com.trydent.pantry.model.Recipe

/** Who wins a merge of one object. */
enum class Winner { LOCAL, REMOTE, SAME }

/**
 * Pure merge rules from SPEC "Sync format": per object the newer `updatedAt` wins; list files merge
 * item by item by id with the same rule. Ties are broken deterministically (a tombstone beats a live
 * object, otherwise the larger `toString()`), so every client converges on the same value.
 */
object Merge {
    const val TOMBSTONE_TTL_MS: Long = 90L * 24 * 60 * 60 * 1000

    fun isExpired(deleted: Boolean, updatedAt: Long, now: Long): Boolean = deleted && updatedAt < now - TOMBSTONE_TTL_MS

    private inline fun <T : Any> winner(
        local: T?, remote: T, updatedAt: (T) -> Long, deleted: (T) -> Boolean,
    ): Winner = when {
        local == null -> Winner.REMOTE
        local == remote -> Winner.SAME
        updatedAt(remote) > updatedAt(local) -> Winner.REMOTE
        updatedAt(remote) < updatedAt(local) -> Winner.LOCAL
        deleted(remote) != deleted(local) -> if (deleted(remote)) Winner.REMOTE else Winner.LOCAL
        remote.toString() > local.toString() -> Winner.REMOTE
        else -> Winner.LOCAL
    }

    fun recipe(local: Recipe?, remote: Recipe): Winner = winner(local, remote, { it.updatedAt }, { it.deleted })

    /**
     * Item-by-item merge of two lists. Tombstones older than 90 days at [now] are dropped
     * (pass [now] = null to keep everything, e.g. when restoring a backup).
     */
    fun categories(local: List<Category>, remote: List<Category>, now: Long? = null): List<Category> =
        mergeItems(local, remote, { it.id }, { it.updatedAt }, { it.deleted }, now)

    fun grocery(local: List<GroceryItem>, remote: List<GroceryItem>, now: Long? = null): List<GroceryItem> =
        mergeItems(local, remote, { it.id }, { it.updatedAt }, { it.deleted }, now)

    fun pantry(local: List<PantryItem>, remote: List<PantryItem>, now: Long? = null): List<PantryItem> =
        mergeItems(local, remote, { it.id }, { it.updatedAt }, { it.deleted }, now)

    private fun <T : Any> mergeItems(
        local: List<T>, remote: List<T>,
        id: (T) -> String, updatedAt: (T) -> Long, deleted: (T) -> Boolean, now: Long?,
    ): List<T> {
        val out = LinkedHashMap<String, T>()
        local.forEach { out[id(it)] = it }
        for (r in remote) {
            val l = out[id(r)]
            if (winner(l, r, updatedAt, deleted) == Winner.REMOTE) out[id(r)] = r
        }
        return out.values.filterNot { now != null && isExpired(deleted(it), updatedAt(it), now) }
    }

    /** Same content regardless of order. */
    fun <T> sameSet(a: List<T>, b: List<T>): Boolean = a.size == b.size && a.toSet() == b.toSet()
}
