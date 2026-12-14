package com.tygram.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tygram.app.data.*
import com.tygram.app.ui.theme.TyGramTypography
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(typography = TyGramTypography) {
                TyGramMainApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TyGramMainApp() {
    val repo = remember { TyGramRepository() }
    val currentUser by repo.currentUser
    val userSettings by repo.settings

    var selectedTab by remember { mutableIntStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    var showEditProfile by remember { mutableStateOf(false) }
    var showActivity by remember { mutableStateOf(false) }
    var showSecurity by remember { mutableStateOf(false) }
    var activeThreadId by remember { mutableStateOf<String?>(null) }

    // New Thread Composer vs Comment Sheet state
    var showNewThreadSheet by remember { mutableStateOf(false) }
    var commentSheetTarget by remember { mutableStateOf<ThreadRowModel?>(null) }

    if (showActivity) {
        YourActivityScreen(
            liked = repo.threads.filter { it.isLikedByMe },
            reposted = repo.threads.filter { it.isRepostedByMe },
            replies = repo.threads.filter { it.authorId == currentUser.id && it.parentId != null },
            onBack = { showActivity = false }
        )
        return
    }
    if (showSecurity) {
        SecurityInfoScreen(profile = currentUser, onBack = { showSecurity = false })
        return
    }
    if (showSettings) {
        FullSettingsScreen(
            profile = currentUser,
            isPrivateAccount = currentUser.isPrivate,
            onTogglePrivate = { repo.updatePrivacy(it) },
            settings = userSettings,
            onUpdateSettings = { repo.updateSettings(it) },
            blockedCount = repo.blockedUserIds.size,
            mutedCount = repo.mutedUserIds.size,
            onOpenEditProfile = { showEditProfile = true },
            onOpenActivity = { showActivity = true },
            onOpenSecurity = { showSecurity = true },
            onLogout = { showSettings = false; selectedTab = 0 },
            onBack = { showSettings = false }
        )
        if (showEditProfile) {
            EditProfileBottomSheet(
                profile = currentUser,
                onDismiss = { showEditProfile = false },
                onSave = { n, u, b, w -> repo.updateProfile(n, u, b, w); showEditProfile = false }
            )
        }
        return
    }

    val activeThread = repo.threads.find { it.id == activeThreadId }
    if (activeThread != null) {
        ThreadDetailScreen(
            rootPost = activeThread,
            replies = repo.getRepliesForThread(activeThread.id),
            hideLikeCounts = userSettings.hideLikeCounts,
            onBack = { activeThreadId = null },
            onReplyClick = { commentSheetTarget = activeThread },
            onToggleLike = { repo.toggleLike(it) },
            onToggleRepost = { repo.toggleRepost(it) }
        )
        return
    }

    Scaffold(
        containerColor = Color(0xFF000000),
        topBar = {
            CenterAlignedTopAppBar(
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = Color(0xFF000000),
                    titleContentColor = Color.White
                ),
                title = {
                    Text(
                        text = when (selectedTab) {
                            0 -> "TyGram"
                            1 -> "Search"
                            3 -> "Inbox"
                            4 -> "Profile"
                            else -> "TyGram"
                        },
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                actions = {
                    if (selectedTab == 4) {
                        IconButton(onClick = { showSettings = true }) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_settings),
                                contentDescription = "Settings",
                                tint = Color.White
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF000000), tonalElevation = 0.dp) {
                val navItems = listOf(
                    Pair(0, R.drawable.ic_nav_home),
                    Pair(1, R.drawable.ic_nav_search),
                    Pair(2, R.drawable.ic_nav_compose),
                    Pair(3, R.drawable.ic_nav_inbox),
                    Pair(4, R.drawable.ic_nav_profile)
                )
                navItems.forEach { (index, iconRes) ->
                    NavigationBarItem(
                        selected = selectedTab == index,
                        onClick = {
                            if (index == 2) {
                                showNewThreadSheet = true
                            } else {
                                selectedTab = index
                            }
                        },
                        icon = {
                            Icon(
                                painter = painterResource(id = iconRes),
                                contentDescription = "Tab $index",
                                tint = if (selectedTab == index && index != 2) Color.White else Color(0xFF71767B),
                                modifier = Modifier.size(25.dp)
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = Color.Transparent)
                    )
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when (selectedTab) {
                0 -> FeedScreen(
                    threads = repo.getVisibleRootThreads(),
                    hideLikeCounts = userSettings.hideLikeCounts,
                    onOpenThread = { activeThreadId = it.id },
                    onReplyClick = { commentSheetTarget = it },
                    onToggleLike = { repo.toggleLike(it) },
                    onToggleRepost = { repo.toggleRepost(it) }
                )
                1 -> SearchScreen(
                    threads = repo.getVisibleRootThreads(),
                    hideLikeCounts = userSettings.hideLikeCounts,
                    onOpenThread = { activeThreadId = it.id },
                    onReplyClick = { commentSheetTarget = it },
                    onToggleLike = { repo.toggleLike(it) },
                    onToggleRepost = { repo.toggleRepost(it) }
                )
                3 -> InboxScreen(items = repo.notifications)
                4 -> ProfileScreen(
                    onEditProfileClick = { showEditProfile = true },
                    profile = currentUser,
                    userThreads = repo.threads.filter { it.authorId == currentUser.id },
                    hideLikeCounts = userSettings.hideLikeCounts,
                    onOpenThread = { activeThreadId = it.id },
                    onReplyClick = { commentSheetTarget = it },
                    onToggleLike = { repo.toggleLike(it) },
                    onToggleRepost = { repo.toggleRepost(it) }
                )
            }
        }

        // Smooth Rounded Comment Sheet with User Circle Avatar & XML GIF/Media Icons
        if (commentSheetTarget != null) {
            CommentBottomSheet(
                targetPost = commentSheetTarget!!,
                currentUser = currentUser,
                existingReplies = repo.getRepliesForThread(commentSheetTarget!!.id),
                onDismiss = { commentSheetTarget = null },
                onSubmitComment = { commentText ->
                    repo.publishThread(content = commentText, parentId = commentSheetTarget!!.id)
                }
            )
        }

        // New Root Thread Sheet
        if (showEditProfile) {
            EditProfileBottomSheet(
                profile = currentUser,
                onDismiss = { showEditProfile = false },
                onSave = { n, u, b, w -> repo.updateProfile(n, u, b, w); showEditProfile = false }
            )
        }
        if (showNewThreadSheet) {
            NewThreadBottomSheet(
                currentUser = currentUser,
                onDismiss = { showNewThreadSheet = false },
                onPublish = { text ->
                    repo.publishThread(content = text, parentId = null)
                    showNewThreadSheet = false
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentBottomSheet(
    targetPost: ThreadRowModel,
    currentUser: ProfileRow,
    existingReplies: List<ThreadRowModel>,
    onDismiss: () -> Unit,
    onSubmitComment: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var commentText by remember { mutableStateOf("") }
    var selectedAttachmentTag by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = Color(0xFF121316),
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 16.dp)
        ) {
            // Sheet Header
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Cancel",
                    color = Color(0xFF71767B),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.clickable { onDismiss() }
                )
                Text(
                    text = "Reply",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "${existingReplies.size} replies",
                    color = Color(0xFF71767B),
                    style = MaterialTheme.typography.labelMedium
                )
            }

            HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF26292E))
            Spacer(modifier = Modifier.height(14.dp))

            // Original Post Context with Thread Connector Line
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircleAvatar(initial = targetPost.author.displayName.take(1), sizeDp = 36, bgColor = Color(0xFF1D9BF0))
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .width(2.dp)
                            .height(34.dp)
                            .background(Color(0xFF2F3336))
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(targetPost.author.displayName, color = Color.White, style = MaterialTheme.typography.titleMedium)
                        if (targetPost.author.isVerified) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                painter = painterResource(id = R.drawable.ic_verified),
                                contentDescription = "Verified",
                                tint = Color.Unspecified,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(targetPost.timeAgo, color = Color(0xFF71767B), style = MaterialTheme.typography.labelMedium)
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = targetPost.content,
                        color = Color(0xFFD1D5DB),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 3
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Active User Comment Composer Row (Circle Profile Picture + Rounded Pill Composer + GIF/Media XML Icons)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                CircleAvatar(
                    initial = currentUser.displayName.take(1),
                    sizeDp = 36,
                    bgColor = Color(0xFF2563EB)
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xFF1C1E22))
                        .border(1.dp, Color(0xFF2D3138), RoundedCornerShape(22.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "Replying to @${targetPost.author.username}",
                        color = Color(0xFF71767B),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(4.dp))

                    OutlinedTextField(
                        value = commentText,
                        onValueChange = { if (it.length <= 500) commentText = it },
                        placeholder = {
                            Text("Add a comment...", color = Color(0xFF71767B), fontSize = 15.sp)
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 68.dp, max = 140.dp)
                    )

                    if (selectedAttachmentTag != null) {
                        Box(
                            modifier = Modifier
                                .padding(bottom = 8.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF262930))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = selectedAttachmentTag!!,
                                color = Color(0xFF38BDF8),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    // Bottom Bar inside Rounded Composer: XML GIF & Media Icons + Post Pill Button
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_gif),
                                contentDescription = "Attach GIF",
                                tint = if (selectedAttachmentTag == "GIF Attached") Color(0xFF38BDF8) else Color(0xFF71767B),
                                modifier = Modifier
                                    .size(23.dp)
                                    .clickable {
                                        selectedAttachmentTag = if (selectedAttachmentTag == "GIF Attached") null else "GIF Attached"
                                    }
                            )
                            Icon(
                                painter = painterResource(id = R.drawable.ic_media),
                                contentDescription = "Attach Photo",
                                tint = if (selectedAttachmentTag == "Media Attached") Color(0xFF38BDF8) else Color(0xFF71767B),
                                modifier = Modifier
                                    .size(23.dp)
                                    .clickable {
                                        selectedAttachmentTag = if (selectedAttachmentTag == "Media Attached") null else "Media Attached"
                                    }
                            )
                        }

                        val canPost = commentText.isNotBlank() || selectedAttachmentTag != null
                        Button(
                            onClick = {
                                if (canPost) {
                                    val finalBody = buildString {
                                        append(commentText.trim())
                                        if (selectedAttachmentTag != null) {
                                            if (isNotEmpty()) append(" ")
                                            append("[${selectedAttachmentTag}]")
                                        }
                                    }
                                    onSubmitComment(finalBody)
                                    commentText = ""
                                    selectedAttachmentTag = null
                                    onDismiss()
                                }
                            },
                            enabled = canPost,
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                disabledContainerColor = Color(0xFF2C2F36)
                            ),
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            Text(
                                text = "Post",
                                color = if (canPost) Color.Black else Color(0xFF71767B),
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewThreadBottomSheet(
    currentUser: ProfileRow,
    onDismiss: () -> Unit,
    onPublish: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var draftText by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = Color(0xFF121316)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Cancel", color = Color(0xFF71767B), modifier = Modifier.clickable { onDismiss() })
                Text("New thread", color = Color.White, style = MaterialTheme.typography.titleMedium)
                Button(
                    onClick = { if (draftText.isNotBlank()) onPublish(draftText) },
                    enabled = draftText.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        disabledContainerColor = Color(0xFF2C2F36)
                    ),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text(
                        text = "Post",
                        color = if (draftText.isNotBlank()) Color.Black else Color(0xFF71767B),
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircleAvatar(initial = currentUser.displayName.take(1), sizeDp = 36, bgColor = Color(0xFF2563EB))
                OutlinedTextField(
                    value = draftText,
                    onValueChange = { if (it.length <= 500) draftText = it },
                    placeholder = { Text("Start a thread...", color = Color(0xFF71767B)) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent
                    ),
                    modifier = Modifier.weight(1f).height(130.dp)
                )
            }
            Text(
                text = "${500 - draftText.length}",
                color = Color(0xFF71767B),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.align(Alignment.End).padding(bottom = 16.dp)
            )
        }
    }
}

@Composable
fun CircleAvatar(initial: String, sizeDp: Int, bgColor: Color) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initial,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            fontSize = (sizeDp * 0.42).sp
        )
    }
}

@Composable
fun FeedScreen(
    threads: List<ThreadRowModel>,
    hideLikeCounts: Boolean,
    onOpenThread: (ThreadRowModel) -> Unit,
    onReplyClick: (ThreadRowModel) -> Unit,
    onToggleLike: (String) -> Unit,
    onToggleRepost: (String) -> Unit
) {
    val statusText = remember {
        val rust = runCatching { NativeBridge.getRustEngineStatus() }.getOrDefault("Rust Core Ready")
        val cpp = runCatching { NativeBridge.getCppEngineVersion() }.getOrDefault("C++ Media Ready")
        val dbMode = if (SupabaseConfig.isLiveConnected) "Supabase Live" else "Schema Wired (Local Mode)"
        "$rust • $cpp • $dbMode"
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item(key = "engine_banner") {
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFF71767B),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336))
        }
        items(threads, key = { it.id }) { post ->
            ThreadRow(
                post = post,
                hideLikeCounts = hideLikeCounts,
                onClick = { onOpenThread(post) },
                onReply = { onReplyClick(post) },
                onToggleLike = { onToggleLike(post.id) },
                onToggleRepost = { onToggleRepost(post.id) }
            )
            HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336))
        }
    }
}

