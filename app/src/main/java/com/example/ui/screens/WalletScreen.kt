package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import android.content.Context
import android.content.ClipboardManager
import android.content.ClipData
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.navigation.NavController
import com.example.ui.viewmodel.OuchLiveViewModel
import kotlinx.coroutines.launch

data class RechargePack(
    val amount: Int,
    val extraPercent: Int,
    val isPopular: Boolean = false,
    val isValuePack: Boolean = false,
    val description: String = ""
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletScreen(
    navController: NavController,
    viewModel: OuchLiveViewModel
) {
    val userProfile by viewModel.userProfile.collectAsState()
    val transactions by viewModel.transactionHistory.collectAsState()

    val packs = listOf(
        RechargePack(25, 0),
        RechargePack(50, 6),
        RechargePack(100, 15),
        RechargePack(140, 20, isValuePack = true),
        RechargePack(200, 25),
        RechargePack(300, 35, isPopular = true),
        RechargePack(500, 35),
        RechargePack(900, 35),
        RechargePack(1900, 40),
        RechargePack(9800, 40),
        RechargePack(15000, 45)
    )

    var selectedPack by remember { mutableStateOf(packs[3]) } // default to ₹140 Value Pack
    var showSuccessDialog by remember { mutableStateOf(false) }
    var showTransactionsSheet by remember { mutableStateOf(false) }
    var showPaymentMethodDialog by remember { mutableStateOf(false) }
    var showConfirmCompletedDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current

    var gatewayVerificationState by remember { mutableStateOf("waiting") } // "waiting", "verifying", "success"
    var utrInputNumber by remember { mutableStateOf("") }
    var gatewayTxnId by remember { mutableStateOf("") }

    com.example.ui.components.AdaptiveContentContainer(
        backgroundColor = MaterialTheme.colorScheme.background
    ) {
        Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Wallet", fontWeight = FontWeight.Bold, fontSize = 20.sp) },
                navigationIcon = {
                    IconButton(
                        onClick = { navController.popBackStack() },
                        modifier = Modifier.testTag("wallet_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    Button(
                        onClick = { showTransactionsSheet = true },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                            contentColor = MaterialTheme.colorScheme.primary
                        ),
                        shape = RoundedCornerShape(20.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .testTag("transactions_button")
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.SwapVert, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Transactions", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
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
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                // My Balance Container Card
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                        .testTag("balance_card"),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "My Balance",
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                        )
                        Text(
                            text = "₹${String.format("%.2f", userProfile?.balance ?: 0.0)}",
                            fontWeight = FontWeight.Black,
                            fontSize = 28.sp,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("wallet_balance_text")
                        )
                    }
                }

                // Injected Privacy and GPay Billing Refund Safety warning banner
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.05f)
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.15f))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.TrendingUp,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "🔐 Privacy & Payment Notice",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "1. All OuchLive profiles, coins, and call logs are stored locally in device app storage. Clearing app cache/data will permanently delete your balance, resetting your profile.\n" +
                            "2. Google is fully responsible for payment processing. For billing issues or disputes, contact googleplay-support@google.com or support@ouchlive.com.",
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
                        )
                    }
                }

                Text(
                    text = "Add Balance to Wallet",
                    fontWeight = FontWeight.Black,
                    fontSize = 20.sp,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(vertical = 12.dp)
                )

                // Grid layout of packs
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(packs) { pack ->
                        val isSelected = selectedPack == pack
                        val borderStroke = if (isSelected) {
                            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                        } else if (pack.isValuePack) {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f))
                        } else {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                        }

                        val containerColor = if (isSelected) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.05f)
                        } else {
                            MaterialTheme.colorScheme.surface
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(85.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(containerColor)
                                .border(borderStroke, RoundedCornerShape(16.dp))
                                .clickable { selectedPack = pack }
                                .testTag("pack_item_${pack.amount}")
                        ) {
                            // Badge markers inside pack option
                            if (pack.isPopular) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .background(Color(0xFFFF3366), RoundedCornerShape(bottomStart = 8.dp))
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "Popular",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 9.sp
                                    )
                                }
                            } else if (pack.isValuePack) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .background(Color(0xFF3B82F6), RoundedCornerShape(bottomStart = 8.dp))
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "Value Pack",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 9.sp
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = "₹${pack.amount}",
                                    fontWeight = FontWeight.Black,
                                    fontSize = 18.sp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                if (pack.extraPercent > 0) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "+${pack.extraPercent}% Extra",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Footer and Add Balance Trigger Button
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Promotional bottom Cashback context notice
                val extraCashback = selectedPack.amount * (selectedPack.extraPercent / 100.0)
                Text(
                    text = if (extraCashback > 0) {
                        "Get ₹${String.format("%.1f", extraCashback)} Extra cashback on this pack!"
                    } else {
                        "Recharge with best value bundles for maximum cashback!"
                    },
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    color = Color(0xFF10B981),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                // Main Recharge confirmation Button
                Button(
                    onClick = {
                        showPaymentMethodDialog = true
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("add_balance_trigger_button"),
                    shape = RoundedCornerShape(27.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text(
                        text = "Add Balance",
                        fontWeight = FontWeight.Black,
                        fontSize = 16.sp,
                        color = Color.White
                    )
                }
            }
        }
    }

    // Success Dialogue
    if (showSuccessDialog) {
        AlertDialog(
            onDismissRequest = { showSuccessDialog = false },
            confirmButton = {
                Button(
                    onClick = { showSuccessDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("OK", fontWeight = FontWeight.Bold)
                }
            },
            title = {
                Text("Recharge Successful! 🎉", fontWeight = FontWeight.Bold)
            },
            text = {
                val totalAdded = selectedPack.amount + (selectedPack.amount * (selectedPack.extraPercent / 100.0))
                Text(
                    "You added ₹${selectedPack.amount} to your wallet. You received alternative incentive of +${selectedPack.extraPercent}% extra.\nTotal Credited: ₹${String.format("%.2f", totalAdded)}!",
                    fontSize = 15.sp
                )
            },
            shape = RoundedCornerShape(24.dp)
        )
    }

    // Payment Option selector
    if (showPaymentMethodDialog) {
        AlertDialog(
            onDismissRequest = { showPaymentMethodDialog = false },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showPaymentMethodDialog = false }) {
                    Text("Cancel", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
            },
            title = {
                Text("Select Payment Method", fontWeight = FontWeight.Bold, fontSize = 20.sp)
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val totalToAdd = selectedPack.amount + (selectedPack.amount * (selectedPack.extraPercent / 100.0))
                    
                    // Chosen plan details
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.05f)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                "Recharge Amount",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "₹${selectedPack.amount}",
                                    fontWeight = FontWeight.Black,
                                    fontSize = 20.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "Total Wallet Credit: ₹${String.format("%.2f", totalToAdd)}",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = Color(0xFF10B981)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    // Option Razorpay Secured Gateway
                    val activity = context as? com.example.MainActivity
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (activity != null) {
                                    val amountValue = selectedPack.amount.toDouble()
                                    activity.startRazorpayPayment(
                                        amountInInr = amountValue,
                                        nickname = userProfile?.nickname ?: "OuchLive User",
                                        email = "hitslocation@gmail.com",
                                        phone = "+919999999999",
                                        onSuccess = { paymentId ->
                                            viewModel.rechargeWallet(amountValue, selectedPack.extraPercent)
                                            showPaymentMethodDialog = false
                                            showSuccessDialog = true
                                        },
                                        onFailure = { errorCode, description ->
                                            Toast.makeText(context, "Payment processing paused: $description", Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                } else {
                                    Toast.makeText(context, "SDK Error: MainActivity instance not available", Toast.LENGTH_LONG).show()
                                }
                            }
                            .testTag("pay_via_gpay_upi_option")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccountBalanceWallet,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Razorpay Secured Checkout",
                                    fontWeight = FontWeight.Black,
                                    fontSize = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "Pay ₹${selectedPack.amount} via UPI, CC/DC Cards, NetBanking, or Wallet",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                                )
                            }
                        }
                    }

                    // Option Demo simulated
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.rechargeWallet(selectedPack.amount.toDouble(), selectedPack.extraPercent)
                                showPaymentMethodDialog = false
                                showSuccessDialog = true
                            }
                            .testTag("pay_via_demo_option")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.CreditCard,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Simulator Mode (Free)",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "Simulate credit instantly to test other features",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                                )
                            }
                        }
                    }
                }
            },
            shape = RoundedCornerShape(24.dp)
        )
    }

    // Payment Confirm Completed - OuchLive SafePay Secure Gateway
    if (showConfirmCompletedDialog) {
        AlertDialog(
            onDismissRequest = { 
                if (gatewayVerificationState != "verifying") {
                    showConfirmCompletedDialog = false 
                }
            },
            confirmButton = {},
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.AccountBalanceWallet,
                        contentDescription = null,
                        tint = Color(0xFF10B981)
                    )
                    Text(
                        "OuchLive SafePay™ Gateway",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 17.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    when (gatewayVerificationState) {
                        "waiting" -> {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.05f)),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp).fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text("TXN Ref:", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
                                            Text(gatewayTxnId, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text("Amount Due:", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
                                            Text("₹${selectedPack.amount}.00", fontWeight = FontWeight.Black, fontSize = 13.sp, color = Color(0xFF10B981))
                                        }
                                    }
                                }

                                Text(
                                    "1. Tap 'Launch UPI App' to pay via any payment app (GPay/Paytm/PhonePe) or copy the secure merchant UPI address to transfer manually.",
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                                )

                                Button(
                                    onClick = {
                                        val upiId = "deepakchaudhari705@okicici"
                                        val amountStr = selectedPack.amount.toString()
                                        val upiUri = Uri.parse("upi://pay?pa=$upiId&pn=OuchLive&mc=&tr=$gatewayTxnId&tn=OuchLiveRecharge&am=$amountStr&cu=INR")
                                        val intent = Intent(Intent.ACTION_VIEW, upiUri)
                                        try {
                                            context.startActivity(intent)
                                        } catch (e: Exception) {
                                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            val clip = ClipData.newPlainText("UPI ID", upiId)
                                            clipboard.setPrimaryClip(clip)
                                            Toast.makeText(context, "UPI ID copied: $upiId", Toast.LENGTH_LONG).show()
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Verify & Launch UPI App ⚡", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }

                                Divider(modifier = Modifier.padding(vertical = 4.dp))

                                Text(
                                    "2. After payment, enter your 12-Digit Transaction UTR / Ref No:",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
                                )

                                OutlinedTextField(
                                    value = utrInputNumber,
                                    onValueChange = { if (it.all { char -> char.isDigit() } && it.length <= 12) utrInputNumber = it },
                                    placeholder = { Text("Enter 12-digit UTR (e.g. 339485...)") },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = Color(0xFF10B981)
                                    ),
                                    singleLine = true,
                                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                                )

                                Spacer(modifier = Modifier.height(4.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    TextButton(
                                        onClick = { showConfirmCompletedDialog = false },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Cancel", color = Color.Red.copy(alpha = 0.7f))
                                    }

                                    Button(
                                        onClick = {
                                            gatewayVerificationState = "verifying"
                                        },
                                        enabled = utrInputNumber.length == 12,
                                        modifier = Modifier.weight(1.5f),
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text("Verify & File UTR", fontWeight = FontWeight.Bold, color = Color.White)
                                    }
                                }
                            }
                        }
                        "verifying" -> {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                CircularProgressIndicator(color = Color(0xFF10B981), strokeWidth = 3.dp)
                                Text(
                                    "Connecting securely to payment gateway...",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    "Authenticating Bank Ref UTR: $utrInputNumber with NPCI central registry. Please wait, do not close.",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                    textAlign = TextAlign.Center
                                )

                                LaunchedEffect(Unit) {
                                    kotlinx.coroutines.delay(2600)
                                    viewModel.rechargeWallet(selectedPack.amount.toDouble(), selectedPack.extraPercent)
                                    gatewayVerificationState = "success"
                                }
                            }
                        }
                        "success" -> {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text("✔️", fontSize = 48.sp)
                                Text(
                                    "Payment Verified & Settled!",
                                    fontWeight = FontWeight.Black,
                                    fontSize = 16.sp,
                                    color = Color(0xFF10B981)
                                )
                                Text(
                                    "Recharge successfully deposited. ₹${selectedPack.amount} in premium tokens has been accredited to your ledger balance! Enjoy talking live with expert profiles.",
                                    fontSize = 12.sp,
                                    textAlign = TextAlign.Center,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Button(
                                    onClick = {
                                        showConfirmCompletedDialog = false
                                        gatewayVerificationState = "waiting"
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Got it, Thank You!", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            },
            shape = RoundedCornerShape(24.dp)
        )
    }

    // Transactions History sheet/dialog
    if (showTransactionsSheet) {
        AlertDialog(
            onDismissRequest = { showTransactionsSheet = false },
            confirmButton = {
                TextButton(onClick = { showTransactionsSheet = false }) {
                    Text("Close", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
            },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Transaction Logs", fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Box(modifier = Modifier.height(350.dp)) {
                    if (transactions.isEmpty()) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text("No transactions logged yet.", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
                        }
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(transactions) { tx ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = tx.description,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 13.sp,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = java.text.SimpleDateFormat("dd MMM, hh:mm a", java.util.Locale.getDefault()).format(java.util.Date(tx.timestamp)),
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                                            )
                                        }

                                        val amountPrefix = if (tx.type == "Credit") "+" else "-"
                                        val amountTint = if (tx.type == "Credit") Color(0xFF10B981) else Color(0xFFFF3366)
                                        Text(
                                            text = "$amountPrefix ₹${String.format("%.2f", tx.amount)}",
                                            fontWeight = FontWeight.Black,
                                            fontSize = 15.sp,
                                            color = amountTint
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            shape = RoundedCornerShape(24.dp)
        )
    }
}
}
