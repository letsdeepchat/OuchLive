package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.example.ui.components.tactile
import androidx.compose.ui.unit.dp
import com.example.data.CallRecord
import com.example.live.Countries
import com.example.live.Identity
import com.example.live.LiveMode
import com.example.live.Money
import com.example.live.endReasonText
import com.example.ui.components.AdaptiveContainer
import com.example.ui.components.IdentityBadge
import com.example.ui.components.formatDuration
import com.example.ui.screens.live.iconFor
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentsScreen(calls: List<CallRecord>, onClear: () -> Unit, onOpen: (CallRecord) -> Unit = {}) {
    // Hoisted and saveable: coming back from a person's screen restores the scroll position.
    val listState = rememberLazyListState()
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Recent calls") },
                actions = {
                    if (calls.isNotEmpty()) {
                        IconButton(onClick = { confirmClear = true }) { Icon(Icons.Default.DeleteSweep, contentDescription = "Clear history") }
                    }
                }
            )
        }
    ) { padding ->
        AdaptiveContainer(Modifier.padding(padding)) {
            if (calls.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("No calls yet", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Your live chats and calls will show up here. This history is kept only on this phone.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(state = listState, contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(calls, key = { it.id }) { c ->
                        CallRow(c, onClick = { onOpen(c) })
                        HorizontalDivider(Modifier.padding(start = 72.dp))
                    }
                }
            }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear recent calls?") },
            text = { Text("This removes the list from this phone. Your wallet history isn't affected.") },
            confirmButton = { TextButton(onClick = { confirmClear = false; onClear() }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun CallRow(c: CallRecord, onClick: () -> Unit) {
    val mode = LiveMode.fromWire(c.mode) ?: LiveMode.CHAT
    val connected = c.connectedMs > 0
    ListItem(
        modifier = Modifier.tactile(onClick = onClick, shape = RectangleShape).semantics(mergeDescendants = true) {},
        leadingContent = {
            Icon(
                iconFor(mode),
                contentDescription = mode.label,
                tint = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            )
        },
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${c.peerNickname} ${Countries.flag(c.peerCountry)}",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(6.dp))
                IdentityBadge(Identity.fromWire(c.peerIdentity))
            }
        },
        supportingContent = {
            Column {
                Text(
                    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(c.startedAt)) +
                        if (c.kind == "code") " · room code" else "",
                    style = MaterialTheme.typography.bodySmall
                )
                if (!connected) Text(endReasonText(c.endReason), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        },
        trailingContent = {
            Column(horizontalAlignment = Alignment.End) {
                Text(if (connected) formatDuration(c.connectedMs / 1000) else "Missed", style = MaterialTheme.typography.labelLarge)
                if (c.costPaise > 0) Text(Money.format(c.costPaise), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}
