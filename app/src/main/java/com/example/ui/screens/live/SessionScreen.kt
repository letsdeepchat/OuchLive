package com.example.ui.screens.live

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.filled.Refresh
import com.example.ui.components.rememberThrottled
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.live.Countries
import com.example.live.Delivery
import com.example.live.LiveMessage
import com.example.live.LiveMode
import com.example.live.MessageKind
import com.example.live.Money
import com.example.live.PlaybackState
import com.example.ui.components.Avatar
import com.example.ui.components.OuchButton
import com.example.ui.components.OuchButtonStyle
import com.example.ui.components.formatDuration
import com.example.ui.components.rememberElapsedSeconds
import com.example.ui.components.tactile
import com.example.ui.theme.Danger
import com.example.ui.theme.LocalOuchColors
import com.example.ui.theme.VioletGradient
import com.example.ui.viewmodel.CallPhase
import com.example.ui.viewmodel.LiveState
import com.example.ui.viewmodel.LiveViewModel
import java.text.DateFormat
import java.util.Date

private val REPORT_REASONS = listOf("Nudity or sexual content", "Harassment or hate", "Seems under 18", "Spam or scam", "Something else")

/** The tick colour for "read", picked to stand out on the violet bubble. */
private val ReadTick = Color(0xFF7DD3FC)

private val EMOJIS = listOf(
    "😀", "😂", "🤣", "😊", "😍", "🥰", "😘", "😉", "😎", "🤩", "🥳", "😇",
    "🙂", "🤔", "😅", "😬", "😴", "😢", "😭", "😡", "🤯", "😱", "🤗", "🙄",
    "👍", "👎", "👏", "🙏", "🙌", "👋", "🤝", "💪", "✌️", "🤞", "👌", "🫶",
    "❤️", "💜", "💔", "🔥", "✨", "🎉", "💯", "⭐", "🌙", "☀️", "🌹", "🍕"
)

/** What the person asked for that needs the microphone or camera first. */
private enum class NeedsPermission { RECORD, AUDIO_CALL, VIDEO_CALL, ACCEPT, CAMERA_PHOTO }

/**
 * A live session. The chat is always there (WhatsApp-style); a call (a random audio/video
 * session, or a call started from the chat) covers it full screen and can be minimised.
 */
