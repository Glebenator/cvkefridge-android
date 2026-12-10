package com.cvke.fridge.ui

import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cvke.fridge.core.BeforeDateTips
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Freshness
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.RejectionReason
import com.cvke.fridge.core.StorageHints
import com.cvke.fridge.data.ChangeLogStore
import com.cvke.fridge.data.PhoneId
import com.cvke.fridge.history.HistoryContent
import com.cvke.fridge.inventory.AddAgain
import com.cvke.fridge.inventory.InventoryAction
import com.cvke.fridge.inventory.InventoryActions
import com.cvke.fridge.inventory.NewChanges
import com.cvke.fridge.inventory.NoticeMessage
import com.cvke.fridge.inventory.Planned
import com.cvke.fridge.inventory.RecentFood
import com.cvke.fridge.inventory.ScannedDate
import com.cvke.fridge.lookup.LookupFailure
import com.cvke.fridge.lookup.LookupResult
import com.cvke.fridge.lookup.ProductLookup
import com.cvke.fridge.lookup.ScanSource
import com.cvke.fridge.lookup.Scanned
import com.cvke.fridge.lookup.ScannedCode
import com.cvke.fridge.lookup.ScannedFoods
import com.cvke.fridge.photo.CameraCaptures
import com.cvke.fridge.photo.PhotoEncoder
import com.cvke.fridge.photo.PhotoStore
import com.cvke.fridge.photo.PreparedPhoto
import com.cvke.fridge.photo.ProductPhoto
import com.cvke.fridge.photo.RemovedPhoto
import com.cvke.fridge.reminder.ReminderSettings
import com.cvke.fridge.reminder.Reminders
import com.cvke.fridge.settings.AppearanceSettings
import com.cvke.fridge.settings.AppearanceSettingsSerializer
import com.cvke.fridge.settings.RecentSettings
import com.cvke.fridge.settings.RecentSettingsSerializer
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What the screens show. */
sealed interface FridgeUiState {
    /** The first load is not complete. */
    data object Loading : FridgeUiState

    /** The change log could not be read. */
    data object LoadFailed : FridgeUiState

    /**
     * The inventory, for the date [today].
     *
     * @property content What Home and My Fridge show.
     * @property history What History shows, and the history of each product.
     * @property inventory The replay of the change log. The other screens and the forms read it.
     * @property foods The table of foods. It is empty for a short time after the start, while the app reads it.
     * @property tips The table of the before-date tips. It is empty for a short time after the start, and when the app
     *   cannot read it. The screens then show no tip.
     * @property lastAreaId The storage area of the last batch that this phone added, or null.
     */
    data class Ready(
        val content: InventoryContent,
        val history: HistoryContent,
        val today: CalendarDate,
        val inventory: Inventory,
        val foods: FoodTable,
        val lastAreaId: String?,
        val recent: List<RecentFood> = emptyList(),
        val tips: BeforeDateTips = NO_TIPS,
    ) : FridgeUiState
}

/** A table with no before-date tips. */
val NO_TIPS = BeforeDateTips(emptyMap(), emptyList(), null)

/**
 * A message for the person after an action, for the snackbar.
 *
 * @property id A number that is different for each message.
 * @property undo The action that undoes the action of the message, or null.
 * @property retry The action to do again after a failed write, or null.
 * @property restorePhoto The photo that "Undo" brings back, or null.
 */
data class Notice(
    val id: Long,
    val message: NoticeMessage,
    val undo: InventoryAction.Undo? = null,
    val retry: InventoryAction? = null,
    val restorePhoto: RemovedPhoto? = null,
)

/** The state of the product lookup of the scanner. */
sealed interface LookupState {
    data object Idle : LookupState

    /** The lookup of the barcode of the [code] runs. */
    data class Looking(val code: ScannedCode) : LookupState

    /**
     * The add form can open with the values of the scan. The scanner opens it and then calls
     * [FridgeViewModel.lookupShown] with the [id].
     *
     * @property productId The product in the inventory with the barcode, or null.
     */
    data class Done(val id: Long, val scanned: Scanned, val productId: String?) : LookupState

    /** The lookup failed. The scanner keeps the [code], with its printed date, for "Try again" and "Enter by hand". */
    data class Failed(val code: ScannedCode, val failure: LookupFailure) : LookupState
}

/**
 * A request to show My Fridge with a freshness filter, from a tap on the reminder notification. The tabs screen shows
 * it and then calls [FridgeViewModel.showRequestDone] with the [id].
 */
data class ShowRequest(val id: Long, val freshness: Set<Freshness>)

/** The photo of the add form while the app makes it from a picture, and after. */
sealed interface FormPhoto {
    data object Making : FormPhoto

