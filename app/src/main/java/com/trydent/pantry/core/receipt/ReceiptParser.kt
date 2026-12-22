package com.trydent.pantry.core.receipt

import kotlin.math.max
import kotlin.math.min

/**
 * Rule-based grocery receipt parser (no AI, pure Kotlin). Input is OCR text rows as ML Kit returns
 * them (possibly out of order, prices on their own rows); output is cleaned food items with a
 * confidence each.
 */
object ReceiptParser {
    private const val PRICE = "\\$?\\s?\\d{1,4}[.,]\\d{2}"

    private val trailingPrice = Regex("(?<![\\d.])($PRICE)\\s*(-)?\\s*([A-Z]{1,2})?\\s*$")
    private val priceOnly = Regex("^\\s*($PRICE)\\s*-?\\s*[A-Z]{0,2}\\s*$")
    private val anyPrice = Regex("(?<![\\d.])$PRICE(?![\\d])")
    private val atQty = Regex("(?<![\\d.])(\\d{1,3})\\s*@\\s*\\$?\\s?\\d{1,4}[.,]\\d{2}")
    private val weighQty = Regex("(?<![\\d.])(\\d{1,3}(?:[.,]\\d{1,3})?)\\s*(lbs?|kg|oz|g)\\b\\s*@\\s*\\$?\\s?\\d{1,4}[.,]\\d{2}\\s*(?:/|per)?\\s*(lbs?|kg|oz|g)?", RegexOption.IGNORE_CASE)
    private val qtyOnlyLine = Regex("^\\s*(?:(\\d{1,3})\\s*@.*|(\\d{1,3}(?:\\.\\d{1,3})?)\\s*(lbs?|kg|oz)\\b.*@.*|\\d+\\s*(?:lbs?|kg)\\s*/.*)$", RegexOption.IGNORE_CASE)
    private val xPrefix = Regex("^(\\d{1,2})\\s*[xX]\\s+(?=[A-Za-z])")
    private val qtyWord = Regex("^(?:QTY|QUANTITY)\\s*:?\\s*(\\d{1,3})\\s+", RegexOption.IGNORE_CASE)
    private val sizeToken = Regex("(?<![A-Za-z0-9.])(\\d{1,4}(?:[.,]\\d{1,2})?)\\s?(fl\\s?oz|oz|lbs?|gal|qt|pt|ct|pk|pack|l|ml|g|kg|dz|doz)(?![A-Za-z])", RegexOption.IGNORE_CASE)
    /** Item codes, also with a tax flag glued on ("275170F"). */
    private val codeToken = Regex("(?<![A-Za-z0-9])\\d{4,14}[A-Z]?(?![A-Za-z0-9])")
    private val leadFlag = Regex("^[A-Z]\\s+(?=\\d{4,})")
    private val trailFlag = Regex("\\s+[FNTABXE]$")
    private val discountRef = Regex("^\\s*\\d*\\s*/\\s*\\d+|^TPD\\b|^\\d{4,}\\s*/", RegexOption.IGNORE_CASE)

    /**
     * @param lines OCR rows.
     * @param vocabulary ingredient names (saved recipes + pantry) used to correct OCR typos and expand
     *   short names ("tomato" -> "crushed tomato" only if very similar); optional.
     */
    fun parse(lines: List<String>, vocabulary: Collection<String> = emptyList()): List<ReceiptItem> {
        val vocab = vocabulary.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
        val out = ArrayList<Cand>()
        // Walmart-style receipt: item lines carry a 12-13 digit UPC, and F/R vs X flags mean food vs non-food.
        val rows = lines.map { fixUpc(it.replace('\u00A0', ' ').replace(Regex("\\s+"), " ").trim()) }
        upcStyle = rows.any { upcAny.containsMatchIn(it) }
        for (line in rows) {
            if (line.length < 2) continue
            // Qty / weight line that belongs to the previous item ("2 @ 1.99", "1.23 lb @ 2.99/lb").
            if (qtyOnlyLine.matches(line) && !line.any { it.isLetter() && it !in "lbskgozLBSKGOZ" }) {
                out.lastOrNull()?.let { applyQtyLine(it, line) }
                continue
            }
            parseLine(line)?.let { out.add(it) }
        }
        // Merge duplicates, then finish.
        val merged = LinkedHashMap<String, Cand>()
        for (c in out) {
            // Same barcode = same product however OCR spelled it; different barcodes never merge.
            val key = if (c.upc.isNotEmpty()) "upc|" + c.upc + "|" + (c.unit ?: "") else c.name + "|" + c.size + "|" + (c.unit ?: "")
            val ex = merged[key]
            if (ex == null) merged[key] = c else ex.qty = (ex.qty ?: 1.0) + (c.qty ?: 1.0)
        }
        return merged.values.mapNotNull { finish(it, vocab) }
    }

