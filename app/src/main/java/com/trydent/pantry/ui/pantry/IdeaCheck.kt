package com.trydent.pantry.ui.pantry

import com.trydent.pantry.core.ai.Substitution
import com.trydent.pantry.core.ai.Suggestion
import com.trydent.pantry.core.ai.Suggestions
import com.trydent.pantry.core.food.Format
import com.trydent.pantry.core.food.IngredientParser
import com.trydent.pantry.core.food.MatchStatus
import com.trydent.pantry.core.food.PantryMatch
import com.trydent.pantry.core.food.Scaler
import com.trydent.pantry.core.food.UnitSystem
import com.trydent.pantry.model.PantryItem
import com.trydent.pantry.model.PantryStatus
import com.trydent.pantry.model.Recipe

/**
 * Checks the assistant's ideas against the real pantry, with the same matching the recipe screens use. Models put
 * dishes under "Make now" that need shopping, ask for things that are in the fridge, and offer an ingredient as a
 * swap for itself. Here every dish is sorted by what is really missing, so the groups can be trusted.
 */
object IdeaCheck {
    /** More than this to buy is not a quick trip. */
    const val TRIP_LIMIT = 4
    private val OPTIONAL = Regex("\\b(?:optional|for garnish|for garnishing|if desired|to garnish)\\b", RegexOption.IGNORE_CASE)
    private val ANY_OIL = Regex("(?:(?:cooking|neutral|vegetable|canola|frying|light) )?oil(?: or .*)?", RegexOption.IGNORE_CASE)
    private val AND = Regex("\\s+(?:and|plus|with)\\s+|\\s*[+&]\\s*")
    private val OILS = Regex("\\b(?:olive|vegetable|canola|sunflower|avocado|corn|peanut|grapeseed|cooking) oil\\b|^oil$", RegexOption.IGNORE_CASE)

    /** Flour is what these are made of, not something to use in their place. */
    private val FLOUR = Regex("\\bflour$", RegexOption.IGNORE_CASE)
    private val MADE_OF_FLOUR = Regex("\\b(?:bread|toast|buns?|rolls?|baguette|bagels?|pitas?|naan|tortillas?|wraps?|pasta|noodles?|spaghetti|penne)\\b(?! ?crumbs| flour)", RegexOption.IGNORE_CASE)

    fun settle(s: Suggestions, pantry: List<PantryItem>, recipes: List<Recipe>, servings: Int): Suggestions {
        if (pantry.none { !it.deleted }) return s
        val byId = recipes.associateBy { it.id }
        val seen = HashSet<String>()
        val now = ArrayList<Suggestion>(); val trip = ArrayList<Suggestion>(); val swaps = ArrayList<Suggestion>()
        for (idea in s.makeNow + s.withSwaps + s.quickTrip) {
            val saved = byId[idea.savedRecipeId]
            if (!seen.add(saved?.id ?: idea.title.trim().lowercase())) continue
            val lines = when {
                saved == null -> idea.recipe.ingredients
                else -> scaled(saved, servings)
            }
            val used = idea.substitutions.filter { real(it, pantry) }
            val missing = missing(lines, pantry)
            val covered = missing.filter { line -> used.any { replaces(it, line) } }
            // only the swaps that stand in for something this dish lacks
            val kept = used.filter { sub -> missing.any { replaces(sub, it) } || lines.any { names(sub.use, it) } }
            val buy = missing - covered.toSet()
            val checked = idea.copy(missing = buy, substitutions = kept)
            when {
                buy.isEmpty() && kept.isEmpty() -> now += checked
                buy.isEmpty() -> swaps += checked
                buy.size <= TRIP_LIMIT -> trip += checked
            }
        }
        return s.copy(makeNow = now, quickTrip = trip.sortedBy { it.missing.size }, withSwaps = swaps)
    }

    /** The lines of a dish the pantry doesn't cover, leaving out optional ones. */
    fun missing(lines: List<String>, pantry: List<PantryItem>): List<String> {
        val hasOil = pantry.any { !it.deleted && (it.staple || it.status != PantryStatus.OUT) && OILS.containsMatchIn(it.name.trim()) }
        return lines.zip(PantryMatch.matchAll(lines, pantry)).filter { (line, m) ->
            m.status == MatchStatus.MISSING && !OPTIONAL.containsMatchIn(line) &&
                !(hasOil && ANY_OIL.matches(IngredientParser.parse(line).name.trim()))
        }.map { it.first }
    }

    private fun scaled(r: Recipe, servings: Int): List<String> {
        val base = r.servingsCount?.takeIf { it > 0 } ?: return r.ingredients
        return r.ingredients.map { line ->
            val p = IngredientParser.parse(line)
            if (p.isHeader || p.amount == null) line else Format.ingredient(Scaler.scale(p, servings / base, UnitSystem.ORIGINAL))
        }
    }

    /** A swap worth showing: from the pantry, for something else. */
    private fun real(sub: Substitution, pantry: List<PantryItem>): Boolean {
        val parts = sub.use.split(AND).filter { it.isNotBlank() }
        if (parts.isEmpty() || PantryMatch.key(sub.instead).isEmpty()) return false
        if (FLOUR.containsMatchIn(sub.use.trim()) && MADE_OF_FLOUR.containsMatchIn(sub.instead)) return false
        // Something that is on hand needs no replacing.
        return !PantryMatch.match(sub.instead, pantry).covered && parts.all { PantryMatch.match(it, pantry).covered }
    }

    private fun names(what: String, line: String): Boolean {
        val a = PantryMatch.key(what); val b = PantryMatch.key(line)
        return a.isNotEmpty() && (a == b || PantryMatch.match(line, listOf(PantryItem(id = "", name = IngredientParser.parse(what).name))).covered)
    }

    private fun replaces(sub: Substitution, line: String) = names(sub.instead, line)
}
