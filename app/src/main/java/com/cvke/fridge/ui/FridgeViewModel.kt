// Load the inventory and its search data and apply changes for the screens.
package com.cvke.fridge.ui

import com.cvke.fridge.EntryPoint
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cvke.fridge.backup.LocalBackup
import com.cvke.fridge.backup.PhotoProgress
import com.cvke.fridge.backup.PreparedRestore
import com.cvke.fridge.core.BeforeDateTips
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Change
import com.cvke.fridge.core.ChangeBody
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.Inventory
import com.cvke.fridge.core.StorageHints
import com.cvke.fridge.data.ChangeLogStore
import com.cvke.fridge.data.InventoryChanged
import com.cvke.fridge.data.PhoneId
import com.cvke.fridge.history.HistoryContent
import com.cvke.fridge.household.HouseholdKeys
import com.cvke.fridge.household.HouseholdLog
import com.cvke.fridge.household.HouseholdSharing
import com.cvke.fridge.household.PhoneLink
import com.cvke.fridge.household.ShareSession
import com.cvke.fridge.household.SharedInventory
import com.cvke.fridge.inventory.AddAgain
import com.cvke.fridge.inventory.AddReceipt
import com.cvke.fridge.inventory.BatchSplits
import com.cvke.fridge.inventory.FoodCatalog
import com.cvke.fridge.inventory.FoodStock
import com.cvke.fridge.inventory.InventoryAction
import com.cvke.fridge.inventory.InventoryActions
import com.cvke.fridge.inventory.NewChanges
import com.cvke.fridge.inventory.NoticeMessage
import com.cvke.fridge.inventory.Planned
import com.cvke.fridge.inventory.RecentFood
import com.cvke.fridge.inventory.ReceiptReview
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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface FridgeUiState {
    data object Loading : FridgeUiState

    data object LoadFailed : FridgeUiState

    data class Ready(
        val content: InventoryContent,
        val history: HistoryContent,
        val today: CalendarDate,
        val inventory: Inventory,
        val foods: FoodTable,
        val stock: FoodStock?,
        val lastAreaId: String?,
        val recent: List<RecentFood> = emptyList(),
        val tips: BeforeDateTips = NO_TIPS,
    ) : FridgeUiState
}

val NO_TIPS = BeforeDateTips(emptyMap(), emptyList(), null)

sealed interface LookupState {
    data object Idle : LookupState

    data class Looking(val code: ScannedCode) : LookupState

    data class Done(val id: Long, val scanned: Scanned, val productId: String?) : LookupState

    data class Failed(val code: ScannedCode, val failure: LookupFailure) : LookupState
}

sealed interface FormPhoto {
    data object Making : FormPhoto

    data class Ready(val photo: PreparedPhoto) : FormPhoto
}

sealed interface FormWrite {
    fun blocksSave(token: String): Boolean = this is Saving || this is Saved && this.token == token

    data object Idle : FormWrite

    data class Saving(val token: String) : FormWrite

    data class Saved(val token: String) : FormWrite

    data class Failed(val token: String, val message: NoticeMessage) : FormWrite
}

internal fun MutableStateFlow<FormWrite>.beginSave(token: String): Boolean {
    val previous = value
    if (previous.blocksSave(token)) return false
    return compareAndSet(previous, FormWrite.Saving(token))
}

internal class ReceiptSession(val openAreaId: String?) {
    private val _review = MutableStateFlow<ReceiptReview?>(null)
    val review = _review.asStateFlow()

    fun update(previous: ReceiptReview?, next: ReceiptReview) {
        _review.compareAndSet(previous, next)
    }
}

