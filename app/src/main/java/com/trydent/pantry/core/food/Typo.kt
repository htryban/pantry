package com.trydent.pantry.core.food

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.min

/**
 * Strict typo tolerance for food words. A word in [FoodWords.VOCABULARY] is never changed. Any other word of
 * [MIN_LENGTH]+ letters is changed only when exactly one vocabulary word with the same first letter is closest,
 * at Damerau-Levenshtein distance 1 (2 for words of 8+ letters). Words are expected lowercase and singular.
 */
internal object Typo {
    private const val MIN_LENGTH = 5
    private const val LONG_WORD = 8
    private const val CACHE_LIMIT = 4000

    private val byInitial: Map<Char, List<String>> = FoodWords.VOCABULARY.groupBy { it[0] }
    private val cache = ConcurrentHashMap<String, String>()

    fun known(word: String) = word in FoodWords.VOCABULARY

    /** [word] with other spellings folded together ("chilli" -> "chili"), else with a typo fixed, else unchanged. */
    fun correct(word: String): String {
        FoodWords.SPELLINGS[word]?.let { return it }
        if (word.length < MIN_LENGTH || known(word)) return word
        cache[word]?.let { return it }
        val result = closest(word) ?: word
        if (cache.size >= CACHE_LIMIT) cache.clear()
        cache[word] = result
        return result
    }

    private fun closest(word: String): String? {
        var best = reach(word.length)
        val found = HashSet<String>()
        for (v in byInitial[word[0]].orEmpty()) {
            if (abs(v.length - word.length) > best) continue
            val d = distance(word, v)
            if (d > best) continue
            if (d < best) { best = d; found.clear() }
            found += FoodWords.SPELLINGS[v] ?: v
        }
        return found.singleOrNull()
    }

    private fun reach(length: Int) = if (length >= LONG_WORD) 2 else 1

    /** Two words that are both outside the vocabulary and close enough to be one word, one of them mistyped. */
    fun alike(a: String, b: String): Boolean {
        if (a.length < MIN_LENGTH || b.length < MIN_LENGTH || a[0] != b[0] || known(a) || known(b)) return false
        val max = reach(min(a.length, b.length))
        return abs(a.length - b.length) <= max && distance(a, b) <= max
    }

    /** Damerau-Levenshtein distance, counting a swap of neighbouring letters as one edit. */
    fun distance(a: String, b: String): Int {
        var two = IntArray(b.length + 1)
        var one = IntArray(b.length + 1) { it }
        var row = IntArray(b.length + 1)
        for (i in 1..a.length) {
            row[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var d = minOf(row[j - 1] + 1, one[j] + 1, one[j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d = min(d, two[j - 2] + 1)
                row[j] = d
            }
            val spare = two; two = one; one = row; row = spare
        }
        return one[b.length]
    }
}
