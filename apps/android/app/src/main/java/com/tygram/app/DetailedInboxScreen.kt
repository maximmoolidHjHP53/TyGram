package com.tygram.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tygram.app.data.NotificationRow
import com.tygram.app.data.ProfileRow
import com.tygram.app.data.SupabaseRemoteClient
import com.tygram.app.data.TyGramRepository

@Composable
fun DetailedInboxScreen(
    repo: TyGramRepository,
    onOpenUser: (String) -> Unit,
    onOpenThreadId: (String) -> Unit
) {
    val uid = repo.currentUser.value.id
    var followers by remember { mutableStateOf<List<ProfileRow>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(tick) {
        loading = true
        repo.reloadNotifications()
        val token = repo.supabaseAccessToken.value
        followers = SupabaseRemoteClient.fetchFollowersFlat(uid, token)
        SupabaseRemoteClient.markAllNotificationsRead(uid, token)
        loading = false
    }

    val notifs = repo.notifications
    val follows = notifs.filter { it.type == "follow" }
    val likes = notifs.filter { it.type == "like" }
    val replies = notifs.filter { it.type == "reply" }
    val reposts = notifs.filter { it.type == "repost" || it.type == "quote" }
    val mentions = notifs.filter { it.type == "mention" }

    LazyColumn(Modifier.fillMaxSize().background(Color.Black)) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Activity",
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = { tick++ }) { Text(if (loading) "Loading" else "Refresh") }
            }
        }

        item { Inbox2SectionTitle("Follow back (${followers.size})") }
        if (followers.isEmpty()) {
            item { Inbox2Hint(if (loading) "Loading..." else "No one follows you yet") }
        }
        items(followers, key = { it.id }) { p ->
            Inbox2FollowerRow(
                p = p,
                followingBack = p.id in repo.followingUserIds,
                onToggle = { repo.toggleFollow(p.id) },
                onOpen = { onOpenUser(p.id) }
            )
        }

        inbox2Section("Follows", follows, onOpenUser, onOpenThreadId)
        inbox2Section("Likes", likes, onOpenUser, onOpenThreadId)
        inbox2Section("Replies", replies, onOpenUser, onOpenThreadId)
        inbox2Section("Reposts and quotes", reposts, onOpenUser, onOpenThreadId)
        inbox2Section("Mentions", mentions, onOpenUser, onOpenThreadId)
    }
}

private fun LazyListScope.inbox2Section(
    title: String,
    list: List<NotificationRow>,
    onOpenUser: (String) -> Unit,
    onOpenThreadId: (String) -> Unit
) {
    item { Inbox2SectionTitle("$title (${list.size})") }
    if (list.isEmpty()) item { Inbox2Hint("Nothing yet") }
    items(list, key = { it.id }) { n ->
        Inbox2NotifRow(n, onOpenUser, onOpenThreadId)
    }
}

@Composable
private fun Inbox2SectionTitle(text: String) {
    Text(
        text,
        color = Color.White,
        fontSize = 17.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 6.dp)
    )
}

@Composable
private fun Inbox2Hint(text: String) {
    Text(
        text,
        color = Color(0xFF71767B),
        fontSize = 14.sp,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
    )
}

private fun inbox2NotifText(type: String): String = when (type) {
    "like" -> "liked your post"
    "reply" -> "replied to your post"
    "repost" -> "reposted your post"
    "quote" -> "quoted your post"
    "follow" -> "followed you"
    "mention" -> "mentioned you"
    else -> type
}

@Composable
private fun Inbox2NotifRow(
    n: NotificationRow,
    onOpenUser: (String) -> Unit,
    onOpenThreadId: (String) -> Unit
) {
    val bg = if (n.isRead) Color.Black else Color(0xFF0B1A2A)
    Row(
        Modifier
            .fillMaxWidth()
            .background(bg)
            .clickable {
                val tid = n.threadId
                if (tid != null) onOpenThreadId(tid) else onOpenUser(n.actor.id)
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top
    ) {
        CircleAvatar(
            initial = n.actor.displayName.take(1).uppercase().ifBlank { "?" },
            sizeDp = 36,
            bgColor = Color(0xFF2F3336),
            avatarUrl = n.actor.avatarUrl,
            onClick = { onOpenUser(n.actor.id) }
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "${n.actor.displayName} ${inbox2NotifText(n.type)}",
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text("@${n.actor.username} · ${n.timeAgo}", color = Color(0xFF71767B), fontSize = 13.sp)
            if (n.snippet.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(n.snippet.take(160), color = Color(0xFFB0B3B8), fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun Inbox2FollowerRow(
    p: ProfileRow,
    followingBack: Boolean,
    onToggle: () -> Unit,
    onOpen: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircleAvatar(
            initial = p.displayName.take(1).uppercase().ifBlank { "?" },
            sizeDp = 40,
            bgColor = Color(0xFF1D9BF0),
            avatarUrl = p.avatarUrl,
            onClick = onOpen
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).clickable { onOpen() }) {
            Text(p.displayName, color = Color.White, fontWeight = FontWeight.SemiBold)
            Text("@${p.username}", color = Color(0xFF71767B), fontSize = 13.sp)
        }
        if (followingBack) {
            OutlinedButton(onClick = onToggle) { Text("Following") }
        } else {
            Button(onClick = onToggle) { Text("Follow back") }
        }
    }
}
