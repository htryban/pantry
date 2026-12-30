package com.trydent.pantry.ui.editor

/** Carries what is stored by line number (check marks, amounts tied to a step) over to an edited recipe. */
object EditKeep {
    /**
     * For each old line its place among the [new] lines, or null when it is gone. Equal lines are paired first, in
     * order; a line that was only reworded keeps its place when the lines around it still say where that is.
     */
    fun map(old: List<String>, new: List<String>): List<Int?> {
        val out = arrayOfNulls<Int>(old.size)
        val taken = HashSet<Int>()
        for (i in old.indices) {
            val j = new.indices.firstOrNull { it !in taken && new[it] == old[i] } ?: continue
            out[i] = j; taken += j
        }
        for (i in old.indices) if (out[i] == null) {
            val after = if (i == 0) 0 else (out[i - 1] ?: continue) + 1
            val before = if (i == old.lastIndex) new.size else (i + 1..old.lastIndex).firstNotNullOfOrNull { out[it] } ?: new.size
            // exactly as many reworded lines as there were: the first of them is this one
            val gone = (i..old.lastIndex).takeWhile { out[it] == null }.size
            if (after !in taken && after < new.size && before - after == gone) { out[i] = after; taken += after }
        }
        return out.toList()
    }

    fun links(links: Map<Int, List<Int>>, steps: List<Int?>, ingredients: List<Int?>): Map<Int, List<Int>> =
        links.mapNotNull { (step, used) ->
            val s = steps.getOrNull(step) ?: return@mapNotNull null
            val now = used.mapNotNull { ingredients.getOrNull(it) }
            // an empty list means "show no amounts here", which stays; one that lost all its ingredients does not
            if (now.isEmpty() && used.isNotEmpty()) null else s to now
        }.toMap()
}
