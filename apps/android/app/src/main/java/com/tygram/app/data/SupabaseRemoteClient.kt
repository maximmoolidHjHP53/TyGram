package com.tygram.app.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object SupabaseRemoteClient {
    @Volatile var lastFeedError: String? = null
    @Volatile var lastInsertError: String? = null

    private fun baseUrl(): String = SupabaseConfig.SUPABASE_URL.trimEnd('/')
    private fun pubKey(): String = SupabaseConfig.SUPABASE_PUBLISHABLE_KEY

    private fun authHeader(accessToken: String?): String {
        return "Bearer ${accessToken?.takeIf { it.isNotBlank() } ?: pubKey()}"
    }

    data class HealthRow(val name: String, val status: String, val detail: String)

    private fun httpRaw(method: String, path: String, accessToken: String?, body: String? = null): Triple<Int, String, Long> {
        val started = System.currentTimeMillis()
        return try {
            val conn = (URL("${baseUrl()}$path").openConnection() as HttpURLConnection).apply {
                requestMethod = method
                setRequestProperty("apikey", pubKey())
                setRequestProperty("Authorization", authHeader(accessToken))
                setRequestProperty("Content-Type", "application/json")
                connectTimeout = 8000
                readTimeout = 8000
                if (body != null) {
                    doOutput = true
                    outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
            }
            val code = conn.responseCode
            val stream = if (code < 400) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            Triple(code, text, System.currentTimeMillis() - started)
        } catch (e: Exception) {
            Triple(-1, e.javaClass.simpleName + ": " + (e.message ?: "no message"), System.currentTimeMillis() - started)
        }
    }

    private fun errorText(body: String): String = runCatching {
        val o = JSONObject(body)
        listOf("message", "msg", "error_description", "error").map { o.optString(it) }
            .firstOrNull { it.isNotBlank() } ?: body.take(160)
    }.getOrDefault(body.take(160))

    /** Live check of the auth session, every app table (with server-side schema facts), and the storage buckets. */
    suspend fun healthReport(accessToken: String?): List<HealthRow> = withContext(Dispatchers.IO) {
        val rows = mutableListOf<HealthRow>()

        val (authCode, authBody, authMs) = httpRaw("GET", "/auth/v1/user", accessToken)
        rows += if (authCode in 200..299) HealthRow("Auth session", "PASS", "valid, $authMs ms")
        else HealthRow("Auth session", "FAIL", "HTTP $authCode: ${errorText(authBody)}")

        // Server-side facts per table: exists, RLS, policy count, realtime membership.
        val schemaByTable = HashMap<String, JSONObject>()
        val (schemaCode, schemaBody, _) = httpRaw("POST", "/rest/v1/rpc/tygram_health", accessToken, "{}")
        val schemaError: String? = if (schemaCode in 200..299) {
            runCatching {
                val arr = JSONArray(schemaBody)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    schemaByTable[o.getString("table")] = o
                }
            }.exceptionOrNull()?.message
        } else "HTTP $schemaCode: ${errorText(schemaBody)}"

        for (t in SupabaseConfig.Tables.ALL) {
            val (code, body, ms) = httpRaw("GET", "/rest/v1/$t?select=*&limit=1", accessToken)
            val reach = when {
                code in 200..299 -> "reachable, $ms ms"
                code == -1 -> "network: $body"
                else -> "HTTP $code: ${errorText(body)}"
            }
            val s = schemaByTable[t]
            val schemaPart = when {
                schemaError != null -> "schema check unavailable ($schemaError). Run migration 20261216000010."
                s == null -> "schema check returned no row for this table"
                s.isNull("problem") -> "schema ok (RLS on, ${s.optInt("policies")} policies, realtime " +
                    (if (s.optBoolean("realtime")) "on" else "off") + ")"
                else -> s.optString("problem")
            }
            val status = when {
                code !in 200..299 -> "FAIL"
                s != null && !s.isNull("severity") -> s.optString("severity").uppercase()
                s == null || schemaError != null -> "WARN"
                else -> "PASS"
            }
            rows += HealthRow("Table $t", status, "$reach. $schemaPart")
        }

        // Listing one object works for any user who can read the bucket. The bucket metadata endpoint
        // does not: storage.buckets has no read policy, so it wrongly reports "Bucket not found".
        for (b in listOf(SupabaseConfig.Buckets.AVATARS, SupabaseConfig.Buckets.THREAD_MEDIA)) {
            val (code, body, ms) = httpRaw("POST", "/storage/v1/object/list/$b", accessToken, """{"prefix":"","limit":1,"offset":0}""")
            rows += if (code in 200..299) {
                HealthRow("Bucket $b", "PASS", "listable, $ms ms")
            } else HealthRow("Bucket $b", "FAIL", "HTTP $code: ${errorText(body)}")
        }
        rows
    }

    suspend fun refreshSession(refreshToken: String): Pair<String, String>? {
        if (!SupabaseConfig.isLiveConnected || refreshToken.isBlank()) return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val url = URL("${baseUrl()}/auth/v1/token?grant_type=refresh_token")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("apikey", pubKey())
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                    connectTimeout = 8000
                    readTimeout = 8000
                }
                val body = JSONObject().put("refresh_token", refreshToken).toString()
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode in 200..299) {
                    val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                    val access = json.optString("access_token")
                    val refresh = json.optString("refresh_token")
                    if (access.isNotBlank() && refresh.isNotBlank()) Pair(access, refresh) else null
                } else null
            }.getOrNull()
        }
    }

    // 1. STORAGE UPLOAD (Avatars & Thread Media Buckets)
    suspend fun uploadBinaryToStorage(
        context: Context,
        bucket: String,
        remotePath: String,
        localUriString: String,
        accessToken: String?
    ): String? {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val uri = Uri.parse(localUriString)
                val bytes = if (uri.scheme == "file") {
                    File(uri.path!!).readBytes()
                } else {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                } ?: return@runCatching null

                val url = URL("${baseUrl()}/storage/v1/object/$bucket/$remotePath")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("apikey", pubKey())
                    setRequestProperty("Authorization", "Bearer $accessToken")
                    setRequestProperty("Content-Type", "image/jpeg")
                    setRequestProperty("x-upsert", "true")
                    doOutput = true
                    connectTimeout = 12000
                    readTimeout = 12000
                }
                conn.outputStream.use { it.write(bytes) }
                if (conn.responseCode in 200..299) {
                    "${baseUrl()}/storage/v1/object/public/$bucket/$remotePath"
                } else null
            }.getOrNull()
        }
    }

    // 2. PROFILES & USER SETTINGS
    suspend fun fetchOrCreateProfile(
        userId: String,
        defaultUsername: String,
        defaultDisplayName: String,
        defaultAvatar: String,
        accessToken: String?
    ): ProfileRow? {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val getUrl = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.PROFILES}?id=eq.$userId&select=*")
                val getConn = (getUrl.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("apikey", pubKey())
                    setRequestProperty("Authorization", "Bearer $accessToken")
                }
                if (getConn.responseCode in 200..299) {
                    val arr = JSONArray(getConn.inputStream.bufferedReader().use { it.readText() })
                    if (arr.length() > 0) {
                        val existing = parseProfileJson(arr.getJSONObject(0))
                        if (existing.username.startsWith("user_") && existing.username != defaultUsername) {
                            return@runCatching upsertProfileSafe(
                                existing.copy(
                                    username = defaultUsername,
                                    displayName = if (existing.displayName == "TyGram User") defaultDisplayName else existing.displayName
                                ),
                                accessToken
                            )
                        }
                        return@runCatching existing
                    }
                }
                val created = ProfileRow(
                    id = userId,
                    username = defaultUsername,
                    displayName = defaultDisplayName,
                    avatarUrl = defaultAvatar
                )
                upsertProfileSafe(created, accessToken)
            }.getOrNull()
        }
    }

    suspend fun upsertProfileSafe(profile: ProfileRow, accessToken: String?): ProfileRow {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return profile
        return withContext(Dispatchers.IO) {
            val rawId = profile.id.replace("-", "")
            var candidate = profile
            for (attempt in 0..3) {
                val code = postProfileRow(candidate, accessToken)
                if (code != 409) return@withContext candidate
                candidate = profile.copy(username = "${profile.username.take(20)}_${rawId.take(4 + attempt)}")
            }
            candidate
        }
    }

    private fun postProfileRow(profile: ProfileRow, accessToken: String): Int {
        return runCatching {
            val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.PROFILES}?on_conflict=id")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("apikey", pubKey())
                setRequestProperty("Authorization", "Bearer $accessToken")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Prefer", "resolution=merge-duplicates")
                doOutput = true
            }
            val body = JSONObject().apply {
                put("id", profile.id)
                put("username", profile.username)
                put("display_name", profile.displayName)
                put("bio", profile.bio)
                put("website_url", profile.websiteUrl)
                put("avatar_url", profile.avatarUrl)
                put("is_private", profile.isPrivate)
            }.toString()
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            conn.responseCode
        }.getOrDefault(-1)
    }

    /** Returns the HTTP status: 2xx saved, 409 username taken, -1 no session or network error. */
    suspend fun saveProfileStrict(profile: ProfileRow, accessToken: String?): Int {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return -1
        return withContext(Dispatchers.IO) { postProfileRow(profile, accessToken) }
    }

    suspend fun upsertProfile(profile: ProfileRow, accessToken: String?) {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return
        withContext(Dispatchers.IO) {
            runCatching {
                val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.PROFILES}?on_conflict=id")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("apikey", pubKey())
                    setRequestProperty("Authorization", "Bearer $accessToken")
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Prefer", "resolution=merge-duplicates")
                    doOutput = true
                }
                val body = JSONObject().apply {
                    put("id", profile.id)
                    put("username", profile.username)
                    put("display_name", profile.displayName)
                    put("bio", profile.bio)
                    put("website_url", profile.websiteUrl)
                    put("avatar_url", profile.avatarUrl)
                    put("is_private", profile.isPrivate)
                }.toString()
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                conn.responseCode
            }
        }
    }

    suspend fun fetchUserSettings(userId: String, accessToken: String?): UserSettingsRow? {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.USER_SETTINGS}?user_id=eq.$userId&select=*")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("apikey", pubKey())
                    setRequestProperty("Authorization", "Bearer $accessToken")
                }
                if (conn.responseCode in 200..299) {
                    val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
                    if (arr.length() > 0) {
                        val o = arr.getJSONObject(0)
                        return@runCatching UserSettingsRow(
                            userId = userId,
                            pushLikes = o.optBoolean("push_likes", true),
                            pushReplies = o.optBoolean("push_replies", true),
                            pushReposts = o.optBoolean("push_reposts", true),
                            pushFollows = o.optBoolean("push_follows", true),
                            pushMentions = o.optBoolean("push_mentions", true),
                            whoCanReply = o.optString("who_can_reply", "everyone"),
                            hideLikeCounts = o.optBoolean("hide_like_counts", false),
                            sensitiveContentFilter = o.optString("sensitive_content_filter", "standard")
                        )
                    }
                }
                null
            }.getOrNull()
        }
    }

    suspend fun upsertUserSettings(settings: UserSettingsRow, accessToken: String?) {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return
        withContext(Dispatchers.IO) {
            runCatching {
                val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.USER_SETTINGS}?on_conflict=user_id")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("apikey", pubKey())
                    setRequestProperty("Authorization", "Bearer $accessToken")
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Prefer", "resolution=merge-duplicates")
                    doOutput = true
                }
                val body = JSONObject().apply {
                    put("user_id", settings.userId)
                    put("push_likes", settings.pushLikes)
                    put("push_replies", settings.pushReplies)
                    put("push_reposts", settings.pushReposts)
                    put("push_follows", settings.pushFollows)
                    put("push_mentions", settings.pushMentions)
                    put("who_can_reply", settings.whoCanReply)
                    put("hide_like_counts", settings.hideLikeCounts)
                    put("sensitive_content_filter", settings.sensitiveContentFilter)
                }.toString()
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                conn.responseCode
            }
        }
    }

    // 3. THREADS, MEDIA & POLLS
    suspend fun insertRemoteThread(
        authorId: String,
        content: String,
        parentId: String?,
        mediaUrls: List<String>,
        gifUrl: String?,
        poll: ThreadPoll?,
        accessToken: String?
    ): String? {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return null
        return withContext(Dispatchers.IO) {
            runCatching {
                lastInsertError = null
                val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.THREADS}")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("apikey", pubKey())
                    setRequestProperty("Authorization", "Bearer $accessToken")
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Prefer", "return=representation")
                    doOutput = true
                }
                val safeContent = content.trim().ifBlank { if (!gifUrl.isNullOrBlank()) "GIF" else "Photo" }
                val body = JSONObject().apply {
                    put("author_id", authorId)
                    put("content", safeContent)
                    if (parentId != null) put("parent_id", parentId)
                }.toString()
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

                if (conn.responseCode in 200..299) {
                    val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
                    val insertedId = arr.getJSONObject(0).getString("id")

                    // Insert uploaded photos into thread_media
                    mediaUrls.forEachIndexed { idx, mUrl ->
                        insertThreadMediaRow(insertedId, mUrl, "image", idx, accessToken)
                    }
                    // Insert GIF into thread_media
                    if (!gifUrl.isNullOrBlank()) {
                        insertThreadMediaRow(insertedId, gifUrl, "gif", 0, accessToken)
                    }
                    // Insert Poll & Options if present
                    if (poll != null) {
                        insertThreadPoll(insertedId, poll, accessToken)
                    }
                    insertedId
                } else {
                    val errBody = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    lastInsertError = "HTTP ${conn.responseCode}: ${errorText(errBody)}"
                    null
                }
            }.onFailure { lastInsertError = "${it.javaClass.simpleName}: ${it.message}" }.getOrNull()
        }
    }

    private fun insertThreadMediaRow(threadId: String, mediaUrl: String, mediaType: String, pos: Int, accessToken: String) {
        runCatching {
            val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.THREAD_MEDIA}")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("apikey", pubKey())
                setRequestProperty("Authorization", "Bearer $accessToken")
                setRequestProperty("Content-Type", "application/json")
                doOutput = true
            }
            val body = JSONObject().apply {
                put("thread_id", threadId)
                put("media_url", mediaUrl)
                put("media_type", mediaType)
                put("position", pos)
            }.toString()
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            conn.responseCode
        }
    }

    private fun insertThreadPoll(threadId: String, poll: ThreadPoll, accessToken: String) {
        runCatching {
            val pUrl = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.THREAD_POLLS}")
            val pConn = (pUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("apikey", pubKey())
                setRequestProperty("Authorization", "Bearer $accessToken")
                setRequestProperty("Content-Type", "application/json")
                doOutput = true
            }
            val pBody = JSONObject().apply {
                put("thread_id", threadId)
                put("question", poll.question)
                put("is_multiple_choice", poll.isMultipleChoice)
                put("is_quiz", poll.isQuiz)
                if (poll.correctOptionIndex != null) put("correct_option_index", poll.correctOptionIndex)
            }.toString()
            pConn.outputStream.use { it.write(pBody.toByteArray(Charsets.UTF_8)) }
            if (pConn.responseCode in 200..299) {
                val optsArr = JSONArray()
                poll.options.forEachIndexed { idx, opt ->
                    optsArr.put(JSONObject().apply {
                        put("thread_id", threadId)
                        put("option_index", idx)
                        put("label", opt.label)
                    })
                }
                val oUrl = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.POLL_OPTIONS}")
                val oConn = (oUrl.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("apikey", pubKey())
                    setRequestProperty("Authorization", "Bearer $accessToken")
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                }
                oConn.outputStream.use { it.write(optsArr.toString().toByteArray(Charsets.UTF_8)) }
                oConn.responseCode
            }
        }
    }

    private fun getJsonArray(path: String, accessToken: String?): JSONArray? {
        val conn = (URL("${baseUrl()}/rest/v1/$path").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("apikey", pubKey())
            setRequestProperty("Authorization", authHeader(accessToken))
            connectTimeout = 8000
            readTimeout = 8000
        }
        val code = conn.responseCode
        val stream = if (code < 400) conn.inputStream else conn.errorStream
        val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            lastFeedError = "HTTP $code: ${body.take(300)}"
            return null
        }
        return JSONArray(body)
    }

    /** One GET per chunk of ids, so long in.(...) lists never overflow the URL limit. */
    private fun getJsonArrayChunked(table: String, column: String, ids: List<String>, query: String, accessToken: String?): JSONArray {
        val out = JSONArray()
        ids.distinct().chunked(60).forEach { chunk ->
            val arr = getJsonArray("$table?$query&$column=in.(${chunk.joinToString(",")})", accessToken) ?: return@forEach
            for (i in 0 until arr.length()) out.put(arr.getJSONObject(i))
        }
        return out
    }

    /** Feed without nested embedding: separate plain queries joined in the app. */
    suspend fun fetchLiveFeedFlat(currentUserId: String, accessToken: String?, rootQuery: String = "parent_id=is.null&order=created_at.desc&limit=50"): List<ThreadRowModel> {
        if (!SupabaseConfig.isLiveConnected) return emptyList()
        return withContext(Dispatchers.IO) {
            lastFeedError = null
            runCatching {
                val rootsArr = getJsonArray("threads?select=*&$rootQuery", accessToken)
                    ?: return@runCatching emptyList<ThreadRowModel>()
                val rootIds = (0 until rootsArr.length()).map { rootsArr.getJSONObject(it).getString("id") }
                // Replies are fetched by parent, so they never compete with posts for the same 50 slots.
                val repliesArr = if (rootIds.isEmpty()) JSONArray() else getJsonArrayChunked("threads", "parent_id", rootIds, "select=*&order=created_at.asc&limit=2000", accessToken)
                val threadsArr = JSONArray()
                for (i in 0 until rootsArr.length()) threadsArr.put(rootsArr.getJSONObject(i))
                for (i in 0 until repliesArr.length()) threadsArr.put(repliesArr.getJSONObject(i))
                if (threadsArr.length() == 0) return@runCatching emptyList<ThreadRowModel>()

                val threadIds = (0 until threadsArr.length()).map { threadsArr.getJSONObject(it).getString("id") }
                val authorIds = (0 until threadsArr.length())
                    .map { threadsArr.getJSONObject(it).getString("author_id") }.distinct()
                val idList = threadIds.joinToString(",")
                val authorList = authorIds.joinToString(",")

                val profilesArr = getJsonArrayChunked("profiles", "id", authorIds, "select=*", accessToken)
                val mediaArr = getJsonArrayChunked("thread_media", "thread_id", threadIds, "select=*&order=position.asc", accessToken)
                val pollsArr = getJsonArray("thread_polls?select=*&thread_id=in.($idList)", accessToken)
                    ?: return@runCatching emptyList<ThreadRowModel>()
                val optsArr = getJsonArray("poll_options?select=*&thread_id=in.($idList)&order=option_index.asc", accessToken)
                    ?: return@runCatching emptyList<ThreadRowModel>()

                val profiles = HashMap<String, ProfileRow>()
                for (i in 0 until profilesArr.length()) {
                    val p = parseProfileJson(profilesArr.getJSONObject(i))
                    profiles[p.id] = p
                }

                val mediaByThread = HashMap<String, MutableList<String>>()
                val gifByThread = HashMap<String, String>()
                for (i in 0 until mediaArr.length()) {
                    val m = mediaArr.getJSONObject(i)
                    val tid = m.getString("thread_id")
                    if (m.optString("media_type") == "gif") gifByThread[tid] = m.optString("media_url")
                    else mediaByThread.getOrPut(tid) { mutableListOf() }.add(m.optString("media_url"))
                }

                val pollByThread = HashMap<String, JSONObject>()
                for (i in 0 until pollsArr.length()) {
                    val p = pollsArr.getJSONObject(i)
                    pollByThread[p.getString("thread_id")] = p
                }
                val optsByThread = HashMap<String, MutableList<JSONObject>>()
                for (i in 0 until optsArr.length()) {
                    val o = optsArr.getJSONObject(i)
                    optsByThread.getOrPut(o.getString("thread_id")) { mutableListOf() }.add(o)
                }

                val likedIds = fetchViewerLikedThreadIds(currentUserId, accessToken)
                val repostedIds = fetchViewerRepostedThreadIds(currentUserId, accessToken)
                val bookmarkedIds = fetchViewerBookmarkedThreadIds(currentUserId, accessToken)
                val votedOptionIds = fetchViewerPollVoteOptionIds(currentUserId, accessToken)

                val out = mutableListOf<ThreadRowModel>()
                for (i in 0 until threadsArr.length()) {
                    val row = threadsArr.getJSONObject(i)
                    val id = row.getString("id")
                    val authorId = row.getString("author_id")
                    val author = profiles[authorId]
                        ?: ProfileRow(id = authorId, username = "user", displayName = "TyGram User")

                    var parsedPoll: ThreadPoll? = null
                    val pr = pollByThread[id]
                    if (pr != null) {
                        val selected = mutableSetOf<String>()
                        val opts = (optsByThread[id] ?: emptyList<JSONObject>())
                            .sortedBy { it.optInt("option_index") }
                            .map { o ->
                                val oid = o.getString("id")
                                if (oid in votedOptionIds) selected.add(oid)
                                PollOption(id = oid, label = o.getString("label"), votesCount = o.optInt("votes_count", 0))
                            }
                        parsedPoll = ThreadPoll(
                            question = pr.optString("question"),
                            options = opts,
                            isMultipleChoice = pr.optBoolean("is_multiple_choice", false),
                            isQuiz = pr.optBoolean("is_quiz", false),
                            correctOptionIndex = if (pr.isNull("correct_option_index")) null else pr.optInt("correct_option_index"),
                            selectedOptionIds = selected
                        )
                    }

                    out.add(
                        ThreadRowModel(
                            id = id,
                            authorId = authorId,
                            parentId = row.optString("parent_id").takeIf { it.isNotBlank() && it != "null" },
                            quoteThreadId = row.optString("quote_thread_id").takeIf { it.isNotBlank() && it != "null" },
                            content = row.getString("content"),
                            repliesCount = row.optInt("replies_count", 0),
                            repostsCount = row.optInt("reposts_count", 0),
                            likesCount = row.optInt("likes_count", 0),
                            timeAgo = formatRelativeTime(row.optString("created_at")),
                            author = author,
                            isLikedByMe = id in likedIds,
                            isRepostedByMe = id in repostedIds,
                            isBookmarkedByMe = id in bookmarkedIds,
                            poll = parsedPoll,
                            mediaPaths = mediaByThread[id]?.toList() ?: emptyList(),
                            gifUrl = gifByThread[id]
                        )
                    )
                }
                out
            }.getOrDefault(emptyList())
        }
    }

    suspend fun fetchLiveFeed(currentUserId: String, accessToken: String?): List<ThreadRowModel> {
        if (!SupabaseConfig.isLiveConnected) return emptyList()
        return withContext(Dispatchers.IO) {
            runCatching {
                val select = URLEncoder.encode("*,profiles(*),thread_media(*),thread_polls(*,poll_options(*))", "UTF-8")
                val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.THREADS}?select=$select&order=created_at.desc&limit=50")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("apikey", pubKey())
                    setRequestProperty("Authorization", authHeader(accessToken))
                    connectTimeout = 8000
                    readTimeout = 8000
                }
                lastFeedError = null
                if (conn.responseCode !in 200..299) {
                    val body = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty().take(200)
                    lastFeedError = "HTTP ${conn.responseCode}: $body"
                    return@runCatching emptyList()
                }

                val likedIds = fetchViewerLikedThreadIds(currentUserId, accessToken)
                val repostedIds = fetchViewerRepostedThreadIds(currentUserId, accessToken)
                val bookmarkedIds = fetchViewerBookmarkedThreadIds(currentUserId, accessToken)
                val votedOptionIds = fetchViewerPollVoteOptionIds(currentUserId, accessToken)

                val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
                val out = mutableListOf<ThreadRowModel>()
                for (i in 0 until arr.length()) {
                    val row = arr.getJSONObject(i)
                    val id = row.getString("id")
                    val authorId = row.getString("author_id")
                    val profObj = row.optJSONObject("profiles")
                    val author = if (profObj != null) parseProfileJson(profObj) else ProfileRow(id = authorId, username = "user", displayName = "TyGram User")

                    // Parse media
                    val mediaArr = row.optJSONArray("thread_media")
                    val photoUrls = mutableListOf<String>()
                    var gifUrl: String? = null
                    if (mediaArr != null) {
                        for (m in 0 until mediaArr.length()) {
                            val mObj = mediaArr.getJSONObject(m)
                            if (mObj.optString("media_type") == "gif") {
                                gifUrl = mObj.optString("media_url")
                            } else {
                                photoUrls.add(mObj.optString("media_url"))
                            }
                        }
                    }

                    // Parse poll (PostgREST may return JSONObject or 1-element JSONArray)
                    val pollObj = row.optJSONObject("thread_polls")
                        ?: row.optJSONArray("thread_polls")?.takeIf { it.length() > 0 }?.optJSONObject(0)
                    var parsedPoll: ThreadPoll? = null
                    if (pollObj != null) {
                        val optsJson = pollObj.optJSONArray("poll_options")
                        val opts = mutableListOf<PollOption>()
                        val selectedSet = mutableSetOf<String>()
                        if (optsJson != null) {
                            for (o in 0 until optsJson.length()) {
                                val oo = optsJson.getJSONObject(o)
                                val oid = oo.getString("id")
                                if (oid in votedOptionIds) selectedSet.add(oid)
                                opts.add(
                                    PollOption(
                                        id = oid,
                                        label = oo.getString("label"),
                                        votesCount = oo.optInt("votes_count", 0)
                                    )
                                )
                            }
                        }
                        parsedPoll = ThreadPoll(
                            question = pollObj.optString("question"),
                            options = opts,
                            isMultipleChoice = pollObj.optBoolean("is_multiple_choice", false),
                            isQuiz = pollObj.optBoolean("is_quiz", false),
                            correctOptionIndex = if (pollObj.isNull("correct_option_index")) null else pollObj.optInt("correct_option_index"),
                            selectedOptionIds = selectedSet
                        )
                    }

                    out.add(
                        ThreadRowModel(
                            id = id,
                            authorId = authorId,
                            parentId = row.optString("parent_id").takeIf { it.isNotBlank() && it != "null" },
                            quoteThreadId = row.optString("quote_thread_id").takeIf { it.isNotBlank() && it != "null" },
                            content = row.getString("content"),
                            repliesCount = row.optInt("replies_count", 0),
                            repostsCount = row.optInt("reposts_count", 0),
                            likesCount = row.optInt("likes_count", 0),
                            timeAgo = formatRelativeTime(row.optString("created_at")),
                            author = author,
                            isLikedByMe = id in likedIds,
                            isRepostedByMe = id in repostedIds,
                            isBookmarkedByMe = id in bookmarkedIds,
                            poll = parsedPoll,
                            mediaPaths = photoUrls,
                            gifUrl = gifUrl
                        )
                    )
                }
                out
            }.onFailure { lastFeedError = it.message }.getOrDefault(emptyList())
        }
    }

    // 4. LIKES, REPOSTS, POLL VOTES, FOLLOWS & BLOCKS
    suspend fun syncLike(userId: String, threadId: String, isLiked: Boolean, accessToken: String?) {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return
        withContext(Dispatchers.IO) {
            runCatching {
                if (isLiked) {
                    val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.THREAD_LIKES}")
                    val conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        setRequestProperty("apikey", pubKey())
                        setRequestProperty("Authorization", "Bearer $accessToken")
                        setRequestProperty("Content-Type", "application/json")
                        doOutput = true
                    }
                    conn.outputStream.use { it.write("""{"user_id":"$userId","thread_id":"$threadId"}""".toByteArray()) }
                    conn.responseCode
                } else {
                    val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.THREAD_LIKES}?user_id=eq.$userId&thread_id=eq.$threadId")
                    val conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "DELETE"
                        setRequestProperty("apikey", pubKey())
                        setRequestProperty("Authorization", "Bearer $accessToken")
                    }
                    conn.responseCode
                }
            }
        }
    }

    suspend fun syncRepost(userId: String, threadId: String, isReposted: Boolean, accessToken: String?) {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return
        withContext(Dispatchers.IO) {
            runCatching {
                if (isReposted) {
                    val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.THREAD_REPOSTS}")
                    val conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        setRequestProperty("apikey", pubKey())
                        setRequestProperty("Authorization", "Bearer $accessToken")
                        setRequestProperty("Content-Type", "application/json")
                        doOutput = true
                    }
                    conn.outputStream.use { it.write("""{"user_id":"$userId","thread_id":"$threadId"}""".toByteArray()) }
                    conn.responseCode
                } else {
                    val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.THREAD_REPOSTS}?user_id=eq.$userId&thread_id=eq.$threadId")
                    val conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "DELETE"
                        setRequestProperty("apikey", pubKey())
                        setRequestProperty("Authorization", "Bearer $accessToken")
                    }
                    conn.responseCode
                }
            }
        }
    }

    suspend fun syncPollVote(userId: String, threadId: String, optionId: String, addVote: Boolean, accessToken: String?) {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return
        withContext(Dispatchers.IO) {
            runCatching {
                if (addVote) {
                    val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.POLL_VOTES}")
                    val conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        setRequestProperty("apikey", pubKey())
                        setRequestProperty("Authorization", "Bearer $accessToken")
                        setRequestProperty("Content-Type", "application/json")
                        doOutput = true
                    }
                    conn.outputStream.use { it.write("""{"user_id":"$userId","thread_id":"$threadId","option_id":"$optionId"}""".toByteArray()) }
                    conn.responseCode
                } else {
                    val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.POLL_VOTES}?user_id=eq.$userId&thread_id=eq.$threadId&option_id=eq.$optionId")
                    val conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "DELETE"
                        setRequestProperty("apikey", pubKey())
                        setRequestProperty("Authorization", "Bearer $accessToken")
                    }
                    conn.responseCode
                }
            }
        }
    }

    suspend fun syncFollow(followerId: String, followingId: String, isFollowing: Boolean, accessToken: String?) {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return
        withContext(Dispatchers.IO) {
            runCatching {
                if (isFollowing) {
                    val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.FOLLOWS}")
                    val conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        setRequestProperty("apikey", pubKey())
                        setRequestProperty("Authorization", "Bearer $accessToken")
                        setRequestProperty("Content-Type", "application/json")
                        doOutput = true
                    }
                    conn.outputStream.use { it.write("""{"follower_id":"$followerId","following_id":"$followingId"}""".toByteArray()) }
                    conn.responseCode
                } else {
                    val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.FOLLOWS}?follower_id=eq.$followerId&following_id=eq.$followingId")
                    val conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "DELETE"
                        setRequestProperty("apikey", pubKey())
                        setRequestProperty("Authorization", "Bearer $accessToken")
                    }
                    conn.responseCode
                }
            }
        }
    }

    suspend fun syncBlock(blockerId: String, blockedId: String, accessToken: String?) {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return
        withContext(Dispatchers.IO) {
            runCatching {
                val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.BLOCKS}")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("apikey", pubKey())
                    setRequestProperty("Authorization", "Bearer $accessToken")
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                }
                conn.outputStream.use { it.write("""{"blocker_id":"$blockerId","blocked_id":"$blockedId"}""".toByteArray()) }
                conn.responseCode
            }
        }
    }

    // 5. LIVE SEARCH, FOLLOWERS/FOLLOWING & INBOX NOTIFICATIONS
    suspend fun searchUsersRemote(query: String, accessToken: String?): List<ProfileRow> {
        if (!SupabaseConfig.isLiveConnected || query.isBlank()) return emptyList()
        return withContext(Dispatchers.IO) {
            runCatching {
                val clean = URLEncoder.encode(query.trim().removePrefix("@"), "UTF-8")
                val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.PROFILES}?or=(username.ilike.*$clean*,display_name.ilike.*$clean*)&limit=20")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("apikey", pubKey())
                    setRequestProperty("Authorization", authHeader(accessToken))
                }
                if (conn.responseCode in 200..299) {
                    val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
                    (0 until arr.length()).map { parseProfileJson(arr.getJSONObject(it)) }
                } else emptyList()
            }.getOrDefault(emptyList())
        }
    }

    /** Notifications without nested embedding. Snippet = text of the thread the notification points at. */
    suspend fun fetchNotificationsFlat(userId: String, accessToken: String?): List<NotificationRow> {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return emptyList()
        return withContext(Dispatchers.IO) {
            runCatching {
                val notifArr = getJsonArray("notifications?select=*&recipient_id=eq.$userId&order=created_at.desc&limit=80", accessToken)
                    ?: return@runCatching emptyList<NotificationRow>()
                if (notifArr.length() == 0) return@runCatching emptyList<NotificationRow>()

                val actorIds = (0 until notifArr.length()).map { notifArr.getJSONObject(it).getString("actor_id") }.distinct()
                val threadIds = (0 until notifArr.length()).mapNotNull {
                    notifArr.getJSONObject(it).optString("thread_id").takeIf { s -> s.isNotBlank() && s != "null" }
                }.distinct()

                val profilesArr = getJsonArray("profiles?select=*&id=in.(${actorIds.joinToString(",")})", accessToken)
                    ?: return@runCatching emptyList<NotificationRow>()
                val profiles = HashMap<String, ProfileRow>()
                for (i in 0 until profilesArr.length()) {
                    val p = parseProfileJson(profilesArr.getJSONObject(i))
                    profiles[p.id] = p
                }

                val snippets = HashMap<String, String>()
                if (threadIds.isNotEmpty()) {
                    val tArr = getJsonArray("threads?select=id,content&id=in.(${threadIds.joinToString(",")})", accessToken)
                        ?: return@runCatching emptyList<NotificationRow>()
                    for (i in 0 until tArr.length()) {
                        val t = tArr.getJSONObject(i)
                        snippets[t.getString("id")] = t.optString("content")
                    }
                }

                (0 until notifArr.length()).map { i ->
                    val o = notifArr.getJSONObject(i)
                    val actorId = o.getString("actor_id")
                    val tid = o.optString("thread_id").takeIf { it.isNotBlank() && it != "null" }
                    NotificationRow(
                        id = o.getString("id"),
                        recipientId = userId,
                        actor = profiles[actorId] ?: ProfileRow(id = actorId, username = "user", displayName = "User"),
                        type = o.getString("type"),
                        threadId = tid,
                        snippet = if (tid != null) snippets[tid].orEmpty() else "",
                        isRead = o.optBoolean("is_read", false),
                        timeAgo = formatRelativeTime(o.optString("created_at"))
                    )
                }
            }.getOrDefault(emptyList())
        }
    }

    /** Accounts that follow userId. */
    suspend fun fetchFollowersFlat(userId: String, accessToken: String?): List<ProfileRow> {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return emptyList()
        return withContext(Dispatchers.IO) {
            runCatching {
                val fArr = getJsonArray("follows?select=follower_id,status,created_at&following_id=eq.$userId&order=created_at.desc&limit=300", accessToken)
                    ?: return@runCatching emptyList<ProfileRow>()
                if (fArr.length() == 0) return@runCatching emptyList<ProfileRow>()
                val ids = (0 until fArr.length()).map { fArr.getJSONObject(it).getString("follower_id") }.distinct()
                val pArr = getJsonArray("profiles?select=*&id=in.(${ids.joinToString(",")})", accessToken)
                    ?: return@runCatching emptyList<ProfileRow>()
                (0 until pArr.length()).map { parseProfileJson(pArr.getJSONObject(it)) }
            }.getOrDefault(emptyList())
        }
    }

    suspend fun fetchNotifications(userId: String, accessToken: String?): List<NotificationRow> {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return emptyList()
        return withContext(Dispatchers.IO) {
            runCatching {
                val select = URLEncoder.encode("*,actor:profiles!notifications_actor_id_fkey(*)", "UTF-8")
                val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.NOTIFICATIONS}?recipient_id=eq.$userId&select=$select&order=created_at.desc&limit=40")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("apikey", pubKey())
                    setRequestProperty("Authorization", "Bearer $accessToken")
                }
                if (conn.responseCode in 200..299) {
                    val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
                    (0 until arr.length()).map { i ->
                        val o = arr.getJSONObject(i)
                        val actorObj = o.optJSONObject("actor")
                        val actor = if (actorObj != null) parseProfileJson(actorObj) else ProfileRow(id = o.getString("actor_id"), username = "user", displayName = "User")
                        NotificationRow(
                            id = o.getString("id"),
                            recipientId = userId,
                            actor = actor,
                            type = o.getString("type"),
                            threadId = o.optString("thread_id").takeIf { it.isNotBlank() && it != "null" },
                            snippet = "",
                            isRead = o.optBoolean("is_read", false),
                            timeAgo = formatRelativeTime(o.optString("created_at"))
                        )
                    }
                } else emptyList()
            }.getOrDefault(emptyList())
        }
    }


    suspend fun markAllNotificationsRead(userId: String, accessToken: String?) {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return
        withContext(Dispatchers.IO) {
            runCatching {
                val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.NOTIFICATIONS}?recipient_id=eq.$userId&is_read=eq.false")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "PATCH"
                    setRequestProperty("apikey", pubKey())
                    setRequestProperty("Authorization", "Bearer $accessToken")
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                }
                conn.outputStream.use { it.write("{\"is_read\":true}".toByteArray()) }
                conn.responseCode
            }
        }
    }


    suspend fun deleteRemoteThread(threadId: String, accessToken: String?) {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return
        withContext(Dispatchers.IO) {
            runCatching {
                val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.THREADS}?id=eq.$threadId")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "DELETE"
                    setRequestProperty("apikey", pubKey())
                    setRequestProperty("Authorization", "Bearer $accessToken")
                }
                conn.responseCode
            }
        }
    }

    suspend fun togglePinRemoteThread(threadId: String, isPinned: Boolean, accessToken: String?) {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return
        withContext(Dispatchers.IO) {
            runCatching {
                val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.THREADS}?id=eq.$threadId")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "PATCH"
                    setRequestProperty("apikey", pubKey())
                    setRequestProperty("Authorization", "Bearer $accessToken")
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                }
                conn.outputStream.use { it.write("{\"is_pinned\":$isPinned}".toByteArray()) }
                conn.responseCode
            }
        }
    }

    suspend fun insertQuoteThread(authorId: String, content: String, quoteThreadId: String, accessToken: String?): String? {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.THREADS}")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("apikey", pubKey())
                    setRequestProperty("Authorization", "Bearer $accessToken")
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Prefer", "return=representation")
                    doOutput = true
                }
                val body = JSONObject().apply {
                    put("author_id", authorId)
                    put("content", content.trim())
                    put("quote_thread_id", quoteThreadId)
                }.toString()
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode in 200..299) {
                    JSONArray(conn.inputStream.bufferedReader().use { it.readText() }).getJSONObject(0).getString("id")
                } else null
            }.getOrNull()
        }
    }

    suspend fun deleteRemoteBlock(blockerId: String, blockedId: String, accessToken: String?) {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return
        withContext(Dispatchers.IO) {
            runCatching {
                val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.BLOCKS}?blocker_id=eq.$blockerId&blocked_id=eq.$blockedId")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "DELETE"
                    setRequestProperty("apikey", pubKey())
                    setRequestProperty("Authorization", "Bearer $accessToken")
                }
                conn.responseCode
            }
        }
    }

    suspend fun fetchFollowers(userId: String, accessToken: String?): List<ProfileRow> {
        if (!SupabaseConfig.isLiveConnected) return emptyList()
        return withContext(Dispatchers.IO) {
            runCatching {
                val select = URLEncoder.encode("follower:profiles!follows_follower_id_fkey(*)", "UTF-8")
                val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.FOLLOWS}?following_id=eq.$userId&select=$select")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("apikey", pubKey())
                    setRequestProperty("Authorization", authHeader(accessToken))
                }
                if (conn.responseCode in 200..299) {
                    val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
                    (0 until arr.length()).mapNotNull { i ->
                        arr.getJSONObject(i).optJSONObject("follower")?.let { parseProfileJson(it) }
                    }
                } else emptyList()
            }.getOrDefault(emptyList())
        }
    }

    suspend fun fetchFollowing(userId: String, accessToken: String?): List<ProfileRow> {
        if (!SupabaseConfig.isLiveConnected) return emptyList()
        return withContext(Dispatchers.IO) {
            runCatching {
                val select = URLEncoder.encode("following:profiles!follows_following_id_fkey(*)", "UTF-8")
                val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.FOLLOWS}?follower_id=eq.$userId&select=$select")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("apikey", pubKey())
                    setRequestProperty("Authorization", authHeader(accessToken))
                }
                if (conn.responseCode in 200..299) {
                    val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
                    (0 until arr.length()).mapNotNull { i ->
                        arr.getJSONObject(i).optJSONObject("following")?.let { parseProfileJson(it) }
                    }
                } else emptyList()
            }.getOrDefault(emptyList())
        }
    }


    suspend fun syncBookmark(userId: String, threadId: String, isBookmarked: Boolean, accessToken: String?) {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return
        withContext(Dispatchers.IO) {
            runCatching {
                if (isBookmarked) {
                    val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.THREAD_BOOKMARKS}")
                    val conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        setRequestProperty("apikey", pubKey())
                        setRequestProperty("Authorization", "Bearer $accessToken")
                        setRequestProperty("Content-Type", "application/json")
                        doOutput = true
                    }
                    conn.outputStream.use { it.write("""{"user_id":"$userId","thread_id":"$threadId"}""".toByteArray()) }
                    conn.responseCode
                } else {
                    val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.THREAD_BOOKMARKS}?user_id=eq.$userId&thread_id=eq.$threadId")
                    val conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "DELETE"
                        setRequestProperty("apikey", pubKey())
                        setRequestProperty("Authorization", "Bearer $accessToken")
                    }
                    conn.responseCode
                }
            }
        }
    }

    private fun fetchViewerBookmarkedThreadIds(userId: String, accessToken: String?): Set<String> {
        if (accessToken.isNullOrBlank()) return emptySet()
        return runCatching {
            val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.THREAD_BOOKMARKS}?user_id=eq.$userId&select=thread_id")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("apikey", pubKey())
                setRequestProperty("Authorization", "Bearer $accessToken")
            }
            if (conn.responseCode in 200..299) {
                val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
                (0 until arr.length()).map { arr.getJSONObject(it).getString("thread_id") }.toSet()
            } else emptySet()
        }.getOrDefault(emptySet())
    }

    private fun fetchViewerLikedThreadIds(userId: String, accessToken: String?): Set<String> {
        if (accessToken.isNullOrBlank()) return emptySet()
        return runCatching {
            val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.THREAD_LIKES}?user_id=eq.$userId&select=thread_id")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("apikey", pubKey())
                setRequestProperty("Authorization", "Bearer $accessToken")
            }
            if (conn.responseCode in 200..299) {
                val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
                (0 until arr.length()).map { arr.getJSONObject(it).getString("thread_id") }.toSet()
            } else emptySet()
        }.getOrDefault(emptySet())
    }

    private fun fetchViewerRepostedThreadIds(userId: String, accessToken: String?): Set<String> {
        if (accessToken.isNullOrBlank()) return emptySet()
        return runCatching {
            val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.THREAD_REPOSTS}?user_id=eq.$userId&select=thread_id")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("apikey", pubKey())
                setRequestProperty("Authorization", "Bearer $accessToken")
            }
            if (conn.responseCode in 200..299) {
                val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
                (0 until arr.length()).map { arr.getJSONObject(it).getString("thread_id") }.toSet()
            } else emptySet()
        }.getOrDefault(emptySet())
    }

    private fun fetchViewerPollVoteOptionIds(userId: String, accessToken: String?): Set<String> {
        if (accessToken.isNullOrBlank()) return emptySet()
        return runCatching {
            val url = URL("${baseUrl()}/rest/v1/${SupabaseConfig.Tables.POLL_VOTES}?user_id=eq.$userId&select=option_id")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("apikey", pubKey())
                setRequestProperty("Authorization", "Bearer $accessToken")
            }
            if (conn.responseCode in 200..299) {
                val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
                (0 until arr.length()).map { arr.getJSONObject(it).getString("option_id") }.toSet()
            } else emptySet()
        }.getOrDefault(emptySet())
    }

    private fun parseProfileJson(o: JSONObject): ProfileRow {
        return ProfileRow(
            id = o.getString("id"),
            username = o.optString("username", "user"),
            displayName = o.optString("display_name", "TyGram User"),
            bio = o.optString("bio", ""),
            websiteUrl = o.optString("website_url", ""),
            avatarUrl = o.optString("avatar_url", ""),
            isVerified = o.optBoolean("is_verified", false),
            isPrivate = o.optBoolean("is_private", false),
            followersCount = o.optInt("followers_count", 0),
            followingCount = o.optInt("following_count", 0),
            threadsCount = o.optInt("threads_count", 0)
        )
    }

    private fun formatRelativeTime(iso: String): String {
        if (iso.isBlank()) return "now"
        return runCatching {
            val instant = java.time.Instant.parse(iso)
            val mins = java.time.Duration.between(instant, java.time.Instant.now()).toMinutes().coerceAtLeast(0)
            when {
                mins < 1 -> "Just now"
                mins < 60 -> "${mins}m"
                mins < 1440 -> "${mins / 60}h"
                else -> "${mins / 1440}d"
            }
        }.getOrDefault("now")
    }
}
