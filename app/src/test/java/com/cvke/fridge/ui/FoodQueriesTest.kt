// Check coalescing, selection reuse and cancellation in the My Fridge worker.
package com.cvke.fridge.ui

import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.GoodUntil
import com.cvke.fridge.core.GoodUntilSource
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.StorageKind
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class FoodQueriesTest {
    private val today = checkNotNull(CalendarDate.parse("2028-02-29"))
    private val estimated = FoodFilter(estimatedOnly = true)

    private fun food(id: String, name: String, category: Category, added: CalendarDate = today): FoodRow {
        val first = Batch("$id-1", id, 1_000, "fridge", added, null)
        val second = first.copy(id = "$id-2", quantity = 2_000)
        val batches = listOf(RowBatch(first, GoodUntil(today, GoodUntilSource.OPENED), 0), RowBatch(second, null, null))
        return FoodRow(id, name, category, MeasureUnit.G, "fridge", "Fridge", batches, null)
    }

    private fun stock(rows: List<FoodRow>): InventoryContent {
        val area = AreaSummary("fridge", "Fridge", rows.size, StorageKind.FRIDGE)
        return InventoryContent(emptyList(), 0, 0, listOf(area), rows, rows.size, false)
    }

    private val content = stock(listOf(food("c", "Cheddar", Category.DAIRY), food("p", "Pear", Category.PRODUCE)))

    private fun query(filter: FoodFilter, labels: Map<Category, String> = emptyMap()) =
        FoodQuery(content, filter, SortKey.EXPIRY, true, labels)

    @Test
    fun rapidTypingDispatchesOnlyTheFinalSearch() = runBlocking {
        val first = CompletableDeferred<Unit>()
        val dispatches = AtomicInteger()
        val work = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                dispatches.incrementAndGet()
                Dispatchers.Default.dispatch(context, block)
            }
        }
        val views = mutableListOf<FoodResults>()
        withTimeout(5_000) {
            flow {
                emit(query(estimated))
                first.await()
                for (length in 1..7) emit(query(estimated.copy(query = "Cheddar".take(length))))
            }.collectFoodResults(work) {
                views.add(checkNotNull(it))
                first.complete(Unit)
            }
        }
        assertEquals(2, dispatches.get())
        assertEquals(listOf("", "Cheddar"), views.map { it.query.filter.query })
        assertSame(views.first().view.rows.first(), views.last().view.rows.single())
    }

    @Test
    fun categoryAndLanguageChangesReuseTheSelectedBatches() = runBlocking {
        val dairy = estimated.copy(category = Category.DAIRY)
        val labels = mapOf(Category.DAIRY to "Milch")
        val changes = listOf(
            query(estimated),
            query(dairy),
            query(dairy.copy(query = "Milch")),
            query(dairy.copy(query = "Milch"), labels),
            query(estimated.copy(category = Category.MEAT), labels),
        )
        val answers = Channel<FilteredFoods>(1)
        val views = mutableListOf<FilteredFoods>()
        withTimeout(5_000) {
            flow {
                for (change in changes) {
                    emit(change)
                    views.add(answers.receive())
                }
            }.collectFoodResults { answers.trySend(checkNotNull(it).view).getOrThrow() }
        }
        val cheese = views.first().rows.first()
        assertEquals(listOf("c-1"), cheese.batchIds)
        assertSame(cheese, views[1].rows.single())
        assertEquals(emptyList<FoodRow>(), views[2].rows)
        assertSame(cheese, views[3].rows.single())
        assertEquals(null, views.last().category)
        assertSame(cheese, views.last().rows.first())
    }

    @Test
    fun theWorkerChecksCancellationWhileSelectingSortingAndSearching() {
        val rows = List(2_000) { content.foods[it % 2] }
        val inventory = stock(rows)
        fun cancelDuring(operation: (checkActive: () -> Unit) -> Unit, after: Int) {
            val job = Job()
            var checks = 0
            assertThrows(CancellationException::class.java) {
                operation {
                    if (++checks == after) job.cancel()
                    job.ensureActive()
                }
            }
        }
        cancelDuring({ check -> FoodSelection(inventory, estimated, checkActive = check) }, 20)
        cancelDuring({ check -> FoodSelection(inventory, estimated, SortKey.NAME, true, check) }, rows.size + 10)
        val first = content.foods.first()
        val batches = List(4_096) { first.batches[it / 2_048] }
        val mixed = first.withBatches(batches) {}
        cancelDuring({ check -> FoodSelection(stock(listOf(mixed)), estimated, checkActive = check) }, 10)
        cancelDuring({ check -> first.withBatches(batches, check) }, 10)
        val cached = FoodSelection(inventory, estimated, SortKey.EXPIRY)
        cancelDuring({ check -> cached.search("No such food", checkActive = check) }, 20)
        assertEquals(1_000, cached.search("pear").rows.size)
    }

    @Test
    fun dateAddedUsesTheNewestSelectedBatchAcrossYearAndMonthBoundaries() {
        val dates = listOf("2028-02-01", "2027-12-31", "2028-01-01", "2028-02-29", "2028-02-01")
        val rows = dates.mapIndexed { i, date ->
            food("$i", "Food $i", Category.OTHER, checkNotNull(CalendarDate.parse(date)))
        }
        val inventory = stock(rows)
        fun ids(ascending: Boolean) = FoodSelection(inventory, estimated, SortKey.DATE_ADDED, ascending)
            .search("").rows.map { it.productId }
        assertEquals(listOf("1", "2", "0", "4", "3"), ids(true))
        assertEquals(listOf("3", "0", "4", "2", "1"), ids(false))
    }
}
