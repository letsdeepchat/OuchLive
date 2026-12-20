package com.example.live

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraEnumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Process-wide WebRTC objects. Creating a factory is expensive, so it is shared across sessions. */
object RtcEngine {
    @Volatile private var factory: PeerConnectionFactory? = null
    val eglBase: EglBase by lazy { EglBase.create() }

    fun factory(context: Context): PeerConnectionFactory = factory ?: synchronized(this) {
        factory ?: run {
            val app = context.applicationContext
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions())
            PeerConnectionFactory.builder()
                .setVideoEncoderFactory(DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true))
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglBase.eglBaseContext))
                .setAudioDeviceModule(
                    JavaAudioDeviceModule.builder(app)
                        .setUseHardwareAcousticEchoCanceler(true)
                        .setUseHardwareNoiseSuppressor(true)
                        .createAudioDeviceModule()
                )
                .createPeerConnectionFactory()
                .also { factory = it }
        }
    }
}

enum class MediaState { CONNECTING, CONNECTED, RECONNECTING, FAILED }

/**
 * One WebRTC call with one partner. The initiator (chosen by the server) sends the offer;
 * the other side answers. ICE candidates that arrive before the remote description are
 * queued. [onMediaConnected] tells the server when media is flowing, which is what starts
 * and pauses billing.
 */
