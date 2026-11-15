package com.cvke.fridge.settings

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import java.io.InputStream
import java.io.OutputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The list of recent foods of the add form. The app keeps it in one small file with DataStore, as the
 * [AppearanceSettings]. It is not in the change log: it does not change the inventory, and it stays on the phone.
 *
 * @property hidden The instant when the person removed each product from the list, in milliseconds from 1970, by the
 *   identifier of the product. A product comes back when it is added, used, or thrown away after that instant.
 */
@Serializable
data class RecentSettings(val hidden: Map<String, Long> = emptyMap())

/** Reads and writes [RecentSettings] as JSON, as [AppearanceSettingsSerializer] does. */
object RecentSettingsSerializer : Serializer<RecentSettings> {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override val defaultValue: RecentSettings = RecentSettings()

    override suspend fun readFrom(input: InputStream): RecentSettings {
        val text = input.readBytes().decodeToString()
        if (text.isBlank()) return defaultValue
        return try {
            json.decodeFromString(RecentSettings.serializer(), text)
        } catch (failure: IllegalArgumentException) {
            throw CorruptionException("The recent settings are not valid", failure)
        }
    }

    override suspend fun writeTo(t: RecentSettings, output: OutputStream) {
        output.write(json.encodeToString(RecentSettings.serializer(), t).encodeToByteArray())
    }
}
