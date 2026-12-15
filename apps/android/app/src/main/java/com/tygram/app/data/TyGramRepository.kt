package com.tygram.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

import com.tygram.app.GoogleAuthResult
import com.tygram.app.NativeBridge

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf

class TyGramRepository {
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val isAuthenticated = mutableStateOf(false)
    val supabaseAccessToken = mutableStateOf<String?>(null)

    val currentUser = mutableStateOf(
        ProfileRow(
            id = "00000000-0000-0000-0000-000000000001",
            username = "founder",
            displayName = "Founder",
            bio = "Building TyGram — native Kotlin, Rust, C++, TypeScript & Python social stack.",
            isVerified = true,
            followersCount = 1240,
            followingCount = 180,
            threadsCount = 2
        )
    )

    val settings = mutableStateOf(
        UserSettingsRow(userId = currentUser.value.id)
    )

    val blockedUserIds = mutableStateListOf<String>()
    val mutedUserIds = mutableStateListOf<String>()
    val savedSearches = mutableStateListOf("tygram", "builder")
    val followingUserIds = mutableStateListOf("00000000-0000-0000-0000-000000000002")

    val threads = mutableStateListOf(
        ThreadRowModel(
            id = "10000000-0000-0000-0000-000000000000",
            authorId = "00000000-0000-0000-0000-000000000002",
            content = "Which native engine powers your favorite feature in TyGram?",
            repliesCount = 14,
            repostsCount = 29,
            likesCount = 412,
            timeAgo = "Just now",
            author = ProfileRow(
                id = "00000000-0000-0000-0000-000000000002",
                username = "tygram",
                displayName = "TyGram Official",
                isVerified = true
            ),
            poll = ThreadPoll(
                question = "Which native engine powers your favorite feature in TyGram?",
                options = listOf(
                    PollOption("opt_1", "Kotlin + Jetpack Compose 120fps UI", 148),
                    PollOption("opt_2", "Rust Core Feed Ranker & C-FFI", 112),
                    PollOption("opt_3", "C++17 NDK Media Processor", 64),
                    PollOption("opt_4", "TypeScript + Python AI Pipeline", 45)
                ),
                isMultipleChoice = false
            )
        ),
        ThreadRowModel(
            id = "10000000-0000-0000-0000-000000000001",
            authorId = "00000000-0000-0000-0000-000000000002",
            content = "Welcome to TyGram — built on Kotlin, Rust, and C++ for zero-lag threads.",
            repliesCount = 1,
            repostsCount = 18,
            likesCount = 310,
            timeAgo = "2m",
            author = ProfileRow(
                id = "00000000-0000-0000-0000-000000000002",
                username = "tygram",
                displayName = "TyGram Official",
                isVerified = true
            )
        ),
        ThreadRowModel(
            id = "10000000-0000-0000-0000-000000000002",
            authorId = "00000000-0000-0000-0000-000000000003",
            content = "Compiling native Rust + Compose directly inside Termux on Android 15 feels unreal.",
            repliesCount = 0,
            repostsCount = 4,
            likesCount = 84,
            timeAgo = "14m",
            author = ProfileRow(
                id = "00000000-0000-0000-0000-000000000003",
                username = "builder",
                displayName = "Dev Builder",
                isVerified = false
            )
        ),
        ThreadRowModel(
            id = "10000000-0000-0000-0000-000000000004",
            authorId = "00000000-0000-0000-0000-000000000002",
            content = "Instagram-grade 2-tier LruCache + persistent disk snapshot keeps cold starts under 5ms.",
            repliesCount = 6,
            repostsCount = 15,
            likesCount = 215,
            timeAgo = "22m",
            author = ProfileRow(id = "00000000-0000-0000-0000-000000000002", username = "tygram", displayName = "TyGram Official", isVerified = true)
        ),
        ThreadRowModel(
            id = "10000000-0000-0000-0000-000000000005",
            authorId = "00000000-0000-0000-0000-000000000003",
            content = "Windowed pagination loads 3 post cards at a time as you scroll near the bottom for zero frame drops.",
            repliesCount = 4,
            repostsCount = 9,
            likesCount = 142,
            timeAgo = "35m",
            author = ProfileRow(id = "00000000-0000-0000-0000-000000000003", username = "builder", displayName = "Dev Builder", isVerified = false)
        ),
        ThreadRowModel(
            id = "10000000-0000-0000-0000-000000000006",
            authorId = "00000000-0000-0000-0000-000000000001",
            content = "All 13 PostgreSQL tables, RLS policies, and storage buckets are synced automatically.",
            repliesCount = 3,
            repostsCount = 11,
            likesCount = 178,
            timeAgo = "1h",
            author = ProfileRow(id = "00000000-0000-0000-0000-000000000001", username = "founder", displayName = "Founder", isVerified = true)
        ),
        ThreadRowModel(
            id = "10000000-0000-0000-0000-000000000003",
            authorId = "00000000-0000-0000-0000-000000000001",
            parentId = "10000000-0000-0000-0000-000000000001",
            rootId = "10000000-0000-0000-0000-000000000001",
            content = "Every single icon is a crisp XML vector drawable with Inter 4.1 typography.",
            repliesCount = 0,
            repostsCount = 1,
            likesCount = 19,
            timeAgo = "1m",
            author = currentUser.value
        )
    )

