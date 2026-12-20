package com.trydent.pantry.ui.dev

import com.trydent.pantry.core.food.*
import com.trydent.pantry.core.importer.*
import com.trydent.pantry.model.Recipe

/**
 * TEMPORARY: wraps every call into the core/importer APIs so a NotImplementedError (stub) does not crash
 * the UI while those agents' work is not merged. The lead can delete this file and inline the calls
 * (or leave it: the fallbacks are harmless).
 */
object FoodSafe {
    /** A header line: ends in ':' or is wrapped in '#'. */
    fun isHeaderLine(line: String): Boolean {
        val t = line.trim()
        return t.isNotEmpty() && (t.endsWith(":") || (t.startsWith("#") && t.length > 1))
    }

    fun headerText(line: String): String = line.trim().trim('#').trim().trimEnd(':').trim()

    fun parse(line: String): ParsedIngredient =
        runCatching { IngredientParser.parse(line) }.getOrElse {
            ParsedIngredient(raw = line, isHeader = isHeaderLine(line), name = line.trim())
        }

    fun scale(p: ParsedIngredient, factor: Double, system: UnitSystem): ParsedIngredient =
        if (p.isHeader) p else runCatching { Scaler.scale(p, factor, system) }.getOrDefault(p)

    fun text(p: ParsedIngredient, system: UnitSystem = UnitSystem.ORIGINAL): String =
        if (p.isHeader) headerText(p.raw) else runCatching { Format.ingredient(p, system) }.getOrDefault(p.raw)

    fun measure(p: ParsedIngredient, system: UnitSystem = UnitSystem.ORIGINAL): String = runCatching { Format.measure(p, system) }.getOrDefault("")

    fun servings(text: String): Double? = runCatching { Servings.parse(text) }.getOrNull()

    fun annotate(steps: List<String>, ings: List<ParsedIngredient>): List<List<StepMention>> =
        runCatching { StepAnnotator.annotate(steps, ings) }.getOrElse { steps.map { emptyList() } }

    fun scaleStep(step: String, factor: Double, system: UnitSystem): String =
        if (factor == 1.0 && system == UnitSystem.ORIGINAL) step
        else runCatching { StepScaler.scale(step, factor, system) }.getOrDefault(step)

    fun durations(step: String): List<TimerSpan> = runCatching { DurationFinder.find(step) }.getOrDefault(emptyList())

    fun merge(items: List<ParsedIngredient>): List<ParsedIngredient>? = runCatching { Grocery.merge(items) }.getOrNull()

    fun aisle(name: String): String = runCatching { Grocery.aisle(name) }.getOrDefault("Other")

    fun findUrl(text: String): String? = runCatching { UrlFinder.find(text) }.getOrElse {
        Regex("""https?://\S+""").find(text)?.value
    }
}
