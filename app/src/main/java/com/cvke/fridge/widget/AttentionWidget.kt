// Home screen view of the same batches as the Home attention list.
package com.cvke.fridge.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.widget.RemoteViews
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.toArgb
import com.cvke.fridge.EntryPoint
import com.cvke.fridge.FridgeApplication
import com.cvke.fridge.R
import com.cvke.fridge.core.Freshness
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.scan.deviceToday
import com.cvke.fridge.ui.AttentionBatch
import com.cvke.fridge.ui.InventoryContent
import com.cvke.fridge.ui.icon
import com.cvke.fridge.ui.illustration
import com.cvke.fridge.ui.theme.DarkScheme
import com.cvke.fridge.ui.theme.LightScheme
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

class AttentionWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            AppWidgetManager.ACTION_APPWIDGET_UPDATE, AppWidgetManager.ACTION_APPWIDGET_OPTIONS_CHANGED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> Unit
            else -> return super.onReceive(context, intent)
        }
        val app = context.applicationContext as FridgeApplication
        val result = goAsync()
        app.widgetScope.launch {
            try {
                withTimeoutOrNull(8500L) { refresh(app) }
            } finally {
                result.finish()
            }
        }
    }

    companion object {
        private val lock = Mutex()

        suspend fun refresh(app: FridgeApplication) = lock.withLock {
            val manager = AppWidgetManager.getInstance(app)
            val ids = manager.getAppWidgetIds(ComponentName(app, AttentionWidget::class.java))
            if (ids.isEmpty()) return@withLock
            val content = try {
                InventoryContent.of(Inventory.replay(app.changeLog.read()), deviceToday(), app.readFoodTable())
            } catch (_: IOException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
            val wallpaper = try {
                app.appearance.data.first().wallpaperColours
            } catch (_: IOException) {
                false
            }
            for (id in ids) {
                val options = manager.getAppWidgetOptions(id)
                val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
                manager.updateAppWidget(id, render(app, content, height, wallpaper))
            }
        }

        internal fun render(context: Context, content: InventoryContent?, height: Int, wallpaper: Boolean): RemoteViews {
            val config = context.resources.configuration
            val dark = config.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            val scheme = if (wallpaper && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else if (dark) DarkScheme else LightScheme
            val count = content?.let { it.expiredCount + it.expiringCount } ?: 0
            val rows = ((height - 52) / maxOf(52f, 38f * config.fontScale)).toInt().coerceAtLeast(1)
            val undated = content?.foods?.firstOrNull { Freshness.NO_EXPIRY_DATE in it.batchFreshness }
            val target = when {
                content?.foodCount == 0 -> EntryPoint.Add
                count == 0 && undated != null -> EntryPoint.Food(undated.productId)
                else -> EntryPoint.Attention
            }
            return RemoteViews(context.packageName, R.layout.attention_widget).apply {
                setInt(R.id.widget_background, "setColorFilter", scheme.surface.toArgb())
                setOnClickPendingIntent(R.id.widget_surface, target.pending(context))
                setOnClickPendingIntent(R.id.widget_add, EntryPoint.Add.pending(context))
                setInt(R.id.widget_add, "setColorFilter", scheme.primary.toArgb())
                setTextColor(R.id.widget_heading, scheme.primary.toArgb())
                val heading = if (count > 0) context.getString(R.string.widget_heading, count) else context.getString(R.string.app_name)
                setTextViewText(R.id.widget_heading, heading)
                removeAllViews(R.id.widget_rows)
                fun row(name: String, date: String?, art: Int, destination: EntryPoint, expired: Boolean = false) {
                    val line = RemoteViews(context.packageName, R.layout.attention_row)
                    line.setOnClickPendingIntent(R.id.widget_row, destination.pending(context))
                    line.setImageViewResource(R.id.widget_art, art)
                    line.setInt(R.id.widget_art, "setColorFilter", scheme.primary.toArgb())
                    line.setTextViewText(R.id.widget_name, name)
                    line.setTextColor(R.id.widget_name, scheme.onSurface.toArgb())
                    line.setTextViewText(R.id.widget_date, date)
                    line.setTextColor(R.id.widget_date, (if (expired) scheme.error else scheme.onSurfaceVariant).toArgb())
                    addView(R.id.widget_rows, line)
                }
                if (content == null || count == 0) {
                    val message = when {
                        content == null -> R.string.widget_unavailable
                        content.foodCount == 0 -> R.string.widget_empty
                        undated != null -> R.string.widget_unknown
                        else -> R.string.widget_clear
                    }
                    row(context.getString(message), null, R.drawable.ic_fridge, target)
                } else {
                    for (batch in content.attention.take(rows)) {
                        row(batch.name, dateText(context, batch), illustration(batch.name) ?: batch.category.icon(),
                            EntryPoint.Food(batch.productId, batch.id), batch.daysLeft < 0)
                    }
                }
            }
        }

        private fun dateText(context: Context, batch: AttentionBatch): String {
            val days = batch.daysLeft
            val text = when {
                days < -1 -> context.resources.getQuantityString(R.plurals.expired_days_ago, -days, -days)
                days == -1 -> context.getString(R.string.expired_yesterday)
                days == 0 -> context.getString(R.string.expires_today)
                days == 1 -> context.getString(R.string.expires_tomorrow)
                else -> context.resources.getQuantityString(R.plurals.expires_in_days, days, days)
            }
            return if (batch.goodUntil.source.isEstimate) context.getString(R.string.widget_estimate, text) else text
        }
    }
}
