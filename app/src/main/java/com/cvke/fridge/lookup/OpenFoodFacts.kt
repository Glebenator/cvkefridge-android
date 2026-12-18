// Request product information from Open Food Facts and read the response.
package com.cvke.fridge.lookup

import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

data class LookedUpProduct(
    val name: String,
    val brands: String?,
    val quantity: String?,
    val categories: List<String>,
    val storageText: String? = null,
)

enum class LookupFailure {
    NO_CONNECTION,

    TIMEOUT,

    BUSY,

    SERVER,
}

sealed interface LookupResult {
    data class Found(val product: LookedUpProduct) : LookupResult

    data object NotFound : LookupResult

    data class Failed(val failure: LookupFailure) : LookupResult

    data object Paused : LookupResult
}

data class HttpResponse(val status: Int, val body: String)

fun interface HttpTransport {
    suspend fun get(url: String, headers: Map<String, String>): HttpResponse
}

class OpenFoodFactsClient(private val transport: HttpTransport, private val userAgent: String) {
    suspend fun lookUp(barcode: String, language: String): LookupResult {
        require(barcode.isNotEmpty() && barcode.all { it in '0'..'9' }) { "A barcode has only digits" }
        val response = try {
            transport.get(url(barcode, language), mapOf("User-Agent" to userAgent, "Accept" to "application/json"))
        } catch (failure: IOException) {
            return LookupResult.Failed(if (failure is SocketTimeoutException) LookupFailure.TIMEOUT else LookupFailure.NO_CONNECTION)
        }
        return when (response.status) {
            200, 404 -> when (val decoded = OpenFoodFactsJson.decode(response.body, language)) {
                is OpenFoodFactsJson.Decoded.Product -> LookupResult.Found(decoded.product)
                OpenFoodFactsJson.Decoded.NoProduct -> LookupResult.NotFound
                OpenFoodFactsJson.Decoded.Unreadable ->
                    if (response.status == 404) LookupResult.NotFound else LookupResult.Failed(LookupFailure.SERVER)
            }
            429, 503 -> LookupResult.Failed(LookupFailure.BUSY)
            else -> LookupResult.Failed(LookupFailure.SERVER)
        }
    }

    companion object {
        private const val BASE = "https://world.openfoodfacts.org/api/v2/product/"

        fun url(barcode: String, language: String): String {
            val names = OpenFoodFactsJson.nameFields(language)
            val storage = OpenFoodFactsJson.storageTextFields(language)
            val fields = (names + listOf("brands", "quantity", "categories_tags") + storage).joinToString(",")
            return "$BASE$barcode?fields=$fields"
        }
    }
}

object OpenFoodFactsJson {
    sealed interface Decoded {
        data class Product(val product: LookedUpProduct) : Decoded

        data object NoProduct : Decoded

        data object Unreadable : Decoded
    }

    fun nameFields(language: String): List<String> = listOf("product_name", "generic_name").flatMap { fieldsOf(it, language) }

    fun storageTextFields(language: String): List<String> = fieldsOf("conservation_conditions", language)

    private fun fieldsOf(field: String, language: String): List<String> {
        val code = language.lowercase().takeIf { it.length in 2..3 && it.all { char -> char in 'a'..'z' } }
        return listOfNotNull(code?.let { "${field}_$it" }, field, "${field}_en").distinct()
    }

    fun decode(body: String, language: String): Decoded {
        val root = runCatching { Json.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return Decoded.Unreadable
        val status = (root["status"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull ?: return Decoded.Unreadable
        if (status == 0) return Decoded.NoProduct
        if (status != 1) return Decoded.Unreadable
        val product = root["product"] as? JsonObject ?: return Decoded.Unreadable
        val name = nameFields(language).firstNotNullOfOrNull { text(product[it]) } ?: return Decoded.NoProduct
        val categories = (product["categories_tags"] as? JsonArray).orEmpty().mapNotNull(::text)
        val storageText = storageTextFields(language).firstNotNullOfOrNull { text(product[it]) }
        return Decoded.Product(
            LookedUpProduct(name, text(product["brands"]), text(product["quantity"]), categories, storageText),
        )
    }

    private fun text(element: JsonElement?): String? =
        (element as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }
}