    private var upcStyle = false
    private val upcAny = Regex("(?<!\\d)\\d{12,13}(?!\\d)")
    /** "NAME UPC [F] PRICE [R]" -> name part, flag before price, flag after price. */
    private val upcLine = Regex("^(.*?(?<!\\d)\\d{12,13})\\s+(?:([A-Z])\\s+)?\\$?\\d{1,4}[.,]\\d{2}\\s*(-)?\\s*([A-Z]{1,2})?\\s*$")

    /** "NAME UPC [F]" whose price landed on another row (creased or tilted receipt). */
    private val upcNoPrice = Regex("^(.*[A-Za-z].*?(?<!\\d)\\d{12,13})(?:\\s+([A-Z]))?\\s*$")
    private val gluedFlag = Regex("(?<!\\d)(\\d{12,13})([A-Z])(?![A-Za-z0-9])")
    /** A barcode read with one or two gaps, before a price, its flag possibly glued on ("012345 275170F 12.62"). */
    private val splitUpc = Regex("(?<![\\d.])(?<!\\d )(\\d{2,10}(?: \\d{2,9}){1,2})([A-Z])?(?=\\s+(?:[A-Z]\\s+)?\\$?\\d{1,4}[.,]\\d{2}(?!\\d))")

    /**
     * Repairs OCR spacing around a barcode: "012345085570F" -> "012345085570 F", "012345275 170" -> "012345275170",
     * "012345 275170F" -> "012345275170 F".
     */
    private fun fixUpc(raw: String): String = splitUpc.replace(gluedFlag.replace(zeroInUpc(raw), "$1 $2")) { m ->
        val joined = m.groupValues[1].replace(" ", "")
        if (joined.length == 12) (joined + " " + m.groupValues[2]).trim() else m.value
    }

    /** The letter O read inside a 12-13 character barcode ("01234527517o"). */
    private val upcWithO = Regex("(?<![A-Za-z0-9])(?=[0-9oO]*[oO])(?=(?:[oO]*\\d){9})[0-9oO]{12,13}(?![A-Za-z0-9])")
    private fun zeroInUpc(line: String) = upcWithO.replace(line) { it.value.replace('o', '0').replace('O', '0') }

    private fun foodSignal(flags: String): Boolean? = when {
        !upcStyle || flags.isEmpty() -> null
        'F' in flags || 'R' in flags -> true
        'X' in flags || 'T' in flags -> false
        else -> null
    }

    private class Cand(
        var name: String,
        val raw: String,
        var qty: Double?,
        var unit: String?,
        var size: String,
        val hadPrice: Boolean,
        val flags: String = "",
        val upc: String = "",
    )

    private fun applyQtyLine(c: Cand, line: String) {
        weighQty.find(line)?.let {
            c.qty = it.groupValues[1].replace(',', '.').toDoubleOrNull()
            c.unit = normUnit(it.groupValues[2]); return
        }
        atQty.find(line)?.let { c.qty = it.groupValues[1].toDoubleOrNull(); return }
    }

    private fun normUnit(u: String): String = when (u.lowercase()) {
        "lbs", "lb" -> "lb"; "dz", "doz" -> "dozen"; "fl oz", "floz" -> "fl oz"; else -> u.lowercase()
    }

    /** OCR reads the O of "28OZ" as a zero ("280Z"); a digit run ending in 0 then Z is a size in ounces. */
    private val zeroOz = Regex("(?<=\\d)0Z(?![A-Za-z])", RegexOption.IGNORE_CASE)
    /** Store / register numbers in header lines ("FRESH MART #0412", "STORE #12"). */
    private val storeNumber = Regex("#\\s?\\d{2,}")

