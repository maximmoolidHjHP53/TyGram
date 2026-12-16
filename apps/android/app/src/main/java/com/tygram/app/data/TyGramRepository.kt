package com.tygram.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import com.tygram.app.GoogleAuthResult
import com.tygram.app.NativeBridge
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

class TyGramRepository {
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    var appContextForNotifications: Context? = null
    private var realtimeSyncJob: Job? = null
    private val realtimeEngine = SupabaseRealtimeEngine { table, eventType, record ->
        handleRealtimeDelta(table, eventType, record)
    }

    val isAuthenticated = mutableStateOf(false)
    val supabaseAccessToken = mutableStateOf<String?>(null)
    val supabaseRefreshToken = mutableStateOf<String?>(null)
    private var hasHydratedInitialCache = false

    val currentUser = mutableStateOf(
        ProfileRow(
            id = "",
            username = "",
            displayName = ""
        )
    )

    val settings = mutableStateOf(UserSettingsRow(userId = ""))

    // 100% Real Data Lists (Zero Mock Threads, Zero Fake Accounts, Zero Fake Notifications)
    val threads = mutableStateListOf<ThreadRowModel>()
    val notifications = mutableStateListOf<NotificationRow>()
    val unreadNotificationsCount = mutableStateOf(0)
    val unreadHomeFeedCount = mutableStateOf(0)
    val blockedUserIds = mutableStateListOf<String>()
    val mutedUserIds = mutableStateListOf<String>()
    val followingUserIds = mutableStateListOf<String>()
    val followerUserIds = mutableStateListOf<String>()
    val savedSearches = mutableStateListOf<String>()

    fun getVisibleRootThreads(): List<ThreadRowModel> {
        return threads.filter {
            it.parentId == null &&
                it.authorId !in blockedUserIds &&
                it.authorId !in mutedUserIds
        }
    }

    /** Loads one thread plus its direct replies from the server and merges them into memory. Nothing local is removed. */
    suspend fun loadThreadWithReplies(threadId: String) {
        if (threadId.isBlank() || threadId.startsWith("temp_")) return
        val fetched = SupabaseRemoteClient.fetchLiveFeedFlat(currentUser.value.id, supabaseAccessToken.value, "id=eq.$threadId&limit=1")
        if (fetched.isEmpty()) return
        withContext(Dispatchers.Main) {
            fetched.forEach { row ->
                val idx = threads.indexOfFirst { it.id == row.id }
                if (idx != -1) threads[idx] = row else threads.add(row)
            }
        }
        appContextForNotifications?.let { persistToCache(it) }
    }

    fun getRepliesForThread(threadId: String): List<ThreadRowModel> {
        return threads.filter {
            it.parentId == threadId && it.authorId !in blockedUserIds
        }
    }

    fun getRankedForYouThreads(): List<ThreadRowModel> {
        val visible = getVisibleRootThreads()
        if (visible.size <= 1) return visible
        val count = visible.size
        val likesArr = IntArray(count) { visible[it].likesCount }
        val repliesArr = IntArray(count) { visible[it].repliesCount }
        val repostsArr = IntArray(count) { visible[it].repostsCount }
        val agesArr = LongArray(count) { i ->
            val t = visible[i].timeAgo
            if (t == "Just now" || t == "now") 1L else t.filter { it.isDigit() }.toLongOrNull() ?: 10L
        }
        val verifiedArr = IntArray(count) { if (visible[it].author.isVerified) 1 else 0 }
        val scores = NativeBridge.safeRankBatch(likesArr, repliesArr, repostsArr, agesArr, verifiedArr)
        return visible.indices
            .sortedByDescending { scores[it] }
            .map { visible[it] }
    }

