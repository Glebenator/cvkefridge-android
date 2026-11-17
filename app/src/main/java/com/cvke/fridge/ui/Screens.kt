package com.cvke.fridge.ui

import androidx.navigation3.runtime.NavKey
import com.cvke.fridge.lookup.Scanned
import kotlinx.serialization.Serializable

/**
 * The screens of the app, as the keys of the back stack. Each key has the values that its screen needs to show its
 * content again after Android stops the app in the background.
 */
sealed interface Screen : NavKey {
    /** Home and My Fridge, with the navigation bar. It is the first screen, and it is always in the back stack. */
    @Serializable
    data object Tabs : Screen

    /**
     * The form that adds food.
     *
     * @property productId The product that gets a batch, or null for a form with no name.
     * @property openAreaId The storage area of the tab of My Fridge that was open, or null.
     * @property scan The values of a scan, or null for a form that the person fills in by hand. A form with a scan
     *   has the button "Save and scan next".
     * @property again True for "Add again" and "Add a batch": the form starts with the storage area of the newest
     *   batch of the product and its usual quantity (see [com.cvke.fridge.inventory.AddAgain]).
     */
    @Serializable
    data class AddFood(
        val productId: String? = null,
        val openAreaId: String? = null,
        val scan: Scanned? = null,
        val again: Boolean = false,
    ) : Screen

    /**
     * The barcode scanner, with the explanation of the camera permission and the product lookup.
     *
     * @property openAreaId The storage area of the tab of My Fridge that was open, or null. The add form gets it.
     */
    @Serializable
    data class Scan(val openAreaId: String? = null) : Screen

    /**
     * The date scanner: the camera reads the printed date on the package, and the person accepts it.
     *
     * @property formToken The token of the form that gets the date.
     */
    @Serializable
    data class ScanDate(val formToken: String) : Screen

    /** One product with its batches. */
    @Serializable
    data class Food(val productId: String) : Screen

    /** The form that edits a product. */
    @Serializable
    data class EditProduct(val productId: String) : Screen

    /** The form that edits a batch. */
    @Serializable
    data class EditBatch(val batchId: String) : Screen

    /** The list of the storage areas. */
    @Serializable
    data object StorageAreas : Screen
}
