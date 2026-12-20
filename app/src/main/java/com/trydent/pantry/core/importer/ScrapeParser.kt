package com.trydent.pantry.core.importer

import com.trydent.pantry.model.Recipe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.util.UUID

internal class Parsed(val recipe: Recipe, val categoryNames: List<String>, val imageUrls: List<String>)

/** Fields found by one extraction strategy; strategies are merged field by field. */
internal data class Partial(
    val name: String = "",
    val description: String = "",
    val ingredients: List<String> = emptyList(),
    val directions: List<String> = emptyList(),
    val nutrition: String = "",
    val servings: String = "",
    val prepTime: String = "",
    val cookTime: String = "",
    val totalTime: String = "",
    val author: String = "",
    val images: List<String> = emptyList(),
    val categories: List<String> = emptyList(),
) {
    fun orElse(o: Partial) = Partial(
        name.ifBlank { o.name }, description.ifBlank { o.description },
        ingredients.ifEmpty { o.ingredients }, directions.ifEmpty { o.directions },
        nutrition.ifBlank { o.nutrition }, servings.ifBlank { o.servings },
        prepTime.ifBlank { o.prepTime }, cookTime.ifBlank { o.cookTime }, totalTime.ifBlank { o.totalTime },
        author.ifBlank { o.author }, images.ifEmpty { o.images }, categories.ifEmpty { o.categories },
    )
}

internal object ScrapeParser {
    private val json = Json { isLenient = true; ignoreUnknownKeys = true }

    fun parseDocument(html: String, url: String): Parsed {
        val doc = Jsoup.parse(html, url)
        val found = (fromJsonLd(doc, url) ?: Partial())
            .orElse(fromMicrodata(doc) ?: Partial())
            .orElse(fromWprm(doc))
            .orElse(fromTasty(doc))
            .orElse(fromMediavine(doc))
            .let { if (it.ingredients.isEmpty() || it.directions.isEmpty()) it.orElse(fromGeneric(doc)) else it }

        if (found.ingredients.isEmpty() && found.directions.isEmpty()) {
            throw ImportException("Couldn't find a recipe on that page. It may not contain one, or the site loads it in a way Pantry can't read.")
        }
        val meta = { sel: String -> doc.selectFirst(sel)?.attr("content")?.trim().orEmpty() }
        val name = found.name.ifBlank {
            cleanText(meta("meta[property=og:title]").ifBlank { doc.selectFirst("h1")?.text() ?: doc.title() })
        }
        val canonical = doc.selectFirst("link[rel=canonical]")?.attr("href")?.trim().orEmpty()
            .ifBlank { meta("meta[property=og:url]") }
            .let { if (it.isBlank()) url else resolveUrl(url, it) }
        val siteName = cleanText(meta("meta[property=og:site_name]")).ifBlank {
            hostOf(url).removePrefix("www.")
        }
        val images = (found.images.map { resolveUrl(url, it) } +
            listOf(meta("meta[property=og:image]"), meta("meta[name=twitter:image]")).filter { it.isNotBlank() }
                .map { resolveUrl(url, it) }).distinct()
        val now = System.currentTimeMillis()
        val recipe = Recipe(
            id = UUID.randomUUID().toString(),
            name = name,
            description = found.description,
            ingredients = found.ingredients,
            directions = found.directions,
            nutrition = found.nutrition,
            servings = found.servings,
            servingsCount = firstNumber(found.servings),
            prepTime = found.prepTime, cookTime = found.cookTime, totalTime = found.totalTime,
            sourceName = siteName.ifBlank { found.author },
            sourceUrl = canonical,
            imageUrl = images.firstOrNull().orEmpty(),
            createdAt = now, updatedAt = now,
        )
        return Parsed(recipe, found.categories, images)
    }

    // ---------------------------------------------------------------- helpers

