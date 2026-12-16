package com.tygram.app

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tygram.app.data.LocalDiskCacheStore
import com.tygram.app.data.SupabaseConfig
import com.tygram.app.data.SupabaseRemoteClient
import com.tygram.app.data.TyGramRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class DiagResult(val name: String, val status: String, val detail: String)

@Composable
fun DiagnosticsScreen(repo: TyGramRepository, onContinue: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val results = remember { mutableStateListOf<DiagResult>() }
    var running by remember { mutableStateOf(true) }
    var runId by remember { mutableIntStateOf(0) }

    LaunchedEffect(runId) {
        results.clear()
        running = true
        runAllDiagnostics(context, repo) { results.add(it) }
        running = false
    }

    val passes = results.count { it.status == "PASS" }
    val fails = results.count { it.status == "FAIL" }
    val warns = results.count { it.status == "WARN" }

    Column(Modifier.fillMaxSize().background(Color.Black).padding(16.dp)) {
        Text("System check", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(
            if (running) "Running... ${results.size} checks done"
            else "$passes passed, $fails failed, $warns warnings",
            color = Color(0xFF71767B),
            fontSize = 14.sp
        )
        Spacer(Modifier.height(12.dp))
        LazyColumn(Modifier.weight(1f)) {
            items(results) { r ->
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Text("[${r.status}] ${r.name}", color = colorFor(r.status), fontWeight = FontWeight.SemiBold)
                    Text(r.detail, color = Color(0xFFB0B3B8), fontSize = 13.sp)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { if (!running) runId++ }, modifier = Modifier.weight(1f)) { Text("Run again") }
            Button(
                onClick = { clipboard.setText(AnnotatedString(reportText(results))) },
                modifier = Modifier.weight(1f)
            ) { Text("Copy report") }
        }
        Spacer(Modifier.height(8.dp))
        Button(onClick = onContinue, enabled = !running, modifier = Modifier.fillMaxWidth()) {
            Text("Continue to TyGram")
        }
    }
}

private fun colorFor(status: String): Color = when (status) {
    "PASS" -> Color(0xFF00BA7C)
    "FAIL" -> Color(0xFFF4212E)
    else -> Color(0xFFFFD400)
}

private fun reportText(results: List<DiagResult>): String =
    results.joinToString("\n") { "[${it.status}] ${it.name}: ${it.detail}" }

private fun jwtExp(token: String?): Long? = runCatching {
    val payload = token!!.split(".")[1]
    val decoded = android.util.Base64.decode(
        payload,
        android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP
    )
    org.json.JSONObject(String(decoded, Charsets.UTF_8)).optLong("exp", 0L).takeIf { it > 0L }
}.getOrNull()

private suspend fun httpStatus(url: String): Int = withContext(Dispatchers.IO) {
    runCatching {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            connectTimeout = 8000
            readTimeout = 8000
        }
        c.responseCode
    }.getOrDefault(-1)
}

