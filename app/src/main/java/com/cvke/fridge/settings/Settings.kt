// Store and read the app preferences on this phone.
package com.cvke.fridge.settings

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import java.io.InputStream
import java.io.OutputStream
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class AppearanceSettings(val wallpaperColours: Boolean = true)

object AppearanceSettingsSerializer : Serializer<AppearanceSettings> by
    JsonSerializer(AppearanceSettings(), AppearanceSettings.serializer(), "appearance")

@Serializable
data class RecentSettings(
    val hidden: Map<String, Long> = emptyMap(),
    val receiptNames: Map<String, String> = emptyMap(),
)

object RecentSettingsSerializer : Serializer<RecentSettings> by
    JsonSerializer(RecentSettings(), RecentSettings.serializer(), "recent")

private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

internal class JsonSerializer<T>(
    override val defaultValue: T,
    private val serializer: KSerializer<T>,
    private val name: String,
    private val normalize: (T) -> T = { it },
) : Serializer<T> {
    override suspend fun readFrom(input: InputStream): T {
        val text = input.readBytes().decodeToString()
        if (text.isBlank()) return defaultValue
        return try {
            normalize(json.decodeFromString(serializer, text))
        } catch (failure: IllegalArgumentException) {
            throw CorruptionException("The $name settings are not valid", failure)
        }
    }

    override suspend fun writeTo(t: T, output: OutputStream) {
        output.write(json.encodeToString(serializer, t).encodeToByteArray())
    }
}
