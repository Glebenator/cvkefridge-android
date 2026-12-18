// Find product photo files and check their size and use.
package com.cvke.fridge.photo

data class ProductPhoto(val path: String)

data class RemovedPhoto(val productId: String, val path: String)

data class PreparedPhoto(val path: String)

data class PhotoFile(val name: String, val modified: Long)

object PhotoFiles {
    const val EXTENSION = ".jpg"

    const val TEMPORARY = ".tmp"

    const val REMOVED = ".removed"

    const val MAX_EDGE = 1024

    const val QUALITY = 85

    fun name(productId: String, token: String): String {
        require(isIdentifier(productId) && isIdentifier(token)) { "Not an identifier" }
        return "$productId.$token$EXTENSION"
    }

    fun productOf(name: String): String? {
        if (!name.endsWith(EXTENSION)) return null
        val parts = name.removeSuffix(EXTENSION).split('.')
        if (parts.size != 2 || !parts.all(::isIdentifier)) return null
        return parts[0]
    }

    fun current(files: List<PhotoFile>): Map<String, String> = files
        .mapNotNull { file -> productOf(file.name)?.let { it to file } }
        .groupBy({ it.first }, { it.second })
        .mapValues { (_, group) -> group.maxWith(compareBy<PhotoFile> { it.modified }.thenBy { it.name }).name }

    fun unwanted(names: List<String>, current: Map<String, String>, productIds: Set<String>): List<String> = names.filter { name ->
        val product = productOf(name)
        product == null || product !in productIds || current[product] != name
    }

    fun targetSize(width: Int, height: Int, maxEdge: Int = MAX_EDGE): Pair<Int, Int> {
        require(width > 0 && height > 0) { "The picture has no size" }
        val longest = maxOf(width, height)
        if (longest <= maxEdge) return width to height
        val scale = maxEdge.toDouble() / longest
        return maxOf(1, Math.round(width * scale).toInt()) to maxOf(1, Math.round(height * scale).toInt())
    }

    fun sampleSize(width: Int, height: Int, boxWidth: Int, boxHeight: Int): Int {
        var sample = 1
        while (width / (sample * 2) >= boxWidth && height / (sample * 2) >= boxHeight) sample *= 2
        return sample
    }

    private fun isIdentifier(text: String): Boolean =
        text.length in 1..64 && text.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }
}
