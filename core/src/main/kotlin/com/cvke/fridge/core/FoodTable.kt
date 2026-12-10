package com.cvke.fridge.core

import java.util.EnumMap

/**
 * What the table of foods says about a food after its date. Rule 1 and rule 9.1 of `spec/rules.md`.
 *
 * @property key The text of the value in the shared specification.
 */
enum class AfterDateClass(val key: String) {
    /** The food is not good to eat after its date, and the senses do not show if it is safe. */
    STRICT("strict"),

    /** The food is often still good after its date, and the person can check it. */
    CHECK("check");

    companion object {
        fun fromKey(key: String): AfterDateClass? = entries.firstOrNull { it.key == key }
    }
}

/**
 * A food of the table of foods.
 *
 * @property subtitle More text for the name, or null.
 * @property days The days that the food keeps, for each storage kind where it can be kept.
 * @property usualKind The storage kind where people usually keep the food when they bring it home, or null. The food can
 *   have no days for it. It gives no estimate.
 * @property common True for a food that people add often. The suggestions show it first.
 * @property aliases Other names for the food, in lowercase. They give no estimate.
 * @property tips For a storage kind, a short text of the source about how to keep the food in that kind. The food can
 *   have no days for the kind. They give no estimate.
 * @property openedDays For a storage kind, the days that the food stays good after its package is opened. The table
 *   has them for the pantry and the fridge only. Rule 5.2 uses them.
 * @property afterDate The after-date class. Rule 9 uses it.
 */
data class Food(
    val id: String,
    val name: String,
    val subtitle: String?,
    val category: Category,
    val keywords: List<String>,
    val days: Map<StorageKind, Int>,
    val usualKind: StorageKind? = null,
    val common: Boolean = false,
    val aliases: List<String> = emptyList(),
    val tips: Map<StorageKind, String> = emptyMap(),
    val openedDays: Map<StorageKind, Int> = emptyMap(),
    val afterDate: AfterDateClass = AfterDateClass.STRICT,
)

/**
 * The table of foods, and the expiry estimate from it.
 *
 * The iOS file `CVKEFridgeCore/Sources/CVKEFridgeCore/FoodTable.swift` must give the same results for the same input.
 */
data class FoodTable(val foods: List<Food>) {
    private val byId: Map<String, Food> = HashMap<String, Food>(foods.size * 4 / 3 + 1).apply {
        for (i in foods.indices) {
            val f = foods[i]
            putIfAbsent(f.id, f)
        }
    }

    /** The food with this identifier. If two foods have it, the first one. */
    fun food(id: String): Food? = byId[id]

    /**
     * The estimated expiry date: [dateAdded] plus the days of the food for [kind]. It is null when the food is not in
     * the table, or has no days for [kind]. The category has no effect.
     */
    fun estimate(foodId: String, kind: StorageKind, dateAdded: CalendarDate): ExpiryDate? {
        val days = food(foodId)?.days?.get(kind) ?: return null
        return dateAdded.plusDays(days)?.let { ExpiryDate(it, ExpirySource.ESTIMATED) }
    }

    /**
     * The opened days of the food with the identifier [foodId] for [kind] (rule 4), or null. It is null when [foodId]
     * is null, when the food is not in the table, and when the food has no opened days for [kind].
     */
    fun openedDays(foodId: String?, kind: StorageKind): Int? = foodId?.let(::food)?.openedDays?.get(kind)

    /**
     * The days of the food for the freezer, or null: with no [foodId], for a food that is not in the table, and for a
     * food with no days for the freezer. Step 2 of rule 5.2 uses them for a batch with a frozen date. With null, that
     * step uses [GoodUntil.defaultFreezerDays].
     */
    fun freezerDays(foodId: String?): Int? = foodId?.let(::food)?.days?.get(StorageKind.FREEZER)

