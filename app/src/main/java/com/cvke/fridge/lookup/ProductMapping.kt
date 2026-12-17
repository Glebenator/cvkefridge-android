// Convert the package name and quantity to values for the add form.
package com.cvke.fridge.lookup

import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.inventory.Names
import java.math.BigDecimal

object ProductNames {
    fun of(product: LookedUpProduct): String {
        val name = clean(product.name)
        val brands = product.brands.orEmpty().split(',').map(::clean).filter { it.isNotEmpty() }
        val nameWords = Names.words(name).toSet()
        val brandInName = brands.any { brand -> Names.words(brand).firstOrNull()?.let { it in nameWords } == true }
        val withBrand = brands.firstOrNull()?.takeUnless { brandInName }?.let { "$it $name" }
        return withBrand?.takeIf { it.length <= Names.MAX_FOOD_LENGTH } ?: Names.truncate(name, Names.MAX_FOOD_LENGTH)
    }

    private val entities = mapOf("&amp;" to "&", "&quot;" to "\"", "&#39;" to "'", "&apos;" to "'", "&lt;" to "<", "&gt;" to ">")

    private val controls = Regex("""\p{Cc}""")

    private fun clean(text: String): String {
        val decoded = entities.entries.fold(text.replace(controls, " ")) { value, (entity, char) -> value.replace(entity, char) }
        val plain = Names.clean(decoded)
        val letters = plain.filter(Char::isLetter)
        return if (letters.length > 3 && letters.none(Char::isLowerCase)) capitalizeWords(plain) else plain
    }

    private fun capitalizeWords(text: String): String = buildString {
        text.forEachIndexed { index, char ->
            val possessive = char == 'S' && index >= 2 && text[index - 1] in "'’" &&
                text[index - 2].isLetter() && text.getOrNull(index + 1)?.isLetter() != true
            val startsWord = index == 0 || (!text[index - 1].isLetter() && !possessive)
            append(if (startsWord) char.titlecaseChar() else char.lowercaseChar())
        }
    }
}

object PackQuantity {
    private val pattern = Regex("""^(\d{1,5})(?:[.,](\d{1,2}))?\s*(kg|g|gr|ml|cl|dl|l|lt)\.?(?:\s*[e℮])?$""", RegexOption.IGNORE_CASE)

    fun parse(text: String): Pair<Long, MeasureUnit>? {
        val match = pattern.matchEntire(text.trim()) ?: return null
        val (whole, fraction, unitText) = match.destructured
        val number = BigDecimal(if (fraction.isEmpty()) whole else "$whole.$fraction")
        val (factor, unit) = when (unitText.lowercase()) {
            "kg" -> 1 to MeasureUnit.KG
            "g", "gr" -> 1 to MeasureUnit.G
            "ml" -> 1 to MeasureUnit.ML
            "cl" -> 10 to MeasureUnit.ML
            "dl" -> 100 to MeasureUnit.ML
            else -> 1 to MeasureUnit.L
        }
        val thousandths = number.multiply(BigDecimal(factor)).movePointRight(3)
        if (thousandths.signum() <= 0 || thousandths > MAX_THOUSANDTHS) return null
        return thousandths.longValueExact() to unit
    }

    private val MAX_THOUSANDTHS = BigDecimal(99_999_999)
}
