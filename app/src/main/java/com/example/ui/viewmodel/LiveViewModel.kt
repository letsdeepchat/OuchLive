package com.example.ui.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.telephony.TelephonyManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.CallRecord
import com.example.data.LiveAccount
import com.example.live.ChatImages
import com.example.live.Countries
import com.example.live.Delivery
import com.example.live.Identity
import com.example.live.LiveApiException
import com.example.live.LiveMessage
import com.example.live.LiveMode
import com.example.live.LiveServices
import com.example.live.LiveSocket
import com.example.live.MediaCache
import com.example.live.MessageKind
import com.example.live.Peer
import com.example.live.PreparedImage
import com.example.live.Protocol
import com.example.live.RtcSession
import com.example.live.ServerConfig
import com.example.live.ServerEvent
import com.example.live.SocketState
import com.example.live.VoicePlayer
import com.example.live.VoiceRecorder
import com.example.live.callEndReasonText
import kotlinx.coroutines.Dispatchers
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** A "talk again" invite ringing on this phone. */
data class IncomingInvite(val from: Peer, val mode: LiveMode, val ratePaisePerMinute: Long)

/** Where a call is, from this phone's point of view. */
enum class CallPhase { OUTGOING, INCOMING, CONNECTING, ACTIVE, RECONNECTING }

data class CallUi(
    /** AUDIO or VIDEO. */
    val mode: LiveMode,
    val phase: CallPhase,
    /** When media first connected; the call timer counts from here. */
    val connectedAt: Long? = null,
    /** A random/room-code audio or video session: hanging up ends the whole session. */
    val wholeSession: Boolean = false,
    val ratePaisePerMinute: Long = 0
)

sealed interface LiveState {
    data object Idle : LiveState

    data class Searching(
        val mode: LiveMode,
        val wants: Set<Identity>,
        val worldwide: Boolean,
        val startedAt: Long
    ) : LiveState

    data class WaitingForCode(val mode: LiveMode, val code: String) : LiveState

    /** Ringing someone from Recent Calls. [ringing] once the server confirmed it reached their phone. */
    data class Inviting(val peer: Peer, val mode: LiveMode, val ringing: Boolean, val startedAt: Long) : LiveState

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
        /** "typing" or "recording" while the partner is doing it. */
        val peerActivity: String? = null,
        val peerActivityAt: Long = 0,
        val call: CallUi? = null,
        /** False when the person minimised an ongoing call to look at the chat. */
        val callScreenOpen: Boolean = true,
        /** What a minute costs right now (chat rate, or the call rate while a call is connected). */
        val billedMode: LiveMode = mode,
        val ratesPaise: Map<LiveMode, Long> = emptyMap(),
        val balanceAtStart: Long? = null
    ) : LiveState {
        val peerTypingAt: Long get() = if (peerActivity == "typing") peerActivityAt else 0
    }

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
 * The server is the source of truth for matching, calls and billing; this class only reflects it.
 */
class LiveViewModel(application: Application) : AndroidViewModel(application) {
    private companion object {
        const val ECHO_TIMEOUT_MS = 15_000L
    }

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

    fun callRecord(id: Long) = callDao.observe(id)

    fun callsWithPeer(peerId: String) = callDao.observeWithPeer(peerId)

    private val _state = MutableStateFlow<LiveState>(LiveState.Idle)
    val state: StateFlow<LiveState> = _state.asStateFlow()

    private val _balance = MutableStateFlow<Long?>(null)
    val balancePaise: StateFlow<Long?> = _balance.asStateFlow()

    private val _config = MutableStateFlow<ServerConfig?>(null)
    val config: StateFlow<ServerConfig?> = _config.asStateFlow()

    private val _rtc = MutableStateFlow<RtcSession?>(null)
    val rtc: StateFlow<RtcSession?> = _rtc.asStateFlow()

    private val _incomingInvite = MutableStateFlow<IncomingInvite?>(null)
    /** Someone from Recent Calls wants to talk again (shown as a ringing card on any tab). */
    val incomingInvite: StateFlow<IncomingInvite?> = _incomingInvite.asStateFlow()

    /** My own server id (from the hello), to drop anything that is really an echo of me. */
    private var myUserId: String = ""

