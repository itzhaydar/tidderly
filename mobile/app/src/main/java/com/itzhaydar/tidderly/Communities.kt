package com.itzhaydar.tidderly

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.FilterChip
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
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(), shape = CardShape,
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, Edge),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
internal fun Feed(model: TidderlyModel, revision: Int, go: (String) -> Unit, reload: () -> Unit) {
    var following by rememberSaveable { mutableStateOf(false) }
    Heading("Home", "See what your communities are talking about.")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!following, { following = false }, { Text("For you") })
        FilterChip(following, { following = true }, { Text("Following") })
    }
    val query = if (following) mapOf("feed" to "following") else emptyMap()
    Paged(model, "posts", query, revision, "No posts yet.") { post ->
        PostCard(model, post, go, reload)
    }
}

@Composable
private fun Paged(
    model: TidderlyModel, path: String, query: Map<String, String>, revision: Int, empty: String,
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
        if (loaded.isEmpty()) Text(empty, color = Muted)
        loaded.forEach { value -> androidx.compose.runtime.key(value.optString("id")) { item(value) } }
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

@Composable
private fun PostCard(model: TidderlyModel, post: JSONObject, go: (String) -> Unit, reload: () -> Unit, full: Boolean = false) {
    val id = post.getString("id")
    val author = post.getString("author")
    val action = rememberAction(model)
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ go("community/" + post.getString("community_slug")) }) { Text(post.getString("community_name")) }
            Text(time(post.optLong("created_at")), style = MaterialTheme.typography.labelMedium, color = Muted)
        }
        Column(
            if (full) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().clickable { go("post/$id") },
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(post.getString("title"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
            Text(post.getString("body"), maxLines = if (full) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis)
        }
        TextButton({ go("profile/$author") }) { Text("@$author") }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            val voted = post.flag("voted")
            FilterChip(voted, {
                action.run {
                    model.api.request("posts/$id/vote", if (voted) "DELETE" else "PUT")
                    reload()
                }
            }, { Text("↑ ${post.optInt("votes")}") }, enabled = !action.busy)
            TextButton({ go("post/$id") }, enabled = !full) { Text("${post.optInt("replies")} replies") }
        }
        Failure(action.error)
    }
}

@Composable
internal fun Communities(model: TidderlyModel, revision: Int, go: (String) -> Unit, reload: () -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    Heading("Communities", "Find a space for what you care about.")
    Input("Search communities", search, { search = it }, max = 80)
    OutlinedButton({ go("suggestions") }) { Text("Community suggestions") }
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
private fun CommunityCard(model: TidderlyModel, community: JSONObject, go: (String) -> Unit, reload: () -> Unit) {
    val slug = community.optString("slug")
    val joined = community.flag("joined")
    val action = rememberAction(model)
    Panel {
        Text(
            community.getString("name"), Modifier.clickable { go("community/$slug") },
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
        )
        Text(community.optString("description"), color = Muted)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton({
                action.run {
                    model.api.request("communities/$slug/membership", if (joined) "DELETE" else "PUT")
                    reload()
                }
            }, enabled = !action.busy) { Text(if (joined) "Leave" else "Join") }
            Text("${community.optInt("members")} members", color = Muted, style = MaterialTheme.typography.labelMedium)
        }
        Failure(action.error)
    }
}

@Composable
internal fun CommunityPage(model: TidderlyModel, slug: String, revision: Int, go: (String) -> Unit, reload: () -> Unit) {
    Load(model, slug, revision, request = { model.api.request("communities/$slug") }) { result ->
        val community = result.getJSONObject("community")
        CommunityCard(model, community, go, reload)
        if (community.flag("joined")) Button({ go("create/$slug") }) { Text("Write a post") }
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
    Heading("Community suggestions", "A suggestion becomes a community when it reaches 10 upvotes.")
    Panel {
        Text("Suggest a community", fontWeight = FontWeight.Bold)
        Input("Name", name, { name = it }, 45)
        Input("Description", description, { description = it }, 260, multiline = true)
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
    Heading("Create a post")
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
                Picker("Community", choices, community, { community = it })
                Input("Title", title, { title = it }, 120)
                Input("Post", body, { body = it }, 3000, multiline = true)
                Button({
                    action.run {
                        val posted = model.api.request("posts", "POST", json("community" to community, "title" to title, "body" to body))
                        title = ""
                        body = ""
                        reload()
                        go("post/" + posted.getString("id"))
                    }
                }, enabled = !action.busy && choices.any { it.first == community } && title.isNotBlank() && body.isNotBlank()) { Text("Publish post") }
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
        Heading("Replies")
        if (user.optString("bio").isBlank()) {
            Text("Add a bio to your profile before replying.", color = Muted)
            TextButton({ go("account") }) { Text("Edit profile") }
        } else {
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
        Paged(model, "posts/$id/replies", emptyMap(), revision, "No replies yet.") { item ->
            val author = item.getString("author")
            Panel {
                TextButton({ go("profile/$author") }) { Text("@$author") }
                Text(item.getString("body"))
                Text(time(item.optLong("created_at")), color = Muted, style = MaterialTheme.typography.labelMedium)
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
