// Start the Compose screens and handle navigation requests from Android.
package com.cvke.fridge

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.cvke.fridge.household.hasLocalAccess
import com.cvke.fridge.scan.deviceToday
import com.cvke.fridge.ui.FridgeApp
import com.cvke.fridge.ui.FridgeViewModel
import com.cvke.fridge.ui.LocalPhotoLoader
import com.cvke.fridge.ui.theme.CvkeFridgeTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app get() = application as FridgeApplication

    private val viewModel: FridgeViewModel by viewModels {
        viewModelFactory {
            initializer {
                FridgeViewModel(
                    app.changeLog,
                    app.phoneId,
                    app::readFoodTable,
                    app::readStorageHints,
                    app::readBeforeDateTips,
                    ::deviceToday,
                    app.productLookup,
                    app.reminders,
                    app.photos,
                    app.photoEncoder,
                    app.cameraCaptures,
                    app.appearance,
                    app.recent,
                    app::refreshWidgets,
                    app.backup,
                    app.householdKeys,
                    app::hasLocalAccess,
                    { app.homeWifi.current() },
                    { app.homeWifi.awaitReady() },
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            applyDebugRequest(intent)
            if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) applyEntryPoint(intent)
        }
        val pickPhoto = app.photoPicker()
        val takePhoto = app.photoCamera()
        val backupPicker = app.backupPicker()
        val scanReads = app.scanReadsWithoutCamera()
        setContent {
            val appearance by viewModel.appearance.collectAsStateWithLifecycle()
            val settings = appearance ?: return@setContent
            CompositionLocalProvider(LocalPhotoLoader provides app.photoLoader) {
                CvkeFridgeTheme(wallpaperColours = settings.wallpaperColours) {
                    FridgeApp(viewModel, pickPhoto, takePhoto, backupPicker, scanReads)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        applyDebugRequest(intent)
        applyEntryPoint(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshToday()
        viewModel.sharing.open()
    }

    override fun onStop() {
        if (!isChangingConfigurations) viewModel.stopSharing()
        super.onStop()
    }

    private fun applyEntryPoint(intent: Intent) {
        EntryPoint.from(intent)?.let(viewModel::requestEntry)
    }

    private fun applyDebugRequest(intent: Intent) {
        lifecycleScope.launch { if (DebugRequests.apply(intent, app.changeLog, deviceToday())) viewModel.load() }
    }
}
