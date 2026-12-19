package com.itzhaydar.tidderly

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal fun JSONObject.flag(name: String) = optBoolean(name) || optInt(name) != 0

@Composable
internal fun Panel(
    padding: Dp = 13.dp,
    accent: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(), shape = CardShape,
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, Edge),
    ) {
        Box {
            if (accent != null) {
                Box(Modifier.matchParentSize()) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(accent))
                }
            }
            Column(Modifier.fillMaxWidth().padding(padding),
                verticalArrangement = Arrangement.spacedBy(7.dp), content = content)
        }
    }
}

@Composable
internal fun Feed(model: TidderlyModel, revision: Int, go: (String) -> Unit, reload: () -> Unit) {
    var following by rememberSaveable { mutableStateOf(false) }
    WelcomeHero { go("communities") }
    Row(
        Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FeedTab("For you", !following) { following = false }
            FeedTab("Following", following) { following = true }
        }
        OutlinedButton({ go("create") }, shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, Edge),
            colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(containerColor = Color.White),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
            LineIcon(Symbol.Plus, LinkGreen, 16.dp)
            Text("New post", Modifier.padding(start = 5.dp), fontWeight = FontWeight.Bold)
        }
    }
    val query = if (following) mapOf("feed" to "following") else emptyMap()
    Paged(model, "posts", query, revision,
        if (following) "Your following feed is quiet" else "Start the conversation",
        afterFirst = { MingleEntry { go("mingle") } }) { post -> PostCard(model, post, go, reload) }
}

