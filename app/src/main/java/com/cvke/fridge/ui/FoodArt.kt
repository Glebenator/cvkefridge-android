// Decorative food illustrations with category icons as a fallback.
package com.cvke.fridge.ui

import androidx.annotation.DrawableRes
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cvke.fridge.R
import com.cvke.fridge.core.Category
import com.cvke.fridge.ui.theme.foodTone

@Composable
internal fun FoodArt(name: String, category: Category, modifier: Modifier = Modifier, size: Dp = 48.dp) {
    val art = remember(name) { illustration(name) } ?: category.icon()
    val tone = MaterialTheme.colorScheme.foodTone(category)
    Box(
        modifier.size(size).background(tone.fill, RoundedCornerShape(size * 0.32f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(art), null, Modifier.size(size).padding(size * 0.19f), tint = tone.ink)
    }
}

@DrawableRes
internal fun illustration(name: String): Int? {
    val base = name.substringBefore(',').lowercase().substringBefore(" with ").trim()
    return when (base.substringAfterLast(' ')) {
        "steak", "steaks" -> R.drawable.food_steak
        "carrot", "carrots" -> R.drawable.food_carrot
        "fish", "tuna", "cod" -> R.drawable.food_fish
        "pizza", "pizzas" -> R.drawable.food_pizza
        "popsicle", "popsicles" -> R.drawable.food_popsicle
        "spinach" -> R.drawable.food_spinach
        "milk", "buttermilk" -> R.drawable.food_milk
        "cheese", "cheddar", "gouda", "swiss" -> R.drawable.food_cheese
        "yogurt", "yoghurt" -> R.drawable.food_yogurt
        "juice" -> R.drawable.food_juice
        "bread", "sourdough", "baguette" -> R.drawable.food_bread
        "egg", "eggs" -> R.drawable.food_eggs
        "ketchup" -> R.drawable.food_ketchup
        "rice" -> R.drawable.food_rice
        "muffin", "muffins" -> R.drawable.food_muffin
        "cookie", "cookies" -> R.drawable.food_cookie
        "lasagna", "lasagne" -> R.drawable.food_lasagna
        "leftovers" -> R.drawable.food_leftovers
        "chicken", "drumstick", "drumsticks" -> R.drawable.food_chicken
        "margarine" -> R.drawable.food_butter
        "butter" -> if (base == "butter" || base == "salted butter" || base == "unsalted butter") R.drawable.food_butter else null
        "strawberry", "strawberries" -> R.drawable.food_strawberry
        "banana", "bananas" -> R.drawable.food_bananas
        "croissant", "croissants" -> R.drawable.food_croissant
        "salmon" -> R.drawable.food_salmon
        "peas" -> R.drawable.food_peas
        "orange", "oranges", "tangerine", "tangerines" -> R.drawable.food_orange
        else -> when {
            base.startsWith("chicken ") && base.substringAfterLast(' ') in chickenCuts -> R.drawable.food_chicken
            base == "salmon fillet" || base == "salmon fillets" -> R.drawable.food_salmon
            base.startsWith("canned ") -> R.drawable.food_canned
            base.startsWith("leftover ") -> R.drawable.food_leftovers
            else -> null
        }
    }
}

private val chickenCuts = setOf("thigh", "thighs", "legs", "leg", "breast", "breasts", "wings")
