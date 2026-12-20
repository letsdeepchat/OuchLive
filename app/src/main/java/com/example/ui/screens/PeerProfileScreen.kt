package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.CallRecord
import com.example.live.Countries
import com.example.live.Identity
import com.example.live.LiveMode
import com.example.live.Money
import com.example.live.Peer
import com.example.live.endReasonText
import com.example.ui.components.AdaptiveContainer
import com.example.ui.components.Avatar
import com.example.ui.components.IdentityBadge
import com.example.ui.components.OuchButton
import com.example.ui.components.OuchButtonStyle
import com.example.ui.components.formatDuration
import com.example.ui.components.rememberThrottled
import com.example.ui.screens.live.iconFor
import java.text.DateFormat
import java.util.Date

/** The person behind a Recent Calls row, built from that row (the app keeps no other profile of them). */
fun CallRecord.toPeer() = Peer(peerNickname, Identity.fromWire(peerIdentity), peerCountry, peerId)

/**
 * A person from Recent Calls: who they are, every call with them, and Message / Voice / Video
 * actions that invite them to a new private 1-on-1 session (they get a ringing card and can accept
 * or decline). Text, emoji, photos, voice notes and calls then work as in any session.
 *
 * Rows saved before peer ids existed can't be reached again; the actions say so instead of failing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeerProfileScreen(
    record: CallRecord?,
    history: List<CallRecord>,
    connected: Boolean,
    onInvite: (Peer, LiveMode) -> Unit,
    onPermissionDenied: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var pendingMode by rememberSaveable { mutableStateOf<LiveMode?>(null) }
    var showSettings by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(record?.peerNickname ?: "Contact", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } }
            )
        }
    ) { padding ->
        AdaptiveContainer(Modifier.padding(padding)) {
            if (record == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                return@AdaptiveContainer
            }
            val peer = record.toPeer()
            val reachable = peer.id.isNotEmpty()

            val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
                val mode = pendingMode
                pendingMode = null
                if (mode != null && result.values.all { it }) onInvite(peer, mode)
                else if (mode != null) {
                    showSettings = true
                    onPermissionDenied(
                        if (mode == LiveMode.VIDEO) "Camera and microphone access are needed for video calls."
                        else "Microphone access is needed for voice calls."
                    )
                }
            }
            fun start(mode: LiveMode) {
                val needed = buildList {
                    if (mode.needsMicrophone) add(Manifest.permission.RECORD_AUDIO)
                    if (mode.needsCamera) add(Manifest.permission.CAMERA)
                }.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
                if (needed.isEmpty()) onInvite(peer, mode) else {
                    pendingMode = mode
                    launcher.launch(needed.toTypedArray())
                }
            }
            val message = rememberThrottled { start(LiveMode.CHAT) }
            val voice = rememberThrottled { start(LiveMode.AUDIO) }
            val video = rememberThrottled { start(LiveMode.VIDEO) }

            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                item(key = "header") {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Avatar(peer.nickname, 96.dp)
                        Text(
                            "${peer.nickname} ${Countries.flag(peer.country)}",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                        IdentityBadge(peer.identity)
                        Text(
                            Countries.name(peer.country),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                item(key = "actions") {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PeerAction(Icons.AutoMirrored.Filled.Chat, "Message", reachable && connected, message, Modifier.weight(1f).fillMaxHeight())
                        PeerAction(Icons.Default.Call, "Voice", reachable && connected, voice, Modifier.weight(1f).fillMaxHeight())
                        PeerAction(Icons.Default.Videocam, "Video", reachable && connected, video, Modifier.weight(1f).fillMaxHeight())
                    }
                }
                item(key = "note") {
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                when {
                                    !reachable -> "This call was saved by an older version of OuchLive, so ${peer.nickname} can't be invited from here. Calls from now on can."
                                    !connected -> "You're offline. We'll reconnect automatically."
                                    else -> "${peer.nickname} gets an invite and can accept or decline. Each session starts fresh, and you're charged per minute only while you're both connected."
                                },
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    if (showSettings) {
                        TextButton(onClick = {
                            showSettings = false
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }) { Text("Open Settings to allow access") }
                    }
                }
                item(key = "history-title") { Text("Calls with ${peer.nickname}", style = MaterialTheme.typography.titleMedium) }
                items(history.ifEmpty { listOf(record) }, key = { it.id }) { c -> HistoryRow(c) }
            }
        }
    }
}

@Composable
private fun PeerAction(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OuchButton(
        onClick = onClick,
        enabled = enabled,
        style = OuchButtonStyle.SECONDARY,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.heightIn(min = 72.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

@Composable
private fun HistoryRow(c: CallRecord) {
    val mode = LiveMode.fromWire(c.mode) ?: LiveMode.CHAT
    val connected = c.connectedMs > 0
    Card(Modifier.fillMaxWidth()) {
        ListItem(
            leadingContent = { Icon(iconFor(mode), contentDescription = mode.label, tint = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) },
            headlineContent = { Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(c.startedAt))) },
            supportingContent = { Text(if (connected) endReasonText(c.endReason) else "Not connected · " + endReasonText(c.endReason), maxLines = 2) },
            trailingContent = {
                Column(horizontalAlignment = Alignment.End) {
                    Text(if (connected) formatDuration(c.connectedMs / 1000) else "—", style = MaterialTheme.typography.labelLarge)
                    if (c.costPaise > 0) Text(Money.format(c.costPaise), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }
}