    private val WS = Regex("[\\s\\u00a0\\u2007\\u2009\\u202f]+")
    private val ENTITY = Regex("&(?:amp|lt|gt|quot|apos|nbsp|#\\d+|#x[0-9a-fA-F]+);")
    private val GLYPHS = Regex("[\\u25a2\\u2610\\u25a1\\u25fb\\u2705\\u2713]")
    private val BULLET = Regex("^[\\u2022\\u00b7*\\-\\u2013]\\s+")
    private val STEP_PREFIX = Regex("^(?:step\\s*\\d+\\s*[:.)\\-\\u2013]?\\s*|\\d{1,2}\\s*[.)]\\s+)", RegexOption.IGNORE_CASE)

    fun cleanText(s: String?): String {
        if (s == null) return ""
        var t = s
        if (t.contains('<') || t.contains('&')) t = Jsoup.parseBodyFragment(t).text()
        if (t.contains('&') && ENTITY.containsMatchIn(t)) t = Jsoup.parseBodyFragment(t).text()
        return WS.replace(GLYPHS.replace(t, " "), " ").trim()
    }

    private fun cleanIngredient(s: String): String = BULLET.replace(cleanText(s), "").trim()
    private fun cleanStep(s: String): String = STEP_PREFIX.replace(BULLET.replace(cleanText(s), ""), "").trim()

    /** Split a possibly-HTML string into non-empty text lines (br, p, li are line breaks). */
    private fun lines(s: String?, clean: (String) -> String): List<String> {
        if (s.isNullOrBlank()) return emptyList()
        val t = s.replace(Regex("(?i)<br\\s*/?>|</p>|</li>|</div>"), "\n")
        return t.split('\n', '\r').map(clean).filter { it.isNotBlank() }
    }

    private fun header(name: String): String {
        val n = cleanText(name).trimEnd(':', ' ')
        return if (n.isBlank()) "" else "$n:"
    }

