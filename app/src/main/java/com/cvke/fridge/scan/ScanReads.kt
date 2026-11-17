package com.cvke.fridge.scan

import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.lookup.Barcodes
import com.cvke.fridge.lookup.Gs1
import com.cvke.fridge.lookup.ScannedCode
import com.google.mlkit.vision.barcode.common.Barcode

/**
 * A read of a scanner that does not come from the camera. In the app, all reads come from the camera and its
 * [FrameReader], so there are none. The device tests give reads in this form, because the emulator of CI has no camera.
 * A read takes the same path as a read of the camera from the reader on: the scanner screens do not know the source.
 */
sealed interface ScanRead {
    /** The value of a barcode as the barcode reader of ML Kit gives it, with its ML Kit format ([Barcode.FORMAT_EAN_13]). */
    data class Code(val format: Int, val raw: String) : ScanRead

    /** The lines of text that the text recogniser found in one picture. */
    data class Lines(val lines: List<String>) : ScanRead
}

/**
 * The read of a barcode with the ML Kit [format] and the [raw] value, or null for another code: a retail barcode in the
 * form of [Barcodes], or the GTIN and the printed date of a GS1 2D barcode ([Gs1]). A QR Code with no GS1 data, for
 * example a web link, gives null: the app does not open it.
 */
fun scannedCode(format: Int, raw: String?, today: CalendarDate): ScannedCode? {
    raw ?: return null
    return when (format) {
        Barcode.FORMAT_DATA_MATRIX, Barcode.FORMAT_QR_CODE -> Gs1.parse(raw, today)?.let { ScannedCode(it.barcode, it.date, it.dateKind) }
        else -> retailFormat(format)?.let { Barcodes.fromScan(it, raw) }?.let { ScannedCode(it) }
    }
}

/** The format of [Barcodes] for the ML Kit format of a retail barcode, or null for another format. */
internal fun retailFormat(format: Int): Barcodes.Format? = when (format) {
    Barcode.FORMAT_EAN_13 -> Barcodes.Format.EAN_13
    Barcode.FORMAT_EAN_8 -> Barcodes.Format.EAN_8
    Barcode.FORMAT_UPC_A -> Barcodes.Format.UPC_A
    Barcode.FORMAT_UPC_E -> Barcodes.Format.UPC_E
    else -> null
}