    companion object {
        /**
         * Reads the format of `spec/foods.json`: an object with a `foods` array. Other top-level keys have no effect.
         * `subtitle`, `keywords`, `usualKind`, `common`, `aliases`, `tips`, `openedDays`, and `afterDate` can be
         * absent. A food with no `afterDate` is [AfterDateClass.STRICT]. A `days` key, a `tips` key, an `openedDays`
         * key, or a `usualKind` that is not a storage kind is an error. An `afterDate` that is not `strict` or `check`
         * is an error.
         *
         * @throws IllegalArgumentException when the text is not in this format.
         */
        fun decode(json: String): FoodTable = FoodTable(FastFoodTableReader(json).readTable())

        private fun fail(message: String): Nothing = throw IllegalArgumentException(message)

        private class FastFoodTableReader(private val s: String) {
            private val len = s.length
            private var pos = 0

            fun readTable(): List<Food> {
                skipWs()
                if (pos >= len || s[pos] != '{') fail("The table is not an object")
                pos++
                var foods: List<Food>? = null
                skipWs()
                if (pos < len && s[pos] == '}') {
                    pos++
                } else {
                    while (true) {
                        val key = readString("key")
                        expect(':')
                        if (key == "foods") {
                            foods = readFoodsArray()
                        } else {
                            skipValue()
                        }
                        skipWs()
                        if (pos >= len) fail("Unexpected end of JSON")
                        when (s[pos]) {
                            ',' -> pos++
                            '}' -> {
                                pos++
                                break
                            }
                            else -> fail("Expected ',' or '}' in table")
                        }
                    }
                }
                skipWs()
                if (pos != len) fail("Trailing characters after JSON")
                return foods ?: fail("The table has no foods array")
            }

            private fun readFoodsArray(): List<Food> {
                skipWs()
                if (pos >= len || s[pos] != '[') fail("The table has no foods array")
                pos++
                val list = ArrayList<Food>(680)
                skipWs()
                if (pos < len && s[pos] == ']') {
                    pos++
                    return list
                }
                while (true) {
                    list.add(readFood())
                    skipWs()
                    if (pos >= len) fail("Unexpected end of JSON")
                    when (s[pos]) {
                        ',' -> pos++
                        ']' -> {
                            pos++
                            return list
                        }
                        else -> fail("Expected ',' or ']' in foods")
                    }
                }
            }

            private fun readFood(): Food {
                skipWs()
                if (pos >= len || s[pos] != '{') fail("A food is not an object")
                pos++
                var id: String? = null
                var name: String? = null
                var subtitle: String? = null
                var category: Category? = null
                var keywords: List<String> = emptyList()
                var days: Map<StorageKind, Int>? = null
                var usualKind: StorageKind? = null
                var common = false
                var aliases: List<String> = emptyList()
                var tips: Map<StorageKind, String> = emptyMap()
                var openedDays: Map<StorageKind, Int> = emptyMap()
                var afterDate = AfterDateClass.STRICT

                skipWs()
                if (pos < len && s[pos] == '}') {
                    pos++
                } else {
                    while (true) {
                        val key = readString("key")
                        expect(':')
                        when (key) {
                            "id" -> id = readString("id")
                            "name" -> name = readString("name")
                            "subtitle" -> subtitle = readNullableString("subtitle")
                            "category" -> {
                                val raw = readString("category")
                                category = Category.fromKey(raw) ?: fail("Unknown category")
                            }
                            "keywords" -> keywords = readStringArray("keywords", "keyword", allowNull = false)
                            "days" -> days = readDays("days", allowNull = false)
                            "usualKind" -> {
                                val raw = readNullableString("usualKind")
                                usualKind = raw?.let { StorageKind.fromKey(it) ?: fail("Unknown storage kind: $it") }
                            }
                            "common" -> common = readNullableBoolean("common")
                            "aliases" -> aliases = readStringArray("aliases", "alias", allowNull = true)
                            "tips" -> tips = readNullableTips()
                            "openedDays" -> openedDays = readDays("openedDays", allowNull = true)
                            "afterDate" -> {
                                val raw = readNullableString("afterDate")
                                afterDate = raw?.let { AfterDateClass.fromKey(it) ?: fail("Unknown after-date class: $it") }
                                    ?: AfterDateClass.STRICT
                            }
                            else -> skipValue()
                        }
                        skipWs()
                        if (pos >= len) fail("Unexpected end of JSON")
                        when (s[pos]) {
                            ',' -> pos++
                            '}' -> {
                                pos++
                                break
                            }
                            else -> fail("Expected ',' or '}' in food")
                        }
                    }
                }
                return Food(
                    id = id ?: fail("id is not text"),
                    name = name ?: fail("name is not text"),
                    subtitle = subtitle,
                    category = category ?: fail("category is not text"),
                    keywords = keywords,
                    days = days ?: fail("A food has no days object"),
                    usualKind = usualKind,
                    common = common,
                    aliases = aliases,
                    tips = tips,
                    openedDays = openedDays,
                    afterDate = afterDate,
                )
            }

            private fun readDays(name: String, allowNull: Boolean): Map<StorageKind, Int> {
                skipWs()
                if (allowNull && pos < len && s[pos] == 'n') {
                    consumeNull(name)
                    return emptyMap()
                }
                if (pos >= len || s[pos] != '{') {
                    fail(if (allowNull) "$name is not an object" else "A food has no $name object")
                }
                pos++
                skipWs()
                if (pos < len && s[pos] == '}') {
                    pos++
                    return emptyMap()
                }
                val map = EnumMap<StorageKind, Int>(StorageKind::class.java)
                while (true) {
                    val rawKey = readString("$name key")
                    val kind = StorageKind.fromKey(rawKey) ?: fail("Unknown storage kind in $name: $rawKey")
                    expect(':')
                    map[kind] = readInt(name, rawKey)
                    skipWs()
                    if (pos >= len) fail("Unexpected end of JSON")
                    when (s[pos]) {
                        ',' -> pos++
                        '}' -> {
                            pos++
                            return map
                        }
                        else -> fail("Expected ',' or '}' in $name")
                    }
                }
            }

            private fun readNullableTips(): Map<StorageKind, String> {
                skipWs()
                if (pos < len && s[pos] == 'n') {
                    consumeNull("tips")
                    return emptyMap()
                }
                if (pos >= len || s[pos] != '{') fail("tips is not an object")
                pos++
                skipWs()
                if (pos < len && s[pos] == '}') {
                    pos++
                    return emptyMap()
                }
                val map = EnumMap<StorageKind, String>(StorageKind::class.java)
                while (true) {
                    val rawKey = readString("tips key")
                    val kind = StorageKind.fromKey(rawKey) ?: fail("Unknown storage kind: $rawKey")
                    expect(':')
                    map[kind] = readString("tip")
                    skipWs()
                    if (pos >= len) fail("Unexpected end of JSON")
                    when (s[pos]) {
                        ',' -> pos++
                        '}' -> {
                            pos++
                            return map
                        }
                        else -> fail("Expected ',' or '}' in tips")
                    }
                }
            }

            private fun readStringArray(name: String, itemName: String, allowNull: Boolean): List<String> {
                skipWs()
                if (allowNull && pos < len && s[pos] == 'n') {
                    consumeNull(name)
                    return emptyList()
                }
                if (pos >= len || s[pos] != '[') fail("$name is not an array")
                pos++
                skipWs()
                if (pos < len && s[pos] == ']') {
                    pos++
                    return emptyList()
                }
                val list = ArrayList<String>(4)
                while (true) {
                    list.add(readString(itemName))
                    skipWs()
                    if (pos >= len) fail("Unexpected end of JSON")
                    when (s[pos]) {
                        ',' -> pos++
                        ']' -> {
                            pos++
                            return list
                        }
                        else -> fail("Expected ',' or ']' in $name")
                    }
                }
            }

            private fun readNullableBoolean(name: String): Boolean {
                skipWs()
                if (pos >= len) fail("$name is not true or false")
                return when (s[pos]) {
                    't' -> {
                        if (pos + 4 <= len && s.regionMatches(pos, "true", 0, 4)) {
                            pos += 4
                            true
                        } else {
                            fail("$name is not true or false")
                        }
                    }
                    'f' -> {
                        if (pos + 5 <= len && s.regionMatches(pos, "false", 0, 5)) {
                            pos += 5
                            false
                        } else {
                            fail("$name is not true or false")
                        }
                    }
                    'n' -> {
                        consumeNull(name)
                        false
                    }
                    else -> fail("$name is not true or false")
                }
            }

            private fun readInt(name: String, key: String): Int {
                skipWs()
                if (pos >= len) fail("The $name for $key are not a whole number")
                val start = pos
                var negative = false
                if (s[pos] == '-') {
                    negative = true
                    pos++
                    if (pos >= len) fail("The $name for $key are not a whole number")
                }
                val digitStart = pos
                val first = s[pos]
                if (first !in '0'..'9') fail("The $name for $key are not a whole number")
                if (first == '0') {
                    pos++
                    if (pos < len && s[pos] in '0'..'9') fail("The $name for $key are not a whole number")
                } else {
                    pos++
                    while (pos < len && s[pos] in '0'..'9') pos++
                }
                if (pos < len && (s[pos] == '.' || s[pos] == 'e' || s[pos] == 'E')) {
                    fail("The $name for $key are not a whole number")
                }
                val count = pos - digitStart
                if (count <= 9) {
                    var value = 0
                    for (i in digitStart until pos) value = value * 10 + (s[i] - '0')
                    return if (negative) -value else value
                }
                return s.substring(start, pos).toIntOrNull() ?: fail("The $name for $key are not a whole number")
            }

            private fun expect(ch: Char) {
                skipWs()
                if (pos >= len || s[pos] != ch) fail("Expected '$ch'")
                pos++
            }

            private fun skipWs() {
                while (pos < len) {
                    val c = s[pos]
                    if (c == ' ' || c == '\n' || c == '\r' || c == '\t') pos++ else break
                }
            }

            private fun readNullableString(name: String): String? {
                skipWs()
                if (pos < len && s[pos] == 'n') {
                    consumeNull(name)
                    return null
                }
                return readString(name)
            }

            private fun readString(name: String): String {
                skipWs()
                if (pos >= len || s[pos] != '"') fail("$name is not text")
                pos++
                val start = pos
                while (pos < len) {
                    val c = s[pos]
                    if (c == '"') {
                        val result = s.substring(start, pos)
                        pos++
                        return result
                    }
                    if (c == '\\') return readEscapedString(start)
                    if (c.code < 0x20) fail("Unescaped control character in $name")
                    pos++
                }
                fail("Unterminated string for $name")
            }

            private fun readEscapedString(start: Int): String {
                val sb = StringBuilder(pos - start + 16)
                sb.append(s, start, pos)
                while (pos < len) {
                    val c = s[pos++]
                    when {
                        c == '"' -> return sb.toString()
                        c == '\\' -> {
                            if (pos >= len) fail("Unterminated escape")
                            when (val esc = s[pos++]) {
                                '"' -> sb.append('"')
                                '\\' -> sb.append('\\')
                                '/' -> sb.append('/')
                                'b' -> sb.append('\b')
                                'f' -> sb.append('\u000C')
                                'n' -> sb.append('\n')
                                'r' -> sb.append('\r')
                                't' -> sb.append('\t')
                                'u' -> {
                                    if (pos + 4 > len) fail("Short unicode escape")
                                    var code = 0
                                    for (i in 0 until 4) {
                                        val digit = hexValue(s[pos++])
                                        if (digit < 0) fail("Invalid unicode escape")
                                        code = (code shl 4) or digit
                                    }
                                    sb.append(code.toChar())
                                }
                                else -> fail("Invalid escape: \\$esc")
                            }
                        }
                        c.code < 0x20 -> fail("Unescaped control character")
                        else -> sb.append(c)
                    }
                }
                fail("Unterminated string")
            }

            private fun hexValue(c: Char): Int = when (c) {
                in '0'..'9' -> c - '0'
                in 'a'..'f' -> c - 'a' + 10
                in 'A'..'F' -> c - 'A' + 10
                else -> -1
            }

            private fun consumeNull(name: String) {
                if (pos + 4 <= len && s[pos] == 'n' && s[pos + 1] == 'u' && s[pos + 2] == 'l' && s[pos + 3] == 'l') {
                    pos += 4
                } else {
                    fail("$name is invalid")
                }
            }

            private fun skipValue(depth: Int = 0) {
                if (depth > 128) fail("JSON nesting too deep")
                skipWs()
                if (pos >= len) fail("Unexpected end of JSON")
                when (s[pos]) {
                    '"' -> readString("value")
                    '{' -> {
                        pos++
                        skipWs()
                        if (pos < len && s[pos] == '}') {
                            pos++
                            return
                        }
                        while (true) {
                            readString("key")
                            expect(':')
                            skipValue(depth + 1)
                            skipWs()
                            if (pos >= len) fail("Unexpected end of JSON")
                            when (s[pos]) {
                                ',' -> pos++
                                '}' -> {
                                    pos++
                                    return
                                }
                                else -> fail("Expected ',' or '}'")
                            }
                        }
                    }
                    '[' -> {
                        pos++
                        skipWs()
                        if (pos < len && s[pos] == ']') {
                            pos++
                            return
                        }
                        while (true) {
                            skipValue(depth + 1)
                            skipWs()
                            if (pos >= len) fail("Unexpected end of JSON")
                            when (s[pos]) {
                                ',' -> pos++
                                ']' -> {
                                    pos++
                                    return
                                }
                                else -> fail("Expected ',' or ']'")
                            }
                        }
                    }
                    't' -> if (pos + 4 <= len && s.regionMatches(pos, "true", 0, 4)) pos += 4 else fail("Invalid token")
                    'f' -> if (pos + 5 <= len && s.regionMatches(pos, "false", 0, 5)) pos += 5 else fail("Invalid token")
                    'n' -> consumeNull("value")
                    '-', in '0'..'9' -> skipNumber()
                    else -> fail("Unexpected token in JSON")
                }
            }

            private fun skipNumber() {
                if (s[pos] == '-') pos++
                if (pos >= len || s[pos] !in '0'..'9') fail("Invalid number")
                if (s[pos] == '0') {
                    pos++
                } else {
                    while (pos < len && s[pos] in '0'..'9') pos++
                }
                if (pos < len && s[pos] == '.') {
                    pos++
                    if (pos >= len || s[pos] !in '0'..'9') fail("Invalid number")
                    while (pos < len && s[pos] in '0'..'9') pos++
                }
                if (pos < len && (s[pos] == 'e' || s[pos] == 'E')) {
                    pos++
                    if (pos < len && (s[pos] == '+' || s[pos] == '-')) pos++
                    if (pos >= len || s[pos] !in '0'..'9') fail("Invalid number")
                    while (pos < len && s[pos] in '0'..'9') pos++
                }
            }
        }
    }
}
