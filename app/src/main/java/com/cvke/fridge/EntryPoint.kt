// Destinations shared by home screen widgets and notifications.
package com.cvke.fridge

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri

sealed interface EntryPoint {
    data object Attention : EntryPoint
    data object Reminder : EntryPoint
    data object Settings : EntryPoint
    data object Add : EntryPoint
    data class Food(val productId: String, val batchId: String? = null) : EntryPoint

    fun intent(context: Context): Intent = Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .setAction(when (this) {
            Attention -> SHOW_ATTENTION
            Reminder -> SHOW_REMINDER
            Settings -> SHOW_SETTINGS
            Add -> ADD
            is Food -> SHOW_FOOD
        }).apply {
            if (this@EntryPoint is Food) {
                identifier = this@EntryPoint.productId
                data = this@EntryPoint.batchId?.let { Uri.fromParts("batch", it, null) }
            }
        }

    fun pending(context: Context): PendingIntent =
        PendingIntent.getActivity(context, 0, intent(context), PendingIntent.FLAG_IMMUTABLE)

    companion object {
        private const val SHOW_REMINDER = "com.cvke.fridge.action.SHOW_REMINDER"
        private const val SHOW_ATTENTION = "com.cvke.fridge.action.SHOW_ATTENTION"
        private const val SHOW_SETTINGS = "com.cvke.fridge.action.SHOW_SETTINGS"
        private const val SHOW_FOOD = "com.cvke.fridge.action.SHOW_FOOD"
        private const val ADD = "com.cvke.fridge.action.ADD"

        fun from(intent: Intent): EntryPoint? = when (intent.action) {
            SHOW_ATTENTION -> Attention
            SHOW_REMINDER -> Reminder
            SHOW_SETTINGS -> Settings
            ADD -> Add
            SHOW_FOOD -> intent.identifier?.takeIf { it.isNotBlank() }?.let { Food(it, intent.data?.schemeSpecificPart) }
            else -> null
        }
    }
}
