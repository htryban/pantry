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

/** The servings one step up or down from [current], always a whole number; null when there is no lower one. */
fun stepServings(current: Double, by: Int): Double? =
    (if (by > 0) Math.floor(current + 1e-6) + 1 else Math.ceil(current - 1e-6) - 1).takeIf { it >= 1 }

/** The recipe as text, with the amounts as shown on screen: scaled and in the chosen units. */
fun shareText(v: RecipeView): String = buildString {
    val r = v.recipe
    appendLine(r.name)
    if (r.sourceUrl.isNotBlank()) appendLine(r.sourceUrl)
    val scaled = kotlin.math.abs(v.factor - 1.0) > 1e-6
    val base = r.servingsCount ?: FoodSafe.servings(r.servings)
    if (scaled && base != null) appendLine("Servings: ${com.trydent.pantry.core.food.Format.amount(com.trydent.pantry.core.food.Amount(base * v.factor))}")
    else if (!scaled && r.servings.isNotBlank()) appendLine("Servings: ${r.servings}")
    listOf("Prep" to r.prepTime, "Cook" to r.cookTime, "Total" to r.totalTime).filter { it.second.isNotBlank() }
        .forEach { (k, t) -> appendLine("$k: ${com.trydent.pantry.core.food.TimeText.tidy(t)}") }
    appendLine()
    appendLine("Ingredients")
    v.scaled.forEachIndexed { i, p -> appendLine(if (p.isHeader) "\n" + FoodSafe.headerText(p.raw) + ":" else "- " + v.ingredientTexts[i]) }
    appendLine()
    appendLine("Directions")
    var n = 1
    r.directions.forEach {
        if (FoodSafe.isHeaderLine(it)) appendLine("\n" + FoodSafe.headerText(it) + ":")
        else appendLine("${n++}. " + FoodSafe.scaleStep(it, v.factor, v.system))
    }
    if (r.notes.isNotBlank()) { appendLine(); appendLine("Notes"); appendLine(r.notes) }
}.trim()