@Composable
fun SearchScreen(
    threads: List<ThreadRowModel>,
    hideLikeCounts: Boolean,
    onOpenThread: (ThreadRowModel) -> Unit,
    onReplyClick: (ThreadRowModel) -> Unit,
    onToggleLike: (String) -> Unit,
    onToggleRepost: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, threads) {
        if (query.isBlank()) threads
        else threads.filter {
            it.content.contains(query, ignoreCase = true) ||
                it.author.displayName.contains(query, ignoreCase = true) ||
                it.author.username.contains(query, ignoreCase = true)
        }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search threads or people", color = Color(0xFF71767B)) },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = Color(0xFF2F3336),
                unfocusedBorderColor = Color(0xFF2F3336),
                focusedContainerColor = Color(0xFF16181C),
                unfocusedContainerColor = Color(0xFF16181C)
            ),
            modifier = Modifier.fillMaxWidth().padding(16.dp)
        )
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(filtered, key = { it.id }) { post ->
                ThreadRow(
                    post = post,
                    hideLikeCounts = hideLikeCounts,
                    onClick = { onOpenThread(post) },
                    onReply = { onReplyClick(post) },
                    onToggleLike = { onToggleLike(post.id) },
                    onToggleRepost = { onToggleRepost(post.id) }
                )
                HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336))
            }
        }
    }
}

