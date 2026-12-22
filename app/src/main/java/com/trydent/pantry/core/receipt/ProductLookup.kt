package com.trydent.pantry.core.receipt

import com.trydent.pantry.BuildConfig
import com.trydent.pantry.core.ai.aiJson
import com.trydent.pantry.core.ai.get
import com.trydent.pantry.model.PantryLocation
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.TimeUnit

/** A grocery product found by barcode. [name] reads like a pantry ingredient ("barilla penne" -> "penne"). */
data class Product(
    /** 13-digit EAN. */
    val ean: String,
    val name: String,
    val size: String,
    val location: PantryLocation,
    val categories: List<String> = emptyList(),
)

/** Typed lookup failure with a short message for the user; [partial] holds what earlier chunks found. */
class ProductLookupException(message: String, val partial: Map<String, Product> = emptyMap()) : Exception(message)

/** Looks barcodes up in Open Food Facts (https://world.openfoodfacts.org, ODbL), many per request. */
class ProductLookup(
    private val baseUrl: String = "https://world.openfoodfacts.org",
    private val http: OkHttpClient = defaultClient,
) {
    /**
     * Products by 13-digit code; unknown codes are absent. One search per 50 codes; when the search is busy
     * (it is now and then), up to [READS] codes are read one by one instead, which is a separate, sturdier limit.
     */
    suspend fun find(codes: Collection<String>): Map<String, Product> {
        val found = LinkedHashMap<String, Product>()
        var reads = READS
        for (chunk in codes.filter { it.isNotBlank() }.distinct().chunked(CHUNK)) {
            val url = "${baseUrl.trimEnd('/')}/api/v2/search?code=${chunk.joinToString(",")}&page_size=100&fields=$FIELDS"
            val answer = try { http.get(url, headers) } catch (e: IOException) {
                throw ProductLookupException("Couldn't reach Open Food Facts.", found)
            }
            if (busy(answer.code)) {
                val few = chunk.take(reads)
                reads -= few.size
                readEach(few, found)
                if (few.size < chunk.size) throw ProductLookupException("Open Food Facts is busy right now.", found)
                continue
            }
            if (answer.code !in 200..299) throw ProductLookupException("Couldn't reach Open Food Facts.", found)
            found.putAll(parse(answer.body) ?: throw ProductLookupException("Open Food Facts sent a reply that couldn't be read.", found))
        }
        return found
    }

    /**
     * One product by its 13-digit [ean] (the barcode scanner's lookup; never the search endpoint, which sometimes
     * refuses anonymous users). Null when the database doesn't know it or has no usable name for it.
     */
    suspend fun read(ean: String): Product? {
        val answer = try { http.get("${baseUrl.trimEnd('/')}/api/v2/product/$ean?fields=$FIELDS", headers) } catch (e: IOException) {
            throw ProductLookupException("Couldn't reach Open Food Facts.")
        }
        if (busy(answer.code)) throw ProductLookupException("Open Food Facts is busy right now.")
        if (answer.code == 404) return null
        if (answer.code !in 200..299) throw ProductLookupException("Couldn't reach Open Food Facts.")
        val found = parse(answer.body) ?: throw ProductLookupException("Open Food Facts sent a reply that couldn't be read.")
        return found.values.firstOrNull()
    }

    private val headers = mapOf("User-Agent" to "PantryApp/${BuildConfig.VERSION_NAME} (Android)")
    private fun busy(code: Int) = code == 429 || code >= 500

    /** Single-product reads, a few at a time, added to [found]. */
    private suspend fun readEach(codes: List<String>, found: MutableMap<String, Product>) {
        for (group in codes.chunked(4)) {
            val answers = try {
                coroutineScope { group.map { c -> async { http.get("${baseUrl.trimEnd('/')}/api/v2/product/$c?fields=$FIELDS", headers) } }.awaitAll() }
            } catch (e: IOException) { throw ProductLookupException("Couldn't reach Open Food Facts.", found) }
            for (a in answers) if (a.code in 200..299) parse(a.body)?.let { found.putAll(it) }   // 404 = not in the database
            if (answers.any { busy(it.code) }) throw ProductLookupException("Open Food Facts is busy right now.", found)
        }
    }

    companion object {
        const val CHUNK = 50
        /** Most single reads per lookup (the service allows 15 a minute). */
        const val READS = 12
        private const val FIELDS = "code,product_name,product_name_en,generic_name_en,brands,quantity,categories_tags"

        private val defaultClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
                .callTimeout(20, TimeUnit.SECONDS).build()
        }

        private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

        /** Parses a search or single-product reply by hand; null when it isn't JSON. */
        internal fun parse(body: String): Map<String, Product>? {
            val root = try { aiJson.parseToJsonElement(body) as? JsonObject } catch (e: IllegalArgumentException) { null } ?: return null
            val list = root["products"] as? JsonArray ?: listOfNotNull(root["product"])
            val out = LinkedHashMap<String, Product>()
            for (el in list) {
                val o = el as? JsonObject ?: continue
                val code = o["code"].text()?.trim()?.takeIf { it.length in 1..13 && it.all { c -> c in '0'..'9' } }?.padStart(13, '0') ?: continue
                val cats = (o["categories_tags"] as? JsonArray)?.mapNotNull { it.text()?.lowercase() }.orEmpty()
                val brands = o["brands"].text().orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
                val name = ProductNaming.name(o["product_name"].text(), o["product_name_en"].text(), o["generic_name_en"].text(), brands, cats)
                if (name.isBlank()) continue
                out.putIfAbsent(code, Product(code, name, ProductNaming.size(o["quantity"].text()), ProductNaming.location(name, cats), cats))
            }
            return out
        }
    }
}

