// Select the storage advice for a food.
package com.cvke.fridge.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

enum class StorageHintSource(val key: String) {
    STORAGE_TEXT("storageText"),

    TAGS("tags"),
}

data class StorageHint(val kind: StorageKind, val source: StorageHintSource)

data class StorageHints(val afterOpening: List<String>, val tags: Map<StorageKind, Set<String>>) {
    fun of(storageText: String?, tags: List<String>): StorageHint? {
        storageText?.let(::kindOfStorageText)?.let { return StorageHint(it, StorageHintSource.STORAGE_TEXT) }
        return kindOfTags(tags)?.let { StorageHint(it, StorageHintSource.TAGS) }
    }

    fun kindOfStorageText(text: String): StorageKind? {
        val lower = text.lowercase()
        val cut = afterOpening.map { lower.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: lower.length
        val found = temperatures(lower.substring(0, cut))
        val frozen = found.count { it <= FROZEN_MAX }
        return when {
            found.isEmpty() || (frozen > 0 && frozen != found.size) -> null
            frozen > 0 -> StorageKind.FREEZER
            found.max() <= FRIDGE_MAX -> StorageKind.FRIDGE
            else -> StorageKind.PANTRY
        }
    }

    fun kindOfTags(tags: List<String>): StorageKind? =
        TAG_ORDER.firstOrNull { kind -> this.tags[kind]?.let { ofKind -> tags.any { it in ofKind } } == true }

    companion object {
        const val FROZEN_MAX = -6

        const val FRIDGE_MAX = 10

        private val TAG_ORDER = listOf(StorageKind.FREEZER, StorageKind.FRIDGE, StorageKind.PANTRY)
        private const val SPACES = "   "
        private const val MINUS_SIGNS = "-−–"
        private const val DEGREE = '°'

        private fun isDigit(char: Char): Boolean = char in '0'..'9'

        private fun skipSpacesBack(text: String, end: Int): Int {
            var position = end
            while (position > 0 && text[position - 1] in SPACES) position--
            return position
        }

        private fun digitsBack(text: String, end: Int): Int {
            var start = end
            while (start > 0 && isDigit(text[start - 1])) start--
            return start
        }

        fun temperatures(text: String): List<Int> {
            val found = ArrayList<Int>()
            for (at in text.indices) {
                if (text[at] != DEGREE) continue
                var after = at + 1
                while (after < text.length && text[after] in SPACES) after++
                val fahrenheit = after < text.length && text[after] == 'f' &&
                    !(after + 1 < text.length && text[after + 1] in 'a'..'z')
                if (fahrenheit) continue
                var end = skipSpacesBack(text, at)
                var start = digitsBack(text, end)
                if (start == end) continue
                if (start >= 2 && (text[start - 1] == '.' || text[start - 1] == ',') && isDigit(text[start - 2])) {
                    end = start - 1
                    start = digitsBack(text, end)
                }
                if (end - start > 3) continue
                var value = text.substring(start, end).toInt()
                val sign = skipSpacesBack(text, start)
                if (sign > 0 && text[sign - 1] in MINUS_SIGNS) {
                    val before = skipSpacesBack(text, sign - 1)
                    val ofRange = before > 0 && text[before - 1].let { previous ->
                        isDigit(previous) || previous == DEGREE || (previous == 'c' && degreeBefore(text, before - 1))
                    }
                    if (!ofRange) value = -value
                }
                found.add(value)
            }
            return found
        }

        private fun degreeBefore(text: String, end: Int): Boolean {
            val position = skipSpacesBack(text, end)
            return position > 0 && text[position - 1] == DEGREE
        }

        fun decode(json: String): StorageHints {
            val root = Json.parseToJsonElement(json) as? JsonObject ?: fail("The table is not an object")
            val tags = root["tags"] as? JsonObject ?: fail("The table has no tags object")
            return StorageHints(
                afterOpening = jsonTexts(root["afterOpening"], "afterOpening"),
                tags = tags.entries.associate { (key, value) ->
                    val kind = StorageKind.fromKey(key) ?: fail("Unknown storage kind: $key")
                    kind to jsonTexts(value, "tags of $key").toSet()
                },
            )
        }
    }
}
