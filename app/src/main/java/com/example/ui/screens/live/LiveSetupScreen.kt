package com.example.ui.screens.live

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.live.Countries
import com.example.live.Identity
import com.example.live.Money
import com.example.ui.components.AdaptiveContainer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveSetupScreen(
    suggestedCountry: String,
    signupCreditPaise: Long?,
    busy: Boolean,
    onCreate: (Identity, String) -> Unit
) {
    var identity by rememberSaveable { mutableStateOf<Identity?>(null) }
    var country by rememberSaveable { mutableStateOf(suggestedCountry) }
    var pickCountry by rememberSaveable { mutableStateOf(false) }

    Scaffold(topBar = { TopAppBar(title = { Text("Go live") }) }) { padding ->
        AdaptiveContainer(Modifier.padding(padding)) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    "Talk 1-on-1 with real people aged 18+, by text, voice or video. You choose who you'd like to meet.",
                    style = MaterialTheme.typography.bodyLarge
                )
                signupCreditPaise?.takeIf { it > 0 }?.let {
                    Text(
                        "You get ${Money.format(it)} in your wallet to start. Sessions are charged per minute, only while you're both connected.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Text("I identify as", style = MaterialTheme.typography.titleMedium)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Identity.entries.forEach { option ->
                        OutlinedCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(selected = identity == option, onClick = { identity = option }, role = Role.RadioButton)
                        ) {
                            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = identity == option, onClick = null)
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(option.label, style = MaterialTheme.typography.titleSmall)
                                    Text(option.meaning, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }

                Text("Country", style = MaterialTheme.typography.titleMedium)
                OutlinedCard(Modifier.fillMaxWidth().clickable { pickCountry = true }) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${Countries.flag(country)}  ${Countries.name(country)}", modifier = Modifier.weight(1f))
                        Icon(Icons.Default.ArrowDropDown, contentDescription = "Change country")
                    }
                }
                Text(
                    "We match you with people in your country first, then worldwide if nobody is free.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    "Your nickname and date of birth from sign-up are used. Messages and calls go through the OuchLive " +
                        "server only to reach your partner; they aren't recorded. Be kind: you can report and block anyone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Button(
                    onClick = { identity?.let { onCreate(it, country) } },
                    enabled = identity != null && !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("Continue")
                }
            }
        }
    }

    if (pickCountry) {
        CountryPicker(onPick = { country = it; pickCountry = false }, onDismiss = { pickCountry = false })
    }
}

@Composable
fun CountryPicker(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val matches = Countries.all.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) || it.code.equals(query.trim(), ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose your country") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(matches, key = { it.code }) { c ->
                        ListItem(
                            headlineContent = { Text(c.name) },
                            leadingContent = { Text(c.flag) },
                            modifier = Modifier.clickable { onPick(c.code) }
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
