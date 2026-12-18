// Define the storage areas and their types.
package com.cvke.fridge.core

enum class StorageKind(val key: String) {
    PANTRY("pantry"),
    FRIDGE("fridge"),
    FREEZER("freezer");

    companion object {
        fun fromKey(key: String): StorageKind? = entries.firstOrNull { it.key == key }
    }
}

data class StorageArea(val id: String, val name: String, val kind: StorageKind, val fixed: Boolean) {
    companion object {
        val fridge = StorageArea("fridge", "Fridge", StorageKind.FRIDGE, fixed = true)
        val freezer = StorageArea("freezer", "Freezer", StorageKind.FREEZER, fixed = true)
    }
}
