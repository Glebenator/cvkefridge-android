package com.cvke.fridge.core

import com.cvke.fridge.core.SpecFiles.batch
import com.cvke.fridge.core.SpecFiles.dateAt
import com.cvke.fridge.core.SpecFiles.json
import com.cvke.fridge.core.SpecFiles.kindAt
import com.cvke.fridge.core.SpecFiles.obj
import com.cvke.fridge.core.SpecFiles.product
import org.junit.Test

class FreezeCheckVectorsTest {
    private val file = "freeze-check.json"

    // The vector file has its own table of foods, in the format of foods.json.
    private val foods = FoodTable.decode(SpecFiles.text("vectors/$file"))

    @Test
    fun theMoveToAFreezerIsPermittedOrTheReasonWhenItIsNot() {
        for (case in SpecFiles.cases(file)) {
            val check = FreezeCheck.of(
                product = case.obj("product").product(),
                batch = case.obj("batch").batch(),
                kind = case.kindAt("storageKind"),
                today = case.dateAt("today"),
                foods = foods,
            )
            SpecFiles.check(file, case, json("permitted" to check.isPermitted, "reason" to check.reason?.key))
        }
    }
}
