package com.tygram.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember { TyGramRepository() }
    val isAuthenticated by repo.isAuthenticated
    val currentUser by repo.currentUser
    val userSettings by repo.settings

    val routeStack = remember { mutableStateListOf<AppRoute>(AppRoute.MainTabs) }
    var isNavigatingBack by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableIntStateOf(0) }

    var showEditProfile by remember { mutableStateOf(false) }
    var showNewThreadSheet by remember { mutableStateOf(false) }
    var commentSheetTarget by remember { mutableStateOf<ThreadRowModel?>(null) }
    var optionsSheetTarget by remember { mutableStateOf<ThreadRowModel?>(null) }
    var quoteSheetTarget by remember { mutableStateOf<ThreadRowModel?>(null) }

    // 0% -> 100% Real-Time Posting Progress State
    var isPostingBannerVisible by remember { mutableStateOf(false) }
    var postingProgress by remember { mutableFloatStateOf(0f) }
    val homeListState = rememberLazyListState()

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    // Hydrate cached user session, profile & feed snapshot in <5ms on startup
    LaunchedEffect(Unit) {
        repo.appContextForNotifications = context.applicationContext
        NativePhoneNotifier.ensureChannelsCreated(context)
        repo.hydrateFromCache(context)
    }

    // Request Android 13-15 POST_NOTIFICATIONS runtime permission once signed in
    LaunchedEffect(isAuthenticated) {
        if (isAuthenticated && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    // Persist cache snapshot whenever threads or user profile update
    LaunchedEffect(repo.threads.size, currentUser, isAuthenticated) {
        repo.persistToCache(context)
    }

    if (!isAuthenticated) {
        GoogleSignInScreen(
            onSignedIn = { authResult ->
                repo.signInWithGoogle(authResult)
            }
        )
        return
    }

    var diagnosticsDone by remember { mutableStateOf(false) }
    if (!diagnosticsDone) {
        DiagnosticsScreen(repo = repo, onContinue = { diagnosticsDone = true })
        return
    }

    val currentRoute = routeStack.last()

    fun pushRoute(route: AppRoute) {
        if (currentRoute != route) {
            isNavigatingBack = false
            routeStack.add(route)
        }
    }

    fun popRoute() {
        if (routeStack.size > 1) {
            isNavigatingBack = true
            routeStack.removeAt(routeStack.lastIndex)
        }
    }

    BackHandler(enabled = routeStack.size > 1) { popRoute() }

    LaunchedEffect(isAuthenticated) {
        if (isAuthenticated) {
            val activity = context as? ComponentActivity
            val intent = activity?.intent
            val dlType = intent?.getStringExtra("deep_link_type")
            val dlThreadId = intent?.getStringExtra("deep_link_thread_id")
            val dlActorId = intent?.getStringExtra("deep_link_actor_id")
            if (!dlType.isNullOrBlank()) {
                intent.removeExtra("deep_link_type")
                if (dlType == "follow_back_action" && !dlActorId.isNullOrBlank()) {
                    if (dlActorId !in repo.followingUserIds) repo.toggleFollow(dlActorId)
                    pushRoute(AppRoute.UserProfile(dlActorId))
                } else if (!dlThreadId.isNullOrBlank()) {
                    pushRoute(AppRoute.ThreadDetail(dlThreadId))
                } else if (!dlActorId.isNullOrBlank()) {
                    pushRoute(AppRoute.UserProfile(dlActorId))
                }
            }
        }
    }

    val topDetailRoute = routeStack.lastOrNull { it !is AppRoute.MainTabs }
    var lastRenderedDetail by remember { mutableStateOf<AppRoute?>(null) }
    if (topDetailRoute != null) lastRenderedDetail = topDetailRoute

    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF000000))) {
        MainTabsScaffold(
            repo = repo,
            onOpenFollowConnections = { uid, tab -> pushRoute(AppRoute.FollowConnections(uid, tab)) },
            currentUser = currentUser,
            userSettings = userSettings,
            selectedTab = selectedTab,
            homeListState = homeListState,
            isPostingBannerVisible = isPostingBannerVisible,
            postingProgress = postingProgress,
            onSelectTab = { selectedTab = it },
            onOpenSettings = { pushRoute(AppRoute.Settings) },
            onOpenEditProfile = { showEditProfile = true },
            onOpenNewThread = { showNewThreadSheet = true },
            onOpenThread = { pushRoute(AppRoute.ThreadDetail(it.id)) },
            onOpenUser = { pushRoute(AppRoute.UserProfile(it)) },
            onReplyClick = { commentSheetTarget = it },
            onMoreClick = { optionsSheetTarget = it }
        )

        AnimatedVisibility(
            visible = topDetailRoute != null,
            enter = slideInHorizontally(animationSpec = tween(210, easing = FastOutSlowInEasing)) { it },
            exit = slideOutHorizontally(animationSpec = tween(210, easing = FastOutSlowInEasing)) { it }
        ) {
            val route = topDetailRoute ?: lastRenderedDetail
            Box(modifier = Modifier.fillMaxSize().background(Color(0xFF000000))) {
                when (route) {
                    is AppRoute.ThreadDetail -> {
                        LaunchedEffect(route.threadId) { repo.loadThreadWithReplies(route.threadId) }
                        val thread = repo.threads.find { it.id == route.threadId }
                        if (thread != null) {
                            FullThreadConversationScreen(
                                rootPost = thread,
                                allThreads = repo.threads,
                                currentUser = currentUser,
                                hideLikeCounts = userSettings.hideLikeCounts,
                                onBack = { popRoute() },
                                onOpenThread = { pushRoute(AppRoute.ThreadDetail(it.id)) },
                                onOpenUser = { pushRoute(AppRoute.UserProfile(it)) },
                                            onReplyClick = { commentSheetTarget = it },
                                onToggleLike = { repo.toggleLike(it) },
                                onToggleRepost = { repo.toggleRepost(it) },
                                onMoreClick = { optionsSheetTarget = it },
                                onVotePoll = { tid, oid -> repo.voteOnPoll(tid, oid) }
                            )
                        }
                    }
                    is AppRoute.UserProfile -> {
                        val targetProfile = repo.getProfileById(route.userId)
                        if (targetProfile != null) {
                            OtherUserProfileScreen(
                                profile = targetProfile,
                                isCurrentUser = targetProfile.id == currentUser.id,
                                isFollowing = targetProfile.id in repo.followingUserIds,
                                followsYou = repo.followsYou(targetProfile.id),
                                userThreads = repo.getThreadsByAuthor(targetProfile.id),
                                hideLikeCounts = userSettings.hideLikeCounts,
                                onToggleFollow = { repo.toggleFollow(targetProfile.id) },
                                onBlockUser = { repo.blockUser(targetProfile.id); popRoute() },
                                onEditProfile = { showEditProfile = true },
                                onOpenThread = { pushRoute(AppRoute.ThreadDetail(it.id)) },
                                onOpenUser = { pushRoute(AppRoute.UserProfile(it)) },
                                            onReplyClick = { commentSheetTarget = it },
                                onToggleLike = { repo.toggleLike(it) },
                                onToggleRepost = { repo.toggleRepost(it) },
                                onMoreClick = { optionsSheetTarget = it },
                                onVotePoll = { tid, oid -> repo.voteOnPoll(tid, oid) },
                                onBack = { popRoute() }
                            )
                        }
                    }
                    is AppRoute.Settings -> {
                        FullSettingsScreen(
                            profile = currentUser,
                            isPrivateAccount = currentUser.isPrivate,
                            onTogglePrivate = { repo.updatePrivacy(it) },
                            settings = userSettings,
                            onUpdateSettings = { repo.updateSettings(it) },
                            blockedCount = repo.blockedUserIds.size,
                            mutedCount = repo.mutedUserIds.size,
                            onOpenEditProfile = { showEditProfile = true },
                            onOpenActivity = { pushRoute(AppRoute.Activity) },
                            onOpenBlockedMuted = { pushRoute(AppRoute.BlockedMuted) },
                            onOpenSecurity = { pushRoute(AppRoute.Security) },
                            onLogout = {
                                routeStack.clear()
                                routeStack.add(AppRoute.MainTabs)
                                selectedTab = 0
                                repo.signOut()
                            },
                            onBack = { popRoute() }
                        )
                    }
                    is AppRoute.Activity -> {
                        YourActivityScreen(
                            liked = repo.threads.filter { it.isLikedByMe },
                            reposted = repo.threads.filter { it.isRepostedByMe },
                            replies = repo.threads.filter { it.authorId == currentUser.id && it.parentId != null },
                            quotes = repo.threads.filter { it.authorId == currentUser.id && it.quoteThreadId != null },
                            saved = repo.threads.filter { it.isBookmarkedByMe },
                            onBack = { popRoute() }
                        )
                    }
                    is AppRoute.BlockedMuted -> {
                        BlockedMutedManagerScreen(
                            blockedIds = repo.blockedUserIds,
                            mutedIds = repo.mutedUserIds,
                            onUnblock = { repo.unblockUser(it) },
                            onUnmute = { repo.mutedUserIds.remove(it) },
                            onBack = { popRoute() }
                        )
                    }
                    is AppRoute.FollowConnections -> {
                        val targetProfile = repo.getProfileById(route.userId)
                        if (targetProfile != null) {
                            FollowersFollowingScreen(
                                profile = targetProfile,
                                initialTab = route.initialTab,
                                followers = repo.getFollowersList(targetProfile.id),
                                following = repo.getFollowingList(targetProfile.id),
                                currentUserId = currentUser.id,
                                followingIds = repo.followingUserIds,
                                followerIds = repo.followerUserIds.toList(),
                                onToggleFollow = { repo.toggleFollow(it) },
                                onOpenUser = { pushRoute(AppRoute.UserProfile(it)) },
                                onBack = { popRoute() }
                            )
                        }
                    }
                    is AppRoute.Security -> SecurityInfoScreen(profile = currentUser, onBack = { popRoute() })
                    else -> {}
                }
            }
        }

        if (optionsSheetTarget != null) {
            val target = optionsSheetTarget!!
            ThreadOptionsBottomSheet(
                post = target,
                isOwner = target.authorId == currentUser.id,
                onDismiss = { optionsSheetTarget = null },
                onQuoteClick = { quoteSheetTarget = target },
                onTogglePinClick = { repo.togglePinThread(target.id) },
                onDeleteClick = { repo.deleteThread(target.id) },
                onBlockAuthorClick = { repo.blockUser(target.authorId) }
            )
        }

        if (quoteSheetTarget != null) {
            val quoted = quoteSheetTarget!!
            QuoteThreadBottomSheet(
                quotedPost = quoted,
                currentUser = currentUser,
                onDismiss = { quoteSheetTarget = null },
                onPublishQuote = { commentary ->
                    repo.publishQuoteThread(commentary, quoted)
                }
            )
        }

        // Comment Sheet with GIPHY Selector ONLY for Comments
        LaunchedEffect(commentSheetTarget?.id) { commentSheetTarget?.id?.let { repo.loadThreadWithReplies(it) } }
        if (commentSheetTarget != null) {
            CommentBottomSheet(
                targetPost = commentSheetTarget!!,
                currentUser = currentUser,
                existingReplies = repo.getRepliesForThread(commentSheetTarget!!.id),
                onDismiss = { commentSheetTarget = null },
                onSubmitComment = { commentText, selectedGifUrl ->
                    repo.publishCommentWithGif(
                        content = commentText,
                        parentId = commentSheetTarget!!.id,
                        gifUrl = selectedGifUrl
                    )
                }
            )
        }

        if (showEditProfile) {
            EditProfileBottomSheet(
                profile = currentUser,
                onDismiss = { showEditProfile = false },
                onSave = { n, u, b, w, a ->
                    repo.updateProfile(context, n, u, b, w, a)
                    showEditProfile = false
                }
            )
        }

        // New Thread Sheet with 10-Photo Picker & Animated Poll Builder -> Real-Time Home Feed Banner (0% -> 100%)
        if (showNewThreadSheet) {
            NewThreadBottomSheet(
                currentUser = currentUser,
                onDismiss = { showNewThreadSheet = false },
                onPublishWithMedia = { text, photoUris ->
                    showNewThreadSheet = false
                    selectedTab = 0
                    scope.launch {
                        isPostingBannerVisible = true
                        postingProgress = 0f
                        repo.publishThreadWithMedia(context, text, photoUris) { pct ->
                            postingProgress = pct
                        }
                        homeListState.animateScrollToItem(0)
                        isPostingBannerVisible = false
                    }
                },
                onPublishPoll = { caption, q, opts, multi, quiz, correctIdx ->
                    showNewThreadSheet = false
                    selectedTab = 0
                    scope.launch {
                        isPostingBannerVisible = true
                        postingProgress = 0.45f
                        kotlinx.coroutines.delay(140)
                        postingProgress = 1.0f
                        repo.publishPollThread(caption, q, opts, multi, quiz, correctIdx)
                        kotlinx.coroutines.delay(120)
                        homeListState.animateScrollToItem(0)
                        isPostingBannerVisible = false
                    }
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainTabsScaffold(
    repo: TyGramRepository,
    onOpenFollowConnections: (String, Int) -> Unit = { _, _ -> },
    currentUser: ProfileRow,
    userSettings: UserSettingsRow,
    selectedTab: Int,
    homeListState: LazyListState,
    isPostingBannerVisible: Boolean,
    postingProgress: Float,
    onSelectTab: (Int) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenEditProfile: () -> Unit,
    onOpenNewThread: () -> Unit,
    onOpenThread: (ThreadRowModel) -> Unit,
    onOpenUser: (String) -> Unit,
    onReplyClick: (ThreadRowModel) -> Unit,
    onMoreClick: (ThreadRowModel) -> Unit = {}
) {
    Scaffold(
        containerColor = Color(0xFF000000),
        topBar = {
            Column {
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
                            IconButton(onClick = onOpenSettings) {
                                Icon(painter = painterResource(id = R.drawable.ic_settings), contentDescription = "Settings", tint = Color.White)
                            }
                        }
                    }
                )

                // Smooth 0% -> 100% Real-Time Posting Progress Banner
                AnimatedVisibility(
                    visible = isPostingBannerVisible,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    val smoothProgress by animateFloatAsState(
                        targetValue = postingProgress,
                        animationSpec = tween(180, easing = FastOutSlowInEasing),
                        label = "post_progress"
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF121418))
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (smoothProgress < 0.99f) "Caching media locally & publishing thread..." else "Posted to Home!",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${(smoothProgress * 100).toInt()}%",
                                color = Color(0xFF38BDF8),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { smoothProgress },
                            color = Color(0xFF1D9BF0),
                            trackColor = Color(0xFF262A32),
                            modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))
                        )
                    }
                }
            }
        },
        bottomBar = {
            val unreadInboxCount by repo.unreadNotificationsCount
            val unreadHomeCount by repo.unreadHomeFeedCount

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
                                onOpenNewThread()
                            } else {
                                onSelectTab(index)
                                if (index == 0) repo.clearHomeUnreadIndicator()
                                if (index == 3) repo.markInboxAsRead()
                            }
                        },
                        icon = {
                            Box(
                                modifier = Modifier.size(34.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(id = iconRes),
                                    contentDescription = "Tab $index",
                                    tint = if (selectedTab == index && index != 2) Color.White else Color(0xFF71767B),
                                    modifier = Modifier.size(25.dp)
                                )

                                // Instagram-style Red Unread Count Pill Badge on Inbox Tab
                                if (index == 3) {
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = unreadInboxCount > 0,
                                        enter = scaleIn(animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium)) + fadeIn(),
                                        exit = scaleOut(animationSpec = tween(150)) + fadeOut(),
                                        modifier = Modifier.align(Alignment.TopEnd)
                                    ) {
                                        val badgeLabel = if (unreadInboxCount > 99) "99+" else unreadInboxCount.toString()
                                        Box(
                                            modifier = Modifier
                                                .defaultMinSize(minWidth = 17.dp, minHeight = 17.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFFFF3040))
                                                .border(1.5.dp, Color(0xFF000000), CircleShape)
                                                .padding(horizontal = 4.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = badgeLabel,
                                                color = Color.White,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                lineHeight = 10.sp
                                            )
                                        }
                                    }
                                }

                                // Real-Time New Posts Indicator Dot on Home Tab
                                if (index == 0) {
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = unreadHomeCount > 0 && selectedTab != 0,
                                        enter = scaleIn(animationSpec = spring(dampingRatio = 0.55f)) + fadeIn(),
                                        exit = scaleOut(animationSpec = tween(150)) + fadeOut(),
                                        modifier = Modifier.align(Alignment.TopEnd).padding(2.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFF1D9BF0))
                                                .border(1.dp, Color(0xFF000000), CircleShape)
                                        )
                                    }
                                }
                            }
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
                    repo = repo,
                    threads = repo.getVisibleRootThreads(),
                    listState = homeListState,
                    hideLikeCounts = userSettings.hideLikeCounts,
                    onOpenThread = onOpenThread,
                    onOpenUser = onOpenUser,
                    onReplyClick = onReplyClick,
                    onToggleLike = { repo.toggleLike(it) },
                    onToggleRepost = { repo.toggleRepost(it) },
                    onMoreClick = onMoreClick,
                    onVotePoll = { tid, oid -> repo.voteOnPoll(tid, oid) }
                )
                1 -> SearchScreen(
                    repo = repo,
                    threads = repo.getVisibleRootThreads(),
                    hideLikeCounts = userSettings.hideLikeCounts,
                    onOpenThread = onOpenThread,
                    onOpenUser = onOpenUser,
                    onReplyClick = onReplyClick,
                    onToggleLike = { repo.toggleLike(it) },
                    onToggleRepost = { repo.toggleRepost(it) },
                    onMoreClick = onMoreClick,
                    onVotePoll = { tid, oid -> repo.voteOnPoll(tid, oid) }
                )
                3 -> DetailedInboxScreen(
                    repo = repo,
                    onOpenUser = onOpenUser,
                    onOpenThreadId = { tid -> repo.threads.find { it.id == tid }?.let { onOpenThread(it) } }
                )
                4 -> ProfileScreen(
                    profile = currentUser,
                    onOpenFollowConnections = onOpenFollowConnections,
                    onEditProfileClick = onOpenEditProfile,
                    userThreads = repo.threads.filter { it.authorId == currentUser.id }.sortedByDescending { it.isPinned },
                    hideLikeCounts = userSettings.hideLikeCounts,
                    onOpenThread = onOpenThread,
                    onOpenUser = onOpenUser,
                    onReplyClick = onReplyClick,
                    onToggleLike = { repo.toggleLike(it) },
                    onToggleRepost = { repo.toggleRepost(it) },
                    onMoreClick = onMoreClick,
                    onVotePoll = { tid, oid -> repo.voteOnPoll(tid, oid) }
                )
            }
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
    onSubmitComment: (String, String?) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val gifLoader = rememberGifImageLoader()
    var commentText by remember { mutableStateOf("") }
    var selectedGifUrl by remember { mutableStateOf<String?>(null) }
    var showGiphySheet by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = Color(0xFF121316),
        tonalElevation = 0.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth().imePadding().padding(horizontal = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Cancel", color = Color(0xFF71767B), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.clickable { onDismiss() })
                Text("Reply", color = Color.White, style = MaterialTheme.typography.titleMedium)
                Text("${existingReplies.size} replies", color = Color(0xFF71767B), style = MaterialTheme.typography.labelMedium)
            }

            HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF26292E))
            Spacer(modifier = Modifier.height(14.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircleAvatar(initial = targetPost.author.displayName.take(1), sizeDp = 36, bgColor = Color(0xFF1D9BF0), avatarUrl = targetPost.author.avatarUrl)
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(modifier = Modifier.width(2.dp).height(34.dp).background(Color(0xFF2F3336)))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(targetPost.author.displayName, color = Color.White, style = MaterialTheme.typography.titleMedium)
                        if (targetPost.author.isVerified) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(painter = painterResource(id = R.drawable.ic_verified), contentDescription = "Verified", tint = Color.Unspecified, modifier = Modifier.size(16.dp))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(targetPost.timeAgo, color = Color(0xFF71767B), style = MaterialTheme.typography.labelMedium)
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(targetPost.content, color = Color(0xFFD1D5DB), style = MaterialTheme.typography.bodyLarge, maxLines = 3)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                CircleAvatar(initial = currentUser.displayName.take(1), sizeDp = 36, bgColor = Color(0xFF2563EB), avatarUrl = currentUser.avatarUrl)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xFF1C1E22))
                        .border(1.dp, Color(0xFF2D3138), RoundedCornerShape(22.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text("Replying to @${targetPost.author.username}", color = Color(0xFF71767B), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Spacer(modifier = Modifier.height(4.dp))

                    OutlinedTextField(
                        value = commentText,
                        onValueChange = { if (it.length <= 500) commentText = it },
                        placeholder = { Text("Add a comment...", color = Color(0xFF71767B), fontSize = 15.sp) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent
                        ),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp, max = 130.dp)
                    )

                    if (selectedGifUrl != null) {
                        Box(
                            modifier = Modifier
                                .padding(bottom = 8.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF121418))
                        ) {
                            AsyncImage(
                                model = selectedGifUrl,
                                imageLoader = gifLoader,
                                contentDescription = "Selected GIF",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().height(130.dp)
                            )
                            Text(
                                text = "Remove GIF",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xAA000000))
                                    .clickable { selectedGifUrl = null }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // GIPHY Icon ONLY for Comments
                        Icon(
                            painter = painterResource(id = R.drawable.ic_gif),
                            contentDescription = "Select GIPHY GIF",
                            tint = if (selectedGifUrl != null) Color(0xFF38BDF8) else Color(0xFF71767B),
                            modifier = Modifier.size(24.dp).clickable { showGiphySheet = true }
                        )

                        val canPost = commentText.isNotBlank() || selectedGifUrl != null
                        Button(
                            onClick = {
                                if (canPost) {
                                    onSubmitComment(commentText, selectedGifUrl)
                                    commentText = ""
                                    selectedGifUrl = null
                                    onDismiss()
                                }
                            },
                            enabled = canPost,
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color.White, disabledContainerColor = Color(0xFF2C2F36)),
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            Text("Post", color = if (canPost) Color.Black else Color(0xFF71767B), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(20.dp))
        }

        if (showGiphySheet) {
            GiphyCommentPickerSheet(
                onDismiss = { showGiphySheet = false },
                onGifSelected = { gifUrl -> selectedGifUrl = gifUrl }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewThreadBottomSheet(
    currentUser: ProfileRow,
    onDismiss: () -> Unit,
    onPublishWithMedia: (String, List<String>) -> Unit,
    onPublishPoll: (String, String, List<String>, Boolean, Boolean, Int?) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var draftText by remember { mutableStateOf("") }
    var isPollMode by remember { mutableStateOf(false) }
    var pollQuestion by remember { mutableStateOf("") }
    val pollOptions = remember { mutableStateListOf("", "") }
    var isMultipleChoice by remember { mutableStateOf(false) }
    var isQuizMode by remember { mutableStateOf(false) }
    var correctOptionIdx by remember { mutableIntStateOf(0) }

    // 10-Photo Limit Selection State (ONLY for Posts)
    val selectedPhotos = remember { mutableStateListOf<String>() }
    var showPostPhotoPicker by remember { mutableStateOf(false) }

    val validOptions = pollOptions.map { it.trim() }.filter { it.isNotEmpty() }
    val canPublish = if (isPollMode) {
        (pollQuestion.isNotBlank() || draftText.isNotBlank()) && validOptions.size >= 2
    } else {
        draftText.isNotBlank() || selectedPhotos.isNotEmpty()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = Color(0xFF121316)
    ) {
        Column(modifier = Modifier.fillMaxWidth().imePadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Cancel", color = Color(0xFF71767B), modifier = Modifier.clickable { onDismiss() })
                Text(if (isPollMode) "New poll" else "New thread", color = Color.White, style = MaterialTheme.typography.titleMedium)
                Button(
                    onClick = {
                        if (isPollMode && canPublish) {
                            val finalQuestion = pollQuestion.trim().ifBlank { draftText.trim() }
                            onPublishPoll(draftText, finalQuestion, validOptions, isMultipleChoice, isQuizMode, correctOptionIdx)
                        } else if (canPublish) {
                            onPublishWithMedia(draftText, selectedPhotos.toList())
                        }
                    },
                    enabled = canPublish,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, disabledContainerColor = Color(0xFF2C2F36)),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text("Post", color = if (canPublish) Color.Black else Color(0xFF71767B), fontWeight = FontWeight.Bold)
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircleAvatar(initial = currentUser.displayName.take(1), sizeDp = 36, bgColor = Color(0xFF2563EB), avatarUrl = currentUser.avatarUrl)
                Column(modifier = Modifier.weight(1f)) {
                    OutlinedTextField(
                        value = draftText,
                        onValueChange = { if (it.length <= 500) draftText = it },
                        placeholder = {
                            Text(
                                text = if (isPollMode) "Add context or poll question..." else "Start a thread...",
                                color = Color(0xFF71767B)
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent
                        ),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp, max = 120.dp)
                    )

                    // Horizontal Preview Strip for up to 10 Selected Photos
                    if (!isPollMode && selectedPhotos.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                        ) {
                            items(selectedPhotos, key = { it }) { uriStr ->
                                val thumb = loadSampledBitmap(uriStr, reqSizePx = 240)
                                Box(
                                    modifier = Modifier
                                        .size(92.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color(0xFF1C1E22))
                                ) {
                                    if (thumb != null) {
                                        Image(
                                            bitmap = thumb,
                                            contentDescription = "Selected Post Photo",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(4.dp)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xBB000000))
                                            .clickable { selectedPhotos.remove(uriStr) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("×", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    if (isPollMode) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0xFF1A1D23))
                                .border(1.dp, Color(0xFF2B303A), RoundedCornerShape(16.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = pollQuestion,
                                onValueChange = { if (it.length <= 200) pollQuestion = it },
                                placeholder = { Text("Ask a question...", color = Color(0xFF71767B), fontSize = 14.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedContainerColor = Color(0xFF121418),
                                    unfocusedContainerColor = Color(0xFF121418),
                                    focusedBorderColor = Color(0xFF38BDF8),
                                    unfocusedBorderColor = Color(0xFF2B303A)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )

                            pollOptions.forEachIndexed { idx, optVal ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (isQuizMode) {
                                        Box(
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .background(if (correctOptionIdx == idx) Color(0xFF00BA7C) else Color(0xFF262A32))
                                                .clickable { correctOptionIdx = idx },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("✓", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    OutlinedTextField(
                                        value = optVal,
                                        onValueChange = { if (it.length <= 100) pollOptions[idx] = it },
                                        placeholder = { Text("Option ${idx + 1}", color = Color(0xFF71767B), fontSize = 13.sp) },
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedTextColor = Color.White,
                                            unfocusedTextColor = Color.White,
                                            focusedContainerColor = Color(0xFF121418),
                                            unfocusedContainerColor = Color(0xFF121418),
                                            focusedBorderColor = Color(0xFF4B5563),
                                            unfocusedBorderColor = Color(0xFF2B303A)
                                        ),
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }

                            if (pollOptions.size < 4) {
                                Text(
                                    text = "+ Add option",
                                    color = Color(0xFF38BDF8),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clickable { pollOptions.add("") }.padding(vertical = 2.dp)
                                )
                            }

                            HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2B303A))

                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = isMultipleChoice,
                                    onClick = {
                                        isMultipleChoice = !isMultipleChoice
                                        if (isMultipleChoice) isQuizMode = false
                                    },
                                    label = { Text("Multiple answers", fontSize = 12.sp) }
                                )
                                FilterChip(
                                    selected = isQuizMode,
                                    onClick = {
                                        isQuizMode = !isQuizMode
                                        if (isQuizMode) isMultipleChoice = false
                                    },
                                    label = { Text("Quiz mode", fontSize = 12.sp) }
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Post Toolbar: 10-Photo Picker Icon + Poll Toggle Icon
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_media),
                                contentDescription = "Select up to 10 Photos",
                                tint = if (selectedPhotos.isNotEmpty() && !isPollMode) Color(0xFF38BDF8) else Color(0xFF71767B),
                                modifier = Modifier.size(23.dp).clickable {
                                    isPollMode = false
                                    showPostPhotoPicker = true
                                }
                            )
                            Icon(
                                painter = painterResource(id = R.drawable.ic_poll),
                                contentDescription = "Create Poll",
                                tint = if (isPollMode) Color(0xFF38BDF8) else Color(0xFF71767B),
                                modifier = Modifier.size(23.dp).clickable {
                                    isPollMode = !isPollMode
                                    if (isPollMode) selectedPhotos.clear()
                                }
                            )
                            if (selectedPhotos.isNotEmpty() && !isPollMode) {
                                Text(
                                    text = "${selectedPhotos.size}/10 photos",
                                    color = Color(0xFF38BDF8),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                        Text("${500 - draftText.length}", color = Color(0xFF71767B), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }

        if (showPostPhotoPicker) {
            PostMultiPhotoPickerSheet(
                initialSelected = selectedPhotos.toList(),
                onDismiss = { showPostPhotoPicker = false },
                onConfirmSelection = { chosen ->
                    selectedPhotos.clear()
                    selectedPhotos.addAll(chosen.take(10))
                }
            )
        }
    }
}

@Composable
fun CircleAvatar(initial: String, sizeDp: Int, bgColor: Color, avatarUrl: String = "", onClick: (() -> Unit)? = null) {
    val isRemote = avatarUrl.startsWith("http://") || avatarUrl.startsWith("https://")
    val bmp = if (!isRemote) loadSampledBitmap(avatarUrl, reqSizePx = sizeDp * 3) else null
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(bgColor)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (isRemote) {
            AsyncImage(model = avatarUrl, contentDescription = "Avatar", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else if (bmp != null) {
            Image(bitmap = bmp, contentDescription = "Avatar", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(text = initial, color = Color.White, style = MaterialTheme.typography.titleMedium, fontSize = (sizeDp * 0.42).sp)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FeedScreen(
    repo: TyGramRepository,
    threads: List<ThreadRowModel>,
    listState: LazyListState = rememberLazyListState(),
    hideLikeCounts: Boolean,
    onOpenThread: (ThreadRowModel) -> Unit,
    onOpenUser: (String) -> Unit,
    onOpenFollowConnections: (String, Int) -> Unit = { _, _ -> },
    onReplyClick: (ThreadRowModel) -> Unit,
    onToggleLike: (String) -> Unit,
    onToggleRepost: (String) -> Unit,
    onVotePoll: (String, String) -> Unit = { _, _ -> },
    onMoreClick: (ThreadRowModel) -> Unit = {}
) {
    // Windowed Pagination: Show 3 post cards initially, load 3 more when near bottom
    var visibleCount by remember { mutableIntStateOf(3) }
    var isLoadingMore by remember { mutableStateOf(false) }

    var feedTab by remember { mutableIntStateOf(0) } // 0 = For you (Rust AI), 1 = Following
    val activeFeedSource = remember(feedTab, threads.size, repo.followingUserIds.size) {
        if (feedTab == 0) repo.getRankedForYouThreads() else repo.getFollowingFeedThreads()
    }

    val clampedVisibleCount = visibleCount.coerceAtMost(activeFeedSource.size)
    val visibleThreads = remember(activeFeedSource.size, clampedVisibleCount, activeFeedSource.firstOrNull()?.id, feedTab) {
        activeFeedSource.take(clampedVisibleCount)
    }
    val hasMorePosts = clampedVisibleCount < activeFeedSource.size

    val shouldLoadMore by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val totalItems = layoutInfo.totalItemsCount
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            totalItems > 0 && lastVisible >= (totalItems - 2)
        }
    }

    LaunchedEffect(shouldLoadMore, hasMorePosts) {
        if (shouldLoadMore && hasMorePosts && !isLoadingMore) {
            isLoadingMore = true
            kotlinx.coroutines.delay(180)
            visibleCount = (visibleCount + 3).coerceAtMost(activeFeedSource.size)
            isLoadingMore = false
        }
    }

    val shimmerBrush = rememberSharedShimmerBrush()
    val nativeEngines = remember {
        val rust = runCatching { NativeBridge.getRustEngineStatus() }.getOrDefault("Rust Core Ready")
        val cpp = runCatching { NativeBridge.getCppEngineVersion() }.getOrDefault("C++ Media Ready")
        "$rust • $cpp"
    }
    val telemetrySummary = StartupCoordinator.formatTelemetrySummary()
    val statusText = "$nativeEngines • $telemetrySummary"

    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        item(key = "engine_banner") {
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFF71767B),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            // For you (Rust Ranked) vs Following Switcher
            Row(modifier = Modifier.fillMaxWidth()) {
                listOf("For you", "Following").forEachIndexed { idx, label ->
                    val isSel = feedTab == idx
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                feedTab = idx
                                visibleCount = 3
                            }
                            .padding(top = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = label,
                            color = if (isSel) Color.White else Color(0xFF71767B),
                            fontSize = 14.sp,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(if (isSel) Color.White else Color(0xFF2F3336))
                        )
                    }
                }
            }
        }

        if (visibleThreads.isEmpty()) {
            item(key = "empty_live_feed") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 64.dp, horizontal = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "No threads yet",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Connected to live Supabase. Tap + below to publish the first thread or poll.",
                        color = Color(0xFF71767B),
                        fontSize = 14.sp
                    )
                }
            }
        }

        items(visibleThreads, key = { it.id }) { post ->
            Column(modifier = Modifier.animateItem()) {
                ThreadRow(
                    post = post,
                    hideLikeCounts = hideLikeCounts,
                    onClick = { onOpenThread(post) },
                    onUserClick = { onOpenUser(post.authorId) },
                    onReply = { onReplyClick(post) },
                    onToggleLike = { onToggleLike(post.id) },
                    onToggleRepost = { onToggleRepost(post.id) },
                    onVotePoll = { oid -> onVotePoll(post.id, oid) },
                    onMoreClick = { onMoreClick(post) },
                    onToggleBookmark = { repo.toggleBookmark(post.id) },
                    allThreadsLookup = { qid -> repo.threads.find { it.id == qid } },
                    onOpenQuotedThread = { qPost -> onOpenThread(qPost) }
                )
                HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336))
            }
        }

        if (hasMorePosts) {
            item(key = "pagination_footer") {
                ThreadSkeletonCard(shimmerBrush = shimmerBrush)
            }
        }
    }
}

@Composable
fun SearchScreen(
    repo: TyGramRepository,
    threads: List<ThreadRowModel>,
    hideLikeCounts: Boolean,
    onOpenThread: (ThreadRowModel) -> Unit,
    onOpenUser: (String) -> Unit,
    onReplyClick: (ThreadRowModel) -> Unit,
    onToggleLike: (String) -> Unit,
    onToggleRepost: (String) -> Unit,
    onVotePoll: (String, String) -> Unit = { _, _ -> },
    onMoreClick: (ThreadRowModel) -> Unit = {}
) {
    var query by remember { mutableStateOf("") }
    val trimmedQuery = query.trim()

    var remoteMatchedUser by remember { mutableStateOf<ProfileRow?>(null) }
    LaunchedEffect(trimmedQuery) {
        remoteMatchedUser = if (trimmedQuery.isNotEmpty() && SupabaseConfig.isLiveConnected) {
            SupabaseRemoteClient.searchUsersRemote(trimmedQuery, repo.supabaseAccessToken.value)
                .firstOrNull {
                    val clean = trimmedQuery.removePrefix("@").lowercase()
                    it.username.lowercase() == clean || it.displayName.lowercase() == clean
                }
        } else null
    }
    val exactUser = remoteMatchedUser ?: remember(trimmedQuery, repo.threads.size, repo.currentUser.value) {
        repo.findExactUserMatch(trimmedQuery)
    }

    val filteredThreads = remember(trimmedQuery, threads) {
        if (trimmedQuery.isEmpty()) emptyList()
        else {
            val cleanHandle = trimmedQuery.removePrefix("@")
            threads.filter {
                NativeBridge.fastMatchQuery(it.content, trimmedQuery) ||
                    NativeBridge.fastMatchQuery(it.author.displayName, cleanHandle) ||
                    NativeBridge.fastMatchQuery(it.author.username, cleanHandle)
            }
        }
    }

    val isQuerySaved = repo.savedSearches.any { it.equals(trimmedQuery, ignoreCase = true) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Rounded Search Bar with Clear Button
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search exact username, name, or threads", color = Color(0xFF71767B)) },
            leadingIcon = {
                Icon(
                    painter = painterResource(id = R.drawable.ic_nav_search),
                    contentDescription = "Search",
                    tint = Color(0xFF71767B),
                    modifier = Modifier.size(20.dp)
                )
            },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    Text(
                        text = "Clear",
                        color = Color(0xFF38BDF8),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .clickable { query = "" }
                    )
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = Color(0xFF38BDF8),
                unfocusedBorderColor = Color(0xFF2F3336),
                focusedContainerColor = Color(0xFF16181C),
                unfocusedContainerColor = Color(0xFF16181C)
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
        )

        // Save Search Bar when user has typed a query
        if (trimmedQuery.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Results for \"$trimmedQuery\"",
                    color = Color(0xFF71767B),
                    fontSize = 12.sp
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isQuerySaved) Color(0xFF1E293B) else Color(0xFF16181C))
                        .border(1.dp, if (isQuerySaved) Color(0xFF38BDF8) else Color(0xFF2F3336), RoundedCornerShape(14.dp))
                        .clickable { repo.toggleSavedSearch(trimmedQuery) }
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = if (isQuerySaved) "Saved" else "+ Save search",
                        color = if (isQuerySaved) Color(0xFF38BDF8) else Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }

        if (trimmedQuery.isEmpty()) {
            // Saved Searches Section when Search Bar is empty
            Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                Text(
                    text = "Saved searches",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
                if (repo.savedSearches.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No saved searches yet. Type a username or keyword to save it.",
                            color = Color(0xFF71767B),
                            fontSize = 14.sp
                        )
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(repo.savedSearches, key = { it }) { savedTerm ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { query = savedTerm }
                                    .padding(vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_nav_search),
                                        contentDescription = null,
                                        tint = Color(0xFF71767B),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = savedTerm,
                                        color = Color.White,
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                }
                                Text(
                                    text = "×",
                                    color = Color(0xFF71767B),
                                    fontSize = 18.sp,
                                    modifier = Modifier
                                        .clickable { repo.savedSearches.remove(savedTerm) }
                                        .padding(horizontal = 8.dp)
                                )
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336))
                        }
                    }
                }
            }
        } else if (exactUser == null && filteredThreads.isEmpty()) {
            // Clean Placeholder Only when Search Does Not Match Anything
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF16181C)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_nav_search),
                        contentDescription = null,
                        tint = Color(0xFF71767B),
                        modifier = Modifier.size(26.dp)
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "No matches found",
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "No user or thread matched \"$trimmedQuery\". Try searching an exact username or display name.",
                    color = Color(0xFF71767B),
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                // Exact User Match Card with Circle Profile Picture
                if (exactUser != null) {
                    item(key = "exact_user_${exactUser.id}") {
                        val isFollowing = exactUser.id in repo.followingUserIds
                        val isMe = exactUser.id == repo.currentUser.value.id

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color(0xFF121418))
                                .border(1.dp, Color(0xFF262A32), RoundedCornerShape(18.dp))
                                .clickable { onOpenUser(exactUser.id) }
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircleAvatar(
                                initial = exactUser.displayName.take(1),
                                sizeDp = 50,
                                bgColor = Color(0xFF1D9BF0),
                                avatarUrl = exactUser.avatarUrl
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = exactUser.displayName,
                                        color = Color.White,
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    if (exactUser.isVerified) {
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Icon(
                                            painter = painterResource(id = R.drawable.ic_verified),
                                            contentDescription = "Verified",
                                            tint = Color.Unspecified,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "@${exactUser.username} • ${exactUser.followersCount} followers",
                                    color = Color(0xFF71767B),
                                    fontSize = 13.sp
                                )
                            }
                            if (!isMe) {
                                Button(
                                    onClick = { repo.toggleFollow(exactUser.id) },
                                    shape = RoundedCornerShape(18.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isFollowing) Color(0xFF1F232B) else Color.White
                                    ),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = followLabel(followUiState(isFollowing, repo.followsYou(exactUser.id))),
                                        color = if (isFollowing) Color.White else Color.Black,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                items(filteredThreads, key = { it.id }) { post ->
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
    }
}

@Composable
fun InboxScreen(
    items: List<NotificationRow>,
    followingIds: List<String> = emptyList(),
    onOpenUser: (String) -> Unit,
    onOpenThreadId: (String) -> Unit
) {
    if (items.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text(
                text = "No notifications yet",
                color = Color(0xFF71767B),
                style = MaterialTheme.typography.bodyLarge
            )
        }
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(items, key = { it.id }) { item ->
            val actionLabel = when (item.type) {
                "like" -> "liked your thread"
                "reply" -> "replied to you"
                "repost" -> "reposted your thread"
                "follow" -> if (item.actor.id in followingIds) "followed you back" else "followed you"
                else -> "interacted with you"
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        if (item.threadId != null) onOpenThreadId(item.threadId) else onOpenUser(item.actor.id)
                    }
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircleAvatar(initial = item.actor.displayName.take(1), sizeDp = 38, bgColor = Color(0xFF2F3336), onClick = { onOpenUser(item.actor.id) })
                Column(modifier = Modifier.weight(1f)) {
                    Row {
                        Text(item.actor.displayName, color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.clickable { onOpenUser(item.actor.id) })
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(actionLabel, color = Color(0xFF71767B), style = MaterialTheme.typography.bodyLarge)
                    }
                    Text(item.snippet, color = Color(0xFF71767B), style = MaterialTheme.typography.labelMedium)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(item.timeAgo, color = Color(0xFF71767B), style = MaterialTheme.typography.labelMedium)
                    if (!item.isRead) {
                        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(Color(0xFF1D9BF0)))
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF2F3336))
        }
    }
}