    private val _message = MutableStateFlow<String?>(null)
    /** One-off messages for a snackbar. */
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** Elapsed milliseconds of the voice note being recorded, or null when not recording. */
    private val _recordingMs = MutableStateFlow<Long?>(null)
    val recordingMs: StateFlow<Long?> = _recordingMs.asStateFlow()

    val media = MediaCache(application, api, viewModelScope)
    val player = VoicePlayer(viewModelScope)
    private val recorder = VoiceRecorder(application)
    private var recordingTicker: Job? = null

    private var lastWants: Set<Identity> = Identity.entries.toSet()
    private var pendingAction: (() -> Unit)? = null
    private var connectWatchdog: Job? = null
    private var chatVisible = false
    /** ICE servers for the call being set up in a chat (sent with the ring). */
    private var callIce: List<com.example.live.IceServerConfig> = emptyList()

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
                // A free-tier server can take most of a minute to wake up.
                delay(60_000)
                if (pendingAction != null) {
                    pendingAction = null
                    if (_state.value is LiveState.Searching || _state.value is LiveState.WaitingForCode || _state.value is LiveState.Inviting) _state.value = LiveState.Idle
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

    /**
     * "Talk again" from Recent Calls: rings [peerId] if they're online and free. Only works with people
     * I've been connected to before (the server checks), and never with blocked people.
     */
    fun invite(peer: Peer, mode: LiveMode) {
        if (peer.id.isEmpty()) {
            _message.value = "This call was saved by an older version of the app, so ${peer.nickname} can't be reached from here."
            return
        }
        if (_state.value !is LiveState.Idle) return
        _state.value = LiveState.Inviting(peer, mode, ringing = false, startedAt = System.currentTimeMillis())
        whenConnected { socket.send(Protocol.directInvite(peer.id, mode)) }
    }

    fun acceptInvite() {
        _incomingInvite.value ?: return
        _incomingInvite.value = null
        if (_state.value is LiveState.Searching || _state.value is LiveState.WaitingForCode || _state.value is LiveState.Inviting) {
            pendingAction = null
            _state.value = LiveState.Idle
        }
        if (!socket.send(Protocol.directAccept())) _message.value = "Not connected."
    }

    fun declineInvite() {
        _incomingInvite.value ?: return
        _incomingInvite.value = null
        socket.send(Protocol.directDecline())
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
            is LiveState.InSession -> if (!socket.send(Protocol.leave())) onConnectionLost()
            is LiveState.Searching, is LiveState.WaitingForCode, is LiveState.Inviting -> cancelSearch()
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

    // ---- chat ----------------------------------------------------------

    /** What I sent, kept until the server confirms it, so a failed message can be retried with one tap. */
    private sealed interface Outgoing {
        data class Text(val text: String) : Outgoing
        class Image(val img: PreparedImage) : Outgoing
        class Voice(val bytes: ByteArray, val durationMs: Long) : Outgoing
    }
    private val outgoing = mutableMapOf<String, Outgoing>()

    fun sendChat(raw: String) {
        val s = _state.value as? LiveState.InSession ?: return
        val text = raw.trim().take(1000)
        if (text.isEmpty()) return
        val clientId = UUID.randomUUID().toString()
        lastTypingSent = 0
        val pending = LiveMessage(id = clientId, fromMe = true, text = text, sentAt = System.currentTimeMillis(), clientId = clientId, delivery = Delivery.SENDING)
        _state.value = s.copy(messages = s.messages + pending)
        outgoing[clientId] = Outgoing.Text(text)
        sendText(clientId, text)
    }

    private fun sendText(clientId: String, text: String) {
        if (!socket.send(Protocol.chat(text, clientId))) {
            markFailed(clientId)
            return
        }
        failIfNotEchoed(clientId)
    }

    /** A message the server hasn't confirmed within [ECHO_TIMEOUT_MS] is shown as failed (tap to retry). */
    private fun failIfNotEchoed(clientId: String) {
        viewModelScope.launch {
            delay(ECHO_TIMEOUT_MS)
            markFailed(clientId)
        }
    }

    /** Sends a failed message, photo or voice note again. */
    fun retry(clientId: String) {
        val item = outgoing[clientId] ?: return
        _state.update { s ->
            if (s !is LiveState.InSession) return@update s
            s.copy(messages = s.messages.map { if (it.clientId == clientId && it.delivery == Delivery.FAILED) it.copy(delivery = Delivery.SENDING) else it })
        }
        when (item) {
            is Outgoing.Text -> sendText(clientId, item.text)
            is Outgoing.Image -> viewModelScope.launch { uploadImage(clientId, item.img) }
            is Outgoing.Voice -> viewModelScope.launch { uploadVoice(clientId, item.bytes, item.durationMs) }
        }
    }

    /** Uploads with up to 3 tries, backing off (with jitter) between network failures. */
    private suspend fun uploadWithRetry(kind: MessageKind, type: String, bytes: ByteArray): Result<String> {
        val token = account.value?.token ?: return Result.failure(IllegalStateException("Not signed in."))
        var last: Result<String> = Result.failure(IllegalStateException("Not sent."))
        for (attempt in 0 until 3) {
            last = api.uploadMedia(token, kind, type, bytes)
            val err = last.exceptionOrNull() ?: return last
            if (err is LiveApiException && err.code != "network") return last
            if (attempt < 2) delay(com.example.domain.Backoff.delayMs(attempt, baseMs = 800, capMs = 5_000) { kotlin.random.Random.nextLong(it) })
        }
        return last
    }

    private var lastTypingSent = 0L
    fun typing() {
        val now = System.currentTimeMillis()
        if (_state.value is LiveState.InSession && now - lastTypingSent > 2_000) {
            lastTypingSent = now
            socket.send(Protocol.typing("typing"))
        }
    }

    /** The chat is on screen (true) or hidden behind the call screen / app in background (false). */
    fun setChatVisible(visible: Boolean) {
        chatVisible = visible
        if (visible) sendReadReceipts()
    }

    private val readSent = mutableSetOf<String>()

    private fun sendReadReceipts() {
        val s = _state.value as? LiveState.InSession ?: return
        val unread = s.messages.filter { !it.fromMe && !it.system && it.id !in readSent }.map { it.id }
        if (unread.isEmpty()) return
        if (socket.send(Protocol.receipt("read", unread.takeLast(100)))) readSent.addAll(unread)
    }

    /** Sends a photo that the preview already prepared (scaled and compressed off the UI thread). */
    fun sendImage(img: PreparedImage) {
        viewModelScope.launch {
            val s = _state.value as? LiveState.InSession ?: return@launch
            val clientId = UUID.randomUUID().toString()
            media.putImage(clientId, img.bytes)
            val pending = LiveMessage(
                id = clientId, fromMe = true, text = "", sentAt = System.currentTimeMillis(), clientId = clientId,
                kind = MessageKind.IMAGE, width = img.width, height = img.height, localPath = clientId, delivery = Delivery.SENDING
            )
            _state.value = s.copy(messages = s.messages + pending)
            outgoing[clientId] = Outgoing.Image(img)
            uploadImage(clientId, img)
        }
    }

    private suspend fun uploadImage(clientId: String, img: PreparedImage) {
        uploadWithRetry(MessageKind.IMAGE, "image/jpeg", img.bytes)
            .onSuccess { mediaId ->
                media.putImage(mediaId, img.bytes)
                if (!socket.send(Protocol.chatImage(mediaId, img.width, img.height, clientId))) markFailed(clientId)
                else failIfNotEchoed(clientId)
            }
            .onFailure {
                markFailed(clientId)
                _message.value = it.message
            }
    }

    fun startRecording(): Boolean {
        if (_state.value !is LiveState.InSession) return false
        if (!recorder.start()) {
            _message.value = "Couldn't use the microphone."
            return false
        }
        socket.send(Protocol.typing("recording"))
        _recordingMs.value = 0
        recordingTicker?.cancel()
        recordingTicker = viewModelScope.launch {
            while (isActive && recorder.isRecording) {
                _recordingMs.value = recorder.elapsedMs()
                if (recorder.elapsedMs() >= VoiceRecorder.MAX_MS) {
                    stopRecordingAndSend()
                    break
                }
                delay(200)
            }
        }
        return true
    }

    fun cancelRecording() {
        recordingTicker?.cancel()
        recorder.cancel()
        _recordingMs.value = null
        socket.send(Protocol.typing("idle"))
    }

    fun stopRecordingAndSend() {
        recordingTicker?.cancel()
        _recordingMs.value = null
        socket.send(Protocol.typing("idle"))
        val (file, duration) = recorder.stop() ?: run {
            _message.value = "Hold on a little longer to record a voice note."
            return
        }
        val s = _state.value as? LiveState.InSession ?: return
        if (account.value?.token == null) return
        val clientId = UUID.randomUUID().toString()
        media.putVoice(clientId, file)
        val pending = LiveMessage(
            id = clientId, fromMe = true, text = "", sentAt = System.currentTimeMillis(), clientId = clientId,
            kind = MessageKind.VOICE, durationMs = duration, localPath = clientId, delivery = Delivery.SENDING
        )
        _state.value = s.copy(messages = s.messages + pending)
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) { file.readBytes().also { file.delete() } }
            outgoing[clientId] = Outgoing.Voice(bytes, duration)
            uploadVoice(clientId, bytes, duration)
        }
    }

