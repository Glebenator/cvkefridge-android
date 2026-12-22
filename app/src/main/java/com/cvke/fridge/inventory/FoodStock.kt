// Reuse the current product index when only the batches change.
package com.cvke.fridge.inventory

import com.cvke.fridge.core.Inventory

class FoodStock private constructor(val products: FoodSuggestions.Products, val batches: AddAgain.Batches) {
    companion object {
        fun of(
            inventory: Inventory,
            previous: FoodStock? = null,
            splitSources: Map<String, String> = emptyMap(),
            purchaseAreas: Map<String, String> = emptyMap(),
        ): FoodStock {
            val products = previous?.products?.takeIf { it.matches(inventory.products) }
                ?: FoodSuggestions.Products(inventory.products)
            return FoodStock(products, AddAgain.Batches(inventory, splitSources, purchaseAreas))
        }
    }
}