class RtcSession(
    context: Context,
    video: Boolean,
    private val initiator: Boolean,
    iceServers: List<IceServerConfig>,
    private val sendSignal: (JSONObject) -> Unit,
    private val onMediaConnected: (Boolean) -> Unit,
    /** Called whenever my own camera/mic/facing changes, to tell my partner (as media_state). */
    private val onLocalMedia: (ParticipantMedia) -> Unit = {}
) {
    private val appContext = context.applicationContext
    private val factory = RtcEngine.factory(appContext)
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val previousAudioMode = audioManager.mode

    private val _state = MutableStateFlow(MediaState.CONNECTING)
    val state: StateFlow<MediaState> = _state.asStateFlow()
    private val _localVideo = MutableStateFlow<VideoTrack?>(null)
    val localVideo: StateFlow<VideoTrack?> = _localVideo.asStateFlow()
    private val _remoteVideo = MutableStateFlow<VideoTrack?>(null)
    val remoteVideo: StateFlow<VideoTrack?> = _remoteVideo.asStateFlow()
    private val _participants = MutableStateFlow(CallParticipants.start(video))
    /** My state and my partner's, kept apart. See [CallMedia]. */
    val participants: StateFlow<CallParticipants> = _participants.asStateFlow()
    private val _speakerOn = MutableStateFlow(video)
    val speakerOn: StateFlow<Boolean> = _speakerOn.asStateFlow()

    private val audioSource: AudioSource = factory.createAudioSource(MediaConstraints())
    private val audioTrack: AudioTrack = factory.createAudioTrack("ouch-audio", audioSource)
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var capturer: CameraVideoCapturer? = null
    private var textureHelper: SurfaceTextureHelper? = null

    /**
     * Camera work (start/stop capture blocks for up to a second, switching is asynchronous) runs on
     * one background thread, in order. Rapid taps queue up instead of racing, and the UI thread never waits.
     */
    private val cameraThread: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "ouch-camera-ops") }
    private val switching = AtomicBoolean(false)

    /** The video slot used when an audio call turns its camera on (no renegotiation needed). */
    private var videoTransceiver: RtpTransceiver? = null

    private val pendingCandidates = mutableListOf<IceCandidate>()
    private var remoteDescriptionSet = false
    private var reportedConnected = false
    @Volatile private var closed = false

    private val peer: PeerConnection

    init {
        val servers = iceServers.map { s ->
            PeerConnection.IceServer.builder(s.urls).apply {
                s.username?.let { setUsername(it) }
                s.credential?.let { setPassword(it) }
            }.createIceServer()
        }
        val config = PeerConnection.RTCConfiguration(servers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
        }
        peer = factory.createPeerConnection(config, Observer())
            ?: throw IllegalStateException("Couldn't create a WebRTC connection")

        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        applySpeaker(_speakerOn.value)
        peer.addTrack(audioTrack, listOf("ouch"))
        if (video) {
            startCamera()?.let { peer.addTrack(it, listOf("ouch")) }
        } else if (initiator) {
            // Always negotiate a two-way video slot, so either side can turn the camera on later.
            videoTransceiver = peer.addTransceiver(
                MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,
                RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV)
            )
        }
        if (initiator) createOffer(iceRestart = false)
    }

    // ---- local media ---------------------------------------------------

    /** Opens the front camera. Returns the track, or null if this phone has no usable camera. */
    private fun startCamera(): VideoTrack? {
        val enumerator: CameraEnumerator =
            if (Camera2Enumerator.isSupported(appContext)) Camera2Enumerator(appContext) else Camera1Enumerator(true)
        val name = enumerator.deviceNames.firstOrNull { enumerator.isFrontFacing(it) } ?: enumerator.deviceNames.firstOrNull()
        if (name == null) {
            update(CallMediaEvent.LocalCamera(false))
            return null
        }
        val cap = enumerator.createCapturer(name, null) ?: run {
            update(CallMediaEvent.LocalCamera(false))
            return null
        }
        val helper = SurfaceTextureHelper.create("ouch-camera", RtcEngine.eglBase.eglBaseContext)
        val source = factory.createVideoSource(false)
        cap.initialize(helper, appContext, source.capturerObserver)
        cameraThread.execute { runCatching { cap.startCapture(1280, 720, 30) }.onFailure { Log.w(TAG, "startCapture", it) } }
        val track = factory.createVideoTrack("ouch-video", source)
        capturer = cap
        textureHelper = helper
        videoSource = source
        videoTrack = track
        _localVideo.value = track
        update(CallMediaEvent.LocalFacing(if (enumerator.isFrontFacing(name)) Facing.FRONT else Facing.REAR))
        update(CallMediaEvent.LocalCamera(true))
        return track
    }

    /**
     * Turns video on or off during the call. In an audio call this opens the camera and puts
     * it on the video slot negotiated at the start, so there is no renegotiation.
     */
    fun setVideo(on: Boolean) {
        if (closed) return
        if (on && videoTrack == null) {
            val track = startCamera() ?: return
            videoTransceiver?.sender?.setTrack(track, false)
        } else {
            setCamera(on)
        }
    }

    /** Mutes or unmutes my microphone only. The partner's audio is never touched. */
    fun setMic(on: Boolean) {
        if (closed) return
        audioTrack.setEnabled(on)
        update(CallMediaEvent.LocalMic(on))
    }

    /**
     * Turns my camera on or off. Only my video track and capturer change: audio keeps flowing, the
     * partner's track and renderer are untouched, and the partner is told via media_state so their
     * phone shows my avatar instead of a frozen frame.
     */
    fun setCamera(on: Boolean) {
        if (closed) return
        val track = videoTrack ?: return
        if (_participants.value.local.videoEnabled == on) return
        track.setEnabled(on)
        val cap = capturer
        cameraThread.execute {
            try {
                if (on) cap?.startCapture(1280, 720, 30) else cap?.stopCapture()
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (e: RuntimeException) {
                Log.w(TAG, "camera ${if (on) "start" else "stop"}", e)
            }
        }
        update(CallMediaEvent.LocalCamera(on))
    }

    /**
     * Flips my camera between front and rear. Works on my capturer only (the same track keeps
     * feeding the same sender, so nothing is renegotiated and the partner's video is unaffected).
     * A flip already in progress makes extra taps a no-op.
     */
    fun switchCamera() {
        if (closed) return
        val cap = capturer ?: return
        if (!_participants.value.local.videoEnabled) return
        if (!switching.compareAndSet(false, true)) return
        cameraThread.execute {
            cap.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
                override fun onCameraSwitchDone(isFrontCamera: Boolean) {
                    switching.set(false)
                    if (!closed) update(CallMediaEvent.LocalFacing(if (isFrontCamera) Facing.FRONT else Facing.REAR))
                }

                override fun onCameraSwitchError(error: String?) {
                    switching.set(false)
                    Log.w(TAG, "switchCamera failed: $error")
                }
            })
        }
    }

    /** My partner's own camera/mic, as they reported it. Never changes anything of mine. */
    fun applyRemote(event: CallMediaEvent) {
        if (closed) return
        require(event is CallMediaEvent.Remote || event is CallMediaEvent.RemoteStartedVideo) { "local events go through setCamera/setMic/switchCamera" }
        _participants.value = CallMedia.reduce(_participants.value, event)
    }

    /** Sends my current state again (e.g. once media connects, so a late joiner is in sync). */
    fun announceLocal() {
        if (!closed) onLocalMedia(_participants.value.local)
    }

    private fun update(event: CallMediaEvent) {
        val before = _participants.value
        val after = CallMedia.reduce(before, event)
        _participants.value = after
        if (after.local != before.local && !closed) onLocalMedia(after.local)
    }

    fun setSpeaker(on: Boolean) {
        applySpeaker(on)
        _speakerOn.value = on
    }

    @Suppress("DEPRECATION")
    private fun applySpeaker(on: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val wanted = if (on) AudioDeviceInfo.TYPE_BUILTIN_SPEAKER else AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
            val device = audioManager.availableCommunicationDevices.firstOrNull { it.type == wanted }
            if (device != null) audioManager.setCommunicationDevice(device) else audioManager.clearCommunicationDevice()
        } else {
            audioManager.isSpeakerphoneOn = on
        }
    }

    // ---- signalling ----------------------------------------------------

    /** Handles an offer, answer or ICE candidate relayed from the partner. */
    fun onSignal(data: JSONObject) {
        if (closed) return
        when (data.optString("kind")) {
            "offer" -> {
                val sdp = SessionDescription(SessionDescription.Type.OFFER, data.optString("sdp"))
                peer.setRemoteDescription(object : SdpAdapter("set remote offer") {
                    override fun onSetSuccess() {
                        onRemoteDescriptionSet()
                        prepareVideoSlot()
                        createAnswer()
                    }
                }, sdp)
            }
            "answer" -> {
                val sdp = SessionDescription(SessionDescription.Type.ANSWER, data.optString("sdp"))
                peer.setRemoteDescription(object : SdpAdapter("set remote answer") {
                    override fun onSetSuccess() = onRemoteDescriptionSet()
                }, sdp)
            }
            "ice" -> {
                val c = IceCandidate(data.optString("sdpMid"), data.optInt("sdpMLineIndex"), data.optString("candidate"))
                synchronized(pendingCandidates) {
                    if (remoteDescriptionSet) peer.addIceCandidate(c) else pendingCandidates.add(c)
                }
            }
            "restart" -> if (initiator) createOffer(iceRestart = true)
        }
    }

    /** On the answering side: make the offered video slot two-way, and put my camera on it if it's on. */
    private fun prepareVideoSlot() {
        val t = peer.transceivers.firstOrNull { it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO } ?: return
        if (t.direction != RtpTransceiver.RtpTransceiverDirection.SEND_RECV) t.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_RECV)
        if (videoTransceiver == null) videoTransceiver = t
        val track = videoTrack
        if (track != null && t.sender.track() == null) t.sender.setTrack(track, false)
    }

    private fun onRemoteDescriptionSet() {
        synchronized(pendingCandidates) {
            remoteDescriptionSet = true
            pendingCandidates.forEach { peer.addIceCandidate(it) }
            pendingCandidates.clear()
        }
    }

    private fun constraints(iceRestart: Boolean) = MediaConstraints().apply {
        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
        if (iceRestart) mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true"))
    }

    private fun createOffer(iceRestart: Boolean) {
        peer.createOffer(object : SdpAdapter("create offer") {
            override fun onCreateSuccess(desc: SessionDescription) {
                peer.setLocalDescription(object : SdpAdapter("set local offer") {
                    override fun onSetSuccess() {
                        sendSignal(JSONObject().put("kind", "offer").put("sdp", desc.description))
                    }
                }, desc)
            }
        }, constraints(iceRestart))
    }

    private fun createAnswer() {
        peer.createAnswer(object : SdpAdapter("create answer") {
            override fun onCreateSuccess(desc: SessionDescription) {
                peer.setLocalDescription(object : SdpAdapter("set local answer") {
                    override fun onSetSuccess() {
                        sendSignal(JSONObject().put("kind", "answer").put("sdp", desc.description))
                    }
                }, desc)
            }
        }, constraints(false))
    }

    private fun reportConnected(connected: Boolean) {
        if (closed || reportedConnected == connected) return
        reportedConnected = connected
        onMediaConnected(connected)
    }

    private inner class Observer : PeerConnection.Observer {
        override fun onIceCandidate(candidate: IceCandidate) {
            sendSignal(
                JSONObject()
                    .put("kind", "ice")
                    .put("sdpMid", candidate.sdpMid)
                    .put("sdpMLineIndex", candidate.sdpMLineIndex)
                    .put("candidate", candidate.sdp)
            )
        }

        override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
            if (closed) return
            when (newState) {
                PeerConnection.PeerConnectionState.CONNECTED -> {
                    _state.value = MediaState.CONNECTED
                    reportConnected(true)
                    announceLocal()
                }
                PeerConnection.PeerConnectionState.DISCONNECTED -> {
                    _state.value = MediaState.RECONNECTING
                    reportConnected(false)
                }
                PeerConnection.PeerConnectionState.FAILED -> {
                    _state.value = MediaState.RECONNECTING
                    reportConnected(false)
                    // Try once more over fresh candidates (e.g. after switching Wi-Fi to mobile data).
                    if (initiator) createOffer(iceRestart = true) else sendSignal(JSONObject().put("kind", "restart"))
                }
                else -> Unit
            }
        }

        override fun onTrack(transceiver: RtpTransceiver) {
            (transceiver.receiver.track() as? VideoTrack)?.let { _remoteVideo.value = it }
        }

        override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) = Unit
        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit
        override fun onAddStream(stream: MediaStream) = Unit
        override fun onRemoveStream(stream: MediaStream) = Unit
        override fun onDataChannel(channel: DataChannel) = Unit
        override fun onRenegotiationNeeded() = Unit
        override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) = Unit
    }

    /** Releases the camera, microphone and connection. Safe to call more than once. */
    fun close() {
        if (closed) return
        closed = true
        _remoteVideo.value = null
        _localVideo.value = null
        try {
            peer.dispose()
        } catch (e: Exception) {
            Log.w(TAG, "WebRTC peer cleanup", e)
        }
        // Camera release runs after any queued camera work, off the UI thread, so hanging up never
        // blocks the screen and the camera indicator always goes off.
        val cap = capturer
        val helper = textureHelper
        val track = videoTrack
        val source = videoSource
        cameraThread.execute {
            try {
                try {
                    cap?.stopCapture()
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
                cap?.dispose()
                helper?.dispose()
                track?.dispose()
                source?.dispose()
                audioTrack.dispose()
                audioSource.dispose()
            } catch (e: Exception) {
                Log.w(TAG, "WebRTC media cleanup", e)
            }
        }
        cameraThread.shutdown()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) audioManager.clearCommunicationDevice()
        @Suppress("DEPRECATION")
        audioManager.isSpeakerphoneOn = false
        audioManager.mode = previousAudioMode
    }

    private open class SdpAdapter(private val what: String) : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) {
            Log.w(TAG, "$what failed: $error")
        }
        override fun onSetFailure(error: String?) {
            Log.w(TAG, "$what failed: $error")
        }
    }

    private companion object {
        const val TAG = "RtcSession"
    }
}
