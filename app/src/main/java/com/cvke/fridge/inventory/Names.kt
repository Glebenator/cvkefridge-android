// Check names that the person enters for products and storage areas.
package com.cvke.fridge.inventory

object Names {
    const val MAX_FOOD_LENGTH = 80

    const val MAX_AREA_LENGTH = 30

    private val spaces = Regex("""[\s\p{Z}\u001C-\u001F\u0085]+""")
    private val visible = Regex("""[^\p{C}\p{Z}\p{M}]""")
    private val notWord = Regex("""[^\p{L}\p{N}]+""")

    fun clean(text: String): String = text.replace(spaces, " ").trim()

    internal fun words(text: String): List<String> = text.lowercase().split(notWord).filter { it.isNotEmpty() }

    fun error(name: String, maxLength: Int, inUse: (String) -> Boolean = { false }): NameError? {
        val cleaned = clean(name)
        return when {
            !visible.containsMatchIn(cleaned) -> NameError.EMPTY
            cleaned.length > maxLength -> NameError.TOO_LONG
            inUse(cleaned) -> NameError.IN_USE
            else -> null
        }
    }

    fun truncate(text: String, maxLength: Int): String {
        if (text.length <= maxLength) return text
        val cut = text.lastIndexOf(' ', maxLength).takeIf { it > 0 } ?: maxLength
        return text.take(cut).trimEnd()
    }

    fun same(first: String, second: String): Boolean = clean(first).equals(clean(second), ignoreCase = true)
}

enum class NameError { EMPTY, TOO_LONG, IN_USE }

fun cleanNote(text: String): String? = text.trim().ifEmpty { null }