@Composable
fun SessionScreen(state: LiveState.InSession, live: LiveViewModel) {
    val context = LocalContext.current
    val rtc by live.rtc.collectAsState()
    var confirmEnd by rememberSaveable { mutableStateOf(false) }
    var reporting by rememberSaveable { mutableStateOf(false) }
    var pending by remember { mutableStateOf<NeedsPermission?>(null) }
    var photoToConfirm by remember { mutableStateOf<Any?>(null) } // Uri or Bitmap

    val call = state.call
    val showCall = call != null && state.callScreenOpen

    // Read receipts go out only while the chat is actually on screen.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, showCall) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> live.setChatVisible(!showCall)
                Lifecycle.Event.ON_PAUSE -> live.setChatVisible(false)
                else -> Unit
            }
        }
        lifecycle.addObserver(obs)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) live.setChatVisible(!showCall)
        onDispose { lifecycle.removeObserver(obs) }
    }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) photoToConfirm = uri
    }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp: Bitmap? ->
        if (bmp != null) photoToConfirm = bmp
    }

    fun run(action: NeedsPermission) {
        when (action) {
            NeedsPermission.RECORD -> live.startRecording()
            NeedsPermission.AUDIO_CALL -> live.startCall(LiveMode.AUDIO)
            NeedsPermission.VIDEO_CALL -> live.startCall(LiveMode.VIDEO)
            NeedsPermission.ACCEPT -> live.acceptCall()
            NeedsPermission.CAMERA_PHOTO -> try {
                takePhoto.launch(null)
            } catch (e: Exception) {
                live.showMessage("No camera app was found on this phone.")
            }
        }
    }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val action = pending
        pending = null
        if (action != null && result.values.all { it }) run(action)
        else if (action != null) live.showMessage(
            when (action) {
                NeedsPermission.RECORD -> "Allow the microphone to record voice notes."
                NeedsPermission.CAMERA_PHOTO -> "Allow the camera to take a photo."
                NeedsPermission.AUDIO_CALL -> "Allow the microphone for voice calls."
                else -> "Allow the camera and microphone for video calls."
            }
        )
    }

    fun withPermissions(action: NeedsPermission) {
        val needed = when (action) {
            NeedsPermission.RECORD, NeedsPermission.AUDIO_CALL -> listOf(Manifest.permission.RECORD_AUDIO)
            NeedsPermission.VIDEO_CALL -> listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
            NeedsPermission.CAMERA_PHOTO -> listOf(Manifest.permission.CAMERA)
            NeedsPermission.ACCEPT -> buildList {
                add(Manifest.permission.RECORD_AUDIO)
                if (call?.mode == LiveMode.VIDEO) add(Manifest.permission.CAMERA)
            }
        }
        val missing = needed.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) run(action) else {
            pending = action
            permissions.launch(missing.toTypedArray())
        }
    }

    // Back: minimise the call; in the chat, leave (asking first while money is being spent).
    BackHandler {
        when {
            showCall && call?.phase == CallPhase.INCOMING -> Unit
            showCall && state.mode == LiveMode.CHAT -> live.openCallScreen(false)
            showCall -> live.openCallScreen(false)
            state.billing -> confirmEnd = true
            else -> live.leave()
        }
    }

    Box(Modifier.fillMaxSize()) {
    if (showCall && call != null) {
        CallScreen(
            state = state,
            call = call,
            rtc = rtc,
            onAccept = { withPermissions(NeedsPermission.ACCEPT) },
            onDecline = live::declineCall,
            onEnd = live::endCall,
            onToggleVideo = {
                if (call.mode == LiveMode.AUDIO && ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                    live.showMessage("Allow the camera in Settings to turn on video.")
                } else live.toggleVideo()
            },
            onMinimize = { live.openCallScreen(false) },
            onNext = live::next,
            onReport = { reporting = true }
        )
    } else {
        ChatScreen(
            state = state,
            live = live,
            onBack = { if (state.billing) confirmEnd = true else live.leave() },
            onCall = { mode -> withPermissions(if (mode == LiveMode.VIDEO) NeedsPermission.VIDEO_CALL else NeedsPermission.AUDIO_CALL) },
            onRecord = { withPermissions(NeedsPermission.RECORD) },
            onPickPhoto = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onTakePhoto = { withPermissions(NeedsPermission.CAMERA_PHOTO) },
            onReport = { reporting = true },
            onEnd = { confirmEnd = true }
        )
    }

    // Drawn in this window, above the chat or the call, so it gets the real system bar, cutout and
    // keyboard insets. (It used to be a Dialog: dialog windows don't receive those insets, so on
    // gesture-nav and tall phones its Send/Cancel row ended up under the navigation bar.)
    photoToConfirm?.let { photo ->
        PhotoPreviewOverlay(
            photo = photo,
            onCancel = { photoToConfirm = null },
            onSend = { img ->
                photoToConfirm = null
                live.sendImage(img)
            }
        )
    }
    }

    if (confirmEnd) {
        AlertDialog(
            onDismissRequest = { confirmEnd = false },
            title = { Text("Leave this ${if (call != null) "call" else "chat"}?") },
            text = {
                Text(
                    "You're being charged ${Money.perMinute(state.ratePaisePerMinute)} while you're both here. " +
                        "Leaving ends the session for both of you and stops billing."
                )
            },
            confirmButton = { TextButton(onClick = { confirmEnd = false; live.leave() }) { Text("Leave", color = Danger) } },
            dismissButton = { TextButton(onClick = { confirmEnd = false }) { Text("Stay") } }
        )
    }
    if (reporting) ReportDialog(onDismiss = { reporting = false }, onReport = { reporting = false; live.report(it) })
}