@Composable
fun InboxScreen(items: List<NotificationRow>) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(items, key = { it.id }) { item ->
            val actionLabel = when (item.type) {
                "like" -> "liked your thread"
                "reply" -> "replied to you"
                "repost" -> "reposted your thread"
                "follow" -> "followed you"
                else -> "interacted with you"
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircleAvatar(initial = item.actor.displayName.take(1), sizeDp = 38, bgColor = Color(0xFF2F3336))
                Column(modifier = Modifier.weight(1f)) {
                    Row {
                        Text(item.actor.displayName, color = Color.White, style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(actionLabel, color = Color(0xFF71767B), style = MaterialTheme.typography.bodyLarge)
                    }
                    Text(item.snippet, color = Color(0xFF71767B), style = MaterialTheme.typography.labelMedium)
                }
                Text(item.timeAgo, color = Color(0xFF71767B), style = MaterialTheme.typography.labelMedium)
            }
            HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336))
        }
    }
}

@Composable
fun ProfileScreen(
    profile: ProfileRow,
    onEditProfileClick: () -> Unit = {},
    userThreads: List<ThreadRowModel>,
    hideLikeCounts: Boolean,
    onOpenThread: (ThreadRowModel) -> Unit,
    onReplyClick: (ThreadRowModel) -> Unit,
    onToggleLike: (String) -> Unit,
    onToggleRepost: (String) -> Unit
) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item(key = "profile_header") {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(profile.displayName, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                            if (profile.isVerified) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_verified),
                                    contentDescription = "Verified",
                                    tint = Color.Unspecified,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            if (profile.isPrivate) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_lock),
                                    contentDescription = "Private",
                                    tint = Color(0xFF71767B),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        Text("@${profile.username}", color = Color(0xFF71767B), style = MaterialTheme.typography.bodyLarge)
                    }
                    CircleAvatar(initial = profile.displayName.take(1), sizeDp = 64, bgColor = Color(0xFF1D9BF0))
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(profile.bio, color = Color(0xFFE7E9EA), style = MaterialTheme.typography.bodyLarge)
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "${profile.followersCount} followers • ${profile.threadsCount} threads",
                    color = Color(0xFF71767B),
                    style = MaterialTheme.typography.labelMedium
                )
                Spacer(modifier = Modifier.height(14.dp))
                OutlinedButton(
                    onClick = { onEditProfileClick() },
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF2F3336)),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Edit profile", color = Color.White, style = MaterialTheme.typography.titleMedium, fontSize = 14.sp)
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336))
        }
        items(userThreads, key = { it.id }) { post ->
            ThreadRow(
                post = post,
                hideLikeCounts = hideLikeCounts,
                onClick = { onOpenThread(post) },
                onReply = { onReplyClick(post) },
                onToggleLike = { onToggleLike(post.id) },
                onToggleRepost = { onToggleRepost(post.id) }
            )
            HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadDetailScreen(
    rootPost: ThreadRowModel,
    replies: List<ThreadRowModel>,
    hideLikeCounts: Boolean,
    onBack: () -> Unit,
    onReplyClick: () -> Unit,
    onToggleLike: (String) -> Unit,
    onToggleRepost: (String) -> Unit
) {
    Scaffold(
        containerColor = Color(0xFF000000),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF000000),
                    titleContentColor = Color.White
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painter = painterResource(id = R.drawable.ic_back), contentDescription = "Back", tint = Color.White)
                    }
                },
                title = { Text("Thread", style = MaterialTheme.typography.titleLarge) }
            )
        }
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
            item(key = "root_${rootPost.id}") {
                ThreadRow(
                    post = rootPost,
                    hideLikeCounts = hideLikeCounts,
                    onReply = onReplyClick,
                    onToggleLike = { onToggleLike(rootPost.id) },
                    onToggleRepost = { onToggleRepost(rootPost.id) }
                )
                HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336))
            }
            items(replies, key = { it.id }) { reply ->
                ThreadRow(
                    post = reply,
                    hideLikeCounts = hideLikeCounts,
                    onReply = onReplyClick,
                    onToggleLike = { onToggleLike(reply.id) },
                    onToggleRepost = { onToggleRepost(reply.id) }
                )
                HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    isPrivateAccount: Boolean,
    onTogglePrivate: (Boolean) -> Unit,
    settings: UserSettingsRow,
    onUpdateSettings: (UserSettingsRow) -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        containerColor = Color(0xFF000000),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF000000),
                    titleContentColor = Color.White
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painter = painterResource(id = R.drawable.ic_back), contentDescription = "Back", tint = Color.White)
                    }
                },
                title = { Text("Settings", style = MaterialTheme.typography.titleLarge) }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            SettingToggleRow(iconRes = R.drawable.ic_lock, title = "Private profile", checked = isPrivateAccount, onCheckedChange = onTogglePrivate)
            SettingToggleRow(
                iconRes = R.drawable.ic_like,
                title = "Hide like counts",
                checked = settings.hideLikeCounts,
                onCheckedChange = { onUpdateSettings(settings.copy(hideLikeCounts = it)) }
            )
            HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336), modifier = Modifier.padding(vertical = 12.dp))
            SettingToggleRow(
                iconRes = R.drawable.ic_bell,
                title = "Push notifications: Likes",
                checked = settings.pushLikes,
                onCheckedChange = { onUpdateSettings(settings.copy(pushLikes = it)) }
            )
            SettingToggleRow(
                iconRes = R.drawable.ic_bell,
                title = "Push notifications: Replies",
                checked = settings.pushReplies,
                onCheckedChange = { onUpdateSettings(settings.copy(pushReplies = it)) }
            )
            SettingToggleRow(
                iconRes = R.drawable.ic_bell,
                title = "Push notifications: Reposts",
                checked = settings.pushReposts,
                onCheckedChange = { onUpdateSettings(settings.copy(pushReposts = it)) }
            )
            SettingToggleRow(
                iconRes = R.drawable.ic_bell,
                title = "Push notifications: Follows",
                checked = settings.pushFollows,
                onCheckedChange = { onUpdateSettings(settings.copy(pushFollows = it)) }
            )
        }
    }
}

