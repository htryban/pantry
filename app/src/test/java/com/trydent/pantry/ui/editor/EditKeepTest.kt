package com.trydent.pantry.ui.editor

import org.junit.Assert.assertEquals
import org.junit.Test

class EditKeepTest {
    @Test fun followsLines() {
        val old = listOf("flour", "eggs", "milk")
        assertEquals(listOf(1, 2, 3), EditKeep.map(old, listOf("salt", "flour", "eggs", "milk")))
        assertEquals(listOf(0, null, 1), EditKeep.map(old, listOf("flour", "milk")))
        assertEquals(listOf(2, 1, 0), EditKeep.map(old, listOf("milk", "eggs", "flour")))
        assertEquals(listOf(0, 1, 2), EditKeep.map(old, listOf("flour", "3 eggs", "milk")))
        assertEquals(listOf(0, 1), EditKeep.map(listOf("salt", "salt"), listOf("salt", "salt")))
        assertEquals(listOf(null, null, null), EditKeep.map(old, emptyList()))
    }

    @Test fun movesStepAmounts() {
        val ing = EditKeep.map(listOf("flour", "eggs", "milk"), listOf("salt", "flour", "milk"))
        assertEquals(mapOf(1 to listOf(1, 2), 2 to emptyList<Int>()),
            EditKeep.links(mapOf(0 to listOf(0, 1, 2), 1 to emptyList(), 2 to listOf(1)), listOf(1, 2, 0), ing))
    }

    @Test fun servingsNumberFollowsTheText() {
        val d = RecipeDraft(com.trydent.pantry.model.Recipe(id = "a", name = "A", servings = "4 servings", servingsCount = 4.0))
        assertEquals(false, d.changed)
        d.writeServings("6 servings")
        assertEquals(6.0, d.toRecipe().servingsCount!!, 0.0)
        assertEquals(true, d.changed)
        d.servingsCount = "3"; d.writeServings("6 bowls")
        assertEquals(3.0, d.toRecipe().servingsCount!!, 0.0)
    }
}
