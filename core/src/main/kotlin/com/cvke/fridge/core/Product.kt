package com.cvke.fridge.core

/**
 * The category of a product (rule 1). The first eight values come from the old app. ADR 0017 adds the five from
 * [GRAINS] to [MEALS]. The order is the order of the category menu and of the forms.
 *
 * The iOS file `CVKEFridgeCore/Sources/CVKEFridgeCore/Product.swift` must give the same results for the same input.
 *
 * @property key The text of the value in the shared specification.
 */
enum class Category(val key: String) {
    PRODUCE("produce"),
    DAIRY("dairy"),
    MEAT("meat"),
    CONDIMENT("condiment"),
    BEVERAGE("beverage"),
    BAKERY("bakery"),
    GRAINS("grains"),
    CANNED("canned"),
    BAKING("baking"),
    SNACKS("snacks"),
    MEALS("meals"),
    LEFTOVERS("leftovers"),
    OTHER("other");

    companion object {
        fun fromKey(key: String): Category? = when (key) {
            "produce" -> PRODUCE
            "dairy" -> DAIRY
            "meat" -> MEAT
            "condiment" -> CONDIMENT
            "beverage" -> BEVERAGE
            "bakery" -> BAKERY
            "grains" -> GRAINS
            "canned" -> CANNED
            "baking" -> BAKING
            "snacks" -> SNACKS
            "meals" -> MEALS
            "leftovers" -> LEFTOVERS
            "other" -> OTHER
            else -> null
        }
    }
}

/**
 * The unit of a product. The glossary calls it "unit". The code name is different to avoid the Kotlin type `Unit`.
 *
 * @property key The text of the value in the shared specification.
 */
enum class MeasureUnit(val key: String) {
    PCS("pcs"),
    G("g"),
    KG("kg"),
    ML("ml"),
    L("l"),
    PACK("pack"),
    BOTTLE("bottle"),
    SLICE("slice"),
    CUP("cup");

    companion object {
        fun fromKey(key: String): MeasureUnit? = when (key) {
            "pcs" -> PCS
            "g" -> G
            "kg" -> KG
            "ml" -> ML
            "l" -> L
            "pack" -> PACK
            "bottle" -> BOTTLE
            "slice" -> SLICE
            "cup" -> CUP
            else -> null
        }
    }
}

/**
 * A product. All batches of a product have the same unit.
 *
 * @property unit The unit, or null for none.
 * @property barcode The barcode text, or null.
 * @property foodId The identifier of the food in the table of foods, or null.
 * @property note The text that the person wrote about the product, or null. The core keeps it as it is.
 * @property storageText The text on the package about how to keep the product, or null. It comes from the product
 *   lookup. The core keeps it as it is.
 */
data class Product(
    val id: String,
    val name: String,
    val category: Category,
    val unit: MeasureUnit?,
    val barcode: String?,
    val foodId: String?,
    val note: String? = null,
    val storageText: String? = null,
)
