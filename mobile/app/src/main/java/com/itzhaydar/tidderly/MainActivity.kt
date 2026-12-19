package com.itzhaydar.tidderly

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Typography
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

internal val Ink = Color(0xFF182923)
internal val Muted = Color(0xFF53655A)
internal val Green = Color(0xFF1B614B)
internal val Tint = Color(0xFFE9F1E7)
internal val LinkGreen = Color(0xFF19503E)
internal val PageColor = Color(0xFFF5F7F0)
internal val Edge = Color(0xFFDCE5D9)
internal val CardShape = RoundedCornerShape(15.dp)
private val webTypography = Typography().let {
    it.copy(
        headlineMedium = it.headlineMedium.copy(fontSize = 29.sp, lineHeight = 33.sp, letterSpacing = (-0.045).em, fontWeight = FontWeight.Bold),
        titleLarge = it.titleLarge.copy(fontSize = 20.sp, lineHeight = 24.sp, letterSpacing = (-0.04).em, fontWeight = FontWeight.Bold),
        titleMedium = it.titleMedium.copy(fontWeight = FontWeight.Bold),
        bodyLarge = it.bodyLarge.copy(fontSize = 15.sp, lineHeight = 22.sp, letterSpacing = 0.sp),
        bodyMedium = it.bodyMedium.copy(fontSize = 14.sp, lineHeight = 21.sp, letterSpacing = 0.sp),
        labelLarge = it.labelLarge.copy(fontSize = 13.sp, letterSpacing = 0.sp),
    )
}
private val palette = lightColorScheme(
    primary = Green, onPrimary = Color.White, secondaryContainer = Tint, onSecondaryContainer = Green,
    background = PageColor, onBackground = Ink, surface = Color.White, onSurface = Ink,
    surfaceVariant = Tint, onSurfaceVariant = Muted, outline = Color(0xFF75867A), outlineVariant = Edge,
)

class MainActivity : ComponentActivity() {
    private val model by viewModels<TidderlyModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.light(
            android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT,
        ))
        if (savedInstanceState == null) model.openLink(intent)
        setContent { MaterialTheme(colorScheme = palette, typography = webTypography) { Tidderly(model) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        model.openLink(intent)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) model.mingle.reset()
    }
}

internal class TidderlyModel(application: Application) : AndroidViewModel(application) {
    val api = TidderlyApi(application)
    val mingle = Mingle(application, api, viewModelScope)
    var user by mutableStateOf<JSONObject?>(null)
        private set
    var checking by mutableStateOf(true)
        private set
    var startupError by mutableStateOf("")
        private set
    var link by mutableStateOf<String?>(null)

    init { checkSession() }

    fun checkSession() {
        checking = true
        startupError = ""
        viewModelScope.launch {
            try {
                user = if (api.hasSession()) api.request("session").optJSONObject("user") else null
            } catch (error: ApiFailure) {
                startupError = error.message.orEmpty()
            } finally {
                checking = false
            }
        }
    }

    fun signIn(updated: JSONObject?) { user = updated }
    fun signOut() {
        mingle.reset()
        user = null
    }

    fun openLink(intent: Intent) {
        val uri = intent.data ?: return
        if (intent.action != Intent.ACTION_VIEW || uri.scheme != "https" ||
            uri.host != "tidderly-web.vercel.app" || uri.userInfo != null ||
            (uri.port != -1 && uri.port != 443)) return
        val fragment = uri.fragment ?: return
        if (fragment.matches(Regex("profile/[a-z0-9_]{3,24}|community/[a-z0-9-]+|post/[a-f0-9-]+"))) link = fragment
    }

    override fun onCleared() {
        mingle.dispose()
        super.onCleared()
    }
}

