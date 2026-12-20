package com.trydent.pantry.core.food

/** 1 medium garlic clove is about 1 tsp minced. Small cloves count half, large cloves one and a half. */
const val MINCED_TSP_PER_CLOVE = 1.0

/** Volume equivalents for counted ingredients that are used chopped/minced (a tiny table; only garlic for now). */
object MincedEquivalent {
    private class Rule(val matches: (ParsedIngredient) -> Boolean, val tspPerCount: (ParsedIngredient) -> Double)

    private val words = Regex("[a-z]+")
    private val SKIP = setOf(
        "whole", "smashed", "halved", "sliced", "roasted", "head", "heads", "bulb", "bulbs", "powder", "salt", "paste", "granulated", "flakes",
    )

    private fun tokens(p: ParsedIngredient) = words.findAll((p.name + " " + p.note).lowercase()).map { it.value }.toList()

    private val RULES = listOf(
        Rule(
            matches = { p ->
                val t = tokens(p)
                val nameT = words.findAll(p.name.lowercase()).map { it.value }.toList()
                val cloves = p.unit?.id == "clove" || nameT.any { it == "clove" || it == "cloves" }
                cloves && nameT.contains("garlic") && t.none { it in SKIP } &&
                    !Regex("crushed whole|peeled whole", RegexOption.IGNORE_CASE).containsMatchIn(p.note)
            },
            tspPerCount = { p ->
                val t = tokens(p)
                MINCED_TSP_PER_CLOVE * when { "small" in t -> 0.5; "large" in t -> 1.5; else -> 1.0 }
            },
        ),
    )

    /** The minced amount ("1 ⅔ tbsp minced") for [p] in [system], or null when not applicable. */
    fun of(p: ParsedIngredient, system: UnitSystem): String? {
        val a = p.amount ?: return null
        if (p.isHeader) return null
        val rule = RULES.firstOrNull { it.matches(p) } ?: return null
        val per = rule.tspPerCount(p) * Units.TSP.toBase
        val (q, u) = Tidy.express(a.min * per, a.max * per, Dimension.VOLUME, system == UnitSystem.METRIC, Units.TSP)
        val q2 = if (q.max - q.min < 1e-9) Amount(q.min) else q
        return FormatImpl.amountFor(q2, u) + " " + FormatImpl.unitName(u, q2) + " minced"
    }
}
