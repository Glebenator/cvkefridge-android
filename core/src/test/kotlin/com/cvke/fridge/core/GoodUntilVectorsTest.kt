package com.cvke.fridge.core

import com.cvke.fridge.core.SpecFiles.batch
import com.cvke.fridge.core.SpecFiles.dateAt
import com.cvke.fridge.core.SpecFiles.json
import com.cvke.fridge.core.SpecFiles.kindAt
import com.cvke.fridge.core.SpecFiles.list
import com.cvke.fridge.core.SpecFiles.long
import com.cvke.fridge.core.SpecFiles.product
import com.cvke.fridge.core.SpecFiles.storageArea
import com.cvke.fridge.core.SpecFiles.str
import com.cvke.fridge.core.SpecFiles.obj
import kotlinx.serialization.json.JsonObject
import org.junit.Test

class GoodUntilVectorsTest {
    private val file = "good-until.json"

    // The vector file has its own table of foods, in the format of foods.json.
    private val foods = FoodTable.decode(SpecFiles.text("vectors/$file"))

    private fun dates(case: JsonObject) =
        GoodUntilDates(foods, case.list("products").map { it.product() }, case.list("storageAreas").map { it.storageArea() })

    @Test
    fun theGoodUntilDateOfABatch() {
        for (case in SpecFiles.cases(file)) {
            val goodUntil = GoodUntil.of(case.obj("batch").batch(), case.obj("product").product(), case.kindAt("storageKind"), foods)
            val left = Freshness.daysLeft(case.dateAt("today"), goodUntil?.date)
            SpecFiles.check(
                file,
                case,
                json(
                    "date" to goodUntil?.date?.text,
                    "source" to goodUntil?.source?.key,
                    "daysLeft" to left,
                    "freshness" to Freshness.of(left).key,
                ),
            )
        }
    }

    @Test
    fun theUseFirstOrderWithOpenedBatches() {
        for (case in SpecFiles.cases(file, "order")) {
            val order = UseFirst.order(case.list("batches").map { it.batch() }, dates(case)::of)
            SpecFiles.check(file, case, json("order" to order.map { it.id }))
        }
    }

    @Test
    fun thePlanOfAUseWithOpenedBatches() {
        for (case in SpecFiles.cases(file, "plan")) {
            val batches = case.list("batches").map { it.batch() }
            val plan = UseFirst.plan(batches, case.str("productId"), case.long("quantity"), dates(case)::of)
            val takes = plan.takes.map { json("batchId" to it.batchId, "quantity" to it.quantity) }
            SpecFiles.check(file, case, json("takes" to takes, "shortfall" to plan.shortfall))
        }
    }
}
