// Link an approved receipt label on this phone to the purchase that confirmed it.
package com.cvke.fridge.inventory

import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.scan.ReceiptItem
import java.security.MessageDigest

internal class ReceiptCorrections(private val saved: Map<String, String>, private val inventory: Inventory) {
    fun suggestion(item: ReceiptItem): String? {
        if (saved.isEmpty()) return null
        val batch = saved[key(item.name)]?.let(inventory::batch) ?: return null
        val product = inventory.product(batch.productId) ?: return null
        if (item.unit != MeasureUnit.PCS && item.unit != product.unit) return null
        return product.name
    }

    companion object {
        private const val LIMIT = 128

        private fun key(name: String) = MessageDigest.getInstance("SHA-256")
            .digest(Names.clean(name).lowercase().encodeToByteArray()).toHexString()

        fun update(saved: Map<String, String>, lines: List<ReceiptLine>, bodies: List<ChangeBody>): Map<String, String> {
            val added = bodies.filterIsInstance<ChangeBody.BatchAdded>().iterator()
            val names = LinkedHashMap(saved)
            val products = HashMap<String, String>()
            val ambiguous = HashSet<String>()
            for (line in lines) {
                if (!line.selected) continue
                val batch = added.next().batch
                val original = line.scannedName ?: continue
                val printed = Names.same(original, line.form.name)
                if (!line.rememberName && !printed) continue
                val id = key(original)
                names.remove(id)
                if (printed) {
                    ambiguous.add(id)
                    continue
                }
                val first = products.putIfAbsent(id, batch.productId)
                if (first != null && first != batch.productId) ambiguous.add(id)
                if (id !in ambiguous) names[id] = batch.id
            }
            while (names.size > LIMIT) names.remove(names.keys.first())
            return names
        }
    }
}
