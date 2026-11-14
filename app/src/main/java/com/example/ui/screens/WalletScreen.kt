package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.live.LedgerEntry
import com.example.live.LiveMode
import com.example.live.Money
import com.example.live.ServerConfig
import com.example.ui.components.AdaptiveContainer
import com.example.ui.components.OuchButton
import com.example.ui.components.SelectChip
import com.example.ui.theme.Success
import com.example.ui.theme.VioletGradient
import com.example.domain.TopUpAmount
import com.example.live.TopUpOrder
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import com.example.ui.viewmodel.TopUpState
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletScreen(
    balancePaise: Long?,
    entries: List<LedgerEntry>,
    orders: List<TopUpOrder> = emptyList(),
    loading: Boolean,
    loadError: String?,
    config: ServerConfig?,
    topUp: TopUpState,
    hasAccount: Boolean,
    onRefresh: () -> Unit,
    onPay: (Long) -> Unit,
    onDismissTopUp: () -> Unit
) {
    val packs = config?.topupPacksPaise?.takeIf { it.isNotEmpty() } ?: DEFAULT_PACKS
    var selected by rememberSaveable { mutableStateOf<Long?>(null) }
    var custom by rememberSaveable { mutableStateOf("") }
    val minPaise = config?.topupMinPaise ?: 100
    val maxPaise = config?.topupMaxPaise ?: 5_000_000
    val customCheck = TopUpAmount.check(custom, minPaise, maxPaise)
    val amount: Long? = when (customCheck) {
        is TopUpAmount.Check.Ok -> customCheck.paise
        is TopUpAmount.Check.Invalid -> null
        TopUpAmount.Check.Empty -> selected
    }
    val amountValid = amount != null && config != null && amount in minPaise..maxPaise
    val busy = topUp is TopUpState.CreatingOrder || topUp is TopUpState.OpenCheckout || topUp is TopUpState.InCheckout || topUp is TopUpState.Verifying

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Wallet") },
                actions = { IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, contentDescription = "Refresh") } }
            )
        }
    ) { padding ->
        AdaptiveContainer(Modifier.padding(padding)) {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                item {
                    Box(
                        Modifier.fillMaxWidth()
                            .shadow(12.dp, RoundedCornerShape(24.dp), ambientColor = MaterialTheme.colorScheme.primary, spotColor = MaterialTheme.colorScheme.primary)
                            .background(VioletGradient, RoundedCornerShape(24.dp))
                    ) {
                        CompositionLocalProvider(LocalContentColor provides Color.White) {
                        Column(Modifier.padding(20.dp)) {
                            Text("Balance", style = MaterialTheme.typography.labelLarge)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    balancePaise?.let { Money.format(it) } ?: "—",
                                    style = MaterialTheme.typography.displaySmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (loading) {
                                    Spacer(Modifier.width(12.dp))
                                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                                }
                            }
                            config?.ratesPaisePerMinute?.let { r ->
                                Text(
                                    "Chat ${Money.perMinute(r[LiveMode.CHAT] ?: 0L)} · Audio ${Money.perMinute(r[LiveMode.AUDIO] ?: 0L)} · Video ${Money.perMinute(r[LiveMode.VIDEO] ?: 0L)}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        }
                    }
                }
                if (!hasAccount) {
                    item { Text("Set up live chat on the Live tab to get your wallet.", style = MaterialTheme.typography.bodyMedium) }
                    return@LazyColumn
                }
                loadError?.let { item { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) } }

                item {
                    Text("Add money", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.width(4.dp))
                    if (config?.paymentsEnabled != true) {
                        Text(
                            "Top-ups aren't available yet. Your balance can still be used for sessions.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (config?.paymentsEnabled == true) {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            packs.forEach { p ->
                                SelectChip(
                                    selected = selected == p && customCheck == TopUpAmount.Check.Empty,
                                    onClick = { selected = p; custom = "" },
                                    label = Money.format(p),
                                    showCheck = false,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                    item {
                        OutlinedTextField(
                            value = custom,
                            onValueChange = { v -> custom = TopUpAmount.clean(v); if (custom.isNotEmpty()) selected = null },
                            label = { Text("Or enter any amount") },
                            prefix = { Text("₹ ") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            supportingText = {
                                Text(
                                    (customCheck as? TopUpAmount.Check.Invalid)?.message
                                        ?: "Min ${Money.format(minPaise)} · Max ${Money.format(maxPaise)}"
                                )
                            },
                            isError = customCheck is TopUpAmount.Check.Invalid,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    item {
                        OuchButton(
                            onClick = { amount?.let(onPay) },
                            enabled = amountValid && !busy,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        ) {
                            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                            else Text(if (amount != null && amountValid) "Pay ${Money.format(amount)} with UPI" else "Choose an amount", fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            "Opens your UPI app (Google Pay, PhonePe, Paytm, BHIM…). Money is added only after the payment is confirmed.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }

                item {
                    HorizontalDivider()
                    Text("History", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
                }
                val history = walletHistory(entries, orders)
                if (history.isEmpty() && !loading) {
                    item { Text("No transactions yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                items(history, key = { it.key }) { h -> HistoryRow(h) }
            }
        }
    }

    TopUpDialog(topUp, onDismissTopUp)
}

private val DEFAULT_PACKS = listOf(100L, 200L, 500L, 1000L).map { it * 100 }

/** One line of wallet history: a ledger entry (credit or debit), or a top-up that didn't complete. */
data class HistoryItem(val key: String, val title: String, val amountPaise: Long, val at: Long, val status: String?)

/**
 * Credits and debits from the ledger, plus top-ups that failed or were never finished
 * (paid ones are already in the ledger as a credit), newest first.
 */
fun walletHistory(entries: List<LedgerEntry>, orders: List<TopUpOrder>): List<HistoryItem> {
    val ledger = entries.map { e ->
        HistoryItem(
            key = "l${e.id}",
            title = e.note.ifBlank {
                when (e.kind) {
                    "signup_credit" -> "Welcome credit"
                    "topup" -> "Top-up"
                    "call_refund" -> "Refund"
                    else -> "Session"
                }
            },
            amountPaise = e.amountPaise,
            at = e.createdAt,
            status = null
        )
    }
    val unfinished = orders.filter { it.status != "paid" }.map { o ->
        HistoryItem(
            key = "o${o.orderId}",
            title = "Top-up",
            amountPaise = o.amountPaise,
            at = o.updatedAt.takeIf { it > 0 } ?: o.createdAt,
            status = if (o.status == "failed") "Failed" else "Not completed"
        )
    }
    return (ledger + unfinished).sortedByDescending { it.at }
}

@Composable
private fun HistoryRow(h: HistoryItem) {
    val scheme = MaterialTheme.colorScheme
    ListItem(
        headlineContent = { Text(h.title) },
        supportingContent = {
            Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(h.at)) + (h.status?.let { " · $it" } ?: ""))
        },
        trailingContent = {
            Text(
                when {
                    h.status != null -> Money.format(kotlin.math.abs(h.amountPaise))
                    h.amountPaise > 0 -> "+" + Money.format(h.amountPaise)
                    else -> "−" + Money.format(kotlin.math.abs(h.amountPaise))
                },
                color = when {
                    h.status != null -> scheme.onSurfaceVariant
                    h.amountPaise > 0 -> Success
                    else -> scheme.onSurface
                },
                fontWeight = FontWeight.SemiBold
            )
        }
    )
}

@Composable
private fun TopUpDialog(state: TopUpState, onDismiss: () -> Unit) {
    val (title, body, progress) = when (state) {
        is TopUpState.Verifying -> Triple("Confirming payment", "Checking with the payment provider…", true)
        is TopUpState.Pending -> Triple(
            "Waiting for your bank",
            "Your payment of ${Money.format(state.order.amountPaise)} is being confirmed. It will be added automatically; you can close this.",
            true
        )
        is TopUpState.Credited -> Triple("Money added", "${Money.format(state.amountPaise)} was added to your wallet.", false)
        is TopUpState.Failed -> Triple("Payment didn't go through", state.message, false)
        else -> return
    }
    AlertDialog(
        onDismissRequest = { if (state !is TopUpState.Verifying) onDismiss() },
        title = { Text(title) },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (progress) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                }
                Text(body)
            }
        },
        confirmButton = {
            if (state !is TopUpState.Verifying) TextButton(onClick = onDismiss) { Text("OK") }
        }
    )
}
