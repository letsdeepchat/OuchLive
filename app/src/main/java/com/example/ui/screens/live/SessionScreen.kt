package com.example.ui.screens.live

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.live.LiveMessage
import com.example.live.LiveMode
import com.example.live.MediaState
import com.example.live.Money
import com.example.live.RtcSession
import com.example.ui.components.Avatar
import com.example.ui.components.IdentityBadge
import com.example.ui.components.KeepScreenOn
import com.example.ui.components.PeerLine
import com.example.ui.components.RealPersonBadge
import com.example.ui.components.VideoView
import com.example.ui.components.formatDuration
import com.example.ui.components.rememberElapsedSeconds
import com.example.ui.viewmodel.LiveState
import java.text.DateFormat
import java.util.Date

private val REPORT_REASONS = listOf("Nudity or sexual content", "Harassment or hate", "Seems under 18", "Spam or scam", "Something else")

@Composable
fun SessionScreen(
    state: LiveState.InSession,
    rtc: RtcSession?,
    onSend: (String) -> Unit,
    onTyping: () -> Unit,
    onEnd: () -> Unit,
    onNext: () -> Unit,
    onReport: (String) -> Unit
) {
    var confirmEnd by rememberSaveable { mutableStateOf(false) }
    var reporting by rememberSaveable { mutableStateOf(false) }
    BackHandler { confirmEnd = true }
    if (state.mode != LiveMode.CHAT) KeepScreenOn()

    when (state.mode) {
        LiveMode.CHAT -> ChatSession(state, onSend, onTyping, onEnd = { confirmEnd = true }, onNext, onReport = { reporting = true })
        LiveMode.AUDIO, LiveMode.VIDEO -> CallSession(state, rtc, onEnd = onEnd, onNext = onNext, onReport = { reporting = true })
    }

    if (confirmEnd) {
        AlertDialog(
            onDismissRequest = { confirmEnd = false },
            title = { Text("End this ${if (state.mode == LiveMode.CHAT) "chat" else "call"}?") },
            confirmButton = { TextButton(onClick = { confirmEnd = false; onEnd() }) { Text("End") } },
            dismissButton = { TextButton(onClick = { confirmEnd = false }) { Text("Stay") } }
        )
    }
    if (reporting) ReportDialog(onDismiss = { reporting = false }, onReport = { reporting = false; onReport(it) })
}

/** Connection, timer and balance, in one line. */
@Composable
private fun StatusLine(state: LiveState.InSession, media: MediaState?, color: Color) {
    val seconds = rememberElapsedSeconds(state.connectedAt)
    val text = when {
        media == MediaState.RECONNECTING -> "Reconnecting… billing paused"
        state.mode != LiveMode.CHAT && !state.billing && state.connectedAt == null -> "Connecting… not charged yet"
        !state.billing -> "Paused · not charged"
        else -> "${formatDuration(seconds)} · ${Money.perMinute(state.ratePaisePerMinute)}"
    }
    Text(text, style = MaterialTheme.typography.labelMedium, color = color)
}

@Composable
private fun LowBalanceBanner(state: LiveState.InSession) {
    if (!state.lowBalance) return
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Text(
            "Your balance runs out in about ${state.secondsLeft ?: 60} seconds. The session will end on its own; top up in Wallet afterwards.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}

// ---- text chat -------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatSession(
    state: LiveState.InSession,
    onSend: (String) -> Unit,
    onTyping: () -> Unit,
    onEnd: () -> Unit,
    onNext: () -> Unit,
    onReport: () -> Unit
) {
    var draft by rememberSaveable { mutableStateOf("") }
    var menu by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val peerTyping = System.currentTimeMillis() - state.peerTypingAt < 4_000
    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.lastIndex)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(state.peer.nickname, 36.dp)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            PeerLine(state.peer)
                            StatusLine(state, null, MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                actions = {
                    if (state.kind == "random") {
                        IconButton(onClick = onNext) { Icon(Icons.Default.SkipNext, contentDescription = "Next person") }
                    }
                    IconButton(onClick = onEnd) { Icon(Icons.Default.CallEnd, contentDescription = "End chat", tint = MaterialTheme.colorScheme.error) }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Report and block") },
                                leadingIcon = { Icon(Icons.Default.Flag, contentDescription = null) },
                                onClick = { menu = false; onReport() }
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            LowBalanceBanner(state)
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item {
                    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RealPersonBadge()
                            IdentityBadge(state.peer.identity)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "You're chatting 1-on-1 with ${state.peer.nickname}. Say hi! Messages aren't stored on our server.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                items(state.messages, key = { it.id }) { Bubble(it) }
                if (peerTyping) {
                    item {
                        Text("${state.peer.nickname} is typing…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = {
                        draft = it.take(1000)
                        onTyping()
                    },
                    placeholder = { Text("Message") },
                    maxLines = 4,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                FilledIconButton(
                    onClick = {
                        onSend(draft)
                        draft = ""
                    },
                    enabled = draft.isNotBlank()
                ) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send") }
            }
        }
    }
}

@Composable
private fun Bubble(m: LiveMessage) {
    val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(m.sentAt))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.fromMe) Arrangement.End else Arrangement.Start) {
        Surface(
            color = if (m.fromMe) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = if (m.fromMe) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            shape = RoundedCornerShape(
                topStart = 18.dp, topEnd = 18.dp,
                bottomStart = if (m.fromMe) 18.dp else 4.dp,
                bottomEnd = if (m.fromMe) 4.dp else 18.dp
            ),
            modifier = Modifier.widthIn(max = 300.dp)
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text(m.text, style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (m.pending) "Sending…" else time,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.End)
                )
            }
        }
    }
}