@Composable
fun SettingToggleRow(iconRes: Int, title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(painter = painterResource(id = iconRes), contentDescription = title, tint = Color.White, modifier = Modifier.size(20.dp))
            Text(title, color = Color.White, style = MaterialTheme.typography.bodyLarge)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun ThreadRow(
    post: ThreadRowModel,
    hideLikeCounts: Boolean,
    onClick: () -> Unit = {},
    onReply: () -> Unit = {},
    onToggleLike: () -> Unit = {},
    onToggleRepost: () -> Unit = {}
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onClick() }
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircleAvatar(initial = post.author.displayName.take(1), sizeDp = 40, bgColor = Color(0xFF1D9BF0))
            Spacer(modifier = Modifier.height(8.dp))
            Box(modifier = Modifier.width(2.dp).height(38.dp).background(Color(0xFF2F3336)))
        }

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(post.author.displayName, color = Color.White, style = MaterialTheme.typography.titleMedium)
                if (post.author.isVerified) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        painter = painterResource(id = R.drawable.ic_verified),
                        contentDescription = "Verified",
                        tint = Color.Unspecified,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text("@${post.author.username}", color = Color(0xFF71767B), style = MaterialTheme.typography.labelMedium)
                Spacer(modifier = Modifier.weight(1f))
                Text(post.timeAgo, color = Color(0xFF71767B), style = MaterialTheme.typography.labelMedium)
            }

            Spacer(modifier = Modifier.height(5.dp))
            Text(post.content, color = Color(0xFFE7E9EA), style = MaterialTheme.typography.bodyLarge)
            Spacer(modifier = Modifier.height(14.dp))

            // Larger Action Icons (21.dp) & Larger Counts (14.sp) + Animated Pop & Floating Hearts
            Row(
                horizontalArrangement = Arrangement.spacedBy(26.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ActionStat(
                    iconRes = R.drawable.ic_reply,
                    countText = post.repliesCount.toString(),
                    label = "Reply",
                    tint = Color(0xFF8B9096),
                    onClick = onReply
                )
                ActionStat(
                    iconRes = R.drawable.ic_repost,
                    countText = post.repostsCount.toString(),
                    label = "Repost",
                    tint = if (post.isRepostedByMe) Color(0xFF00BA7C) else Color(0xFF8B9096),
                    onClick = onToggleRepost
                )
                AnimatedHeartButton(
                    isLiked = post.isLikedByMe,
                    countText = if (hideLikeCounts) "" else post.likesCount.toString(),
                    onToggleLike = onToggleLike
                )
            }
        }
    }
}

