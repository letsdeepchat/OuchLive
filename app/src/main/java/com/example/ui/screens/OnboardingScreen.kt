package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.domain.DobMask
import com.example.ui.components.DobField
import com.example.ui.components.OuchButton
import com.example.ui.components.tactile
import com.example.ui.theme.VioletGradient

@Composable
fun OnboardingScreen(onRegister: (nickname: String, birthDate: String) -> String?) {
    var nickname by rememberSaveable { mutableStateOf("") }
    var dobDigits by rememberSaveable { mutableStateOf("") }
    var confirmed by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    val nameOk = nickname.trim().length in 2..20
    val dob = DobMask.check(dobDigits)
    val canContinue = nameOk && dob is DobMask.Check.Ok && confirmed

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Column(modifier = Modifier.widthIn(max = 480.dp)) {
            Box(
                Modifier.size(64.dp).background(VioletGradient, RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Default.Podcasts, contentDescription = null, tint = Color.White, modifier = Modifier.size(34.dp)) }
            Spacer(Modifier.height(16.dp))
            Text("Welcome to OuchLive", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(
                "Meet real people aged 18+ 1-on-1 by chat, voice or video. Pick who you want to meet, " +
                    "and you only pay while you're actually connected.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
            OutlinedTextField(
                value = nickname,
                onValueChange = { nickname = it.take(20) },
                label = { Text("Nickname") },
                singleLine = true,
                isError = nickname.isNotEmpty() && !nameOk,
                supportingText = { Text(if (nickname.isNotEmpty() && !nameOk) "2 to 20 characters" else "Shown to the people you meet") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            DobField(digits = dobDigits, onDigits = { dobDigits = it; error = null }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().tactile(onClick = { confirmed = !confirmed }, role = Role.Checkbox).padding(4.dp)
            ) {
                Checkbox(checked = confirmed, onCheckedChange = { confirmed = it })
                Text("I am 18 or older.", style = MaterialTheme.typography.bodyMedium)
            }
            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(16.dp))
            OuchButton(
                onClick = {
                    val formatted = (dob as? DobMask.Check.Ok)?.formatted ?: return@OuchButton
                    error = onRegister(nickname, formatted)
                },
                enabled = canContinue,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Continue", fontWeight = FontWeight.SemiBold) }
        }
    }
}