    val notifications = mutableStateListOf(
        NotificationRow(
            id = "20000000-0000-0000-0000-000000000001",
            recipientId = currentUser.value.id,
            actor = ProfileRow(
                id = "00000000-0000-0000-0000-000000000002",
                username = "tygram",
                displayName = "TyGram Official",
                isVerified = true
            ),
            type = "like",
            threadId = "10000000-0000-0000-0000-000000000003",
            snippet = "Every single icon is a crisp XML vector drawable...",
            timeAgo = "1m"
        ),
        NotificationRow(
            id = "20000000-0000-0000-0000-000000000002",
            recipientId = currentUser.value.id,
            actor = ProfileRow(
                id = "00000000-0000-0000-0000-000000000003",
                username = "builder",
                displayName = "Dev Builder"
            ),
            type = "follow",
            snippet = "Started following @founder",
            timeAgo = "12m"
        )
    )

    // RLS-mirrored Feed Query (filters out blocked & muted authors automatically)
    fun getVisibleRootThreads(): List<ThreadRowModel> {
        return threads.filter {
            it.parentId == null &&
                it.authorId !in blockedUserIds &&
                it.authorId !in mutedUserIds
        }
    }

    fun getRepliesForThread(threadId: String): List<ThreadRowModel> {
        return threads.filter {
            it.parentId == threadId && it.authorId !in blockedUserIds
        }
    }

    // Maps to INSERT INTO public.threads
    fun publishThread(content: String, parentId: String? = null) {
        val newThread = ThreadRowModel(
            id = System.currentTimeMillis().toString(),
            authorId = currentUser.value.id,
            parentId = parentId,
            rootId = parentId,
            content = content.trim(),
            timeAgo = "now",
            author = currentUser.value
        )
        threads.add(0, newThread)
        currentUser.value = currentUser.value.copy(threadsCount = currentUser.value.threadsCount + 1)
        repoScope.launch {
            SupabaseRemoteClient.insertRemoteThread(newThread, supabaseAccessToken.value)
        }

        if (parentId != null) {
            val idx = threads.indexOfFirst { it.id == parentId }
            if (idx != -1) {
                threads[idx] = threads[idx].copy(repliesCount = threads[idx].repliesCount + 1)
            }
        }
    }

    // Maps to INSERT / DELETE on public.thread_likes + atomic counter trigger
    fun toggleLike(threadId: String) {
        val idx = threads.indexOfFirst { it.id == threadId }
        if (idx != -1) {
            val item = threads[idx]
            val nextLiked = !item.isLikedByMe
            threads[idx] = item.copy(
                isLikedByMe = nextLiked,
                likesCount = if (nextLiked) item.likesCount + 1 else (item.likesCount - 1).coerceAtLeast(0)
            )
        }
    }

    // Maps to INSERT / DELETE on public.thread_reposts
    fun toggleRepost(threadId: String) {
        val idx = threads.indexOfFirst { it.id == threadId }
        if (idx != -1) {
            val item = threads[idx]
            val nextReposted = !item.isRepostedByMe
            threads[idx] = item.copy(
                isRepostedByMe = nextReposted,
                repostsCount = if (nextReposted) item.repostsCount + 1 else (item.repostsCount - 1).coerceAtLeast(0)
            )
        }
    }

    // Maps to UPDATE public.profiles & public.user_settings
    fun updatePrivacy(isPrivate: Boolean) {
        currentUser.value = currentUser.value.copy(isPrivate = isPrivate)
    }

    fun updateSettings(newSettings: UserSettingsRow) {
        settings.value = newSettings
    }

    // Maps to INSERT INTO public.blocks
    fun blockUser(targetUserId: String) {
        if (targetUserId != currentUser.value.id && targetUserId !in blockedUserIds) {
            blockedUserIds.add(targetUserId)
            followingUserIds.remove(targetUserId)
        }
    }

