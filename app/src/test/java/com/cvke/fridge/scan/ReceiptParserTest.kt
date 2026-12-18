// Check receipt lines, amounts, reversals and text that must stay out of the inventory.
package com.cvke.fridge.scan

import com.cvke.fridge.core.MeasureUnit
import java.util.concurrent.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiptParserTest {
    private fun read(vararg lines: String) = ReceiptParser.read(lines.toList())

    @Test
    fun separateOcrColumnsJoinOnThePrintedRowAndKeepAdjustmentSigns() {
        val boxes = listOf(
            RecognizedBox("$3.29", 190, 13, 230, 29),
            RecognizedBox("$1.25", 190, 43, 230, 59),
            RecognizedBox("1.25", 190, 70, 230, 86),
            RecognizedBox("VOID", 6, 69, 46, 85),
            RecognizedBox("-", 180, 75, 186, 81),
            RecognizedBox("CORN", 52, 69, 93, 85),
            RecognizedBox("RICE", 8, 10, 55, 26),
            RecognizedBox("CORN", 8, 40, 55, 56),
        )
        val rows = receiptRows(boxes)
        assertEquals(listOf("RICE $3.29", "CORN $1.25", "VOID CORN - 1.25"), rows)
        assertEquals(listOf(ReceiptItem("Rice")), ReceiptParser.read(rows))
    }

    @Test
    fun smallPriceColumnOffsetsKeepTheWeightWithItsFood() {
        val rows = listOf(
            "LEMON" to "0.99", "BEETS" to "", "0.625 kg @ 2.00/kg" to "1.25",
            "PARSLEY" to "1.80", "RICE" to "4.29", "VOID RICE" to "4.29-", "TOTAL" to "4.04",
        )
        val expected = listOf(ReceiptItem("Lemon"), ReceiptItem("Beets", 625, MeasureUnit.KG), ReceiptItem("Parsley"))
        for (offset in -12..12) {
            val boxes = rows.flatMapIndexed { index, (name, price) ->
                val top = 80 + index * 32
                listOf(
                    RecognizedBox(name, 0, top, 200, top + 20),
                    RecognizedBox(price, 470, top + offset, 530, top + offset + 20),
                )
            }.reversed()
            assertEquals(expected, ReceiptParser.read(receiptRows(boxes)))
            val tilted = boxes.map { box ->
                val shift = (box.centerX * 0.06f).toInt()
                box.copy(top = box.top + shift, bottom = box.bottom + shift)
            }
            assertEquals(expected, ReceiptParser.read(receiptRows(tilted, slope = 0.06f)))
        }
    }

    @Test
    fun separatePricesAndTaxFlagsDoNotBecomeFoodOrQuantities() {
        val found = read(
            "CENTRAL GROCERY", "125 FIRST AVE", "TILL 4", "2026-11-27 16:53", "000620385747 BUTTER   $ 4.20 F",
            "BROWN EGGS 12CT", "$5.39", "GREEN   BEANS", "2,79", "TOMATO SOUP 3.99T", "ONIONS     .79",
            "GST 5%  0.41", "HST  0.00", "TIP  1.00", "SUB TOTAL    17.57", "ADVERTISED SPECIAL 1.99",
        )
        assertEquals(listOf("Butter", "Brown eggs 12CT", "Green beans", "Tomato soup", "Onions").map(::ReceiptItem), found)
    }

    @Test
    fun metricWeightsNeedAnExplicitWeightLineOrRateAndPoundsNeedReview() {
        val found = read(
            "4011 BANANAS F", "0.858 kg @ $1.39/kg   1.19",
            "4140 APPLES", "1,25 kg", "$3.61",
            "KALE   300 g x 0.01/g 3.00",
            "RED PEPPERS   5.12", "1.240 LB @ 4.13/LB",
            "PEACHES", ".935 kg", "@ $3.50/kg", "3.27",
            "RICE 2 KG   6.79", "POTATOES 5 LB   4.50", "ONIO", "0.65 kg @",
        )
        assertEquals(
            listOf(
                ReceiptItem("Bananas", 858, MeasureUnit.KG),
                ReceiptItem("Apples", 1250, MeasureUnit.KG),
                ReceiptItem("Kale", 300000, MeasureUnit.G),
                ReceiptItem("Red peppers", checkQuantity = true),
                ReceiptItem("Peaches", 935, MeasureUnit.KG),
                ReceiptItem("Rice 2 kg"),
                ReceiptItem("Potatoes 5 lb"),
            ),
            found,
        )
    }

    @Test
    fun uncertainWeightsNeedAnAmountAndDoNotCancelAnOrdinaryPurchase() {
        val found = read(
            "BEETS", "2.57", "0.643 kg @ 3.99/kg", "PARSLEY 1.79",
            "PLUMS 2.99", "0.735 kg @", "2 X ONIONS 2.25", "0.75 kg @ 3.00/kg",
            "LEMONS 0.99", "LEMONS 3 @ 0.99 2.49", "VOID LEMONS 0.99-",
            "4011 BANANAS F", "0.800 kg @ 1.50/kg 1.20", "VOID 4011 BANANAS F", "0.800 kg @ 1.50/kg 1.20",
        )
        assertEquals(
            listOf(
                ReceiptItem("Beets", checkQuantity = true), ReceiptItem("Parsley"), ReceiptItem("Plums", checkQuantity = true),
                ReceiptItem("Onions", checkQuantity = true), ReceiptItem("Lemons", checkQuantity = true),
            ),
            found,
        )
    }

    @Test
    fun onlyAnExplicitPurchaseCountChangesTheQuantity() {
        val found = read(
            "2 X LEMONS   1.50", "QTY: 3 BAGUETTE  7.50", "PLUMS 4 @ $1.20 4.80", "BREAD 3 x 1.75 4.99",
            "MILK 2% 4L  5.00", "SODA 6 X 355ML  6.99", "12 PACK SODA 355ML 8.99 T",
            "BEEF 2 FOR $9.00  9.00", "2 FOR 5.00", "SAVE 1.00-", "YOGURT COUPON -1.00", "BUY ONE GET ONE 0.99",
            "CHEESE  2/$5.00", "2 @ 3.25", "OATS 6.50", "2 x 1.50 3.00", "GARLIC",
        )
        assertEquals(
            listOf(
                ReceiptItem("Lemons", 2000), ReceiptItem("Baguette", 3000), ReceiptItem("Plums", 4000),
                ReceiptItem("Bread", checkQuantity = true), ReceiptItem("Milk 2% 4L"), ReceiptItem("Soda 6 x 355ML"),
                ReceiptItem("12 pack soda 355ML"), ReceiptItem("Beef", checkQuantity = true), ReceiptItem("Oats"),
                ReceiptItem("Garlic", checkQuantity = true),
            ),
            found,
        )
    }

    @Test
    fun voidAndRefundCancelOneMatchingPurchaseAndDiscountsDoNot() {
        val found = read(
            "CORN  4.99", "CORN  4.99", "VOID CORN -4.99", "BASIL  $3.00", "VOIDED BASIL $3.00-",
            "SPINACH   2.75", "SPINACH DISCOUNT  -0.50", "COUPON  0.25-", "BEANS  2.50", "REFUND BEANS -2.50",
            "REFUND -1.25", "BOTTLE DEPOSIT 0.20", "ENV FEE 0.12", "SHOPPING BAG 0.15",
        )
        assertEquals(listOf(ReceiptItem("Corn"), ReceiptItem("Spinach")), found)
    }

    @Test
    fun reversalsMatchTheQuantityAndUnitOfThePurchase() {
        val found = read(
            "2 X PEPPERS  5.00", "PEPPERS   2.50", "VOID 2 X PEPPERS 5.00-",
            "APPLES 3 @ 1.25 3.75", "APPLES 4 @ 1.25 5.00", "RETURN APPLES 3 @ 1.25 -$3.75",
            "PEARS 0.320 kg @ 3.00/kg 0.96", "PEARS  3.00", "VOID PEARS 0.320 kg @ 3.00/kg -0.96",
            "TEA BAGS 40CT  4.00", "WAS 5.00", "YOU EARNED 0.25", "BOTTLE DEP 0.30", "CHECKING 9.50",
        )
        assertEquals(listOf(ReceiptItem("Peppers"), ReceiptItem("Apples", 4000), ReceiptItem("Pears"), ReceiptItem("Tea bags 40CT")), found)
    }

    @Test
    fun paymentDetailsWithoutATotalLineNeverBecomeItems() {
        val found = read(
            "FARM SHOP #848", "CASHIER ANN  4.99", "11/27/26 8:03 pm", "BUTTER $7.00", "EBT FOOD STAMPS  1.25",
            "EBT FS BALANCE  175.50", "SNAP $5.75", "LOYALTY MEMBER 1234567", "REDEEMED 3.50", "MC  7.00", "INTERAC 7.00",
            "VISA ******1234 7.00", "CARD SALE", "7.00", "CREDIT    7.00", "REF 00134328", "AMEX 7.00", "TIP 15% 2.00",
            "ACCOUNT 1234 5678 9123 4567", "PHONE 555-0101", "shop@example.org 4.99", "1234 5678 9012 3456", "$100.00",
        )
        assertEquals(listOf(ReceiptItem("Butter")), found)
    }

    @Test
    fun noPricedFoodGivesNoReview() {
        assertTrue(read().isEmpty())
        assertTrue(read(" ", "0.00", "99.00", "-1.29", "???", "1,254.75", "QTY 2 5 X 2.99 14.95", "ABC".repeat(150)).isEmpty())
        assertTrue(read("RESTAURANT", "Table 4", "Server Jane", "Check 32.15", "Tip $5.00", "T O T A L 37.15").isEmpty())
        assertTrue(read("TILL REPORT", "Cash received $325.00", "Revenue 1100.00", "Card 775.00", "TAX 53.31").isEmpty())
        assertTrue(read("SHOP", "STORE 49", "2026-12-25", "09:00", "123 HIGH STREET", "TEL 123-555-0100", "GST $1.00").isEmpty())
    }

    @Test
    fun textColumnsKeepNamesInOrderWithoutGuessingAPriceOrExpandingALabel() {
        val found = read("TILL 24", "ATL SALMON", "RED KALE", "TOTAL 3.00")
        assertTrue(found.isEmpty())
        val columns = read("STORE 24", "ATL SALMON", "RED KALE", "PLAIN TOTAL 2% YOGURT", "4.59", "3.50", "5.00", "TOTAL 13.09")
        assertEquals(listOf("Atl salmon", "Red kale", "Plain total 2% yogurt").map(::ReceiptItem), columns)
    }

    @Test
    fun columnHeadingsAndWordCommasKeepOnlyThePricedNames() {
        val found = read(
            "DEPARTMENT", "PRODUCT DESCRIPTION", "PEPPER, RED", "CHEDDAR, MILD", "TOMATO SOUP",
            "2.49", "3.29", "1.99", "VISA, CREDIT 7.77", "LOYALTY, REWARD 0.25", "TOTAL 7.77",
        )
        assertEquals(listOf("Pepper, red", "Cheddar, mild", "Tomato soup").map(::ReceiptItem), found)
        assertEquals(listOf(ReceiptItem("Carrots")), read("PRODUCTS", "APPLES", "PEARS", "CARROTS", "1.50", "2.20"))
        assertTrue(read("DESCRIPTION 2.00", "ITEM NAME 1.50", "SALT, 42.90 2.50", "TENDER, CASH 4.00").isEmpty())
    }

    @Test
    fun longReadsPreserveEveryPurchaseAndCanBeCancelled() {
        val input = List(400) { "BREAD   4.99" } + "TOTAL 1996.00"
        assertEquals(List(400) { ReceiptItem("Bread") }, ReceiptParser.read(input))
        var remaining = 10
        assertThrows(CancellationException::class.java) {
            ReceiptParser.read(input) { if (--remaining == 0) throw CancellationException() }
        }
    }

    @Test
    fun repeatedVoidsApplyToEarlierPurchasesOnly() {
        val rows = List(180) { "MANGO  1.29" } + List(540) { "CORN   0.45" } +
            List(181) { "VOID MANGO  -1.29" } + "MANGO  1.29"
        assertEquals(List(540) { ReceiptItem("Corn") } + ReceiptItem("Mango"), ReceiptParser.read(rows))
    }
}