@Composable
fun ProfileScreen(
    profile: ProfileRow,
    onOpenFollowConnections: (String, Int) -> Unit = { _, _ -> },
    onEditProfileClick: () -> Unit = {},
    userThreads: List<ThreadRowModel>,
    hideLikeCounts: Boolean,
    onOpenThread: (ThreadRowModel) -> Unit,
    onOpenUser: (String) -> Unit,
    onReplyClick: (ThreadRowModel) -> Unit,
    onToggleLike: (String) -> Unit,
    onToggleRepost: (String) -> Unit,
    onVotePoll: (String, String) -> Unit = { _, _ -> },
    onMoreClick: (ThreadRowModel) -> Unit = {}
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
                                Icon(painter = painterResource(id = R.drawable.ic_verified), contentDescription = "Verified", tint = Color.Unspecified, modifier = Modifier.size(18.dp))
                            }
                            if (profile.isPrivate) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(painter = painterResource(id = R.drawable.ic_lock), contentDescription = "Private", tint = Color(0xFF71767B), modifier = Modifier.size(16.dp))
                            }
                        }
                        Text("@${profile.username}", color = Color(0xFF71767B), style = MaterialTheme.typography.bodyLarge)
                    }
                    CircleAvatar(initial = profile.displayName.take(1), sizeDp = 64, bgColor = Color(0xFF1D9BF0), avatarUrl = profile.avatarUrl)
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(profile.bio, color = Color(0xFFE7E9EA), style = MaterialTheme.typography.bodyLarge)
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
                        text = "  •  ${profile.threadsCount} threads",
                        color = Color(0xFF71767B),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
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

