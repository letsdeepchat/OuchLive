package com.example.ui.screens.live

import com.example.ui.components.OuchButton
import com.example.ui.components.OuchButtonStyle
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.example.live.Countries
import com.example.ui.components.Avatar
import com.example.live.LiveMode
import com.example.ui.components.formatDuration
import com.example.ui.components.rememberElapsedSeconds
import com.example.ui.viewmodel.LiveState

@Composable
fun MatchmakingScreen(state: LiveState, myCountry: String, onCancel: () -> Unit) {
    BackHandler(onBack = onCancel)
    Box(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 480.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            when (state) {
                is LiveState.Searching -> Searching(state, myCountry)
                is LiveState.WaitingForCode -> WaitingForCode(state)
                is LiveState.Inviting -> Inviting(state)
                else -> Unit
            }
            Spacer(Modifier.height(8.dp))
            OuchButton(onClick = onCancel, style = OuchButtonStyle.SECONDARY, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Cancel") }
        }
    }
}

@Composable
private fun Pulse(mode: LiveMode) {
    val t = rememberInfiniteTransition(label = "pulse")
    val scale by t.animateFloat(1f, 1.6f, infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "scale")
    val fade by t.animateFloat(0.5f, 0f, infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "fade")
    Box(Modifier.size(180.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(110.dp).scale(scale).alpha(fade).clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
        )
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(110.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(iconFor(mode), contentDescription = null, modifier = Modifier.size(44.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
}

@Composable
private fun Searching(state: LiveState.Searching, myCountry: String) {
    val elapsed = rememberElapsedSeconds(state.startedAt)
    Pulse(state.mode)
    Text(
        if (state.worldwide) "Searching worldwide" else "Looking for someone in ${Countries.name(myCountry)}",
        style = MaterialTheme.typography.headlineSmall,
        textAlign = TextAlign.Center
    )
    Text(
        if (state.worldwide) "Nobody matching your choice was free nearby, so we widened the search."
        else "We'll search worldwide if nobody nearby is free in a few seconds.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
    )
    Text(
        "${state.mode.label} · " + state.wants.joinToString(", ") { "${it.label} (${it.meaning})" },
        style = MaterialTheme.typography.labelMedium,
        textAlign = TextAlign.Center
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
        Text("  ${formatDuration(elapsed)} · you're not being charged", style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun Inviting(state: LiveState.Inviting) {
    val elapsed = rememberElapsedSeconds(state.startedAt)
    Box(contentAlignment = Alignment.Center) {
        Pulse(state.mode)
    }
    Avatar(state.peer.nickname, 56.dp)
    Text(
        "${state.peer.nickname} ${Countries.flag(state.peer.country)}",
        style = MaterialTheme.typography.headlineSmall,
        textAlign = TextAlign.Center
    )
    Text(
        if (state.ringing) "Ringing… (${state.mode.label.removePrefix("Random ").lowercase()})" else "Calling…",
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
        Text("  ${formatDuration(elapsed)} · you're not being charged", style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun WaitingForCode(state: LiveState.WaitingForCode) {
    val context = LocalContext.current
    Pulse(state.mode)
    if (state.code.isEmpty()) {
        Text("Creating a room…", style = MaterialTheme.typography.headlineSmall)
        return
    }
    Text("Your room code", style = MaterialTheme.typography.titleMedium)
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.large) {
        Text(
            state.code,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 36.sp,
            letterSpacing = 6.sp,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
        )
    }
    Row {
        TextButton(onClick = {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("OuchLive room code", state.code))
            Toast.makeText(context, "Code copied", Toast.LENGTH_SHORT).show()
        }) {
            Icon(Icons.Default.ContentCopy, contentDescription = null, Modifier.size(18.dp))
            Text("  Copy")
        }
        TextButton(onClick = {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "Join me on OuchLive (${state.mode.label.removePrefix("Random ")}). Room code: ${state.code}")
            context.startActivity(Intent.createChooser(send, "Share room code"))
        }) {
            Icon(Icons.Default.Share, contentDescription = null, Modifier.size(18.dp))
            Text("  Share")
        }
    }
    Text(
        "Waiting for your partner to enter this code with ${state.mode.label.removePrefix("Random ").lowercase()} selected. You're not being charged.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
    )
}