@Composable
private fun ChatScreen(
    state: LiveState.InSession,
    live: LiveViewModel,
    onBack: () -> Unit,
    onCall: (LiveMode) -> Unit,
    onRecord: () -> Unit,
    onPickPhoto: () -> Unit,
    onTakePhoto: () -> Unit,
    onReport: () -> Unit,
    onEnd: () -> Unit
) {
    val ouch = LocalOuchColors.current
    val recordingMs by live.recordingMs.collectAsState()
    val mediaVersion by live.media.version.collectAsState()
    val playback by live.player.state.collectAsState()
    val balance by live.balancePaise.collectAsState()
    var viewing by remember { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().background(ouch.chatBackground).imePadding()) {
        ChatHeader(state, onBack, onCall, onReport, onEnd, onNext = live::next)
        BillingStrip(state, balance)
        if (state.call != null && !state.callScreenOpen) ReturnToCallBanner(state) { live.openCallScreen(true) }
        if (state.lowBalance) LowBalanceBanner(state)

        val listState = rememberLazyListState()
        LaunchedEffect(state.messages.size) {
            if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.size - 1)
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            item(key = "intro") {
                SystemLine(
                    if (state.kind == "code") "Connected with ${state.peer.nickname} by room code. Messages, photos and voice notes aren't stored after the session."
                    else if (state.kind == "direct") "You're talking with ${state.peer.nickname} again, privately. Messages, photos and voice notes aren't stored after the session."
                    else "You're chatting with ${state.peer.nickname}. Be kind. You can report and block anyone from the ⋮ menu."
                )
            }
            items(state.messages, key = { it.clientId ?: it.id }) { m ->
                when {
                    m.system -> SystemLine(m.text)
                    else -> MessageRow(
                        m = m,
                        mediaVersion = mediaVersion,
                        live = live,
                        playback = playback,
                        onOpenImage = { viewing = it },
                        onRetry = { m.clientId?.let(live::retry) }
                    )
                }
            }
        }

        val rec = recordingMs
        if (rec != null) RecordingBar(rec, onCancel = live::cancelRecording, onSend = live::stopRecordingAndSend)
        else Composer(
            onSend = live::sendChat,
            onTyping = live::typing,
            onRecord = onRecord,
            onPickPhoto = onPickPhoto,
            onTakePhoto = onTakePhoto
        )
    }

    viewing?.let { key ->
        val bmp = live.media.image(key)
        if (bmp != null) FullScreenImage(bmp) { viewing = null } else viewing = null
    }
    }
}

@Composable
private fun ChatHeader(
    state: LiveState.InSession,
    onBack: () -> Unit,
    onCall: (LiveMode) -> Unit,
    onReport: () -> Unit,
    onEnd: () -> Unit,
    onNext: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    // Re-check the status every second so "typing…" fades on its own.
    val tick = rememberElapsedSeconds(state.matchedAt)
    val status = remember(tick, state.peerActivity, state.peerActivityAt, state.call) { peerStatusText(state) }
    val active = status != "Online"
    Row(
        Modifier
            .fillMaxWidth()
            .background(VioletGradient)
            .statusBarsPadding()
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HeaderIcon(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack)
        Avatar(state.peer.nickname, 40.dp)
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(
                "${state.peer.nickname} ${Countries.flag(state.peer.country)}",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                status,
                color = if (active) Color.White else Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1
            )
        }
        val canCall = state.call == null
        HeaderIcon(Icons.Default.Videocam, "Video call", { onCall(LiveMode.VIDEO) }, enabled = canCall)
        HeaderIcon(Icons.Default.Call, "Voice call", { onCall(LiveMode.AUDIO) }, enabled = canCall)
        Box {
            HeaderIcon(Icons.Default.MoreVert, "More", { menu = true })
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (state.kind == "random") DropdownMenuItem(text = { Text("Next person") }, onClick = { menu = false; onNext() })
                DropdownMenuItem(text = { Text("Report and block") }, onClick = { menu = false; onReport() })
                DropdownMenuItem(text = { Text("End session", color = Danger) }, onClick = { menu = false; onEnd() })
            }
        }
    }
}

