package com.example.ui.screens

import com.example.ui.components.OuchButton
import com.example.ui.components.OuchButtonStyle
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.UserProfile
import com.example.ui.components.AdaptiveContainer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    profile: UserProfile,
    onSaveNickname: (String) -> String?,
    onDarkMode: (Boolean) -> Unit,
    onBlockScreenshots: (Boolean) -> Unit,
    onDeleteAll: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var nickname by rememberSaveable(profile.nickname) { mutableStateOf(profile.nickname) }
    var nicknameError by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        AdaptiveContainer(Modifier.padding(padding)) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = nickname,
                    onValueChange = { nickname = it.take(20) },
                    label = { Text("Nickname") },
                    singleLine = true,
                    isError = nicknameError != null,
                    supportingText = { nicknameError?.let { Text(it) } },
                    modifier = Modifier.fillMaxWidth()
                )
                OuchButton(onClick = { nicknameError = onSaveNickname(nickname) }, style = OuchButtonStyle.SECONDARY) { Text("Save nickname") }
                HorizontalDivider()
                SwitchRow("Dark mode", profile.darkMode, onDarkMode)
                if (com.example.BuildConfig.SCREENSHOT_BLOCKING) {
                    SwitchRow("Block screenshots and screen recording", profile.blockScreenshots, onBlockScreenshots)
                } else {
                    SwitchRow("Block screenshots and screen recording", checked = false, onChange = {}, enabled = false)
                    Text(
                        "Screenshots are allowed in this test build so you can report UI issues.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HorizontalDivider()
                Text("About", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Live chats and calls connect you with real people through the OuchLive server, which relays " +
                        "messages and call setup to your partner and does not record them. Your wallet and account " +
                        "are kept on the server; Recent Calls stay on this device.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text("Need support?", style = MaterialTheme.typography.titleMedium)
                Text(
                    "In India: Tele-MANAS 14416, KIRAN 1800-599-0019 (free, 24x7). Emergency: 112.",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (BuildConfig.PRIVACY_POLICY_URL.isNotBlank()) {
                    TextButton(onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.PRIVACY_POLICY_URL)))
                    }) { Text("Privacy policy") }
                }
                HorizontalDivider()
                OuchButton(
                    onClick = { confirmDelete = true },
                    style = OuchButtonStyle.DANGER,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Delete all my data") }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete all data?") },
            text = { Text("Your profile and Recent Calls will be erased from this device, and your live account and wallet balance will be deleted from the server. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDeleteAll()
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}
