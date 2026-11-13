package com.example.ui.viewmodel

import android.app.Application
import android.telephony.TelephonyManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.CallRecord
import com.example.data.LiveAccount
import com.example.live.Countries
import com.example.live.Identity
import com.example.live.LiveApiException
import com.example.live.LiveMessage
import com.example.live.LiveMode
import com.example.live.LiveServices
import com.example.live.LiveSocket
import com.example.live.Peer
import com.example.live.Protocol
import com.example.live.RtcSession
import com.example.live.ServerConfig
import com.example.live.ServerEvent
import com.example.live.SocketState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

sealed interface LiveState {
    data object Idle : LiveState

    data class Searching(
        val mode: LiveMode,
        val wants: Set<Identity>,
        val worldwide: Boolean,
        val startedAt: Long
    ) : LiveState

    data class WaitingForCode(val mode: LiveMode, val code: String) : LiveState

    data class InSession(
        val sessionId: String,
        val mode: LiveMode,
        val kind: String,
        val peer: Peer,
        val ratePaisePerMinute: Long,
        val matchedAt: Long,
        /** True while the server is billing, i.e. both people are connected. */
        val billing: Boolean = false,
        /** When billing first started; the on-screen timer counts from here. */
        val connectedAt: Long? = null,
        val secondsLeft: Long? = null,
        val lowBalance: Boolean = false,
        val messages: List<LiveMessage> = emptyList(),
        val peerTypingAt: Long = 0
    ) : LiveState

    data class Ended(
        val mode: LiveMode,
        val peer: Peer?,
        val reason: String,
        val durationMs: Long,
        val balancePaise: Long?,
        /** What to do on "Next": search again with the same filter. */
        val wants: Set<Identity>?
    ) : LiveState
}

/**
 * Owns the live connection and the current 1-on-1 session. One instance per activity.
 * The server is the source of truth for matching and billing; this class only reflects it.
 */
class LiveViewModel(application: Application) : AndroidViewModel(application) {

    private val services = LiveServices.get(application)
    private val accountDao = services.db.liveAccountDao()
    private val callDao = services.db.callRecordDao()
    private val profileDao = services.db.profileDao()
    private val api = services.api
    private val socket = LiveSocket(services.serverUrl, services.http, viewModelScope)

    val configured: Boolean get() = api.configured