    data class Ready(val photo: PreparedPhoto) : FormPhoto
}

/** The state of the write of a form. The [token] names the form, so that a form does not read the result of another form. */
sealed interface FormWrite {
    data object Idle : FormWrite

    data class Saving(val token: String) : FormWrite

    /** The changes of the form are in the change log. */
    data class Saved(val token: String) : FormWrite

    /** Nothing was written. [reason] is the reason of the core, or null when the file could not be written. */
    data class Failed(val token: String, val reason: RejectionReason?) : FormWrite
}

/**
 * Reads the change log, gives the screens their content, and writes the changes of each action of the person.
 *
 * A write adds changes to the change log, and then the screens get the replay of the new log. The screens never show
 * a result that is not in the log.
 *
 * The view model also does the product lookup of the scanner. It runs in the scope of the view model, so it continues
 * when the screen turns, and [cancelLookup] stops it when the scanner closes.
 *
 * The photos of the products are not in the change log: the core has no photo yet. [photoStore] keeps them in the
 * private files of the app. A photo of a deleted product, and a removed photo, stay while the message with "Undo" is
 * on the screen. When the message closes, and at the start, the store deletes the photos that no product needs.
 *
 * @param readFoods Reads the table of foods.
 * @param readStorageHints Reads the table for the storage hint of a looked-up product.
 * @param readBeforeDateTips Reads the table of the before-date tips (rule 10 of the shared specification).
 * @param today The date in the time zone of the device.
 * @param productLookup The product lookup with its cache on the phone.
 * @param reminders The daily reminder: its settings, its alarm, and the notification.
 * @param photoStore The photos of the products.
 * @param photoEncoder Makes a photo from a picture that the person selected.
 * @param cameraCaptures The files of the pictures of the camera app. A file goes after the app made the photo.
 * @param appearanceStore How the app looks.
 * @param recentStore The products that the person removed from the recent foods of the add form.
 * @param now The instant of now, in milliseconds from 1970-01-01T00:00:00Z.
 * @param newId Makes a random identifier for a product, a batch, a storage area, or a change.
 */