    // Google Sign-In -> Upsert Real Supabase Profile & Sync Live Feed, Settings, Following & Notifications
    fun signInWithGoogle(auth: GoogleAuthResult) {
        threads.clear()
        notifications.clear()
        followingUserIds.clear()
        appContextForNotifications?.let { LocalDiskCacheStore.clearAll(it) }
        val rawHandle = auth.email.substringBefore("@").lowercase().replace(Regex("[^a-z0-9_.]"), "")
        val safeUsername = if (rawHandle.length >= 3) rawHandle else "user_${auth.userId.takeLast(6)}"
        val initialProfile = ProfileRow(
            id = auth.userId,
            username = safeUsername,
            displayName = auth.displayName.ifBlank { safeUsername },
            avatarUrl = auth.avatarUrl
        )
        currentUser.value = initialProfile
        settings.value = UserSettingsRow(userId = auth.userId)
        supabaseAccessToken.value = auth.supabaseAccessToken
        supabaseRefreshToken.value = auth.supabaseRefreshToken
        appContextForNotifications?.let { LocalDiskCacheStore.saveRefreshToken(it, auth.supabaseRefreshToken) }
        startSessionRefresher()
        isAuthenticated.value = true
        realtimeEngine.start(auth.supabaseAccessToken)
        StartupCoordinator.isSocketLive = true

        repoScope.launch {
            val remoteProfile = SupabaseRemoteClient.fetchOrCreateProfile(
                userId = auth.userId,
                defaultUsername = safeUsername,
                defaultDisplayName = initialProfile.displayName,
                defaultAvatar = auth.avatarUrl,
                accessToken = auth.supabaseAccessToken
            )
            if (remoteProfile != null) {
                withContext(Dispatchers.Main) { currentUser.value = remoteProfile }
            }

            val remoteSettings = SupabaseRemoteClient.fetchUserSettings(auth.userId, auth.supabaseAccessToken)
            if (remoteSettings != null) {
                withContext(Dispatchers.Main) { settings.value = remoteSettings }
            }

            val followingList = SupabaseRemoteClient.fetchFollowing(auth.userId, auth.supabaseAccessToken)
            withContext(Dispatchers.Main) {
                followingUserIds.clear()
                followingUserIds.addAll(followingList.map { it.id })
            }

            reloadFollowerIds()
            refreshAllFromSupabase()
        }
    }

    private val refreshMutex = kotlinx.coroutines.sync.Mutex()
    private var refresherStarted = false

    private fun tokenExpiresSoon(token: String?): Boolean {
        if (token.isNullOrBlank()) return true
        return runCatching {
            val payload = token.split(".")[1]
            val decoded = android.util.Base64.decode(
                payload,
                android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP
            )
            val exp = org.json.JSONObject(String(decoded, Charsets.UTF_8)).optLong("exp", 0L)
            exp - System.currentTimeMillis() / 1000L < 120L
        }.getOrDefault(true)
    }

    suspend fun ensureFreshSession() {
        if (!tokenExpiresSoon(supabaseAccessToken.value)) return
        refreshMutex.lock()
        try {
            if (!tokenExpiresSoon(supabaseAccessToken.value)) return
            val rt = supabaseRefreshToken.value ?: return
            val pair = SupabaseRemoteClient.refreshSession(rt) ?: return
            withContext(Dispatchers.Main) {
                supabaseAccessToken.value = pair.first
                supabaseRefreshToken.value = pair.second
            }
            appContextForNotifications?.let { LocalDiskCacheStore.saveRefreshToken(it, pair.second) }
            realtimeEngine.updateAccessToken(pair.first)
        } finally {
            refreshMutex.unlock()
        }
    }

    fun startSessionRefresher() {
        if (refresherStarted) return
        refresherStarted = true
        realtimeEngine.tokenProvider = { ensureFreshSession(); supabaseAccessToken.value }
        repoScope.launch {
            while (true) {
                delay(45L * 60L * 1000L)
                ensureFreshSession()
            }
        }
    }

