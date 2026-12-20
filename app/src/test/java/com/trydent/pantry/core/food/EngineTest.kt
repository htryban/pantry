package com.trydent.pantry.core.food

import org.junit.Assert.*
import org.junit.Test

class EngineTest {
    private fun p(s: String) = IngredientParser.parse(s)

    @Test fun unitAliases() {
        for ((w, id) in listOf("tsp." to "tsp", "Tbsp" to "tbsp", "T" to "tbsp", "t" to "tsp", "c" to "cup", "C" to "cup", "fl oz" to "floz",
            "ounces" to "oz", "lbs" to "lb", "grams" to "g", "litres" to "l", "pkg" to "package", "pints" to "pint", "qt" to "quart")) {
            assertEquals(w, id, Units.find(w)?.id)
        }
        assertNull(Units.find("large"))
        assertNull(Units.find("medium"))
    }

    @Test fun sizeWordsStayInName() {
        val r = p("2 large eggs")
        assertNull(r.unit)
        assertEquals("large eggs", r.name)
    }

    @Test fun flOz() {
        val r = p("8 fl oz heavy cream")
        assertEquals("floz", r.unit?.id)
        assertEquals("heavy cream", r.name)
    }

    @Test fun roundTripFormat() {
        assertEquals("⅓ cup all-purpose flour, sifted", Format.ingredient(p("1/3 cup all-purpose flour, sifted")))
        assertEquals("1 jar sun-dried tomatoes (8 ounce)", Format.ingredient(p("1 jar (8 ounce) sun-dried tomatoes")))
        assertEquals("2 eggs", Format.ingredient(p("2 eggs")))
        assertEquals("a pinch", Format.measure(p("1 pinch salt")))
        assertEquals("⅓ cup", Format.measure(p("1/3 cup flour")))
        assertEquals("2 eggs", Format.measure(p("2 eggs")))
        assertEquals("1 medium", Format.measure(p("1 medium onion")))
        assertEquals("2", Format.measure(p("2 boneless skinless chicken breasts")))
        assertEquals("", Format.measure(p("salt")))
    }

    @Test fun scaleHeaderAndNoAmountUnchanged() {
        val h = p("FOR THE SAUCE")
        assertSame(h, Scaler.scale(h, 3.0, UnitSystem.METRIC))
        val s = p("salt")
        assertSame(s, Scaler.scale(s, 3.0, UnitSystem.US))
    }

    @Test fun neverCrossesVolumeAndMass() {
        val r = Scaler.scale(p("1 cup flour"), 2.0, UnitSystem.METRIC)
        assertEquals(Dimension.VOLUME, r.unit!!.dimension)
        val g = Scaler.scale(p("200 g flour"), 2.0, UnitSystem.US)
        assertEquals(Dimension.MASS, g.unit!!.dimension)
    }

    @Test fun scalingIsSmoothAcrossFactors() {
        // no garbage like 0.33 or 1.2000000000000002 ever leaks out
        val bad = Regex("\\d\\.\\d{3,}")
        for (line in listOf("1 cup flour", "3 tbsp butter", "1/2 tsp salt", "250 g sugar", "1 lb beef", "2 cloves garlic", "1 (14 ounce) can beans", "3 eggs")) {
            for (f in listOf(0.25, 1.0 / 3, 0.5, 0.75, 1.5, 2.0, 2.5, 3.0, 4.0, 5.0, 0.1, 7.0)) {
                for (sys in UnitSystem.values()) {
                    val out = Format.ingredient(Scaler.scale(p(line), f, sys))
                    assertFalse("$line x$f $sys -> $out", bad.containsMatchIn(out))
                    assertFalse("$line x$f $sys -> $out", out.contains("NaN") || out.contains("Infinity"))
                }
            }
        }
    }

    @Test fun annotatorHandlesJunk() {
        val ings = listOf("", "FOR THE SAUCE", "salt", "2 cups ()", "1 cup 日本語").map { p(it) }
        val r = StepAnnotator.annotate(listOf("", "Add salt.", "Sauce:", "???"), ings)
        assertEquals(4, r.size)
        assertEquals(1, r[1].size)
        assertTrue(r[2].isEmpty())
    }

    @Test fun noCrashOnWeirdInput() {
        val weird = listOf("", " ", "((", "1/0 cup", "0 cups flour", "½½ cups", "-", "1 -", "1 to", "9999999999999 cups x", "# ", ":", "1.", "...", "\u00A0\u00A02 cups\u00A0milk")
        for (w in weird) {
            val ing = p(w)
            Format.ingredient(ing)
            for (sys in UnitSystem.values()) Format.ingredient(Scaler.scale(ing, 2.0, sys))
            StepScaler.scale(w, 2.0, UnitSystem.US)
            DurationFinder.find(w)
            Servings.parse(w)
            StepAnnotator.annotate(listOf(w), listOf(ing))
            Grocery.merge(listOf(ing, ing))
            Grocery.aisle(w)
        }
    }

    @Test fun annotatorAmbiguousSharedName() {
        val ings = listOf("1 cup chicken broth", "1 cup vegetable broth").map { p(it) }
        val r = StepAnnotator.annotate(listOf("Add the broth.", "Add the chicken broth."), ings)
        assertTrue(r[0].isEmpty())
        assertEquals(0, r[1][0].ingredientIndex)
    }

    @Test fun mentionsSortedAndNonOverlapping() {
        val ings = listOf("2 tbsp olive oil", "1 tbsp oil of oregano", "1 clove garlic", "1 tsp garlic powder").map { p(it) }
        val steps = listOf("Mix garlic powder with the olive oil and garlic.")
        val ms = StepAnnotator.annotate(steps, ings)[0]
        assertEquals(ms.sortedBy { it.start }, ms)
        for (i in 1 until ms.size) assertTrue(ms[i].start >= ms[i - 1].end)
    }
}