private enum class Tab(val route: String, val title: String, val symbol: Symbol) {
    HOME("home", "Home", Symbol.Home), COMMUNITIES("communities", "Communities", Symbol.Explore),
    CREATE("create", "Create", Symbol.Plus), MINGLE("mingle", "Mingle", Symbol.Mic),
    ACCOUNT("account", "Account", Symbol.Profile)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Tidderly(model: TidderlyModel) {
    val user = model.user
    if (model.checking) {
        Scaffold { padding -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        } }
        return
    }
    if (model.startupError.isNotEmpty()) {
        Scaffold { padding -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Brand()
                Failure(model.startupError)
                Button(model::checkSession) { Text("Try again") }
            }
        } }
        return
    }
    if (user == null) {
        AuthScreen(model)
        return
    }
    var routes by rememberSaveable(user.getString("username")) { mutableStateOf(arrayListOf(Tab.HOME.route)) }
    var revision by remember { mutableIntStateOf(0) }
    val route = routes.last()
    val section = route.substringBefore('/')
    val id = route.substringAfter('/', "")
    val tab = Tab.entries.firstOrNull { it.route == section }
    fun navigate(next: String) {
        if (next == route) return
        if (route == Tab.MINGLE.route) model.mingle.reset()
        routes = ArrayList(routes + next)
    }
    fun back() {
        if (routes.size > 1) routes = ArrayList(routes.dropLast(1))
        if (route == Tab.MINGLE.route) model.mingle.reset()
    }
    LaunchedEffect(model.link) {
        model.link?.let { navigate(it) }
        model.link = null
    }
    BackHandler(routes.size > 1) { back() }
    Scaffold(
        containerColor = PageColor,
        topBar = {
            Column {
                TopAppBar(
                    title = { Brand { navigate("home") } },
                    navigationIcon = {
                        if (tab == null && routes.size > 1) IconButton(onClick = { back() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                        }
                    },
                    actions = {
                        IconButton(onClick = { navigate("account") },
                            modifier = Modifier.semantics {
                                contentDescription = "Open account"
                            }) {
                            Avatar(user.optString("avatar"), user.optString("gender"), size = 36.dp)
                        }
                    },
                    expandedHeight = 54.dp,
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                )
                HorizontalDivider(color = Edge)
            }
        },
        bottomBar = {
            Column(Modifier.background(Color.White)) {
                HorizontalDivider(color = Edge)
                BoxWithConstraints(Modifier.fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))) {
                    val labelSize = if (maxWidth < 350.dp) 9.sp else 10.sp
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
                        Tab.entries.forEach { item ->
                            val active = item == tab ||
                                item == Tab.COMMUNITIES && section in setOf("suggestions", "community") ||
                                item == Tab.ACCOUNT && section == "profile" && id == user.optString("username")
                            val color = if (active) LinkGreen else Muted
                            Column(
                                Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                                    .background(if (active) SelectedTint else Color.Transparent)
                                    .semantics { selected = active }
                                    .clickable(role = Role.Tab) {
                                        if (route != item.route) {
                                            if (route == Tab.MINGLE.route) model.mingle.reset()
                                            routes = if (item == Tab.HOME) arrayListOf(Tab.HOME.route)
                                                else arrayListOf(Tab.HOME.route, item.route)
                                        }
                                    }.heightIn(min = 48.dp).padding(vertical = 5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                LineIcon(item.symbol, color, 19.dp)
                                Text(item.title, color = color, fontSize = labelSize, lineHeight = labelSize * 1.12f,
                                    fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        },
    ) { insets ->
        Box(Modifier.fillMaxSize().padding(insets).imePadding(), contentAlignment = Alignment.TopCenter) {
            androidx.compose.runtime.key(route) {
                Page {
                    val reload: () -> Unit = { revision++ }
                    when (section) {
                        "home" -> Feed(model, revision, ::navigate, reload)
                        "communities" -> Communities(model, revision, ::navigate, reload)
                        "community" -> CommunityPage(model, id, revision, ::navigate, reload)
                        "suggestions" -> Suggestions(model, revision, ::navigate, reload)
                        "create" -> CreatePost(model, id, ::navigate, reload)
                        "post" -> PostPage(model, id, revision, ::navigate, reload, ::back)
                        "mingle" -> MingleScreen(model, user) { navigate("account") }
                        "account" -> AccountScreen(model, user, ::navigate)
                        "profile" -> ProfileScreen(model, id, revision, ::navigate)
                    }
                }
            }
        }
    }
}

@Composable
internal fun Brand(onClick: (() -> Unit)? = null) {
    val action = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
    Row(action, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Image(painterResource(R.drawable.tidderly_mark), null, Modifier.size(32.dp))
        Text("Tidderly", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = Ink, letterSpacing = (-0.055).em)
    }
}

@Composable
internal fun Page(maxWidth: androidx.compose.ui.unit.Dp = 640.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.widthIn(max = maxWidth).fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content,
    )
}

@Composable
internal fun Heading(title: String, subtitle: String = "") {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Ink)
        if (subtitle.isNotEmpty()) Text(subtitle, color = Muted)
    }
}

@Composable
internal fun Failure(message: String) {
    if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun Input(
    label: String, value: String, change: (String) -> Unit, max: Int = 1000,
    multiline: Boolean = false, type: KeyboardType = KeyboardType.Text,
    placeholder: String = "", leadingIcon: (@Composable () -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (leadingIcon == null) Text(label, color = Ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        OutlinedTextField(
            value, { change(it.take(max)) }, Modifier.fillMaxWidth().semantics { contentDescription = label },
            placeholder = if (placeholder.isEmpty()) null else { { Text(placeholder) } },
            leadingIcon = leadingIcon,
            singleLine = !multiline, minLines = if (multiline) 3 else 1,
            shape = RoundedCornerShape(9.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Color(0xFFF8FAF7),
                focusedContainerColor = Color(0xFFF8FAF7), unfocusedBorderColor = Edge),
            visualTransformation = if (type == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = type),
        )
    }
}

@Composable
private fun AuthScreen(model: TidderlyModel) {
    var form by rememberSaveable { mutableStateOf("signin") }
    var username by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    val action = rememberAction()
    val signup = form == "signup"
    val recovering = form == "recover"
    val title = when (form) { "signup" -> "Create your account"; "recover" -> "Reset your password"; else -> "Sign in" }
    fun change(next: String) {
        form = next
        password = ""
        code = ""
        message = ""
        action.error = ""
    }
    Scaffold(containerColor = PageColor) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding(), contentAlignment = Alignment.TopCenter) {
            Page(maxWidth = 440.dp) {
                Spacer(Modifier.height(12.dp))
                Brand()
                if (!recovering) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("Find your people.", style = MaterialTheme.typography.headlineMedium)
                        Text("Join the conversation.", color = Green, style = MaterialTheme.typography.headlineMedium)
                        Text("Explore your interests and get to know the people who share them.", color = Muted)
                    }
                }
                Panel(padding = 16.dp) {
                Heading(if (form == "signin") "Welcome back" else title,
                    if (recovering) "Use the recovery code saved from your account." else "")
                Input("Username", username, { username = it }, max = 24)
                if (signup) Input("Email", email, { email = it }, max = 254, type = KeyboardType.Email)
                if (recovering) Input("Recovery code", code, { code = it }, max = 80)
                Input(if (recovering) "New password" else "Password", password, { password = it }, max = 128, type = KeyboardType.Password)
                if (signup || recovering) Text("Use at least 12 characters.", color = Muted)
                Failure(action.error)
                if (message.isNotEmpty()) Text(message, color = Green)
                Button(
                    onClick = {
                        action.run {
                            when {
                                recovering -> {
                                    model.api.request("recover", "POST", json("username" to username, "code" to code, "newPassword" to password))
                                    change("signin")
                                    message = "Password reset. Sign in with your new password."
                                }
                                else -> {
                                    val fields = json("username" to username, "password" to password)
                                    if (signup) fields.put("email", email)
                                    val result = model.api.request(form, "POST", fields)
                                    password = ""
                                    model.signIn(result.getJSONObject("user"))
                                }
                            }
                        }
                    },
                    enabled = !action.busy && username.isNotBlank() && password.isNotEmpty() &&
                        (!signup || email.isNotBlank()) && (!recovering || code.isNotBlank()),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (action.busy) "Please wait…" else title) }
                if (!recovering && !signup) {
                    OutlinedButton({ change("signup") }, Modifier.fillMaxWidth(), enabled = !action.busy) { Text("Create account") }
                    TextButton({ change("recover") }, enabled = !action.busy) { Text("Reset with a recovery code") }
                } else {
                    TextButton({ change("signin") }, enabled = !action.busy) { Text("Back to sign in") }
                }
                }
            }
        }
    }
}

