// Record the date and its source on food forms.
@file:UseSerializers(CalendarDateSerializer::class)

package com.cvke.fridge.inventory

import com.cvke.fridge.core.Batch
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

@Serializable
sealed interface ExpiryInput {
    @Serializable
    data object Suggested : ExpiryInput

    @Serializable
    data class Printed(val date: CalendarDate) : ExpiryInput

    @Serializable
    data class Chosen(val date: CalendarDate) : ExpiryInput

    @Serializable
    data object None : ExpiryInput

    companion object {
        fun of(expiry: ExpiryDate?): ExpiryInput = when (expiry?.source) {
            null -> None
            ExpirySource.PRINTED -> Printed(expiry.date)
            ExpirySource.ESTIMATED -> Suggested
            ExpirySource.CHOSEN -> Chosen(expiry.date)
        }
    }
}

object ExpiryChoice {
    fun expiry(input: ExpiryInput, suggested: ExpiryDate?, dateType: DateType? = null): ExpiryDate? = when (input) {
        ExpiryInput.Suggested -> suggested
        is ExpiryInput.Printed -> ExpiryDate(input.date, ExpirySource.PRINTED, dateType)
        is ExpiryInput.Chosen -> ExpiryDate(input.date, ExpirySource.CHOSEN)
        ExpiryInput.None -> null
    }

    fun suggestionForEdit(original: Batch, storageAreaId: String, dateAdded: CalendarDate, estimate: ExpiryDate?): ExpiryDate? {
        val kept = original.expiry?.takeIf { it.source == ExpirySource.ESTIMATED }
        val unchanged = storageAreaId == original.storageAreaId && dateAdded == original.dateAdded
        return if (unchanged) kept ?: estimate else estimate
    }
}

internal object CalendarDateSerializer : KSerializer<CalendarDate> {
    override val descriptor = PrimitiveSerialDescriptor("CalendarDate", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: CalendarDate) = encoder.encodeString(value.text)
    override fun deserialize(decoder: Decoder) = requireNotNull(CalendarDate.parse(decoder.decodeString()))
}
