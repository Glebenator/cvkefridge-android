package com.cvke.fridge.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Where a storage hint comes from.
 *
 * @property key The text of the value in the shared specification.
 */
enum class StorageHintSource(val key: String) {
    /** The text on the package about how to keep the product. */
    STORAGE_TEXT("storageText"),

    /** The category tags of Open Food Facts. */
    TAGS("tags"),
}

/** The storage kind that a product lookup gives for a product, and its source. */
data class StorageHint(val kind: StorageKind, val source: StorageHintSource)

/**
 * The table for the storage hint of a looked-up product, and the rule that uses it. Rule 8 of `spec/rules.md`.
 *
 * The iOS file `CVKEFridgeCore/Sources/CVKEFridgeCore/StorageHints.swift` must give the same results for the same
 * input.
 *
 * @property afterOpening The phrases, in lowercase, that start the instructions for an opened package.
 * @property tags The category tags of Open Food Facts for each storage kind.
 */
data class StorageHints(val afterOpening: List<String>, val tags: Map<StorageKind, Set<String>>) {
    /**
     * The storage hint of a product: the storage kind of its [storageText], and then the storage kind of its
     * category [tags]. It is null when the two give no storage kind.
     */
    fun of(storageText: String?, tags: List<String>): StorageHint? {
        storageText?.let(::kindOfStorageText)?.let { return StorageHint(it, StorageHintSource.STORAGE_TEXT) }
        return kindOfTags(tags)?.let { StorageHint(it, StorageHintSource.TAGS) }
    }

    /**
     * The storage kind of a storage text, from the temperatures before the first phrase for an opened package. All
     * temperatures frozen: the freezer. None frozen: the fridge when the highest is [FRIDGE_MAX] or lower, and the
     * pantry above that. No temperature, or only some frozen: null.
     */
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

    /** The first storage kind of freezer, fridge, and pantry that has one of the [tags], or null. */
    fun kindOfTags(tags: List<String>): StorageKind? =
        TAG_ORDER.firstOrNull { kind -> this.tags[kind]?.let { ofKind -> tags.any { it in ofKind } } == true }

    companion object {
        /** A temperature is frozen when it is this value or lower. */
        const val FROZEN_MAX = -6

        /** The highest temperature of a fridge. */
        const val FRIDGE_MAX = 10

        private val TAG_ORDER = listOf(StorageKind.FREEZER, StorageKind.FRIDGE, StorageKind.PANTRY)
        private const val SPACES = "   "
        private const val MINUS_SIGNS = "-−–"
        private const val DEGREE = '°'

        private fun isDigit(char: Char): Boolean = char in '0'..'9'

        /** The position after the last character before [end] that is not a space. */
        private fun skipSpacesBack(text: String, end: Int): Int {
            var position = end
            while (position > 0 && text[position - 1] in SPACES) position--
            return position
        }

        /** The start of the digits that end at [end]. */
        private fun digitsBack(text: String, end: Int): Int {
            var start = end
            while (start > 0 && isDigit(text[start - 1])) start--
            return start
        }

        /**
         * The Celsius temperatures of a text in lowercase, in the order of their degree signs (rule 8.1). The digits
         * before a degree sign are the value. A decimal part has no effect. A minus sign before the digits makes the
         * value negative, unless it is the line between the two ends of a range. A temperature in Fahrenheit is not
         * used.
         */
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

        /** True when the character before [end], with the spaces skipped, is a degree sign. */
        private fun degreeBefore(text: String, end: Int): Boolean {
            val position = skipSpacesBack(text, end)
            return position > 0 && text[position - 1] == DEGREE
        }

        /**
         * Reads the format of `spec/storage-hints.json`: an object with an `afterOpening` array of texts and a `tags`
         * object, which has an array of texts for each storage kind. A storage kind can be absent. Other top-level
         * keys have no effect.
         *
         * @throws IllegalArgumentException when the text is not in this format, or a key of `tags` is not a storage
         *   kind.
         */
        fun decode(json: String): StorageHints {
            val root = Json.parseToJsonElement(json) as? JsonObject ?: fail("The table is not an object")
            val tags = root["tags"] as? JsonObject ?: fail("The table has no tags object")
            return StorageHints(
                afterOpening = texts(root["afterOpening"], "afterOpening"),
                tags = tags.entries.associate { (key, value) ->
                    val kind = StorageKind.fromKey(key) ?: fail("Unknown storage kind: $key")
                    kind to texts(value, "tags of $key").toSet()
                },
            )
        }

        private fun texts(element: JsonElement?, name: String): List<String> {
            val list = element as? JsonArray ?: fail("$name is not an array")
            return list.map { item ->
                (item as? JsonPrimitive)?.takeIf { it.isString }?.content ?: fail("$name has a value that is not text")
            }
        }

        private fun fail(message: String): Nothing = throw IllegalArgumentException(message)
    }
}
