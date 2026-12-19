package com.itzhaydar.tidderly

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MingleScreen(model: TidderlyModel, user: JSONObject, edit: () -> Unit) {
    val mingle = model.mingle
    val ui = mingle.ui
    val context = LocalContext.current
    var micError by remember { mutableStateOf("") }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            micError = ""
            mingle.start()
        } else micError = "Allow microphone access in Android settings to start a call."
    }
    fun start() {
        micError = ""
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            mingle.start()
        } else permission.launch(Manifest.permission.RECORD_AUDIO)
    }
    val connecting = ui.phase == CallPhase.CONNECTING
    val waiting = ui.phase == CallPhase.STARTING || ui.phase == CallPhase.WAITING
    val active = connecting || ui.phase == CallPhase.CONNECTED
    Heading("Mingle", if (active) "" else "Meet someone new through a random voice conversation.")
    if (user.optString("country").isBlank() || user.optString("gender").isBlank()) {
        Panel {
            Text("Set up your Mingle details", fontWeight = FontWeight.Bold)
            Text("Choose a country and gender in your profile before starting.", color = Muted)
            Button(edit) { Text("Go to your account") }
        }
        return
    }
    val match = ui.match
    val mic = when {
        ui.phase == CallPhase.CONNECTED && !ui.muted -> "On"
        ui.muted -> "Muted"
        else -> "Off"
    }
    val actionShape = RoundedCornerShape(9.dp)
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (waiting || connecting) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(
                when (ui.phase) {
                    CallPhase.IDLE -> "Ready to mingle?"
                    CallPhase.STARTING, CallPhase.WAITING -> "Finding someone"
                    CallPhase.CONNECTING -> "Connecting audio"
                    CallPhase.CONNECTED -> "Connected"
                    CallPhase.ENDED -> "Conversation ended"
                },
                color = if (ui.phase == CallPhase.CONNECTED) Green else Ink,
                style = MaterialTheme.typography.titleLarge,
            )
        }
        if (match != null && (active || ui.phase == CallPhase.ENDED)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Avatar(gender = match.gender, size = 56.dp)
                Column {
                    Text(countryName(match.country), fontWeight = FontWeight.Bold)
                    Text(match.gender, color = Muted)
                }
            }
        }
        val detail = when (ui.phase) {
            CallPhase.IDLE -> "Allow microphone access when prompted."
            CallPhase.STARTING, CallPhase.WAITING -> "Your microphone stays off until you connect."
            CallPhase.CONNECTING -> "Setting up your audio connection."
            CallPhase.CONNECTED -> "You’re in an audio-only conversation."
            CallPhase.ENDED -> ""
        }
        if (detail.isNotEmpty()) Text(detail, color = Muted)
        Row(
            Modifier.background(Tint, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            LineIcon(Symbol.Mic, LinkGreen, 16.dp)
            Text("Microphone", color = LinkGreen, style = MaterialTheme.typography.labelLarge)
            Text(mic, color = LinkGreen, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        }
        Failure(micError)
        if (ui.status.isNotEmpty()) Text(ui.status, color = Muted)
        when {
            waiting -> OutlinedButton(mingle::reset, shape = actionShape) { Text("Cancel") }
            active -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(mingle::disconnect, shape = actionShape,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Disconnect") }
                    OutlinedButton(mingle::skip, enabled = !ui.safetyPending, shape = actionShape) { Text("Skip") }
                    OutlinedButton(mingle::toggleMute, enabled = !connecting, shape = actionShape) { Text(if (ui.muted) "Unmute" else "Mute") }
                    OutlinedButton(mingle::toggleSpeaker, enabled = !connecting, shape = actionShape) { Text(if (ui.speaker) "Speaker on" else "Speaker") }
                }
            }
            else -> Button(::start, enabled = !ui.safetyPending, shape = actionShape) { Text("Start mingling") }
        }
        if (match != null && ui.safetyAvailable && !ui.blocked) {
            HorizontalDivider(color = Edge)
            SafetyControls(mingle, ui)
        }
    }
    Text("Audio only. You can report or block a caller during or after a conversation.",
        color = Muted, style = MaterialTheme.typography.bodySmall)
}

private val reasons = listOf(
    "harassment" to "Harassment", "sexual-content" to "Sexual content", "threats" to "Threats",
    "spam" to "Spam", "other" to "Other",
)

@Composable
private fun SafetyControls(mingle: Mingle, ui: CallUi) {
    var action by remember(ui.match?.id) { mutableStateOf("") }
    val report = action == "report"
    LaunchedEffect(ui.reported, ui.blocked) {
        if ((report && ui.reported) || ui.blocked) action = ""
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton({ action = "report" }, enabled = !ui.reported && !ui.safetyPending) { Text("Report caller") }
        TextButton({ action = "block" }, enabled = !ui.safetyPending) { Text("Block caller") }
    }
    if (action.isNotEmpty()) {
        var reason by remember { mutableStateOf("") }
        var details by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { if (!ui.safetyPending) action = "" },
            title = { Text(if (report) "Report caller" else "Block this caller?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (report) {
                        Picker("Choose a reason", reasons, reason, { reason = it })
                        Input("Details (optional)", details, { details = it }, 500, multiline = true)
                    } else Text("Blocking ends the conversation and prevents another match with this caller.")
                    if (!ui.safetyPending && ui.status.isNotEmpty()) Text(ui.status, color = Muted)
                }
            },
            confirmButton = {
                Button({ mingle.safety(action, reason, details) },
                    enabled = !ui.safetyPending && (!report || reason.isNotEmpty())) {
                    Text(if (ui.safetyPending) "Sending…" else if (report) "Submit report" else "Block caller")
                }
            },
            dismissButton = { TextButton({ action = "" }, enabled = !ui.safetyPending) { Text("Cancel") } },
        )
    }
}
