package com.cvke.fridge.settings

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import java.io.InputStream
import java.io.OutputStream
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * How the app looks. The app keeps these settings in one small file with DataStore (see
 * [AppearanceSettingsSerializer]). Backup is off, so they stay on the phone.
 *
 * @property wallpaperColours True when the colour scheme comes from the wallpaper of the phone on Android 12 and later
 *   (ADR 0007 and ADR 0008 in the cvkefridge repository). False gives the scheme from the green of FridgeFriend, as on
 *   Android 10 and 11. The colours of fresh, expiring, and expired, and the brand parts, do not change.
 */
@Serializable
data class AppearanceSettings(val wallpaperColours: Boolean = true)

object AppearanceSettingsSerializer : Serializer<AppearanceSettings> by
    JsonSerializer(AppearanceSettings(), AppearanceSettings.serializer(), "appearance")

/**
 * The list of recent foods of the add form. The app keeps it in one small file with DataStore, as the
 * [AppearanceSettings]. It is not in the change log: it does not change the inventory, and it stays on the phone.
 *
 * @property hidden The instant when the person removed each product from the list, in milliseconds from 1970, by the
 *   identifier of the product. A product comes back when it is added, used, or thrown away after that instant.
 */
@Serializable
data class RecentSettings(val hidden: Map<String, Long> = emptyMap())

object RecentSettingsSerializer : Serializer<RecentSettings> by
    JsonSerializer(RecentSettings(), RecentSettings.serializer(), "recent")

private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/** DataStore replaces damaged settings with the default value. Missing keys keep their defaults. */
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
