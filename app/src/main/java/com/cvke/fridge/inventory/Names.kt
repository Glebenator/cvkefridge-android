package com.cvke.fridge.inventory

/**
 * The rules for the names that the person types. The core does not check names (ADR 0005 in the cvkefridge
 * repository), so the forms do.
 */
object Names {
    /** The largest number of characters in the name of a food. */
    const val MAX_FOOD_LENGTH = 80

    /** The largest number of characters in the name of a storage area. The name must fit on a tab. */
    const val MAX_AREA_LENGTH = 30

    // Include Unicode separators and control spaces on both Android and the JVM.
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

    /** Keep whole words when possible, or cut the first word if it alone is too long. */
    fun truncate(text: String, maxLength: Int): String {
        if (text.length <= maxLength) return text
        val cut = text.lastIndexOf(' ', maxLength).takeIf { it > 0 } ?: maxLength
        return text.take(cut).trimEnd()
    }

    /** True when the two texts are the same name. Case and extra spaces have no effect. */
    fun same(first: String, second: String): Boolean = clean(first).equals(clean(second), ignoreCase = true)
}

enum class NameError { EMPTY, TOO_LONG, IN_USE }

fun cleanNote(text: String): String? = text.trim().ifEmpty { null }
