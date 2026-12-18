// Decode product codes and supply scan results to the scanner screens.
package com.cvke.fridge.scan

import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.lookup.Barcodes
import com.cvke.fridge.lookup.Gs1
import com.cvke.fridge.lookup.ScannedCode
import com.google.mlkit.vision.barcode.common.Barcode

sealed interface ScanRead {
    data class Code(val format: Int, val raw: String) : ScanRead

    data class Lines(val lines: List<String>) : ScanRead
}

fun scannedCode(format: Int, raw: String?, today: CalendarDate): ScannedCode? {
    raw ?: return null
    return when (format) {
        Barcode.FORMAT_DATA_MATRIX, Barcode.FORMAT_QR_CODE -> Gs1.parse(raw, today)?.let { ScannedCode(it.barcode, it.date, it.dateKind) }
        else -> retailFormat(format)?.let { Barcodes.fromScan(it, raw) }?.let { ScannedCode(it) }
    }
}

private fun retailFormat(format: Int): Barcodes.Format? = when (format) {
    Barcode.FORMAT_EAN_13 -> Barcodes.Format.EAN_13
    Barcode.FORMAT_EAN_8 -> Barcodes.Format.EAN_8
    Barcode.FORMAT_UPC_A -> Barcodes.Format.UPC_A
    Barcode.FORMAT_UPC_E -> Barcodes.Format.UPC_E
    else -> null
}
