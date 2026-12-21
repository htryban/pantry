package com.trydent.pantry.core.ai

import com.trydent.pantry.model.PantryItem
import com.trydent.pantry.model.PantryLocation
import com.trydent.pantry.model.PantryStatus
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.mockwebserver.MockResponse as MR
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

private fun MockResponse(code: Int, body: String) = MR().setResponseCode(code).setBody(body)

class AiEngineTest {
    private val schema = SchemaUtil.obj("ok" to SchemaUtil.str(), "n" to SchemaUtil.arr(SchemaUtil.num()))
    private fun req(images: List<ByteArray> = emptyList()) =
        AiRequest("SYS", "hello", images, "thing", schema, 123)

    // ---- JsonExtract
    @Test fun extractPlain() = assertEquals("{\"a\":1}", JsonExtract.firstJson("{\"a\":1}"))
    @Test fun extractFence() = assertEquals("{\"a\":[1,2]}", JsonExtract.firstJson("Sure!\n```json\n{\"a\":[1,2]}\n```\nbye"))
    @Test fun extractThink() = assertEquals("{\"a\":\"}\"}", JsonExtract.firstJson("<think>I should output {bad} json</think>\n{\"a\":\"}\"}"))
    @Test fun extractUnclosedThink() = assertNull(JsonExtract.firstJson("<think>still thinking {\"a\":1}"))
    @Test fun extractProseBrace() = assertEquals("{\"a\":1}", JsonExtract.firstJson("use { carefully } then {\"a\":1} ok"))
    @Test fun extractNone() = assertNull(JsonExtract.firstJson("no json here"))
    @Test fun extractEscapes() = assertEquals("{\"a\":\"q\\\"}\"}", JsonExtract.firstJson("x {\"a\":\"q\\\"}\"} y"))

