package com.trydent.pantry.ui.common

import com.trydent.pantry.core.food.ParsedIngredient
import com.trydent.pantry.core.food.StepMention
import com.trydent.pantry.core.food.TimerSpan
import com.trydent.pantry.core.food.UnitSystem
import com.trydent.pantry.model.Recipe
import com.trydent.pantry.ui.dev.FoodSafe

/** Everything the UI needs to display a recipe at a given scale. Computed once per (recipe, factor, system). */
class RecipeView(
    val recipe: Recipe,
    val factor: Double,
    val system: UnitSystem,
) {
    val parsed: List<ParsedIngredient> = recipe.ingredients.map { FoodSafe.parse(it) }
    val scaled: List<ParsedIngredient> = parsed.map { FoodSafe.scale(it, factor, system) }
    val ingredientTexts: List<String> = scaled.map { FoodSafe.text(it, system) }
    private val mentions: List<List<StepMention>> = FoodSafe.annotate(recipe.directions, parsed)
    val steps: List<StepRender> = recipe.directions.mapIndexed { i, s -> buildStep(i, s) }

    /** Ingredient indices linked to a step (manual links replace automatic matches). */
    fun linkedIngredients(step: Int): List<Int> =
        recipe.stepLinks[step]?.filter { it in parsed.indices && !parsed[it].isHeader }
            ?: mentions.getOrNull(step).orEmpty().map { it.ingredientIndex }.filter { it in parsed.indices }.distinct()

    /** Ingredients a step uses fully (with amounts) and those only partly used (no amounts). */
    fun fullIngredients(step: Int): List<Int> = annotated(step)
    fun partialIngredients(step: Int): List<Int> {
        if (recipe.stepLinks.containsKey(step)) return emptyList()
        val full = annotated(step).toSet()
        return linkedIngredients(step).filter { it !in full }
    }

    /** Ingredients whose amount is shown inline. */
    private fun annotated(step: Int): List<Int> =
        recipe.stepLinks[step]?.filter { it in parsed.indices && !parsed[it].isHeader }
            ?: mentions.getOrNull(step).orEmpty().filter { it.full }.map { it.ingredientIndex }.distinct()

    private fun buildStep(index: Int, text: String): StepRender {
        if (FoodSafe.isHeaderLine(text)) return StepRender(FoodSafe.headerText(text), emptyList(), emptyList(), true)
        val ms = mentions.getOrNull(index).orEmpty().filter { it.start in 0..it.end && it.end <= text.length }
            .sortedBy { it.start }
        val wanted = annotated(index).toMutableSet()
        val sb = StringBuilder()
        val notes = ArrayList<IntRange>()
        var cursor = 0
        val used = HashSet<Int>()
        for (m in ms) {
            if (m.start < cursor) continue
            sb.append(FoodSafe.scaleStep(text.substring(cursor, m.start), factor, system))
            sb.append(text, m.start, m.end)
            cursor = m.end
            if (m.ingredientIndex in wanted && used.add(m.ingredientIndex)) {
                val meas = FoodSafe.measure(scaled[m.ingredientIndex], system)
                if (meas.isNotBlank()) {
                    sb.append(' ')
                    val s = sb.length
                    sb.append('(').append(meas).append(')')
                    notes += s until sb.length
                }
            }
        }
        sb.append(FoodSafe.scaleStep(text.substring(cursor), factor, system))
        // manual links without a matched mention: append at the end
        for (ing in wanted.filter { it !in used }) {
            val meas = FoodSafe.measure(scaled[ing], system)
            if (meas.isBlank()) continue
            val nm = parsed[ing].name.ifBlank { parsed[ing].raw }
            sb.append(' ')
            val s = sb.length
            sb.append('(').append(meas).append(' ').append(nm).append(')')
            notes += s until sb.length
        }
        val str = sb.toString()
        val spans = FoodSafe.durations(str).filter { sp ->
            sp.start in 0 until sp.end && sp.end <= str.length && notes.none { sp.start in it || sp.end - 1 in it }
        }
        return StepRender(str, notes, spans, false)
    }
}

class StepRender(
    val text: String,
    val annotations: List<IntRange>,
    val timers: List<TimerSpan>,
    val isHeader: Boolean,
)

fun formatDuration(totalSeconds: Long): String {
    val s = totalSeconds.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

fun shareText(r: Recipe): String = buildString {
    appendLine(r.name)
    if (r.sourceUrl.isNotBlank()) appendLine(r.sourceUrl)
    if (r.servings.isNotBlank()) appendLine("Servings: ${r.servings}")
    appendLine()
    appendLine("Ingredients")
    r.ingredients.forEach { appendLine(if (FoodSafe.isHeaderLine(it)) "\n" + FoodSafe.headerText(it) else "- $it") }
    appendLine()
    appendLine("Directions")
    var n = 1
    r.directions.forEach { if (FoodSafe.isHeaderLine(it)) appendLine("\n" + FoodSafe.headerText(it)) else appendLine("${n++}. $it") }
    if (r.notes.isNotBlank()) { appendLine(); appendLine("Notes"); appendLine(r.notes) }
}.trim()
