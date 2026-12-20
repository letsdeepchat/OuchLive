package com.example.ui.screens.live

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import com.example.ui.components.OuchButton
import com.example.ui.components.OuchButtonStyle
import com.example.ui.components.SelectChip
import com.example.ui.components.tactile
import com.example.ui.theme.Violet300
import com.example.ui.theme.VioletGradient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.sp
import com.example.ui.components.CHIP_BORDER
import com.example.ui.components.rememberThrottled
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.LiveAccount
import com.example.live.Countries
import com.example.live.Identity
import com.example.live.LiveMode
import com.example.live.Money
import com.example.live.ServerConfig
import com.example.live.SocketState
import com.example.ui.components.AdaptiveContainer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveHomeScreen(
    account: LiveAccount,
    balancePaise: Long?,
    config: ServerConfig?,
    socketState: SocketState,
    onSearch: (LiveMode, Set<Identity>) -> Unit,
    onCreateCode: (LiveMode) -> Unit,
    onJoinCode: (String, LiveMode) -> Unit,
    onOpenWallet: () -> Unit,
    onPermissionDenied: (String) -> Unit
) {
    val context = LocalContext.current
    var mode by rememberSaveable { mutableStateOf(LiveMode.CHAT) }
    var wants by rememberSaveable { mutableStateOf(Identity.entries.toSet()) }
    var code by rememberSaveable { mutableStateOf("") }
    var afterPermission by rememberSaveable { mutableStateOf<String?>(null) }

    fun perform(action: String) {
        when (action) {
            "search" -> onSearch(mode, wants)
            "create" -> onCreateCode(mode)
            "join" -> onJoinCode(code, mode)
        }
    }

    fun permissionsFor(m: LiveMode) = buildList {
        if (m.needsMicrophone) add(Manifest.permission.RECORD_AUDIO)
        if (m.needsCamera) add(Manifest.permission.CAMERA)
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val action = afterPermission
        afterPermission = null
        if (result.values.all { it }) {
            action?.let(::perform)
        } else {
            onPermissionDenied(
                if (mode == LiveMode.VIDEO) "Camera and microphone access are needed for video calls. You can allow them in Settings."
                else "Microphone access is needed for audio calls. You can allow it in Settings."
            )
        }
    }

    fun withPermissions(action: String) {
        val missing = permissionsFor(mode).filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) perform(action) else {
            afterPermission = action
            launcher.launch(missing.toTypedArray())
        }
    }

    val rate = config?.ratesPaisePerMinute?.get(mode)
    val myIdentity = Identity.fromWire(account.identity)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Live") },
                actions = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .tactile(onClick = onOpenWallet, shape = RoundedCornerShape(50))
                            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f), RoundedCornerShape(50))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.AccountBalanceWallet, contentDescription = null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(balancePaise?.let { Money.format(it) } ?: "Wallet", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
            )
        }
    ) { padding ->
        AdaptiveContainer(Modifier.padding(padding)) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (socketState != SocketState.CONNECTED) {
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
                        Text(
                            if (socketState == SocketState.CONNECTING) "Connecting to OuchLive…" else "Offline. We'll reconnect automatically.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                Text("Choose how to talk", style = MaterialTheme.typography.titleMedium)
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LiveMode.entries.forEach { m ->
                        ModeCard(
                            mode = m,
                            selected = m == mode,
                            rate = config?.ratesPaisePerMinute?.get(m),
                            onClick = { mode = m },
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                }

                Text("Who would you like to meet?", style = MaterialTheme.typography.titleMedium)
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Identity.entries.forEach { id ->
                        val selected = id in wants
                        SelectChip(
                            selected = selected,
                            onClick = { wants = if (selected) wants - id else wants + id },
                            label = id.label,
                            sublabel = id.meaning,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                }
                Text(
                    when (wants.size) {
                        0 -> "Pick at least one."
                        Identity.entries.size -> "Everyone selected. Tap to narrow it down."
                        else -> "Meeting: " + wants.sortedBy { it.ordinal }.joinToString(" + ") { it.label }
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (wants.isEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
                Text(
                    "You're ${myIdentity?.label ?: "?"} (${myIdentity?.meaning ?: "not set"}) in ${Countries.flag(account.country)} ${Countries.name(account.country)}. " +
                        "You'll only meet people whose own choice includes you too.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OuchButton(
                    onClick = rememberThrottled { withPermissions("search") },
                    enabled = wants.isNotEmpty() && socketState == SocketState.CONNECTED,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                ) {
                    Icon(iconFor(mode), contentDescription = null)
                    Text("Start ${mode.label}", fontWeight = FontWeight.SemiBold)
                }
                Text(
                    (rate?.let { "${Money.perMinute(it)} · " } ?: "") + "Charged only while you're both connected. Never while searching or ringing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    HorizontalDivider(Modifier.weight(1f))
                    Text("or connect with a room code", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp))
                    HorizontalDivider(Modifier.weight(1f))
                }

                OutlinedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            "Share a code with someone you know. When you both enter it, you're connected privately, 1-on-1. Filters don't apply.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        RoomCodeRow(
                            code = code,
                            onCode = { code = it },
                            onJoin = { withPermissions("join") },
                            enabled = socketState != SocketState.DISCONNECTED
                        )
                        OuchButton(onClick = { withPermissions("create") }, style = OuchButtonStyle.SECONDARY, modifier = Modifier.fillMaxWidth()) {
                            Text("Create a new code")
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

fun iconFor(mode: LiveMode): ImageVector = when (mode) {
    LiveMode.CHAT -> Icons.AutoMirrored.Filled.Chat
    LiveMode.AUDIO -> Icons.Default.Call
    LiveMode.VIDEO -> Icons.Default.Videocam
}

@Composable
private fun ModeCard(mode: LiveMode, selected: Boolean, rate: Long?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(18.dp)
    val scheme = MaterialTheme.colorScheme
    val fg = if (selected) Color.White else scheme.onSurfaceVariant
    Column(
        modifier
            .shadow(if (selected) 12.dp else 0.dp, shape, ambientColor = scheme.primary, spotColor = scheme.primary)
            .tactile(onClick = onClick, shape = shape, role = Role.RadioButton)
            .background(if (selected) VioletGradient else SolidColor(scheme.onSurface.copy(alpha = 0.04f)), shape)
            .border(CHIP_BORDER, if (selected) Violet300 else scheme.outline.copy(alpha = 0.7f), shape)
            .semantics { this.selected = selected }
            .padding(vertical = 14.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
    ) {
        Icon(iconFor(mode), contentDescription = null, tint = fg)
        Text(
            when (mode) {
                LiveMode.CHAT -> "Chat"
                LiveMode.AUDIO -> "Audio"
                LiveMode.VIDEO -> "Video"
            },
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1
        )
        rate?.let { Text(Money.perMinute(it), style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.85f)) }
    }
}

/**
 * Room code field and Join button on one line. Both are the same height (the row's intrinsic
 * height, at least 56 dp), share the 16 dp corner radius and sit on one midline. The field has no
 * floating label (which added 8 dp above the box and pushed it below the button's centre); the hint
 * and any error live in one always-present line under the row, so the button never moves.
 */
@Composable
private fun RoomCodeRow(code: String, onCode: (String) -> Unit, onJoin: () -> Unit, enabled: Boolean) {
    var attempted by rememberSaveable { mutableStateOf(false) }
    val valid = isValidRoomCode(code)
    val showError = attempted && !valid
    val shape = RoundedCornerShape(16.dp)
    val join = rememberThrottled {
        attempted = true
        if (isValidRoomCode(code)) onJoin()
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = code,
                onValueChange = { v -> onCode(cleanRoomCode(v)) },
                placeholder = { Text("Room code", maxLines = 1) },
                singleLine = true,
                isError = showError,
                shape = shape,
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { join() }),
                modifier = Modifier.weight(1f).heightIn(min = 56.dp).semantics { contentDescription = "Room code" }
            )
            OuchButton(
                onClick = join,
                enabled = enabled && valid,
                shape = shape,
                modifier = Modifier.fillMaxHeight().widthIn(min = 96.dp)
            ) { Text("Join", fontWeight = FontWeight.SemiBold, maxLines = 1) }
        }
        Text(
            if (showError) "Room codes are 4 to 12 letters or digits." else "4 to 12 letters or digits · ${code.length}/12",
            style = MaterialTheme.typography.bodySmall,
            color = if (showError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.padding(start = 4.dp)
        )
    }
}

/** Keeps letters and digits only (spaces, dashes and pasted whitespace are dropped), upper-cased, max 12. */
fun cleanRoomCode(raw: String): String = raw.filter { it.isLetterOrDigit() && it.code < 128 }.take(12).uppercase()

fun isValidRoomCode(code: String): Boolean = code.length in 4..12 && code.all { it in 'A'..'Z' || it in '0'..'9' }
