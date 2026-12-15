package com.tygram.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tygram.app.data.*

sealed class AppRoute {
    data object MainTabs : AppRoute()
    data class ThreadDetail(val threadId: String) : AppRoute()
    data class UserProfile(val userId: String) : AppRoute()
    data class FollowConnections(val userId: String, val initialTab: Int = 0) : AppRoute()
    data object Settings : AppRoute()
    data object Activity : AppRoute()
    data object BlockedMuted : AppRoute()
    data object Security : AppRoute()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OtherUserProfileScreen(
    profile: ProfileRow,
    isCurrentUser: Boolean,
    isFollowing: Boolean,
    followsYou: Boolean = false,
    userThreads: List<ThreadRowModel>,
    hideLikeCounts: Boolean,
    onToggleFollow: () -> Unit,
    onBlockUser: () -> Unit,
    onEditProfile: () -> Unit,
    onOpenThread: (ThreadRowModel) -> Unit,
    onOpenUser: (String) -> Unit,
    onOpenFollowConnections: (String, Int) -> Unit = { _, _ -> },
    onReplyClick: (ThreadRowModel) -> Unit,
    onToggleLike: (String) -> Unit,
    onToggleRepost: (String) -> Unit,
    onVotePoll: (String, String) -> Unit = { _, _ -> },
    onMoreClick: (ThreadRowModel) -> Unit = {},
    onBack: () -> Unit
) {
    var showBlockDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Color(0xFF000000),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF000000), titleContentColor = Color.White),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painter = painterResource(id = R.drawable.ic_back), contentDescription = "Back", tint = Color.White)
                    }
                },
                title = { Text("@${profile.username}", style = MaterialTheme.typography.titleLarge) },
                actions = {
                    if (!isCurrentUser) {
                        IconButton(onClick = { showBlockDialog = true }) {
                            Icon(painter = painterResource(id = R.drawable.ic_block), contentDescription = "Block", tint = Color(0xFFF4212E))
                        }
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
            item(key = "user_header_${profile.id}") {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(profile.displayName, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                                if (profile.isVerified) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Icon(painter = painterResource(id = R.drawable.ic_verified), contentDescription = "Verified", tint = Color.Unspecified, modifier = Modifier.size(18.dp))
                                }
                            }
                            Text("@${profile.username}", color = Color(0xFF71767B), style = MaterialTheme.typography.bodyLarge)
                        }
                        CircleAvatar(initial = profile.displayName.take(1), sizeDp = 64, bgColor = Color(0xFF1D9BF0), avatarUrl = profile.avatarUrl)
                    }

                    if (profile.bio.isNotBlank()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(profile.bio, color = Color(0xFFE7E9EA), style = MaterialTheme.typography.bodyLarge)
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${profile.followersCount} followers",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            textDecoration = TextDecoration.Underline,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.clickable { onOpenFollowConnections(profile.id, 0) }
                        )
                        Text(
                            text = "  •  ${userThreads.size} threads",
                            color = Color(0xFF71767B),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    val followState = followUiState(isFollowing, followsYou)
                    if (isCurrentUser) {
                        OutlinedButton(
                            onClick = onEditProfile,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Color(0xFF2F3336)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Edit profile", color = Color.White, style = MaterialTheme.typography.titleMedium, fontSize = 14.sp)
                        }
                    } else {
                        Button(
                            onClick = onToggleFollow,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (followState == FollowUiState.FOLLOWING) Color(0xFF16181C) else Color.White
                            ),
                            border = if (followState == FollowUiState.FOLLOWING) BorderStroke(1.dp, Color(0xFF2F3336)) else null,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = followLabel(followState),
                                color = if (followState == FollowUiState.FOLLOWING) Color.White else Color.Black,
                                style = MaterialTheme.typography.titleMedium,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336))
            }

            if (userThreads.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text("No threads posted yet", color = Color(0xFF71767B), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            } else {
                items(userThreads, key = { it.id }) { post ->
                    ThreadRow(
                        post = post,
                        hideLikeCounts = hideLikeCounts,
                        onClick = { onOpenThread(post) },
                        onUserClick = { onOpenUser(post.authorId) },
                        onReply = { onReplyClick(post) },
                        onToggleLike = { onToggleLike(post.id) },
                        onToggleRepost = { onToggleRepost(post.id) },
                        onVotePoll = { oid -> onVotePoll(post.id, oid) },
                        onMoreClick = { onMoreClick(post) }
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336))
                }
            }
        }

        if (showBlockDialog) {
            AlertDialog(
                onDismissRequest = { showBlockDialog = false },
                containerColor = Color(0xFF16181C),
                title = { Text("Block @${profile.username}?", color = Color.White, style = MaterialTheme.typography.titleMedium) },
                text = { Text("They won't be able to find your profile or threads on TyGram.", color = Color(0xFF71767B)) },
                confirmButton = {
                    TextButton(onClick = {
                        showBlockDialog = false
                        onBlockUser()
                    }) { Text("Block", color = Color(0xFFF4212E), fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    TextButton(onClick = { showBlockDialog = false }) { Text("Cancel", color = Color.White) }
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullThreadConversationScreen(
    rootPost: ThreadRowModel,
    allThreads: List<ThreadRowModel>,
    currentUser: ProfileRow,
    hideLikeCounts: Boolean,
    onBack: () -> Unit,
    onOpenThread: (ThreadRowModel) -> Unit,
    onOpenUser: (String) -> Unit,
    onOpenFollowConnections: (String, Int) -> Unit = { _, _ -> },
    onReplyClick: (ThreadRowModel) -> Unit,
    onToggleLike: (String) -> Unit,
    onToggleRepost: (String) -> Unit,
    onVotePoll: (String, String) -> Unit = { _, _ -> },
    onMoreClick: (ThreadRowModel) -> Unit = {}
) {
    val directReplies = remember(allThreads.size, rootPost.id) {
        allThreads.filter { it.parentId == rootPost.id }
    }

    Scaffold(
        containerColor = Color(0xFF000000),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF000000), titleContentColor = Color.White),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painter = painterResource(id = R.drawable.ic_back), contentDescription = "Back", tint = Color.White)
                    }
                },
                title = { Text("Thread", style = MaterialTheme.typography.titleLarge) }
            )
        },
        bottomBar = {
            // Sticky Rounded Quick-Reply Bar at Bottom of Thread
            Surface(color = Color(0xFF000000), modifier = Modifier.navigationBarsPadding()) {
                Column {
                    HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onReplyClick(rootPost) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircleAvatar(initial = currentUser.displayName.take(1), sizeDp = 32, bgColor = Color(0xFF2563EB), avatarUrl = currentUser.avatarUrl)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color(0xFF16181C))
                                .padding(horizontal = 14.dp, vertical = 9.dp)
                        ) {
                            Text(
                                text = "Reply to @${rootPost.author.username}...",
                                color = Color(0xFF71767B),
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
            item(key = "main_thread_${rootPost.id}") {
                ThreadRow(
                    post = rootPost,
                    hideLikeCounts = hideLikeCounts,
                    onUserClick = { onOpenUser(rootPost.authorId) },
                    onReply = { onReplyClick(rootPost) },
                    onToggleLike = { onToggleLike(rootPost.id) },
                    onToggleRepost = { onToggleRepost(rootPost.id) },
                    onVotePoll = { oid -> onVotePoll(rootPost.id, oid) },
                    onMoreClick = { onMoreClick(rootPost) }
                )
                HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336))
                Text(
                    text = "Replies (${directReplies.size})",
                    color = Color(0xFF71767B),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
                HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336))
            }

            if (directReplies.isEmpty()) {
                item(key = "no_replies") {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text("No replies yet — be the first to reply", color = Color(0xFF71767B), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            } else {
                items(directReplies, key = { it.id }) { reply ->
                    val nestedReplies = allThreads.filter { it.parentId == reply.id }
                    Column {
                        ThreadRow(
                            post = reply,
                            hideLikeCounts = hideLikeCounts,
                            onClick = { onOpenThread(reply) },
                            onUserClick = { onOpenUser(reply.authorId) },
                            onReply = { onReplyClick(reply) },
                            onToggleLike = { onToggleLike(reply.id) },
                            onToggleRepost = { onToggleRepost(reply.id) },
                            onMoreClick = { onMoreClick(reply) }
                        )
                        // Nested sub-replies indented with a subtle thread line
                        nestedReplies.forEach { subReply ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 36.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(2.dp)
                                        .height(90.dp)
                                        .background(Color(0xFF2F3336))
                                )
                                Box(modifier = Modifier.weight(1f)) {
                                    ThreadRow(
                                        post = subReply,
                                        hideLikeCounts = hideLikeCounts,
                                        onClick = { onOpenThread(subReply) },
                                        onUserClick = { onOpenUser(subReply.authorId) },
                                        onReply = { onReplyClick(subReply) },
                                        onToggleLike = { onToggleLike(subReply.id) },
                                        onToggleRepost = { onToggleRepost(subReply.id) },
                                        onMoreClick = { onMoreClick(subReply) }
                                    )
                                }
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336))
                    }
                }
            }
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FollowersFollowingScreen(
    profile: ProfileRow,
    initialTab: Int,
    followers: List<ProfileRow>,
    following: List<ProfileRow>,
    currentUserId: String,
    followingIds: List<String>,
    followerIds: List<String> = emptyList(),
    onToggleFollow: (String) -> Unit,
    onOpenUser: (String) -> Unit,
    onBack: () -> Unit
) {
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab) }
    var filterQuery by remember { mutableStateOf("") }

    val activeList = remember(selectedTab, filterQuery, followers.size, following.size, followingIds.size) {
        val base = if (selectedTab == 0) followers else following
        if (filterQuery.isBlank()) base
        else base.filter {
            it.displayName.contains(filterQuery.trim(), ignoreCase = true) ||
                it.username.contains(filterQuery.trim().removePrefix("@"), ignoreCase = true)
        }
    }

    Scaffold(
        containerColor = Color(0xFF000000),
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF000000), titleContentColor = Color.White),
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(painter = painterResource(id = R.drawable.ic_back), contentDescription = "Back", tint = Color.White)
                        }
                    },
                    title = { Text("@${profile.username}", style = MaterialTheme.typography.titleLarge) }
                )

                // Followers / Following Tabs with Pure White Underline Indicator
                Row(modifier = Modifier.fillMaxWidth()) {
                    listOf(
                        "Followers (${profile.followersCount})",
                        "Following (${following.size})"
                    ).forEachIndexed { idx, tabTitle ->
                        val isSelected = selectedTab == idx
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { selectedTab = idx }
                                .padding(top = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = tabTitle,
                                color = if (isSelected) Color.White else Color(0xFF71767B),
                                fontSize = 14.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.dp)
                                    .background(if (isSelected) Color.White else Color(0xFF2F3336))
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
                placeholder = { Text("Search ${if (selectedTab == 0) "followers" else "following"}...", color = Color(0xFF71767B)) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = Color(0xFF38BDF8),
                    unfocusedBorderColor = Color(0xFF2F3336),
                    focusedContainerColor = Color(0xFF16181C),
                    unfocusedContainerColor = Color(0xFF16181C)
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
            )

            if (activeList.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = if (selectedTab == 0) "No matching followers" else "Not following anyone matching query",
                        color = Color(0xFF71767B),
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(activeList, key = { it.id }) { person ->
                        val isFollowingPerson = person.id in followingIds
                        val isSelf = person.id == currentUserId

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenUser(person.id) }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircleAvatar(
                                initial = person.displayName.take(1),
                                sizeDp = 44,
                                bgColor = Color(0xFF1D9BF0),
                                avatarUrl = person.avatarUrl
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(person.displayName, color = Color.White, style = MaterialTheme.typography.titleMedium)
                                    if (person.isVerified) {
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Icon(painter = painterResource(id = R.drawable.ic_verified), contentDescription = "Verified", tint = Color.Unspecified, modifier = Modifier.size(16.dp))
                                    }
                                }
                                Text("@${person.username}", color = Color(0xFF71767B), fontSize = 13.sp)
                                if (person.bio.isNotBlank()) {
                                    Text(person.bio, color = Color(0xFFD1D5DB), fontSize = 13.sp, maxLines = 1)
                                }
                            }
                            if (!isSelf) {
                                Button(
                                    onClick = { onToggleFollow(person.id) },
                                    shape = RoundedCornerShape(18.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isFollowingPerson) Color(0xFF1F232B) else Color.White
                                    ),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = followLabel(followUiState(isFollowingPerson, person.id in followerIds)),
                                        color = if (isFollowingPerson) Color.White else Color.Black,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336))
                    }
                }
            }
        }
    }
}
