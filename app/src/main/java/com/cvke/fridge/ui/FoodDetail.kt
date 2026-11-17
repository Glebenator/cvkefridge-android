package com.cvke.fridge.ui

import com.cvke.fridge.core.BeforeDateTips
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Freshness
import com.cvke.fridge.core.GoodUntil
import com.cvke.fridge.core.GoodUntilSource
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.LaterDateOffer
import com.cvke.fridge.core.NoOfferReason
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.UseFirst

/**
 * One active batch on the screen of a food.
 *
 * @property quantity In thousandths.
 * @property expiry The expiry date of the batch, with its date type. "Still good?" moves it.
 * @property goodUntil The good-until date and its source (rule 5.2 of the shared specification). The days left and
 *   the freshness come from it.
 * @property openedDate The opened date, or null for a batch that is not opened.
 * @property openedDays The opened days of the food of the product for the storage kind of the storage area of the
 *   batch, or null when the table of foods has none.
 * @property offer If the screen can show the later-date offer "Still good?" (rule 9), or the reason for no offer.
 */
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
) {
    /**
     * The expiry date, when the screen shows it below a good-until date that is a different date: the good-until date
     * comes from the opened date, and the batch has an expiry date. The person then sees why the date moved. It is null
     * when the good-until date is the expiry date.
     */
    val expiryBelowGoodUntil: ExpiryDate?
        get() = expiry?.takeIf { goodUntil?.source == GoodUntilSource.OPENED }

    /**
     * True when the batch is opened, and the table of foods has no opened days for its food in the storage kind of its
     * storage area. The opened date then gives no date, and the screen says that the estimate is missing.
     */
    val openedWithNoEstimate: Boolean
        get() = openedDate != null && openedDays == null

    /**
     * Why a batch that is expiring or expired has no "Still good?", or null: for a batch with the offer, and for a
     * batch that is not expiring and not expired. The screen says the reason in one line.
     */
    val noOfferReason: NoOfferReason?
        get() = offer.reason?.takeIf { it != NoOfferReason.NOT_DUE }

    /**
     * The actions that the screen has below the reason for no offer. An expired batch has "Thrown away". A batch with
     * a date from its opened date has "Edit batch": the edit form is the place where the person corrects or removes
     * the opened date (ADR 0013 in the cvkefridge repository).
     */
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

/** An action below the reason for no later-date offer. Each one is an action that the menu of the batch has also. */
enum class NoOfferAction { EDIT, THROWN_AWAY }

/**
 * A before-date tip on the screen of a food (rule 10 of the shared specification).
 *
 * @property text The words of the source, as they are in the table.
 * @property sourceName The name of the source.
 */
data class TipLine(val id: String, val text: String, val sourceName: String)

/**
 * What the screen of a food shows: the product, and its active batches in the use-first order.
 *
 * @property total The sum of the batches, in thousandths.
 * @property tips The before-date tips of the expiring batches, in the order of the table. A tip that two batches give
 *   is in the list one time. An expired batch gives no tip.
 * @property tipsAttribution The statement that the licences of the sources of the tips ask for, or null.
 */
data class FoodDetail(
    val product: Product,
    val batches: List<BatchLine>,
    val total: Long,
    val tips: List<TipLine> = emptyList(),
    val tipsAttribution: String? = null,
) {
    companion object {
        /**
         * The detail of the product for the date [today], or null when the product is not in the inventory. [foods]
         * gives the opened days for the good-until date and the after-date class for the later-date offer. [tips] is
         * the table of the before-date tips.
         */
        fun of(inventory: Inventory, productId: String, today: CalendarDate, foods: FoodTable, tips: BeforeDateTips): FoodDetail? {
            val product = inventory.products.firstOrNull { it.id == productId } ?: return null
            val areas = inventory.storageAreas.associateBy { it.id }
            val dates = inventory.goodUntilDates(foods)
            // A batch is on a screen only with its storage area, as on My Fridge.
            val batches = UseFirst.order(inventory.batches.filter { it.productId == productId && it.storageAreaId in areas }, dates::of)
            val shown = batches.flatMap { batch -> tips.of(product, batch, areas.getValue(batch.storageAreaId).kind, today, foods) }.toSet()
            return FoodDetail(
                product = product,
                batches = batches.map { batch ->
                    val area = areas.getValue(batch.storageAreaId)
                    val goodUntil = dates.of(batch)
                    val daysLeft = Freshness.daysLeft(today, goodUntil?.date)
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
                        offer = LaterDateOffer.of(product, batch, area.kind, today, foods),
                    )
                },
                total = batches.sumOf { it.quantity },
                // The order of the table, also when the second batch gives a tip that the first batch does not give.
                tips = tips.tips.filter { it in shown }.map { TipLine(it.id, it.text, tips.source(it).name) },
                tipsAttribution = tips.attribution,
            )
        }
    }
}
