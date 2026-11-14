package com.example.ui.screens.live

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.live.Countries
import com.example.live.LiveMode
import com.example.live.MediaState
import com.example.live.Money
import com.example.live.RtcSession
import com.example.ui.components.Avatar
import com.example.ui.components.KeepScreenOn
import com.example.ui.components.RoundAction
import com.example.ui.components.VideoView
import com.example.ui.components.formatDuration
import com.example.ui.components.rememberElapsedSeconds
import com.example.ui.theme.Violet700
import com.example.ui.viewmodel.CallPhase
import com.example.ui.viewmodel.CallUi
import com.example.ui.viewmodel.LiveState
import kotlinx.coroutines.flow.MutableStateFlow

private val CallBackground = Brush.verticalGradient(listOf(Color(0xFF1B1030), Color(0xFF0D0C12), Color(0xFF0D0C12)))
private val AcceptGreen = Color(0xFF16A34A)

@Composable
fun CallScreen(
    state: LiveState.InSession,
    call: CallUi,
    rtc: RtcSession?,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onEnd: () -> Unit,
    onToggleVideo: () -> Unit,
    onMinimize: () -> Unit,
    onNext: () -> Unit,
    onReport: () -> Unit
) {
    KeepScreenOn()
    val media by (rtc?.state ?: MutableStateFlow(MediaState.CONNECTING)).collectAsState()
    val remote by (rtc?.remoteVideo ?: MutableStateFlow(null)).collectAsState()
    val local by (rtc?.localVideo ?: MutableStateFlow(null)).collectAsState()
    val micOn by (rtc?.micOn ?: MutableStateFlow(true)).collectAsState()
    val cameraOn by (rtc?.cameraOn ?: MutableStateFlow(false)).collectAsState()
    val speakerOn by (rtc?.speakerOn ?: MutableStateFlow(false)).collectAsState()
    val seconds = rememberElapsedSeconds(call.connectedAt)
    val video = call.mode == LiveMode.VIDEO
    val remoteTrack = remote
    val showRemoteVideo = video && remoteTrack != null && media == MediaState.CONNECTED

    Box(Modifier.fillMaxSize().background(CallBackground)) {
        if (showRemoteVideo && remoteTrack != null) {
            VideoView(remoteTrack, mirror = false, modifier = Modifier.fillMaxSize())
        } else {
            Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                PulsingAvatar(state.peer.nickname, pulsing = call.phase == CallPhase.INCOMING || call.phase == CallPhase.OUTGOING)
            }
        }

        // Name, status and price on top.
        Column(
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent)))
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (call.phase != CallPhase.INCOMING) {
                    RoundAction(onClick = onMinimize, contentDescription = "Back to chat", size = 44.dp) {
                        Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null)
                    }
                } else Spacer(Modifier.size(44.dp))
                Spacer(Modifier.weight(1f))
                if (call.phase == CallPhase.ACTIVE) {
                    RoundAction(onClick = onReport, contentDescription = "Report", size = 44.dp) { Icon(Icons.Default.Flag, contentDescription = null) }
                }
            }
            Text(
                "${state.peer.nickname} ${Countries.flag(state.peer.country)}",
                color = Color.White,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                callStatusText(call, media, seconds),
                color = Color.White.copy(alpha = 0.9f),
                style = if (call.phase == CallPhase.ACTIVE) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge
            )
            val rate = call.ratePaisePerMinute.takeIf { it > 0 } ?: state.ratePaisePerMinute
            Text(
                "${Money.perMinute(rate)} · charged only while you're both connected",
                color = Color.White.copy(alpha = 0.7f),
                style = MaterialTheme.typography.labelMedium
            )
            if (state.lowBalance) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Balance runs out in about ${state.secondsLeft ?: 60}s. The call will end on its own.",
                    color = Color(0xFFFFB4AB),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        // My camera, picture-in-picture.
        val localTrack = local
        if (localTrack != null && cameraOn && call.phase != CallPhase.INCOMING) {
            Box(
                Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 150.dp, end = 16.dp)
                    .width(108.dp).aspectRatio(3f / 4f).clip(RoundedCornerShape(16.dp))
            ) {
                VideoView(localTrack, mirror = true, modifier = Modifier.fillMaxSize(), onTop = true)
            }
        }

        // Controls.
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))))
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (call.phase == CallPhase.INCOMING) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Labeled("Decline") {
                        RoundAction(onClick = onDecline, contentDescription = "Decline", danger = true, size = 72.dp) {
                            Icon(Icons.Default.CallEnd, contentDescription = null, modifier = Modifier.size(32.dp))
                        }
                    }
                    Labeled("Accept") {
                        Box(Modifier.size(72.dp).clip(CircleShape).background(AcceptGreen)) {
                            RoundAction(onClick = onAccept, contentDescription = "Accept", size = 72.dp) {
                                Icon(if (video) Icons.Default.Videocam else Icons.Default.Call, contentDescription = null, modifier = Modifier.size(32.dp))
                            }
                        }
                    }
                }
            } else {
                val inCall = call.phase == CallPhase.ACTIVE || call.phase == CallPhase.RECONNECTING
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    Control(if (micOn) Icons.Default.Mic else Icons.Default.MicOff, if (micOn) "Mute" else "Unmute", active = !micOn, enabled = rtc != null) {
                        rtc?.setMic(!micOn)
                    }
                    Control(
                        if (speakerOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.Default.PhoneInTalk,
                        if (speakerOn) "Speaker" else "Earpiece",
                        active = speakerOn,
                        enabled = rtc != null
                    ) { rtc?.setSpeaker(!speakerOn) }
                    Control(
                        if (video) Icons.Default.Videocam else Icons.Default.VideocamOff,
                        "Video",
                        active = video,
                        enabled = inCall
                    ) { onToggleVideo() }
                    Control(Icons.Default.Cameraswitch, "Flip", active = false, enabled = video && cameraOn) { rtc?.switchCamera() }
                    if (call.wholeSession && state.kind == "random" && inCall) {
                        Control(Icons.Default.SkipNext, "Next", active = false, onClick = onNext)
                    }
                }
                Spacer(Modifier.height(24.dp))
                RoundAction(onClick = onEnd, contentDescription = "End call", danger = true, size = 72.dp) {
                    Icon(Icons.Default.CallEnd, contentDescription = null, modifier = Modifier.size(32.dp))
                }
            }
        }
    }
}

@Composable
private fun PulsingAvatar(name: String, pulsing: Boolean) {
    val transition = rememberInfiniteTransition(label = "ring")
    val pulse by transition.animateFloat(
        initialValue = 1f,
        targetValue = if (pulsing) 1.18f else 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "ring-scale"
    )
    Box(contentAlignment = Alignment.Center) {
        Box(Modifier.size(150.dp).scale(pulse).clip(CircleShape).background(Violet700.copy(alpha = 0.35f)))
        Avatar(name, 120.dp)
    }
}

@Composable
private fun Labeled(label: String, content: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        content()
        Text(label, color = Color.White, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun Control(icon: ImageVector, label: String, active: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Labeled(label) {
        RoundAction(onClick = onClick, contentDescription = label, active = active, enabled = enabled, size = 56.dp) {
            Icon(icon, contentDescription = null)
        }
    }
}