    private suspend fun uploadVoice(clientId: String, bytes: ByteArray, duration: Long) {
        uploadWithRetry(MessageKind.VOICE, "audio/mp4", bytes)
            .onSuccess { mediaId ->
                media.putVoiceBytes(mediaId, bytes)
                if (!socket.send(Protocol.chatVoice(mediaId, duration, clientId))) markFailed(clientId)
                else failIfNotEchoed(clientId)
            }
            .onFailure {
                markFailed(clientId)
                _message.value = it.message
            }
    }

    /** Fetches a photo or voice note the first time a bubble shows it. */
    fun loadMedia(message: LiveMessage) {
        val id = message.mediaId ?: return
        val token = account.value?.token ?: return
        media.ensure(token, id, message.kind)
    }

    fun playVoice(message: LiveMessage) {
        val key = message.mediaId ?: message.localPath ?: return
        val file = media.voiceFile(key) ?: media.voiceFile(message.localPath ?: "") ?: run {
            loadMedia(message)
            return
        }
        player.toggle(key, file)
    }

    private fun markFailed(clientId: String) = _state.update { s ->
        if (s !is LiveState.InSession) return@update s
        s.copy(messages = s.messages.map { if (it.clientId == clientId && it.fromMe && it.delivery == Delivery.SENDING) it.copy(delivery = Delivery.FAILED) else it })
    }

