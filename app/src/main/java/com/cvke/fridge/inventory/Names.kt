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

    private fun isSpace(c: Char): Boolean = c.isWhitespace() || c == '\u0085'

    /** The name as the app keeps it: no space at the start or the end, and one space between words. */
    fun clean(text: String): String {
        val len = text.length
        var start = 0
        while (start < len && isSpace(text[start])) start++
        var end = len
        while (end > start && isSpace(text[end - 1])) end--
        if (start >= end) return ""

        // Fast path: check if no internal whitespace needs collapsing or normalizing to ' '.
        var prevSpace = false
        var needsBuild = false
        for (i in start until end) {
            val c = text[i]
            if (isSpace(c)) {
                if (c != ' ' || prevSpace) {
                    needsBuild = true
                    break
                }
                prevSpace = true
            } else {
                prevSpace = false
            }
        }
        if (!needsBuild) return if (start == 0 && end == len) text else text.substring(start, end)

        val sb = StringBuilder(end - start)
        var inSpace = false
        for (i in start until end) {
            val c = text[i]
            if (isSpace(c)) {
                if (!inSpace) {
                    sb.append(' ')
                    inSpace = true
                }
            } else {
                sb.append(c)
                inSpace = false
            }
        }
        return sb.toString()
    }

    /** True when the two texts are the same name. Case and extra spaces have no effect. */
    fun same(first: String, second: String): Boolean = clean(first).equals(clean(second), ignoreCase = true)
}
