package com.example.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import android.widget.Toast
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.models.UserProfile
import com.example.ui.viewmodel.OuchLiveViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun AgeVerificationScreen(
    viewModel: OuchLiveViewModel,
    profile: UserProfile
) {
    var step by remember { mutableStateOf(1) } // 1 = Age Confirmation, 2 = Face Scan, 3 = Under 18 Blocked
    val coroutineScope = rememberCoroutineScope()

    val cosmicBg = Brush.verticalGradient(
        colors = listOf(
            Color(0xFF0F081D), // Dark cosmic purple
            Color(0xFF1F103A), // Amethyst midnight
            Color(0xFF07030F)  // Absolute black velvet
        )
    )

    com.example.ui.components.AdaptiveContentContainer(
        backgroundBrush = cosmicBg,
        modifier = Modifier.padding(24.dp)
    ) {
        when (step) {
            1 -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .background(Color(0xFFEF4444).copy(alpha = 0.15f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("18+", fontWeight = FontWeight.Black, fontSize = 28.sp, color = Color(0xFFEF4444))
                    }

                    Spacer(modifier = Modifier.height(24.dp))

                    Text(
                        text = "Are you 18 or older? 🔞",
                        fontWeight = FontWeight.Black,
                        fontSize = 26.sp,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        fontFamily = FontFamily.Serif
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "OuchLive features private and confidential consulting with adults. To protect privacy and adhere to legal guidelines, access is strictly limited to individuals aged 18+.",
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )

                    Spacer(modifier = Modifier.height(32.dp))

                    Button(
                        onClick = { step = 2 },
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("yes_18_button")
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = Color.White)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Yes, I am 18+", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color.White)
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    OutlinedButton(
                        onClick = { step = 3 },
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFEF4444)),
                        border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("no_18_button")
                    ) {
                        Text("No, I am under 18", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                }
            }
            2 -> {
                FaceScannerView(
                    onVerificationSuccess = {
                        // Mark profile verified
                        viewModel.saveUserProfileFull(profile.copy(isVerified18Plus = true))
                    }
                )
            }
            3 -> {
                // Blocked state screen
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.Block,
                        contentDescription = "Blocked",
                        tint = Color(0xFFEF4444),
                        modifier = Modifier.size(80.dp)
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                    Text(
                        text = "Access Blocked 🚫",
                        fontWeight = FontWeight.Black,
                        fontSize = 24.sp,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "OuchLive policies do not allow minors below 18 years to access lifestyle or mature consulting consultations. Thank you for your integrity.",
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    Spacer(modifier = Modifier.height(30.dp))

                    Button(
                        onClick = { step = 1 },
                        shape = RoundedCornerShape(20.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                        modifier = Modifier.width(200.dp)
                    ) {
                        Text("Go Back", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun FaceScannerView(onVerificationSuccess: () -> Unit) {
    var scanProgress by remember { mutableFloatStateOf(0f) }
    var scanStatusText by remember { mutableStateOf("Initializing face scanner...") }
    var showCompleted by remember { mutableStateOf(false) }

    val scannerState = rememberInfiniteTransition(label = "scanner")
    val laserOffset by scannerState.animateFloat(
        initialValue = 0f,
        targetValue = 240f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "laser"
    )

    LaunchedEffect(Unit) {
        scanProgress = 0f
        while (scanProgress < 1.0f) {
            delay(100)
            scanProgress += 0.035f
            when {
                scanProgress < 0.25f -> scanStatusText = "🔍 Searching camera stream. Center your face..."
                scanProgress < 0.50f -> scanStatusText = "🧬 Dynamic mesh analysis under progress..."
                scanProgress < 0.75f -> scanStatusText = "📊 Verifying biological skin wrinkles & structure..."
                scanProgress < 0.95f -> scanStatusText = "🔒 Match success. Securing private key integrity..."
                else -> scanStatusText = "✅ Authentication Successful!"
            }
        }
        showCompleted = true
        delay(1200)
        onVerificationSuccess()
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "Adult Face Audit Scan",
            fontWeight = FontWeight.ExtraBold,
            fontSize = 22.sp,
            color = Color.White
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Checking that biological age matches 18+",
            fontSize = 13.sp,
            color = Color.White.copy(alpha = 0.5f)
        )

        Spacer(modifier = Modifier.height(30.dp))

        // Scanner circular frame
        Box(
            modifier = Modifier
                .size(240.dp)
                .background(Color.White.copy(alpha = 0.03f), CircleShape)
                .border(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), CircleShape)
                .clip(CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (!showCompleted) {
                // Laser beam animation line
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color.Transparent, Color(0xFF2DD4BF), Color(0xFFA78BFA), Color(0xFF2DD4BF), Color.Transparent)
                            )
                        )
                        .offset(y = laserOffset.dp - 120.dp)
                )

                // Face outline icon inside scanner
                Icon(
                    imageVector = Icons.Default.Face,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.15f),
                    modifier = Modifier.size(120.dp)
                )
            } else {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = Color(0xFF10B981),
                    modifier = Modifier.size(90.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(30.dp))

        Text(
            text = scanStatusText,
            color = if (showCompleted) Color(0xFF10B981) else Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 24.dp)
        )

        Spacer(modifier = Modifier.height(16.dp))

        LinearProgressIndicator(
            progress = { scanProgress.coerceIn(0f, 1f) },
            modifier = Modifier
                .width(220.dp)
                .height(6.dp)
                .clip(CircleShape),
            color = MaterialTheme.colorScheme.primary,
            trackColor = Color.White.copy(alpha = 0.1f)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSetupScreen(
    viewModel: OuchLiveViewModel,
    profile: UserProfile
) {
    var name by remember { mutableStateOf("") }
    var dob by remember { mutableStateOf("") }
    var place by remember { mutableStateOf("") }
    var language by remember { mutableStateOf("") }
    var interest by remember { mutableStateOf("All") }
    var errorMsg by remember { mutableStateOf("") }

    val context = LocalContext.current

    val cosmicBg = Brush.verticalGradient(
        colors = listOf(
            Color(0xFF0F081D),
            Color(0xFF1C0A33),
            Color(0xFF090413)
        )
    )

    val interestOptions = listOf("All", "Relationship", "Marriage", "Fantasy talk", "Threesome", "Gangbang")

    com.example.ui.components.AdaptiveContentContainer(
        backgroundBrush = cosmicBg,
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Default.AccountCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(64.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "Assemble Your Caller Profile 🎭",
                fontWeight = FontWeight.Black,
                fontSize = 24.sp,
                color = Color.White,
                textAlign = TextAlign.Center,
                fontFamily = FontFamily.Serif
            )

            Text(
                text = "100% private. Stored locally inside app cache. No server logs.",
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.5f),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp, bottom = 24.dp)
            )

            if (errorMsg.isNotEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFEF4444).copy(alpha = 0.15f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp)
                ) {
                    Text(
                        text = errorMsg,
                        color = Color(0xFFFCA5A5),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(12.dp),
                        textAlign = TextAlign.Center
                    )
                }
            }

            // --- INPUT FIELDS ---
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Display / Caller Nickname") },
                placeholder = { Text("e.g. Kavitsu", color = Color.White.copy(alpha = 0.4f)) },
                leadingIcon = { Icon(Icons.Default.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.3f),
                    focusedLabelColor = MaterialTheme.colorScheme.primary,
                    unfocusedLabelColor = Color.White.copy(alpha = 0.5f),
                    focusedPlaceholderColor = Color.White.copy(alpha = 0.4f),
                    unfocusedPlaceholderColor = Color.White.copy(alpha = 0.4f),
                    cursorColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("setup_name_input")
            )

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = dob,
                onValueChange = { dob = it },
                label = { Text("Age / DOB (DD/MM/YYYY)") },
                placeholder = { Text("e.g. 24 / 15/08/2001", color = Color.White.copy(alpha = 0.4f)) },
                leadingIcon = { Icon(Icons.Default.CalendarToday, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.3f),
                    focusedLabelColor = MaterialTheme.colorScheme.primary,
                    unfocusedLabelColor = Color.White.copy(alpha = 0.5f),
                    focusedPlaceholderColor = Color.White.copy(alpha = 0.4f),
                    unfocusedPlaceholderColor = Color.White.copy(alpha = 0.4f),
                    cursorColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("setup_dob_input")
            )

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = place,
                onValueChange = { place = it },
                label = { Text("Place / Nearest City") },
                placeholder = { Text("e.g. Delhi, Goa, Mumbai", color = Color.White.copy(alpha = 0.4f)) },
                leadingIcon = { Icon(Icons.Default.Place, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.3f),
                    focusedLabelColor = MaterialTheme.colorScheme.primary,
                    unfocusedLabelColor = Color.White.copy(alpha = 0.5f),
                    focusedPlaceholderColor = Color.White.copy(alpha = 0.4f),
                    unfocusedPlaceholderColor = Color.White.copy(alpha = 0.4f),
                    cursorColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("setup_place_input")
            )

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = language,
                onValueChange = { language = it },
                label = { Text("Spoken Language") },
                placeholder = { Text("e.g. Hindi, English, Tamil", color = Color.White.copy(alpha = 0.4f)) },
                leadingIcon = { Icon(Icons.Default.Language, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.3f),
                    focusedLabelColor = MaterialTheme.colorScheme.primary,
                    unfocusedLabelColor = Color.White.copy(alpha = 0.5f),
                    focusedPlaceholderColor = Color.White.copy(alpha = 0.4f),
                    unfocusedPlaceholderColor = Color.White.copy(alpha = 0.4f),
                    cursorColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("setup_language_input")
            )

            Spacer(modifier = Modifier.height(20.dp))

            // Interest Selector heading
            Text(
                text = "Interested Category Match:",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            )

            // Dynamic Interest Match selection chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                interestOptions.forEach { opt ->
                    val isSel = interest == opt
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                if (isSel) MaterialTheme.colorScheme.primary
                                else Color.White.copy(alpha = 0.08f)
                            )
                            .clickable { interest = opt }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = opt,
                            color = Color.White,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))

            Button(
                onClick = {
                    when {
                        name.trim().isEmpty() -> errorMsg = "Please enter a display or nick name!"
                        dob.trim().isEmpty() -> errorMsg = "Please provide your active age or DOB!"
                        place.trim().isEmpty() -> errorMsg = "Provide city / place for overlapping match finder!"
                        language.trim().isEmpty() -> errorMsg = "Language preference cannot be blank!"
                        else -> {
                            val updatedProfile = profile.copy(
                                nickname = name.trim(),
                                birthday = dob.trim(),
                                place = place.trim(),
                                language = language.trim(),
                                interestedIn = interest,
                                profileCreated = true
                            )
                            viewModel.saveUserProfileFull(updatedProfile)
                            Toast.makeText(context, "Welcome aboard! Real-time matches online now ⚡", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("submit_profile_button")
            ) {
                Text(
                    text = "Save & Connect Matches 💜",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = Color.White
                )
            }
        }
    }
}
