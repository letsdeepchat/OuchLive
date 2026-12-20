package com.example.ui.screens.live

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.example.live.Countries
import com.example.live.LiveMode
import com.example.live.Money
import com.example.ui.components.Avatar
import com.example.ui.components.OuchButton
import com.example.ui.components.OuchButtonStyle
import com.example.ui.components.rememberThrottled
import com.example.ui.viewmodel.IncomingInvite

/** "Talk again" invite from someone in my Recent Calls: Accept or Decline. Asks for mic/camera first if needed. */
@Composable
fun IncomingInviteDialog(invite: IncomingInvite, onAccept: () -> Unit, onDecline: () -> Unit, onPermissionDenied: (String) -> Unit) {
    val context = LocalContext.current
    val needed = buildList {
        if (invite.mode.needsMicrophone) add(Manifest.permission.RECORD_AUDIO)
        if (invite.mode.needsCamera) add(Manifest.permission.CAMERA)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.all { it }) onAccept() else {
            onDecline()
            onPermissionDenied("Allow the microphone${if (invite.mode.needsCamera) " and camera" else ""} in Settings to answer.")
        }
    }
    val accept = rememberThrottled {
        val missing = needed.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) onAccept() else launcher.launch(missing.toTypedArray())
    }
    val what = when (invite.mode) {
        LiveMode.CHAT -> "chat"
        LiveMode.AUDIO -> "voice call"
        LiveMode.VIDEO -> "video call"
    }
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        icon = { Avatar(invite.from.nickname, 64.dp) },
        title = {
            Text("${invite.from.nickname} ${Countries.flag(invite.from.country)}", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                Text("wants to $what again", style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                if (invite.ratePaisePerMinute > 0) {
                    Text(
                        "${Money.perMinute(invite.ratePaisePerMinute)} while you're both connected",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        },
        confirmButton = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OuchButton(onClick = onDecline, style = OuchButtonStyle.SECONDARY, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text("Decline", maxLines = 1) }
                OuchButton(onClick = accept, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                    Icon(iconFor(invite.mode), contentDescription = null)
                    Text("Accept", maxLines = 1)
                }
            }
        }
    )
}
