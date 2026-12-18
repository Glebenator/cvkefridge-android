// Prepare the food index once, and permit manual entry if the asset cannot be read.
package com.cvke.fridge.inventory

import com.cvke.fridge.core.FoodTable
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

internal class FoodCatalog(private val read: suspend () -> FoodTable, private val work: CoroutineDispatcher) {
    var loaded: FoodTable? = null
        private set

    suspend fun requireTable(): FoodTable = loaded ?: withContext(work) {
        read().also(FoodSuggestions::prepare)
    }.also { loaded = it }

    suspend fun forForms(): FoodTable = try {
        requireTable()
    } catch (_: IOException) {
        FoodTable(emptyList())
    } catch (_: IllegalArgumentException) {
        FoodTable(emptyList())
    }
}