    private fun parseLine(original: String): Cand? {
        var s = zeroOz.replace(original, "OZ")
        val up = s.uppercase()
        if (discountRef.containsMatchIn(s)) return null
        if (isJunk(up)) return null

        var qty: Double? = null
        var unit: String? = null
        var size = ""

        // Negative / discount price lines.
        val tp = trailingPrice.find(s)
        if (tp != null && tp.groupValues[2] == "-") return null
        val bare = if (tp == null) upcNoPrice.find(s) else null
        val hadPrice = tp != null || bare != null || anyPrice.containsMatchIn(s)
        if (priceOnly.matches(s)) return null
        if (!hadPrice && ReceiptLexicon.storeNames.any { up.contains(it) }) return null
        if (!hadPrice && storeNumber.containsMatchIn(up)) return null

        var flags = ""
        val um = upcLine.find(s)
        if (um != null && um.groupValues[3] != "-") {
            flags = (um.groupValues[2] + um.groupValues[4]).uppercase()
            s = um.groupValues[1]
        } else if (bare != null) {
            flags = bare.groupValues[2].uppercase()
            s = bare.groupValues[1]
        } else if (tp != null) {
            flags = tp.groupValues[3].uppercase()
            tp.groups[3]?.let { s = s.removeRange(it.range) }   // else the flag ends up in the name ("pepper r")
        }

        // Weighted item embedded in the same line.
        weighQty.find(s)?.let {
            qty = it.groupValues[1].replace(',', '.').toDoubleOrNull(); unit = normUnit(it.groupValues[2])
            s = s.removeRange(it.range)
        }
        atQty.find(s)?.let {
            qty = it.groupValues[1].toDoubleOrNull(); s = s.removeRange(it.range)
        }
        // Remove prices (all of them), then trailing tax flags.
        s = anyPrice.replace(s, " ").trim()
        s = leadFlag.replace(s, "")
        s = qtyWord.find(s)?.let { if (qty == null) qty = it.groupValues[1].toDoubleOrNull(); s.removeRange(it.range) } ?: s
        xPrefix.find(s)?.let { if (qty == null) qty = it.groupValues[1].toDoubleOrNull(); s = s.removeRange(it.range) }
        s = codeToken.replace(s, " ").trim()
        // Package size ("28OZ", "24 CT").
        sizeToken.find(s)?.let {
            val n = it.groupValues[1].replace(',', '.'); val u = normUnit(it.groupValues[2].replace(Regex("\\s"), "").let { x -> if (x.equals("floz", true)) "fl oz" else x })
            size = "${trimNum(n)} $u"; s = s.removeRange(it.range)
        }
        s = s.replace(Regex("[^A-Za-z0-9%&' /-]"), " ").replace(Regex("\\s+"), " ").trim()
        while (trailFlag.containsMatchIn(s)) s = trailFlag.replace(s, "").trim()

        var tokens = s.split(' ').map { it.trim('-', '\'', '/') }.filter { it.isNotEmpty() && !Regex("\\d+/\\d+").matches(it) }
        if (tokens.isEmpty()) return null
        // Drop leading store-brand tokens (may be two: "GREAT VALUE").
        var i = 0
        while (i < tokens.size - 1 && tokens[i].lowercase() in ReceiptLexicon.brandPrefixes) i++
        if (i > 0 && tokens[i].lowercase() == "value" && tokens[i - 1].lowercase() == "great") i = 0   // bare "GREAT VALUE"
        tokens = tokens.drop(i)
        // Non-food words anywhere => skip (except "tea bags").
        var lowerTokens = tokens.map { it.lowercase() }
        // "BAG" alone ("BAG REFUND", "PLASTIC BAG") is junk; as part of a produce line ("ONION 3LB BAG") it's packaging.
        val bagOnly = lowerTokens.filter { it != "bag" && it != "bags" }
        if (lowerTokens.size != bagOnly.size && (bagOnly.size >= 2 || size.isNotEmpty())) tokens = tokens.filter { it.lowercase() != "bag" && it.lowercase() != "bags" }
        lowerTokens = tokens.map { it.lowercase() }
        if (lowerTokens.any { it in ReceiptLexicon.nonFoodWords } && !(lowerTokens.contains("tea") || lowerTokens.contains("bagels"))) return null

        val expanded = ArrayList<String>()
        for (t in lowerTokens) {
            if (t.all { it.isDigit() } && t.length >= 3) continue
            val rep = ReceiptLexicon.abbreviations[t] ?: t
            if (rep.isNotEmpty()) expanded.addAll(rep.split(' '))
        }
        // De-duplicate adjacent repeats ("pepper pepper") and clean.
        val name = expanded.filterIndexed { idx, w -> idx == 0 || w != expanded[idx - 1] }.joinToString(" ").trim()
        if (name.count { it.isLetter() } < 3) return null
        if (name.split(' ').all { it.length <= 2 }) return null
        return Cand(name, original, qty, unit, size, hadPrice, flags, upcAny.find(original)?.value.orEmpty())
    }

