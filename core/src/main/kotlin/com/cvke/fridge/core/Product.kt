// Define product details, food categories and units.
package com.cvke.fridge.core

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
        fun fromKey(key: String): Category? = entries.firstOrNull { it.key == key }
    }
}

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
        fun fromKey(key: String): MeasureUnit? = entries.firstOrNull { it.key == key }
    }
}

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
