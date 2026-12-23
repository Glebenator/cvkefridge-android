// Identify the stock and barcodes that need a decision on both phones.
package com.cvke.fridge.household

import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.Product
import com.cvke.fridge.inventory.BatchSplits
import com.cvke.fridge.lookup.Barcodes
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class StockOverlap {
    val batches = HashSet<String>()
    val foods = HashSet<String>()
    var area = false
    val isEmpty get() = batches.isEmpty() && foods.isEmpty()
}

internal class StockAction(val body: ChangeBody, val at: Long? = null, val undo: Boolean = false, val split: Boolean = false)

internal class StockSide(
    val product: Product?,
    val batches: List<Batch>,
    val actions: List<StockAction>,
    val areas: Map<String, String>,
) {
    fun sameStock(other: StockSide, droppedBarcode: Boolean = false): Boolean {
        val food = if (droppedBarcode) product?.copy(barcode = null) else product
        if (food != other.product || batches.size != other.batches.size) return false
        if (batches == other.batches) return true
        fun amounts(rows: List<Batch>) = rows.groupingBy { it.copy(id = "") }.eachCount()
        return amounts(batches) == amounts(other.batches)
    }
}

internal enum class Replaced { HERE, THERE, BOTH, ONCE, BARCODE }

internal class StockResult(
    val food: String,
    val replaced: Replaced,
    val previous: String? = null,
    val keptHere: Boolean = false,
    val includesOther: Boolean = false,
)

internal class StockChoice(
    val key: String,
    val name: String,
    val here: StockSide,
    val there: StockSide,
    val empty: ChangeBody.BatchUsed?,
    val localIds: Set<String>,
    val peerIds: Set<String>,
    val once: String?,
)

internal class BarcodeChoice(val code: String, val here: Product, val there: Product) {
    val key = "barcode/$code"
}

internal class StockDecision(
    val review: StockReview,
    val answers: Map<String, String>,
    val result: HouseholdLog,
) {
    val stock: Map<String, StockSide>
    val changes: List<StockResult>

    init {
        val saved = mutableListOf<StockResult>()
        val byFood = result.inventory.activeBatches.groupBy { it.productId }
        val areas = result.inventory.storageAreas.associate { it.id to it.name }
        val dropped = review.codes.mapTo(HashSet()) { if (answers[it.key] == it.here.id) it.there.id else it.here.id }
        stock = review.choices.associate { choice ->
            val selected = answers[choice.key]
            val selectedSide = when (selected) {
                review.local.summary.digest -> choice.here
                review.peer.summary.digest -> choice.there
                else -> null
            }
            val replaced = when {
                selected == choice.once -> Replaced.ONCE
                selectedSide == choice.here -> Replaced.THERE
                selectedSide == choice.there -> Replaced.HERE
                else -> Replaced.BOTH
            }
            val product = result.inventory.product(choice.key)
            val name = product?.name ?: choice.name
            val actions = selectedSide?.actions ?: listOf(StockAction(checkNotNull(choice.empty)))
            val outcome = StockSide(product, byFood[choice.key].orEmpty(), actions, areas)
            val includesOther = selectedSide != null && !selectedSide.sameStock(outcome, choice.key in dropped)
            saved += StockResult(name, replaced, includesOther = includesOther)
            choice.key to outcome
        }
        for (code in review.codes) {
            val here = answers[code.key] == code.here.id
            val keep = if (here) code.here else code.there
            val remove = if (here) code.there else code.here
            saved += StockResult(
                result.inventory.product(keep.id)?.name ?: keep.name, Replaced.BARCODE,
                result.inventory.product(remove.id)?.name ?: remove.name, here,
            )
        }
        changes = saved
    }
}