    fun updateProfile(displayName: String, username: String, bio: String, websiteUrl: String, avatarUrl: String = currentUser.value.avatarUrl) {
        val cleanUser = username.trim().lowercase().replace(Regex("[^a-z0-9_.]"), "")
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
        if (targetUserId in followingUserIds) {
            followingUserIds.remove(targetUserId)
            currentUser.value = currentUser.value.copy(followingCount = (currentUser.value.followingCount - 1).coerceAtLeast(0))
        } else {
            followingUserIds.add(targetUserId)
            currentUser.value = currentUser.value.copy(followingCount = currentUser.value.followingCount + 1)
        }
    }

    fun getRankedForYouThreads(): List<ThreadRowModel> {
        return getVisibleRootThreads().sortedByDescending { post ->
            val ageMins = if (post.timeAgo == "now") 1L else post.timeAgo.filter { it.isDigit() }.toLongOrNull() ?: 10L
            NativeBridge.safeRankScore(post.likesCount, post.repliesCount, post.repostsCount, ageMins, post.author.isVerified)
        }
    }

    fun publishPollThread(
        caption: String,
        question: String,
        optionLabels: List<String>,
        isMultipleChoice: Boolean,
        isQuiz: Boolean,
        correctIndex: Int?
    ) {
        val cleanOptions = optionLabels.map { it.trim() }.filter { it.isNotEmpty() }
        if (question.isBlank() || cleanOptions.size < 2) return

        val baseId = System.currentTimeMillis()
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
            id = baseId.toString(),
            authorId = currentUser.value.id,
            content = caption.trim().ifBlank { question.trim() },
            timeAgo = "now",
            author = currentUser.value,
            poll = poll
        )
        threads.add(0, newThread)
        currentUser.value = currentUser.value.copy(threadsCount = currentUser.value.threadsCount + 1)
        repoScope.launch {
            SupabaseRemoteClient.insertRemoteThread(newThread, supabaseAccessToken.value)
        }
    }

    fun voteOnPoll(threadId: String, optionId: String) {
        val idx = threads.indexOfFirst { it.id == threadId }
        if (idx == -1) return
        val thread = threads[idx]
        val poll = thread.poll ?: return

        // Quiz answers lock after first selection
        if (poll.isQuiz && poll.hasVoted) return

        val updatedSelected: Set<String>
        val updatedOptions: List<PollOption>

        if (poll.isMultipleChoice) {
            val alreadyPicked = optionId in poll.selectedOptionIds
            updatedSelected = if (alreadyPicked) poll.selectedOptionIds - optionId else poll.selectedOptionIds + optionId
            updatedOptions = poll.options.map { opt ->
                if (opt.id == optionId) {
                    opt.copy(votesCount = if (alreadyPicked) (opt.votesCount - 1).coerceAtLeast(0) else opt.votesCount + 1)
                } else opt
            }
        } else {
            val prevSelectedId = poll.selectedOptionIds.firstOrNull()
            if (prevSelectedId == optionId) return
            updatedSelected = setOf(optionId)
            updatedOptions = poll.options.map { opt ->
                when (opt.id) {
                    optionId -> opt.copy(votesCount = opt.votesCount + 1)
                    prevSelectedId -> opt.copy(votesCount = (opt.votesCount - 1).coerceAtLeast(0))
                    else -> opt
                }
            }
        }

        threads[idx] = thread.copy(
            poll = poll.copy(options = updatedOptions, selectedOptionIds = updatedSelected)
        )
    }

    fun publishCommentWithGif(content: String, parentId: String, gifUrl: String?) {
        val newReply = ThreadRowModel(
            id = System.currentTimeMillis().toString(),
            authorId = currentUser.value.id,
            parentId = parentId,
            rootId = parentId,
            content = content.trim(),
            timeAgo = "now",
            author = currentUser.value,
            gifUrl = gifUrl
        )
        threads.add(0, newReply)
        currentUser.value = currentUser.value.copy(threadsCount = currentUser.value.threadsCount + 1)
        val idx = threads.indexOfFirst { it.id == parentId }
        if (idx != -1) {
            threads[idx] = threads[idx].copy(repliesCount = threads[idx].repliesCount + 1)
        }
    }

    suspend fun publishThreadWithMedia(
        context: Context,
        content: String,
        selectedUris: List<String>,
        onProgress: (Float) -> Unit
    ) {
        onProgress(0.05f)
        val cachedPaths = mutableListOf<String>()
        val cacheFolder = File(context.cacheDir, "tygram_media_cache").apply { mkdirs() }

        if (selectedUris.isEmpty()) {
            onProgress(0.55f)
            delay(180)
            onProgress(1.0f)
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
                        // Use C++17 NDK engine to compute optimal max 1080px dimensions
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
                            cachedPaths.add(Uri.fromFile(outFile).toString())
                        }
                    }
                    val pct = 0.1f + (0.85f * ((index + 1).toFloat() / total.toFloat()))
                    withContext(Dispatchers.Main) { onProgress(pct) }
                    delay(90)
                }
            }
            onProgress(1.0f)
            delay(160)
        }

        val newPost = ThreadRowModel(
            id = System.currentTimeMillis().toString(),
            authorId = currentUser.value.id,
            content = content.trim(),
            timeAgo = "Just now",
            author = currentUser.value,
            mediaPaths = cachedPaths
        )
        threads.add(0, newPost)
        currentUser.value = currentUser.value.copy(threadsCount = currentUser.value.threadsCount + 1)
    }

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
        if (existing != null) {
            savedSearches.remove(existing)
        } else {
            savedSearches.add(0, clean)
        }
    }

    fun getFollowersList(userId: String): List<ProfileRow> {
        val known = (listOf(currentUser.value) + threads.map { it.author } + notifications.map { it.actor })
            .distinctBy { it.id }
            .filter { it.id != userId && it.id !in blockedUserIds }
        return known
    }

    fun getFollowingList(userId: String): List<ProfileRow> {
        val all = (listOf(currentUser.value) + threads.map { it.author } + notifications.map { it.actor })
            .distinctBy { it.id }
            .filter { it.id !in blockedUserIds }
        return if (userId == currentUser.value.id) {
            all.filter { it.id in followingUserIds }
        } else {
            all.filter { it.id != userId }
        }
    }

    fun signInWithGoogle(auth: GoogleAuthResult) {
        val rawHandle = auth.email.substringBefore("@").lowercase().replace(Regex("[^a-z0-9_.]"), "")
        val safeUsername = if (rawHandle.length >= 3) rawHandle else "user_${auth.userId.takeLast(5)}"
        val updatedProfile = currentUser.value.copy(
            id = auth.userId,
            username = safeUsername,
            displayName = auth.displayName.ifBlank { safeUsername },
            avatarUrl = auth.avatarUrl.ifBlank { currentUser.value.avatarUrl }
        )
        currentUser.value = updatedProfile
        supabaseAccessToken.value = auth.supabaseAccessToken
        isAuthenticated.value = true
        repoScope.launch {
            SupabaseRemoteClient.upsertProfile(updatedProfile, auth.supabaseAccessToken)
            val remoteThreads = SupabaseRemoteClient.fetchLatestThreads()
            if (remoteThreads.isNotEmpty()) {
                withContext(Dispatchers.Main) {
                    val existingIds = threads.map { it.id }.toSet()
                    remoteThreads.filter { it.id !in existingIds }.forEach { threads.add(it) }
                }
            }
        }
    }

    fun signOut() {
        supabaseAccessToken.value = null
        isAuthenticated.value = false
    }

    fun hydrateFromCache(context: Context) {
        LocalDiskCacheStore.loadProfileCache(context)?.let { (cachedAuth, cachedProfile) ->
            currentUser.value = cachedProfile
            if (cachedAuth) isAuthenticated.value = true
        }
        val cachedThreads = LocalDiskCacheStore.loadFeedSnapshot(context)
        if (cachedThreads.isNotEmpty()) {
            val existingIds = threads.map { it.id }.toSet()
            cachedThreads.filter { it.id !in existingIds }.forEach { threads.add(it) }
        }
        // Record exact cold-start TTID & disk cache age
        StartupCoordinator.recordHydrationComplete(context)

        // Stale-While-Revalidate: silently refresh from Supabase if TTL (>5m) expired
        if (StartupCoordinator.isCacheStale(context) && SupabaseConfig.isLiveConnected) {
            repoScope.launch {
                StartupCoordinator.isRevalidating = true
                val remoteThreads = SupabaseRemoteClient.fetchLatestThreads()
                if (remoteThreads.isNotEmpty()) {
                    withContext(Dispatchers.Main) {
                        val existingIds = threads.map { it.id }.toSet()
                        remoteThreads.filter { it.id !in existingIds }.forEach { threads.add(0, it) }
                    }
                    LocalDiskCacheStore.saveFeedSnapshot(context, threads.toList())
                }
                StartupCoordinator.updateCacheAge(context)
                StartupCoordinator.isRevalidating = false
            }
        }
    }

    fun persistToCache(context: Context) {
        repoScope.launch {
            LocalDiskCacheStore.saveProfileCache(context, currentUser.value, isAuthenticated.value)
            LocalDiskCacheStore.saveFeedSnapshot(context, threads.toList())
            StartupCoordinator.updateCacheAge(context)
        }
    }
}
