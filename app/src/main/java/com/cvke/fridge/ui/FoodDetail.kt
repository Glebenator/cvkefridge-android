// Prepare batch details, dates and available actions for a product.
package com.cvke.fridge.ui

import com.cvke.fridge.core.BeforeDateTips
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.FreezeCheck
import com.cvke.fridge.core.Freshness
import com.cvke.fridge.core.GoodUntil
import com.cvke.fridge.core.GoodUntilSource
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.LaterDateOffer
import com.cvke.fridge.core.NoOfferReason
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.core.UseFirst

data class BatchLine(
    val id: String,
    val quantity: Long,
    val areaName: String,
    val dateAdded: CalendarDate,
    val expiry: ExpiryDate?,
    val goodUntil: GoodUntil?,
    val daysLeft: Int?,
    val freshness: Freshness,
    val openedDate: CalendarDate? = null,
    val openedDays: Int? = null,
    val offer: LaterDateOffer = LaterDateOffer(NoOfferReason.NOT_DUE),
    val frozenDate: CalendarDate? = null,
    val thawedDate: CalendarDate? = null,
    val freezeTargets: List<MoveTarget> = emptyList(),
    val thawTargets: List<MoveTarget> = emptyList(),
    val frozenWithDefaultDays: Boolean = false,
    val canChangeFrozenDate: Boolean = false,
) {
    val expiryBelowGoodUntil: ExpiryDate?
        get() = expiry?.takeIf {
            when (goodUntil?.source) {
                GoodUntilSource.OPENED -> true
                GoodUntilSource.FROZEN, GoodUntilSource.THAWED -> it.source == ExpirySource.PRINTED
                else -> false
            }
        }

    val openedWithNoEstimate: Boolean
        get() = openedDate != null && openedDays == null

    val noOfferReason: NoOfferReason?
        get() = offer.reason?.takeIf { it != NoOfferReason.NOT_DUE }

    val noOfferActions: List<NoOfferAction>
        get() = if (noOfferReason == null) {
            emptyList()
        } else {
            listOfNotNull(
                NoOfferAction.EDIT.takeIf { offer.reason == NoOfferReason.OPENED },
                NoOfferAction.THROWN_AWAY.takeIf { freshness == Freshness.EXPIRED },
            )
        }
}

enum class NoOfferAction { EDIT, THROWN_AWAY }

data class MoveTarget(val areaId: String, val name: String)

data class TipLine(val id: String, val text: String, val sourceName: String)

data class FoodDetail(
    val product: Product,
    val batches: List<BatchLine>,
    val total: Long,
    val tips: List<TipLine> = emptyList(),
    val tipsAttribution: String? = null,
) {
    companion object {
        fun of(inventory: Inventory, productId: String, today: CalendarDate, foods: FoodTable, tips: BeforeDateTips): FoodDetail? {
            val product = inventory.product(productId) ?: return null
            val areas = inventory.storageAreas.associateBy { it.id }
            val dates = inventory.goodUntilDates(foods)
            val targets = inventory.storageAreas.sortedWith(
                compareBy<StorageArea> { !it.fixed }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.id },
            )
            val freezers = targets.filter { it.kind == StorageKind.FREEZER }.map { MoveTarget(it.id, it.name) }
            val fridges = targets.filter { it.kind == StorageKind.FRIDGE }.map { MoveTarget(it.id, it.name) }
            val activeForProduct = inventory.activeBatches.filter { it.productId == productId && it.storageAreaId in areas }
            val batches = UseFirst.order(activeForProduct, dates::of)
            val shown = batches.flatMap { batch -> tips.of(product, batch, areas.getValue(batch.storageAreaId).kind, today, foods) }.toSet()
            return FoodDetail(
                product = product,
                batches = batches.map { batch ->
                    val area = areas.getValue(batch.storageAreaId)
                    val goodUntil = dates.of(batch)
                    val daysLeft = Freshness.daysLeft(today, goodUntil?.date)
                    val offer = LaterDateOffer.of(product, batch, area.kind, today, foods)
                    val frozenOrChosen = goodUntil?.source == GoodUntilSource.FROZEN || goodUntil?.source == GoodUntilSource.CHOSEN
                    BatchLine(
                        id = batch.id,
                        quantity = batch.quantity,
                        areaName = area.name,
                        dateAdded = batch.dateAdded,
                        expiry = batch.expiry,
                        goodUntil = goodUntil,
                        daysLeft = daysLeft,
                        freshness = Freshness.of(daysLeft),
                        openedDate = batch.openedDate,
                        openedDays = dates.openedDays(batch),
                        offer = offer,
                        frozenDate = batch.frozenDate,
                        thawedDate = batch.thawedDate,
                        freezeTargets = freezers.takeIf { FreezeCheck.of(product, batch, area.kind, today, foods).isPermitted }.orEmpty(),
                        thawTargets = fridges.takeIf { area.kind == StorageKind.FREEZER }.orEmpty(),
                        frozenWithDefaultDays = goodUntil?.source == GoodUntilSource.FROZEN && dates.freezerDays(batch) == null,
                        canChangeFrozenDate = area.kind == StorageKind.FREEZER && frozenOrChosen && !offer.isOffered,
                    )
                },
                total = batches.sumOf { it.quantity },
                tips = tips.tips.filter { it in shown }.map { TipLine(it.id, it.text, tips.source(it).name) },
                tipsAttribution = tips.attribution,
            )
        }
    }
}
