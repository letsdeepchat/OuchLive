package com.example.live

/**
 * Camera and microphone state for the two people in a call, kept strictly apart.
 *
 * [local] only ever changes because of something I did on this phone. [remote] only ever changes
 * because of a media_state (or call-mode upgrade) that the server stamped as coming from my partner.
 * There is no shared "video on" flag: before this, the call screen's camera button switched the
 * whole call between audio and video, which turned the partner's camera off and hid their video.
 */
data class CallParticipants(
    val local: ParticipantMedia,
    val remote: ParticipantMedia
) {
    companion object {
        fun start(video: Boolean) = CallParticipants(
            local = ParticipantMedia(videoEnabled = video),
            remote = ParticipantMedia(videoEnabled = video)
        )
    }
}

sealed interface CallMediaEvent {
    /** I turned my camera on or off. */
    data class LocalCamera(val on: Boolean) : CallMediaEvent
    /** My camera finished switching; [facing] is where it points now. */
    data class LocalFacing(val facing: Facing) : CallMediaEvent
    data class LocalMic(val on: Boolean) : CallMediaEvent
    /** My partner reported their own state. */
    data class Remote(val state: ParticipantMedia) : CallMediaEvent
    /** My partner upgraded an audio call to video (older apps send only this, no media_state). */
    data object RemoteStartedVideo : CallMediaEvent
}

object CallMedia {
    fun reduce(s: CallParticipants, e: CallMediaEvent): CallParticipants = when (e) {
        is CallMediaEvent.LocalCamera -> s.copy(local = s.local.copy(videoEnabled = e.on))
        is CallMediaEvent.LocalFacing -> s.copy(local = s.local.copy(facing = e.facing))
        is CallMediaEvent.LocalMic -> s.copy(local = s.local.copy(audioEnabled = e.on))
        is CallMediaEvent.Remote -> s.copy(remote = e.state)
        CallMediaEvent.RemoteStartedVideo -> s.copy(remote = s.remote.copy(videoEnabled = true))
    }

    /** My own preview is mirrored for the front camera only, like a mirror; never for the rear one. */
    fun mirrorLocal(facing: Facing): Boolean = facing == Facing.FRONT

    /** My partner's video is shown as they send it. Their camera direction never mirrors it on my phone. */
    const val MIRROR_REMOTE = false
}
