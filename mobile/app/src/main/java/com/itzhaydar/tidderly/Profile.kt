package com.itzhaydar.tidderly

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Locale

internal val genderChoices = listOf("Woman", "Man", "Non-binary", "Prefer not to say").map { it to it }
internal fun countryName(code: String): String = Locale("", code).getDisplayCountry(Locale.getDefault()).ifBlank { code }
private val countryChoices by lazy {
    Locale.getISOCountries().filterNot { it == "XK" }.map { it to countryName(it) }.sortedBy { it.second }
}

@Composable
internal fun Avatar(photo: String = "", gender: String = "", variant: String = "", size: Dp = 64.dp) {
    val fallback = when {
        variant == "violet" || gender == "Woman" -> R.drawable.violet
        variant == "sage" || gender == "Man" -> R.drawable.sage
        variant == "amber" || gender == "Non-binary" -> R.drawable.amber
        else -> R.drawable.neutral
    }
    val bitmap = remember(photo) {
        if (!photo.startsWith("data:image/jpeg;base64,") || photo.length > 100_000) null
        else runCatching {
            val bytes = Base64.decode(photo.substringAfter(','), Base64.DEFAULT)
            val dimensions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, dimensions)
            if (dimensions.outWidth !in 1..1024 || dimensions.outHeight !in 1..1024) null
            else BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }
    val modifier = Modifier.size(size).clip(CircleShape)
    if (bitmap != null) Image(bitmap, "Profile photo", modifier, contentScale = ContentScale.Crop)
    else Image(painterResource(fallback), null, modifier, contentScale = ContentScale.Crop)
}