    val account: StateFlow<LiveAccount?> = accountDao.observe()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val accountLoaded: StateFlow<Boolean> = accountDao.observe().map { true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val socketState: StateFlow<SocketState> = socket.state

    val recentCalls: StateFlow<List<CallRecord>> = callDao.observeRecent()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _state = MutableStateFlow<LiveState>(LiveState.Idle)
    val state: StateFlow<LiveState> = _state.asStateFlow()

    private val _balance = MutableStateFlow<Long?>(null)
    val balancePaise: StateFlow<Long?> = _balance.asStateFlow()

    private val _config = MutableStateFlow<ServerConfig?>(null)
    val config: StateFlow<ServerConfig?> = _config.asStateFlow()

    private val _rtc = MutableStateFlow<RtcSession?>(null)
    val rtc: StateFlow<RtcSession?> = _rtc.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    /** One-off messages for a snackbar. */
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private var lastWants: Set<Identity> = Identity.entries.toSet()
    private var pendingAction: (() -> Unit)? = null
    private var connectWatchdog: Job? = null

    init {
        viewModelScope.launch { socket.events.collect(::onEvent) }
        viewModelScope.launch {
            account.map { it?.token }.distinctUntilChanged().collect { token ->
                if (token != null && api.configured) {
                    socket.start(token)
                    refreshBalance()
                } else {
                    socket.stop()
                }
            }
        }
        viewModelScope.launch {
            socket.state.collect { s ->
                if (s == SocketState.CONNECTED) {
                    pendingAction?.invoke()
                    pendingAction = null
                } else if (s == SocketState.DISCONNECTED) {
                    onConnectionLost()
                }
            }
        }
        viewModelScope.launch { api.config().onSuccess { _config.value = it } }
    }

    fun suggestedCountry(): String {
        val tm = getApplication<Application>().getSystemService(TelephonyManager::class.java)
        return Countries.guess(tm?.networkCountryIso, tm?.simCountryIso)
    }

    fun consumeMessage() {
        _message.value = null
    }

    fun showMessage(text: String) {
        _message.value = text
    }

    fun clearRecents() {
        viewModelScope.launch { callDao.clear() }
    }

    // ---- account -------------------------------------------------------

    /** Creates the live account using the nickname and date of birth from onboarding. */
    fun setUp(identity: Identity, country: String) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            try {
                val profile = profileDao.get() ?: return@launch
                api.register(profile.nickname, profile.birthDate, identity, country)
                    .onSuccess { (token, user) ->
                        accountDao.upsert(LiveAccount(userId = user.id, token = token, identity = identity.wire, country = country))
                        _balance.value = user.balancePaise
                    }
                    .onFailure { _message.value = it.message }
            } finally {
                _busy.value = false
            }
        }
    }

    fun updateLiveProfile(nickname: String?, identity: Identity?, country: String?, done: (String?) -> Unit = {}) {
        val acc = account.value ?: return done("Set up live chat first.")
        viewModelScope.launch {
            api.updateMe(acc.token, nickname, identity, country)
                .onSuccess { user ->
                    accountDao.upsert(acc.copy(identity = user.identity?.wire ?: acc.identity, country = user.country))
                    _balance.value = user.balancePaise
                    done(null)
                }
                .onFailure { done(it.message) }
        }
    }

    fun refreshBalance() {
        val acc = account.value ?: return
        viewModelScope.launch {
            api.me(acc.token)
                .onSuccess { _balance.value = it.balancePaise }
                .onFailure { if ((it as? LiveApiException)?.httpStatus == 401) signOutLive() }
        }
    }

    fun setBalance(paise: Long) {
        _balance.value = paise
    }

    private suspend fun signOutLive() {
        socket.stop()
        accountDao.clear()
        _message.value = "Your live account was signed out. Set it up again to continue."
    }

    /** Deletes the server account and wallet, then the local copy. */
    fun deleteLiveAccount() {
        val acc = account.value ?: return
        viewModelScope.launch {
            api.deleteMe(acc.token)
            socket.stop()
            accountDao.clear()
            callDao.clear()
        }
    }

    // ---- matching ------------------------------------------------------

    private fun whenConnected(action: () -> Unit) {
        if (socket.state.value == SocketState.CONNECTED) {
            action()
        } else {
            pendingAction = action
            account.value?.token?.let(socket::start)
            connectWatchdog?.cancel()
            connectWatchdog = viewModelScope.launch {
                delay(12_000)
                if (pendingAction != null) {
                    pendingAction = null
                    if (_state.value is LiveState.Searching || _state.value is LiveState.WaitingForCode) _state.value = LiveState.Idle
                    _message.value = "Can't reach OuchLive right now. Check your internet connection."
                }
            }
        }
    }

    fun search(mode: LiveMode, wants: Set<Identity>) {
        if (wants.isEmpty()) {
            _message.value = "Pick at least one: Alpha, Beta or Lambda."
            return
        }
        lastWants = wants
        _state.value = LiveState.Searching(mode, wants, worldwide = false, startedAt = System.currentTimeMillis())
        whenConnected { socket.send(Protocol.search(mode, wants)) }
    }

    fun cancelSearch() {
        pendingAction = null
        socket.send(Protocol.cancelSearch())
        _state.value = LiveState.Idle
    }

    fun createCode(mode: LiveMode) {
        _state.value = LiveState.WaitingForCode(mode, code = "")
        whenConnected { socket.send(Protocol.createCode(mode)) }
    }

    fun joinCode(code: String, mode: LiveMode) {
        val clean = code.trim().uppercase()
        if (!Regex("^[A-Z0-9]{4,12}$").matches(clean)) {
            _message.value = "Room codes are 4 to 12 letters or digits."
            return
        }
        _state.value = LiveState.WaitingForCode(mode, clean)
        whenConnected { socket.send(Protocol.joinCode(clean, mode)) }
    }

    /** Ends the current session (or stops waiting). */
    fun leave() {
        when (_state.value) {
            is LiveState.InSession -> socket.send(Protocol.leave())
            is LiveState.Searching, is LiveState.WaitingForCode -> cancelSearch()
            else -> Unit
        }
    }

    /** "Next": search again with the same mode and filter. */
    fun next() {
        when (val s = _state.value) {
            is LiveState.Ended -> search(s.mode, s.wants ?: lastWants)
            is LiveState.InSession -> {
                // Search again once the server confirms this session is over (and it is saved to Recents).
                searchAfterEnd = s.mode
                if (!socket.send(Protocol.leave())) onConnectionLost()
            }
            else -> Unit
        }
    }

    private var searchAfterEnd: LiveMode? = null

    fun dismissEnded() {
        if (_state.value is LiveState.Ended) _state.value = LiveState.Idle
    }

    fun report(reason: String) {
        if (_state.value is LiveState.InSession) socket.send(Protocol.report(reason))
    }

    // ---- in-session ----------------------------------------------------

    fun sendChat(raw: String) {
        val s = _state.value as? LiveState.InSession ?: return
        val text = raw.trim().take(1000)
        if (text.isEmpty()) return
        val clientId = UUID.randomUUID().toString()
        if (!socket.send(Protocol.chat(text, clientId))) {
            _message.value = "Not connected. Your message wasn't sent."
            return
        }
        val pending = LiveMessage(id = clientId, fromMe = true, text = text, sentAt = System.currentTimeMillis(), pending = true, clientId = clientId)
        _state.value = s.copy(messages = s.messages + pending)
    }

    private var lastTypingSent = 0L
    fun typing() {
        val now = System.currentTimeMillis()
        if (_state.value is LiveState.InSession && now - lastTypingSent > 2_000) {
            lastTypingSent = now
            socket.send(Protocol.typing())
        }
    }

    // ---- events from the server ---------------------------------------

    private fun onEvent(e: ServerEvent) {
        when (e) {
            is ServerEvent.Hello -> _balance.value = e.balancePaise
            is ServerEvent.Searching -> _state.update { s ->
                if (s is LiveState.Searching) s.copy(worldwide = e.phase == "global") else s
            }
            is ServerEvent.SearchCancelled -> {
                if (e.reason == "code_expired") _message.value = "Nobody joined with that code. It has expired."
                if (_state.value is LiveState.Searching || _state.value is LiveState.WaitingForCode) _state.value = LiveState.Idle
            }
            is ServerEvent.CodeWaiting -> _state.value = LiveState.WaitingForCode(e.mode, e.code)
            is ServerEvent.Matched -> onMatched(e)
            is ServerEvent.Chat -> _state.update { s ->
                if (s !is LiveState.InSession) return@update s
                val withoutPending = if (e.message.fromMe) s.messages.filterNot { it.pending && it.clientId == e.message.clientId } else s.messages
                s.copy(messages = withoutPending + e.message, peerTypingAt = if (e.message.fromMe) s.peerTypingAt else 0)
            }
            ServerEvent.Typing -> _state.update { s ->
                if (s is LiveState.InSession) s.copy(peerTypingAt = System.currentTimeMillis()) else s
            }
            is ServerEvent.Signal -> _rtc.value?.onSignal(e.data)
            is ServerEvent.Billing -> {
                e.balancePaise?.let { _balance.value = it }
                _state.update { s ->
                    if (s !is LiveState.InSession) return@update s
                    s.copy(
                        billing = e.live,
                        connectedAt = s.connectedAt ?: if (e.live) System.currentTimeMillis() else null,
                        secondsLeft = e.secondsLeft ?: s.secondsLeft
                    )
                }
            }
            is ServerEvent.LowBalance -> _state.update { s ->
                if (s is LiveState.InSession) s.copy(lowBalance = true, secondsLeft = e.secondsLeft) else s
            }
            is ServerEvent.SessionEnded -> onEnded(e.reason, e.durationMs, e.balancePaise)
            is ServerEvent.Error -> onError(e)
        }
    }

    private fun onMatched(e: ServerEvent.Matched) {
        closeRtc()
        _state.value = LiveState.InSession(
            sessionId = e.sessionId,
            mode = e.mode,
            kind = e.kind,
            peer = e.peer,
            ratePaisePerMinute = e.ratePaisePerMinute,
            matchedAt = System.currentTimeMillis()
        )
        if (e.mode != LiveMode.CHAT) {
            try {
                _rtc.value = RtcSession(
                    context = getApplication(),
                    video = e.mode == LiveMode.VIDEO,
                    initiator = e.initiator,
                    iceServers = e.iceServers,
                    sendSignal = { data -> socket.send(Protocol.signal(data)) },
                    onMediaConnected = { connected -> socket.send(Protocol.media(connected)) }
                )
            } catch (t: Throwable) {
                _message.value = "Couldn't start the call on this phone."
                socket.send(Protocol.leave())
            }
        }
    }

    private fun onEnded(reason: String, durationMs: Long, balancePaise: Long?) {
        val s = _state.value
        closeRtc()
        balancePaise?.let { _balance.value = it }
        if (s is LiveState.InSession) {
            val cost = (s.ratePaisePerMinute * durationMs + 59_999) / 60_000
            viewModelScope.launch {
                callDao.insert(
                    CallRecord(
                        sessionId = s.sessionId,
                        mode = s.mode.wire,
                        kind = s.kind,
                        peerNickname = s.peer.nickname,
                        peerIdentity = s.peer.identity?.wire ?: "",
                        peerCountry = s.peer.country,
                        startedAt = s.matchedAt,
                        connectedMs = durationMs,
                        costPaise = if (durationMs > 0) cost else 0,
                        endReason = reason
                    )
                )
            }
            _state.value = LiveState.Ended(s.mode, s.peer, reason, durationMs, balancePaise, lastWants.takeIf { s.kind == "random" })
            val again = searchAfterEnd
            searchAfterEnd = null
            if (again != null && s.kind == "random" && reason == "you_left") search(again, lastWants)
        }
    }

    private fun onError(e: ServerEvent.Error) {
        when (e.code) {
            "unauthorized" -> viewModelScope.launch { signOutLive() }
            "replaced" -> onConnectionLost()
        }
        // Errors that stop a search put the screen back where the person can act on them.
        if (e.code in setOf("insufficient_balance", "bad_filter", "bad_mode", "bad_code", "code_mode_mismatch", "code_unavailable", "already_in_session")) {
            if (_state.value is LiveState.Searching || _state.value is LiveState.WaitingForCode) _state.value = LiveState.Idle
        }
        _message.value = e.message
    }

    private fun onConnectionLost() {
        when (val s = _state.value) {
            is LiveState.InSession -> onEnded("you_disconnected", s.connectedAt?.let { System.currentTimeMillis() - it } ?: 0, null)
            is LiveState.Searching, is LiveState.WaitingForCode -> if (pendingAction == null) {
                _state.value = LiveState.Idle
                _message.value = "Connection lost. Try again."
            }
            else -> Unit
        }
    }

    private fun closeRtc() {
        _rtc.value?.close()
        _rtc.value = null
    }

    override fun onCleared() {
        if (_state.value is LiveState.InSession) socket.send(Protocol.leave())
        closeRtc()
        socket.stop()
    }
}