    // ---- calls ---------------------------------------------------------

    /** Starts an audio or video call with the person I'm chatting with. */
    fun startCall(callMode: LiveMode) {
        val s = _state.value as? LiveState.InSession ?: return
        if (s.call != null) return
        if (!socket.send(Protocol.callStart(callMode))) {
            _message.value = "Not connected."
            return
        }
        _state.value = s.copy(call = CallUi(callMode, CallPhase.OUTGOING, ratePaisePerMinute = s.ratesPaise[callMode] ?: 0), callScreenOpen = true)
    }

    fun acceptCall() {
        val s = _state.value as? LiveState.InSession ?: return
        val call = s.call ?: return
        if (call.phase != CallPhase.INCOMING) return
        socket.send(Protocol.callAccept())
        _state.value = s.copy(call = call.copy(phase = CallPhase.CONNECTING), callScreenOpen = true)
    }

    fun declineCall() {
        socket.send(Protocol.callDecline())
    }

    /** Hangs up. In a random audio/video session that ends the session; in a chat it returns to the chat. */
    fun endCall() {
        val s = _state.value as? LiveState.InSession ?: return
        val call = s.call ?: return
        if (call.phase == CallPhase.INCOMING) socket.send(Protocol.callDecline())
        else if (call.phase == CallPhase.OUTGOING) socket.send(Protocol.callDecline())
        else if (!socket.send(Protocol.callEnd())) onConnectionLost()
    }

    /**
     * My camera on/off, and only mine (WhatsApp/Telegram behaviour). My partner's camera and video
     * are never touched: they're told through media_state and show my avatar instead.
     *
     * Billing follows whether anyone is sending video: turning my camera on in an audio call
     * upgrades it to the video rate; when both cameras end up off it drops back to the audio rate.
     */
    fun toggleVideo() {
        val s = _state.value as? LiveState.InSession ?: return
        val call = s.call ?: return
        val rtc = _rtc.value ?: return
        if (call.phase != CallPhase.ACTIVE && call.phase != CallPhase.RECONNECTING) return
        val people = rtc.participants.value
        if (!people.local.videoEnabled) {
            if (call.mode == LiveMode.AUDIO) {
                if (!socket.send(Protocol.callSwitch(LiveMode.VIDEO))) return
                rtc.setSpeaker(true)
            }
            rtc.setVideo(true)
        } else {
            rtc.setVideo(false)
            if (call.mode == LiveMode.VIDEO && !people.remote.videoEnabled) socket.send(Protocol.callSwitch(LiveMode.AUDIO))
        }
    }

