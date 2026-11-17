package com.cvke.fridge.core

import com.cvke.fridge.core.SpecFiles.batch
import com.cvke.fridge.core.SpecFiles.dateAt
import com.cvke.fridge.core.SpecFiles.json
import com.cvke.fridge.core.SpecFiles.kindAt
import com.cvke.fridge.core.SpecFiles.obj
import com.cvke.fridge.core.SpecFiles.product
import org.junit.Test

class LaterDateOfferVectorsTest {
    private val file = "later-date-offer.json"

    // The vector file has its own table of foods, in the format of foods.json.
    private val foods = FoodTable.decode(SpecFiles.text("vectors/$file"))

    @Test
    fun theAfterDateClassOfAProduct() {
        for (case in SpecFiles.cases(file, "classes")) {
            val afterDate = LaterDateOffer.afterDateClass(case.obj("product").product(), foods)
            SpecFiles.check(file, case, json("afterDate" to afterDate.key))
        }
    }

    @Test
    fun theOfferOrTheReasonForNoOffer() {
        for (case in SpecFiles.cases(file)) {
            val offer = LaterDateOffer.of(
                product = case.obj("product").product(),
                batch = case.obj("batch").batch(),
                kind = case.kindAt("storageKind"),
                today = case.dateAt("today"),
                foods = foods,
            )
            SpecFiles.check(file, case, json("offer" to offer.isOffered, "reason" to offer.reason?.key))
        }
    }
}
