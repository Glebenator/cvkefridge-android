package com.cvke.fridge.lookup

import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Product
import com.cvke.fridge.core.StorageHints
import com.cvke.fridge.inventory.DateKind
import com.cvke.fridge.inventory.StorageTexts
import kotlinx.serialization.Serializable

/** Where the values of a scan come from. */
@Serializable
enum class ScanSource {
    /** Open Food Facts had the product. */
    FOUND,

    /** Open Food Facts has no product with a name for the barcode. */
    NOT_FOUND,

    /** The lookup failed, and the person adds the food by hand. The barcode stays. */
    NOT_LOOKED_UP,

    /** The lookup pause was on, so the app sent no lookup ([ProductLookup]). The person adds the food by hand. */
    LOOKUP_PAUSED,

    /** A product in the inventory has the barcode. The app did not use the network. */
    IN_INVENTORY,
}

/**
 * What a scan gives the add form. The back stack keeps it, so it has only text and numbers.
 *
 * @property barcode The barcode in the form of [Barcodes].
 * @property name The name for the inventory, or empty.
 * @property category The key of the category, or null for the start value of the form.
 * @property foodId The food of the table of foods that gives the expiry estimate, or null.
 * @property choices The foods that the words of the product fit equally, by identifier, in the order of the table, or
 *   an empty list ([FoodChoice.Forms]). The scan then has no food: the add form shows these foods, and the person
 *   selects one.
 * @property quantity The quantity of the package in thousandths, or null for the start value of the form.
 * @property unit The key of the unit of [quantity], or null.
 * @property storageKind The key of the storage kind of the storage hint of the product, or null.
 * @property storageText The storage text of the product in the form that the app saves ([StorageTexts]), or null.
 * @property printedDate The printed date of a GS1 2D barcode, as the text of a [CalendarDate], or null.
 * @property printedDateKind The kind of [printedDate]: best before (AI 15) or expiration (AI 17). Its date type goes
 *   into the add form with the date ([DateKind.dateType]).
 * @property tags The category tags of the product on Open Food Facts. The add form keeps them, so that the same tags
 *   give the food when the person changes the name ([FoodMatch.find]).
 */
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
    val tags: List<String> = emptyList(),
    val choices: List<String> = emptyList(),
) {
    /** The scan with the printed date of the barcode that the camera read. */
    fun withDate(code: ScannedCode?): Scanned =
        if (code?.date == null) this else copy(printedDate = code.date.text, printedDateKind = code.dateKind)
}

/**
 * One read of the scanner: the barcode in the form of [Barcodes], and the printed date of a GS1 2D barcode ([Gs1]), or
 * null.
 */
data class ScannedCode(val barcode: String, val date: CalendarDate? = null, val dateKind: DateKind? = null) {
    /** The text that tells one read from another read, for [com.cvke.fridge.scan.ScanDebouncer]. */
    val key: String get() = listOfNotNull(barcode, date?.text, dateKind?.name).joinToString(" ")
}

/** Makes the values of the add form from a scan. */
object ScannedFoods {
    /**
     * The values for a product that Open Food Facts found: the name ([ProductNames]), the category of the tags
     * ([ProductCategories]), the food that the words of the name and of the tags identify among the foods that the
     * tags permit ([FoodMatch]), and the quantity of the package when it is reliable ([PackQuantity]). When the
     * words fit several forms of a food and select none, the scan has no food, and it has the forms as its choices
     * ([Scanned.choices]). With no category from the tags, the category is the category of the food, which a
     * specific tag can give ("en:tofu"). With no category and no food from the tags, there is no category and no
     * food. A product with no tags gets no food from its name: the name can give choices only. The storage kind is
     * the storage hint of the storage text and the tags of the product ([StorageHints]). The scan keeps the tags.
     */
    fun found(barcode: String, product: LookedUpProduct, foods: FoodTable, hints: StorageHints): Scanned {
        val tagCategory = ProductCategories.of(product.categories)
        val choice = FoodMatch.find(product.name, product.categories, foods)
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
            tags = product.categories,
            choices = choice.forms.map { it.id },
        )
    }

    /**
     * The product in the inventory with the barcode, or null. A product with an ended batch is also in the inventory:
     * the person can add a new batch to it. A barcode in storage that is not in the form of [Barcodes] is compared in
     * that form.
     */
    fun productWithBarcode(products: List<Product>, barcode: String): Product? =
        products.firstOrNull { product -> product.barcode?.let { (Barcodes.normalize(it) ?: it) == barcode } == true }
}