internal class StockReview private constructor(
    val local: HouseholdLog,
    val peer: HouseholdLog,
    val choices: List<StockChoice>,
    val codes: List<BarcodeChoice>,
    private val edits: StockEdits,
) {
    suspend fun preview(answers: Map<String, String>): StockDecision {
        val selections = answers.toMap()
        requireLog(selections.size == choices.size + codes.size)
        val reject = HashSet<String>()
        val used = mutableListOf<ChangeBody.BatchUsed>()
        for (choice in choices) {
            when (selections[choice.key]) {
                local.summary.digest -> reject += choice.peerIds
                peer.summary.digest -> reject += choice.localIds
                EMPTY -> {
                    used += choice.empty ?: throw LogConflict(Conflict.INVALID)
                    reject += choice.localIds
                    reject += choice.peerIds
                }
                else -> throw LogConflict(Conflict.INVALID)
            }
        }
        val result = edits.resolve(this, selections, reject, used)
        return StockDecision(this, selections, result)
    }

    fun matches(other: StockReview) = local.summary == other.local.summary && peer.summary == other.peer.summary

    companion object {
        const val EMPTY = "empty"

        suspend fun create(
            local: HouseholdLog,
            peer: HouseholdLog,
            common: Set<String>,
            combined: List<Change>,
            overlap: StockOverlap,
        ): StockReview? {
            val edits = StockEdits(common, combined)
            val one = edits.changed(local)
            val two = edits.changed(peer)
            val localStock = local.inventory.activeBatches.groupBy { it.productId }
            val peerStock = peer.inventory.activeBatches.groupBy { it.productId }
            val hereAreas = local.inventory.storageAreas.associate { it.id to it.name }
            val thereAreas = peer.inventory.storageAreas.associate { it.id to it.name }
            val batches = overlap.batches
            for ((part, source) in BatchSplits.sources(combined)) {
                if (source in batches && BatchSplits.PART + part !in common) batches += part
            }
            val keys = overlap.foods.toMutableSet()
            for (id in batches) keys += edits.owners[id] ?: return null
            val names = mutableMapOf<String, String>()
            for (change in combined) {
                val product = (change.body as? ChangeBody.ProductSaved)?.product ?: continue
                if (product.id in keys) names[product.id] = product.name
            }
            val choices = mutableListOf<StockChoice>()
            for (id in keys.sorted()) {
                currentCoroutineContext().ensureActive()
                val here = local.inventory.product(id)
                val there = peer.inventory.product(id)
                val full = here == null || there == null || here.unit != there.unit
                val a = one[id].orEmpty()
                val b = two[id].orEmpty()
                val bothSaved = a.any { it.body is ChangeBody.ProductSaved } && b.any { it.body is ChangeBody.ProductSaved }
                fun involved(actions: List<Change>) = actions.filter {
                    val body = edits.target(it).body
                    full || body.batchIdOrNull() in batches || bothSaved && body is ChangeBody.ProductSaved
                }
                var left = involved(a)
                var right = involved(b)
                if (left.isEmpty() || right.isEmpty()) {
                    left = a
                    right = b
                }
                if (left.isEmpty() || right.isEmpty()) return null
                val first = StockSide(here, localStock[id].orEmpty(), edits.describe(left), hereAreas)
                val second = StockSide(there, peerStock[id].orEmpty(), edits.describe(right), thereAreas)
                val once = if (sameActions(left, right) && first.sameStock(second)) {
                    minOf(local.summary.digest, peer.summary.digest)
                } else null
                val empty = empties(left, right, local.inventory, peer.inventory)
                choices += StockChoice(
                    id, here?.name ?: there?.name ?: names[id] ?: return null,
                    first, second, empty, left.mapTo(HashSet()) { it.id }, right.mapTo(HashSet()) { it.id }, once,
                )
            }
            val codes = duplicateCodes(local.inventory, peer.inventory)
            if (choices.isEmpty() && codes.isEmpty()) return null
            return StockReview(local, peer, choices, codes, edits)
        }

        private fun sameActions(first: List<Change>, second: List<Change>) =
            first.size == second.size && first.indices.all { i ->
                val a = first[i]
                val b = second[i]
                val left = a.body
                val right = b.body
                left == right || left is ChangeBody.BatchAdded && right is ChangeBody.BatchAdded &&
                    a.id.startsWith(BatchSplits.PART) && b.id.startsWith(BatchSplits.PART) &&
                    left.batch.copy(id = right.batch.id) == right.batch
            }

        private fun empties(left: List<Change>, right: List<Change>, one: Inventory, two: Inventory): ChangeBody.BatchUsed? {
            val a = left.singleOrNull()?.body as? ChangeBody.BatchUsed ?: return null
            val b = right.singleOrNull()?.body as? ChangeBody.BatchUsed ?: return null
            if (a.batchId != b.batchId || a.date != b.date) return null
            val total = (one.batch(a.batchId)?.quantity ?: return null) + a.quantity
            if (total != (two.batch(a.batchId)?.quantity ?: return null) + b.quantity || a.quantity + b.quantity <= total) return null
            return a.copy(quantity = total)
        }

        private fun duplicateCodes(local: Inventory, peer: Inventory): List<BarcodeChoice> {
            val known = HashMap<String, Product>()
            for (food in local.products) food.barcode?.let(Barcodes::normalize)?.let { known[it] = food }
            return peer.products.mapNotNull { food ->
                val code = food.barcode?.let(Barcodes::normalize) ?: return@mapNotNull null
                val owner = known[code] ?: return@mapNotNull null
                if (owner.id == food.id) null else BarcodeChoice(code, owner, food)
            }.sortedBy { it.key }
        }
    }
}