@Composable
private fun FeedTab(label: String, active: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(9.dp)
    Box(Modifier.clip(shape).background(if (active) Tint else Color.Transparent)
        .clickable(role = androidx.compose.ui.semantics.Role.Tab, onClick = onClick)
        .heightIn(min = 40.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
        Text(label, color = if (active) LinkGreen else Muted, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Paged(
    model: TidderlyModel, path: String, query: Map<String, String>, revision: Int, empty: String,
    afterFirst: (@Composable () -> Unit)? = null,
    item: @Composable (JSONObject) -> Unit,
) {
    var items by remember(path, query) { mutableStateOf<List<JSONObject>?>(null) }
    var next by remember(path, query) { mutableStateOf<Int?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var issue by remember { mutableStateOf("") }
    val action = rememberAction(model)
    LaunchedEffect(path, query, revision, retry) {
        issue = ""
        try {
            val data = model.api.request(path, query = query)
            items = data.optJSONArray("items").objects()
            next = if (data.isNull("next")) null else data.getInt("next")
        } catch (failure: ApiFailure) {
            if (failure.status == 401) model.signOut() else issue = failure.message.orEmpty()
        }
    }
    val loaded = items
    if (issue.isNotEmpty()) {
        Failure(issue)
        OutlinedButton({ retry++ }) { Text("Try again") }
    } else if (loaded == null) {
        androidx.compose.material3.CircularProgressIndicator()
    }
    if (loaded != null) {
        if (loaded.isEmpty()) {
            afterFirst?.invoke()
            Panel { Text(empty, color = Muted, fontWeight = FontWeight.SemiBold) }
        }
        loaded.forEachIndexed { index, value ->
            androidx.compose.runtime.key(value.optString("id")) { item(value) }
            if (index == 0) afterFirst?.invoke()
        }
        val offset = next
        if (offset != null) {
            OutlinedButton({
                action.run {
                    val page = model.api.request(path, query = query + ("offset" to offset.toString()))
                    items = ((items ?: emptyList()) + page.optJSONArray("items").objects())
                        .distinctBy { it.optString("id") }
                    next = if (page.isNull("next")) null else page.getInt("next")
                }
            }, enabled = !action.busy) { Text(if (action.busy) "Loading…" else "Load more") }
        }
        Failure(action.error)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PostCard(model: TidderlyModel, post: JSONObject, go: (String) -> Unit, reload: () -> Unit, full: Boolean = false) {
    val id = post.getString("id")
    val author = post.getString("author")
    val action = rememberAction(model)
    val voted = post.flag("voted")
    val replies = post.optInt("replies")
    Panel {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)) {
            Row(Modifier.clip(RoundedCornerShape(5.dp)).clickable { go("community/" + post.getString("community_slug")) },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CommunityMark(post.optString("theme"))
                Text(post.getString("community_name"), color = LinkGreen, fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelLarge)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                LinkText("@$author", { go("profile/$author") })
                Text("· " + time(post.optLong("created_at")), color = Muted, style = MaterialTheme.typography.labelLarge)
            }
        }
        Text(
            post.getString("title"),
            if (full) Modifier else Modifier.fillMaxWidth().clickable { go("post/$id") },
            style = if (full) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
        )
        Text(post.getString("body"), color = Muted, maxLines = if (full) Int.MAX_VALUE else 4,
            overflow = TextOverflow.Ellipsis)
        FlowRow(Modifier.padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill(post.optInt("votes").toString(), Symbol.Up, {
                action.run {
                    model.api.request("posts/$id/vote", if (voted) "DELETE" else "PUT")
                    reload()
                }
            }, selected = voted, enabled = !action.busy)
            Pill("$replies " + if (replies == 1) "reply" else "replies", Symbol.Chat,
                if (full) null else { { go("post/$id") } })
        }
        Failure(action.error)
    }
}

@Composable
internal fun Communities(model: TidderlyModel, revision: Int, go: (String) -> Unit, reload: () -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    Heading("Communities", "Find a place to talk about the things you love.")
    OutlinedButton({ go("suggestions") }) { Text("Community suggestions") }
    Input("Search communities", search, { search = it }, max = 80, placeholder = "Search communities", leadingIcon = { LineIcon(Symbol.Search, Muted, 18.dp) })
    Load(model, revision, request = { model.api.request("communities") }) { result ->
        val communities = result.optJSONArray("communities").objects().filter {
            it.optString("name").contains(search.trim(), true) || it.optString("description").contains(search.trim(), true)
        }
        if (communities.isEmpty()) Text("No communities found.", color = Muted)
        communities.forEach { community ->
            androidx.compose.runtime.key(community.optString("slug")) { CommunityCard(model, community, go, reload) }
        }
    }
}

@Composable
private fun CommunityCard(model: TidderlyModel, community: JSONObject, go: (String) -> Unit, reload: () -> Unit, detail: Boolean = false) {
    val slug = community.optString("slug")
    val joined = community.flag("joined")
    val action = rememberAction(model)
    val members = community.optInt("members")
    val count = "$members " + if (members == 1) "member" else "members"
    Panel {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            CommunityMark(community.optString("theme"), 35.dp)
            if (!detail) Text(count, color = Muted, style = MaterialTheme.typography.labelMedium)
        }
        Text(community.getString("name"), if (detail) Modifier else Modifier.clickable { go("community/$slug") },
            style = if (detail) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge)
        Text(community.optString("description"), color = Muted)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({
                action.run {
                    model.api.request("communities/$slug/membership", if (joined) "DELETE" else "PUT")
                    reload()
                }
            }, Modifier.semantics { contentDescription = (if (joined) "Leave " else "Join ") + community.optString("name") },
                enabled = !action.busy, shape = RoundedCornerShape(9.dp)) { Text(if (joined) "Joined" else "Join") }
            if (detail && joined) Button({ go("create/$slug") }, shape = RoundedCornerShape(9.dp)) { Text("Create post") }
            if (detail) Text(count, color = Muted, style = MaterialTheme.typography.labelMedium)
        }
        Failure(action.error)
    }
}

@Composable
internal fun CommunityPage(model: TidderlyModel, slug: String, revision: Int, go: (String) -> Unit, reload: () -> Unit) {
    LinkText("← All communities", { go("communities") })
    Load(model, slug, revision, request = { model.api.request("communities/$slug") }) { result ->
        val community = result.getJSONObject("community")
        CommunityCard(model, community, go, reload, detail = true)
        Paged(model, "posts", mapOf("community" to slug), revision, "No posts in this community yet.") {
            PostCard(model, it, go, reload)
        }
    }
}

@Composable
internal fun Suggestions(model: TidderlyModel, revision: Int, go: (String) -> Unit, reload: () -> Unit) {
    val action = rememberAction(model)
    var name by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    LinkText("← All communities", { go("communities") })
    Heading("Community suggestions", "A suggestion becomes a community when 10 different people upvote it.")
    Panel {
        Text("Suggest a community", fontWeight = FontWeight.Bold)
        Input("Name", name, { name = it }, 45)
        Input("What’s it about?", description, { description = it }, 260, multiline = true)
        Button({
            action.run {
                model.api.request("suggestions", "POST", json("name" to name, "description" to description))
                name = ""
                description = ""
                reload()
            }
        }, enabled = !action.busy && name.trim().length >= 3 && description.trim().length >= 10) { Text("Submit suggestion") }
        Failure(action.error)
    }
    Load(model, revision, request = { model.api.request("suggestions") }) { result ->
        result.optJSONArray("suggestions").objects().forEach { suggestion ->
            val slug = suggestion.getString("slug")
            androidx.compose.runtime.key(slug) {
                val vote = rememberAction(model)
                Panel {
                    Text(suggestion.getString("name"), fontWeight = FontWeight.Bold)
                    Text(suggestion.getString("description"), color = Muted)
                    if (suggestion.flag("created")) {
                        TextButton({ go("community/$slug") }) { Text("Open community") }
                    } else {
                        val voted = suggestion.flag("voted")
                        OutlinedButton({
                            vote.run {
                                model.api.request("suggestions/$slug/vote", "PUT")
                                reload()
                            }
                        }, enabled = !voted && !vote.busy) {
                            Text((if (voted) "Upvoted" else "Upvote") + " · ${suggestion.optInt("votes")}/10")
                        }
                        Failure(vote.error)
                    }
                }
            }
        }
    }
}

@Composable
internal fun CreatePost(model: TidderlyModel, initial: String, go: (String) -> Unit, reload: () -> Unit) {
    Heading("Create a post", "Start a conversation in a community.")
    var community by rememberSaveable { mutableStateOf(initial) }
    var title by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    val action = rememberAction(model)
    Load(model, request = { model.api.request("communities") }) { result ->
        val joined = result.optJSONArray("communities").objects().filter { it.flag("joined") }
        if (joined.isEmpty()) {
            Text("Join a community before posting.", color = Muted)
            Button({ go("communities") }) { Text("Browse communities") }
        } else {
            val choices = joined.map { it.getString("slug") to it.getString("name") }
            Panel {
                val selected = community.takeIf { selected -> choices.any { it.first == selected } }
                    ?: choices.first().first
                Picker("Community", choices, selected, { community = it })
                Input("Title", title, { title = it }, 120)
                Input("Post", body, { body = it }, 3000, multiline = true)
                Button({
                    action.run {
                        val posted = model.api.request("posts", "POST", json("community" to selected, "title" to title, "body" to body))
                        title = ""
                        body = ""
                        reload()
                        go("post/" + posted.getString("id"))
                    }
                }, enabled = !action.busy && title.isNotBlank() && body.isNotBlank()) { Text("Publish post") }
                Failure(action.error)
            }
        }
    }
}

@Composable
internal fun PostPage(model: TidderlyModel, id: String, revision: Int, go: (String) -> Unit, reload: () -> Unit, back: () -> Unit) {
    val user = model.user ?: return
    val action = rememberAction(model)
    var reply by rememberSaveable { mutableStateOf("") }
    var editor by remember { mutableStateOf<ContentEditor?>(null) }
    Load(model, id, revision, request = { model.api.request("posts/$id") }) { data ->
        val post = data.getJSONObject("post")
        PostCard(model, post, go, reload, full = true)
        if (post.optString("author") == user.optString("username")) {
            TextButton({ editor = ContentEditor("posts/$id", post.getString("title"), post.getString("body")) }) { Text("Edit or delete post") }
        }
        Panel {
            Text("Replies", style = MaterialTheme.typography.titleLarge)
            when {
                user.optString("bio").isBlank() -> {
                    Text("Add a bio to your profile before replying.", color = Muted)
                    LinkText("Edit profile", { go("account") })
                }
                else -> {
                    Input("Write a reply", reply, { reply = it }, 1000, multiline = true)
                    Button({
                        action.run {
                            model.api.request("posts/$id/replies", "POST", json("body" to reply))
                            reply = ""
                            reload()
                        }
                    }, enabled = !action.busy && reply.isNotBlank()) { Text("Send reply") }
                    Failure(action.error)
                }
            }
            Paged(model, "posts/$id/replies", emptyMap(), revision, "No replies yet.") { item ->
                val author = item.getString("author")
                HorizontalDivider(color = Edge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    LinkText("@$author", { go("profile/$author") })
                    Text("· " + time(item.optLong("created_at")), color = Muted, style = MaterialTheme.typography.labelMedium)
                }
                Text(item.getString("body"), color = Muted)
                if (author == user.optString("username")) {
                    TextButton({ editor = ContentEditor("posts/$id/replies/" + item.getString("id"), null, item.getString("body")) }) {
                        Text("Edit or delete reply")
                    }
                }
            }
        }
    }
    editor?.let { current ->
        EditContent(model, current, close = { editor = null }) { deleted ->
            editor = null
            reload()
            if (deleted && current.title != null) back()
        }
    }
}

private data class ContentEditor(val path: String, val title: String?, val body: String)

@Composable
private fun EditContent(model: TidderlyModel, current: ContentEditor, close: () -> Unit, saved: (Boolean) -> Unit) {
    var title by remember { mutableStateOf(current.title.orEmpty()) }
    var body by remember { mutableStateOf(current.body) }
    var deleting by remember { mutableStateOf(false) }
    val action = rememberAction(model)
    val target = if (current.title == null) "reply" else "post"
    AlertDialog(
        onDismissRequest = { if (!action.busy) close() },
        title = { Text(if (deleting) "Delete $target?" else "Edit $target") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (deleting) Text("This action is permanent.") else {
                    if (current.title != null) Input("Title", title, { title = it }, 120)
                    Input(if (current.title == null) "Reply" else "Post", body, { body = it },
                        if (current.title == null) 1000 else 3000, multiline = true)
                    TextButton({ deleting = true }, enabled = !action.busy) { Text("Delete $target") }
                }
                Failure(action.error)
            }
        },
        confirmButton = {
            Button({
                action.run {
                    if (deleting) model.api.request(current.path, "DELETE")
                    else model.api.request(current.path, "PATCH", json("title" to title, "body" to body))
                    saved(deleting)
                }
            }, enabled = !action.busy && (deleting || body.isNotBlank() && (current.title == null || title.isNotBlank()))) {
                Text(if (deleting) "Delete permanently" else "Save")
            }
        },
        dismissButton = { TextButton(close, enabled = !action.busy) { Text("Cancel") } },
    )
}

private fun time(seconds: Long): String =
    DateTimeFormatter.ofPattern("MMM d").withZone(ZoneId.systemDefault()).format(Instant.ofEpochSecond(seconds))