@Composable
private fun HeaderIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit, enabled: Boolean = true) {
    Box(
        Modifier.size(48.dp).tactile(onClick = onClick, enabled = enabled, shape = CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = Color.White.copy(alpha = if (enabled) 1f else 0.4f))
    }
}

/** Timer, rate and balance: you always see what the session costs. */
@Composable
private fun BillingStrip(state: LiveState.InSession, balance: Long?) {
    val seconds = rememberElapsedSeconds(state.connectedAt)
    val text = when {
        !state.billing && state.connectedAt == null -> "Connecting… not charged yet"
        !state.billing -> "Paused · not charged"
        else -> "${formatDuration(seconds)} · ${Money.perMinute(state.ratePaisePerMinute)}" + (balance?.let { " · Balance ${Money.format(it)}" } ?: "")
    }
    Surface(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f), modifier = Modifier.fillMaxWidth()) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 5.dp)
        )
    }
}

@Composable
private fun ReturnToCallBanner(state: LiveState.InSession, onClick: () -> Unit) {
    val call = state.call ?: return
    val seconds = rememberElapsedSeconds(call.connectedAt)
    val label = when (call.phase) {
        CallPhase.INCOMING -> "Incoming ${if (call.mode == LiveMode.VIDEO) "video" else "voice"} call · tap to answer"
        CallPhase.OUTGOING -> "Ringing… tap to return to the call"
        CallPhase.ACTIVE -> "Tap to return to the call · ${formatDuration(seconds)}"
        else -> "Connecting the call… tap to return"
    }
    Row(
        Modifier.fillMaxWidth().tactile(onClick = onClick, shape = RoundedCornerShape(0.dp)).background(Color(0xFF16A34A)).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(if (call.mode == LiveMode.VIDEO) Icons.Default.Videocam else Icons.Default.Call, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = Color.White, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun LowBalanceBanner(state: LiveState.InSession) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Text(
            "Your balance runs out in about ${state.secondsLeft ?: 60} seconds. The session will end on its own; top up in Wallet afterwards.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun SystemLine(text: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f), shape = RoundedCornerShape(10.dp), shadowElevation = 1.dp) {
            Text(
                text,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 320.dp).padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
    }
}

private val timeFormat: DateFormat = DateFormat.getTimeInstance(DateFormat.SHORT)

@Composable
private fun MessageRow(
    m: LiveMessage,
    mediaVersion: Int,
    live: LiveViewModel,
    playback: PlaybackState,
    onOpenImage: (String) -> Unit,
    onRetry: () -> Unit = {}
) {
    val ouch = LocalOuchColors.current
    val mine = m.fromMe
    val failed = mine && m.delivery == Delivery.FAILED
    val shape = if (mine) RoundedCornerShape(18.dp, 4.dp, 18.dp, 18.dp) else RoundedCornerShape(4.dp, 18.dp, 18.dp, 18.dp)
    val bg: Brush = if (mine) VioletGradient else SolidColor(ouch.peerBubble)
    val fg = if (mine) Color.White else ouch.onPeerBubble
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Column(
            Modifier
                .widthIn(max = 300.dp)
                .then(if (failed) Modifier.tactile(onClick = onRetry, shape = shape) else Modifier)
                .clip(shape)
                .background(bg, shape)
                .padding(if (m.kind == MessageKind.IMAGE) 4.dp else 0.dp)
        ) {
            when (m.kind) {
                MessageKind.TEXT -> Text(
                    m.text,
                    color = fg,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp)
                )
                MessageKind.IMAGE -> ImageContent(m, mediaVersion, live, onOpenImage)
                MessageKind.VOICE -> VoiceContent(m, mediaVersion, live, playback, fg)
            }
            Row(
                Modifier.align(Alignment.End).padding(start = 12.dp, end = 10.dp, bottom = 6.dp, top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(timeFormat.format(Date(m.sentAt)), color = fg.copy(alpha = 0.75f), fontSize = 11.sp)
                if (mine) DeliveryTick(m.delivery)
            }
        }
    }
    if (failed) {
        Row(
            Modifier.heightIn(min = 32.dp).tactile(onClick = onRetry, shape = RoundedCornerShape(8.dp)).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(Icons.Default.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(14.dp))
            Text("Not sent · Tap to retry", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
        }
    }
    }
}

@Composable
fun DeliveryTick(delivery: Delivery) {
    val (icon, tint, label) = when (delivery) {
        Delivery.SENDING -> Triple(Icons.Default.Schedule, Color.White.copy(alpha = 0.7f), "Sending")
        Delivery.SENT -> Triple(Icons.Default.Done, Color.White.copy(alpha = 0.8f), "Sent")
        Delivery.DELIVERED -> Triple(Icons.Default.DoneAll, Color.White.copy(alpha = 0.8f), "Delivered")
        Delivery.READ -> Triple(Icons.Default.DoneAll, ReadTick, "Read")
        Delivery.FAILED -> Triple(Icons.Default.ErrorOutline, Color(0xFFFFB4AB), "Not sent")
    }
    Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(16.dp))
}

