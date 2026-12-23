// Define navigation destinations and the data each screen needs.
package com.cvke.fridge.ui

import androidx.navigation3.runtime.NavKey
import com.cvke.fridge.lookup.Scanned
import kotlinx.serialization.Serializable

sealed interface Screen : NavKey {
    @Serializable
    data object Tabs : Screen

    @Serializable
    data class AddFood(
        val productId: String? = null,
        val openAreaId: String? = null,
        val scan: Scanned? = null,
        val byHand: Boolean = false,
    ) : Screen

    @Serializable
    data class Scan(val openAreaId: String? = null, val draftPhoto: String? = null) : Screen

    @Serializable
    data object Receipt : Screen

    @Serializable
    data class ScanDate(val formToken: String) : Screen

    @Serializable
    data class Food(val productId: String, val batchIds: List<String>? = null) : Screen

    @Serializable
    data class EditProduct(val productId: String) : Screen

    @Serializable
    data class EditBatch(val batchId: String, val addDate: Boolean = false) : Screen

    @Serializable
    data object StorageAreas : Screen

    @Serializable
    data object Backup : Screen

    @Serializable
    data object Household : Screen
}