    suspend fun refreshAllFromSupabase() {
        if (!SupabaseConfig.isLiveConnected) return
        ensureFreshSession()
        val uid = currentUser.value.id
        val token = supabaseAccessToken.value
        StartupCoordinator.isRevalidating = true

        val liveThreads = SupabaseRemoteClient.fetchLiveFeedFlat(uid, token)

        // Keep the signed-in profile's counters in step with the server, so a recount shows on this phone.
        val cached = currentUser.value
        if (uid.isNotBlank()) {
            SupabaseRemoteClient.fetchOrCreateProfile(
                userId = uid,
                defaultUsername = cached.username,
                defaultDisplayName = cached.displayName,
                defaultAvatar = cached.avatarUrl,
                accessToken = token
            )?.let { fresh ->
                withContext(Dispatchers.Main) { currentUser.value = fresh }
            }
        }
        SupabaseRemoteClient.lastFeedError?.let { err ->
            appContextForNotifications?.let { ctx ->
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(ctx, "Feed failed: $err", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
        val liveNotifs = SupabaseRemoteClient.fetchNotificationsFlat(uid, token)

        withContext(Dispatchers.Main) {
            val prevIds = notifications.map { it.id }.toSet()
            val newlyArrived = if (prevIds.isNotEmpty()) liveNotifs.filter { it.id !in prevIds && !it.isRead } else emptyList()

            if (liveThreads.isNotEmpty()) {
                val liveIds = liveThreads.map { it.id }.toSet()
                // Keep unsent posts and local replies the server page did not return, so nothing already shown disappears.
                val keep = threads.filter { it.id.startsWith("temp_") || (it.parentId != null && it.id !in liveIds) }
                threads.clear()
                threads.addAll(keep)
                threads.addAll(liveThreads)
            }
            notifications.clear()
            notifications.addAll(liveNotifs)
            unreadNotificationsCount.value = liveNotifs.count { !it.isRead }

            val ctx = appContextForNotifications
            if (ctx != null && newlyArrived.isNotEmpty()) {
                val settingsSnapshot = settings.value
                val followingSnapshot = followingUserIds.toSet()
                repoScope.launch {
                    newlyArrived.forEach { n ->
                        val snippetText = n.threadId?.let { tid -> liveThreads.find { it.id == tid }?.content } ?: ""
                        val isMutual = n.type == "follow" && n.actor.id in followingSnapshot
                        NativePhoneNotifier.dispatchSystemNotification(
                            context = ctx,
                            type = n.type,
                            actorName = n.actor.displayName,
                            actorUsername = n.actor.username,
                            actorAvatarUrl = n.actor.avatarUrl,
                            actorId = n.actor.id,
                            threadId = n.threadId,
                            snippet = snippetText,
                            isMutualFollowBack = isMutual,
                            settings = settingsSnapshot
                        )
                    }
                }
            }
        }
        reloadFollowerIds()
        StartupCoordinator.isRevalidating = false
    }

    suspend fun reloadNotifications() {
        reloadFollowerIds()
        val uid = currentUser.value.id
        val list = SupabaseRemoteClient.fetchNotificationsFlat(uid, supabaseAccessToken.value)
        withContext(Dispatchers.Main) {
            notifications.clear()
            notifications.addAll(list)
        }
    }

    fun realtimeLive(): Boolean = realtimeEngine.isLiveConnected

    suspend fun forceRefreshSession(context: Context): String {
        refreshMutex.lock()
        try {
            val rt = supabaseRefreshToken.value ?: return "no refresh token in memory"
            val pair = SupabaseRemoteClient.refreshSession(rt)
                ?: return "Supabase rejected the refresh token. Sign out and sign in again."
            withContext(Dispatchers.Main) {
                supabaseAccessToken.value = pair.first
                supabaseRefreshToken.value = pair.second
            }
            LocalDiskCacheStore.saveRefreshToken(context, pair.second)
            realtimeEngine.updateAccessToken(pair.first)
            return "rotated; new session saved"
        } finally {
            refreshMutex.unlock()
        }
    }

    fun signOut() {
        realtimeEngine.stop()
        appContextForNotifications?.let { LocalDiskCacheStore.clearAll(it) }
        StartupCoordinator.isSocketLive = false
        supabaseAccessToken.value = null
        supabaseRefreshToken.value = null
        isAuthenticated.value = false
        threads.clear()
        notifications.clear()
        followingUserIds.clear()
        currentUser.value = ProfileRow(id = "", username = "", displayName = "")
    }

    // Publish Comment + Optional GIPHY GIF -> Syncs to threads & thread_media
    fun publishCommentWithGif(content: String, parentId: String, gifUrl: String?) {
        val me = currentUser.value
        if (me.id.isBlank()) return
        val tempId = "temp_${System.currentTimeMillis()}"
        val newReply = ThreadRowModel(
            id = tempId,
            authorId = me.id,
            parentId = parentId,
            rootId = parentId,
            content = content.trim(),
            timeAgo = "Just now",
            author = me,
            gifUrl = gifUrl
        )
        threads.add(0, newReply)
        currentUser.value = me.copy(threadsCount = me.threadsCount + 1)

        val pIdx = threads.indexOfFirst { it.id == parentId }
        if (pIdx != -1) {
            threads[pIdx] = threads[pIdx].copy(repliesCount = threads[pIdx].repliesCount + 1)
        }

        repoScope.launch {
            val realId = SupabaseRemoteClient.insertRemoteThread(
                authorId = me.id,
                content = content,
                parentId = parentId,
                mediaUrls = emptyList(),
                gifUrl = gifUrl,
                poll = null,
                accessToken = supabaseAccessToken.value
            )
            if (realId != null) {
                withContext(Dispatchers.Main) {
                    val idx = threads.indexOfFirst { it.id == tempId }
                    if (idx != -1) threads[idx] = threads[idx].copy(id = realId)
                    appContextForNotifications?.let { persistToCache(it) }
                }
            }
        }
    }

    // Publish Post with up to 10 C++-compressed photos -> Uploads to Supabase Storage 'thread-media' & inserts rows
    suspend fun publishThreadWithMedia(
        context: Context,
        content: String,
        selectedUris: List<String>,
        onProgress: (Float) -> Unit
    ) {
        val me = currentUser.value
        if (me.id.isBlank()) return

        onProgress(0.08f)
        val localCachedPaths = mutableListOf<String>()
        val cacheFolder = File(context.cacheDir, "tygram_media_cache").apply { mkdirs() }

        if (selectedUris.isEmpty()) {
            onProgress(0.45f)
        } else {
            val total = selectedUris.size.coerceAtMost(10)
            withContext(Dispatchers.IO) {
                selectedUris.take(10).forEachIndexed { index, uriStr ->
                    runCatching {
                        val uri = Uri.parse(uriStr)
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        context.contentResolver.openInputStream(uri)?.use {
                            BitmapFactory.decodeStream(it, null, bounds)
                        }
                        val (targetW, _) = NativeBridge.safeComputeDimensions(
                            bounds.outWidth.coerceAtLeast(1),
                            bounds.outHeight.coerceAtLeast(1),
                            1080
                        )
                        var sample = 1
                        while (bounds.outWidth / sample > targetW * 2) sample *= 2

                        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                        val bmp = context.contentResolver.openInputStream(uri)?.use {
                            BitmapFactory.decodeStream(it, null, decodeOpts)
                        }
                        if (bmp != null) {
                            val outFile = File(cacheFolder, "post_${System.currentTimeMillis()}_$index.jpg")
                            FileOutputStream(outFile).use { fos ->
                                bmp.compress(Bitmap.CompressFormat.JPEG, 86, fos)
                            }
                            bmp.recycle()
                            localCachedPaths.add(Uri.fromFile(outFile).toString())
                        }
                    }
                    val pct = 0.1f + (0.45f * ((index + 1).toFloat() / total.toFloat()))
                    withContext(Dispatchers.Main) { onProgress(pct) }
                }
            }
        }

        // Upload cached images to Supabase Storage bucket 'thread-media'
        val uploadedPublicUrls = mutableListOf<String>()
        ensureFreshSession()
        val token = supabaseAccessToken.value
        if (localCachedPaths.isNotEmpty() && SupabaseConfig.isLiveConnected && !token.isNullOrBlank()) {
            localCachedPaths.forEachIndexed { idx, localUri ->
                val remotePath = "${me.id}/${System.currentTimeMillis()}_$idx.jpg"
                val publicUrl = SupabaseRemoteClient.uploadBinaryToStorage(
                    context = context,
                    bucket = SupabaseConfig.Buckets.THREAD_MEDIA,
                    remotePath = remotePath,
                    localUriString = localUri,
                    accessToken = token
                )
                if (publicUrl != null) uploadedPublicUrls.add(publicUrl)
                onProgress(0.55f + (0.30f * ((idx + 1).toFloat() / localCachedPaths.size.toFloat())))
            }
        }

        val finalMediaList = uploadedPublicUrls.ifEmpty { localCachedPaths }
        val tempId = "temp_${System.currentTimeMillis()}"
        val newPost = ThreadRowModel(
            id = tempId,
            authorId = me.id,
            content = content.trim(),
            timeAgo = "Just now",
            author = me,
            mediaPaths = finalMediaList
        )
        threads.add(0, newPost)
        currentUser.value = me.copy(threadsCount = me.threadsCount + 1)

        onProgress(0.92f)
        val realId = SupabaseRemoteClient.insertRemoteThread(
            authorId = me.id,
            content = content,
            parentId = null,
            mediaUrls = uploadedPublicUrls,
            gifUrl = null,
            poll = null,
            accessToken = token
        )
        if (realId != null) {
            val idx = threads.indexOfFirst { it.id == tempId }
            if (idx != -1) threads[idx] = threads[idx].copy(id = realId)
        }
        LocalDiskCacheStore.saveFeedSnapshot(context, threads.toList())
        onProgress(1.0f)
        delay(120)
    }

    // Publish Poll Thread -> Inserts into threads, thread_polls & poll_options
    fun publishPollThread(
        caption: String,
        question: String,
        optionLabels: List<String>,
        isMultipleChoice: Boolean,
        isQuiz: Boolean,
        correctIndex: Int?
    ) {
        val me = currentUser.value
        val cleanOptions = optionLabels.map { it.trim() }.filter { it.isNotEmpty() }
        if (me.id.isBlank() || question.isBlank() || cleanOptions.size < 2) return

        val baseId = System.currentTimeMillis()
        val tempId = "temp_$baseId"
        val poll = ThreadPoll(
            question = question.trim(),
            options = cleanOptions.mapIndexed { idx, label ->
                PollOption(id = "${baseId}_opt_$idx", label = label, votesCount = 0)
            },
            isMultipleChoice = isMultipleChoice,
            isQuiz = isQuiz,
            correctOptionIndex = if (isQuiz) correctIndex else null
        )

        val newThread = ThreadRowModel(
            id = tempId,
            authorId = me.id,
            content = caption.trim().ifBlank { question.trim() },
            timeAgo = "Just now",
            author = me,
            poll = poll
        )
        threads.add(0, newThread)
        currentUser.value = me.copy(threadsCount = me.threadsCount + 1)

        repoScope.launch {
            val realId = SupabaseRemoteClient.insertRemoteThread(
                authorId = me.id,
                content = newThread.content,
                parentId = null,
                mediaUrls = emptyList(),
                gifUrl = null,
                poll = poll,
                accessToken = supabaseAccessToken.value
            )
            if (realId != null) {
                refreshAllFromSupabase()
            }
        }
    }

    fun voteOnPoll(threadId: String, optionId: String) {
        val idx = threads.indexOfFirst { it.id == threadId }
        if (idx == -1) return
        val thread = threads[idx]
        val poll = thread.poll ?: return
        if (poll.isQuiz && poll.hasVoted) return

        val uid = currentUser.value.id
        val token = supabaseAccessToken.value

        if (poll.isMultipleChoice) {
            val alreadyPicked = optionId in poll.selectedOptionIds
            val updatedSelected = if (alreadyPicked) poll.selectedOptionIds - optionId else poll.selectedOptionIds + optionId
            val updatedOptions = poll.options.map { opt ->
                if (opt.id == optionId) {
                    opt.copy(votesCount = if (alreadyPicked) (opt.votesCount - 1).coerceAtLeast(0) else opt.votesCount + 1)
                } else opt
            }
            threads[idx] = thread.copy(poll = poll.copy(options = updatedOptions, selectedOptionIds = updatedSelected))
            repoScope.launch { SupabaseRemoteClient.syncPollVote(uid, threadId, optionId, !alreadyPicked, token) }
        } else {
            val prevSelectedId = poll.selectedOptionIds.firstOrNull()
            if (prevSelectedId == optionId) return
            val updatedOptions = poll.options.map { opt ->
                when (opt.id) {
                    optionId -> opt.copy(votesCount = opt.votesCount + 1)
                    prevSelectedId -> opt.copy(votesCount = (opt.votesCount - 1).coerceAtLeast(0))
                    else -> opt
                }
            }
            threads[idx] = thread.copy(poll = poll.copy(options = updatedOptions, selectedOptionIds = setOf(optionId)))
            repoScope.launch {
                if (prevSelectedId != null) {
                    SupabaseRemoteClient.syncPollVote(uid, threadId, prevSelectedId, false, token)
                }
                SupabaseRemoteClient.syncPollVote(uid, threadId, optionId, true, token)
            }
        }
    }

    fun toggleLike(threadId: String) {
        val idx = threads.indexOfFirst { it.id == threadId }
        if (idx == -1) return
        val item = threads[idx]
        val nextLiked = !item.isLikedByMe
        threads[idx] = item.copy(
            isLikedByMe = nextLiked,
            likesCount = if (nextLiked) item.likesCount + 1 else (item.likesCount - 1).coerceAtLeast(0)
        )
        repoScope.launch {
            SupabaseRemoteClient.syncLike(currentUser.value.id, threadId, nextLiked, supabaseAccessToken.value)
        }
    }

    fun toggleRepost(threadId: String) {
        val idx = threads.indexOfFirst { it.id == threadId }
        if (idx == -1) return
        val item = threads[idx]
        val nextReposted = !item.isRepostedByMe
        threads[idx] = item.copy(
            isRepostedByMe = nextReposted,
            repostsCount = if (nextReposted) item.repostsCount + 1 else (item.repostsCount - 1).coerceAtLeast(0)
        )
        repoScope.launch {
            SupabaseRemoteClient.syncRepost(currentUser.value.id, threadId, nextReposted, supabaseAccessToken.value)
        }
    }

    fun updatePrivacy(isPrivate: Boolean) {
        val updated = currentUser.value.copy(isPrivate = isPrivate)
        currentUser.value = updated
        repoScope.launch { SupabaseRemoteClient.upsertProfile(updated, supabaseAccessToken.value) }
    }

    fun updateSettings(newSettings: UserSettingsRow) {
        settings.value = newSettings
        repoScope.launch { SupabaseRemoteClient.upsertUserSettings(newSettings, supabaseAccessToken.value) }
    }

    fun blockUser(targetUserId: String) {
        if (targetUserId != currentUser.value.id && targetUserId !in blockedUserIds) {
            blockedUserIds.add(targetUserId)
            followingUserIds.remove(targetUserId)
            repoScope.launch { SupabaseRemoteClient.syncBlock(currentUser.value.id, targetUserId, supabaseAccessToken.value) }
        }
    }

    fun updateProfile(
        context: Context,
        displayName: String,
        username: String,
        bio: String,
        websiteUrl: String,
        avatarUrl: String = currentUser.value.avatarUrl
    ) {
        val previous = currentUser.value
        val cleanUser = username.trim().lowercase().replace(Regex("[^a-z0-9_.]"), "")
        if (cleanUser.isNotEmpty() && cleanUser.length < 3) {
            android.widget.Toast.makeText(
                context, "Username must be at least 3 letters, numbers, _ or .", android.widget.Toast.LENGTH_LONG
            ).show()
        }
        val updated = currentUser.value.copy(
            displayName = displayName.trim().ifBlank { currentUser.value.displayName },
            username = if (cleanUser.length >= 3) cleanUser else currentUser.value.username,
            bio = bio.trim().take(160),
            websiteUrl = websiteUrl.trim(),
            avatarUrl = avatarUrl
        )
        currentUser.value = updated
        for (i in threads.indices) {
            if (threads[i].authorId == updated.id) {
                threads[i] = threads[i].copy(author = updated)
            }
        }

        repoScope.launch {
            var finalAvatarUrl = avatarUrl
            if (avatarUrl.startsWith("content://") || avatarUrl.startsWith("file://")) {
                val uploaded = SupabaseRemoteClient.uploadBinaryToStorage(
                    context = context,
                    bucket = SupabaseConfig.Buckets.AVATARS,
                    remotePath = "${updated.id}/avatar_${System.currentTimeMillis()}.jpg",
                    localUriString = avatarUrl,
                    accessToken = supabaseAccessToken.value
                )
                if (uploaded != null) {
                    finalAvatarUrl = uploaded
                    withContext(Dispatchers.Main) {
                        currentUser.value = currentUser.value.copy(avatarUrl = uploaded)
                    }
                }
            }
            val code = SupabaseRemoteClient.saveProfileStrict(
                updated.copy(avatarUrl = finalAvatarUrl), supabaseAccessToken.value
            )
            if (code !in 200..299) {
                val reason = when (code) {
                    409 -> "@${updated.username} is already taken. Pick another username."
                    -1 -> "Couldn't reach the server. Check your connection and try again."
                    else -> "Profile wasn't saved (error $code)."
                }
                withContext(Dispatchers.Main) {
                    if (code == 409) {
                        currentUser.value = currentUser.value.copy(username = previous.username)
                    }
                    android.widget.Toast.makeText(context, reason, android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun getProfileById(userId: String): ProfileRow? {
        if (userId == currentUser.value.id) return currentUser.value
        return threads.firstOrNull { it.authorId == userId }?.author
            ?: notifications.firstOrNull { it.actor.id == userId }?.actor
    }

    fun getThreadsByAuthor(userId: String): List<ThreadRowModel> {
        return threads.filter { it.authorId == userId && it.authorId !in blockedUserIds }
    }

    fun toggleFollow(targetUserId: String) {
        if (targetUserId == currentUser.value.id) return
        val willFollow = targetUserId !in followingUserIds
        if (willFollow) {
            followingUserIds.add(targetUserId)
            currentUser.value = currentUser.value.copy(followingCount = currentUser.value.followingCount + 1)
        } else {
            followingUserIds.remove(targetUserId)
            currentUser.value = currentUser.value.copy(followingCount = (currentUser.value.followingCount - 1).coerceAtLeast(0))
        }
        repoScope.launch {
            SupabaseRemoteClient.syncFollow(currentUser.value.id, targetUserId, willFollow, supabaseAccessToken.value)
        }
    }

    /** Accounts that follow the current user. Mirror image of followingUserIds. */
    suspend fun reloadFollowerIds() {
        val uid = currentUser.value.id
        if (uid.isBlank()) return
        val list = SupabaseRemoteClient.fetchFollowersFlat(uid, supabaseAccessToken.value)
        withContext(Dispatchers.Main) {
            followerUserIds.clear()
            followerUserIds.addAll(list.map { it.id })
        }
    }

    /** True when the account follows the current user. */
    fun followsYou(userId: String): Boolean = userId in followerUserIds

    fun findExactUserMatch(rawQuery: String): ProfileRow? {
        val q = rawQuery.trim().removePrefix("@").lowercase()
        if (q.isEmpty()) return null
        val allProfiles = (listOf(currentUser.value) + threads.map { it.author } + notifications.map { it.actor })
            .distinctBy { it.id }
            .filter { it.id !in blockedUserIds }
        return allProfiles.firstOrNull {
            it.username.lowercase() == q || it.displayName.lowercase() == q
        }
    }

    fun toggleSavedSearch(rawQuery: String) {
        val clean = rawQuery.trim()
        if (clean.isEmpty()) return
        val existing = savedSearches.firstOrNull { it.equals(clean, ignoreCase = true) }
        if (existing != null) savedSearches.remove(existing) else savedSearches.add(0, clean)
    }

    fun getFollowersList(userId: String): List<ProfileRow> {
        return (threads.map { it.author } + notifications.map { it.actor })
            .distinctBy { it.id }
            .filter { it.id != userId && it.id !in blockedUserIds }
    }

    fun getFollowingList(userId: String): List<ProfileRow> {
        val all = (threads.map { it.author } + notifications.map { it.actor })
            .distinctBy { it.id }
            .filter { it.id !in blockedUserIds }
        return if (userId == currentUser.value.id) all.filter { it.id in followingUserIds } else all.filter { it.id != userId }
    }

    fun hydrateFromCache(context: Context) {
        LocalDiskCacheStore.loadProfileCache(context)?.let { (cachedAuth, cachedProfile, cachedToken) ->
            if (cachedAuth && cachedProfile.id.isNotBlank() &&
                (!cachedToken.isNullOrBlank() || LocalDiskCacheStore.loadRefreshToken(context) != null)) {
                currentUser.value = cachedProfile
                supabaseAccessToken.value = cachedToken
                supabaseRefreshToken.value = LocalDiskCacheStore.loadRefreshToken(context)
                isAuthenticated.value = true
            }
        }
        val cachedThreads = LocalDiskCacheStore.loadFeedSnapshot(context)
        if (cachedThreads.isNotEmpty()) {
            val existingIds = threads.map { it.id }.toSet()
            cachedThreads.filter { it.id !in existingIds }.forEach { threads.add(it) }
        }
        hasHydratedInitialCache = true
        StartupCoordinator.recordHydrationComplete(context)

        if (isAuthenticated.value && SupabaseConfig.isLiveConnected) {
            startSessionRefresher()
            StartupCoordinator.isSocketLive = true
            repoScope.launch {
                ensureFreshSession()
                realtimeEngine.start(supabaseAccessToken.value)
                refreshAllFromSupabase()
                val snap = withContext(Dispatchers.Main) { threads.toList() }
                if (snap.isNotEmpty()) {
                    LocalDiskCacheStore.saveFeedSnapshot(context, snap)
                }
                StartupCoordinator.updateCacheAge(context)
            }
        }
    }

    fun persistToCache(context: Context) {
        if (!hasHydratedInitialCache) return
        val profileSnapshot = currentUser.value
        val authSnapshot = isAuthenticated.value
        val tokenSnapshot = supabaseAccessToken.value
        val threadsSnapshot = threads.filter { !it.id.startsWith("temp_") }.toList()
        repoScope.launch {
            if (profileSnapshot.id.isNotBlank()) {
                LocalDiskCacheStore.saveProfileCache(context, profileSnapshot, authSnapshot, tokenSnapshot)
            }
            if (threadsSnapshot.isNotEmpty()) {
                LocalDiskCacheStore.saveFeedSnapshot(context, threadsSnapshot)
            }
            StartupCoordinator.updateCacheAge(context)
        }
    }

    private suspend fun handleRealtimeDelta(table: String, eventType: String, record: JSONObject) {
        StartupCoordinator.isSocketLive = realtimeEngine.isLiveConnected

        when (table) {
            "follows" -> {
                val me = currentUser.value.id
                if (record.optString("following_id") == me || record.optString("follower_id") == me) {
                    reloadFollowerIds()
                    val fl = SupabaseRemoteClient.fetchFollowing(me, supabaseAccessToken.value)
                    withContext(Dispatchers.Main) {
                        followingUserIds.clear()
                        followingUserIds.addAll(fl.map { it.id })
                    }
                }
            }
            "threads" -> {
                if (eventType == "UPDATE") {
                    val tid = record.optString("id")
                    withContext(Dispatchers.Main) {
                        val idx = threads.indexOfFirst { it.id == tid }
                        if (idx != -1) {
                            threads[idx] = threads[idx].copy(
                                likesCount = record.optInt("likes_count", threads[idx].likesCount),
                                repliesCount = record.optInt("replies_count", threads[idx].repliesCount),
                                repostsCount = record.optInt("reposts_count", threads[idx].repostsCount)
                            )
                        }
                    }
                } else if (eventType == "DELETE") {
                    val tid = record.optString("id")
                    withContext(Dispatchers.Main) {
                        threads.removeAll { it.id == tid }
                    }
                } else if (eventType == "INSERT") {
                    if (record.optString("parent_id").isBlank() || record.optString("parent_id") == "null") {
                        if (record.optString("author_id") != currentUser.value.id) {
                            withContext(Dispatchers.Main) {
                                unreadHomeFeedCount.value = unreadHomeFeedCount.value + 1
                            }
                        }
                    }
                    scheduleDebouncedSync()
                }
            }
            "poll_options" -> {
                if (eventType == "UPDATE") {
                    val oid = record.optString("id")
                    val newVotes = record.optInt("votes_count", -1)
                    if (newVotes >= 0) {
                        withContext(Dispatchers.Main) {
                            for (i in threads.indices) {
                                val p = threads[i].poll ?: continue
                                if (p.options.any { it.id == oid }) {
                                    val updatedOpts = p.options.map { if (it.id == oid) it.copy(votesCount = newVotes) else it }
                                    threads[i] = threads[i].copy(poll = p.copy(options = updatedOpts))
                                }
                            }
                        }
                    }
                }
            }
            "notifications" -> {
                if (eventType == "INSERT" && record.optString("recipient_id") == currentUser.value.id) {
                    withContext(Dispatchers.Main) {
                        unreadNotificationsCount.value = unreadNotificationsCount.value + 1
                    }
                }
                scheduleDebouncedSync()
            }
            "thread_media", "profiles" -> {
                scheduleDebouncedSync()
            }
        }
    }

    private fun scheduleDebouncedSync() {
        realtimeSyncJob?.cancel()
        realtimeSyncJob = repoScope.launch {
            delay(350L)
            refreshAllFromSupabase()
        }
    }

    fun markInboxAsRead() {
        unreadNotificationsCount.value = 0
        for (i in notifications.indices) {
            if (!notifications[i].isRead) {
                notifications[i] = notifications[i].copy(isRead = true)
            }
        }
        val uid = currentUser.value.id
        val token = supabaseAccessToken.value
        if (uid.isNotBlank()) {
            repoScope.launch {
                SupabaseRemoteClient.markAllNotificationsRead(uid, token)
            }
        }
    }

    fun clearHomeUnreadIndicator() {
        unreadHomeFeedCount.value = 0
    }

    fun deleteThread(threadId: String) {
        threads.removeAll { it.id == threadId || it.parentId == threadId }
        currentUser.value = currentUser.value.copy(threadsCount = (currentUser.value.threadsCount - 1).coerceAtLeast(0))
        repoScope.launch {
            SupabaseRemoteClient.deleteRemoteThread(threadId, supabaseAccessToken.value)
        }
    }

    fun togglePinThread(threadId: String) {
        val idx = threads.indexOfFirst { it.id == threadId }
        if (idx == -1) return
        val nextPinned = !threads[idx].isPinned
        for (i in threads.indices) {
            if (threads[i].authorId == currentUser.value.id) {
                threads[i] = threads[i].copy(isPinned = if (i == idx) nextPinned else false)
            }
        }
        repoScope.launch {
            SupabaseRemoteClient.togglePinRemoteThread(threadId, nextPinned, supabaseAccessToken.value)
        }
    }

    fun publishQuoteThread(commentary: String, quotedPost: ThreadRowModel) {
        val me = currentUser.value
        if (me.id.isBlank() || commentary.isBlank()) return
        val tempId = "temp_${System.currentTimeMillis()}"
        val quoteRow = ThreadRowModel(
            id = tempId,
            authorId = me.id,
            quoteThreadId = quotedPost.id,
            content = commentary.trim(),
            timeAgo = "Just now",
            author = me
        )
        threads.add(0, quoteRow)
        currentUser.value = me.copy(threadsCount = me.threadsCount + 1)

        repoScope.launch {
            val realId = SupabaseRemoteClient.insertQuoteThread(me.id, commentary, quotedPost.id, supabaseAccessToken.value)
            if (realId != null) {
                withContext(Dispatchers.Main) {
                    val idx = threads.indexOfFirst { it.id == tempId }
                    if (idx != -1) threads[idx] = threads[idx].copy(id = realId)
                }
            }
        }
    }

    fun unblockUser(targetUserId: String) {
        blockedUserIds.remove(targetUserId)
        repoScope.launch {
            SupabaseRemoteClient.deleteRemoteBlock(currentUser.value.id, targetUserId, supabaseAccessToken.value)
        }
    }

    fun getFollowingFeedThreads(): List<ThreadRowModel> {
        return getVisibleRootThreads().filter {
            it.authorId == currentUser.value.id || it.authorId in followingUserIds
        }
    }

    fun toggleBookmark(threadId: String) {
        val idx = threads.indexOfFirst { it.id == threadId }
        if (idx == -1) return
        val item = threads[idx]
        val nextSaved = !item.isBookmarkedByMe
        threads[idx] = item.copy(isBookmarkedByMe = nextSaved)
        repoScope.launch {
            SupabaseRemoteClient.syncBookmark(currentUser.value.id, threadId, nextSaved, supabaseAccessToken.value)
        }
    }
}
