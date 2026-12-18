// Keep the scan values and the possible food forms for the add form.
package com.cvke.fridge.lookup

import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageHints
import com.cvke.fridge.inventory.DateKind
import com.cvke.fridge.inventory.Names
import com.cvke.fridge.inventory.StorageTexts
import kotlinx.serialization.Serializable

@Serializable
enum class ScanSource {
    FOUND,
    NOT_FOUND,
    NOT_LOOKED_UP,
    LOOKUP_PAUSED,
    IN_INVENTORY,
}

@Serializable
data class Scanned(
    val barcode: String,
    val source: ScanSource,
    val name: String = "",
    val category: String? = null,
    val foodId: String? = null,
    val quantity: Long? = null,
    val unit: String? = null,
    val storageKind: String? = null,
    val storageText: String? = null,
    val printedDate: String? = null,
    val printedDateKind: DateKind? = null,
    val tags: List<String>? = emptyList(),
    val choices: List<String> = emptyList(),
    val pendingName: String? = null,
) {
    fun withDate(code: ScannedCode?): Scanned =
        if (code?.date == null) this else copy(printedDate = code.date.text, printedDateKind = code.dateKind)
}

data class ScannedCode(val barcode: String, val date: CalendarDate? = null, val dateKind: DateKind? = null) {
    val key: String get() = listOfNotNull(barcode, date?.text, dateKind?.name).joinToString(" ")
}

object ScannedFoods {
    fun found(
        barcode: String, product: LookedUpProduct, foods: FoodTable, hints: StorageHints, checkActive: () -> Unit = {},
    ): Scanned {
        val tagCategory = ProductCategories.of(product.categories)
        val choice = if (foods.foods.isEmpty()) FoodChoice.None else FoodMatch.find(product.name, product.categories, foods, checkActive)
        val food = choice.food
        val pack = product.quantity?.let(PackQuantity::parse)
        return Scanned(
            barcode = barcode,
            source = ScanSource.FOUND,
            name = ProductNames.of(product),
            category = (tagCategory ?: food?.category)?.key,
            foodId = food?.id,
            quantity = pack?.first,
            unit = pack?.second?.key,
            storageKind = hints.of(product.storageText, product.categories)?.kind?.key,
            storageText = StorageTexts.clean(product.storageText),
            tags = product.categories.takeIf(ProductCategories::canRetain),
            choices = choice.forms.map { it.id },
            pendingName = product.name.takeIf { foods.foods.isEmpty() && it.length <= Names.MAX_FOOD_LENGTH },
        )
    }

    private const val EAN_13_LENGTH = 13

    internal fun storedBarcode(code: String): String =
        if (code.length == EAN_13_LENGTH && code.all { it in '0'..'9' }) code else Barcodes.normalize(code) ?: code

    fun productWithBarcode(products: List<Product>, barcode: String): Product? =
        products.firstOrNull { it.barcode?.let(::storedBarcode) == barcode }
}