private suspend fun runAllDiagnostics(
    context: Context,
    repo: TyGramRepository,
    emit: (DiagResult) -> Unit
) {
    fun pass(n: String, d: String) = emit(DiagResult(n, "PASS", d))
    fun fail(n: String, d: String) = emit(DiagResult(n, "FAIL", d))
    fun warn(n: String, d: String) = emit(DiagResult(n, "WARN", d))

    // 1. Build config
    if (!SupabaseConfig.isLiveConnected) {
        fail("Build config", "Supabase URL or key is empty in this APK. CI secrets are not reaching the build.")
        return
    }
    pass("Build config", SupabaseConfig.SUPABASE_URL)
    if (SupabaseConfig.GOOGLE_WEB_CLIENT_ID.isBlank()) fail("Google web client ID", "empty")
    else pass("Google web client ID", SupabaseConfig.GOOGLE_WEB_CLIENT_ID.take(14) + "...")

    // 2. Account identity
    val me = repo.currentUser.value
    val uid = me.id
    if (uid.isBlank()) {
        fail("Signed-in user", "no user id in memory")
        return
    }
    val uuidRegex = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    if (uuidRegex.matches(uid)) pass("User id", "UUID ok (@${me.username})")
    else fail("User id", "'$uid' is not a Supabase UUID. This is the old placeholder account. Sign out and sign in again.")

    // 3. Tokens
    val refreshMsg = repo.forceRefreshSession(context)
    if (refreshMsg.startsWith("rotated")) pass("Token refresh", refreshMsg)
    else fail("Token refresh", refreshMsg)

    val token: String = repo.supabaseAccessToken.value ?: run {
        fail("Access token", "missing after refresh")
        return
    }
    val exp = jwtExp(token)
    if (exp == null) {
        fail("Access token", "not a valid JWT")
    } else {
        val mins = (exp - System.currentTimeMillis() / 1000L) / 60
        if (mins > 0) pass("Access token", "valid for $mins min") else fail("Access token", "expired")
    }

    val storedRefresh = LocalDiskCacheStore.loadRefreshToken(context)
    if (storedRefresh.isNullOrBlank()) fail("Refresh token storage", "not in encrypted storage. Sessions will not survive a restart.")
    else pass("Refresh token storage", "encrypted, present")

    // 4. Profile and search
    val found = SupabaseRemoteClient.searchUsersRemote(me.username, token)
    if (found.any { it.id == uid }) pass("Profile and search", "your profile is readable and searchable")
    else fail("Profile and search", "search for @${me.username} did not return your profile. Profile row missing or RLS blocks reads.")

    // 5. Settings, following, notifications
    if (SupabaseRemoteClient.fetchUserSettings(uid, token) != null) pass("Settings", "row loaded")
    else fail("Settings", "user_settings row missing or unreadable")
    pass("Following list", "${SupabaseRemoteClient.fetchFollowing(uid, token).size} accounts")
    pass("Notifications", "${SupabaseRemoteClient.fetchNotificationsFlat(uid, token).size} loaded")

    // 6. Feed and own posts
    val feed = SupabaseRemoteClient.fetchLiveFeedFlat(uid, token)
    val feedErr = SupabaseRemoteClient.lastFeedError
    if (feedErr != null) fail("Live feed", feedErr)
    else pass("Live feed", "${feed.size} threads loaded")

    val mine = feed.count { it.authorId == uid }
    // Read the count from the server. The phone's cached profile can be stale after a recount.
    val serverCount = found.firstOrNull { it.id == uid }?.threadsCount ?: me.threadsCount
    // The feed holds the newest 50 posts, so "mine" is a lower bound on your real post count.
    // mine above the profile count, or posts shown with a zero count, both mean the profile counter is wrong.
    if (feedErr == null && (mine > serverCount || (serverCount == 0 && mine > 0))) {
        fail("Own posts", "profile count is $serverCount but the feed shows $mine of your posts. Run migration 20261216000011 to recount.")
    } else if (feedErr == null && serverCount > 0 && mine == 0) {
        fail("Own posts", "profile says $serverCount threads but feed returned 0 of yours.")
    } else {
        pass("Own posts", "$mine of your posts in feed (profile count $serverCount)")
    }

    // 7. Realtime
    delay(3000L)
    if (repo.realtimeLive()) pass("Realtime socket", "connected")
    else fail("Realtime socket", "not connected after 3 seconds. Check the token and the Realtime publication.")

    // 8. Local cache
    val snapshot = LocalDiskCacheStore.loadFeedSnapshot(context)
    pass("Local feed cache", "${snapshot.size} cached threads on disk")

    // 8b. Every Supabase table, storage bucket and the auth session, one line each
    val health = SupabaseRemoteClient.healthReport(token)
    health.forEach { row ->
        when (row.status) {
            "PASS" -> pass(row.name, row.detail)
            "WARN" -> warn(row.name, row.detail)
            else -> fail(row.name, row.detail)
        }
    }

    // 9. Text post: insert, check feed, delete
    val textId = SupabaseRemoteClient.insertRemoteThread(
        authorId = uid,
        content = "[diagnostic text, auto-deleted]",
        parentId = null,
        mediaUrls = emptyList(),
        gifUrl = null,
        poll = null,
        accessToken = token
    )
    if (textId == null) {
        fail("Write post", "server rejected the insert. ${SupabaseRemoteClient.lastInsertError ?: "no error recorded"}")
    } else {
        pass("Write post", "inserted $textId")
        val seen = SupabaseRemoteClient.fetchLiveFeedFlat(uid, token).any { it.id == textId }
        if (seen) pass("New post in feed", "returned by the feed query")
        else fail("New post in feed", "inserted but the feed does not return it. ${SupabaseRemoteClient.lastFeedError ?: ""}")
        SupabaseRemoteClient.deleteRemoteThread(textId, token)
        pass("Delete post", "cleanup sent")
    }

    // 10. Photo: upload, attach to a post, check the feed returns it, delete
    val probe = File(context.cacheDir, "diag_probe.jpg").apply {
        writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()))
    }
    val publicUrl = SupabaseRemoteClient.uploadBinaryToStorage(
        context = context,
        bucket = SupabaseConfig.Buckets.THREAD_MEDIA,
        remotePath = "$uid/diag_${System.currentTimeMillis()}.jpg",
        localUriString = Uri.fromFile(probe).toString(),
        accessToken = token
    )
    if (publicUrl == null) {
        fail("Photo upload", "storage rejected the upload (bucket policy or token)")
    } else {
        val code = httpStatus(publicUrl)
        if (code in 200..299) pass("Photo upload", "public URL returns $code (4-byte test file left in storage)")
        else fail("Photo upload", "uploaded but public URL returns $code")

        val photoId = SupabaseRemoteClient.insertRemoteThread(
            authorId = uid,
            content = "[diagnostic photo, auto-deleted]",
            parentId = null,
            mediaUrls = listOf(publicUrl),
            gifUrl = null,
            poll = null,
            accessToken = token
        )
        if (photoId == null) {
            fail("Photo post insert", "server rejected the photo post. ${SupabaseRemoteClient.lastInsertError ?: "no error recorded"}")
        } else {
            val row = SupabaseRemoteClient.fetchLiveFeedFlat(uid, token).firstOrNull { it.id == photoId }
            when {
                row == null -> fail("Photo post in feed", "not returned by the feed query. ${SupabaseRemoteClient.lastFeedError ?: ""}")
                publicUrl in row.mediaPaths -> pass("Photo post in feed", "photo attached and returned")
                else -> fail("Photo post in feed", "returned post has ${row.mediaPaths.size} photos, expected the uploaded one")
            }
            SupabaseRemoteClient.deleteRemoteThread(photoId, token)
        }
    }

    // 11. Screens and language. Each screen row is backed by the table that screen reads.
    fun tableOk(name: String): Boolean = health.any { it.name == "Table $name" && it.status == "PASS" }
    fun screenRow(screen: String, ok: Boolean, detail: String) =
        if (ok) pass("Screen $screen", detail) else fail("Screen $screen", detail)

    screenRow("Feed", feedErr == null && tableOk("threads") && tableOk("thread_media"),
        "live feed query works; threads and thread_media tables reachable")
    screenRow("Search", found.isNotEmpty() && tableOk("profiles"),
        "search for @${me.username} returns profiles")
    screenRow("Inbox", tableOk("notifications") && tableOk("follows"),
        "notifications and follows tables reachable")
    screenRow("Profile", tableOk("profiles") && tableOk("threads") && mine <= serverCount,
        "own profile and post tables readable; post count matches")
    screenRow("Settings", tableOk("user_settings"), "user_settings table reachable")

    val lang = java.util.Locale.getDefault().language
    if (lang == "en") pass("Language", "device language is English; the app text is English")
    else fail("Language", "device language is '$lang' but the app has no translations. All UI text is hardcoded English. Add res/values-$lang/strings.xml and translate the strings.")
}
