// Adapt small product lists and complete pending searches for host tests.
package com.cvke.fridge.inventory

import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.inventory.FoodSuggestions.Products

internal fun AddFoodForm.product(products: List<Product>): Product? = product(Products(products))

internal fun AddFoodForm.withTable(foods: FoodTable, areas: List<StorageArea>): AddFoodForm {
    val input = pendingName ?: return this
    return if (foods.foods.isEmpty()) this else withMatch(resolve(input, foods), foods, areas)
}

internal fun AddFoodForm.withName(text: String, foods: FoodTable, areas: List<StorageArea>): AddFoodForm =
    editingName(text).withTable(foods, areas)

internal fun AddFoodForm.withSuggestion(suggestion: Suggestion, foods: FoodTable, areas: List<StorageArea>): AddFoodForm =
    selecting(suggestion, foods, areas).withTable(foods, areas)

internal fun AddFoodForm.storageAdvice(products: List<Product>, foods: FoodTable): StorageAdvice? = storageAdvice(Products(products), foods)

internal fun AddFoodForm.suggestions(products: List<Product>, foods: FoodTable): List<Suggestion> = suggestions(Products(products), foods)

internal fun AddFoodForm.action(products: List<Product>, areas: List<StorageArea>, foods: FoodTable, today: CalendarDate): InventoryAction.AddFood? =
    action(Products(products), areas, foods, today)

internal fun ProductForm.withName(text: String, product: Product, foods: FoodTable): ProductForm =
    copy(name = text).let { it.withMatch(it.resolve(product, FoodSuggestions.Products(emptyList()), foods)) }

internal fun ProductForm.nameError(product: Product, products: List<Product>): NameError? =
    nameError(product, FoodSuggestions.Products(products))

internal fun ProductForm.action(product: Product, products: List<Product>, foods: FoodTable): InventoryAction.SaveProduct? =
    action(product, resolve(product, FoodSuggestions.Products(products), foods))

internal fun FoodSuggestions.find(query: String, products: List<Product>, foods: FoodTable, limit: Int = 4): List<Suggestion> =
    find(query, Products(products), foods, limit)

internal fun AddAgain.values(inventory: Inventory, productId: String, forScan: Boolean = false): AgainValues =
    AddAgain.Batches(inventory).values(productId, forScan)

internal fun AddAgain.inStock(inventory: Inventory, productId: String): Boolean = productId in AddAgain.Batches(inventory).active
