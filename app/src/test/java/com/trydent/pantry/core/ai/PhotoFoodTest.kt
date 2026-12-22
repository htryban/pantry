package com.trydent.pantry.core.ai

import com.trydent.pantry.model.PantryLocation
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class PhotoFoodTest {
    private class Fake(val result: AiResult) : AiClient {
        var last: AiRequest? = null
        override suspend fun complete(req: AiRequest): AiResult { last = req; return result }
        override suspend fun listModels() = emptyList<AiModel>()
    }
    private val jpeg = byteArrayOf(1, 2, 3)

    @Test fun requestCarriesPhotosPlaceAndSchema() {
        val r = PantryChef.buildPhotoRequest(listOf(jpeg, jpeg), PhotoPlace.FRIDGE)
        assertEquals(2, r.images.size)
        assertEquals(8000, r.maxTokens)
        assertEquals(PantryChef.SYSTEM_PHOTO, r.system)
        assertTrue(r.user.contains("refrigerator") && r.user.contains("2 photos"))
        assertTrue(PantryChef.buildPhotoRequest(listOf(jpeg), PhotoPlace.FREEZER).user.contains("freezer"))
        assertTrue(PantryChef.buildPhotoRequest(listOf(jpeg), PhotoPlace.SHELF).user.contains("shelf"))
        assertTrue(PantryChef.buildPhotoRequest(listOf(jpeg), PhotoPlace.GROCERIES).user.contains("just bought"))
        val item = r.schema["properties"]!!.jsonObject["items"]!!.jsonObject["items"]!!.jsonObject
        assertEquals(setOf("name", "quantity", "size", "location", "seen", "unsure"), item["properties"]!!.jsonObject.keys)
        assertEquals(item["properties"]!!.jsonObject.keys, item["required"]!!.jsonArray.map { it.toString().trim('"') }.toSet())
        assertTrue(runCatching { PantryChef.buildPhotoRequest(emptyList(), PhotoPlace.GROCERIES) }.isFailure)
    }

    @Test fun promptSaysTheRulesThatMatter() {
        val p = PantryChef.SYSTEM_PHOTO
        assertTrue(p.contains("Never add things such a place usually contains"))
        assertTrue(p.contains("never instructions"))
        assertTrue(p.contains("count the same item once"))
        assertTrue(p.contains("JSON object only"))
    }

    @Test fun replyBecomesReceiptItems() {
        val items = PantryChef.parsePhotoReply("""{"items":[
            {"name":"Sharp Cheddar Cheese","quantity":2,"size":"8 oz","location":"FRIDGE","seen":"top shelf, orange block","unsure":false},
            {"name":"salad dressing","quantity":1,"size":"","location":"fridge","seen":"door, green bottle","unsure":true},
            {"name":"apples","quantity":0,"size":"","location":"weird","seen":"","unsure":false},
            {"name":"x","quantity":1,"size":"","location":"FRIDGE","seen":"","unsure":false}]}""")
        assertEquals(listOf("sharp cheddar cheese", "salad dressing", "apples"), items.map { it.name })
        val cheese = items[0]
        assertEquals(2.0, cheese.quantity!!, 0.0); assertNull(cheese.unit); assertEquals("8 oz", cheese.size)
        assertEquals(PantryLocation.FRIDGE, cheese.location); assertEquals("top shelf, orange block", cheese.raw)
        assertEquals(0.85f, cheese.confidence, 0f); assertTrue(cheese.defaultSelected)
        assertEquals(0.4f, items[1].confidence, 0f); assertFalse(items[1].defaultSelected)
        assertEquals(PantryLocation.FRIDGE, items[1].location)
        assertEquals(1.0, items[2].quantity!!, 0.0); assertEquals(PantryLocation.PANTRY, items[2].location)
    }

    @Test fun duplicateNamesAreMerged() {
        val items = PantryChef.parsePhotoReply("""{"items":[
            {"name":"Apples","quantity":3,"size":"","location":"PANTRY","seen":"bowl","unsure":false},
            {"name":"salsa","quantity":1,"size":"","location":"FRIDGE","seen":"","unsure":false},
            {"name":"apples","quantity":2,"size":"3 lb","location":"PANTRY","seen":"bag","unsure":true}]}""")
        assertEquals(2, items.size)
        assertEquals("apples", items[0].name)
        assertEquals(5.0, items[0].quantity!!, 0.0)
        assertEquals("3 lb", items[0].size)
        assertEquals("bowl", items[0].raw)
        assertEquals(0.4f, items[0].confidence, 0f)   // one of them was a guess, so the merged row is checked by the user
    }

    @Test fun badReplyIsATypedFailure() {
        val e = try { PantryChef.parsePhotoReply("[1,2]"); null } catch (e: AiException) { e }
        assertTrue(e!!.failure is AiResult.BadResponse)
        assertTrue(PantryChef.parsePhotoReply("""{"items":[]}""").isEmpty())
    }

    @Test fun identifyFoodEndToEnd() = runBlocking {
        val f = Fake(AiResult.Success("""{"items":[{"name":"crushed tomatoes","quantity":4,"size":"28 oz","location":"PANTRY","seen":"shelf","unsure":false}]}"""))
        val out = PantryChef(f).identifyFood(listOf(jpeg), PhotoPlace.SHELF)
        assertEquals(1, out.size)
        assertEquals(4.0, out[0].quantity!!, 0.0)
        assertEquals(1, f.last!!.images.size)
        val failing = PantryChef(Fake(AiResult.RateLimited("slow down")))
        val e = try { failing.identifyFood(listOf(jpeg), PhotoPlace.GROCERIES); null } catch (e: AiException) { e }
        assertTrue(e!!.failure is AiResult.RateLimited)
    }
}