/** Turns Open Food Facts fields into names, sizes and places that fit the pantry. Pure Kotlin. */
object ProductNaming {
    private class Noun(val noun: String, val forms: List<String>, val exact: Set<String>, val suffixes: List<String>)

    /** Most specific first. Parent tags like "en:biscuits-and-cakes" are too broad, so only exact tags or "-x" suffixes of simple tags match. */
    private val nouns = listOf(
        Noun("popcorn", listOf("popcorn"), setOf("en:popcorn"), listOf("-popcorn")),
        Noun("pizza", listOf("pizza", "pizzas"), setOf("en:pizzas"), listOf("-pizzas")),
        Noun("soup", listOf("soup", "soups"), setOf("en:soups"), listOf("-soups")),
        Noun("burritos", listOf("burrito", "burritos"), setOf("en:burritos"), listOf("-burritos")),
        Noun("ice cream", listOf("ice cream", "ice creams"), setOf("en:ice-creams", "en:ice-cream"), listOf("-ice-creams")),
        Noun("bars", listOf("bar", "bars"), setOf("en:cereal-bars", "en:snack-bars"), listOf("-cereal-bars", "-snack-bars", "-granola-bars", "-protein-bars", "-energy-bars")),
        Noun("soda", listOf("soda", "sodas"), setOf("en:sodas", "en:colas"), listOf("-sodas")),
        Noun("cereal", listOf("cereal", "cereals"), setOf("en:breakfast-cereals"), listOf("-breakfast-cereals")),
        Noun("crackers", listOf("cracker", "crackers"), setOf("en:crackers"), listOf("-crackers")),
        Noun("chips", listOf("chip", "chips", "crisp", "crisps"), setOf("en:chips", "en:crisps", "en:potato-crisps", "en:tortilla-chips"), listOf("-chips", "-crisps")),
        Noun("cookies", listOf("cookie", "cookies", "biscuit", "biscuits"), setOf("en:cookies", "en:biscuits"), listOf("-cookies", "-biscuits")),
        Noun("mix", listOf("mix", "mixes"), setOf("en:baking-mixes", "en:cake-mixes", "en:pancake-mixes", "en:pancake-and-waffle-mixes", "en:dessert-mixes"), listOf("-mixes")),
        Noun("candy", listOf("candy", "candies"), setOf("en:candies"), listOf("-candies")),
        Noun("meal", listOf("meal", "meals"), setOf("en:frozen-meals", "en:prepared-meals", "en:ready-meals", "en:meals"), listOf("-meals")),
        // Last resort: SunChips "Harvest Cheddar" is tagged as nothing better than a salty snack.
        Noun("snack", listOf("snack", "snacks", "chips", "crisps", "puffs", "popcorn", "pretzels", "crackers", "nuts", "peanuts", "almonds", "cashews", "pistachios", "jerky", "rinds"), setOf("en:salty-snacks"), emptyList()),
    )
    private val snackNouns = setOf("bars", "crackers", "chips", "cookies", "candy", "popcorn", "snack")
    /** Kept frozen unless a tag says otherwise. */
    private val freezerNouns = setOf("pizza", "burritos", "ice cream")
    /** Shelf-stable, even when other tags mention dairy. */
    private val shelfNouns = setOf("popcorn", "bars", "soda", "cereal", "crackers", "chips", "cookies", "mix", "candy", "snack")

