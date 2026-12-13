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

/** What the person selected for the expiry date in a form. */
@Serializable
sealed interface ExpiryInput {
    /** The estimated date of the app. It follows the food, the storage area, and the date added. */
    @Serializable
    data object Suggested : ExpiryInput

    /** The printed date that the person entered. The app does not change it. */
    @Serializable
    data class Printed(val date: CalendarDate) : ExpiryInput

    /**
     * The date that the person chose because the food was still good (see [LaterExpiry]). It stays a chosen date while
     * the person does not select another date in the form.
     */
    @Serializable
    data class Chosen(val date: CalendarDate) : ExpiryInput

    /** No expiry date. */
    @Serializable
    data object None : ExpiryInput

    companion object {
        /** The selection that shows the expiry date of a batch as it is. */
        fun of(expiry: ExpiryDate?): ExpiryInput = when (expiry?.source) {
            null -> None
            ExpirySource.PRINTED -> Printed(expiry.date)
            ExpirySource.ESTIMATED -> Suggested
            ExpirySource.CHOSEN -> Chosen(expiry.date)
        }
    }
}

/** The expiry date that a form saves. */
object ExpiryChoice {
    /**
     * The expiry date for the selection. [suggested] is the estimated date, or null when there is no estimate.
     * [dateType] is what the package says about a printed date, or null when it is not known. Only a printed date gets
     * it (rule 1 of the shared specification).
     */
    fun expiry(input: ExpiryInput, suggested: ExpiryDate?, dateType: DateType? = null): ExpiryDate? = when (input) {
        ExpiryInput.Suggested -> suggested
        is ExpiryInput.Printed -> ExpiryDate(input.date, ExpirySource.PRINTED, dateType)
        is ExpiryInput.Chosen -> ExpiryDate(input.date, ExpirySource.CHOSEN)
        ExpiryInput.None -> null
    }

    /**
     * The estimated date for a batch that the person edits. While the storage area and the date added are those of
     * the [original] batch, it is the estimated date that the batch has. After a change of one of them, it is the new
     * [estimate]. When there is no new estimate, the estimated date of the batch stays.
     */
    fun suggestionForEdit(original: Batch, storageAreaId: String, dateAdded: CalendarDate, estimate: ExpiryDate?): ExpiryDate? {
        val kept = original.expiry?.takeIf { it.source == ExpirySource.ESTIMATED }
        val unchanged = storageAreaId == original.storageAreaId && dateAdded == original.dateAdded
        return if (unchanged) kept ?: estimate else estimate ?: kept
    }
}

internal object CalendarDateSerializer : KSerializer<CalendarDate> {
    override val descriptor = PrimitiveSerialDescriptor("CalendarDate", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: CalendarDate) = encoder.encodeString(value.text)
    override fun deserialize(decoder: Decoder) = requireNotNull(CalendarDate.parse(decoder.decodeString()))
}
