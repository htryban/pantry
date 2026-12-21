package com.trydent.pantry.core.ai

/** Pulls the JSON out of free-form model replies (local reasoning models add think blocks and fences). */
object JsonExtract {
    private val think = Regex("<think(ing)?>.*?</think(ing)?>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val unclosedThink = Regex("^\\s*<think(ing)?>.*", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val fence = Regex("```(?:json|JSON)?\\s*(.*?)```", RegexOption.DOT_MATCHES_ALL)

    /** First balanced top-level JSON object (or array) in [text], or null. */
    fun firstJson(text: String): String? {
        var t = think.replace(text, "")
        // A reply cut off inside <think> has no JSON.
        if (unclosedThink.matches(t)) return null
        fence.find(t)?.let { m -> firstBalanced(m.groupValues[1])?.let { return it } }
        return firstBalanced(t)
    }

    private fun firstBalanced(s: String): String? {
        var start = -1
        for (i in s.indices) if (s[i] == '{' || s[i] == '[') { start = i; break }
        while (start >= 0) {
            val end = matchEnd(s, start)
            if (end > 0 && valid(s.substring(start, end))) return s.substring(start, end)
            // Unbalanced from this start (e.g. a stray brace in prose); try the next opener.
            var next = -1
            for (i in start + 1 until s.length) if (s[i] == '{' || s[i] == '[') { next = i; break }
            start = next
        }
        return null
    }

    private fun valid(t: String) = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(t) }.isSuccess

    /** Index just after the bracket that closes the one at [start], honouring strings; -1 if unbalanced. */
    private fun matchEnd(s: String, start: Int): Int {
        var depth = 0
        var inStr = false
        var esc = false
        for (i in start until s.length) {
            val c = s[i]
            if (inStr) {
                if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false
                continue
            }
            when (c) {
                '"' -> inStr = true
                '{', '[' -> depth++
                '}', ']' -> { depth--; if (depth == 0) return i + 1 }
            }
        }
        return -1
    }
}