    private val storeBrands = listOf(
        "great value", "walmart", "wal mart", "marketside", "equate", "members mark", "kirkland", "365", "good gather", "kroger",
        "simple truth", "signature select", "signature", "o organics", "up up", "trader joe", "aldi", "best choice", "heb", "publix",
        "safeway", "private selection", "sams choice", "store brand", "general mills", "kelloggs", "kellogg", "frito lay", "pepsico",
    )

    private val trademarks = Regex("[\u00AE\u2122\u00A9\u2120]")
    private val sizeToken = Regex(
        "\\(?(?<![\\w.])\\d+(?:[.,]\\d+)?\\s?(?:fl\\.?\\s?oz|oz|ounces?|lbs?|pounds?|kg|g|ml|l|gal|ct|count|pack|pk|pcs?)\\b\\.?\\)?",
        RegexOption.IGNORE_CASE,
    )

    private fun alnum(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), "")
    private fun words(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim().split(' ').filter { it.isNotEmpty() }

    private fun clean(s: String?): String =
        trademarks.replace(s.orEmpty(), "").let { sizeToken.replace(it, " ") }.lowercase()
            .replace("()", " ").replace(Regex("\\s+"), " ").trim(' ', '-', ',', '.', ';', ':', '/')

    private fun matches(n: Noun, tag: String) = tag in n.exact || (n.suffixes.any { tag.endsWith(it) } && "-and-" !in tag && "-or-" !in tag)

    private fun nounFor(categories: List<String>): Noun? = nouns.firstOrNull { n -> categories.any { matches(n, it) } }

    /** Ends [name] in the noun (any listed form): words after it move to the front, absent -> appended. */
    private fun withNoun(name: String, n: Noun): String {
        // "fig bars" tagged as cookies already say what they are; "chocolate chip" cookies don't, hence plurals only.
        if (n.noun in snackNouns && name.substringAfterLast(' ') in snackNouns) return name
        val form = n.forms.joinToString("|") { Regex.escape(it) }
        val last = Regex("(?<![\\p{L}\\d])($form)(?![\\p{L}\\d])").findAll(name).lastOrNull() ?: return "$name ${n.noun}".trim()
        val after = name.substring(last.range.last + 1).trim(' ', ',', '-')
        val upTo = name.substring(0, last.range.last + 1)
        return if (after.isEmpty()) name else "$after $upTo"
    }

    /** Leading words equal to a brand are dropped ("barilla penne" -> "penne"); never to empty. */
    private fun stripBrand(name: String, brands: List<String>): String {
        val w = name.split(' ').filter { it.isNotEmpty() }
        for (b in brands.map { words(it) }.filter { it.isNotEmpty() }.sortedByDescending { it.size }) {
            val lw = w.map { alnum(it) }
            if (w.size > b.size && lw.take(b.size) == b.map { alnum(it) }) return w.drop(b.size).joinToString(" ")
        }
        return name
    }

    /** Words that say nothing about what the product is when they are the whole name ("original", "2% low-fat classic"). */
    private val vague = setOf(
        "original", "classic", "regular", "plain", "natural", "american", "whipped", "light", "lite", "low", "fat", "free", "nonfat", "reduced",
        "supreme", "organic", "traditional", "premium", "mild", "medium", "hot", "sharp", "extra", "creamy", "crunchy", "smooth", "large", "small",
        "sliced", "slices", "shredded", "singles", "fresh", "whole", "unsalted", "salted", "sweetened", "unsweetened", "and", "the",
    )
    private fun isVague(name: String) = words(name).all { it in vague || it.any { c -> c.isDigit() } }

    /** "original" by The Laughing Cow, last tag "en:cream-cheeses" -> "the laughing cow original cream cheese". */
    private fun fromCategory(name: String, brands: List<String>, categories: List<String>): String {
        val tag = categories.lastOrNull { it.matches(Regex("en:[a-z]+(-[a-z]+)*")) && it != "en:undefined" } ?: return name
        val kind = tag.removePrefix("en:").split('-').toMutableList().also { it[it.lastIndex] = ReceiptParser.stem(it.last()) }
        val brand = brands.firstOrNull()?.let { clean(it) }.orEmpty().takeIf { b -> b.isNotEmpty() && storeBrands.none { alnum(it) in alnum(b) } }
        return listOfNotNull(brand, name.split(' ').filter { it !in kind }.joinToString(" "), kind.joinToString(" ")).filter { it.isNotBlank() }.joinToString(" ")
    }

    /** Pantry-style name for a product; "" when there is no usable name. */
    fun name(productName: String?, productNameEn: String?, genericNameEn: String?, brands: List<String>, categories: List<String>): String {
        val base = listOf(productName, productNameEn, genericNameEn).map { clean(it) }.firstOrNull { it.isNotEmpty() } ?: return ""
        val noun = nounFor(categories)
        if (noun == null && categories.isNotEmpty() && "en:beverages" !in categories) return stripBrand(base, brands).let { if (isVague(it)) fromCategory(it, brands, categories) else it }
        // Finished products and drinks keep the brand; so do uncategorised ones, where the name alone may say little ("fiberpop").
        val n = stripBrand(base, brands).let { if (noun != null) withNoun(it, noun) else it }
        val brand = brands.firstOrNull()?.let { clean(it) }.orEmpty()
        val key = alnum(brand)
        if (key.isEmpty() || alnum(n).contains(key) || storeBrands.any { alnum(it) in key }) return n
        return "$brand $n"
    }

    /** Quantity field tidied: imperial part preferred ("18 oz (510 g)" -> "18 oz"), no trailing "e" or ".". */
    fun size(quantity: String?): String {
        val q = quantity.orEmpty().lowercase().trim()
        if (q.none { it.isLetter() } || q.matches(Regex("1 ?units?"))) return ""
        Regex("(?:\\d+ ?x ?)?\\d+(?:[.,]\\d+)?\\s?(?:fl\\.?\\s?oz|oz|lbs?|gal|qt|pt)\\b").find(q)?.let { return it.value.replace(Regex("(\\d)(?=[a-z])"), "$1 ").replace(Regex("\\s+"), " ").trim() }
        return q.replace(Regex("\\s*\\be$"), "").trim().trimEnd('.').replace(Regex("(\\d)(?=[a-z])"), "$1 ").trim()
    }

    /** Where the product is kept, from its categories; falls back to the name-based guess. */
    fun location(name: String, categories: List<String>): PantryLocation {
        fun any(vararg parts: String) = categories.any { c -> parts.any { c.contains(it) } }
        if (any("frozen", "ice-cream")) return PantryLocation.FREEZER
        if (categories.any { it in setOf("en:spices", "en:dried-herbs", "en:seasonings", "en:herbs-and-spices") || it.endsWith("-spices") || it.endsWith("-seasonings") }) return PantryLocation.SPICES
        val noun = nounFor(categories)
        if (noun != null && noun.noun in shelfNouns) return PantryLocation.PANTRY
        if (noun != null && noun.noun in freezerNouns && categories.none { "refrigerated" in it || "fresh" in it }) return PantryLocation.FREEZER
        if (categories.any { it in setOf("en:dairies", "en:milks", "en:cheeses", "en:yogurts", "en:butters", "en:eggs", "en:fresh-meats") || "refrigerated" in it }) return PantryLocation.FRIDGE
        if (any("en:snacks", "en:beverages", "en:canned-foods", "en:dry-pastas", "en:pastas", "en:cereals")) return PantryLocation.PANTRY
        return ReceiptLexicon.guessLocation(name)
    }
}
