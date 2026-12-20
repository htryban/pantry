package com.trydent.pantry.core.food

internal object DurationImpl {
    private val UNIT = Regex("^(hours?|hrs?|minutes?|mins?|seconds?|secs?)\\b", RegexOption.IGNORE_CASE)

    private fun secs(u: String): Int = when (u.lowercase().first()) {
        'h' -> 3600
        'm' -> 60
        else -> 1
    }

    private class Piece(val min: Double, val max: Double, val end: Int, val unitSecs: Int)

    private fun piece(t: String, pos: Int): Piece? {
        val r = Num.parseRange(t, pos) ?: return null
        var p = r.second
        if (p < t.length && t[p] == '-') p++ else while (p < t.length && t[p] == ' ') p++
        val m = UNIT.find(t.substring(p)) ?: return null
        val e = p + m.value.length
        val us = secs(m.value)
        if (Regex("(?i)^\\s+rice\\b").containsMatchIn(t.substring(e))) return null
        return Piece(r.first.min * us, r.first.max * us, e, us)
    }

    fun find(step: String): List<TimerSpan> {
        val out = mutableListOf<TimerSpan>()
        val n = step.length
        var i = 0
        while (i < n) {
            val c = step[i]
            val numStart = Num.isDigit(c) || c in Num.UNI
            if (numStart && (i == 0 || !(step[i - 1].isLetterOrDigit() || step[i - 1] in "./°"))) {
                var pc = piece(step, i)
                if (pc != null) {
                    var min = pc.min; var max = pc.max; var end = pc.end; var last = pc.unitSecs
                    // "1 hour 15 minutes", "1 hour and 15 minutes"
                    while (true) {
                        val m = Regex("^(?:\\s*,?\\s*(?:and\\s+)?)").find(step.substring(end))!!
                        val q = end + m.value.length
                        if (q < n && (Num.isDigit(step[q]) || step[q] in Num.UNI)) {
                            val nx = piece(step, q)
                            if (nx != null && nx.unitSecs < last && min == max) {
                                min += nx.min; max += nx.max; end = nx.end; last = nx.unitSecs; continue
                            }
                        }
                        break
                    }
                    // "30 minutes to 1 hour"
                    val rg = Regex("^\\s*(?:to|-|–|—|or)\\s*").find(step.substring(end))
                    if (rg != null && min == max) {
                        val q = end + rg.value.length
                        if (q < n && (Num.isDigit(step[q]) || step[q] in Num.UNI)) {
                            val nx = piece(step, q)
                            if (nx != null && nx.min >= min) { max = nx.max; end = nx.end }
                        }
                    }
                    out += TimerSpan(i, end, Math.round(min).toInt(), Math.round(max).toInt(), label(min, max))
                    i = end
                    continue
                }
            }
            i++
        }
        val extra = Regex("(?i)\\b(half an hour|an hour)\\b").findAll(step).filter { m -> out.none { m.range.first < it.end && m.range.last + 1 > it.start } }
        for (m in extra) {
            val v = if (m.value.startsWith("half", true)) 1800 else 3600
            out += TimerSpan(m.range.first, m.range.last + 1, v, v, label(v.toDouble(), v.toDouble()))
        }
        return out.sortedBy { it.start }
    }

    private fun one(sec: Long): String {
        val h = sec / 3600; val m = (sec % 3600) / 60; val s = sec % 60
        val parts = mutableListOf<String>()
        if (h > 0) parts += "$h hr"
        if (m > 0) parts += "$m min"
        if (s > 0 || parts.isEmpty()) parts += "$s sec"
        return parts.joinToString(" ")
    }

    fun label(min: Double, max: Double): String {
        val a = Math.round(min); val b = Math.round(max)
        if (a == b) return one(a)
        fun unitOf(x: Long) = when { x >= 3600 && x % 3600 == 0L -> 3600; x >= 60 && x % 60 == 0L && x < 3600 -> 60; x < 60 -> 1; else -> 0 }
        val ua = unitOf(a); val ub = unitOf(b)
        if (ua != 0 && ua == ub) {
            val name = when (ua) { 3600 -> "hr"; 60 -> "min"; else -> "sec" }
            return "${a / ua}–${b / ua} $name"
        }
        if (a % 60 == 0L && b % 60 == 0L && a < 7200 * 60 && ua != 3600 && ub != 3600) return "${a / 60}–${b / 60} min"
        return one(a) + "–" + one(b)
    }
}
