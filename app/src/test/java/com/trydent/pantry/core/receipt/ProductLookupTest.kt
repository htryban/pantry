package com.trydent.pantry.core.receipt

import com.trydent.pantry.BuildConfig
import com.trydent.pantry.core.food.MatchStatus
import com.trydent.pantry.core.food.PantryMatch
import com.trydent.pantry.model.PantryItem
import com.trydent.pantry.model.PantryLocation
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class ProductLookupTest {
    private fun server(vararg r: MockResponse, block: suspend (MockWebServer, ProductLookup) -> Unit) {
        val s = MockWebServer()
        r.forEach { s.enqueue(it) }
        s.start()
        try { runBlocking { block(s, ProductLookup(s.url("/").toString().trimEnd('/'))) } } finally { s.close() }
    }
    private fun ok(body: String) = MockResponse().setResponseCode(200).setBody(body)

    private val reply = """{"count":3,"products":[
        {"brands":"Coca-Cola","categories_tags":["en:beverages","en:sodas","en:colas"],"code":"0049000006346","generic_name_en":"","product_name":"Coca-Cola Classic","product_name_en":"x","quantity":"355 ml"},
        {"code":3017620422003,"product_name":null,"product_name_en":"","generic_name_en":"Hazelnut spread","brands":null,"quantity":12,"categories_tags":"oops"},
        {"code":"0000000000017","product_name":"  ","brands":"Nobody"},
        "junk",
        {"product_name":"No code"}
    ]}"""

    @Test fun requestShapeAndParsing() = server(ok(reply)) { s, l ->
        val found = l.find(listOf("0049000006346", "3017620422003", "0049000006346"))
        val req = s.takeRequest()
        assertEquals("PantryApp/${BuildConfig.VERSION_NAME} (Android)", req.getHeader("User-Agent"))
        assertEquals("/api/v2/search", req.requestUrl!!.encodedPath)
        assertEquals("0049000006346,3017620422003", req.requestUrl!!.queryParameter("code"))
        assertEquals("100", req.requestUrl!!.queryParameter("page_size"))
        assertTrue(req.requestUrl!!.queryParameter("fields")!!.contains("categories_tags"))
        assertEquals(setOf("0049000006346", "3017620422003"), found.keys)
        assertEquals("coca-cola classic soda", found["0049000006346"]!!.name)
        assertEquals("355 ml", found["0049000006346"]!!.size)
        assertEquals("hazelnut spread", found["3017620422003"]!!.name)
    }

    @Test fun chunksOfFifty() = server(ok("""{"products":[]}"""), ok("""{"products":[]}""")) { s, l ->
        assertTrue(l.find((1..60).map { "%013d".format(1000000L + it) }).isEmpty())
        assertEquals(2, s.requestCount)
        assertEquals(50, s.takeRequest().requestUrl!!.queryParameter("code")!!.split(',').size)
        assertEquals(10, s.takeRequest().requestUrl!!.queryParameter("code")!!.split(',').size)
    }

    @Test fun noRequestWhenEmpty() = server { s, l ->
        assertTrue(l.find(emptyList()).isEmpty())
        assertEquals(0, s.requestCount)
    }

    /** Search always answers [search]; single reads answer [read] (a function of the code). */
    private fun split(search: Int, read: (String) -> MockResponse) = object : okhttp3.mockwebserver.Dispatcher() {
        override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest) = request.requestUrl!!.let {
            if (it.encodedPath.endsWith("/search")) MockResponse().setResponseCode(search) else read(it.pathSegments.last())
        }
    }
    private fun codes(n: Int) = (1..n).map { "%013d".format(1000000L + it) }

    @Test fun busyAnswersAreTyped() {
        for (code in listOf(503, 429)) server { s, l ->
            s.dispatcher = split(code) { MockResponse().setResponseCode(code) }
            val e = try { l.find(codes(9)); null } catch (e: ProductLookupException) { e }
            assertEquals("Open Food Facts is busy right now.", e!!.message)
            assertEquals(5, s.requestCount)   // the search, one group of reads, then it gives up
        }
    }

    @Test fun busySearchFallsBackToSingleReads() = server { s, l ->
        s.dispatcher = split(503) { c ->
            if (c.endsWith("2")) MockResponse().setResponseCode(404).setBody("""{"code":"$c","status":0}""")
            else ok("""{"code":"$c","product":{"code":"$c","product_name":"Food $c"},"status":1}""")
        }
        assertEquals(setOf("0000001000001", "0000001000003"), l.find(codes(3)).keys)
        assertEquals(4, s.requestCount)
        // More codes than single reads allow: keeps what it got and says so.
        val e = try { l.find(codes(20)); null } catch (e: ProductLookupException) { e }
        assertEquals("Open Food Facts is busy right now.", e!!.message)
        assertEquals(10, e.partial.size)   // 12 read, 2 of them unknown
    }

    @Test fun unreachableAndBadBody() {
        server(MockResponse().setResponseCode(404)) { _, l ->
            assertEquals("Couldn't reach Open Food Facts.", try { l.find(listOf("1")); "" } catch (e: ProductLookupException) { e.message })
        }
        val dead = ProductLookup("http://127.0.0.1:1")
        assertEquals("Couldn't reach Open Food Facts.", try { runBlocking { dead.find(listOf("1")) }; "" } catch (e: ProductLookupException) { e.message })
        server(ok("not json")) { _, l -> assertTrue(try { l.find(listOf("1")); false } catch (e: ProductLookupException) { true }) }
    }

    // ---- single read (the camera scanner)
    private fun readError(l: ProductLookup, ean: String = "0049000006346") =
        try { runBlocking { l.read(ean) }; null } catch (e: ProductLookupException) { e.message }

    @Test fun readFindsOneProduct() = server(ok("""{"code":"49000006346","status":1,"product":{"code":"49000006346","product_name":"Coca-Cola Classic","brands":"Coca-Cola","quantity":"355 ml","categories_tags":["en:beverages","en:sodas"]}}""")) { s, l ->
        val p = l.read("0049000006346")!!
        val req = s.takeRequest()
        assertEquals("/api/v2/product/0049000006346", req.requestUrl!!.encodedPath)
        assertEquals("PantryApp/${BuildConfig.VERSION_NAME} (Android)", req.getHeader("User-Agent"))
        assertTrue(req.requestUrl!!.queryParameter("fields")!!.contains("categories_tags"))
        assertEquals("0049000006346", p.ean)        // an 8 to 12 digit code in the reply is padded to 13
        assertEquals("coca-cola classic soda", p.name)
        assertEquals("355 ml", p.size)
        assertEquals(1, s.requestCount)             // never the search endpoint
    }

    @Test fun readUnknownOrNamelessIsNull() {
        server(MockResponse().setResponseCode(404).setBody("""{"code":"1","status":0,"status_verbose":"product not found"}""")) { _, l -> assertNull(l.read("0000001000001")) }
        server(ok("""{"code":"0000001000001","product":{"code":"0000001000001","product_name":"  "}}""")) { _, l -> assertNull(l.read("0000001000001")) }
        server(ok("""{"status":0}""")) { _, l -> assertNull(l.read("0000001000001")) }
    }

    @Test fun readFailuresAreTyped() {
        for (code in listOf(429, 500, 503)) server(MockResponse().setResponseCode(code)) { _, l -> assertEquals("Open Food Facts is busy right now.", readError(l)) }
        server(MockResponse().setResponseCode(403)) { _, l -> assertEquals("Couldn't reach Open Food Facts.", readError(l)) }
        server(ok("not json")) { _, l -> assertTrue(readError(l)!!.contains("couldn't be read")) }
        assertEquals("Couldn't reach Open Food Facts.", readError(ProductLookup("http://127.0.0.1:1")))
    }

    // ---- naming
    private fun name(p: String?, brands: String = "", vararg cats: String, en: String? = null, generic: String? = null) =
        ProductNaming.name(p, en, generic, brands.split(',').map { it.trim() }.filter { it.isNotEmpty() }, cats.toList())

    @Test fun stripsSizesAndTrademarks() {
        assertEquals("tomato sauce", name("Tomato Sauce 15 oz (425 g) 12 pack"))
        assertEquals("sunchips harvest cheddar chips", name("SunChips® Harvest Cheddar™ 7 oz", "SunChips", "en:snacks", "en:chips"))
    }
    @Test fun preferenceOfFields() {
        assertEquals("milk", name("Milk", en = "Other"))
        assertEquals("flour", name("  ", en = "Flour", generic = "Wheat"))
        assertEquals("wheat flour", name(null, generic = "Wheat Flour"))
        assertEquals("", name(null))
    }
    @Test fun nounIsLastWord() {
        assertEquals("harvest cheddar chips", name("Harvest Cheddar", "", "en:chips"))
        assertEquals("kettle crisps", name("Kettle crisps", "", "en:crisps"))
        assertEquals("buttermilk complete pancake & waffle mix", name("Complete Pancake & Waffle Mix Buttermilk", "", "en:pancake-mixes"))
        assertEquals("cheerios cereal", name("Cheerios", "Cheerios, General Mills", "en:cereals-and-potatoes", "en:breakfast-cereals"))
        assertEquals("orville redenbacher butter popcorn", name("Butter Popcorn", "Orville Redenbacher", "en:popcorn"))
        assertEquals("chocolate chip cookies", name("Chocolate chip", "Great Value", "en:cookies"))
        assertEquals("rising crust pizza", name("Rising Crust Pizza", "", "en:frozen-foods", "en:pizzas"))
    }
    @Test fun broadParentTagsDoNotCount() {
        assertEquals("sponge cake", name("Sponge Cake", "", "en:biscuits-and-cakes"))
        assertEquals("cheese puffs", name("Cheese Puffs", "", "en:salty-snacks-and-chips"))
    }
    @Test fun storeBrandsAreNotPrefixed() {
        assertEquals("ranch chips", name("Ranch", "Great Value", "en:chips"))
        assertEquals("tortilla chips", name("Tortilla Chips", "Good & Gather", "en:tortilla-chips"))
    }
    @Test fun basicFoodsLoseTheBrand() {
        assertEquals("penne", name("Barilla Penne", "Barilla", "en:pasta"))
        assertEquals("whole milk", name("Great Value Whole Milk", "Great Value"))
        assertEquals("barilla", name("Barilla", "Barilla"))
    }
    @Test fun uncategorisedAndSnackTagged() {
        assertEquals("smartfood fiberpop", name("Fiberpop", "Smartfood"))
        assertEquals("poppi cherry limeade soda", name("Cherry Limeade Soda", "Poppi"))
        assertEquals("sun chips harvest cheddar snack", name("Harvest Cheddar", "Sun Chips", "en:snacks", "en:salty-snacks", "en:puffed-salty-snacks"))
        assertEquals("planters lightly salted peanuts", name("Peanuts, Lightly Salted", "Planters", "en:salty-snacks"))
        assertEquals("fig bars", name("Fig Bars", "Great Value", "en:biscuits-and-cakes", "en:biscuits"))
        assertEquals("pepsi diet caffeine free", name("Diet Caffeine Free", "Pepsi", "en:beverages"))
        assertEquals(PantryLocation.FREEZER, ProductNaming.location("red baron pepperoni pizza", listOf("en:meals", "en:pizzas")))
        assertEquals("4 x 12 fl oz", ProductNaming.size("4 x 12 fl oz")); assertEquals("", ProductNaming.size("1 unit"))
        assertEquals(MatchStatus.MISSING, PantryMatch.match("1 cup shredded cheddar", pantry("sun chips harvest cheddar snack")).status)
    }
    @Test fun vagueNamesTakeTheCategory() {
        assertEquals("the laughing cow original cream cheese", name("Original", "The Laughing Cow", "en:dairies", "en:cheeses", "en:cream-cheeses"))
        assertEquals("kraft singles american cheese", name("American", "Kraft Singles", "en:cheeses", "en:american-cheeses"))
        assertEquals("whole milk", name("Whole", "Great Value", "en:milks", "en:whole-milks"))
        assertEquals("sharp cheddar", name("Sharp Cheddar", "Cabot", "en:cheeses"))
        assertEquals("original", name("Original"))
    }
    @Test fun sizes() {
        assertEquals("18 oz", ProductNaming.size("18 oz (510 g)"))
        assertEquals("355 ml", ProductNaming.size("355 ml e"))
        assertEquals("500 g", ProductNaming.size("500g."))
        assertEquals("1 piece", ProductNaming.size("1 piece"))
        assertEquals("", ProductNaming.size(null)); assertEquals("", ProductNaming.size("24"))
    }
    @Test fun locations() {
        assertEquals(PantryLocation.FREEZER, ProductNaming.location("pizza", listOf("en:frozen-foods")))
        assertEquals(PantryLocation.FREEZER, ProductNaming.location("vanilla ice cream", listOf("en:ice-creams")))
        assertEquals(PantryLocation.SPICES, ProductNaming.location("paprika", listOf("en:spices")))
        assertEquals(PantryLocation.FRIDGE, ProductNaming.location("cheddar", listOf("en:dairies", "en:cheeses")))
        assertEquals(PantryLocation.FRIDGE, ProductNaming.location("eggs", listOf("en:eggs")))
        assertEquals(PantryLocation.PANTRY, ProductNaming.location("cheddar chips", listOf("en:dairies", "en:chips")))
        assertEquals(PantryLocation.PANTRY, ProductNaming.location("cheddar puffs", listOf("en:dairies", "en:cheeses", "en:salty-snacks")))
        assertEquals(PantryLocation.PANTRY, ProductNaming.location("cola", listOf("en:beverages")))
        assertEquals(PantryLocation.PANTRY, ProductNaming.location("penne", listOf("en:pastas")))
        assertEquals(PantryLocation.FRIDGE, ProductNaming.location("chicken breast", emptyList()))
    }

    // ---- recipe matching
    private fun pantry(name: String) = listOf(PantryItem(id = name, name = name))
    @Test fun chipsDoNotSatisfyCheddar() {
        val n = name("Harvest Cheddar", "SunChips", "en:snacks", "en:chips")
        assertEquals(MatchStatus.MISSING, PantryMatch.match("1 cup shredded cheddar", pantry(n)).status)
    }
    @Test fun pancakeMixDoesNotSatisfyButtermilk() {
        val n = name("Complete Pancake & Waffle Mix Buttermilk", "", "en:pancake-mixes")
        assertEquals(MatchStatus.MISSING, PantryMatch.match("1 cup buttermilk", pantry(n)).status)
    }
    @Test fun penneSatisfiesRecipe() {
        val n = name("Barilla Penne", "Barilla", "en:pasta")
        assertEquals(MatchStatus.HAVE, PantryMatch.match("8 oz penne", pantry(n)).status)
    }
}