class FridgeViewModel internal constructor(
    private val changeLog: ChangeLogStore,
    private val phoneId: PhoneId,
    readFoods: suspend () -> FoodTable,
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
    private val refreshWidgets: () -> Unit,
    private val backupStore: LocalBackup,
    householdKeys: HouseholdKeys,
    hasLocalAccess: () -> Boolean,
    homeWifi: () -> PhoneLink,
    awaitWifi: suspend () -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val work: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private val _state = MutableStateFlow<FridgeUiState>(FridgeUiState.Loading)
    val state: StateFlow<FridgeUiState> = _state.asStateFlow()

    internal val backup = BackupActions(viewModelScope, backupStore, ::restore) {
        _state.value = FridgeUiState.LoadFailed
    }

    private val notices = Notices(::cleanPhotos)
    val notice: StateFlow<Notice?> = notices.visible

    private val _formWrite = MutableStateFlow<FormWrite>(FormWrite.Idle)
    val formWrite: StateFlow<FormWrite> = _formWrite.asStateFlow()

    internal var receipt: ReceiptSession? = null
        private set

    internal fun startReceipt(openAreaId: String?) {
        receipt = ReceiptSession(openAreaId)
    }

    internal fun closeReceipt() {
        receipt = null
    }

    private val _lookup = MutableStateFlow<LookupState>(LookupState.Idle)
    val lookup: StateFlow<LookupState> = _lookup.asStateFlow()
    private var lookupJob: Job? = null
    private var lookupCount = 0L

    private val _scannedDates = MutableStateFlow<Map<String, ScannedDate>>(emptyMap())

    val scannedDates: StateFlow<Map<String, ScannedDate>> = _scannedDates.asStateFlow()

    val reminderSettings: StateFlow<ReminderSettings?> = reminders.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    class EntryRequest(val destination: EntryPoint)

    private val _entryRequest = MutableStateFlow<EntryRequest?>(null)
    val entryRequest = _entryRequest.asStateFlow()

    val photos: StateFlow<Map<String, ProductPhoto>> = photoStore.photos

    private val _photoImports = MutableStateFlow<Set<String>>(emptySet())

    val photoImports: StateFlow<Set<String>> = _photoImports.asStateFlow()

    private val _formPhotos = MutableStateFlow<Map<String, FormPhoto>>(emptyMap())

    val formPhotos: StateFlow<Map<String, FormPhoto>> = _formPhotos.asStateFlow()

    val appearance: StateFlow<AppearanceSettings?> = appearanceStore.asState(AppearanceSettingsSerializer.defaultValue, null) { it }

    val recentHidden = recentStore.asState(RecentSettingsSerializer.defaultValue, emptyMap()) { it.hidden }

    internal val receiptNames = recentStore.asState(RecentSettingsSerializer.defaultValue, emptyMap()) { it.receiptNames }

    fun forgetReceiptNames() = settingsAction {
        recentStore.updateData { it.copy(receiptNames = emptyMap()) }
    }

    private fun <T, R> DataStore<T>.asState(default: T, initial: R, transform: (T) -> R): StateFlow<R> = data
        .catch { failure -> if (failure is IOException) emit(default) else throw failure }
        .map { transform(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, initial)

    private class Loaded(
        val changes: List<Change>,
        val inventory: Inventory,
        val foods: FoodTable,
        val origin: String,
        val loadingFoods: Boolean = false,
    )

    private val mutex = Mutex()
    private var loaded: Loaded? = null
    private val foods = FoodCatalog(readFoods, work)
    private var tips: BeforeDateTips? = null
    private var storageHints: StorageHints? = null
    private var remoteRevision = 0L
    internal val sharing = HouseholdSharing(
        viewModelScope, householdKeys, hasLocalAccess, homeWifi, SharedInventory(::sharedChanges, ::installSharedChanges), awaitWifi,
    )

    private suspend fun sharedChanges(): List<Change> = mutex.withLock {
        val current = loaded ?: throw InventoryChanged()
        if (_state.value !is FridgeUiState.Ready || current.loadingFoods || notice.value?.stockUndoPending == true) {
            throw InventoryChanged()
        }
        current.changes
    }

    private suspend fun installSharedChanges(expected: List<Change>, log: HouseholdLog, session: ShareSession) {
        withContext(Dispatchers.Main.immediate) {
            mutex.withLock {
                val current = loaded ?: throw InventoryChanged()
                if (current.changes !== expected || _state.value !is FridgeUiState.Ready || notice.value?.stockUndoPending == true) {
                    throw InventoryChanged()
                }
                val next = Loaded(log.changes, log.inventory, current.foods, current.origin)
                val ready = buildReady(next)
                val transfer = currentCoroutineContext()
                withContext(NonCancellable) {
                    changeLog.installMerge(expected, next.changes) { move ->
                        transfer.ensureActive()
                        session.commit(move)
                    }
                    remoteRevision++
                    notices.endStockActions()
                    loaded = next
                    _state.value = ready
                    inventoryChanged(next.inventory)
                    cleanPhotos()
                }
            }
        }
    }

    internal fun stopSharing() {
        sharing.close()
        if (sharing.state.value.paired) notice.value?.takeIf { it.undo != null }?.let { noticeShown(it.id) }
    }

    override fun onCleared() {
        sharing.close()
    }

    private fun launchIo(errorNotice: NoticeMessage? = null, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (_: IOException) {
                errorNotice?.let { notices.post(it) }
            }
        }
    }

    init {
        viewModelScope.launch {
            notice.map { it?.stockUndoPending == true }.distinctUntilChanged().collect(sharing::holdForUndo)
        }
        launchIo { photoStore.read() }
        launchIo {
            photoStore.cleanPrepared()
            cameraCaptures.clean()
        }
        load()
        settingsAction { reminders.restore() }
    }

    fun load() {
        if (_state.value is FridgeUiState.LoadFailed) _state.value = FridgeUiState.Loading
        viewModelScope.launch {
            mutex.withLock {
                fileOperation(onFailure = { _state.value = FridgeUiState.LoadFailed }) {
                    val origin = phoneId.get()
                    val changes = changeLog.read()
                    val previous = loaded?.changes
                    if (previous != null && withContext(work) { previous != changes }) {
                        remoteRevision++
                        notices.endStockActions()
                    }
                    val inventory = withContext(work) { Inventory.replay(changes) }
                    val known = foods.loaded
                    if (known == null || tips == null) {
                        show(Loaded(changes, inventory, known ?: FoodTable(emptyList()), origin, loadingFoods = known == null))
                    }
                    val table = foods.forForms()
                    if (tips == null) tips = fileOperation({ NO_TIPS }) { readBeforeDateTips() }
                    inventoryChanged(inventory)
                    cleanPhotos()
                    show(Loaded(changes, inventory, table, origin))
                }
            }
        }
    }

    fun refreshToday() {
        val shown = _state.value as? FridgeUiState.Ready ?: return
        if (shown.today == today()) return
        viewModelScope.launch { mutex.withLock { loaded?.let { _state.value = buildReady(it) } } }
    }

    fun perform(action: InventoryAction, formToken: String? = null, photo: PreparedPhoto? = null) {
        if (action is InventoryAction.Undo) {
            val source = notice.value ?: return
            if (source.undo != action) return
            save(action, source = source)
            return
        }
        val shown = (_state.value as? FridgeUiState.Ready)?.inventory
        val request = when (action) {
            is InventoryAction.EditBatch -> action.copy(source = action.source ?: shown?.batch(action.edit.batchId))
            is InventoryAction.SaveProduct -> action.copy(source = action.source ?: shown?.product(action.product.id))
            else -> action
        }
        save(request, formToken, photo)
    }

    private fun save(
        action: InventoryAction,
        formToken: String? = null,
        photo: PreparedPhoto? = null,
        source: Notice? = null,
    ) {
        if (formToken != null && !_formWrite.beginSave(formToken)) return
        val revision = remoteRevision
        viewModelScope.launch {
            fun fail(message: NoticeMessage = NoticeMessage.SaveFailed) {
                if (formToken != null) {
                    _formWrite.value = FormWrite.Failed(formToken, message)
                } else if (message != NoticeMessage.StockChanged || notice.value == null) {
                    notices.post(message, retry = action.takeIf { message == NoticeMessage.SaveFailed })
                }
            }

            val plan = mutex.withLock {
                if (!notices.begin(action, source)) return@launch
                if (remoteRevision != revision) return@launch fail(NoticeMessage.StockChanged)
                val current = loaded ?: return@launch fail()
                val planned = withContext(work) { InventoryActions.plan(action, current.inventory, today(), current.foods, newId) }
                when (planned) {
                    is Planned.Refused -> return@launch fail(NoticeMessage.Refused(planned.reason))
                    Planned.FreezeRefused -> return@launch fail(NoticeMessage.FreezeNotPermitted)
                    Planned.StockChanged -> return@launch fail(NoticeMessage.StockChanged)
                    is Planned.Changes -> Unit
                }

                val (added, next) = withContext(work) {
                    val added = NewChanges.stamp(planned.bodies, current.changes, now(), current.origin, newId)
                    val changes = current.changes + added
                    added to Loaded(changes, Inventory.replay(changes), current.foods, current.origin)
                }
                NewChanges.rejection(current.inventory, next.inventory)?.let { return@launch fail(NoticeMessage.Refused(it)) }
                val saved = fileOperation(onFailure = { return@launch fail() }) { changeLog.appendIfUnchanged(current.changes, added) }
                if (!saved) {
                    load()
                    return@launch fail(NoticeMessage.StockChanged)
                }
                show(next)
                val message = planned.message
                val reported = if (action is AddReceipt && message is NoticeMessage.ReceiptAdded &&
                    (action.remembersNames || receiptNames.value.isNotEmpty())
                ) {
                    fileOperation(onFailure = { planned.copy(message = message.copy(namesFailed = true)) }) {
                        withContext(work) {
                            recentStore.updateData { it.copy(receiptNames = action.corrections(it.receiptNames, planned.bodies)) }
                        }
                        planned
                    }
                } else planned
                notices.saved(reported, added)
                if (action is InventoryAction.Undo) cleanPhotos()
                inventoryChanged(next.inventory)
                sharing.changed()
                planned
            }

            if (photo != null && action is InventoryAction.AddFood) {
                val id = action.productId ?: plan.bodies.firstNotNullOfOrNull { (it as? ChangeBody.ProductSaved)?.product?.id }
                if (id != null) adoptPhoto(id, photo)
            }
            if (formToken != null) _formWrite.value = FormWrite.Saved(formToken)
        }
    }

    fun noticeShown(id: Long) {
        if (notices.dismiss(id)) cleanPhotos()
    }

    fun noticeAction(notice: Notice) {
        val action = notice.undo ?: notice.retry
        if (action != null) {
            save(action, source = notice)
        } else if (notices.dismiss(notice.id)) {
            notice.restorePhoto?.let { removed -> viewModelScope.launch { photoStore.restore(removed) } }
            cleanPhotos()
        }
    }

    fun setPhoto(productId: String, uri: Uri) {
        _photoImports.update { it + productId }
        viewModelScope.launch {
            val photo = importPhoto(uri, productId) {
                photoStore.save(productId) { out -> photoEncoder.encode(uri, out) }
            }
            if (photo == null) notices.post(NoticeMessage.PhotoFailed)
        }
    }

    fun makeFormPhoto(token: String, uri: Uri) {
        _formPhotos.update { it + (token to FormPhoto.Making) }
        viewModelScope.launch {
            val photo = importPhoto(uri) { photoStore.prepare { out -> photoEncoder.encode(uri, out) } }
            _formPhotos.update { if (photo == null) it - token else it + (token to FormPhoto.Ready(photo)) }
            if (photo == null) notices.post(NoticeMessage.PhotoFailed)
        }
    }

    private suspend fun <T : Any> importPhoto(uri: Uri, productId: String? = null, save: suspend () -> T): T? = try {
        save()
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } finally {
        if (productId != null) _photoImports.update { it - productId }
        try {
            cameraCaptures.discard(uri)
        } catch (_: IOException) {
        }
    }

    fun formPhotoRead(token: String) = _formPhotos.update { if (it[token] is FormPhoto.Ready) it - token else it }

    fun discardFormPhoto(photo: PreparedPhoto) = launchIo { photoStore.discard(photo) }

    private suspend fun adoptPhoto(productId: String, photo: PreparedPhoto) {
        try {
            photoStore.adopt(productId, photo)
        } catch (_: IOException) {
            notices.post(NoticeMessage.PhotoFailed)
        }
    }

    suspend fun newCameraCapture(): Uri = cameraCaptures.newCapture()

    fun setWallpaperColours(on: Boolean) = settingsAction {
        appearanceStore.updateData { it.copy(wallpaperColours = on) }
        refreshWidgets()
    }

    fun hideRecent(productId: String) = settingsAction {
        val at = now()
        recentStore.updateData { it.copy(hidden = it.hidden + (productId to at)) }
    }

    fun removePhoto(productId: String) = launchIo(NoticeMessage.PhotoNotRemoved) {
        val removed = photoStore.remove(productId) ?: return@launchIo
        notices.post(NoticeMessage.PhotoRemoved, restorePhoto = removed)
    }

    private fun cleanPhotos() = launchIo {
        mutex.withLock {
            if (notice.value?.canRestorePhoto == true) return@withLock
            val inventory = loaded?.inventory ?: return@withLock
            withContext(work) { photoStore.clean(inventory.products.mapTo(HashSet()) { it.id }) }
        }
    }

    private suspend fun restore(preview: PreparedRestore, progress: PhotoProgress) = mutex.withLock {
        val log = preview.backup.log
        val table = foods.requireTable()
        if (tips == null) tips = fileOperation({ NO_TIPS }) { readBeforeDateTips() }
        val next = Loaded(log.changes, log.inventory, table, phoneId.get())
        val ready = buildReady(next)
        withContext(NonCancellable) {
            backupStore.install(preview, progress) {
                withContext(Dispatchers.Main.immediate) { sharing.beforeRestore() }
            }
            remoteRevision++
            notices.clear()
            _formWrite.value = FormWrite.Idle
            loaded = next
            _state.value = ready
            inventoryChanged(next.inventory)
        }
    }

    fun lookUp(code: ScannedCode, again: Boolean = false) {
        val barcode = code.barcode
        lookupJob?.cancel()
        _lookup.value = LookupState.Looking(code)
        lookupJob = viewModelScope.launch {
            val ready = _state.value as? FridgeUiState.Ready
            val known = withContext(work) {
                when {
                    ready == null -> null
                    ready.stock != null -> ready.stock.products.withBarcode(barcode)
                    else -> ScannedFoods.productWithBarcode(ready.inventory.products, barcode)
                }
            }
            _lookup.value = if (known != null) {
                LookupState.Done(++lookupCount, Scanned(barcode, ScanSource.IN_INVENTORY).withDate(code), known.id)
            } else {
                val result = productLookup.find(barcode, again)
                ensureActive()
                when (result) {
                    is LookupResult.Found -> {
                        val foods = (_state.value as? FridgeUiState.Ready)?.foods ?: FoodTable(emptyList())
                        val hints = storageHints ?: fileOperation({ StorageHints(emptyList(), emptyMap()) }) {
                            readStorageHints()
                        }.also { storageHints = it }
                        val scanned = withContext(work) {
                            ScannedFoods.found(barcode, result.product, foods, hints) { ensureActive() }
                        }
                        LookupState.Done(++lookupCount, scanned.withDate(code), null)
                    }
                    LookupResult.NotFound -> LookupState.Done(++lookupCount, Scanned(barcode, ScanSource.NOT_FOUND).withDate(code), null)
                    is LookupResult.Failed -> LookupState.Failed(code, result.failure)
                    LookupResult.Paused -> LookupState.Done(++lookupCount, Scanned(barcode, ScanSource.LOOKUP_PAUSED).withDate(code), null)
                }
            }
        }
    }

    fun dateScanned(token: String, date: ScannedDate) = _scannedDates.update { it + (token to date) }

    fun scannedDateRead(token: String) = _scannedDates.update { it - token }

    private inline fun <T> fileOperation(onFailure: () -> T, block: () -> T): T = try {
        block()
    } catch (_: IOException) {
        onFailure()
    } catch (_: IllegalArgumentException) {
        onFailure()
    }

    fun cancelLookup() {
        lookupJob?.cancel()
        lookupJob = null
        _lookup.value = LookupState.Idle
    }

    fun lookupShown(id: Long) = _lookup.update { if (it is LookupState.Done && it.id == id) LookupState.Idle else it }

    fun setRemindersOn(on: Boolean, fromOffer: Boolean = false) = settingsAction {
        reminders.setEnabled(on)
        if (on && fromOffer) notices.post(NoticeMessage.RemindersOn)
    }

    fun setReminderTime(minuteOfDay: Int) = settingsAction { reminders.setTime(minuteOfDay) }

    fun setReminderLeadDays(days: Int) = settingsAction { reminders.setLeadDays(days) }

    fun dismissReminderOffer() = settingsAction {
        reminders.dismissOffer()
        notices.post(NoticeMessage.RemindersInSettings)
    }

    fun notificationPermissionAsked() = settingsAction { reminders.permissionAsked() }

    fun sendTestReminder() = settingsAction {
        notices.post(NoticeMessage.TestReminder(reminders.sendTest()))
    }

    fun requestEntry(destination: EntryPoint) {
        _entryRequest.value = EntryRequest(destination)
    }

    fun showRequestDone(request: EntryRequest) {
        _entryRequest.compareAndSet(request, null)
    }

    private fun settingsAction(action: suspend () -> Unit) = launchIo(NoticeMessage.SettingsNotSaved, action)

    private fun inventoryChanged(inventory: Inventory) {
        refreshWidgets()
        launchIo { reminders.inventoryChanged(inventory) }
    }

    private suspend fun show(next: Loaded) {
        val ready = buildReady(next)
        loaded = next
        _state.value = ready
    }

    private suspend fun buildReady(loaded: Loaded): FridgeUiState.Ready = withContext(work) {
        val date = today()
        val sample = loaded.changes.any { it.origin == SAMPLE_ORIGIN }
        val splitSources = BatchSplits.sources(loaded.changes)
        val recent = AddAgain.recent(loaded.changes, loaded.inventory, loaded.origin, splitSources)
        val previous = _state.value as? FridgeUiState.Ready
        val stock = when {
            loaded.loadingFoods -> null
            previous?.inventory === loaded.inventory && previous.foods === loaded.foods && previous.stock != null -> previous.stock
            else -> FoodStock.of(loaded.inventory, previous?.stock, splitSources, recent.purchaseAreas)
        }
        FridgeUiState.Ready(
            content = InventoryContent.of(loaded.inventory, date, loaded.foods, sample),
            history = HistoryContent.of(loaded.inventory, date),
            today = date,
            inventory = loaded.inventory,
            foods = loaded.foods,
            stock = stock,
            lastAreaId = recent.lastAreaId,
            recent = recent.foods,
            tips = tips ?: NO_TIPS,
        )
    }

    companion object {
        const val SAMPLE_ORIGIN = "sample"
    }
}
