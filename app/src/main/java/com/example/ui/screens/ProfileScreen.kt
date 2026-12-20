package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Cake
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.data.LiveAccount
import com.example.data.UserProfile
import com.example.domain.AgeGate
import com.example.live.Countries
import com.example.live.Identity
import com.example.live.Money
import com.example.ui.components.AdaptiveContainer
import com.example.ui.components.Avatar
import com.example.ui.components.SelectChip
import com.example.ui.components.tactile
import com.example.ui.screens.live.CountryPicker
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    profile: UserProfile,
    account: LiveAccount?,
    balancePaise: Long?,
    onUpdateLive: (identity: Identity?, country: String?, done: (String?) -> Unit) -> Unit,
    onOpenWallet: () -> Unit,
    onOpenSettings: () -> Unit,
    onDarkMode: (Boolean) -> Unit = {}
) {
    var saving by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var pickCountry by rememberSaveable { mutableStateOf(false) }
    val age = AgeGate.parse(profile.birthDate)?.let { dob ->
        val now = Calendar.getInstance()
        AgeGate.age(dob, now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH))
    }

    fun save(identity: Identity? = null, country: String? = null) {
        saving = true
        error = null
        onUpdateLive(identity, country) { err ->
            saving = false
            error = err
        }
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Profile") }) }) { padding ->
        AdaptiveContainer(Modifier.padding(padding)) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(profile.nickname, 72.dp)
                    Column(Modifier.padding(start = 16.dp)) {
                        Text(profile.nickname, style = MaterialTheme.typography.headlineSmall)
                        account?.let {
                            Text(
                                "${Countries.flag(it.country)} ${Countries.name(it.country)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Card(Modifier.fillMaxWidth()) {
                    ListItem(
                        leadingContent = { Icon(Icons.Default.Cake, contentDescription = null) },
                        headlineContent = { Text("Date of birth") },
                        supportingContent = { Text(profile.birthDate + (age?.let { " · $it years" } ?: "")) }
                    )
                }

                if (account != null) {
                    Text("Live matching", style = MaterialTheme.typography.titleMedium)
                    Text("I identify as", style = MaterialTheme.typography.labelLarge)
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Identity.entries.forEach { id ->
                            SelectChip(
                                selected = account.identity == id.wire,
                                onClick = { if (account.identity != id.wire && !saving) save(identity = id) },
                                label = id.label,
                                sublabel = id.meaning,
                                enabled = !saving,
                                modifier = Modifier.weight(1f).fillMaxHeight()
                            )
                        }
                    }
                    Card(Modifier.fillMaxWidth()) {
                        ListItem(
                            leadingContent = { Icon(Icons.Default.Public, contentDescription = null) },
                            headlineContent = { Text("Country") },
                            supportingContent = { Text("${Countries.flag(account.country)} ${Countries.name(account.country)}") },
                            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                            modifier = Modifier.tactile(onClick = { pickCountry = true }, enabled = !saving)
                        )
                    }
                    // A fixed-height status line: the spinner or error appearing never pushes the cards below.
                    Box(Modifier.fillMaxWidth().heightIn(min = 20.dp), contentAlignment = Alignment.CenterStart) {
                        if (saving) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    }
                }

                Text("Appearance", style = MaterialTheme.typography.titleMedium)
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectChip(
                        selected = !profile.darkMode,
                        onClick = { if (profile.darkMode) onDarkMode(false) },
                        label = "Light",
                        sublabel = "Off-white and violet",
                        leading = { Icon(Icons.Default.LightMode, contentDescription = null) },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                    SelectChip(
                        selected = profile.darkMode,
                        onClick = { if (!profile.darkMode) onDarkMode(true) },
                        label = "Dark",
                        sublabel = "Obsidian and violet",
                        leading = { Icon(Icons.Default.DarkMode, contentDescription = null) },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }

                HorizontalDivider()
                Card(Modifier.fillMaxWidth()) {
                    ListItem(
                        leadingContent = { Icon(Icons.Default.AccountBalanceWallet, contentDescription = null) },
                        headlineContent = { Text("Wallet") },
                        supportingContent = { Text(balancePaise?.let { Money.format(it) } ?: "Set up live chat to get your wallet") },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                        modifier = Modifier.tactile(onClick = onOpenWallet)
                    )
                    HorizontalDivider()
                    ListItem(
                        leadingContent = { Icon(Icons.Default.Settings, contentDescription = null) },
                        headlineContent = { Text("Settings") },
                        supportingContent = { Text("Nickname, dark mode, privacy, delete data") },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                        modifier = Modifier.tactile(onClick = onOpenSettings)
                    )
                }
            }
        }
    }

    if (pickCountry) {
        CountryPicker(onPick = { pickCountry = false; save(country = it) }, onDismiss = { pickCountry = false })
    }
}
