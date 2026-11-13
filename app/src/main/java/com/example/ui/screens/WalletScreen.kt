package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import com.example.ui.viewmodel.TopUpState
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WalletScreen(
    balancePaise: Long?,
    entries: List<LedgerEntry>,
    loading: Boolean,
    loadError: String?,
    config: ServerConfig?,
    topUp: TopUpState,
    hasAccount: Boolean,
    onRefresh: () -> Unit,
    onPay: (Long) -> Unit,
    onDismissTopUp: () -> Unit
) {
    val packs = config?.topupPacksPaise.orEmpty()
    var selected by rememberSaveable { mutableStateOf<Long?>(null) }
    var custom by rememberSaveable { mutableStateOf("") }
    val customPaise = custom.toLongOrNull()?.times(100)
    val amount = customPaise ?: selected
    val amountValid = amount != null && config != null && amount in config.topupMinPaise..config.topupMaxPaise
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
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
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
                                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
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
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            packs.forEach { p ->
                                FilterChip(
                                    selected = selected == p && customPaise == null,
                                    onClick = { selected = p; custom = "" },
                                    label = { Text(Money.format(p)) }
                                )
                            }
                        }
                    }
                    item {
                        OutlinedTextField(
                            value = custom,
                            onValueChange = { v -> custom = v.filter { it.isDigit() }.take(6) },
                            label = { Text("Or enter an amount (₹)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            supportingText = { Text("Between ${Money.format(config.topupMinPaise)} and ${Money.format(config.topupMaxPaise)}") },
                            isError = customPaise != null && !amountValid,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    item {
                        Button(
                            onClick = { amount?.let(onPay) },
                            enabled = amountValid && !busy,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        ) {
                            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            else Text(if (amount != null && amountValid) "Pay ${Money.format(amount)} with UPI" else "Pay with UPI")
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
                if (entries.isEmpty() && !loading) {
                    item { Text("No transactions yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                items(entries, key = { it.id }) { e -> LedgerRow(e) }
            }
        }
    }

    TopUpDialog(topUp, onDismissTopUp)
}

@Composable
private fun LedgerRow(e: LedgerEntry) {
    val credit = e.amountPaise > 0
    ListItem(
        headlineContent = {
            Text(
                e.note.ifBlank {
                    when (e.kind) {
                        "signup_credit" -> "Welcome credit"
                        "topup" -> "Top-up"
                        "call_refund" -> "Refund"
                        else -> "Session"
                    }
                }
            )
        },
        supportingContent = { Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(e.createdAt))) },
        trailingContent = {
            Text(
                (if (credit) "+" else "−") + Money.format(kotlin.math.abs(e.amountPaise)),
                color = if (credit) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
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
        is TopUpState.Failed -> Triple("Payment not completed", state.message, false)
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
