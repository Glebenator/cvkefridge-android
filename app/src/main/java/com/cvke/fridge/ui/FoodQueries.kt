// Keep one ordered selection for My Fridge and cancel work when the request changes.
package com.cvke.fridge.ui

import com.cvke.fridge.core.Category
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

internal class FoodQuery(
    val content: InventoryContent,
    val filter: FoodFilter,
    val sortKey: SortKey,
    val ascending: Boolean,
    val labels: Map<Category, String>,
    val revision: Int = 0,
) {
    private val selectionFilter = filter.copy(query = "", category = null)

    fun sameSelection(other: FoodQuery) = content === other.content && selectionFilter == other.selectionFilter &&
        sortKey == other.sortKey && ascending == other.ascending

    fun sameControls(other: FoodQuery) =
        filter.category == other.filter.category && labels == other.labels && sameSelection(other)

    fun typingAfter(other: FoodQuery?) =
        other != null && filter.query.isNotEmpty() && filter.query != other.filter.query && sameControls(other)
}

internal class FoodResults(val query: FoodQuery, val view: FilteredFoods)

internal suspend fun Flow<FoodQuery?>.collectFoodResults(
    work: CoroutineDispatcher = Dispatchers.Default,
    onResult: (FoodResults?) -> Unit,
) {
    var previous: FoodQuery? = null
    var cache: Pair<FoodQuery, FoodSelection>? = null
    collectLatest { query ->
        val last = previous
        previous = query
        if (query == null) {
            cache = null
            onResult(null)
            return@collectLatest
        }
        if (query.typingAfter(last)) delay(SEARCH_DELAY_MS)
        val view = withContext(work) {
            val selection = cache?.takeIf { query.sameSelection(it.first) }?.second ?: FoodSelection(
                query.content, query.filter, query.sortKey, query.ascending,
            ) { ensureActive() }.also { cache = query to it }
            selection.search(query.filter.query, query.labels, query.filter.category) { ensureActive() }
        }
        onResult(FoodResults(query, view))
    }
}

private const val SEARCH_DELAY_MS = 75L
