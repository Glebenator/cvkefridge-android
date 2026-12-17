package com.cvke.fridge

import android.app.Application
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import com.cvke.fridge.backup.BackupPicker
import com.cvke.fridge.backup.LocalBackup
import com.cvke.fridge.core.BeforeDateTips
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.StorageHints
import com.cvke.fridge.data.ChangeLogStore
import com.cvke.fridge.data.PhoneId
import com.cvke.fridge.data.PlatformHttpTransport
import com.cvke.fridge.data.RestoreFiles
import com.cvke.fridge.lookup.HttpTransport
import com.cvke.fridge.lookup.OpenFoodFactsClient
import com.cvke.fridge.lookup.ProductLookup
import com.cvke.fridge.lookup.ProductLookupCache
import com.cvke.fridge.photo.CameraCaptures
import com.cvke.fridge.photo.PhotoEncoder
import com.cvke.fridge.photo.PhotoLoader
import com.cvke.fridge.photo.PhotoStore
import com.cvke.fridge.photo.PickPhoto
import com.cvke.fridge.reminder.ReminderAlarm
import com.cvke.fridge.reminder.ReminderNotifier
import com.cvke.fridge.reminder.ReminderSettingsSerializer
import com.cvke.fridge.reminder.Reminders
import com.cvke.fridge.scan.ScanRead
import com.cvke.fridge.settings.AppearanceSettings
import com.cvke.fridge.settings.AppearanceSettingsSerializer
import com.cvke.fridge.settings.RecentSettings
import com.cvke.fridge.settings.RecentSettingsSerializer
import java.io.File
import java.util.Locale
import com.cvke.fridge.widget.AttentionWidget
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.withContext

/**
 * Holds the objects that live as long as the app. The device tests use a subclass with a different [httpTransport],
 * a different [photoPicker], a different [photoCamera], and reads in [scanReadsWithoutCamera].
 */
open class FridgeApplication : Application() {
    internal val widgetScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    fun refreshWidgets() {
        widgetScope.launch { AttentionWidget.refresh(this@FridgeApplication) }
    }

    private val inventoryFiles by lazy { RestoreFiles(filesDir) }

    /** The widget, reminders and screens all recover an interrupted restore before reading. */
    val changeLog: ChangeLogStore by lazy { ChangeLogStore(inventoryFiles.log, prepare = inventoryFiles::prepare) }

    val backup: LocalBackup by lazy { LocalBackup(inventoryFiles, changeLog, photos, contentResolver, "$packageName.photos") }

    /** The identifier of this phone, in the private files of the app. */
    val phoneId: PhoneId by lazy { PhoneId(File(filesDir, "phone-id")) }

    /**
     * The product lookup: the cache in the private files of the app, and then Open Food Facts. The User-Agent has the
     * name and the version of the app, as Open Food Facts asks. It has no data about the person.
     */
    val productLookup: ProductLookup by lazy {
        ProductLookup(
            client = OpenFoodFactsClient(httpTransport(), "CVKEFridge-Android/${BuildConfig.VERSION_NAME}"),
            cache = ProductLookupCache(File(filesDir, "product-lookups.json")),
            language = { Locale.getDefault().language },
        )
    }

    /**
     * The app keeps the daily reminder settings on this phone. A manual backup excludes this DataStore file.
     */
    val reminders: Reminders by lazy {
        Reminders(
            store = dataStore("reminders.json", ReminderSettingsSerializer),
            changeLog = changeLog,
            notifier = ReminderNotifier(this),
            alarm = ReminderAlarm(this),
            readFoods = ::readFoodTable,
        )
    }

    /** A manual backup includes the saved photos. A photo in a draft stays in the cache. */
    val photos: PhotoStore by lazy {
        PhotoStore(inventoryFiles.photos, preparedDirectory = File(cacheDir, "prepared-photos"), prepareFiles = inventoryFiles::prepare)
    }

    /**
     * The files into which the camera app writes a picture for a product photo, in the cache of the app. The camera
     * app gets them through the FileProvider of the app (`res/xml/file_paths.xml`).
     */
    val cameraCaptures: CameraCaptures by lazy {
        val authority = "$packageName.photos"
        CameraCaptures(File(cacheDir, "camera"), authority, uriOf = { FileProvider.getUriForFile(this, authority, it) })
    }

    /**
     * The app keeps the appearance settings on this phone. A manual backup excludes this DataStore file.
     */
    val appearance: DataStore<AppearanceSettings> by lazy {
        dataStore("appearance.json", AppearanceSettingsSerializer)
    }

    /** The products that the person removed from the recent foods of the add form. */
    val recent: DataStore<RecentSettings> by lazy { dataStore("recent.json", RecentSettingsSerializer) }

    private val dataStoreScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private fun <T> dataStore(fileName: String, serializer: Serializer<T>): DataStore<T> =
        DataStoreFactory.create(
            serializer = serializer,
            corruptionHandler = ReplaceFileCorruptionHandler { serializer.defaultValue },
            scope = dataStoreScope,
            produceFile = { File(filesDir, fileName) },
        )

    /** Makes a product photo from a picture that the person selected. */
    val photoEncoder: PhotoEncoder by lazy { PhotoEncoder(contentResolver) }

    /** Decodes the product photos for the screens, with a cache in memory. */
    val photoLoader: PhotoLoader by lazy { PhotoLoader() }

    /** The connection to the internet for the product lookup. */
    protected open fun httpTransport(): HttpTransport = PlatformHttpTransport()

    /** The source of a picture for a product photo: the photo picker of Android. */
    open fun photoPicker(): ActivityResultContract<Unit, Uri?> = PickPhoto()

    open fun backupPicker(): BackupPicker = BackupPicker()

    /**
     * Takes a picture for a product photo with the camera app of the phone. The input is the address of the file for
     * the picture. The result is true when the camera app wrote the picture.
     */
    open fun photoCamera(): ActivityResultContract<Uri, Boolean> = ActivityResultContracts.TakePicture()

    /**
     * The reads of the scanners that do not come from the camera. The app has none: each read comes from the camera
     * and its reader. The device tests give fixed reads here, because the emulator of CI has no camera.
     */
    open fun scanReadsWithoutCamera(): Flow<ScanRead> = emptyFlow()

    suspend fun readFoodTable(): FoodTable = readAsset("foods.json", FoodTable::decode)

    suspend fun readStorageHints(): StorageHints = readAsset("storage-hints.json", StorageHints::decode)

    suspend fun readBeforeDateTips(): BeforeDateTips = readAsset("before-date-tips.json", BeforeDateTips::decode)

    private suspend fun <T> readAsset(name: String, decode: (String) -> T): T = withContext(Dispatchers.IO) {
        decode(assets.open(name).use { it.readBytes().decodeToString() })
    }
}
