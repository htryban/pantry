package com.trydent.pantry.sync.keep

import com.trydent.pantry.core.food.Grocery
import com.trydent.pantry.core.food.IngredientParser
import com.trydent.pantry.model.GroceryItem
import kotlinx.serialization.Serializable

/** One line of the Keep note. */
data class KeepLine(val id: String, val text: String, val checked: Boolean)

/** Ties a grocery item to a Keep line and remembers how both looked when they last agreed. */
@Serializable
data class KeepLink(
    val groceryId: String,
    /** null = sent to Keep, its id not known yet. */
    val keepId: String? = null,
    /** The grocery item's text and the Keep line's text at the last sync. */
    val text: String = "",
    val keepText: String = "",
    val checked: Boolean = false,
    val since: Long = 0,
    /** The Keep line is to be ticked and forgotten: its item was removed from Pantry, or replaced by a new line. */
    val closing: Boolean = false,
)

@Serializable
data class KeepLinks(val note: String = "", val links: List<KeepLink> = emptyList())

/** What a sync has to do on each side. [links] is the state to keep once the Pantry part is saved. */
data class KeepPlan(
    val save: List<GroceryItem>,
    val delete: List<String>,
    val add: List<String>,
    val check: List<String>,
    val uncheck: List<String>,
    val links: List<KeepLink>,
) {
    val editsKeep get() = add.isNotEmpty() || check.isNotEmpty() || uncheck.isNotEmpty()
    val editsPantry get() = save.isNotEmpty() || delete.isNotEmpty()

    companion object {
        /** How long to wait for a line sent to Keep to turn up before sending it again. */
        const val RESEND_MS = 10 * 60_000L

        /**
         * Compares both lists with the links from the last sync. A side that changed since then wins; when both
         * changed, Keep wins. Rules that keep it safe:
         *  - lines already ticked in Keep are never imported (old lists are full of them);
         *  - nothing is ever deleted in Keep: an item removed from Pantry is ticked there;
         *  - only a recorded deletion ([all] includes deleted items) ticks a line. An item that is simply absent,
         *    say after losing the app's data, is imported from Keep again.
         * Run it again with the lines Keep reports after the edits: that settles the links, and plans nothing more
         * when all edits arrived.
         */
        fun make(all: List<GroceryItem>, lines: List<KeepLine>, last: List<KeepLink>, now: Long): KeepPlan {
            val items = all.associateBy { it.id }
            val byId = lines.associateBy { it.id }
            val save = ArrayList<GroceryItem>(); val delete = ArrayList<String>()
            val add = ArrayList<String>(); val check = ArrayList<String>(); val uncheck = ArrayList<String>()
            val links = ArrayList<KeepLink>()
            val takenLines = last.mapNotNullTo(HashSet()) { it.keepId }
            val takenItems = last.filter { !it.closing }.mapTo(HashSet()) { it.groceryId }

            fun send(item: GroceryItem) {
                val text = oneLine(item.text)
                // Bought before: untick that line instead of adding the same one again.
                val old = lines.firstOrNull { it.checked && it.id !in takenLines && same(it.text, text) }
                if (old != null) {
                    takenLines += old.id
                    uncheck += old.id
                    links += KeepLink(item.id, old.id, item.text, old.text, true, now)
                    return
                }
                add += text
                links += KeepLink(item.id, null, item.text, text, false, now)
            }

            for (old in last) {
                var link = old
                if (link.keepId == null) {
                    val found = lines.firstOrNull { !it.checked && it.id !in takenLines && same(it.text, link.keepText) }
                    if (found == null) {
                        if (now - link.since < RESEND_MS) links += link else takenItems -= link.groceryId
                        continue
                    }
                    takenLines += found.id
                    link = link.copy(keepId = found.id, keepText = found.text)
                }
                val line = byId[link.keepId]
                val item = items[link.groceryId]
                if (link.closing || item == null || item.deleted) {
                    // no line, or already ticked: done. No record of a deletion: forget the link, the line is imported below
                    if (line == null || line.checked) continue
                    if (!link.closing && item == null) { takenLines -= line.id; continue }
                    check += line.id
                    links += link.copy(closing = true)
                    continue
                }
                if (line == null) { delete += item.id; continue }

                var next = item
                var checked = link.checked
                when {
                    line.checked != link.checked -> { next = next.copy(checked = line.checked); checked = line.checked }
                    item.checked != link.checked -> (if (item.checked) check else uncheck).add(line.id)
                }
                if (line.text != link.keepText && line.text.isNotBlank()) {
                    next = described(next, line.text)
                } else if (item.text != link.text && !next.checked) {
                    // Keep's own code can add and tick lines but not reword them: tick the old one, add the new one
                    links += link.copy(closing = true)
                    check.remove(line.id); uncheck.remove(line.id)
                    if (!line.checked) check += line.id
                    if (next != item) save += next
                    send(next)
                    continue
                }
                if (next != item) save += next
                links += link.copy(text = next.text, keepText = line.text, checked = checked)
            }

            val free = all.filter { !it.deleted && !it.checked && it.id !in takenItems && it.text.isNotBlank() }.toMutableList()
            var order = (all.filter { !it.deleted }.maxOfOrNull { it.order } ?: -1) + 1
            for (line in lines) {
                if (line.id in takenLines || line.checked || line.text.isBlank()) continue
                val match = free.firstOrNull { same(it.text, line.text) }
                val item = if (match != null) match.also { free.remove(it) }
                    // the id comes from the line, so two devices importing it make one item, not two
                    else described(GroceryItem(id = "keep-${line.id}", text = "", order = order++), line.text).also { save += it }
                links += KeepLink(item.id, line.id, item.text, line.text, false, now)
            }
            free.forEach(::send)
            return KeepPlan(save, delete, add, check, uncheck, links)
        }

        fun oneLine(s: String) = s.replace(Regex("\\s+"), " ").trim()

        private fun same(a: String, b: String) = oneLine(a).equals(oneLine(b), ignoreCase = true)

        private fun described(item: GroceryItem, text: String): GroceryItem {
            val t = oneLine(text)
            val p = IngredientParser.parse(t)
            val name = p.name.ifBlank { t }
            return item.copy(text = t, name = name.lowercase(), quantity = p.amount?.min, unit = p.unit?.id, aisle = Grocery.aisle(name))
        }
    }
}
