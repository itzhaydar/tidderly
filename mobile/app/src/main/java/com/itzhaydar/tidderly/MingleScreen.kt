package com.itzhaydar.tidderly

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable
internal fun Microphone(modifier: Modifier = Modifier.size(24.dp)) {
    val color = androidx.compose.material3.LocalContentColor.current
    Canvas(modifier) {
        val unit = size.width / 24f
        val stroke = Stroke(1.8f * unit, cap = StrokeCap.Round)
        drawRoundRect(color, Offset(9f * unit, 2.5f * unit), Size(6f * unit, 12f * unit),
            CornerRadius(3f * unit), style = stroke)
        drawArc(color, 0f, 180f, false, Offset(5f * unit, 5f * unit), Size(14f * unit, 13f * unit), style = stroke)
        drawLine(color, Offset(12f * unit, 18f * unit), Offset(12f * unit, 22f * unit), 1.8f * unit, StrokeCap.Round)
        drawLine(color, Offset(9f * unit, 22f * unit), Offset(15f * unit, 22f * unit), 1.8f * unit, StrokeCap.Round)
    }
}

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
    Panel {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (match != null && (active || ui.phase == CallPhase.ENDED)) {
                Avatar(gender = match.gender, size = 80.dp)
                Text(countryName(match.country), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(match.gender, color = Muted)
            } else {
                Box(Modifier.size(108.dp).background(Tint, CircleShape), contentAlignment = Alignment.Center) {
                    if (waiting) CircularProgressIndicator(Modifier.size(42.dp))
                    else Microphone(Modifier.size(42.dp))
                }
            }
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
                fontWeight = FontWeight.Bold,
            )
            if (ui.phase == CallPhase.IDLE) Text("Audio only", color = Muted)
            Failure(micError)
            if (ui.status.isNotEmpty()) Text(ui.status, color = Muted)
            when {
                waiting -> OutlinedButton(mingle::reset) { Text("Cancel") }
                active -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(mingle::skip, enabled = !ui.safetyPending) { Text("Skip") }
                        Button(mingle::disconnect, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                            Text("Disconnect")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(mingle::toggleMute, enabled = !connecting) { Text(if (ui.muted) "Unmute" else "Mute") }
                        OutlinedButton(mingle::toggleSpeaker, enabled = !connecting) { Text(if (ui.speaker) "Speaker on" else "Speaker") }
                    }
                }
                else -> Button(::start, Modifier.fillMaxWidth(), enabled = !ui.safetyPending) { Text("Start mingling") }
            }
        }
    }
    if (match != null && ui.safetyAvailable && !ui.blocked) SafetyControls(mingle, ui)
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
