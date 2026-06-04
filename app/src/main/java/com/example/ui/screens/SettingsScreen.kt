package com.example.ui.screens

import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.example.ui.viewmodel.OuchLiveViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    navController: NavController,
    viewModel: OuchLiveViewModel
) {
    val context = LocalContext.current
    val isDarkMode by viewModel.isDarkMode.collectAsState()

    var activeDialog by remember { mutableStateOf<SettingsDialog?>(null) }
    var expandedFaqIndex by remember { mutableStateOf(-1) }

    val faqs = listOf(
        "Is my conversation completely confidential?" to "Yes! OuchLive ensures 100% complete end-to-end encryption. None of your recordings, topics discussed or payment logs are visible to external systems.",
        "What are the rates per minute?" to "The first 5 calls or the first 5 minutes of any call are 100% FREE! Beyond that limit, calls are charged at a super-affordable rate of ₹49 per hour. No hidden registration or call setup connection fees.",
        "How do I add coupons?" to "You can buy our Value Packs from the wallet page to trigger automatic extra bonus cashback up to 45%! No manual coupon entry required.",
        "What is the Refund Policy?" to "If you face call dropout or bad audio connectivity issues, contact support from the profile screen to instantly receive wallet balance compensation."
    )

    com.example.ui.components.AdaptiveContentContainer(
        backgroundColor = MaterialTheme.colorScheme.background
    ) {
        Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Spacer(modifier = Modifier.height(10.dp))

                // Light / Dark Theme selector row as a custom bonus
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.toggleDarkMode() }
                        .testTag("theme_selector_row"),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (isDarkMode) Icons.Default.DarkMode else Icons.Default.LightMode,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            Text(
                                text = "Dynamic Dark Theme",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Switch(
                            checked = isDarkMode,
                            onCheckedChange = { viewModel.toggleDarkMode() },
                            modifier = Modifier.testTag("dark_mode_switch")
                        )
                    }
                }

                // Standard screenshot settings items
                SettingsOptionRow(
                    icon = Icons.Default.Description,
                    title = "Terms & Conditions",
                    onClick = { activeDialog = SettingsDialog.TERMS }
                )

                SettingsOptionRow(
                    icon = Icons.Default.Shield,
                    title = "Privacy Policy",
                    onClick = { activeDialog = SettingsDialog.PRIVACY }
                )

                SettingsOptionRow(
                    icon = Icons.Default.Info,
                    title = "FAQs",
                    onClick = { activeDialog = SettingsDialog.FAQS }
                )

                SettingsOptionRow(
                    icon = Icons.Default.ExitToApp,
                    title = "Logout",
                    onClick = { activeDialog = SettingsDialog.LOGOUT }
                )

                SettingsOptionRow(
                    icon = Icons.Default.Delete,
                    title = "Delete Account",
                    iconColor = Color(0xFFFF5252),
                    tint = Color(0xFFFF5252),
                    onClick = { activeDialog = SettingsDialog.DELETE_ACCOUNT }
                )
            }

            // Footer info section matching screenshot
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.VerifiedUser,
                        contentDescription = null,
                        tint = Color(0xFF10B981),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "100% Safe and Private",
                        color = Color(0xFF10B981),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Version: 1.5.6 (20250175)",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.4f),
                    textAlign = TextAlign.Center
                )
            }
        }
    }

    // Modal dialogue handlers
    when (activeDialog) {
        SettingsDialog.TERMS -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                confirmButton = {
                    Button(onClick = { activeDialog = null }) { Text("Accept") }
                },
                title = { Text("Terms & Conditions", fontWeight = FontWeight.Bold) },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text(
                            """
                            Welcome to OuchLive! By utilizing this service, you consent to the following parameters:
                            
                            1. System Usage: You may call featured expert consultants by funding your designated wallet balance. All calls are billed on a flat rounded-hour rate basis (₹49/hour post free trial).
                            
                            2. Safe Harbor: Consultational advice provided is for mental wellness, lifestyle, and recreational support. OuchLive cannot offer legally binding medical or financial declarations.
                            
                            3. Integrity: You may not record, leak, abuse, or engage in malicious or harassing statements with any featured consultant. We reserve the immediate right to suspend account access upon breach.
                            """.trimIndent(),
                            fontSize = 14.sp
                        )
                    }
                },
                shape = RoundedCornerShape(24.dp)
            )
        }

        SettingsDialog.PRIVACY -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                confirmButton = {
                    Button(onClick = { activeDialog = null }) { Text("Great") }
                },
                title = { Text("Privacy Policy", fontWeight = FontWeight.Bold) },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text(
                            """
                            At OuchLive, protectivity of personal client records is our absolute core value.
                            
                            1. Information Collection: We store your input profile nickname and birthday solely to personalize your profile and greetings.
                            
                            2. No Voice Leaks: Live call streams with consultants are strictly temporary. No recordings or transcripts are permanently saved or sold to advertising networks.
                            
                            3. Secure Transactions: Wallet payments are audited securely. Your credit card, WhatsApp details or bank numbers are handled by encoded external gateways.
                            """.trimIndent(),
                            fontSize = 14.sp
                        )
                    }
                },
                shape = RoundedCornerShape(24.dp)
            )
        }

        SettingsDialog.FAQS -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                confirmButton = {
                    Button(onClick = { activeDialog = null }) { Text("Done") }
                },
                title = { Text("Frequently Asked Questions", fontWeight = FontWeight.Bold) },
                text = {
                    Column(
                        modifier = Modifier
                            .height(300.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        faqs.forEachIndexed { idx, pair ->
                            val isExpanded = expandedFaqIndex == idx
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { expandedFaqIndex = if (isExpanded) -1 else idx }
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(text = pair.first, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                        Icon(
                                            imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }

                                    if (isExpanded) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(text = pair.second, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                                    }
                                }
                            }
                        }
                    }
                },
                shape = RoundedCornerShape(24.dp)
            )
        }

        SettingsDialog.LOGOUT -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                confirmButton = {
                    Button(
                        onClick = {
                            activeDialog = null
                            Toast.makeText(context, "Logged out successfully!", Toast.LENGTH_SHORT).show()
                            navController.navigate("home") {
                                popUpTo(0) { inclusive = true }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Text("Log Out")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Cancel") }
                },
                title = { Text("Log Out?", fontWeight = FontWeight.Bold) },
                text = { Text("Are you sure you want to log out of your current session on OuchLive?") },
                shape = RoundedCornerShape(24.dp)
            )
        }

        SettingsDialog.DELETE_ACCOUNT -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                confirmButton = {
                    Button(
                        onClick = {
                            activeDialog = null
                            Toast.makeText(context, "Account requested for deletion! All records purged in 24h.", Toast.LENGTH_LONG).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5252))
                    ) {
                        Text("Delete Permanently", color = Color.White)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Cancel") }
                },
                title = { Text("Delete This Account?", fontWeight = FontWeight.Bold) },
                text = { Text("WARNING: Deleting your account will completely purge your wallet balance (₹) and erase all dial histories forever. This action is irreversible!") },
                shape = RoundedCornerShape(24.dp)
            )
        }
        null -> { /* Nothing */ }
    }
}
}

enum class SettingsDialog {
    TERMS, PRIVACY, FAQS, LOGOUT, DELETE_ACCOUNT
}

@Composable
fun SettingsOptionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    iconColor: Color = MaterialTheme.colorScheme.primary,
    tint: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .testTag("settings_option_$title"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = title,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = if (tint == Color(0xFFFF5252)) Color(0xFFFF5252) else MaterialTheme.colorScheme.onSurface
                )
            }

            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
            )
        }
    }
}