internal class Action(private val scope: kotlinx.coroutines.CoroutineScope, private val onExpired: () -> Unit) {
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf("")

    fun run(operation: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = ""
        scope.launch {
            try {
                operation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: ApiFailure) {
                if (failure.status == 401) onExpired()
                error = failure.message.orEmpty()
            } catch (_: Exception) {
                error = "Something went wrong. Try again."
            } finally {
                busy = false
            }
        }
    }
}

@Composable
internal fun rememberAction(model: TidderlyModel? = null): Action {
    val scope = rememberCoroutineScope()
    return remember(scope, model) { Action(scope) { model?.signOut() } }
}

@Composable
internal fun Load(model: TidderlyModel, vararg keys: Any?, request: suspend () -> JSONObject, content: @Composable (JSONObject) -> Unit) {
    var result by remember { mutableStateOf<JSONObject?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(*keys, retry) {
        error = ""
        try {
            result = request()
        } catch (failure: ApiFailure) {
            if (failure.status == 401) model.signOut()
            else error = failure.message.orEmpty()
        }
    }
    if (error.isNotEmpty()) {
        Failure(error)
        OutlinedButton({ retry++ }) { Text("Try again") }
    }
    val value = result
    if (value != null) content(value)
    else if (error.isEmpty()) CircularProgressIndicator(Modifier.size(30.dp))
}