class FridgeViewModel(
    private val changeLog: ChangeLogStore,
    private val phoneId: PhoneId,
    private val readFoods: suspend () -> FoodTable,
    private val readStorageHints: suspend () -> StorageHints,
    private val readBeforeDateTips: suspend () -> BeforeDateTips,
    private val today: () -> CalendarDate,
    private val productLookup: ProductLookup,
    private val reminders: Reminders,
    private val photoStore: PhotoStore,
    private val photoEncoder: PhotoEncoder,
    private val cameraCaptures: CameraCaptures,
    private val appearanceStore: DataStore<AppearanceSettings>,
    private val recentStore: DataStore<RecentSettings>,
    private val now: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val work: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private val _state = MutableStateFlow<FridgeUiState>(FridgeUiState.Loading)
    val state: StateFlow<FridgeUiState> = _state.asStateFlow()

    private val _notice = MutableStateFlow<Notice?>(null)

    /** The message that the snackbar shows, or null. */
    val notice: StateFlow<Notice?> = _notice.asStateFlow()

    private val _formWrite = MutableStateFlow<FormWrite>(FormWrite.Idle)
    val formWrite: StateFlow<FormWrite> = _formWrite.asStateFlow()

    private val _lookup = MutableStateFlow<LookupState>(LookupState.Idle)
    val lookup: StateFlow<LookupState> = _lookup.asStateFlow()
    private var lookupJob: Job? = null
    private var lookupCount = 0L

    private val _scannedDates = MutableStateFlow<Map<String, ScannedDate>>(emptyMap())

    /**
     * The printed dates that the date scanner read and the person accepted, by the token of the form, each with the
     * date type that its label words give. The form reads its date, and then calls [scannedDateRead].
     */
    val scannedDates: StateFlow<Map<String, ScannedDate>> = _scannedDates.asStateFlow()

    /** The reminder settings, or null before the first read. */
    val reminderSettings: StateFlow<ReminderSettings?> = reminders.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _showRequest = MutableStateFlow<ShowRequest?>(null)

    /** The request of a tap on the reminder, or null. */
    val showRequest: StateFlow<ShowRequest?> = _showRequest.asStateFlow()
    private var showCount = 0L

    /** The photo of each product that has one. */
    val photos: StateFlow<Map<String, ProductPhoto>> = photoStore.photos

    private val _photoImports = MutableStateFlow<Set<String>>(emptySet())

    /** The products that get a new photo now. */
    val photoImports: StateFlow<Set<String>> = _photoImports.asStateFlow()

    private val _formPhotos = MutableStateFlow<Map<String, FormPhoto>>(emptyMap())

    /**
     * The photos that the app makes for add forms, by the token of the form. A form takes its photo with
     * [formPhotoRead], and then keeps it.
     */
    val formPhotos: StateFlow<Map<String, FormPhoto>> = _formPhotos.asStateFlow()

    /** How the app looks, or null before the first read. A file that cannot be read gives the default settings. */
    val appearance: StateFlow<AppearanceSettings?> = appearanceStore.data
        .catch { failure -> if (failure is IOException) emit(AppearanceSettingsSerializer.defaultValue) else throw failure }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The products that the person removed from the recent foods, by identifier. A file that cannot be read gives none. */
    val recentHidden: StateFlow<Map<String, Long>> = recentStore.data
        .catch { failure -> if (failure is IOException) emit(RecentSettingsSerializer.defaultValue) else throw failure }
        .map { it.hidden }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** What the last read or write gave. One read or write runs at a time. */
    private class Loaded(
        val changes: ArrayList<Change>,
        val changeIds: HashSet<String>,
        var maxAt: Long?,
        var hasSample: Boolean,
        var lastAdded: Change?,
        var inventory: Inventory,
        var foods: FoodTable,
        val origin: String,
        var ready: FridgeUiState.Ready?,
    ) {
        fun recordAppended(added: List<Change>, nextInventory: Inventory, nextReady: FridgeUiState.Ready) {
            for (i in added.indices) {
                val c = added[i]
                changes.add(c)
                changeIds.add(c.id)
                if (maxAt == null || c.at > maxAt!!) maxAt = c.at
                if (c.origin == SAMPLE_ORIGIN) hasSample = true
                if (c.origin == origin && c.body is ChangeBody.BatchAdded) {
                    val prev = lastAdded
                    if (prev == null || c.at > prev.at || (c.at == prev.at && c.id > prev.id)) lastAdded = c
                }
            }
            inventory = nextInventory
            ready = nextReady
        }
    }

    private fun buildLoaded(changes: List<Change>, inventory: Inventory, foods: FoodTable, origin: String): Loaded {
        val list = ArrayList<Change>(changes)
        val ids = HashSet<String>(list.size * 4 / 3 + 16)
        var maxAt: Long? = null
        var hasSample = false
        var lastAdded: Change? = null
        for (i in list.indices) {
            val c = list[i]
            ids.add(c.id)
            if (maxAt == null || c.at > maxAt) maxAt = c.at
            if (c.origin == SAMPLE_ORIGIN) hasSample = true
            if (c.origin == origin && c.body is ChangeBody.BatchAdded) {
                if (lastAdded == null || c.at > lastAdded.at || (c.at == lastAdded.at && c.id > lastAdded.id)) {
                    lastAdded = c
                }
            }
        }
        return Loaded(list, ids, maxAt, hasSample, lastAdded, inventory, foods, origin, ready = null)
    }

    private val mutex = Mutex()
    private var loaded: Loaded? = null

    /** The table of foods, after the first read. */
    private var foods: FoodTable? = null

    /** The table of the before-date tips, after the first read. */
    private var tips: BeforeDateTips? = null

    /** The table for the storage hint, after the first lookup that found a product. */
    private var storageHints: StorageHints? = null
    private var noticeCount = 0L
    private var historyWarmJob: Job? = null

    init {
        viewModelScope.launch {
            try {
                photoStore.read()
            } catch (_: IOException) {
                // The screens show the category icons.
            }
        }
        viewModelScope.launch {
            // The files of forms that closed with no save, and of pictures of the camera that did not come back.
            try {
                photoStore.cleanPrepared()
                cameraCaptures.clean()
            } catch (_: IOException) {
                // The next start tries again.
            }
        }
        load()
        // Sets the alarm again. Android removes it when the person stops the app in its settings.
        settingsAction { reminders.restore() }
    }

    /** Reads the change log again. The content on the screen stays until the new content replaces it. */
    fun load() {
        if (_state.value is FridgeUiState.LoadFailed) _state.value = FridgeUiState.Loading
        viewModelScope.launch {
            mutex.withLock {
                _state.value = try {
                    val origin = phoneId.get()
                    val changes = changeLog.read()
                    val known = foods
                    val hadTips = tips != null
                    val (current, firstReady) = withContext(work) {
                        val inventory = Inventory.replay(changes)
                        val loadedState = buildLoaded(changes, inventory, known ?: FoodTable(emptyList()), origin)
                        val readyState = buildReady(loadedState)
                        loadedState.ready = readyState
                        loadedState to readyState
                    }
                    loaded = current
                    if (known == null || !hadTips) {
                        // The inventory does not wait for the table of foods. The screens show it first, with an empty
                        // table, and get the table when it is read.
                        _state.value = firstReady
                    }
                    warmHistoryAsync(firstReady.history)
                    val table = known ?: readFoods().also { foods = it }
                    if (tips == null) tips = readTips()
                    inventoryChanged(current.inventory)
                    // No message with "Undo" can bring back a product of an earlier log.
                    cleanPhotos(current.inventory)
                    if (known == null || !hadTips) {
                        current.foods = table
                        ready(current).also {
                            current.ready = it
                            warmHistoryAsync(it.history)
                        }
                    } else {
                        firstReady
                    }
                } catch (_: IOException) {
                    FridgeUiState.LoadFailed
                } catch (_: IllegalArgumentException) {
                    FridgeUiState.LoadFailed
                }
            }
        }
    }

    /** Calculates the days left again when the date changed, for example after midnight. */
    fun refreshToday() {
        val shown = _state.value as? FridgeUiState.Ready ?: return
        if (shown.today == today()) return
        viewModelScope.launch {
            mutex.withLock {
                loaded?.let { current ->
                    val next = ready(current)
                    current.ready = next
                    _state.value = next
                    warmHistoryAsync(next.history)
                }
            }
        }
    }

    /**
     * Does an action of the person: makes its changes, adds them to the change log, and gives the screens the new
     * inventory. The result of an action with a [formToken] is in [formWrite]. The result of the other actions, and
     * the message of each action, is in [notice]. The write continues when the screen that started it closes.
     */
    fun perform(action: InventoryAction, formToken: String? = null, photo: PreparedPhoto? = null) {
        if (formToken != null) _formWrite.value = FormWrite.Saving(formToken)
        viewModelScope.launch {
            val result = mutex.withLock { write(action) }
            // The photo of the add form goes to the product after the write. A product that is not saved gets no photo.
            if (photo != null && result is WriteResult.Done && result.productId != null) adoptPhoto(result.productId, photo)
            if (formToken != null) {
                _formWrite.value = when (result) {
                    is WriteResult.Done -> FormWrite.Saved(formToken)
                    is WriteResult.Refused -> FormWrite.Failed(formToken, result.reason)
                    WriteResult.FreezeRefused, WriteResult.Failed -> FormWrite.Failed(formToken, null)
                }
            }
            val notice = when (result) {
                is WriteResult.Done -> result.message?.let { message ->
                    Notice(++noticeCount, message, undo = InventoryAction.Undo(result.changeIds).takeIf { result.undoable })
                }
                // A form shows its failed write on the form.
                is WriteResult.Refused -> Notice(++noticeCount, NoticeMessage.Refused(result.reason)).takeIf { formToken == null }
                WriteResult.FreezeRefused -> Notice(++noticeCount, NoticeMessage.FreezeNotPermitted).takeIf { formToken == null }
                WriteResult.Failed -> Notice(++noticeCount, NoticeMessage.SaveFailed, retry = action).takeIf { formToken == null }
            }
            if (notice != null) _notice.value = notice
        }
    }

    /**
     * The snackbar closed the message. After that, "Undo" cannot bring back a deleted product or a removed photo, so
     * the photos that no product needs go.
     */
    fun noticeShown(id: Long) {
        _notice.update { if (it?.id == id) null else it }
        viewModelScope.launch {
            // The lock lets an undo of the message write first.
            val inventory = mutex.withLock { loaded?.inventory } ?: return@launch
            cleanPhotos(inventory)
        }
    }

    /** The person selected the button of the message: "Undo" or "Try again". */
    fun noticeAction(notice: Notice) {
        notice.undo?.let(::perform)
        notice.retry?.let(::perform)
        notice.restorePhoto?.let { removed -> viewModelScope.launch { photoStore.restore(removed) } }
    }

    /**
     * Makes the photo of the product from the picture at [uri], off the main thread, and replaces the photo that the
     * product had. The app reads the picture now and does not keep its address. A picture that cannot be read gives a
     * message, and the photo of the product stays.
     */
    fun setPhoto(productId: String, uri: Uri) {
        _photoImports.update { it + productId }
        viewModelScope.launch {
            val failed = try {
                photoStore.save(productId) { out -> photoEncoder.encode(uri, out) }
                false
            } catch (_: IOException) {
                true
            } catch (_: SecurityException) {
                true
            } catch (_: IllegalArgumentException) {
                true
            } finally {
                _photoImports.update { it - productId }
                discardCapture(uri)
            }
            if (failed) _notice.value = Notice(++noticeCount, NoticeMessage.PhotoFailed)
        }
    }

    /**
     * Makes the photo of the add form with the [token] from the picture at [uri], off the main thread. The product does
     * not exist yet: [perform] gives the photo to the product after the save. A picture that cannot be read gives a
     * message, and the form keeps the photo that it had.
     */
    fun makeFormPhoto(token: String, uri: Uri) {
        _formPhotos.update { it + (token to FormPhoto.Making) }
        viewModelScope.launch {
            val photo = try {
                photoStore.prepare { out -> photoEncoder.encode(uri, out) }
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            } finally {
                discardCapture(uri)
            }
            _formPhotos.update { if (photo == null) it - token else it + (token to FormPhoto.Ready(photo)) }
            if (photo == null) _notice.value = Notice(++noticeCount, NoticeMessage.PhotoFailed)
        }
    }

    /** The form with the [token] took its photo. */
    fun formPhotoRead(token: String) = _formPhotos.update { if (it[token] is FormPhoto.Ready) it - token else it }

    /** Deletes a photo of the add form that no product got: the person removed it or selected another. */
    fun discardFormPhoto(photo: PreparedPhoto) {
        viewModelScope.launch {
            try {
                photoStore.discard(photo)
            } catch (_: IOException) {
                // The cleanup at the next start deletes it.
            }
        }
    }

    /** Gives the photo of the add form to the product that the form saved. */
    private suspend fun adoptPhoto(productId: String, photo: PreparedPhoto) {
        try {
            photoStore.adopt(productId, photo)
        } catch (_: IOException) {
            _notice.value = Notice(++noticeCount, NoticeMessage.PhotoFailed)
        }
    }

    /** Deletes the file of a picture of the camera app. The app keeps only the photo that it made from it. */
    private suspend fun discardCapture(uri: Uri) {
        try {
            cameraCaptures.discard(uri)
        } catch (_: IOException) {
            // The cleanup at the next start deletes it.
        }
    }

    /** Makes the address of a new file for a picture of the camera app. */
    suspend fun newCameraCapture(): Uri = cameraCaptures.newCapture()

    /** Turns the wallpaper colours on or off. */
    fun setWallpaperColours(on: Boolean) = settingsAction {
        appearanceStore.updateData { it.copy(wallpaperColours = on) }
    }

    /** Removes the product from the recent foods of the add form, until it is added, used, or thrown away again. */
    fun hideRecent(productId: String) = settingsAction {
        val at = now()
        recentStore.updateData { it.copy(hidden = it.hidden + (productId to at)) }
    }

    /** Removes the photo of the product. The message has "Undo". */
    fun removePhoto(productId: String) {
        viewModelScope.launch {
            _notice.value = try {
                val removed = photoStore.remove(productId) ?: return@launch
                Notice(++noticeCount, NoticeMessage.PhotoRemoved, restorePhoto = removed)
            } catch (_: IOException) {
                Notice(++noticeCount, NoticeMessage.PhotoNotRemoved)
            }
        }
    }

    /** Deletes the photos of the products that are not in the [inventory], and the files that no photo needs. */
    private fun cleanPhotos(inventory: Inventory) {
        val products = inventory.products.mapTo(HashSet()) { it.id }
        viewModelScope.launch {
            try {
                photoStore.clean(products)
            } catch (_: IOException) {
                // The next cleanup tries again.
            }
        }
    }

    /**
     * Finds the product of a scanned or typed barcode, in the form of [com.cvke.fridge.lookup.Barcodes]. A product in
     * the inventory with the barcode comes first, with no network. Then the product lookup: the cache on the phone, and
     * then Open Food Facts. A new lookup replaces a lookup that runs. The printed date of a GS1 2D barcode goes with the
     * result to the add form. The lookup sends only the barcode.
     *
     * When the lookup pause is on ([ProductLookup]), the add form opens at once with the barcode and no lookup.
     * [again] is true for "Try again": the lookup then sends a request also in the pause.
     */
    fun lookUp(code: ScannedCode, again: Boolean = false) {
        val barcode = code.barcode
        lookupJob?.cancel()
        _lookup.value = LookupState.Looking(code)
        lookupJob = viewModelScope.launch {
            val ready = _state.value as? FridgeUiState.Ready
            val known = ready?.let { ScannedFoods.productWithBarcode(it.inventory.products, barcode) }
            _lookup.value = if (known != null) {
                LookupState.Done(++lookupCount, Scanned(barcode, ScanSource.IN_INVENTORY).withDate(code), known.id)
            } else {
                when (val result = productLookup.find(barcode, again)) {
                    is LookupResult.Found -> {
                        // The table of foods of the newest state, for the expiry estimate.
                        val foods = (_state.value as? FridgeUiState.Ready)?.foods ?: FoodTable(emptyList())
                        val hints = storageHints ?: readHints().also { storageHints = it }
                        val scanned = withContext(work) { ScannedFoods.found(barcode, result.product, foods, hints) }
                        LookupState.Done(++lookupCount, scanned.withDate(code), null)
                    }
                    LookupResult.NotFound -> LookupState.Done(++lookupCount, Scanned(barcode, ScanSource.NOT_FOUND).withDate(code), null)
                    is LookupResult.Failed -> LookupState.Failed(code, result.failure)
                    LookupResult.Paused -> LookupState.Done(++lookupCount, Scanned(barcode, ScanSource.LOOKUP_PAUSED).withDate(code), null)
                }
            }
        }
    }

    /** The printed date that the date scanner read for a form: the form with the [token] puts it in its expiry date. */
    fun dateScanned(token: String, date: ScannedDate) = _scannedDates.update { it + (token to date) }

    /** The form with the [token] put the scanned date in its expiry date. */
    fun scannedDateRead(token: String) = _scannedDates.update { it - token }

    /**
     * The table of the before-date tips. A tip is not necessary for the screen of a food: when the table cannot be
     * read, the screens show no tip.
     */
    private suspend fun readTips(): BeforeDateTips = try {
        readBeforeDateTips()
    } catch (_: IOException) {
        NO_TIPS
    } catch (_: IllegalArgumentException) {
        NO_TIPS
    }

    /**
     * The table for the storage hint. The storage hint is not necessary for the add form: when the table cannot be
     * read, the scan has no storage hint.
     */
    private suspend fun readHints(): StorageHints = try {
        readStorageHints()
    } catch (_: IOException) {
        StorageHints(emptyList(), emptyMap())
    } catch (_: IllegalArgumentException) {
        StorageHints(emptyList(), emptyMap())
    }

    /** Stops the lookup that runs, and forgets its result. */
    fun cancelLookup() {
        lookupJob?.cancel()
        lookupJob = null
        _lookup.value = LookupState.Idle
    }

    /** The scanner opened the add form for the result [id]. */
    fun lookupShown(id: Long) = _lookup.update { if (it is LookupState.Done && it.id == id) LookupState.Idle else it }

    /** The form read the result of its write. */
    fun formWriteRead(token: String) = _formWrite.update { current ->
        val done = current is FormWrite.Saved && current.token == token || current is FormWrite.Failed && current.token == token
        if (done) FormWrite.Idle else current
    }

    /** Turns reminders on or off. [fromOffer] is true for the offer on Home, which then says that reminders are on. */
    fun setRemindersOn(on: Boolean, fromOffer: Boolean = false) = settingsAction {
        reminders.setEnabled(on)
        if (on && fromOffer) _notice.value = Notice(++noticeCount, NoticeMessage.RemindersOn)
    }

    fun setReminderTime(minuteOfDay: Int) = settingsAction { reminders.setTime(minuteOfDay) }

    fun setReminderLeadDays(days: Int) = settingsAction { reminders.setLeadDays(days) }

    /** Home does not offer reminders again, and says where the switch is. */
    fun dismissReminderOffer() = settingsAction {
        reminders.dismissOffer()
        _notice.value = Notice(++noticeCount, NoticeMessage.RemindersInSettings)
    }

    /** The app asked Android for the notification permission. */
    fun notificationPermissionAsked() = settingsAction { reminders.permissionAsked() }

    /** Shows the reminder of today now. Only the debug build has a control for it. */
    fun sendTestReminder() = settingsAction {
        _notice.value = Notice(++noticeCount, NoticeMessage.TestReminder(reminders.sendTest()))
    }

    /** A tap on the reminder: My Fridge with the food that is expiring or expired. */
    fun showAttention() {
        _showRequest.value = ShowRequest(++showCount, setOf(Freshness.EXPIRING, Freshness.EXPIRED))
    }

    fun showRequestDone(id: Long) = _showRequest.update { if (it?.id == id) null else it }

    /** Runs a change of the settings. A settings file that cannot be written gives a message. */
    private fun settingsAction(action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (_: IOException) {
                _notice.value = Notice(++noticeCount, NoticeMessage.SettingsNotSaved)
            }
        }
    }

    /** Changes the reminder in the notification shade for the new inventory, after the screens have it. */
    private fun inventoryChanged(inventory: Inventory) {
        viewModelScope.launch {
            try {
                reminders.inventoryChanged(inventory)
            } catch (_: IOException) {
                // The reminder in the shade stays as it is. The next reminder reads the settings again.
            }
        }
    }

    private sealed interface WriteResult {
        /** [productId] is the product of an [InventoryAction.AddFood], also when the action made the product. */
        data class Done(
            val changeIds: List<String>,
            val message: NoticeMessage?,
            val undoable: Boolean,
            val productId: String? = null,
        ) : WriteResult

        data class Refused(val reason: RejectionReason) : WriteResult

        /** The freeze check does not permit the move to a freezer. Nothing is in the change log. */
        data object FreezeRefused : WriteResult

        data object Failed : WriteResult
    }

    private suspend fun write(action: InventoryAction): WriteResult {
        val current = loaded ?: return WriteResult.Failed
        val date = today()
        val planned = when (val plan = InventoryActions.plan(action, current.inventory, date, current.foods, newId)) {
            is Planned.Refused -> return WriteResult.Refused(plan.reason)
            Planned.FreezeRefused -> return WriteResult.FreezeRefused
            is Planned.Changes -> plan
        }
        val added = NewChanges.stampAfter(planned.bodies, current.maxAt, now(), current.origin, newId)
        val canAppend = canIncrementallyAppend(added, current)

        // The replay runs before the write. A change that the core rejects does not go into the change log.
        val inventory = withContext(work) {
            if (canAppend) {
                current.inventory.applyAppended(added)
            } else {
                val combined = ArrayList<Change>(current.changes.size + added.size)
                combined.addAll(current.changes)
                combined.addAll(added)
                Inventory.replay(combined)
            }
        }
        NewChanges.rejection(current.inventory, inventory)?.let { return WriteResult.Refused(it) }
        try {
            changeLog.append(added)
        } catch (_: IOException) {
            return WriteResult.Failed
        } catch (_: IllegalArgumentException) {
            return WriteResult.Failed
        }

        val previousInventory = current.inventory
        val previousReady = current.ready
        val nextReady = withContext(work) {
            val nextDate = today()
            val sample = current.hasSample || added.any { it.origin == SAMPLE_ORIGIN }
            var lastAdded = current.lastAdded
            for (i in added.indices) {
                val c = added[i]
                if (c.origin == current.origin && c.body is ChangeBody.BatchAdded) {
                    if (lastAdded == null || c.at > lastAdded.at || (c.at == lastAdded.at && c.id > lastAdded.id)) {
                        lastAdded = c
                    }
                }
            }
            val lastAreaId = (lastAdded?.body as? ChangeBody.BatchAdded)?.batch?.storageAreaId?.takeIf { areaId ->
                inventory.storageAreas.any { it.id == areaId }
            }

            val productDisplayChanged = added.any { change ->
                val body = change.body as? ChangeBody.ProductSaved ?: return@any false
                val prev = previousInventory.product(body.product.id) ?: return@any false
                prev.name != body.product.name || prev.category != body.product.category || prev.unit != body.product.unit
            }
            val historyInvalidated = !canAppend || productDisplayChanged ||
                added.any { it.body is ChangeBody.ProductDeleted || it.body is ChangeBody.BatchDeleted }

            val nextHistory = if (previousReady != null && !historyInvalidated) {
                val prevSize = previousInventory.history.size
                val newEntries = if (inventory.history.size > prevSize) {
                    inventory.history.subList(prevSize, inventory.history.size)
                } else {
                    emptyList()
                }
                previousReady.history.appendEntries(newEntries, inventory, nextDate) ?: HistoryContent.of(inventory, nextDate)
            } else {
                HistoryContent.of(inventory, nextDate)
            }

            val nextRecent = if (previousReady != null && canAppend) {
                AddAgain.updateRecent(previousReady.recent, added, inventory)
            } else {
                null
            }

            val singleProductId = if (previousReady != null && canAppend && previousReady.today == nextDate) {
                singleAffectedProductId(added, previousInventory, inventory)
            } else {
                null
            }
            val content = if (singleProductId != null) {
                InventoryContent.updateProduct(previousReady!!.content, singleProductId, inventory, nextDate, current.foods, sample)
            } else {
                InventoryContent.of(inventory, nextDate, current.foods, sample)
            }
            val currentTips = tips ?: NO_TIPS
            current.recordAppended(added, inventory, previousReady ?: FridgeUiState.Ready(
                content = content,
                history = nextHistory,
                today = nextDate,
                inventory = inventory,
                foods = current.foods,
                lastAreaId = lastAreaId,
                recent = emptyList(),
                tips = currentTips,
            ))
            val recent = nextRecent ?: AddAgain.recent(current.changes, inventory)
            FridgeUiState.Ready(
                content = content,
                history = nextHistory,
                today = nextDate,
                inventory = inventory,
                foods = current.foods,
                lastAreaId = lastAreaId,
                recent = recent,
                tips = currentTips,
            ).also { current.ready = it }
        }
        _state.value = nextReady
        if (previousReady == null || nextReady.history !== previousReady.history) {
            warmHistoryAsync(nextReady.history)
        }
        inventoryChanged(inventory)
        val productId = (action as? InventoryAction.AddFood)?.let { add ->
            add.productId ?: planned.bodies.firstNotNullOfOrNull { (it as? ChangeBody.ProductSaved)?.product?.id }
        }
        return WriteResult.Done(added.map(Change::id), planned.message, planned.undoable, productId)
    }

    private suspend fun ready(loaded: Loaded): FridgeUiState.Ready = withContext(work) { buildReady(loaded) }

    private fun buildReady(loaded: Loaded): FridgeUiState.Ready {
        val date = today()
        val lastAreaId = (loaded.lastAdded?.body as? ChangeBody.BatchAdded)?.batch?.storageAreaId?.takeIf { areaId ->
            loaded.inventory.storageAreas.any { it.id == areaId }
        }
        return FridgeUiState.Ready(
            content = InventoryContent.of(loaded.inventory, date, loaded.foods, loaded.hasSample),
            // The list and the summaries are ready before the person opens History, so a long history does not make
            // the screen wait. The calculation is off the main thread.
            history = HistoryContent.of(loaded.inventory, date),
            today = date,
            inventory = loaded.inventory,
            foods = loaded.foods,
            lastAreaId = lastAreaId,
            recent = AddAgain.recent(loaded.changes, loaded.inventory),
            tips = tips ?: NO_TIPS,
        )
    }

    /** Precomputes History filters and summaries off the main thread without blocking write latency. */
    private fun warmHistoryAsync(history: HistoryContent) {
        historyWarmJob?.cancel()
        historyWarmJob = viewModelScope.launch(work) { history.warmUp() }
    }

    /** True when [added] satisfies all preconditions for [Inventory.applyAppended] to match full [Inventory.replay]. */
    private fun canIncrementallyAppend(added: List<Change>, current: Loaded): Boolean {
        if (added.isEmpty()) return false
        val unresolvedUndos = current.inventory.unresolvedUndoTargets
        var prevAt = current.maxAt
        var seenInBatch: HashSet<String>? = null
        for (i in added.indices) {
            val c = added[i]
            if (c.body is ChangeBody.ChangeUndone) return false
            if (c.id in current.changeIds) return false
            if (unresolvedUndos.isNotEmpty() && c.id in unresolvedUndos) return false
            if (prevAt != null && c.at <= prevAt) return false
            if (added.size > 1) {
                val set = seenInBatch ?: HashSet<String>(added.size * 2).also { seenInBatch = it }
                if (!set.add(c.id)) return false
            }
            prevAt = c.at
        }
        return true
    }

    /**
     * Returns the single product identifier affected by [added], or null if multiple products or storage areas were
     * affected.
     */
    private fun singleAffectedProductId(added: List<Change>, previous: Inventory, next: Inventory): String? {
        var productId: String? = null
        for (i in added.indices) {
            val pid = when (val body = added[i].body) {
                is ChangeBody.ProductSaved -> body.product.id
                is ChangeBody.ProductDeleted -> body.productId
                is ChangeBody.BatchAdded -> body.batch.productId
                is ChangeBody.BatchEdited -> next.batch(body.batchId)?.productId ?: previous.batch(body.batchId)?.productId ?: return null
                is ChangeBody.BatchOpened -> next.batch(body.batchId)?.productId ?: previous.batch(body.batchId)?.productId ?: return null
                is ChangeBody.BatchFrozen -> next.batch(body.batchId)?.productId ?: previous.batch(body.batchId)?.productId ?: return null
                is ChangeBody.BatchThawed -> next.batch(body.batchId)?.productId ?: previous.batch(body.batchId)?.productId ?: return null
                is ChangeBody.BatchUsed -> next.batch(body.batchId)?.productId ?: previous.batch(body.batchId)?.productId ?: return null
                is ChangeBody.BatchThrownAway -> next.batch(body.batchId)?.productId ?: previous.batch(body.batchId)?.productId ?: return null
                is ChangeBody.BatchDeleted -> previous.batch(body.batchId)?.productId ?: return null
                is ChangeBody.StorageAreaSaved, is ChangeBody.StorageAreaDeleted, is ChangeBody.ChangeUndone -> return null
            }
            if (productId == null) {
                productId = pid
            } else if (productId != pid) {
                return null
            }
        }
        return productId
    }

    companion object {
        /** The origin of the changes that the debug build writes as a sample. No phone has this identifier. */
        const val SAMPLE_ORIGIN = "sample"
    }
}
