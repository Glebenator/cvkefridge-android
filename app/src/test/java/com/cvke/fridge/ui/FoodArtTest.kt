// Checks for food illustrations and category fallbacks.
package com.cvke.fridge.ui

import com.cvke.fridge.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FoodArtTest {
    @Test
    fun matchesWholeNamesAndCuts() {
        assertEquals(R.drawable.food_chicken, illustration("Chicken thighs"))
        assertEquals(R.drawable.food_milk, illustration("Buttermilk"))
        assertEquals(R.drawable.food_salmon, illustration("Salmon fillet"))
        assertEquals(R.drawable.food_spinach, illustration("  Baby SPINACH "))
        assertEquals(R.drawable.food_carrot, illustration("Carrots, organic"))
    }

    @Test
    fun respectsTheMainFoodInCompoundNames() {
        assertEquals(R.drawable.food_pizza, illustration("Chicken pizza"))
        assertEquals(R.drawable.food_yogurt, illustration("Yogurt with strawberries"))
        assertEquals(R.drawable.food_bread, illustration("Banana bread"))
        assertEquals(R.drawable.food_juice, illustration("Orange juice"))
    }

    @Test
    fun fallsBackForUnknownNamesAndPartialMatches() {
        assertNull(illustration("Peanut butter"))
        assertNull(illustration("Butter flavor"))
        assertNull(illustration("Milkshake"))
        assertNull(illustration("Lait"))
        assertNull(illustration(""))
    }
}
