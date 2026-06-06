package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.example.ui.viewmodel.OuchLiveViewModel

import android.net.Uri
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import coil.compose.AsyncImage
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.text.KeyboardActions

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditProfileScreen(
    navController: NavController,
    viewModel: OuchLiveViewModel
) {
    val userProfile by viewModel.userProfile.collectAsState()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    var nickname by remember { mutableStateOf(userProfile?.nickname ?: "Kavitsu") }
    var dd by remember { mutableStateOf("") }
    var mm by remember { mutableStateOf("") }
    var yyyy by remember { mutableStateOf("") }
    var interestedIn by remember { mutableStateOf(userProfile?.interestedIn ?: "Relationship") }

    var showAvatarPicker by remember { mutableStateOf(false) }
    val sharedPrefs = remember(context) { context.getSharedPreferences("OuchPrefs", Context.MODE_PRIVATE) }
    var selectedAvatarEmoji by remember { mutableStateOf(sharedPrefs.getString("user_avatar_emoji", "👨‍💻") ?: "👨‍💻") }
    var selectedAvatarUri by remember { mutableStateOf(sharedPrefs.getString("user_avatar_uri", null)) }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            selectedAvatarUri = it.toString()
            selectedAvatarEmoji = ""
            sharedPrefs.edit()
                .putString("user_avatar_uri", it.toString())
                .putString("user_avatar_emoji", "")
                .apply()
            Toast.makeText(context, "Custom profile picture saved successfully! ✔️", Toast.LENGTH_SHORT).show()
            showAvatarPicker = false
        }
    }

    // Prepopulate birthday if it's there
    LaunchedEffect(userProfile) {
        userProfile?.let {
            nickname = it.nickname
            interestedIn = it.interestedIn
            val bday = it.birthday
            if (bday.contains("/")) {
                val parts = bday.split("/")
                if (parts.size == 3) {
                    dd = parts[0]
                    mm = parts[1]
                    yyyy = parts[2]
                }
            }
        }
    }

    com.example.ui.components.AdaptiveContentContainer(
        backgroundColor = MaterialTheme.colorScheme.background
    ) {
        Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Edit Profile", fontWeight = FontWeight.Bold) },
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
                .clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null
                ) {
                    focusManager.clearFocus()
                }
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(16.dp))

            // Large avatar preview with "Change" button below it
            Box(
                modifier = Modifier
                    .size(110.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f))
                    .clickable { showAvatarPicker = true },
                contentAlignment = Alignment.Center
            ) {
                if (!selectedAvatarUri.isNullOrEmpty()) {
                    AsyncImage(
                        model = selectedAvatarUri,
                        contentDescription = "User Avatar",
                        modifier = Modifier.fillMaxSize().clip(CircleShape),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop
                    )
                } else {
                    Text(selectedAvatarEmoji, fontSize = 64.sp)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Change",
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                modifier = Modifier
                    .clickable {
                        showAvatarPicker = true
                    }
                    .testTag("change_avatar_label")
                    .padding(8.dp)
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Nickname input block
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Nickname",
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f)
                )

                OutlinedTextField(
                    value = nickname,
                    onValueChange = { nickname = it.replace("\n", "") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("nickname_edit_input"),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Text,
                        imeAction = ImeAction.Next
                    ),
                    keyboardActions = KeyboardActions(
                        onNext = { focusManager.moveFocus(FocusDirection.Down) }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f),
                        focusedPlaceholderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                        unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
                    ),
                    placeholder = { Text("Enter Nickname") }
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Birthday input grid
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Your Birthday",
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Day (DD) Text box
                    OutlinedTextField(
                        value = dd,
                        onValueChange = { if (it.length <= 2) dd = it },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("dob_dd_input"),
                        shape = RoundedCornerShape(12.dp),
                        placeholder = { Text("DD") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Next
                        ),
                        keyboardActions = KeyboardActions(
                            onNext = { focusManager.moveFocus(FocusDirection.Right) }
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f),
                            focusedPlaceholderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                            unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
                        )
                    )

                    // Month (MM) Text box
                    OutlinedTextField(
                        value = mm,
                        onValueChange = { if (it.length <= 2) mm = it },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("dob_mm_input"),
                        shape = RoundedCornerShape(12.dp),
                        placeholder = { Text("MM") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Next
                        ),
                        keyboardActions = KeyboardActions(
                            onNext = { focusManager.moveFocus(FocusDirection.Right) }
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f),
                            focusedPlaceholderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                            unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
                        )
                    )

                    // Year (YYYY) Text box
                    OutlinedTextField(
                        value = yyyy,
                        onValueChange = { if (it.length <= 4) yyyy = it },
                        modifier = Modifier
                            .weight(1.5f)
                            .testTag("dob_yyyy_input"),
                        shape = RoundedCornerShape(12.dp),
                        placeholder = { Text("YYYY") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = { focusManager.clearFocus() }
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f),
                            focusedPlaceholderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                            unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Interested In input block
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Interested In",
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f)
                )

                var expanded by remember { mutableStateOf(false) }
                val interests = listOf("Marriage", "Relationship", "Fantasy talk", "Threesome", "Gangbang")

                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedCard(
                        onClick = { expanded = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("interested_in_dropdown_trigger"),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.outlinedCardColors(
                            containerColor = Color.Transparent
                        ),
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f)
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = interestedIn,
                                fontSize = 16.sp,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = "Dropdown indicators",
                                tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("interested_in_dropdown_menu")
                    ) {
                        interests.forEach { interest ->
                            DropdownMenuItem(
                                text = { Text(interest, fontSize = 15.sp) },
                                onClick = {
                                    interestedIn = interest
                                    expanded = false
                                },
                                modifier = Modifier.testTag("dropdown_item_$interest")
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(40.dp))

            // Save Changes button at the bottom center
            val isInputValid = nickname.trim().isNotEmpty() && dd.isNotEmpty() && mm.isNotEmpty() && yyyy.length == 4
            Button(
                onClick = {
                    if (isInputValid) {
                        viewModel.updateProfile(nickname, "$dd/$mm/$yyyy", interestedIn)
                        Toast.makeText(context, "Changes Saved successfully! ✔️", Toast.LENGTH_SHORT).show()
                        navController.popBackStack()
                    }
                },
                enabled = isInputValid,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .width(200.dp)
                    .height(48.dp)
                    .testTag("save_changes_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                )
            ) {
                Text(
                    text = "Save Changes",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
        }
    }

    // Avatar Selection Dialog
    if (showAvatarPicker) {
        AlertDialog(
            onDismissRequest = { showAvatarPicker = false },
            title = { Text("Choose Profile Avatar", fontWeight = FontWeight.Bold, fontSize = 18.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    // Predefined avatars grid
                    Text(
                        text = "Predefined Avatars",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    
                    val emojis = listOf("👨‍💻", "😎", "🤠", "🦊", "🦁", "🐯", "🐼", "🐨", "🦄", "💖", "🔥", "🚀")
                    
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val chunked = emojis.chunked(6)
                        chunked.forEach { rowEmojis ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                rowEmojis.forEach { emoji ->
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (selectedAvatarEmoji == emoji && selectedAvatarUri.isNullOrEmpty()) 
                                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                                                else Color.LightGray.copy(alpha = 0.2f)
                                            )
                                            .clickable {
                                                selectedAvatarEmoji = emoji
                                                selectedAvatarUri = null
                                                sharedPrefs.edit()
                                                    .putString("user_avatar_emoji", emoji)
                                                    .putString("user_avatar_uri", null)
                                                    .apply()
                                                showAvatarPicker = false
                                                Toast.makeText(context, "Avatar updated to $emoji", Toast.LENGTH_SHORT).show()
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(emoji, fontSize = 24.sp)
                                    }
                                }
                            }
                        }
                    }
                    
                    Divider(modifier = Modifier.padding(vertical = 4.dp))
                    
                    // Custom photo upload trigger
                    Button(
                        onClick = { imagePickerLauncher.launch("image/*") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Upload Custom Photo from Gallery 🖼️", fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAvatarPicker = false }) {
                    Text("Close")
                }
            }
        )
    }
    }
}
