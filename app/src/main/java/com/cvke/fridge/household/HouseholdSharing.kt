// Run sharing only while the app is open and the person permits access to this Wi-Fi.
package com.cvke.fridge.household

import com.cvke.fridge.data.InventoryChanged
import java.io.IOException
import java.net.Socket
import java.security.GeneralSecurityException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

internal enum class SharingStatus {
    CHECKING, OFF, ACCESS, WIFI, SETUP, ADDRESS, REVIEW_WIFI, LISTENING, CONNECTING, VERIFY, APPROVING,
    WAITING, SYNCING, SYNCED, SAVED_HERE, PAUSED, CONFLICT, FAILED, INCOMPATIBLE, PAIR_AGAIN, OFF_FAILED,
}

internal data class SharingState(
    val status: SharingStatus = SharingStatus.CHECKING,
    val paired: Boolean = false,
    val wifi: WifiApproval? = null,
    val peer: String? = null,
    val code: String? = null,
    val conflict: Conflict? = null,
    val lastSync: Long? = null,
    val retryNotice: SharingStatus? = null,
    val review: StockReview? = null,
    val approved: Boolean = false,
    val different: Boolean = false,
    val resolved: List<StockResult> = emptyList(),
) {
    val notice: SharingStatus?
        get() = if (!paired) null else when (status) {
            SharingStatus.CHECKING, SharingStatus.CONNECTING, SharingStatus.WAITING, SharingStatus.SYNCING -> retryNotice
            SharingStatus.WIFI, SharingStatus.CONFLICT, SharingStatus.ACCESS, SharingStatus.REVIEW_WIFI,
            SharingStatus.ADDRESS, SharingStatus.FAILED, SharingStatus.PAIR_AGAIN, SharingStatus.SAVED_HERE,
            SharingStatus.INCOMPATIBLE, SharingStatus.OFF_FAILED -> status
            else -> null
        }
}