    private val NUM = Regex("\\d+(?:[.,]\\d+)?")
    fun firstNumber(s: String): Double? =
        NUM.find(s)?.value?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it > 0 }

    fun duration(s: String): String {
        val t = cleanText(s)
        val m = Regex("^P(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+(?:\\.\\d+)?)S)?)?$", RegexOption.IGNORE_CASE).find(t)
            ?: return t
        val (d, h, mi, sec) = m.destructured
        val parts = buildList {
            if (d.isNotEmpty() && d.toInt() > 0) add(if (d == "1") "1 day" else "$d days")
            if (h.isNotEmpty() && h.toInt() > 0) add("${h.toInt()} hr")
            if (mi.isNotEmpty() && mi.toInt() > 0) add("${mi.toInt()} min")
            if (sec.isNotEmpty() && isEmpty() && sec.toDouble() > 0) add("${sec.toDouble().toInt()} sec")
        }
        return if (parts.isEmpty()) "" else parts.joinToString(" ")
    }

    private fun hostOf(url: String) = try { URI(url).host.orEmpty() } catch (_: Exception) { "" }

    fun resolveUrl(base: String, rel: String): String {
        val r = rel.trim()
        if (r.startsWith("http://") || r.startsWith("https://")) return r
        return try {
            URI(base).resolve(r.replace(" ", "%20")).toString()
        } catch (_: Exception) { r }
    }

    // ---------------------------------------------------------------- JSON-LD

    private fun fromJsonLd(doc: Document, url: String): Partial? {
        val nodes = mutableListOf<JsonObject>()
        val byId = HashMap<String, JsonObject>()
        for (s in doc.select("script[type=application/ld+json]")) {
            val txt = s.data().ifBlank { s.html() }.trim().removePrefix("<!--").removeSuffix("-->").trim()
            val el = try { json.parseToJsonElement(txt) } catch (_: Exception) {
                try { json.parseToJsonElement(txt.replace(Regex("[\\u0000-\\u001f]"), " ")) } catch (_: Exception) { continue }
            }
            walk(el, nodes, byId)
        }
        val recipes = nodes.filter { isType(it, "Recipe") }
        if (recipes.isEmpty()) return null
        val best = recipes.maxByOrNull { count(it["recipeIngredient"] ?: it["ingredients"]) * 100 + count(it["recipeInstructions"]) } ?: return null
        return JsonLdReader(byId).read(best, url)
    }

    private fun count(e: JsonElement?): Int = when (e) {
        is JsonArray -> e.size
        null, JsonNull -> 0
        else -> 1
    }

    private fun walk(el: JsonElement, out: MutableList<JsonObject>, byId: MutableMap<String, JsonObject>) {
        when (el) {
            is JsonArray -> el.forEach { walk(it, out, byId) }
            is JsonObject -> {
                out += el
                (el["@id"] as? JsonPrimitive)?.content?.let { id ->
                    val old = byId[id]
                    if (old == null || old.size < el.size) byId[id] = el
                }
                el.values.forEach { walk(it, out, byId) }
            }
            else -> {}
        }
    }

    private fun types(o: JsonObject): List<String> = when (val t = o["@type"]) {
        is JsonPrimitive -> listOf(t.content)
        is JsonArray -> t.mapNotNull { (it as? JsonPrimitive)?.content }
        else -> emptyList()
    }.map { it.substringAfterLast('/').substringAfterLast(':') }

    private fun isType(o: JsonObject, t: String) = types(o).any { it.equals(t, true) }

    private class JsonLdReader(val byId: Map<String, JsonObject>) {
        fun resolve(o: JsonObject): JsonObject {
            val id = (o["@id"] as? JsonPrimitive)?.content
            return if (id != null && o.size == 1) byId[id] ?: o else o
        }

        fun str(e: JsonElement?): String? = when (e) {
            is JsonPrimitive -> if (e is JsonNull) null else e.content
            else -> null
        }

        fun read(r: JsonObject, url: String): Partial {
            val ingredients = buildList {
                val e = r["recipeIngredient"] ?: r["ingredients"]
                flat(e).forEach { s -> lines(s, ::cleanIngredient).let { addAll(it) } }
            }
            val directions = mutableListOf<String>()
            steps(r["recipeInstructions"], directions)
            return Partial(
                name = cleanText(str(r["name"])),
                description = cleanText(str(r["description"])),
                ingredients = ingredients,
                directions = directions,
                nutrition = nutrition(r["nutrition"]),
                servings = yieldText(r["recipeYield"]),
                prepTime = duration(str(r["prepTime"]).orEmpty()),
                cookTime = duration(str(r["cookTime"]).orEmpty()),
                totalTime = duration(str(r["totalTime"]).orEmpty()),
                author = author(r["author"]),
                images = images(r["image"]),
                categories = (names(r["recipeCategory"]) + names(r["recipeCuisine"])).distinctBy { it.lowercase() },
            )
        }

        fun flat(e: JsonElement?): List<String> = when (e) {
            null, JsonNull -> emptyList()
            is JsonPrimitive -> listOf(e.content)
            is JsonArray -> e.flatMap { flat(it) }
            is JsonObject -> listOfNotNull(str(resolve(e)["text"]) ?: str(resolve(e)["name"]))
        }

        fun names(e: JsonElement?): List<String> = flat(e).flatMap { it.split(',') }
            .map { cleanText(it) }.filter { it.isNotBlank() }

        fun author(e: JsonElement?): String = when (e) {
            is JsonPrimitive -> cleanText(e.content)
            is JsonArray -> e.map { author(it) }.filter { it.isNotBlank() }.joinToString(", ")
            is JsonObject -> cleanText(str(resolve(e)["name"]))
            else -> ""
        }

        fun yieldText(e: JsonElement?): String {
            val all = flat(e).map { cleanText(it) }.filter { it.isNotBlank() }
            val pick = all.firstOrNull { it.any(Char::isLetter) } ?: all.firstOrNull() ?: return ""
            return if (pick.all { it.isDigit() || it == '.' || it == '-' || it == ' ' }) "$pick servings" else pick
        }

        fun steps(e: JsonElement?, out: MutableList<String>) {
            when (e) {
                null, JsonNull -> {}
                is JsonPrimitive -> out += lines(e.content, ::cleanStep)
                is JsonArray -> e.forEach { steps(it, out) }
                is JsonObject -> {
                    val o = resolve(e)
                    val items = o["itemListElement"]
                    if (items != null) {
                        if (types(o).any { it.equals("HowToSection", true) }) {
                            header(str(o["name"]).orEmpty()).takeIf { it.isNotEmpty() }?.let { out += it }
                        }
                        steps(items, out)
                    } else {
                        val t = str(o["text"])?.takeIf { it.isNotBlank() } ?: str(o["name"]) ?: str(o["description"])
                        out += lines(t, ::cleanStep)
                    }
                }
            }
        }

        private val LABELS = listOf(
            "calories" to "Calories", "carbohydrateContent" to "Carbohydrates", "proteinContent" to "Protein",
            "fatContent" to "Fat", "saturatedFatContent" to "Saturated fat", "transFatContent" to "Trans fat",
            "unsaturatedFatContent" to "Unsaturated fat", "cholesterolContent" to "Cholesterol",
            "sodiumContent" to "Sodium", "fiberContent" to "Fiber", "sugarContent" to "Sugar",
        )

        fun nutrition(e: JsonElement?): String {
            val o = (e as? JsonObject)?.let { resolve(it) }
            if (o == null) return if (e is JsonPrimitive) cleanText(e.content) else ""
            val out = mutableListOf<String>()
            str(o["servingSize"])?.takeIf { it.isNotBlank() }?.let { out += "Serving size: ${cleanText(it)}" }
            for ((k, label) in LABELS) {
                val v = cleanText(str(o[k]))
                if (v.isBlank()) continue
                val shown = if (k == "calories" && v.all { it.isDigit() || it == '.' }) "$v kcal" else v
                out += "$label: $shown"
            }
            return out.joinToString("\n")
        }

        /** Image URLs best-first. */
        fun images(e: JsonElement?): List<String> {
            val found = mutableListOf<Pair<String, Long>>()
            fun add(x: JsonElement?) {
                when (x) {
                    is JsonPrimitive -> if (x.content.isNotBlank()) found += x.content.trim() to scoreFromUrl(x.content)
                    is JsonArray -> x.forEach { add(it) }
                    is JsonObject -> {
                        val o = resolve(x)
                        val u = str(o["url"]) ?: str(o["contentUrl"]) ?: str(o["@id"])?.takeIf { it.startsWith("http") }
                        if (!u.isNullOrBlank()) {
                            val w = str(o["width"])?.let { firstNumber(it) }
                            val h = str(o["height"])?.let { firstNumber(it) }
                            found += u.trim() to (if (w != null && h != null) (w * h).toLong() else scoreFromUrl(u))
                        }
                    }
                    else -> {}
                }
            }
            add(e)
            return found.sortedByDescending { it.second }.map { it.first }.distinct()
        }

        private val SIZE = Regex("-(\\d{2,4})x(\\d{2,4})\\.[a-zA-Z]+(?:\\?.*)?$")
        fun scoreFromUrl(u: String): Long {
            val m = SIZE.find(u) ?: return 1L shl 40
            return m.groupValues[1].toLong() * m.groupValues[2].toLong()
        }
    }

    // ---------------------------------------------------------------- microdata

    private fun fromMicrodata(doc: Document): Partial? {
        val root = doc.selectFirst("[itemtype*=schema.org/Recipe]") ?: return null
        fun owned(e: Element) = e.parents().firstOrNull { it.hasAttr("itemscope") } === root
        fun props(n: String) = root.select("[itemprop=$n]").filter(::owned)
        fun value(e: Element): String = when {
            e.hasAttr("content") -> e.attr("content")
            e.hasAttr("datetime") -> e.attr("datetime")
            e.tagName() == "img" -> e.attr("abs:src").ifBlank { e.attr("src") }
            e.tagName() in setOf("a", "link") -> e.attr("abs:href").ifBlank { e.attr("href") }
            else -> e.text()
        }
        fun first(n: String) = props(n).firstOrNull()?.let { cleanText(value(it)) }.orEmpty()
        val ingredients = (props("recipeIngredient") + props("ingredients")).flatMap { lines(it.html().takeIf { h -> h.contains('<') } ?: it.text(), ::cleanIngredient) }
        val directions = props("recipeInstructions").flatMap { el ->
            val items = el.select("[itemprop=itemListElement], [itemprop=step], li").ifEmpty { el.select("p") }
            if (items.isNotEmpty()) items.flatMap { lines(it.html(), ::cleanStep) } else lines(el.html(), ::cleanStep)
        }.ifEmpty { props("step").flatMap { lines(it.html(), ::cleanStep) } }
        val yieldV = first("recipeYield")
        return Partial(
            name = first("name"), description = first("description"),
            ingredients = ingredients, directions = directions,
            servings = if (yieldV.isNotEmpty() && yieldV.all { it.isDigit() }) "$yieldV servings" else yieldV,
            prepTime = duration(first("prepTime")), cookTime = duration(first("cookTime")),
            totalTime = duration(first("totalTime")),
            images = props("image").map { value(it) }.filter { it.isNotBlank() },
            categories = (first("recipeCategory") + "," + first("recipeCuisine")).split(',').map { it.trim() }.filter { it.isNotEmpty() },
        )
    }

    // ---------------------------------------------------------------- plugin fallbacks

    private val GENERIC_TITLES = Regex("^(ingredients?|instructions?|directions?|method|steps?)$", RegexOption.IGNORE_CASE)

    /** Walks [root] in document order; [header] matches become "Name:" lines, [item] matches become lines. */
    private fun collect(root: Element, item: String, headerSel: String?, clean: (String) -> String): List<String> {
        val sel = if (headerSel == null) item else "$headerSel, $item"
        val out = mutableListOf<String>()
        for (e in root.select(sel)) {
            if (headerSel != null && e.`is`(headerSel) && !e.`is`(item)) {
                val t = cleanText(e.text())
                if (t.isNotBlank() && !GENERIC_TITLES.matches(t.trimEnd(':', ' '))) out += header(t)
            } else {
                // skip items nested inside another matched item
                if (e.parents().any { it !== root && it.`is`(item) }) continue
                out += lines(e.text(), clean)
            }
        }
        return out
    }

    private fun groups(root: Element, groupSel: String, nameSel: String, itemSel: String, clean: (String) -> String): List<String> {
        val gs = root.select(groupSel)
        if (gs.isEmpty()) return root.select(itemSel).flatMap { lines(it.text(), clean) }
        return gs.flatMap { g ->
            val n = g.selectFirst(nameSel)?.text().orEmpty()
            listOfNotNull(header(n).takeIf { it.isNotEmpty() }) + g.select(itemSel).flatMap { lines(it.text(), clean) }
        }
    }

    private fun fromWprm(doc: Document): Partial {
        val root = doc.selectFirst(".wprm-recipe-container") ?: doc
        if (root.selectFirst(".wprm-recipe-ingredient, .wprm-recipe-instruction-text") == null) return Partial()
        fun text(sel: String) = root.selectFirst(sel)?.let { cleanText(it.text()) }.orEmpty()
        val ing = groups(root, ".wprm-recipe-ingredient-group", ".wprm-recipe-group-name", ".wprm-recipe-ingredient", ::cleanIngredient)
        val ins = groups(root, ".wprm-recipe-instruction-group", ".wprm-recipe-group-name", ".wprm-recipe-instruction-text", ::cleanStep)
        return Partial(
            name = text(".wprm-recipe-name"), ingredients = ing, directions = ins,
            servings = text(".wprm-recipe-servings-container").ifBlank { text(".wprm-recipe-servings") },
        )
    }

    private fun fromTasty(doc: Document): Partial {
        val ing = doc.selectFirst(".tasty-recipes-ingredients") ?: return Partial()
        val ins = doc.selectFirst(".tasty-recipes-instructions")
        return Partial(
            name = doc.selectFirst(".tasty-recipes-title")?.let { cleanText(it.text()) }.orEmpty(),
            ingredients = collect(ing, "li", "h2, h3, h4, h5", ::cleanIngredient),
            directions = ins?.let { collect(it, "li", "h2, h3, h4, h5", ::cleanStep) }.orEmpty(),
            servings = doc.selectFirst(".tasty-recipes-yield")?.let { cleanText(it.text()) }.orEmpty(),
        )
    }

    private fun fromMediavine(doc: Document): Partial {
        val ing = doc.selectFirst(".mv-create-ingredients") ?: return Partial()
        val ins = doc.selectFirst(".mv-create-instructions")
        return Partial(
            name = doc.selectFirst(".mv-create-title")?.let { cleanText(it.text()) }.orEmpty(),
            ingredients = collect(ing, "li", "h2, h3, h4, h5", ::cleanIngredient),
            directions = ins?.let { collect(it, "li", "h2, h3, h4, h5", ::cleanStep) }.orEmpty(),
            servings = doc.selectFirst(".mv-create-time-yield .mv-create-time-format, .mv-create-yield")?.let { cleanText(it.text()) }.orEmpty(),
        )
    }

    // ---------------------------------------------------------------- generic heuristic

    private val ING_HEAD = Regex("ingredients", RegexOption.IGNORE_CASE)
    private val DIR_HEAD = Regex("(directions|instructions|method|preparation)", RegexOption.IGNORE_CASE)

    private fun rank(e: Element): Int = e.tagName().let { if (it.length == 2 && it[0] == 'h' && it[1].isDigit()) it[1] - '0' else 7 }
    private fun isHeading(e: Element) = rank(e) < 7

    private fun fromGeneric(doc: Document): Partial {
        val heads = doc.select("h1, h2, h3, h4, h5, h6, strong, b").mapNotNull { h ->
            val t = cleanText(h.text())
            if (t.isEmpty() || t.length > 40) return@mapNotNull null
            val el = if (rank(h) == 7 && h.parent()?.let { cleanText(it.text()) == t && it.tagName() in setOf("p", "div", "span") } == true) h.parent()!! else h
            el to t
        }
        val ing = heads.filter { (_, t) -> ING_HEAD.containsMatchIn(t) && !DIR_HEAD.containsMatchIn(t) }
            .map { (h, _) -> scan(h, ingredient = true) }.firstOrNull { it.isNotEmpty() }.orEmpty()
        val dirs = heads.filter { (_, t) -> DIR_HEAD.containsMatchIn(t) && !ING_HEAD.containsMatchIn(t) }
            .map { (h, _) -> scan(h, ingredient = false) }.firstOrNull { it.isNotEmpty() }.orEmpty()
        return Partial(ingredients = ing, directions = dirs)
    }

    private fun scan(head: Element, ingredient: Boolean): List<String> {
        val clean: (String) -> String = if (ingredient) ::cleanIngredient else ::cleanStep
        var cur = head
        var sibs = cur.nextElementSiblings()
        repeat(3) { if (sibs.isEmpty() && cur.parent() != null && cur.parent()!!.tagName() != "body") { cur = cur.parent()!!; sibs = cur.nextElementSiblings() } }
        val startRank = rank(head)
        val items = mutableListOf<String>()
        val paras = mutableListOf<String>()
        var gotList = false
        for (s in sibs) {
            if (isHeading(s)) {
                val t = cleanText(s.text())
                if (rank(s) <= startRank && !(startRank == 7)) break
                if (startRank == 7 && rank(s) < 7) break
                if (ING_HEAD.containsMatchIn(t) != ingredient && (ING_HEAD.containsMatchIn(t) || DIR_HEAD.containsMatchIn(t))) break
                if (t.isNotBlank()) items += header(t)
                continue
            }
            val lists = if (s.tagName() == "ul" || s.tagName() == "ol") listOf(s) else s.select("ul, ol").filter { l -> l.parents().none { it.tagName() == "ul" || it.tagName() == "ol" } }
            if (lists.isNotEmpty()) {
                for (l in lists) for (li in l.children().filter { it.tagName() == "li" }) items += lines(li.text(), clean)
                gotList = true
                continue
            }
            if (s.tagName() == "p") {
                val t = cleanText(s.text())
                if (t.isNotBlank()) {
                    if (ingredient && t.length < 40 && t.endsWith(":")) items += header(t) else paras += lines(s.html(), clean)
                }
                if (ingredient && gotList) break
                continue
            }
            if (gotList || (ingredient && items.any { !it.endsWith(":") })) break
        }
        val hasReal = items.any { !it.endsWith(":") }
        return if (hasReal) items else if (!ingredient) paras else emptyList()
    }
}
