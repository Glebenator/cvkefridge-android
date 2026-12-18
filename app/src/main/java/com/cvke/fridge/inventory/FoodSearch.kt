// Resolve the current name and suggestions together without replacing later form edits.
package com.cvke.fridge.inventory

import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.StorageArea

internal class FoodSearch private constructor(
    private val revision: Long,
    private val name: String,
    private val pending: AddFoodForm.PendingName?,
    private val match: AddFoodForm.Match?,
    val choices: List<String>,
    val suggestions: List<Suggestion>,
) {
    fun appliesTo(edit: Long, form: AddFoodForm): Boolean =
        edit == revision && form.name == name && form.pendingName === pending

    fun canSelect(edit: Long, form: AddFoodForm): Boolean =
        edit == revision && form.name == name && form.pendingName == null

    fun applyTo(edit: Long, form: AddFoodForm, foods: FoodTable, areas: List<StorageArea>): AddFoodForm =
        if (match == null || !appliesTo(edit, form)) form else form.withMatch(match, foods, areas)

    companion object {
        fun run(
            revision: Long,
            form: AddFoodForm,
            products: FoodSuggestions.Products,
            foods: FoodTable,
            areas: List<StorageArea>,
            suggest: Boolean,
            checkActive: () -> Unit = {},
        ): FoodSearch {
            checkActive()
            val pending = form.pendingName
            val match = pending?.let { form.resolve(it, foods, checkActive) }
            checkActive()
            val suggestions = if (suggest) {
                val resolved = if (match == null) form else form.withMatch(match, foods, areas)
                resolved.suggestions(products, foods, checkActive)
            } else emptyList()
            return FoodSearch(revision, form.name, pending, match, match?.choices ?: form.choices, suggestions)
        }
    }
}