@Composable
fun AnimatedHeartButton(
    isLiked: Boolean,
    countText: String,
    onToggleLike: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val heartScale = remember { Animatable(1f) }
    val burstProgress = remember { Animatable(0f) }
    var showFloatingHearts by remember { mutableStateOf(false) }

    val activeTint = if (isLiked) Color(0xFFF91880) else Color(0xFF8B9096)
    val outlinePainter = painterResource(id = R.drawable.ic_like)
    val filledPainter = painterResource(id = R.drawable.ic_like_filled)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        modifier = Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null
        ) {
            val nextLiked = !isLiked
            onToggleLike()
            scope.launch {
                heartScale.snapTo(0.75f)
                heartScale.animateTo(
                    targetValue = 1.42f,
                    animationSpec = tween(durationMillis = 130, easing = FastOutSlowInEasing)
                )
                heartScale.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium)
                )
            }
            if (nextLiked) {
                scope.launch {
                    showFloatingHearts = true
                    burstProgress.snapTo(0f)
                    burstProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 620, easing = FastOutSlowInEasing)
                    )
                    showFloatingHearts = false
                }
            }
        }
    ) {
        Box(contentAlignment = Alignment.Center) {
            // 4 Floating Small XML Hearts Rising & Fading via GPU graphicsLayer (Zero Frame Drop)
            if (showFloatingHearts) {
                val p = burstProgress.value
                val alphaVal = (1f - p).coerceIn(0f, 1f)
                val particles = listOf(
                    Triple(-14f, -34f, 0.55f),
                    Triple(13f, -38f, 0.50f),
                    Triple(-7f, -46f, 0.42f),
                    Triple(8f, -28f, 0.45f)
                )
                particles.forEach { (dx, dy, scaleFactor) ->
                    Icon(
                        painter = filledPainter,
                        contentDescription = null,
                        tint = Color(0xFFF91880),
                        modifier = Modifier
                            .size(16.dp)
                            .graphicsLayer {
                                translationX = dx * p * density
                                translationY = dy * p * density
                                scaleX = scaleFactor * (1f + 0.25f * p)
                                scaleY = scaleFactor * (1f + 0.25f * p)
                                alpha = alphaVal
                            }
                    )
                }
            }

            // Main Heart Icon with Pop Scale + Solid Red Fill
            Icon(
                painter = if (isLiked) filledPainter else outlinePainter,
                contentDescription = "Like",
                tint = if (isLiked) Color(0xFFF91880) else activeTint,
                modifier = Modifier
                    .size(21.dp)
                    .graphicsLayer {
                        scaleX = heartScale.value
                        scaleY = heartScale.value
                    }
            )
        }

        if (countText.isNotEmpty()) {
            Text(
                text = countText,
                color = activeTint,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@Composable
fun ActionStat(
    iconRes: Int,
    countText: String,
    label: String,
    tint: Color,
    onClick: () -> Unit = {}
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        modifier = Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null
        ) { onClick() }
    ) {
        Icon(
            painter = painterResource(id = iconRes),
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(21.dp)
        )
        if (countText.isNotEmpty()) {
            Text(
                text = countText,
                color = tint,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}
