package com.example.ui.screens.live

import com.example.live.LiveMode
import com.example.live.MediaState
import com.example.ui.components.formatDuration
import com.example.ui.viewmodel.CallPhase
import com.example.ui.viewmodel.CallUi
import com.example.ui.viewmodel.LiveState

// Words shown on the chat header and the call screen. Plain functions so they're unit-tested.

/** "typing…", "recording audio…", "In call", "Online". */
fun peerStatusText(state: LiveState.InSession, now: Long = System.currentTimeMillis()): String {
    val fresh = now - state.peerActivityAt < 6_000
    return when {
        fresh && state.peerActivity == "typing" -> "typing…"
        fresh && state.peerActivity == "recording" -> "recording audio…"
        state.call?.phase == CallPhase.ACTIVE -> "In call"
        state.call != null -> "Calling…"
        else -> "Online"
    }
}

/** What the call screen says under the name. */
fun callStatusText(call: CallUi, media: MediaState?, seconds: Long): String {
    val kind = if (call.mode == LiveMode.VIDEO) "video" else "voice"
    return when {
        call.phase == CallPhase.INCOMING -> "Incoming $kind call"
        call.phase == CallPhase.OUTGOING -> "Ringing…"
        call.phase == CallPhase.RECONNECTING || media == MediaState.RECONNECTING -> "Reconnecting… billing paused"
        call.phase == CallPhase.CONNECTING -> "Connecting… not charged yet"
        else -> formatDuration(seconds)
    }
}