    fun openCallScreen(open: Boolean) {
        _state.update { s -> if (s is LiveState.InSession) s.copy(callScreenOpen = open) else s }
        setChatVisible(!open)
    }

    private fun startRtc(callMode: LiveMode, initiator: Boolean, iceServers: List<com.example.live.IceServerConfig>): Boolean {
        closeRtc()
        return try {
            _rtc.value = RtcSession(
                context = getApplication(),
                video = callMode == LiveMode.VIDEO,
                initiator = initiator,
                iceServers = iceServers,
                sendSignal = { data -> socket.send(Protocol.signal(data)) },
                onMediaConnected = { connected -> socket.send(Protocol.media(connected)) },
                onLocalMedia = { mine -> socket.send(Protocol.signal(Protocol.mediaState(mine))) }
            )
            true
        } catch (t: Throwable) {
            _message.value = "Couldn't start the call on this phone."
            false
        }
    }

    // ---- events from the server ---------------------------------------

    private fun onEvent(e: ServerEvent) {
        when (e) {
            is ServerEvent.Hello -> {
                _balance.value = e.balancePaise
                myUserId = e.userId
            }
            is ServerEvent.Searching -> _state.update { s ->
                if (s is LiveState.Searching) s.copy(worldwide = e.phase == "global") else s
            }
            is ServerEvent.SearchCancelled -> {
                if (e.reason == "code_expired") _message.value = "Nobody joined with that code. It has expired."
                if (e.reason.startsWith("direct_") && _state.value is LiveState.Inviting) _message.value = com.example.live.endReasonText(e.reason)
                if (_state.value is LiveState.Searching || _state.value is LiveState.WaitingForCode || _state.value is LiveState.Inviting) _state.value = LiveState.Idle
            }
            is ServerEvent.CodeWaiting -> _state.value = LiveState.WaitingForCode(e.mode, e.code)
            is ServerEvent.Matched -> onMatched(e)
            is ServerEvent.Chat -> onChat(e.message)
            is ServerEvent.Typing -> _state.update { s ->
                if (s !is LiveState.InSession) return@update s
                if (e.activity == "idle") s.copy(peerActivity = null) else s.copy(peerActivity = e.activity, peerActivityAt = System.currentTimeMillis())
            }
            is ServerEvent.Receipt -> _state.update { s ->
                if (s !is LiveState.InSession) return@update s
                val newer = if (e.status == "read") Delivery.READ else Delivery.DELIVERED
                val ids = e.ids.toSet()
                s.copy(messages = s.messages.map { m ->
                    if (m.fromMe && m.id in ids && m.delivery.ordinal < newer.ordinal && m.delivery != Delivery.FAILED) m.copy(delivery = newer) else m
                })
            }
            is ServerEvent.Signal -> onSignal(e)
            is ServerEvent.Billing -> {
                e.balancePaise?.let { _balance.value = it }
                _state.update { s ->
                    if (s !is LiveState.InSession) return@update s
                    s.copy(
                        billing = e.live,
                        connectedAt = s.connectedAt ?: if (e.live) System.currentTimeMillis() else null,
                        secondsLeft = e.secondsLeft ?: s.secondsLeft,
                        billedMode = e.billedMode ?: s.billedMode,
                        ratePaisePerMinute = e.ratePaisePerMinute ?: s.ratePaisePerMinute
                    )
                }
            }
            is ServerEvent.LowBalance -> _state.update { s ->
                if (s is LiveState.InSession) s.copy(lowBalance = true, secondsLeft = e.secondsLeft) else s
            }
            is ServerEvent.SessionEnded -> onEnded(e.reason, e.durationMs, e.balancePaise)
            is ServerEvent.CallRinging -> {
                callIce = e.iceServers
                _state.update { s ->
                    if (s !is LiveState.InSession) return@update s
                    s.copy(call = CallUi(e.callMode, CallPhase.OUTGOING, ratePaisePerMinute = e.ratePaisePerMinute), callScreenOpen = true)
                }
            }
            is ServerEvent.CallIncoming -> {
                callIce = e.iceServers
                setChatVisible(false)
                _state.update { s ->
                    if (s !is LiveState.InSession) return@update s
                    s.copy(call = CallUi(e.callMode, CallPhase.INCOMING, ratePaisePerMinute = e.ratePaisePerMinute), callScreenOpen = true)
                }
            }
            is ServerEvent.CallAccepted -> {
                val s = _state.value as? LiveState.InSession ?: return
                if (startRtc(e.callMode, e.initiator, callIce)) {
                    _state.value = s.copy(call = (s.call ?: CallUi(e.callMode, CallPhase.CONNECTING)).copy(mode = e.callMode, phase = CallPhase.CONNECTING))
                } else {
                    socket.send(Protocol.callEnd())
                }
            }
            is ServerEvent.CallState -> _state.update { s ->
                if (s !is LiveState.InSession || s.call == null) return@update s
                val c = s.call
                when (e.state) {
                    "active" -> s.copy(call = c.copy(mode = e.callMode, phase = CallPhase.ACTIVE, connectedAt = c.connectedAt ?: System.currentTimeMillis()))
                    "reconnecting" -> s.copy(call = c.copy(phase = CallPhase.RECONNECTING))
                    else -> s
                }
            }
            is ServerEvent.CallModeChanged -> {
                val s = _state.value as? LiveState.InSession ?: return
                val c = s.call ?: return
                _state.value = s.copy(call = c.copy(mode = e.callMode, ratePaisePerMinute = e.ratePaisePerMinute))
                if (!e.byMe) {
                    val rtc = _rtc.value
                    if (e.callMode == LiveMode.VIDEO) {
                        // Their camera came on. Mine stays exactly as it was.
                        rtc?.applyRemote(com.example.live.CallMediaEvent.RemoteStartedVideo)
                        if (rtc?.participants?.value?.local?.videoEnabled != true) {
                            _message.value = "${s.peer.nickname} turned on video. Tap the camera to show yours."
                        }
                    } else if (rtc?.participants?.value?.local?.videoEnabled == true) {
                        // An older app switched the call to audio. My camera is still on, so keep the
                        // call (and its rate) at video rather than switching my camera off for them.
                        socket.send(Protocol.callSwitch(LiveMode.VIDEO))
                    }
                }
            }
            is ServerEvent.DirectRinging -> _state.update { s ->
                if (s is LiveState.Inviting) s.copy(peer = e.peer.copy(id = e.peer.id.ifEmpty { s.peer.id }), ringing = true) else s
            }
            is ServerEvent.DirectIncoming -> {
                if (_state.value is LiveState.InSession) {
                    socket.send(Protocol.directDecline())
                } else {
                    _incomingInvite.value = IncomingInvite(e.from, e.mode, e.ratePaisePerMinute)
                }
            }
            is ServerEvent.DirectCancelled -> {
                if (_incomingInvite.value != null && e.reason == "direct_no_answer") {
                    _message.value = "Missed invite from ${_incomingInvite.value?.from?.nickname}."
                }
                _incomingInvite.value = null
            }
            is ServerEvent.CallEnded -> onCallEnded(e)
            is ServerEvent.Error -> onError(e)
        }
    }

