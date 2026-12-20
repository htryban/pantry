package com.trydent.pantry.core.food

import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Runs fixtures/food-vectors.json (shared with the web port). */
class VectorsTest {
    private val root: JsonObject = run {
        val f = listOf("fixtures/food-vectors.json", "../fixtures/food-vectors.json", "../../fixtures/food-vectors.json")
            .map { File(it) }.first { it.exists() }
        Json.parseToJsonElement(f.readText()).jsonObject
    }

    private fun cases(key: String) = root.getValue(key).jsonArray.map { it.jsonObject }
    private fun JsonObject.str(k: String) = getValue(k).jsonPrimitive.content
    private fun sys(s: String) = UnitSystem.valueOf(s)
    private val failures = mutableListOf<String>()
    private fun check(label: String, expected: Any?, actual: Any?) {
        if (expected != actual) failures += "$label\n    expected: $expected\n    actual:   $actual"
    }

    @Test fun parse() {
        for (c in cases("parse")) {
            val line = c.str("in")
            val p = IngredientParser.parse(line)
            val l = "parse '$line'"
            c["header"]?.let { check("$l header", it.jsonPrimitive.boolean, p.isHeader) }
            if (c.containsKey("amount")) {
                val a = c["amount"]!!
                if (a is JsonNull) check("$l amount", null, p.amount)
                else {
                    val arr = a.jsonArray.map { it.jsonPrimitive.double }
                    val ok = p.amount != null && Math.abs(p.amount!!.min - arr[0]) < 1e-4 && Math.abs(p.amount!!.max - arr[1]) < 1e-4
                    if (!ok) failures += "$l amount\n    expected: $arr\n    actual:   ${p.amount}"
                }
            }
            if (c.containsKey("unit")) check("$l unit", c["unit"].let { if (it is JsonNull) null else it!!.jsonPrimitive.content }, p.unit?.id)
            c["name"]?.let { check("$l name", it.jsonPrimitive.content, p.name) }
            c["note"]?.let { check("$l note", it.jsonPrimitive.content, p.note) }
        }
        report()
    }

    @Test fun format() {
        for (c in cases("format")) {
            val a = c.getValue("amount").jsonArray.map { it.jsonPrimitive.double }
            check("format $a", c.str("out"), Format.amount(Amount(a[0], a[1])))
        }
        report()
    }

    @Test fun scale() {
        for (c in cases("scale")) {
            val p = IngredientParser.parse(c.str("in"))
            val r = Format.ingredient(Scaler.scale(p, c.getValue("factor").jsonPrimitive.double, sys(c.str("system"))), sys(c.str("system")))
            check("scale '${c.str("in")}' x${c["factor"]} ${c["system"]}", c.str("out"), r)
        }
        report()
    }

    @Test fun servings() {
        for (c in cases("servings")) {
            val o = c["out"]!!
            check("servings '${c.str("in")}'", if (o is JsonNull) null else o.jsonPrimitive.double, Servings.parse(c.str("in")))
        }
        report()
    }

    @Test fun durations() {
        for (c in cases("durations")) {
            val s = c.str("in")
            val got = DurationFinder.find(s).map { listOf(s.substring(it.start, it.end), it.minSeconds, it.maxSeconds, it.label) }
            val exp = c.getValue("spans").jsonArray.map { it.jsonObject }.map {
                listOf(it.str("text"), it.getValue("min").jsonPrimitive.int, it.getValue("max").jsonPrimitive.int, it.str("label"))
            }
            check("durations '$s'", exp, got)
        }
        report()
    }

    @Test fun stepScale() {
        for (c in cases("stepScale")) {
            check("stepScale '${c.str("in")}' x${c["factor"]} ${c["system"]}", c.str("out"),
                StepScaler.scale(c.str("in"), c.getValue("factor").jsonPrimitive.double, sys(c.str("system"))))
        }
        report()
    }

    @Test fun annotate() {
        for ((n, c) in cases("annotate").withIndex()) {
            val ings = c.getValue("ingredients").jsonArray.map { IngredientParser.parse(it.jsonPrimitive.content) }
            val steps = c.getValue("steps").jsonArray.map { it.jsonPrimitive.content }
            val got = StepAnnotator.annotate(steps, ings).mapIndexed { i, ms ->
                ms.map { Triple(it.ingredientIndex, steps[i].substring(it.start, it.end), it.full) }
            }
            val exp = c.getValue("out").jsonArray.map { step ->
                step.jsonArray.map { m -> m.jsonObject.let { Triple(it.getValue("ing").jsonPrimitive.int, it.str("text"), it.getValue("full").jsonPrimitive.boolean) } }
            }
            check("annotate #$n $steps", exp, got)
        }
        report()
    }

    @Test fun grocery() {
        for (c in cases("grocery")) {
            val ins = c.getValue("in").jsonArray.map { IngredientParser.parse(it.jsonPrimitive.content) }
            val got = Grocery.merge(ins).map { Format.ingredient(it) }
            check("grocery ${c["in"]}", c.getValue("out").jsonArray.map { it.jsonPrimitive.content }, got)
        }
        report()
    }

    @Test fun measure() {
        for (c in cases("measure")) check("measure '${c.str("in")}'", c.str("out"), Format.measure(IngredientParser.parse(c.str("in"))))
        report()
    }

    @Test fun aisle() {
        for (c in cases("aisle")) check("aisle '${c.str("in")}'", c.str("out"), Grocery.aisle(c.str("in")))
        report()
    }

    private fun report() {
        if (failures.isNotEmpty()) throw AssertionError("${failures.size} vector failure(s):\n" + failures.joinToString("\n"))
    }
}
