package com.trydent.pantry.core.importer

import com.trydent.pantry.core.food.Servings
import com.trydent.pantry.model.Recipe
import java.util.UUID

/**
 * Reads a recipe out of plain text: what Pantry itself shares, or one copied from a message, a note or an e-mail.
 * It needs an "Ingredients" heading; without one there is no telling a recipe from any other text.
 */
object TextRecipe {
    private val INGREDIENTS = heading("ingredients?|what you(?:'|’)?ll need|you(?:'|’)?ll need")
    private val DIRECTIONS = heading("directions?|instructions?|method|preparation|steps|how to make(?: it)?")
    private val NOTES = heading("(?:recipe )?notes?|tips?")
    private val NUTRITION = heading("nutrition(?:al)?(?: (?:facts|information|info))?")
    private val FIELD = Regex("^(servings?|serves|yields?|makes|prep(?: time)?|cook(?: time)?|total(?: time)?|source|from)\\s*[:\\-–]\\s*(.+)$", RegexOption.IGNORE_CASE)
    private val SERVES = Regex("^(?:serves|makes)\\s+\\d.*$", RegexOption.IGNORE_CASE)
    private val BULLET = Regex("^(?:[•·▢☐□◦▪*]+\\s*|[-–—]\\s+)+")
    private val STEP_NUMBER = Regex("^(?:step\\s*)?\\d{1,2}\\s*[.):]\\s+", RegexOption.IGNORE_CASE)
    private val URL_ONLY = Regex("^https?://\\S+$", RegexOption.IGNORE_CASE)

    private fun heading(words: String) = Regex("^[#*_\\s]*(?:$words)[*_\\s]*:?[*_\\s]*$", RegexOption.IGNORE_CASE)

    fun parse(text: String, now: Long = System.currentTimeMillis()): Recipe? {
        val lines = text.replace("\r\n", "\n").replace('\u00A0', ' ').lines().map { it.trim() }
        if (lines.none { INGREDIENTS.matches(it) }) return null
        var name = ""; var servings = ""; var prep = ""; var cook = ""; var total = ""; var source = ""; var url = ""
        val about = ArrayList<String>(); val ingredients = ArrayList<String>(); val directions = ArrayList<String>()
        val notes = ArrayList<String>(); val nutrition = ArrayList<String>()
        var part = about
        for (line in lines) {
            when {
                INGREDIENTS.matches(line) -> { part = ingredients; continue }
                DIRECTIONS.matches(line) -> { part = directions; continue }
                part !== about && NOTES.matches(line) -> { part = notes; continue }
                part !== about && NUTRITION.matches(line) -> { part = nutrition; continue }
            }
            if (line.isEmpty()) { if (part === notes && notes.isNotEmpty()) notes += ""; continue }
            when {
                part === about -> {
                    val f = FIELD.find(line)
                    when {
                        URL_ONLY.matches(line) -> if (url.isEmpty()) url = line
                        f != null && name.isNotEmpty() -> {
                            val v = f.groupValues[2].trim()
                            when (f.groupValues[1].lowercase().substringBefore(' ')) {
                                "prep" -> prep = v
                                "cook" -> cook = v
                                "total" -> total = v
                                "source", "from" -> source = v
                                else -> servings = v
                            }
                        }
                        SERVES.matches(line) && name.isNotEmpty() -> servings = line
                        name.isEmpty() -> name = line.trim('#', '*', '_', ' ')
                        else -> about += line
                    }
                }
                part === ingredients -> ingredients += BULLET.replace(line, "")
                part === directions -> directions += STEP_NUMBER.replace(BULLET.replace(line, ""), "")
                else -> part += line
            }
        }
        if (ingredients.none { it.isNotBlank() }) return null
        return Recipe(
            id = UUID.randomUUID().toString(), name = name, description = about.joinToString("\n"),
            ingredients = ingredients.filter { it.isNotBlank() }, directions = directions.filter { it.isNotBlank() },
            notes = notes.joinToString("\n").trim(), nutrition = nutrition.joinToString("\n").trim(),
            servings = servings, servingsCount = Servings.parse(servings),
            prepTime = prep, cookTime = cook, totalTime = total, sourceName = source, sourceUrl = url,
            createdAt = now, updatedAt = now,
        )
    }
}