    /** Offer/answer/ICE go to WebRTC; my partner's media_state goes to their slot only. */
    private fun onSignal(e: ServerEvent.Signal) {
        val rtc = _rtc.value ?: return
        val s = _state.value as? LiveState.InSession ?: return
        if (e.data.optString("kind") == "media_state") {
            val theirs = Protocol.parseMediaState(e.data, expectedSender = s.peer.id, sessionId = s.sessionId, myId = myUserId)
            if (theirs != null) rtc.applyRemote(com.example.live.CallMediaEvent.Remote(theirs))
            return
        }
        rtc.onSignal(e.data)
    }

    private fun onChat(msg: LiveMessage) {
        val s = _state.value as? LiveState.InSession ?: return
        val messages = if (msg.fromMe) {
            val local = s.messages.firstOrNull { it.fromMe && it.clientId != null && it.clientId == msg.clientId }
            msg.clientId?.let { outgoing.remove(it) }
            val echoed = msg.copy(localPath = local?.localPath, delivery = Delivery.SENT)
            if (local != null) s.messages.map { if (it === local) echoed else it } else s.messages + echoed
        } else {
            s.messages + msg
        }
        _state.value = s.copy(messages = messages, peerActivity = if (msg.fromMe) s.peerActivity else null)
        if (!msg.fromMe) {
            if (msg.mediaId != null) loadMedia(msg)
            if (chatVisible) sendReadReceipts() else socket.send(Protocol.receipt("delivered", listOf(msg.id)))
        }
    }