@Composable
internal fun Picker(
    label: String,
    choices: List<Pair<String, String>>,
    value: String,
    change: (String) -> Unit,
    search: Boolean = false,
) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({ open = true }, Modifier.fillMaxWidth()) {
        Text(choices.firstOrNull { it.first == value }?.second ?: label)
    }
    if (open) {
        var filter by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(label) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (search) Input("Search", filter, { filter = it }, 60)
                    LazyColumn(Modifier.heightIn(max = if (search) 320.dp else 260.dp)) {
                        items(choices.filter { it.second.contains(filter.trim(), ignoreCase = true) }, key = { it.first }) { choice ->
                            TextButton({ change(choice.first); open = false }, Modifier.fillMaxWidth()) {
                                Text(choice.second)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ open = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileScreen(model: TidderlyModel, username: String, revision: Int, go: (String) -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    Load(model, username, revision, request = { model.api.request("profiles/$username") }) { result ->
        val profile = result.getJSONObject("profile")
        Panel(padding = 0.dp) {
            Box(Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().height(96.dp)
                    .background(Brush.horizontalGradient(listOf(Forest, Color(0xFF2B6248))))) {
                    Box(Modifier.align(Alignment.TopEnd).padding(end = 14.dp)
                        .offset(y = (-17).dp).size(66.dp).background(Lime, CircleShape))
                }
                Box(Modifier.padding(start = 14.dp, top = 64.dp)
                    .background(Color.White, CircleShape).padding(2.dp)) {
                    Avatar(profile.optString("avatar"), variant = profile.optString("defaultAvatar"), size = 62.dp)
                }
            }
            Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Heading("@$username")
                if (profile.optString("bio").isNotBlank()) Text(profile.getString("bio"), color = Muted)
                val website = profile.optString("website")
                if (website.isNotBlank()) LinkText(website, {
                    val uri = Uri.parse(website)
                    if (uri.scheme == "https" || uri.scheme == "http") {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                    }
                })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({
                        scope.launch {
                            clipboard.setClipEntry(ClipEntry(android.content.ClipData.newPlainText("Tidderly profile", profileUrl(username))))
                            copied = true
                        }
                    }, shape = RoundedCornerShape(9.dp)) { Text(if (copied) "Profile link copied" else "Copy profile link") }
                    if (model.user?.optString("username") == username) {
                        Button({ go("account") }, shape = RoundedCornerShape(9.dp)) { Text("Edit profile") }
                    }
                }
                LinkText("Share profile", { shareProfile(context, username) })
            }
        }
    }
}

@Composable
internal fun AccountScreen(model: TidderlyModel, user: JSONObject, go: (String) -> Unit) {
    val name = user.getString("username")
    val context = LocalContext.current
    var bio by rememberSaveable(name) { mutableStateOf(user.optString("bio")) }
    var website by rememberSaveable(name) { mutableStateOf(user.optString("website")) }
    var country by rememberSaveable(name) { mutableStateOf(user.optString("country")) }
    var gender by rememberSaveable(name) { mutableStateOf(user.optString("gender")) }
    var avatar by remember(name) { mutableStateOf(user.optString("avatar")) }
    var notice by remember { mutableStateOf("") }
    var security by remember { mutableStateOf("") }
    val action = rememberAction(model)
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { selected ->
        if (selected != null) action.run { avatar = loadPhoto(context, selected) }
    }
    Heading("Edit profile", "Choose what you share with the Tidderly community.")
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Avatar(avatar, gender)
            Column {
                Text("@$name", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                LinkText("View public profile", { go("profile/$name") })
            }
        }
        Text("Profile photo", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton({
                photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }, enabled = !action.busy) { Text("Change photo") }
            if (avatar.isNotEmpty()) TextButton({ avatar = "" }) { Text("Remove photo") }
        }
        Input("Bio", bio, { bio = it }, 280, multiline = true, placeholder = "Tell people a little about yourself.")
        Input("Website", website, { website = it }, 250, type = KeyboardType.Uri, placeholder = "example.com")
        Column(
            Modifier.fillMaxWidth().background(PageColor, RoundedCornerShape(10.dp)).padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text("Mingle details", style = MaterialTheme.typography.titleMedium)
            Text("Mingle shows your country and gender to your match.", color = Muted, style = MaterialTheme.typography.bodySmall)
            Text("Country", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Picker("Choose country", countryChoices, country, { country = it }, search = true)
            Text("Gender", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Picker("Choose gender", genderChoices, gender, { gender = it })
        }
        Failure(action.error)
        if (notice.isNotEmpty()) Text(notice, color = Green)
        Button({
            notice = ""
            action.run {
                val response = model.api.request("profile", "PUT",
                    json("bio" to bio, "website" to website, "country" to country, "gender" to gender, "avatar" to avatar))
                val saved = response.getJSONObject("user")
                website = saved.optString("website")
                model.signIn(saved)
                notice = "Profile saved."
            }
        }, enabled = !action.busy && (bio != user.optString("bio") || website != user.optString("website") ||
            country != user.optString("country") || gender != user.optString("gender") || avatar != user.optString("avatar"))) {
            Text("Save profile")
        }
    }
    val account = rememberAction(model)
    Panel {
        Text("Account security", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        TextButton({ security = "recovery" }) { Text("Generate recovery code") }
        TextButton({ security = "delete" }) { Text("Delete account", color = MaterialTheme.colorScheme.error) }
        OutlinedButton({
            account.run {
                model.api.request("signout", "POST")
                model.signOut()
            }
        }, enabled = !account.busy) { Text("Sign out") }
        Failure(account.error)
    }
    if (security.isNotEmpty()) AccountSecurity(model, name, security == "delete") { security = "" }
}

@Composable
private fun AccountSecurity(model: TidderlyModel, name: String, deleting: Boolean, close: () -> Unit) {
    val action = rememberAction(model)
    val clipboard = LocalClipboard.current
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { if (!action.busy) close() },
        title = { Text(if (deleting) "Delete account" else "Recovery code") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (code.isNotEmpty()) {
                    Text("Save this code somewhere private. It is needed to reset your password.")
                    Text(code, fontWeight = FontWeight.Bold)
                } else {
                    if (deleting) {
                        Text("This permanently deletes your account, posts, and replies.")
                        Input("Type $name to confirm", confirm, { confirm = it }, 24)
                    } else Text("Generating a code replaces any previous recovery code.")
                    Input("Password", password, { password = it }, 128, type = KeyboardType.Password)
                }
                Failure(action.error)
            }
        },
        confirmButton = {
            Button({
                action.run {
                    when {
                        deleting -> {
                            model.api.request("account", "DELETE", json("password" to password, "confirm" to confirm))
                            model.signOut()
                        }
                        code.isNotEmpty() -> {
                            clipboard.setClipEntry(ClipEntry(android.content.ClipData.newPlainText("Tidderly recovery code", code).apply {
                                description.extras = android.os.PersistableBundle().apply {
                                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                                }
                            }))
                            close()
                        }
                        else -> {
                            code = model.api.request("account/recovery", "POST", json("password" to password)).getString("code")
                            password = ""
                        }
                    }
                }
            }, enabled = !action.busy && (code.isNotEmpty() || password.isNotEmpty() && (!deleting || confirm == name))) {
                Text(if (deleting) "Delete permanently" else if (code.isEmpty()) "Generate" else "Copy code")
            }
        },
        dismissButton = { TextButton(close, enabled = !action.busy) { Text(if (code.isEmpty()) "Cancel" else "Done") } },
    )
}

private fun profileUrl(name: String) = "https://tidderly-web.vercel.app/#profile/$name"

private fun shareProfile(context: Context, name: String) {
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, profileUrl(name))
    }, "Share profile"))
}

private suspend fun loadPhoto(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw ApiFailure(0, "Choose a valid image.")
    val largest = maxOf(bounds.outWidth, bounds.outHeight)
    val options = BitmapFactory.Options().apply {
        inSampleSize = Integer.highestOneBit((largest / 360).coerceAtLeast(1))
    }
    val scaled = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        ?: throw ApiFailure(0, "Could not read this photo.")
    val ratio = minOf(1f, 320f / maxOf(scaled.width, scaled.height))
    val photo = Bitmap.createScaledBitmap(scaled,
        (scaled.width * ratio).toInt().coerceAtLeast(1), (scaled.height * ratio).toInt().coerceAtLeast(1), true)
    val buffer = ByteArrayOutputStream()
    photo.compress(Bitmap.CompressFormat.JPEG, 78, buffer)
    if (buffer.size() > 73_000) {
        buffer.reset()
        photo.compress(Bitmap.CompressFormat.JPEG, 58, buffer)
    }
    if (buffer.size() > 73_000) throw ApiFailure(0, "Choose a smaller profile photo.")
    "data:image/jpeg;base64," + Base64.encodeToString(buffer.toByteArray(), Base64.NO_WRAP)
}