    private fun isJunk(up: String): Boolean {
        if (up.all { !it.isLetter() }) return true                 // barcodes, pure numbers, separators
        if (up.count { it.isLetter() } < 3) return true
        if (ReceiptLexicon.date.containsMatchIn(up)) return true
        if (ReceiptLexicon.phone.containsMatchIn(up)) return true
        if (ReceiptLexicon.addressLike.matches(up) || ReceiptLexicon.cityStateZip.matches(up)) return true
        if (up.contains("TOTAL") && (up.contains("GREEK") || up.contains("YOG") || up.contains("YGRT"))) return false
        if (ReceiptLexicon.junkPatterns.any { it.containsMatchIn(up) }) return true
        if (Regex("^[*=_\\-#.\\s]+$").matches(up)) return true
        return false
    }

    private fun trimNum(n: String) = n.toDoubleOrNull()?.let { if (it == Math.floor(it)) it.toLong().toString() else it.toString() } ?: n

    private fun finish(c: Cand, vocab: List<String>): ReceiptItem? {
        var name = c.name
        var conf = 0.45f
        if (c.hadPrice) conf += 0.15f
        val words = name.split(' ')
        val known = words.count { stem(it) in knownStems || it in ReceiptLexicon.foodWords }
        conf += 0.3f * (known.toFloat() / words.size)
        if (words.any { w -> w.length >= 4 && w.none { it in "aeiouy" } }) conf -= 0.25f   // garbled consonant soup
        if (name.length < 4) conf -= 0.2f
        if (words.size > 5) conf -= 0.15f
        if (words.any { w -> w.any { it.isDigit() } && !w.endsWith("%") }) conf -= 0.1f

        if (vocab.isNotEmpty()) {
            val snap = snapToVocabulary(name, vocab)
            if (snap != null) { name = snap.first; conf = max(conf, 0.6f) + 0.3f * snap.second.toFloat() }
        }
        if (!c.hadPrice && known == 0 && name == c.name) return null   // slogans etc: no price, nothing food-like
        val qty = c.qty ?: if (c.unit == null) 1.0 else null
        return ReceiptItem(
            name = name,
            quantity = qty,
            unit = c.unit,
            size = c.size,
            location = ReceiptLexicon.guessLocation(name),
            confidence = conf.coerceIn(0.05f, 0.99f),
            raw = c.raw,
            flags = c.flags,
            food = foodSignal(c.flags),
            upc = c.upc,
        )
    }

    private val knownStems: Set<String> by lazy { ReceiptLexicon.foodWords.map { stem(it) }.toSet() }

    /** Crude singularisation used for comparisons only. */
    internal fun stem(w: String): String {
        val x = w.lowercase()
        return when {
            x.length > 4 && x.endsWith("ies") -> x.dropLast(3) + "y"
            x.length > 4 && x.endsWith("oes") -> x.dropLast(2)
            x.length > 4 && x.endsWith("es") && (x.endsWith("ches") || x.endsWith("shes") || x.endsWith("sses")) -> x.dropLast(2)
            x.length > 3 && x.endsWith("s") && !x.endsWith("ss") -> x.dropLast(1)
            else -> x
        }
    }

    /**
     * Snap [name] to the closest [vocab] entry when similarity >= [threshold]. Returns (entry, similarity).
     * Similarity = max(whole-string edit-distance ratio on stemmed text, fuzzy token overlap).
     */
    internal fun snapToVocabulary(name: String, vocab: List<String>, threshold: Double = 0.84): Pair<String, Double>? {
        val n = name.split(' ').map { stem(it) }
        val nJoined = n.joinToString(" ")
        var best: Pair<String, Double>? = null
        for (v in vocab) {
            val vt = v.split(' ', ',').filter { it.isNotBlank() }.map { stem(it) }
            val vJoined = vt.joinToString(" ")
            val whole = 1.0 - levenshtein(nJoined, vJoined).toDouble() / max(nJoined.length, vJoined.length).coerceAtLeast(1)
            val tok = tokenSimilarity(n, vt)
            val s = max(whole, tok)
            if (best == null || s > best.second) best = v to s
        }
        return best?.takeIf { it.second >= threshold }
    }

    private fun tokenSimilarity(a: List<String>, b: List<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        // Each token of the shorter list must fuzzy-match a distinct token of the longer; penalise size gap.
        val (small, large) = if (a.size <= b.size) a to b else b to a
        val used = BooleanArray(large.size)
        var sum = 0.0
        for (t in small) {
            var bi = -1; var bs = 0.0
            for ((j, u) in large.withIndex()) {
                if (used[j]) continue
                val sim = 1.0 - levenshtein(t, u).toDouble() / max(t.length, u.length)
                if (sim > bs) { bs = sim; bi = j }
            }
            if (bi >= 0 && bs >= 0.75) { used[bi] = true; sum += bs }
        }
        return sum / large.size
    }

    internal fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = min(min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }

}