    private fun onMatched(e: ServerEvent.Matched) {
        _incomingInvite.value = null
        outgoing.clear()
        closeRtc()
        media.clear()
        readSent.clear()
        player.release()
        val call = if (e.mode != LiveMode.CHAT) CallUi(e.mode, CallPhase.CONNECTING, wholeSession = true, ratePaisePerMinute = e.ratePaisePerMinute) else null
        _state.value = LiveState.InSession(
            sessionId = e.sessionId,
            mode = e.mode,
            kind = e.kind,
            peer = e.peer,
            ratePaisePerMinute = e.ratePaisePerMinute,
            matchedAt = System.currentTimeMillis(),
            call = call,
            callScreenOpen = call != null,
            billedMode = e.mode,
            ratesPaise = e.ratesPaise.ifEmpty { _config.value?.ratesPaisePerMinute ?: emptyMap() },
            balanceAtStart = _balance.value
        )
        if (call != null && !startRtc(e.mode, e.initiator, e.iceServers)) socket.send(Protocol.leave())
    }

    private fun onCallEnded(e: ServerEvent.CallEnded) {
        val s = _state.value as? LiveState.InSession ?: return
        val call = s.call
        closeRtc()
        val label = when {
            call == null -> callEndReasonText(e.reason)
            call.connectedAt != null -> {
                val secs = (System.currentTimeMillis() - call.connectedAt) / 1000
                "${if (call.mode == LiveMode.VIDEO) "Video" else "Voice"} call · ${secs / 60}:${(secs % 60).toString().padStart(2, '0')}"
            }
            e.reason == "no_answer" && call.phase == CallPhase.INCOMING -> "Missed ${if (call.mode == LiveMode.VIDEO) "video" else "voice"} call"
            else -> callEndReasonText(e.reason)
        }
        val note = LiveMessage(id = "sys-" + UUID.randomUUID(), fromMe = false, text = label, sentAt = System.currentTimeMillis(), system = true)
        _state.value = s.copy(call = null, callScreenOpen = false, messages = s.messages + note)
        setChatVisible(true)
    }

    private fun onEnded(reason: String, durationMs: Long, balancePaise: Long?) {
        val s = _state.value
        closeRtc()
        cancelRecording()
        player.release()
        balancePaise?.let { _balance.value = it }
        if (s is LiveState.InSession) {
            val start = s.balanceAtStart
            val cost = if (start != null && balancePaise != null) (start - balancePaise).coerceAtLeast(0)
            else (s.ratePaisePerMinute * durationMs + 59_999) / 60_000
            viewModelScope.launch {
                callDao.insert(
                    CallRecord(
                        sessionId = s.sessionId,
                        mode = s.mode.wire,
                        kind = s.kind,
                        peerId = s.peer.id,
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
            media.clear()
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
        if (e.code in setOf(
                "insufficient_balance", "bad_filter", "bad_mode", "bad_code", "code_mode_mismatch", "code_unavailable", "already_in_session",
                "peer_unknown", "peer_unavailable", "peer_offline", "peer_busy", "invite_gone", "unknown_type"
            )
        ) {
            if (_state.value is LiveState.Searching || _state.value is LiveState.WaitingForCode || _state.value is LiveState.Inviting) _state.value = LiveState.Idle
        }
        // A call I tried to start was refused: drop the ringing screen.
        if (e.code in setOf("insufficient_balance", "call_in_progress", "bad_call_mode")) {
            _state.update { s ->
                if (s is LiveState.InSession && s.call?.phase == CallPhase.OUTGOING && s.call.connectedAt == null) s.copy(call = null) else s
            }
        }
        _message.value = e.message
    }

    private fun onConnectionLost() {
        when (val s = _state.value) {
            is LiveState.InSession -> onEnded("you_disconnected", s.connectedAt?.let { System.currentTimeMillis() - it } ?: 0, null)
            is LiveState.Searching, is LiveState.WaitingForCode, is LiveState.Inviting -> if (pendingAction == null) {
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
        recorder.cancel()
        player.release()
        socket.stop()
    }
}
