package com.tygram.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object SupabaseRemoteClient {
    suspend fun upsertProfile(profile: ProfileRow, accessToken: String?) {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return
        withContext(Dispatchers.IO) {
            runCatching {
                val base = SupabaseConfig.SUPABASE_URL.trimEnd('/')
                val url = URL("$base/rest/v1/${SupabaseConfig.Tables.PROFILES}?on_conflict=id")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("apikey", SupabaseConfig.SUPABASE_PUBLISHABLE_KEY)
                    setRequestProperty("Authorization", "Bearer $accessToken")
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Prefer", "resolution=merge-duplicates")
                    doOutput = true
                    connectTimeout = 6000
                    readTimeout = 6000
                }
                val body = JSONObject().apply {
                    put("id", profile.id)
                    put("username", profile.username)
                    put("display_name", profile.displayName)
                    put("bio", profile.bio)
                    put("avatar_url", profile.avatarUrl)
                }.toString()
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                conn.responseCode
            }
        }
    }

    suspend fun insertRemoteThread(thread: ThreadRowModel, accessToken: String?) {
        if (!SupabaseConfig.isLiveConnected || accessToken.isNullOrBlank()) return
        withContext(Dispatchers.IO) {
            runCatching {
                val base = SupabaseConfig.SUPABASE_URL.trimEnd('/')
                val url = URL("$base/rest/v1/${SupabaseConfig.Tables.THREADS}")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("apikey", SupabaseConfig.SUPABASE_PUBLISHABLE_KEY)
                    setRequestProperty("Authorization", "Bearer $accessToken")
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                    connectTimeout = 6000
                    readTimeout = 6000
                }
                val body = JSONObject().apply {
                    put("author_id", thread.authorId)
                    put("content", thread.content)
                    if (thread.parentId != null) put("parent_id", thread.parentId)
                }.toString()
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                conn.responseCode
            }
        }
    }

    suspend fun fetchLatestThreads(): List<ThreadRowModel> {
        if (!SupabaseConfig.isLiveConnected) return emptyList()
        return withContext(Dispatchers.IO) {
            runCatching {
                val base = SupabaseConfig.SUPABASE_URL.trimEnd('/')
                val url = URL("$base/rest/v1/${SupabaseConfig.Tables.THREADS}?select=*,profiles(*)&order=created_at.desc&limit=30")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("apikey", SupabaseConfig.SUPABASE_PUBLISHABLE_KEY)
                    setRequestProperty("Authorization", "Bearer ${SupabaseConfig.SUPABASE_PUBLISHABLE_KEY}")
                    connectTimeout = 6000
                    readTimeout = 6000
                }
                if (conn.responseCode in 200..299) {
                    val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
                    val out = mutableListOf<ThreadRowModel>()
                    for (i in 0 until arr.length()) {
                        val row = arr.getJSONObject(i)
                        val prof = row.optJSONObject("profiles")
                        val authorId = row.getString("author_id")
                        val author = ProfileRow(
                            id = authorId,
                            username = prof?.optString("username", "user") ?: "user",
                            displayName = prof?.optString("display_name", "TyGram User") ?: "TyGram User",
                            avatarUrl = prof?.optString("avatar_url", "") ?: "",
                            isVerified = prof?.optBoolean("is_verified", false) ?: false
                        )
                        out.add(
                            ThreadRowModel(
                                id = row.getString("id"),
                                authorId = authorId,
                                parentId = row.optString("parent_id").takeIf { it.isNotBlank() && it != "null" },
                                content = row.getString("content"),
                                repliesCount = row.optInt("replies_count", 0),
                                repostsCount = row.optInt("reposts_count", 0),
                                likesCount = row.optInt("likes_count", 0),
                                timeAgo = "recent",
                                author = author
                            )
                        )
                    }
                    out
                } else emptyList()
            }.getOrDefault(emptyList())
        }
    }
}