@Composable
fun ThreadRow(
    post: ThreadRowModel,
    hideLikeCounts: Boolean,
    onClick: () -> Unit = {},
    onUserClick: () -> Unit = {},
    onReply: () -> Unit = {},
    onToggleLike: () -> Unit = {},
    onToggleRepost: () -> Unit = {},
    onVotePoll: (String) -> Unit = {},
    onMoreClick: () -> Unit = {},
    onToggleBookmark: () -> Unit = {},
    allThreadsLookup: ((String) -> ThreadRowModel?)? = null,
    onOpenQuotedThread: ((ThreadRowModel) -> Unit)? = null
) {
    val gifLoader = rememberGifImageLoader()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick() }
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircleAvatar(initial = post.author.displayName.take(1), sizeDp = 40, bgColor = Color(0xFF1D9BF0), avatarUrl = post.author.avatarUrl, onClick = onUserClick)
            Spacer(modifier = Modifier.height(8.dp))
            Box(modifier = Modifier.width(2.dp).height(38.dp).background(Color(0xFF2F3336)))
        }

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(post.author.displayName, color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.clickable { onUserClick() })
                if (post.author.isVerified) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(painter = painterResource(id = R.drawable.ic_verified), contentDescription = "Verified", tint = Color.Unspecified, modifier = Modifier.size(16.dp))
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text("@${post.author.username}", color = Color(0xFF71767B), style = MaterialTheme.typography.labelMedium, modifier = Modifier.clickable { onUserClick() })
                Spacer(modifier = Modifier.weight(1f))
                if (post.isPinned) {
                    Text("Pinned", color = Color(0xFF38BDF8), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(post.timeAgo, color = Color(0xFF71767B), style = MaterialTheme.typography.labelMedium)
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    painter = painterResource(id = R.drawable.ic_more),
                    contentDescription = "More options",
                    tint = Color(0xFF71767B),
                    modifier = Modifier.size(18.dp).clickable { onMoreClick() }
                )
            }

            if (post.content.isNotBlank()) {
                Spacer(modifier = Modifier.height(5.dp))
                Text(post.content, color = Color(0xFFE7E9EA), style = MaterialTheme.typography.bodyLarge)
            }

            // Cached Multi-Photo Carousel (Up to 10 Local Photos)
            if (post.mediaPaths.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                if (post.mediaPaths.size == 1) {
                    val singleBmp = loadSampledBitmap(post.mediaPaths[0], reqSizePx = 720)
                    if (singleBmp != null) {
                        Image(
                            bitmap = singleBmp,
                            contentDescription = "Post Photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .border(0.5.dp, Color(0xFF2F3336), RoundedCornerShape(16.dp))
                        )
                    }
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        items(post.mediaPaths, key = { it }) { path ->
                            val bmp = loadSampledBitmap(path, reqSizePx = 480)
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = "Post Photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(width = 210.dp, height = 230.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .border(0.5.dp, Color(0xFF2F3336), RoundedCornerShape(16.dp))
                                )
                            }
                        }
                    }
                }
            }

            // Animated GIPHY GIF Attachment in Comments
            if (!post.gifUrl.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                AsyncImage(
                    model = post.gifUrl,
                    imageLoader = gifLoader,
                    contentDescription = "Comment GIF",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .border(0.5.dp, Color(0xFF2F3336), RoundedCornerShape(16.dp))
                )
            }

            // Embedded Quoted Thread Card
            if (post.quoteThreadId != null) {
                val quotedTarget = allThreadsLookup?.invoke(post.quoteThreadId)
                if (quotedTarget != null) {
                    QuotedThreadPreviewCard(
                        quotedPost = quotedTarget,
                        onClick = { onOpenQuotedThread?.invoke(quotedTarget) }
                    )
                }
            }

            // Interactive Animated Poll Card
            if (post.poll != null) {
                AnimatedThreadPollCard(poll = post.poll, onVoteOption = onVotePoll)
            }

            Spacer(modifier = Modifier.height(14.dp))

            val rowContext = LocalContext.current
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    ActionStat(iconRes = R.drawable.ic_reply, countText = post.repliesCount.toString(), label = "Reply", tint = Color(0xFF8B9096), onClick = onReply)
                    ActionStat(iconRes = R.drawable.ic_repost, countText = post.repostsCount.toString(), label = "Repost", tint = if (post.isRepostedByMe) Color(0xFF00BA7C) else Color(0xFF8B9096), onClick = onToggleRepost)
                    AnimatedHeartButton(isLiked = post.isLikedByMe, countText = if (hideLikeCounts) "" else post.likesCount.toString(), onToggleLike = onToggleLike)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painter = painterResource(id = if (post.isBookmarkedByMe) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark),
                        contentDescription = "Save thread",
                        tint = if (post.isBookmarkedByMe) Color(0xFF1D9BF0) else Color(0xFF8B9096),
                        modifier = Modifier.size(19.dp).clickable { onToggleBookmark() }
                    )
                    Icon(
                        painter = painterResource(id = R.drawable.ic_share),
                        contentDescription = "Share thread",
                        tint = Color(0xFF8B9096),
                        modifier = Modifier.size(19.dp).clickable {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, "@${post.author.username} on TyGram: ${post.content}")
                            }
                            rowContext.startActivity(Intent.createChooser(sendIntent, "Share thread"))
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun AnimatedHeartButton(isLiked: Boolean, countText: String, onToggleLike: () -> Unit) {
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
        modifier = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
            val nextLiked = !isLiked
            onToggleLike()
            scope.launch {
                heartScale.snapTo(0.75f)
                heartScale.animateTo(1.42f, tween(130, easing = FastOutSlowInEasing))
                heartScale.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium))
            }
            if (nextLiked) {
                scope.launch {
                    showFloatingHearts = true
                    burstProgress.snapTo(0f)
                    burstProgress.animateTo(1f, tween(620, easing = FastOutSlowInEasing))
                    showFloatingHearts = false
                }
            }
        }
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (showFloatingHearts) {
                val p = burstProgress.value
                val alphaVal = (1f - p).coerceIn(0f, 1f)
                listOf(
                    Triple(-14f, -34f, 0.55f),
                    Triple(13f, -38f, 0.50f),
                    Triple(-7f, -46f, 0.42f),
                    Triple(8f, -28f, 0.45f)
                ).forEach { (dx, dy, scaleFactor) ->
                    Icon(
                        painter = filledPainter,
                        contentDescription = null,
                        tint = Color(0xFFF91880),
                        modifier = Modifier.size(16.dp).graphicsLayer {
                            translationX = dx * p * density
                            translationY = dy * p * density
                            scaleX = scaleFactor * (1f + 0.25f * p)
                            scaleY = scaleFactor * (1f + 0.25f * p)
                            alpha = alphaVal
                        }
                    )
                }
            }

            Icon(
                painter = if (isLiked) filledPainter else outlinePainter,
                contentDescription = "Like",
                tint = if (isLiked) Color(0xFFF91880) else activeTint,
                modifier = Modifier.size(21.dp).graphicsLayer { scaleX = heartScale.value; scaleY = heartScale.value }
            )
        }

        if (countText.isNotEmpty()) {
            Text(text = countText, color = activeTint, fontSize = 14.sp, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun ActionStat(iconRes: Int, countText: String, label: String, tint: Color, onClick: () -> Unit = {}) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        modifier = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick() }
    ) {
        Icon(painter = painterResource(id = iconRes), contentDescription = label, tint = tint, modifier = Modifier.size(21.dp))
        if (countText.isNotEmpty()) {
            Text(text = countText, color = tint, fontSize = 14.sp, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.labelMedium)
        }
    }
}
