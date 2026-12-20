package com.trydent.pantry.core.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RecipeScraperTest {
    private fun html(name: String) =
        javaClass.getResourceAsStream("/html/$name")!!.readBytes().toString(Charsets.UTF_8)

    @Test fun saltAndLavenderJsonLd() {
        val r = RecipeScraper.parse(html("saltandlavender.html"), "https://www.saltandlavender.com/salmon-pasta-creamy-garlic-sauce/")
        val rec = r.recipe
        assertEquals("Salmon Pasta with a Creamy Garlic Sauce", rec.name)
        assertEquals(13, rec.ingredients.size)
        assertEquals("Salt & pepper (to taste)", rec.ingredients[3])
        assertTrue(rec.directions.size >= 4)
        assertEquals("4 servings", rec.servings)
        assertEquals(4.0, rec.servingsCount!!, 0.0)
        assertEquals("10 min", rec.prepTime)
        assertEquals("30 min", rec.totalTime)
        assertTrue(rec.imageUrl.endsWith("creamy-salmon-pasta-1.jpg"))
        assertTrue(rec.sourceUrl.startsWith("https://www.saltandlavender.com/"))
        assertTrue(rec.sourceName.isNotBlank())
        println("saltandlavender: ${rec.ingredients.size} ingredients, ${rec.directions.size} steps")
    }

    @Test fun jsonLdEdgeCases() {
        val r = RecipeScraper.parse(html("jsonld-edge.html"), "https://example.com/edge")
        val rec = r.recipe
        assertEquals("Edge & Cases", rec.name)
        assertEquals("Tasty & quick", rec.description)
        assertEquals(listOf("1 cup flour", "2 eggs (large)"), rec.ingredients)
        assertEquals(listOf("Dough:", "Mix.", "Rest 10 minutes.", "Bake:", "Bake hot."), rec.directions)
        assertEquals("8 servings", rec.servings)
        assertEquals("15 min", rec.prepTime)
        assertEquals("1 hr 30 min", rec.cookTime)
        assertEquals("1 day 2 hr", rec.totalTime)
        assertEquals("Edge Eats", rec.sourceName)
        assertEquals(listOf("Dinner", "Main Course", "Italian", "American"), r.categoryNames)
        assertEquals("Calories: 320 kcal\nFat: 12 g", rec.nutrition)
        assertEquals("https://example.com/a.jpg", rec.imageUrl)
    }

    @Test fun stringInstructionsAndRelativeImage() {
        val rec = RecipeScraper.parseHtml(html("jsonld-string-steps.html"), "https://example.com/toast")
        assertEquals(listOf("Slice bread.", "Toast it.", "Butter it."), rec.directions)
        assertEquals("4 servings", rec.servings)
        assertEquals("https://example.com/toast.jpg", rec.imageUrl)
        assertEquals("example.com", rec.sourceName)
    }

    @Test fun microdata() {
        val r = RecipeScraper.parse(html("microdata.html"), "https://example.com/pancakes")
        val rec = r.recipe
        assertEquals("Fluffy Pancakes", rec.name)
        assertEquals(3, rec.ingredients.size)
        assertEquals(listOf("Mix the dry things.", "Add the milk & egg.", "Cook on a griddle."), rec.directions)
        assertEquals("4 servings", rec.servings)
        assertEquals("1 hr 30 min", rec.cookTime)
        assertEquals("https://example.com/img/pancakes.jpg", rec.imageUrl)
        assertEquals("https://example.com/pancakes", rec.sourceUrl)
    }

    @Test fun wprmWithoutJsonLd() {
        val rec = RecipeScraper.parseHtml(html("wprm.html"), "https://soup.example.com/tomato")
        assertEquals("Tomato Soup", rec.name)
        assertEquals(listOf("For the soup:", "2 cups tomatoes", "1 onion diced", "Garnish:", "basil"), rec.ingredients)
        assertEquals(listOf("Simmer everything.", "Blend until smooth."), rec.directions)
        assertEquals(6.0, rec.servingsCount!!, 0.0)
        assertEquals("Soup Blog", rec.sourceName)
    }

    @Test fun tasty() {
        val rec = RecipeScraper.parseHtml(html("tasty.html"), "https://x.com/chili")
        assertEquals("Tasty Chili", rec.name)
        assertEquals(listOf("Chili:", "1 lb beef", "2 cans beans", "Topping:", "cheese"), rec.ingredients)
        assertEquals(2, rec.directions.size)
        assertEquals(8.0, rec.servingsCount!!, 0.0)
    }

    @Test fun mediavine() {
        val rec = RecipeScraper.parseHtml(html("mediavine.html"), "https://x.com/rolls")
        assertEquals("Mediavine Rolls", rec.name)
        assertEquals(listOf("3 cups flour", "1 packet yeast"), rec.ingredients)
        assertEquals(listOf("Knead dough.", "Bake 20 minutes."), rec.directions)
    }

    @Test fun genericHeadings() {
        val rec = RecipeScraper.parseHtml(html("generic.html"), "https://x.com/cake")
        assertEquals(listOf("2 cups sugar", "3 eggs", "Frosting:", "1 cup butter"), rec.ingredients)
        assertEquals(listOf("Heat the oven.", "Mix well."), rec.directions)
    }

    @Test fun genericParagraphs() {
        val rec = RecipeScraper.parseHtml(html("generic-paragraphs.html"), "https://x.com/apple")
        assertEquals(listOf("1 apple"), rec.ingredients)
        assertEquals(listOf("Slice the apple.", "Eat it."), rec.directions)
    }

    @Test fun noRecipeThrows() {
        try {
            RecipeScraper.parseHtml(html("no-recipe.html"), "https://x.com/about")
            fail()
        } catch (e: ImportException) {
            assertTrue(e.message!!.contains("recipe"))
        }
    }

    @Test fun urlFinder() {
        assertEquals("https://a.com/x", UrlFinder.find("Great Tacos\nhttps://a.com/x"))
        assertEquals("https://a.com/x?y=1", UrlFinder.find("see (https://a.com/x?y=1)."))
        assertEquals("https://en.wikipedia.org/wiki/Foo_(bar)", UrlFinder.find("https://en.wikipedia.org/wiki/Foo_(bar)"))
        assertEquals("http://a.com", UrlFinder.find("go to http://a.com, then"))
        assertEquals(null, UrlFinder.find("no link here"))
    }
}
