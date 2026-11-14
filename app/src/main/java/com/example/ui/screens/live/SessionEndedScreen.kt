package com.example.ui.screens.live

import com.example.ui.components.OuchButton
import com.example.ui.components.OuchButtonStyle
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.live.Money
import com.example.live.endReasonText
import com.example.ui.components.Avatar
import com.example.ui.components.PeerLine
import com.example.ui.components.formatDuration
import com.example.ui.viewmodel.LiveState

@Composable
fun SessionEndedScreen(state: LiveState.Ended, onNext: () -> Unit, onDone: () -> Unit, onAddMoney: () -> Unit) {
    BackHandler(onBack = onDone)
    val outOfMoney = state.reason == "insufficient_balance"
    Box(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 480.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            state.peer?.let {
                Avatar(it.nickname, 88.dp)
                PeerLine(it)
            }
            Text(endReasonText(state.reason), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row { Text("Connected time", Modifier.weight(1f)); Text(formatDuration(state.durationMs / 1000)) }
                    state.balancePaise?.let { Row { Text("Wallet balance", Modifier.weight(1f)); Text(Money.format(it)) } }
                }
            }
            if (outOfMoney) {
                OuchButton(onClick = onAddMoney, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Add money") }
            } else if (state.wants != null) {
                OuchButton(onClick = onNext, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Find someone new") }
            }
            OuchButton(onClick = onDone, style = OuchButtonStyle.SECONDARY, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Done") }
        }
    }
}
