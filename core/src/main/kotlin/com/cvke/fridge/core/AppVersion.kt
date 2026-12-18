// Represent the app version as the person sees it.
package com.cvke.fridge.core

data class AppVersion(val name: String, val build: Int) {
    val label: String
        get() = "$name ($build)"
}