// ---- audio / video ---------------------------------------------------------

@Composable
private fun CallSession(state: LiveState.InSession, rtc: RtcSession?, onEnd: () -> Unit, onNext: () -> Unit, onReport: () -> Unit) {
    val media by (rtc?.state ?: kotlinx.coroutines.flow.MutableStateFlow(MediaState.CONNECTING)).collectAsState()
    val remote by (rtc?.remoteVideo ?: kotlinx.coroutines.flow.MutableStateFlow(null)).collectAsState()
    val local by (rtc?.localVideo ?: kotlinx.coroutines.flow.MutableStateFlow(null)).collectAsState()
    val micOn by (rtc?.micOn ?: kotlinx.coroutines.flow.MutableStateFlow(true)).collectAsState()
    val cameraOn by (rtc?.cameraOn ?: kotlinx.coroutines.flow.MutableStateFlow(false)).collectAsState()
    val speakerOn by (rtc?.speakerOn ?: kotlinx.coroutines.flow.MutableStateFlow(false)).collectAsState()
    val video = state.mode == LiveMode.VIDEO
    val dark = Color(0xFF0F081D)

    Box(Modifier.fillMaxSize().background(dark)) {
        val remoteTrack = remote
        if (video && remoteTrack != null && media == MediaState.CONNECTED) {
            VideoView(remoteTrack, mirror = false, modifier = Modifier.fillMaxSize())
        } else {
            Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Avatar(state.peer.nickname, 120.dp)
                Text(
                    when (media) {
                        MediaState.CONNECTING -> "Connecting…"
                        MediaState.RECONNECTING -> "Reconnecting…"
                        MediaState.FAILED -> "Connection failed"
                        MediaState.CONNECTED -> if (video) "Camera off" else "Connected"
                    },
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.bodyLarge
                )
            }
        }

        // Partner info on top.
        Column(
            Modifier.fillMaxWidth().statusBarsPadding()
                .background(Color.Black.copy(alpha = 0.35f))
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    PeerLine(state.peer, color = Color.White)
                    StatusLine(state, media, Color.White.copy(alpha = 0.85f))
                }
                RealPersonBadge()
                Spacer(Modifier.width(6.dp))
                IdentityBadge(state.peer.identity)
            }
            if (state.lowBalance) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Balance runs out in about ${state.secondsLeft ?: 60}s. The call will end on its own.",
                    color = Color(0xFFFFB4AB),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        // Your own camera, picture-in-picture.
        val localTrack = local
        if (video && localTrack != null && cameraOn) {
            Box(
                Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 96.dp, end = 16.dp)
                    .width(108.dp).aspectRatio(3f / 4f).clip(RoundedCornerShape(16.dp))
            ) {
                VideoView(localTrack, mirror = true, modifier = Modifier.fillMaxSize(), onTop = true)
            }
        }

        // Controls.
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 24.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CallButton(if (micOn) Icons.Default.Mic else Icons.Default.MicOff, if (micOn) "Mute" else "Unmute", active = !micOn) {
                rtc?.setMic(!micOn)
            }
            if (video) {
                CallButton(if (cameraOn) Icons.Default.Videocam else Icons.Default.VideocamOff, if (cameraOn) "Camera off" else "Camera on", active = !cameraOn) {
                    rtc?.setCamera(!cameraOn)
                }
                CallButton(Icons.Default.Cameraswitch, "Flip", active = false) { rtc?.switchCamera() }
            } else {
                CallButton(if (speakerOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.Default.PhoneInTalk, if (speakerOn) "Speaker" else "Earpiece", active = speakerOn) {
                    rtc?.setSpeaker(!speakerOn)
                }
            }
            if (state.kind == "random") CallButton(Icons.Default.SkipNext, "Next", active = false, onClick = onNext)
            CallButton(Icons.Default.Flag, "Report", active = false, onClick = onReport)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                FilledIconButton(
                    onClick = onEnd,
                    modifier = Modifier.size(64.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFE5484D), contentColor = Color.White)
                ) { Icon(Icons.Default.CallEnd, contentDescription = "End call") }
                Text("End", color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun CallButton(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledIconButton(
            onClick = onClick,
            modifier = Modifier.size(48.dp).clip(CircleShape),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = if (active) Color.White else Color.White.copy(alpha = 0.18f),
                contentColor = if (active) Color.Black else Color.White
            )
        ) { Icon(icon, contentDescription = label) }
        Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun ReportDialog(onDismiss: () -> Unit, onReport: (String) -> Unit) {
    var reason by rememberSaveable { mutableStateOf(REPORT_REASONS.first()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Report and block") },
        text = {
            Column {
                Text("This ends the session and you'll never be matched again.", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                REPORT_REASONS.forEach { r ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = reason == r, onClick = { reason = r }, role = Role.RadioButton).padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = reason == r, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text(r)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onReport(reason) }) { Text("Report", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