internal class HouseholdSharing(
    private val scope: CoroutineScope,
    private val keys: HouseholdKeys,
    private val allowed: () -> Boolean,
    private val currentLink: () -> PhoneLink,
    private val stock: SharedInventory,
    private val awaitWifi: suspend () -> Unit,
) {
    private enum class Request { OPEN, SETUP, HOST, JOIN, APPROVE_WIFI, RESUME }
    private enum class Trigger { OPEN, SYNC }

    private val control = scope.coroutineContext.minusKey(Job)
    private val screen = MutableStateFlow(SharingState())
    val state = screen.asStateFlow()
    private var foreground = false
    private var busy = false
    private var undoPending = false
    private var changing = false
    private var work: Job? = null
    private var reconnect: Job? = null
    private var session: ShareSession? = null
    private var answer: CompletableDeferred<Boolean>? = null
    private var requests: Channel<Trigger>? = null

    fun open() {
        if (foreground) {
            if (session != null && !allowed()) start(Request.OPEN)
            return
        }
        foreground = true
        start(Request.OPEN)
    }

    fun close() {
        foreground = false
        stop()
    }

    fun protectEdits(protect: Boolean) {
        if (busy == protect) return
        busy = protect
        if (busy) stop() else if (screen.value.status != SharingStatus.OFF) start(Request.OPEN)
    }

    fun setup() = start(Request.SETUP)

    fun host() = start(Request.HOST)

    fun join(address: String) = start(Request.JOIN, address)

    fun approveWifi(address: String) = start(Request.APPROVE_WIFI, address)

    fun confirm(code: String) {
        val current = screen.value
        if (current.status != SharingStatus.VERIFY || code != current.code) return
        screen.value = current.copy(status = SharingStatus.APPROVING, code = null)
        answer?.complete(true)
    }

    fun cancel() = unpair()

    fun leaveSetup() {
        val current = screen.value
        if (current.review != null || stock.approved != null) return start(Request.OPEN)
        stock.resolved = emptyList()
        if (current.resolved.isNotEmpty()) screen.value = current.copy(resolved = emptyList())
        if (current.status == SharingStatus.APPROVING && !current.paired) return cancel()
        if ((!current.paired && current.status != SharingStatus.OFF) ||
            current.status == SharingStatus.REVIEW_WIFI || current.status == SharingStatus.ADDRESS
        ) start(Request.OPEN)
    }

    fun holdForUndo(pending: Boolean) {
        if (undoPending == pending) return
        undoPending = pending
        if (!pending) changed()
    }

    fun changed() {
        if (!undoPending) requests?.trySend(Trigger.SYNC)
    }

    fun retry() {
        if (requests?.trySend(Trigger.SYNC)?.isSuccess != true) start(Request.RESUME)
    }

    fun confirm(decision: StockDecision) {
        val current = screen.value
        if (current.review?.matches(decision.review) != true || current.approved || !foreground || busy || changing) return
        stock.approved = decision
        screen.value = current.copy(approved = true, different = false)
        retry()
    }

    fun reconsider() {
        if (screen.value.approved) start(Request.OPEN)
    }

    fun pause() = changeSettings(pause = true)

    fun unpair() = changeSettings(pause = false)

    private fun changeSettings(pause: Boolean) {
        if (changing) return
        changing = true
        stop()
        screen.value = SharingState()
        scope.launch {
            try {
                withContext(NonCancellable) {
                    if (pause) {
                        val phone = keys.load() ?: throw PairingLost()
                        keys.save(phone.pause(), ShareSession())
                        screen.value = SharingState(SharingStatus.PAUSED, paired = true)
                    } else {
                        keys.erase()
                        stock.forget()
                        screen.value = SharingState(SharingStatus.OFF)
                    }
                }
            } catch (_: Exception) {
                screen.value = SharingState(SharingStatus.OFF_FAILED, paired = true)
            } finally {
                changing = false
            }
        }
    }

    suspend fun beforeRestore() {
        stop()
        try {
            keys.erase()
            stock.forget()
            screen.value = SharingState(SharingStatus.OFF)
        } catch (failure: Exception) {
            screen.value = SharingState(SharingStatus.OFF_FAILED, paired = true)
            throw IOException("Cannot remove the pairing", failure)
        }
    }

    private fun stop() {
        reconnect?.cancel()
        reconnect = null
        session?.stop()
        stock.approved = null
        stock.resolved = emptyList()
        screen.value = screen.value.copy(review = null, approved = false, different = false, resolved = emptyList())
        session = null
        requests?.close()
        requests = null
        answer?.cancel()
        answer = null
        work?.cancel()
    }

    private fun start(request: Request, address: String? = null) {
        if (!foreground || busy || changing || screen.value.status == SharingStatus.OFF_FAILED) return
        val previous = work
        val pairedBefore = screen.value.paired
        val reviewed = screen.value.wifi
        val checking = SharingState(paired = pairedBefore, lastSync = screen.value.lastSync, retryNotice = screen.value.notice)
        stop()
        screen.value = checking
        work = scope.launch {
            previous?.join()
            try {
                val phone = keys.load()
                if (phone == null && pairedBefore) throw PairingLost()
                if (phone == null && request == Request.OPEN) {
                    screen.value = SharingState(SharingStatus.OFF)
                    return@launch
                }
                if (phone?.paused == true && request == Request.OPEN) {
                    screen.value = SharingState(SharingStatus.PAUSED, paired = true)
                    return@launch
                }
                val base = checking.copy(paired = phone != null, peer = phone?.address)
                screen.value = base
                if (!allowed()) throw SecurityException()
                val link = withContext(Dispatchers.IO) { currentLink() }
                val ready = base.copy(wifi = link.approval)
                val entering = request == Request.HOST || request == Request.JOIN
                val accepting = request == Request.APPROVE_WIFI && reviewed == link.approval
                when {
                    phone == null && (!entering || reviewed != link.approval) ->
                        screen.value = ready.copy(status = SharingStatus.SETUP)
                    phone != null && !accepting && (request == Request.APPROVE_WIFI ||
                        !phone.approved(link.approval) || request == Request.SETUP) ->
                        screen.value = ready.copy(status = SharingStatus.REVIEW_WIFI)
                    else -> {
                        val access = keys.begin { allowed() && link.active() }
                        session = access
                        screen.value = ready.copy(status = SharingStatus.CONNECTING)
                        val signals = Channel<Trigger>(Channel.CONFLATED)
                        requests = signals
                        withContext(Dispatchers.IO) {
                            link.observe { networkChanged(access) }.use {
                                access.check()
                                val paired = when {
                                    phone == null -> pair(link, address, access)
                                    accepting || phone.paused -> {
                                        val host = link.peer(address ?: phone.address)
                                        PairedPhone(phone.identity, phone.peer, link.approval, host.hostAddress!!).also {
                                            keys.save(it, access)
                                        }
                                    }
                                    else -> phone
                                }
                                serve(link, paired, access, signals, initiate = request != Request.HOST)
                            }
                        }
                    }
                }
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                val old = screen.value
                val status = when (failure) {
                    is SecurityException -> SharingStatus.ACCESS
                    is NoWifi, is SessionEnded -> if (allowed()) SharingStatus.WIFI else SharingStatus.ACCESS
                    is InvalidAddress -> SharingStatus.ADDRESS
                    is IncompatiblePhone -> SharingStatus.INCOMPATIBLE
                    is PairingLost, is PeerChanged, is GeneralSecurityException -> SharingStatus.PAIR_AGAIN
                    else -> if (old.paired && old.status == SharingStatus.APPROVING) SharingStatus.SAVED_HERE else SharingStatus.FAILED
                }
                screen.value = old.copy(
                    status = status,
                    paired = old.paired || failure is PairingLost,
                    peer = if (failure is InvalidAddress) address ?: old.peer else old.peer,
                    code = null,
                )
                if (status == SharingStatus.WIFI) watchForWifi(resume = request == Request.RESUME)
            } finally {
                if (work == currentCoroutineContext()[Job]) {
                    session?.stop()
                    session = null
                    requests?.close()
                    requests = null
                    answer = null
                }
            }
        }
    }

    private fun networkChanged(access: ShareSession) {
        access.stop()
        scope.launch {
            if (session !== access) return@launch
            stop()
            screen.value = screen.value.copy(status = if (allowed()) SharingStatus.WIFI else SharingStatus.ACCESS, code = null)
            watchForWifi()
        }
    }

    private fun watchForWifi(resume: Boolean = false) {
        val state = screen.value
        if (!foreground || busy || changing || !state.paired || state.status != SharingStatus.WIFI) return
        reconnect?.cancel()
        reconnect = scope.launch {
            try {
                withContext(Dispatchers.IO) { awaitWifi() }
                if (screen.value === state) start(if (resume) Request.RESUME else Request.OPEN)
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                if (screen.value === state) {
                    val status = if (failure is SecurityException) SharingStatus.ACCESS else SharingStatus.FAILED
                    screen.value = state.copy(status = status)
                }
            }
        }
    }

    private suspend fun pair(link: PhoneLink, address: String?, access: ShareSession): PairedPhone {
        val peer = address?.let(link::peer)
        val identity = keys.generate(access)
        var paired: PairedPhone? = null
        suspend fun verify(socket: Socket) {
            PhoneConnection(identity, peer != null, access).pair(
                socket,
                confirm = { code ->
                    val response = CompletableDeferred<Boolean>()
                    withContext(control) {
                        answer = response
                        screen.value = screen.value.copy(status = SharingStatus.VERIFY, code = code)
                    }
                    response.await()
                },
                remember = { certificate ->
                    val phone = PairedPhone(identity, certificate, link.approval, socket.inetAddress.hostAddress!!)
                    keys.save(phone, access)
                    paired = phone
                    withContext(control) { screen.value = screen.value.copy(paired = true, peer = phone.address) }
                },
            )
        }
        if (peer == null) {
            withTimeout(270_000) {
                link.listen(null, access, ready = {
                    scope.launch {
                        if (session === access && screen.value.status == SharingStatus.CONNECTING) {
                            screen.value = screen.value.copy(status = SharingStatus.LISTENING)
                        }
                    }
                }, action = ::verify)
            }
        } else link.connect(peer, access, ::verify)
        return paired ?: throw PairingLost()
    }

    private suspend fun serve(
        link: PhoneLink,
        phone: PairedPhone,
        access: ShareSession,
        signals: Channel<Trigger>,
        initiate: Boolean,
    ) = coroutineScope {
        val peer = link.peer(phone.address)
        withContext(control) {
            screen.value = screen.value.copy(status = SharingStatus.WAITING, paired = true, peer = phone.address, code = null)
        }
        suspend fun attempt(action: suspend () -> Unit) {
            access.check()
            if (withContext(control) { undoPending }) return
            keys.checkPairing(phone)
            access.check()
            val last = withContext(control) {
                val before = screen.value
                screen.value = before.copy(status = SharingStatus.SYNCING, conflict = null, retryNotice = before.notice)
                before.lastSync
            }
            val error = try {
                action()
                null
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                failure
            }
            access.check()
            withContext(control) {
                val current = screen.value
                if (error != null && current.lastSync != last) return@withContext
                val failure = error as? LogConflict
                val review = failure?.review?.let { next -> current.review?.takeIf(next::matches) ?: next }
                val approved = stock.approved?.review?.let { review?.matches(it) == true } == true
                if (error != null && !approved) stock.approved = null
                val status = when (error) {
                    null -> SharingStatus.SYNCED
                    is LogConflict -> SharingStatus.CONFLICT
                    is IncompatiblePhone -> SharingStatus.INCOMPATIBLE
                    is PeerChanged, is GeneralSecurityException -> SharingStatus.PAIR_AGAIN
                    is SecurityException -> SharingStatus.ACCESS
                    is InventoryChanged, is InstallFailed -> SharingStatus.FAILED
                    is IOException -> SharingStatus.WAITING
                    else -> SharingStatus.FAILED
                }
                screen.value = current.copy(
                    status = status,
                    conflict = failure?.reason,
                    retryNotice = status.takeIf { it == SharingStatus.WAITING },
                    review = review,
                    approved = approved,
                    different = failure?.different == true,
                    resolved = stock.resolved,
                    lastSync = if (error == null) System.currentTimeMillis() else current.lastSync,
                )
            }
        }
        launch {
            for (request in signals) {
                val opening = request == Trigger.OPEN
                delay(if (opening && link.approval.local > phone.address) 900 else 400)
                val next = signals.tryReceive().getOrNull()
                if (opening && next == null && screen.value.status != SharingStatus.WAITING) continue
                attempt {
                    link.connect(peer, access) { socket ->
                        PhoneConnection(phone.identity, true, access).sync(socket, phone.peer, stock)
                    }
                }
            }
        }
        link.listen(peer, access, ready = { if (initiate) signals.trySend(Trigger.OPEN) }) { socket ->
            attempt { PhoneConnection(phone.identity, false, access).sync(socket, phone.peer, stock) }
            delay(250)
        }
    }
}
