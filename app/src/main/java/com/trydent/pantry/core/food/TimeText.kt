package com.trydent.pantry.core.food

/**
 * Tidies a free-text recipe time for display: "20minutes minutes" -> "20 min",
 * "1 hour 5 minutes" -> "1 hr 5 min", "PT45M"-style leftovers are left to the importer.
 * Text it doesn't recognise comes back trimmed, unchanged.
 */
object TimeText {
    private val PART = Regex("(\\d+(?:[.,]\\d+)?)\\s*(hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s)\\b", RegexOption.IGNORE_CASE)
    private val UNITWORD = Regex("^(hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s|and|,|\\s)*$", RegexOption.IGNORE_CASE)

    fun tidy(raw: String): String {
        val t = raw.trim()
        val parts = PART.findAll(t).toList()
        if (parts.isEmpty()) return t
        // Everything outside the number+unit pairs must be leftover unit words or joiners.
        var rest = t
        parts.asReversed().forEach { rest = rest.removeRange(it.range) }
        if (!UNITWORD.matches(rest)) return t
        return parts.joinToString(" ") { m ->
            val n = m.groupValues[1]
            val u = when (m.groupValues[2].lowercase().first()) { 'h' -> "hr"; 'm' -> "min"; else -> "sec" }
            "$n $u"
        }
    }
}