    // ---- Gemini schema conversion
    @Test fun geminiSchema() {
        val src = buildJsonObject {
            put("type", "object"); put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("a") { put("type", buildJsonArray { add("string"); add("null") }) }
                putJsonObject("b") { put("type", "array"); putJsonObject("items") { put("type", "number") } }
                putJsonObject("c") { put("type", "string"); putJsonArray("enum") { add("X"); add("Y") } }
            }
            putJsonArray("required") { add("a") }
        }
        val g = SchemaUtil.toGemini(src).jsonObject
        assertNull(g["additionalProperties"])
        assertEquals("OBJECT", g["type"]!!.jsonPrimitive.content)
        val props = g["properties"]!!.jsonObject
        assertEquals("STRING", props["a"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals(true, props["a"]!!.jsonObject["nullable"]!!.jsonPrimitive.boolean)
        assertEquals("NUMBER", props["b"]!!.jsonObject["items"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals(2, props["c"]!!.jsonObject["enum"]!!.jsonArray.size)
        // the real schemas convert without leaving additionalProperties anywhere
        assertFalse(SchemaUtil.toGemini(PantryChef.suggestionSchema).toString().contains("additionalProperties"))
    }

    // ---- Request bodies
    @Test fun openAiBody() {
        val b = OpenAiCompatClient.buildBody(req(listOf(byteArrayOf(1, 2, 3))), "gpt-x", custom = false, mode = ResponseFormatMode.SCHEMA)
        assertEquals("gpt-x", b["model"]!!.jsonPrimitive.content)
        assertEquals(123, b["max_completion_tokens"]!!.jsonPrimitive.int)
        val rf = b["response_format"]!!.jsonObject
        assertEquals("json_schema", rf["type"]!!.jsonPrimitive.content)
        assertEquals(true, rf["json_schema"]!!.jsonObject["strict"]!!.jsonPrimitive.boolean)
        val user = b["messages"]!!.jsonArray[1].jsonObject["content"]!!.jsonArray
        assertTrue(user[0].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content.startsWith("data:image/jpeg;base64,"))
        assertEquals("hello", user[1].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("SYS", b["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonPrimitive.content)
    }

    @Test fun customBodyModes() {
        val s = OpenAiCompatClient.buildBody(req(), "m", custom = true, mode = ResponseFormatMode.SCHEMA)
        assertEquals(false, s["response_format"]!!.jsonObject["json_schema"]!!.jsonObject["strict"]!!.jsonPrimitive.boolean)
        assertEquals(123, s["max_tokens"]!!.jsonPrimitive.int)
        assertTrue(s["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonPrimitive.content.contains("JSON"))
        val o = OpenAiCompatClient.buildBody(req(), "m", true, ResponseFormatMode.JSON_OBJECT)
        assertEquals("json_object", o["response_format"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertNull(OpenAiCompatClient.buildBody(req(), "m", true, ResponseFormatMode.NONE)["response_format"])
    }

    @Test fun geminiBody() {
        val b = GeminiClient.buildBody(req(listOf(byteArrayOf(9))))
        val gc = b["generationConfig"]!!.jsonObject
        assertEquals("application/json", gc["responseMimeType"]!!.jsonPrimitive.content)
        assertEquals("OBJECT", gc["responseSchema"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        val parts = b["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray
        assertEquals("image/jpeg", parts[0].jsonObject["inlineData"]!!.jsonObject["mimeType"]!!.jsonPrimitive.content)
        assertEquals("hello", parts[1].jsonObject["text"]!!.jsonPrimitive.content)
    }

    @Test fun claudeSchemaConversion() {
        val s = ClaudeClient.schemaOf(schema)
        assertTrue(s._additionalProperties().containsKey("properties"))
        assertTrue(s._additionalProperties().containsKey("required"))
    }

    // ---- Response parsing
    @Test fun openAiParse() {
        val ok = """{"choices":[{"message":{"content":"{\"ok\":\"y\"}"},"finish_reason":"stop"}]}"""
        assertEquals(AiResult.Success("{\"ok\":\"y\"}"), OpenAiCompatClient.parseResponse(ok))
        val ref = """{"choices":[{"message":{"content":null,"refusal":"No."},"finish_reason":"stop"}]}"""
        assertTrue(OpenAiCompatClient.parseResponse(ref) is AiResult.Refused)
        val cut = """{"choices":[{"message":{"content":"{\"ok\":"},"finish_reason":"length"}]}"""
        assertTrue(OpenAiCompatClient.parseResponse(cut) is AiResult.BadResponse)
        val think = """{"choices":[{"message":{"content":"<think>hm</think>```json\n{\"ok\":\"y\"}\n```"},"finish_reason":"stop"}]}"""
        assertEquals(AiResult.Success("{\"ok\":\"y\"}"), OpenAiCompatClient.parseResponse(think))
        assertTrue(OpenAiCompatClient.parseResponse("not json") is AiResult.BadResponse)
    }

    @Test fun geminiParse() {
        val ok = """{"candidates":[{"content":{"parts":[{"text":"hmm","thought":true},{"text":"{\"ok\":\"y\"}"}]},"finishReason":"STOP"}]}"""
        assertEquals(AiResult.Success("{\"ok\":\"y\"}"), GeminiClient.parseResponse(ok))
        assertTrue(GeminiClient.parseResponse("""{"promptFeedback":{"blockReason":"SAFETY"}}""") is AiResult.Refused)
        assertTrue(GeminiClient.parseResponse("""{"candidates":[{"finishReason":"SAFETY"}]}""") is AiResult.Refused)
        assertTrue(GeminiClient.parseResponse("""{"candidates":[{"content":{"parts":[{"text":"{\"ok\":"}]},"finishReason":"MAX_TOKENS"}]}""") is AiResult.BadResponse)
        val models = GeminiClient.parseModels("""{"models":[{"name":"models/gemini-2.5-flash","displayName":"G Flash","supportedGenerationMethods":["generateContent"]},{"name":"models/embedding-001","supportedGenerationMethods":["embedContent"]}]}""")
        assertEquals(listOf("gemini-2.5-flash"), models.map { it.id })
    }

    // ---- HTTP (MockWebServer; never a real API)
    private fun server(vararg responses: MR, block: suspend (MockWebServer, String) -> Unit) {
        val s = MockWebServer()
        responses.forEach { s.enqueue(it) }
        s.start()
        try { runBlocking { block(s, s.url("/").toString().trimEnd('/')) } } finally { s.close() }
    }

    @Test fun openAiHttpAndAuth() = server(MockResponse(200, """{"choices":[{"message":{"content":"{\"ok\":\"y\"}"}}]}""")) { s, url ->
        val r = OpenAiCompatClient(url, "sk-test", "gpt-x", custom = false).complete(req())
        assertEquals(AiResult.Success("{\"ok\":\"y\"}"), r)
        val rec = s.takeRequest()
        assertEquals("Bearer sk-test", rec.getHeader("Authorization"))
        assertEquals("/chat/completions", rec.path)
    }

    @Test fun http401And429() {
        server(MockResponse(401, """{"error":{"message":"bad key"}}""")) { _, url ->
            val r = OpenAiCompatClient(url, "k", "m", false).complete(req())
            assertEquals(AiResult.Auth("bad key"), r)
        }
        server(MockResponse(429, "{}")) { _, url ->
            assertTrue(OpenAiCompatClient(url, "k", "m", false).complete(req()) is AiResult.RateLimited)
        }
        server(MockResponse(503, "{}")) { _, url ->
            assertTrue(OpenAiCompatClient(url, "k", "m", false).complete(req()) is AiResult.Busy)
        }
    }

    @Test fun customRetriesWithoutResponseFormatOn400() = server(
        MockResponse(400, """{"error":"response_format not supported"}"""),
        MockResponse(200, """{"choices":[{"message":{"content":"Here: {\"ok\":\"y\"}"}}]}"""),
    ) { s, url ->
        val r = OpenAiCompatClient("$url/v1", "", "hermes", custom = true).complete(req())
        assertEquals(AiResult.Success("{\"ok\":\"y\"}"), r)
        val first = aiJson.parseToJsonElement(s.takeRequest().body.readUtf8()).jsonObject
        val second = aiJson.parseToJsonElement(s.takeRequest().body.readUtf8()).jsonObject
        assertNotNull(first["response_format"]); assertNull(second["response_format"])
    }

    @Test fun customNoKeyNoAuthHeader() = server(MockResponse(200, """{"choices":[{"message":{"content":"{}"}}]}""")) { s, url ->
        OpenAiCompatClient("$url/v1", "", "m", true).complete(req())
        val rec = s.takeRequest()
        assertNull(rec.getHeader("Authorization")); assertEquals("/v1/chat/completions", rec.path)
    }

    @Test fun geminiHttp() = server(MockResponse(200, """{"candidates":[{"content":{"parts":[{"text":"{\"ok\":\"y\"}"}]}}]}""")) { s, url ->
        val r = GeminiClient("gk", "gemini-2.5-flash", url).complete(req())
        assertTrue(r is AiResult.Success)
        val rec = s.takeRequest()
        assertEquals("gk", rec.getHeader("x-goog-api-key"))
        assertEquals("/models/gemini-2.5-flash:generateContent", rec.path)
    }

    @Test fun listModelsOpenAi() = server(MockResponse(200, """{"data":[{"id":"b"},{"id":"a"}]}""")) { _, url ->
        assertEquals(listOf("a", "b"), OpenAiCompatClient(url, "k", "m", false).listModels().map { it.id })
    }

    @Test fun networkFailure() = runBlocking {
        val r = OpenAiCompatClient("http://127.0.0.1:1", "k", "m", false).complete(req())
        assertTrue(r.toString(), r is AiResult.Network)
    }

    // ---- Config / defaults
    @Test fun configured() {
        assertFalse(AiConfig().isConfigured)
        assertTrue(AiConfig(AiProvider.CLAUDE, apiKey = "k").isConfigured)
        assertFalse(AiConfig(AiProvider.OPENAI).isConfigured)
        assertFalse(AiConfig(AiProvider.CUSTOM, model = "m").isConfigured)
        assertTrue(AiConfig(AiProvider.CUSTOM, model = "m", baseUrl = "http://myserver:11434/v1").isConfigured)
        assertNull(Ai.clientFor(AiConfig()))
    }

    @Test fun pickDefaultModel() {
        val openai = listOf("gpt-5", "gpt-5-mini-2025-08-07", "gpt-5-mini", "gpt-4o-mini-tts", "text-embedding-3-small", "gpt-5-nano")
        assertEquals("gpt-5-mini", Ai.pickDefaultModel(AiProvider.OPENAI, openai))
        val gem = listOf("gemini-2.5-pro", "gemini-2.5-flash", "gemini-2.5-flash-image", "gemini-2.0-flash-lite", "gemma-3-27b")
        assertEquals("gemini-2.5-flash", Ai.pickDefaultModel(AiProvider.GEMINI, gem))
        assertEquals(Ai.FALLBACK_GEMINI, Ai.pickDefaultModel(AiProvider.GEMINI, listOf("gemini-2.5-pro")))
        assertEquals("claude-haiku-5-5", Ai.pickDefaultModel(AiProvider.CLAUDE, listOf("claude-opus-5", "claude-haiku-5-5")))
        assertEquals(ClaudeClient.DEFAULT_MODEL, Ai.pickDefaultModel(AiProvider.CLAUDE, emptyList()))
    }

    // ---- PantryChef
    private fun pi(name: String, status: PantryStatus = PantryStatus.IN_STOCK, q: Double? = null, u: String? = null, staple: Boolean = false) =
        PantryItem(id = name, name = name, status = status, quantity = q, unit = u, staple = staple, location = PantryLocation.PANTRY)

    @Test fun suggestPrompt() {
        val pantry = listOf(pi("Crushed tomatoes", q = 2.0, u = "can"), pi("Rice", PantryStatus.LOW), pi("Milk", PantryStatus.OUT), pi("Salt", staple = true))
        val saved = (1..60).map { RecipeBrief("id$it", "Recipe $it", listOf("a", "b")) }
        val r = PantryChef.buildSuggestRequest("Italian dinner", 4, pantry, saved, SuggestMode.ALL)
        assertTrue(r.user.contains("Crushed tomatoes | 2 can"))
        assertTrue(r.user.contains("Rice (low)")); assertTrue(r.user.contains("Milk (out)"))
        assertTrue(r.user.contains("Always on hand: Salt"))
        assertTrue(r.user.contains("Servings: 4")); assertTrue(r.user.contains("Italian dinner"))
        assertTrue(r.user.contains("id40 |")); assertFalse(r.user.contains("id41 |"))
        assertTrue(r.system.contains("Never invent pantry items"))
        assertEquals("pantry_suggestions", r.schemaName)
    }

    private val sample = """
        {"makeNow":[
          {"title":"Tomato rice","description":"Easy.","cuisine":"Italian","savedRecipeId":"","missing":[],"substitutions":[],
           "recipe":{"ingredients":["1 can crushed tomatoes","1 cup rice"],"directions":["Cook rice.","Add tomatoes."],"prepTime":"5 min","cookTime":"20 min","servings":"4 servings"}},
          {"title":"Saved one","description":"","cuisine":"","savedRecipeId":"r1","missing":[],"substitutions":[],"recipe":{"ingredients":["junk"],"directions":[],"prepTime":"","cookTime":"","servings":""}},
          {"title":"Ghost","description":"","cuisine":"","savedRecipeId":"nope","missing":[],"substitutions":[],"recipe":{"ingredients":[],"directions":[],"prepTime":"","cookTime":"","servings":""}}
        ],
        "quickTrip":[{"title":"Pasta","description":"d","cuisine":"Italian","savedRecipeId":"","missing":["1 lb spaghetti",""],"substitutions":[],
           "recipe":{"ingredients":["1 lb spaghetti"],"directions":["Boil."],"prepTime":"","cookTime":"","servings":"4"}}],
        "withSwaps":[{"title":"Swap","description":"d","cuisine":"","savedRecipeId":"","missing":[],"substitutions":[{"use":"lime","instead":"lemon","note":"brighter"},{"use":"","instead":"x","note":""}],
           "recipe":{"ingredients":["1 lemon"],"directions":["Squeeze."],"prepTime":"","cookTime":"","servings":""}}],
        "note":" ok "}
    """.trimIndent()

    @Test fun parseSuggestions() {
        val s = PantryChef.parseSuggestions(sample, setOf("r1"))
        assertEquals(listOf("Tomato rice", "Saved one"), s.makeNow.map { it.title })
        assertTrue(s.makeNow[1].isSaved); assertTrue(s.makeNow[1].recipe.ingredients.isEmpty())
        assertEquals(listOf("1 lb spaghetti"), s.quickTrip[0].missing)
        assertEquals(1, s.withSwaps[0].substitutions.size)
        assertEquals("ok", s.note)
        val recipe = s.makeNow[0].toRecipe(now = 5)!!
        assertEquals("Pantry AI", recipe.sourceName); assertEquals(4.0, recipe.servingsCount!!, 0.0)
        assertEquals(2, recipe.ingredients.size); assertEquals(5L, recipe.createdAt)
        assertNull(s.makeNow[1].toRecipe())
    }

    @Test fun parseSuggestionsBad() {
        val e = runCatching { PantryChef.parseSuggestions("{\"makeNow\":5}", emptySet()) }.exceptionOrNull()
        assertTrue(e is AiException && e.failure is AiResult.BadResponse)
    }

    private class Fake(val result: AiResult) : AiClient {
        var last: AiRequest? = null
        override suspend fun complete(req: AiRequest): AiResult { last = req; return result }
        override suspend fun listModels() = emptyList<AiModel>()
    }

    @Test fun chefSuggestEndToEnd() = runBlocking {
        val f = Fake(AiResult.Success(sample))
        val s = PantryChef(f).suggest("italian", 4, listOf(pi("Rice")), listOf(RecipeBrief("r1", "Saved one", listOf("rice"))), SuggestMode.ALL)
        assertEquals(2, s.makeNow.size)
        assertTrue(f.last!!.user.contains("r1 | Saved one"))
    }

    @Test fun chefFailureThrows() {
        val e = runCatching { runBlocking { PantryChef(Fake(AiResult.RateLimited("slow"))).suggest("", 2, emptyList(), emptyList(), SuggestMode.ALL) } }.exceptionOrNull()
        assertTrue(e is AiException && e.failure is AiResult.RateLimited)
    }

    @Test fun receiptRequestAndParse() = runBlocking {
        val json = """{"items":[{"name":"Crushed Tomatoes","quantity":2,"unit":"","size":"28 oz","location":"PANTRY"},{"name":"bananas","quantity":1.2,"unit":"lb","size":"","location":"weird"},{"name":"x","quantity":0,"unit":"","size":"","location":"FRIDGE"}]}"""
        val f = Fake(AiResult.Success(json))
        val items = PantryChef(f).parseReceipt("GV CRSHD TOM", byteArrayOf(1))
        assertEquals(2, items.size)
        assertEquals("crushed tomatoes", items[0].name); assertEquals(2.0, items[0].quantity!!, 0.0); assertNull(items[0].unit)
        assertEquals("lb", items[1].unit); assertEquals(PantryLocation.PANTRY, items[1].location)
        assertEquals(1, f.last!!.images.size)
        assertTrue(runCatching { PantryChef.buildReceiptRequest(null, null) }.isFailure)
        // The receipt line comes back for checking, and guessed names are not ticked by default.
        val g = PantryChef.parseReceiptReply("""{"items":[{"name":"qx zt upep","quantity":5,"line":"QX ZT UPEP 012345000770 F 4.93 R","unsure":true},{"name":"orange soda","quantity":2,"line":"ORANGE SODA","unsure":false}]}""")
        assertEquals("QX ZT UPEP 012345000770 F 4.93 R", g[0].raw)
        assertFalse(g[0].defaultSelected); assertTrue(g[1].defaultSelected)
    }
}
