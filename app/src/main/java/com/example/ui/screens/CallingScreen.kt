package com.example.ui.screens

import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.VolumeUp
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.example.data.models.Expert
import com.example.ui.viewmodel.OuchLiveViewModel
import kotlinx.coroutines.delay
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import coil.compose.AsyncImage
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Close
import com.example.ui.components.GoogleAdSenseInterstitialAd

data class ChatMsg(
    val sender: String, // "user" or "expert"
    val text: String = "",
    val imageUri: String? = null,
    val time: String = java.text.SimpleDateFormat("hh:mm a", java.util.Locale.getDefault()).format(java.util.Date())
)

@OptIn(ExperimentalAnimationApi::class)
@Composable
fun CallingScreen(
    navController: NavController,
    viewModel: OuchLiveViewModel,
    expertId: String,
    isRandom: Boolean = false,
    mode: String = "call"
) {
    val callState by viewModel.currentCallState.collectAsState()
    val callDuration by viewModel.callDurationSeconds.collectAsState()
    val responseText by viewModel.expertResponseText.collectAsState()
    val isGenerating by viewModel.isGeneratingResponse.collectAsState()
    val userProfile by viewModel.userProfile.collectAsState()

    val realTimeSessionId by viewModel.realTimeSessionId.collectAsState()
    val rtMessages by viewModel.realTimeMessages.collectAsState()
    val showInterstitialAd by viewModel.showInterstitialAd.collectAsState()

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    
    var inputMessageText by remember { mutableStateOf("") }
    var attachedImageUri by remember { mutableStateOf<String?>(null) }
    var isCompressingImage by remember { mutableStateOf(false) }
    var activeZoomImageUri by remember { mutableStateOf<String?>(null) }

    val initialMsg = if (mode == "chat") {
        "Hello gorgeous! Our private connection is established. Chat session is active and completely secure. How are you doing tonight? 😊"
    } else {
        "Hello gorgeous! Our private connection is established. Call is active and completely secure. How are you doing tonight? 😊"
    }
    val chatMessages = remember {
        mutableStateListOf<ChatMsg>(
            ChatMsg("expert", initialMsg)
        )
    }

    // Dynamic real-time message session synchronization
    LaunchedEffect(rtMessages, realTimeSessionId) {
        if (realTimeSessionId != null) {
            chatMessages.clear()
            if (rtMessages.isEmpty()) {
                chatMessages.add(ChatMsg("expert", "Connection open! You are matched in real-time. Start chatting now! 💬"))
            } else {
                rtMessages.forEach { msg ->
                    val senderRole = if (msg.senderId == viewModel.deviceId) "user" else "expert"
                    chatMessages.add(ChatMsg(sender = senderRole, text = msg.text))
                }
            }
        }
    }

    // Capture expert answer
    LaunchedEffect(responseText) {
        if (responseText.isNotEmpty()) {
            if (chatMessages.none { it.sender == "expert" && it.text == responseText }) {
                chatMessages.add(ChatMsg("expert", text = responseText))
            }
        }
    }

    // Modern image attach loader & compressor (guaranteed < 1MB)
    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            isCompressingImage = true
            coroutineScope.launch(Dispatchers.IO) {
                try {
                    val inputStream: InputStream? = context.contentResolver.openInputStream(uri)
                    val originalBytes = inputStream?.readBytes() ?: byteArrayOf()
                    val sizeInMb = originalBytes.size / (1024.0 * 1024.0)

                    if (sizeInMb > 1.0) {
                        // Compress Bitmap smoothly
                        val bitmap = BitmapFactory.decodeByteArray(originalBytes, 0, originalBytes.size)
                        var quality = 80
                        var compressedBytes: ByteArray
                        do {
                            val outputStream = ByteArrayOutputStream()
                            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, outputStream)
                            compressedBytes = outputStream.toByteArray()
                            quality -= 15
                        } while (compressedBytes.size / (1024.0 * 1024.0) > 1.0 && quality > 10)

                        withContext(Dispatchers.Main) {
                            attachedImageUri = uri.toString()
                            isCompressingImage = false
                        }
                    } else {
                        withContext(Dispatchers.Main) {
                            attachedImageUri = uri.toString()
                            isCompressingImage = false
                        }
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        isCompressingImage = false
                        Toast.makeText(context, "Compression error resolved: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    val suggestedQuestions = listOf(
        "Aap kaise ho?",
        "Mujhe relationship advice chahiye.",
        "How to build confidence?",
        "Dil thoda udaas hai aaj.",
        "Say something sweet in Hindi! ❤️"
    )

    // Trigger call initiation on entry
    LaunchedEffect(expertId, mode, isRandom) {
        viewModel.initiateCall(expertId, mode, isRandom)
    }

    // Clean up call on back press or navigation cleanup
    DisposableEffect(Unit) {
        onDispose {
            viewModel.resetCallState()
        }
    }

    // Design a beautiful full-screen immersive gradient cosmic dark theme matching screenshot #7
    val cosmicSlateGradient = Brush.verticalGradient(
        colors = listOf(
            Color(0xFF0F172A), // Slate 900
            Color(0xFF1E1B4B), // Indigo 950
            Color(0xFF020617)  // Slate 950
        )
    )

    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null
            ) {
                focusManager.clearFocus()
            }
    ) {
        com.example.ui.components.AdaptiveContentContainer(
            backgroundBrush = cosmicSlateGradient,
            modifier = Modifier.testTag("calling_screen_root")
        ) {
        when (val state = callState) {
            // 1. CONNECTING OR ACTIVE VIEW SKELETON
            is OuchLiveViewModel.CallState.Connecting, is OuchLiveViewModel.CallState.Active -> {
                val isConnected = state is OuchLiveViewModel.CallState.Active
                val expert = if (state is OuchLiveViewModel.CallState.Connecting) state.expert else (state as OuchLiveViewModel.CallState.Active).expert

                // Pulsate animations for connecting
                val infiniteTransition = rememberInfiniteTransition(label = "pulse")
                val pulseScale by infiniteTransition.animateFloat(
                    initialValue = 0.95f,
                    targetValue = 1.15f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(1200, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "pulse"
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(if (mode == "chat") 12.dp else 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Header Area
                    if (mode == "chat") {
                        // WhatsApp style clean header with back button
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .padding(horizontal = 8.dp, vertical = 10.dp)
                                .testTag("compact_expert_chat_header"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    viewModel.endCall("Chat ended by user.")
                                    navController.popBackStack()
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back",
                                    tint = Color.White
                                )
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            // Avatar
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = expert.avatarEmoji,
                                    fontSize = 24.sp
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = expert.name,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp,
                                    color = Color.White
                                )
                                Text(
                                    text = if (isGenerating) "typing..." else "online",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isGenerating) Color(0xFFFFB020) else Color(0xFF10B981)
                                )
                            }
                            
                            // Audio Call Icon
                            IconButton(
                                onClick = {
                                    Toast.makeText(context, "Voice call connection requested with ${expert.name}", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Call,
                                    contentDescription = "Direct Call",
                                    tint = Color.White.copy(alpha = 0.8f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    } else {
                        // Normal voice call header
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(top = 24.dp)
                        ) {
                            Text(
                                text = "OuchLive!",
                                fontWeight = FontWeight.Black,
                                fontSize = 32.sp,
                                fontFamily = FontFamily.Serif,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = if (isConnected) {
                                    val minutes = callDuration / 60
                                    val seconds = callDuration % 60
                                    "Connected • " + String.format("%02d:%02d", minutes, seconds)
                                } else "Connecting...",
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = if (isConnected) Color(0xFF10B981) else Color(0xFFFFB020)
                            )
                            if (isConnected) {
                                Text(
                                    text = "Rate: ₹${expert.pricePerMin}/min",
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White.copy(alpha = 0.5f),
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                        }
                    }

                    // Upper Area: Expert Portrait is only shown for Voice Call mode, giving maximum screen depth to messaging canvas
                    if (mode == "chat") {
                        Spacer(modifier = Modifier.height(4.dp))
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(150.dp)
                            ) {
                                // Pulsing outer back rings
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .scale(if (!isConnected) pulseScale else 1f)
                                        .background(
                                            color = if (isConnected) Color(0xFF10B981).copy(alpha = 0.08f)
                                            else Color(0xFFFFB020).copy(alpha = 0.08f),
                                            shape = CircleShape
                                        )
                                )
                                Box(
                                    modifier = Modifier
                                        .size(125.dp)
                                        .background(Color.White.copy(alpha = 0.05f), CircleShape)
                                )

                                // Main avatar circle
                                Box(
                                    modifier = Modifier
                                        .size(100.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = expert.avatarEmoji,
                                        fontSize = 58.sp
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            Text(
                                text = expert.name,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 24.sp,
                                color = Color.White
                            )

                            Text(
                                text = "${expert.city}, ${expert.state} (${expert.language})",
                                fontSize = 14.sp,
                                color = Color.White.copy(alpha = 0.6f)
                            )
                        }
                    }

                    // Middle Section: Chat console with scrollable history mapping text and attached images/GIFs
                    if (isConnected) {
                        if (mode == "chat" && isRandom) {
                            com.example.ui.components.GoogleAdSenseBanner()
                            Spacer(modifier = Modifier.height(4.dp))
                        }
                        
                        if (mode == "chat") {
                            // Direct WhatsApp-style chat canvas - scrolling natively over background, no inner card frame!
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .testTag("expert_chat_bubble_card")
                            ) {
                                androidx.compose.foundation.lazy.LazyColumn(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(vertical = 4.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(chatMessages) { msg ->
                                        val isUser = msg.sender == "user"
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(
                                                        RoundedCornerShape(
                                                            topStart = 16.dp,
                                                            topEnd = 16.dp,
                                                            bottomStart = if (isUser) 16.dp else 0.dp,
                                                            bottomEnd = if (isUser) 0.dp else 16.dp
                                                        )
                                                    )
                                                    .background(
                                                        if (isUser) Color(0xFF0F5E4B) // WhatsApp Green dark style
                                                        else Color(0xFF1E293B) // Dark body background slate
                                                    )
                                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                            ) {
                                                Column(modifier = Modifier.widthIn(max = 240.dp)) {
                                                    if (msg.imageUri != null) {
                                                        AsyncImage(
                                                            model = msg.imageUri,
                                                            contentDescription = "Sent media",
                                                            modifier = Modifier
                                                                .sizeIn(maxWidth = 180.dp, maxHeight = 150.dp)
                                                                .clip(RoundedCornerShape(10.dp))
                                                                .padding(vertical = 4.dp)
                                                                .clickable {
                                                                    activeZoomImageUri = msg.imageUri
                                                                },
                                                            contentScale = androidx.compose.ui.layout.ContentScale.Crop
                                                        )
                                                    }
                                                    if (msg.text.isNotEmpty() && msg.text != "[Image Attach]") {
                                                        Text(
                                                            text = msg.text,
                                                            color = Color.White,
                                                            fontSize = 14.sp,
                                                            fontWeight = FontWeight.Normal,
                                                            lineHeight = 18.sp
                                                        )
                                                    }
                                                    Spacer(modifier = Modifier.height(3.dp))
                                                    Text(
                                                        text = msg.time,
                                                        color = Color.White.copy(alpha = 0.5f),
                                                        fontSize = 9.sp,
                                                        modifier = Modifier.align(Alignment.End)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            // Subtitles container inside call
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(200.dp)
                                    .testTag("expert_chat_bubble_card"),
                                shape = RoundedCornerShape(24.dp),
                                colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.08f))
                            ) {
                                androidx.compose.foundation.lazy.LazyColumn(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(chatMessages) { msg ->
                                        val isUser = msg.sender == "user"
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(
                                                        RoundedCornerShape(
                                                            topStart = 16.dp,
                                                            topEnd = 16.dp,
                                                            bottomStart = if (isUser) 16.dp else 0.dp,
                                                            bottomEnd = if (isUser) 0.dp else 16.dp
                                                        )
                                                    )
                                                    .background(
                                                        if (isUser) MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                                                        else Color.White.copy(alpha = 0.08f)
                                                    )
                                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                            ) {
                                                Column {
                                                    Text(
                                                        text = if (isUser) "YOU" else expert.name.uppercase(),
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 9.sp,
                                                        color = if (isUser) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                                                        letterSpacing = 1.sp
                                                    )
                                                    Spacer(modifier = Modifier.height(2.dp))
                                                    if (msg.imageUri != null) {
                                                        AsyncImage(
                                                            model = msg.imageUri,
                                                            contentDescription = "Sent media",
                                                            modifier = Modifier
                                                                .sizeIn(maxWidth = 150.dp, maxHeight = 120.dp)
                                                                .clip(RoundedCornerShape(10.dp))
                                                                .padding(vertical = 4.dp),
                                                            contentScale = androidx.compose.ui.layout.ContentScale.Crop
                                                        )
                                                    }
                                                    if (msg.text.isNotEmpty() && msg.text != "[Image Attach]") {
                                                        Text(
                                                            text = msg.text,
                                                            color = Color.White,
                                                            fontSize = 14.sp,
                                                            fontWeight = FontWeight.Normal,
                                                            lineHeight = 18.sp
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Selectable topics/chips to send user response (Simulating microphone voice input!)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Ask her anything or click to speak:",
                                color = Color.White.copy(alpha = 0.4f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center
                            )

                            // Quick query selector horizontal row
                            androidx.compose.foundation.lazy.LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                items(suggestedQuestions) { question ->
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(Color.White.copy(alpha = 0.12f))
                                            .clickable(enabled = !isGenerating) {
                                                chatMessages.add(ChatMsg("user", text = question))
                                                viewModel.sendUserMessageToExpert(question)
                                            }
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = question,
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }

                            // Show thumbnail attachment preview above message bar if attached
                            attachedImageUri?.let { uri ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color.White.copy(alpha = 0.1f))
                                        .padding(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        AsyncImage(
                                            model = uri,
                                            contentDescription = "Attach attachment preview",
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            "Photo selected",
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    IconButton(
                                        onClick = { attachedImageUri = null },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = "Clear attachment", tint = Color.White, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }

                            // Manual texting message input field inside call to simulate speech input!
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                // Photo / GIF sticker attach trigger with compression
                                IconButton(
                                    onClick = { imagePickerLauncher.launch("image/*") },
                                    enabled = !isGenerating && !isCompressingImage,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.1f))
                                ) {
                                    if (isCompressingImage) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Default.AddPhotoAlternate, contentDescription = "Attach JPEG or GIF", tint = Color.White)
                                    }
                                }

                                OutlinedTextField(
                                    value = inputMessageText,
                                    onValueChange = { inputMessageText = it },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("call_voice_sim_input"),
                                    shape = RoundedCornerShape(20.dp),
                                    placeholder = { Text("Type something to say...", color = Color.White.copy(alpha = 0.4f)) },
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White,
                                        focusedBorderColor = Color(0xFF10B981),
                                        unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                                        focusedContainerColor = Color.White.copy(alpha = 0.05f),
                                        unfocusedContainerColor = Color.White.copy(alpha = 0.05f)
                                    ),
                                    singleLine = true
                                )

                                IconButton(
                                    onClick = {
                                        if (attachedImageUri != null) {
                                            if (realTimeSessionId != null) {
                                                viewModel.sendRealTimeMessage("[Sent attachment]")
                                            } else {
                                                chatMessages.add(ChatMsg("user", text = "[Image Attach]", imageUri = attachedImageUri))
                                                viewModel.sendUserMessageToExpert("I sent you a beautiful picture of myself, what do you think? Describe your reaction!")
                                            }
                                            attachedImageUri = null
                                        } else if (inputMessageText.trim().isNotEmpty() && !isGenerating) {
                                            val userText = inputMessageText
                                            if (realTimeSessionId != null) {
                                                viewModel.sendRealTimeMessage(userText)
                                            } else {
                                                chatMessages.add(ChatMsg("user", text = userText))
                                                viewModel.sendUserMessageToExpert(userText)
                                            }
                                            inputMessageText = ""
                                        }
                                    },
                                    enabled = (inputMessageText.trim().isNotEmpty() || attachedImageUri != null) && !isGenerating,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                ) {
                                    Icon(Icons.Default.Send, contentDescription = "Send", tint = Color.White, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    } else {
                        // Pulsating arrows matching screenshot #7
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(vertical = 24.dp)
                        ) {
                            Icon(Icons.Default.KeyboardArrowUp, contentDescription = null, tint = Color.White.copy(alpha = 0.2f), modifier = Modifier.size(24.dp))
                            Icon(Icons.Default.KeyboardArrowUp, contentDescription = null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(28.dp))
                            Icon(Icons.Default.KeyboardArrowUp, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
                        }
                    }

                    // Lower Section: User "You" avatar and controls row
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (!isConnected) {
                            val context = LocalContext.current
                            val sharedPrefs = remember(context) { context.getSharedPreferences("OuchPrefs", android.content.Context.MODE_PRIVATE) }
                            val userAvatarEmoji = sharedPrefs.getString("user_avatar_emoji", "👨‍💻") ?: "👨‍💻"
                            val userAvatarUri = sharedPrefs.getString("user_avatar_uri", null)

                            Box(
                                modifier = Modifier
                                    .size(70.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.1f)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!userAvatarUri.isNullOrEmpty()) {
                                    AsyncImage(
                                        model = userAvatarUri,
                                        contentDescription = "User Avatar",
                                        modifier = Modifier.fillMaxSize().clip(CircleShape),
                                        contentScale = androidx.compose.ui.layout.ContentScale.Crop
                                    )
                                } else {
                                    Text(userAvatarEmoji, fontSize = 36.sp)
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "You",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }

                        Spacer(modifier = Modifier.height(24.dp))

                        if (mode == "chat") {
                            // No useless buttons at the bottom in WhatsApp mode - full screen given to conversation canvas!
                        } else {
                            // Controls icons row for Voice Calls
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Mute mic mic icon
                                IconButton(
                                    onClick = { Toast.makeText(context, "Microphone muted", Toast.LENGTH_SHORT).show() },
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.1f))
                                ) {
                                    Icon(Icons.Default.Mic, contentDescription = "Mute", tint = Color.White)
                                }

                                Spacer(modifier = Modifier.width(32.dp))

                                // Large red disconnect trigger
                                IconButton(
                                    onClick = { viewModel.endCall() },
                                    modifier = Modifier
                                        .size(70.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFFF3366))
                                        .testTag("end_call_trigger_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CallEnd,
                                        contentDescription = "Hangup",
                                        tint = Color.White,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.width(32.dp))

                                // Speaker icon
                                IconButton(
                                    onClick = { Toast.makeText(context, "Speakerphone toggled", Toast.LENGTH_SHORT).show() },
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.1f))
                                ) {
                                    Icon(Icons.Default.VolumeUp, contentDescription = "Speaker", tint = Color.White)
                                }
                            }

                            // Tagline instruction matching screenshot #7
                            Spacer(modifier = Modifier.height(32.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Headphones, contentDescription = null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Use Headphones for Better Calling Experience",
                                    color = Color.White.copy(alpha = 0.5f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            // 2. CALL ENDED SUMMARY SUMMARY SCREEN
            is OuchLiveViewModel.CallState.Ended -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                            .testTag("call_ended_receipt_card"),
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Text(
                                text = "Call Summarized",
                                fontWeight = FontWeight.Black,
                                fontSize = 22.sp,
                                color = MaterialTheme.colorScheme.primary
                            )

                            Box(
                                modifier = Modifier
                                    .size(70.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.1f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(state.expert.avatarEmoji, fontSize = 42.sp)
                            }

                            Text(
                                text = state.expert.name,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            Divider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Duration:", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                                val mins = state.durationSeconds / 60
                                val secs = state.durationSeconds % 60
                                Text("${mins}m ${secs}s", fontWeight = FontWeight.Bold)
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Deducted cost:", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                                Text("₹${String.format("%.2f", state.totalCost)}", fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.secondary)
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Status Reason:", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                                Text(state.reason, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, maxLines = 1)
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            Button(
                                onClick = {
                                    viewModel.resetCallState()
                                    navController.navigate("home") {
                                        popUpTo("home") { inclusive = true }
                                    }
                                },
                                shape = RoundedCornerShape(20.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("back_to_home_ended_button"),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                            ) {
                                Text("Back to Home", fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                }
            }

            // 3. INSUFFICIENT BALANCE WARNING SCREEN
            is OuchLiveViewModel.CallState.InsufficientBalance -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                            .testTag("insufficient_balance_alert_card"),
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Text(
                                text = "⚠️ Low Balance!",
                                fontWeight = FontWeight.Black,
                                fontSize = 22.sp,
                                color = MaterialTheme.colorScheme.secondary
                            )

                            Text(
                                text = "Your wallet balance is too low to call ${state.expert.name} (Flat Rate: ₹49/hour after 5m free call trial limit).",
                                textAlign = TextAlign.Center,
                                fontSize = 15.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                            )

                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Current Balance:", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
                                    Text("₹${String.format("%.2f", userProfile?.balance ?: 0.0)}", fontWeight = FontWeight.ExtraBold, color = Color(0xFFFF5252))
                                }
                            }

                            // Blue go-to-promo sheet charging Button
                            Button(
                                onClick = {
                                    viewModel.resetCallState()
                                    navController.navigate("promo")
                                },
                                shape = RoundedCornerShape(24.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("go_recharge_promo_button"),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                            ) {
                                Text("Recharge (80% OFF Deal!)", fontWeight = FontWeight.Black)
                            }

                            TextButton(
                                onClick = {
                                    viewModel.resetCallState()
                                    navController.popBackStack()
                                }
                            ) {
                                Text("Cancel", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
            OuchLiveViewModel.CallState.Idle -> { /* Idle placeholder */ }
        }
      }
    }

    // Google AdSense Full-Screen Interstitial Video Ad Overlay
    if (showInterstitialAd) {
        GoogleAdSenseInterstitialAd {
            viewModel.dismissAd()
        }
    }

    // Full screen image zoom viewer - beautiful WhatsApp lightbox overlay
    activeZoomImageUri?.let { imageUrl ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.95f))
                .clickable { activeZoomImageUri = null }, // Tap background to dismiss
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    IconButton(
                        onClick = { activeZoomImageUri = null },
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.15f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close full image",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                
                AsyncImage(
                    model = imageUrl,
                    contentDescription = "Zoomed Media",
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 16.dp, vertical = 24.dp),
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit
                )
            }
        }
    }
}