@Composable
private fun ImageContent(m: LiveMessage, mediaVersion: Int, live: LiveViewModel, onOpenImage: (String) -> Unit) {
    val key = m.mediaId ?: m.localPath
    LaunchedEffect(m.mediaId) { if (m.mediaId != null) live.loadMedia(m) }
    val bmp = remember(key, mediaVersion) { key?.let { live.media.image(it) } ?: m.localPath?.let { live.media.image(it) } }
    val ratio = if (m.width > 0 && m.height > 0) (m.width.toFloat() / m.height).coerceIn(0.5f, 2f) else 1f
    Box(
        Modifier
            .width(240.dp)
            .aspectRatio(ratio)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black.copy(alpha = 0.15f))
            .then(if (bmp != null && key != null) Modifier.tactile(onClick = { onOpenImage(if (live.media.image(key) != null) key else m.localPath ?: key) }, shape = RoundedCornerShape(14.dp)) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null) {
            Image(bmp.asImageBitmap(), contentDescription = "Photo", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp, color = Color.White)
        }
        if (m.delivery == Delivery.SENDING) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.3f)), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp, color = Color.White)
            }
        }
    }
}

@Composable
private fun VoiceContent(m: LiveMessage, mediaVersion: Int, live: LiveViewModel, playback: PlaybackState, fg: Color) {
    val key = m.mediaId ?: m.localPath
    LaunchedEffect(m.mediaId) { if (m.mediaId != null) live.loadMedia(m) }
    val ready = remember(key, mediaVersion) { key != null && (live.media.voiceFile(key) != null || (m.localPath != null && live.media.voiceFile(m.localPath) != null)) }
    val isThis = playback.key == key && key != null
    val duration = if (isThis && playback.durationMs > 0) playback.durationMs else m.durationMs
    val position = if (isThis) playback.positionMs else 0
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    Row(
        Modifier.width(250.dp).padding(start = 6.dp, end = 12.dp, top = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(42.dp).tactile(onClick = { live.playVoice(m) }, enabled = ready, shape = CircleShape)
                .background(fg.copy(alpha = 0.18f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (!ready) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = fg)
            else Icon(
                if (isThis && playback.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (isThis && playback.playing) "Pause" else "Play voice note",
                tint = fg
            )
        }
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Slider(
                value = if (dragging) dragValue else if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                onValueChange = { dragging = true; dragValue = it },
                onValueChangeFinished = { dragging = false; if (key != null) live.player.seek(key, dragValue) },
                enabled = isThis,
                colors = SliderDefaults.colors(
                    thumbColor = fg, activeTrackColor = fg, inactiveTrackColor = fg.copy(alpha = 0.3f),
                    disabledThumbColor = fg.copy(alpha = 0.7f), disabledInactiveTrackColor = fg.copy(alpha = 0.3f), disabledActiveTrackColor = fg
                ),
                modifier = Modifier.height(24.dp)
            )
            Text(
                formatDuration(((if (isThis && position > 0) position else duration) / 1000)),
                color = fg.copy(alpha = 0.8f),
                fontSize = 11.sp,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
        Icon(Icons.Default.Mic, contentDescription = null, tint = fg.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun Composer(
    onSend: (String) -> Unit,
    onTyping: () -> Unit,
    onRecord: () -> Unit,
    onPickPhoto: () -> Unit,
    onTakePhoto: () -> Unit
) {
    var draft by rememberSaveable { mutableStateOf("") }
    var emojiOpen by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.Bottom) {
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .background(scheme.surface, RoundedCornerShape(26.dp))
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ComposerIcon(
                    if (emojiOpen) Icons.Default.Keyboard else Icons.Default.EmojiEmotions,
                    if (emojiOpen) "Show keyboard" else "Emoji"
                ) {
                    if (emojiOpen) emojiOpen = false else {
                        keyboard?.hide()
                        emojiOpen = true
                    }
                }
                Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
                    if (draft.isEmpty()) Text("Message", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                    BasicTextField(
                        value = draft,
                        onValueChange = {
                            draft = it.take(1000)
                            if (it.isNotBlank()) onTyping()
                        },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
                        cursorBrush = SolidColor(scheme.primary),
                        maxLines = 5,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                ComposerIcon(Icons.Default.AttachFile, "Send a photo", onPickPhoto)
                if (draft.isBlank()) ComposerIcon(Icons.Default.PhotoCamera, "Take a photo", onTakePhoto)
            }
            Spacer(Modifier.width(6.dp))
            val canSend = draft.isNotBlank()
            val sendOrRecord = rememberThrottled(500) {
                if (draft.isNotBlank()) {
                    onSend(draft)
                    draft = ""
                } else {
                    focus.clearFocus()
                    onRecord()
                }
            }
            Box(
                Modifier
                    .size(52.dp)
                    .tactile(onClick = sendOrRecord, shape = CircleShape)
                    .background(VioletGradient, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (canSend) Icons.AutoMirrored.Filled.Send else Icons.Default.Mic,
                    contentDescription = if (canSend) "Send" else "Record a voice note",
                    tint = Color.White
                )
            }
        }
        AnimatedVisibility(emojiOpen) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(44.dp),
                modifier = Modifier.fillMaxWidth().height(220.dp).background(scheme.surface),
                contentPadding = PaddingValues(8.dp)
            ) {
                items(EMOJIS) { e ->
                    Box(
                        Modifier.size(44.dp).tactile(onClick = { draft = (draft + e).take(1000); onTyping() }, shape = RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) { Text(e, fontSize = 24.sp) }
                }
            }
        }
    }
}

@Composable
private fun ComposerIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).tactile(onClick = onClick, shape = CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RecordingBar(elapsedMs: Long, onCancel: () -> Unit, onSend: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            Modifier.weight(1f).height(50.dp).background(scheme.surface, RoundedCornerShape(26.dp)).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(42.dp).tactile(onClick = onCancel, shape = CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Delete, contentDescription = "Cancel recording", tint = Danger)
            }
            Box(Modifier.size(10.dp).background(Danger, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(formatDuration(elapsedMs / 1000), style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
            Spacer(Modifier.width(12.dp))
            Text("Recording… tap ➤ to send", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, maxLines = 1)
        }
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier.size(50.dp).tactile(onClick = onSend, shape = CircleShape).background(VioletGradient, CircleShape),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send voice note", tint = Color.White) }
    }
}

/** The photo the person picked, prepared for sending (scaled, compressed) and shown as a preview. */
private sealed interface PreparedPreview {
    data object Loading : PreparedPreview
    class Ready(val image: com.example.live.PreparedImage, val bitmap: Bitmap) : PreparedPreview
    data object Failed : PreparedPreview
}

/**
 * Full-screen photo preview with Cancel and Send.
 *
 * Layout: header, then the photo in the remaining space (weight 1, ContentScale.Fit), then the
 * action row. The whole column is inset by safeDrawing (status bar, cutout, navigation bar and
 * keyboard), so a portrait, landscape or very tall screenshot can only shrink to fit; it can never
 * push the 56 dp Cancel/Send buttons off screen. The photo is decoded, downscaled to 1280 px and
 * compressed once, off the UI thread, and that same result is what gets sent.
 */
@Composable
internal fun PhotoPreviewOverlay(photo: Any, onCancel: () -> Unit, onSend: (com.example.live.PreparedImage) -> Unit) {
    val context = LocalContext.current
    val prepared by androidx.compose.runtime.produceState<PreparedPreview>(PreparedPreview.Loading, photo) {
        val img = when (photo) {
            is Uri -> com.example.live.ChatImages.fromUri(context, photo)
            is Bitmap -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { com.example.live.ChatImages.fromBitmap(photo) }
            else -> null
        }
        val bmp = img?.let { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { com.example.live.ChatImages.decode(it.bytes) } }
        value = if (img != null && bmp != null) PreparedPreview.Ready(img, bmp) else PreparedPreview.Failed
    }
    BackHandler(onBack = onCancel)
    val send = rememberThrottled(1_000) { (prepared as? PreparedPreview.Ready)?.let { onSend(it.image) } }
    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            // Swallow touches so nothing underneath (chat or call controls) reacts.
            .pointerInput(Unit) { detectTapGestures { } }
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).tactile(onClick = onCancel, shape = CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Close, contentDescription = "Cancel", tint = Color.White)
            }
            Text("Send photo", color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 4.dp))
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            when (val p = prepared) {
                is PreparedPreview.Ready -> Image(
                    p.bitmap.asImageBitmap(),
                    contentDescription = "Photo preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                PreparedPreview.Loading -> CircularProgressIndicator(color = Color.White)
                PreparedPreview.Failed -> Text(
                    "Couldn't open that photo. Try another one.",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OuchButton(onClick = onCancel, style = OuchButtonStyle.SECONDARY, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                Text("Cancel", maxLines = 1)
            }
            OuchButton(onClick = send, enabled = prepared is PreparedPreview.Ready, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null)
                Text("Send", maxLines = 1)
            }
        }
    }
}

/** Pinch-to-zoom photo viewer, drawn in this window with safe-area insets for its close button. */
@Composable
private fun FullScreenImage(bitmap: Bitmap, onDismiss: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    BackHandler(onBack = onDismiss)
    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }) {
        Image(
            bitmap.asImageBitmap(),
            contentDescription = "Photo",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 5f)
                        if (scale == 1f) { offsetX = 0f; offsetY = 0f } else { offsetX += pan.x; offsetY += pan.y }
                    }
                }
                .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offsetX, translationY = offsetY)
        )
        Box(
            Modifier.align(Alignment.TopStart).windowInsetsPadding(WindowInsets.safeDrawing).padding(8.dp).size(48.dp)
                .tactile(onClick = onDismiss, shape = CircleShape).background(Color.Black.copy(alpha = 0.4f), CircleShape),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White) }
    }
}

@Composable
fun ReportDialog(onDismiss: () -> Unit, onReport: (String) -> Unit) {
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
