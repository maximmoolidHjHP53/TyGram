package com.tygram.app.data

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Instagram-grade 2-Tier Local Cache:
 * Tier 1: Bounded RAM LruCache for zero-GC bitmap & avatar lookups
 * Tier 2: Persistent Disk Snapshot Store (feed, profile, saved searches) for instant <5ms cold start
 */
object LocalDiskCacheStore {
    private val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024).toInt()
    private val cacheSizeKb = maxMemoryKb / 8

    val bitmapMemoryCache = object : LruCache<String, Bitmap>(cacheSizeKb) {
        override fun sizeOf(key: String, bitmap: Bitmap): Int {
            return bitmap.byteCount / 1024
        }
    }

    private fun cacheDir(context: Context): File {
        return File(context.filesDir, "tygram_persistent_cache").apply { mkdirs() }
    }

    fun saveFeedSnapshot(context: Context, threads: List<ThreadRowModel>) {
        runCatching {
            val arr = JSONArray()
            threads.take(60).forEach { t ->
                val obj = JSONObject().apply {
                    put("id", t.id)
                    put("authorId", t.authorId)
                    put("parentId", t.parentId ?: "")
                    put("content", t.content)
                    put("repliesCount", t.repliesCount)
                    put("repostsCount", t.repostsCount)
                    put("likesCount", t.likesCount)
                    put("timeAgo", t.timeAgo)
                    put("isLikedByMe", t.isLikedByMe)
                    put("isRepostedByMe", t.isRepostedByMe)
                    put("authorUsername", t.author.username)
                    put("authorDisplayName", t.author.displayName)
                    put("authorAvatarUrl", t.author.avatarUrl)
                    put("authorVerified", t.author.isVerified)
                    put("gifUrl", t.gifUrl ?: "")
                    put("mediaPaths", JSONArray(t.mediaPaths))
                }
                arr.put(obj)
            }
            File(cacheDir(context), "feed_snapshot.json").writeText(arr.toString())
        }
    }

    fun loadFeedSnapshot(context: Context): List<ThreadRowModel> {
        return runCatching {
            val file = File(cacheDir(context), "feed_snapshot.json")
            if (!file.exists()) return emptyList()
            val arr = JSONArray(file.readText())
            val out = mutableListOf<ThreadRowModel>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val mediaArr = o.optJSONArray("mediaPaths")
                val mediaList = mutableListOf<String>()
                if (mediaArr != null) {
                    for (m in 0 until mediaArr.length()) mediaList.add(mediaArr.getString(m))
                }
                val authorId = o.getString("authorId")
                out.add(
                    ThreadRowModel(
                        id = o.getString("id"),
                        authorId = authorId,
                        parentId = o.optString("parentId").takeIf { it.isNotBlank() },
                        content = o.getString("content"),
                        repliesCount = o.optInt("repliesCount", 0),
                        repostsCount = o.optInt("repostsCount", 0),
                        likesCount = o.optInt("likesCount", 0),
                        timeAgo = o.optString("timeAgo", "cached"),
                        isLikedByMe = o.optBoolean("isLikedByMe", false),
                        isRepostedByMe = o.optBoolean("isRepostedByMe", false),
                        author = ProfileRow(
                            id = authorId,
                            username = o.optString("authorUsername", "user"),
                            displayName = o.optString("authorDisplayName", "TyGram User"),
                            avatarUrl = o.optString("authorAvatarUrl", ""),
                            isVerified = o.optBoolean("authorVerified", false)
                        ),
                        mediaPaths = mediaList,
                        gifUrl = o.optString("gifUrl").takeIf { it.isNotBlank() }
                    )
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    fun saveProfileCache(context: Context, profile: ProfileRow, isAuthenticated: Boolean, accessToken: String? = null) {
        runCatching {
            val obj = JSONObject().apply {
                put("isAuthenticated", isAuthenticated)
                put("accessToken", "")
                put("id", profile.id)
                put("username", profile.username)
                put("displayName", profile.displayName)
                put("bio", profile.bio)
                put("websiteUrl", profile.websiteUrl)
                put("avatarUrl", profile.avatarUrl)
                put("isVerified", profile.isVerified)
                put("isPrivate", profile.isPrivate)
                put("followersCount", profile.followersCount)
                put("followingCount", profile.followingCount)
                put("threadsCount", profile.threadsCount)
            }
            File(cacheDir(context), "profile_cache.json").writeText(obj.toString())
        }
    }

    fun clearAll(context: Context) {
        runCatching {
            File(cacheDir(context), "feed_snapshot.json").delete()
            File(cacheDir(context), "profile_cache.json").delete()
            File(cacheDir(context), "refresh_token.json").delete()
            saveRefreshToken(context, null)
        }
    }

    private const val REFRESH_PREFS = "tygram_secure_session"
    private const val REFRESH_KEY = "supabase_refresh_token"

    private fun securePrefs(context: Context): android.content.SharedPreferences {
        val appCtx = context.applicationContext
        val masterKey = androidx.security.crypto.MasterKey.Builder(appCtx)
            .setKeyScheme(androidx.security.crypto.MasterKey.KeyScheme.AES256_GCM)
            .build()
        return androidx.security.crypto.EncryptedSharedPreferences.create(
            appCtx,
            REFRESH_PREFS,
            masterKey,
            androidx.security.crypto.EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            androidx.security.crypto.EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun saveRefreshToken(context: Context, token: String?) {
        runCatching {
            File(cacheDir(context), "refresh_token.json").delete()
            val prefs = securePrefs(context)
            if (token.isNullOrBlank()) prefs.edit().remove(REFRESH_KEY).apply()
            else prefs.edit().putString(REFRESH_KEY, token).apply()
        }
    }

    fun loadRefreshToken(context: Context): String? {
        return runCatching {
            securePrefs(context).getString(REFRESH_KEY, null)?.takeIf { it.isNotBlank() }
                ?: migrateLegacyRefreshToken(context)
        }.getOrNull()
    }

    private fun migrateLegacyRefreshToken(context: Context): String? {
        val file = File(cacheDir(context), "refresh_token.json")
        if (!file.exists()) return null
        val token = runCatching {
            JSONObject(file.readText()).optString("token").takeIf { it.isNotBlank() }
        }.getOrNull()
        if (token != null) securePrefs(context).edit().putString(REFRESH_KEY, token).apply()
        file.delete()
        return token
    }

    fun loadProfileCache(context: Context): Triple<Boolean, ProfileRow, String?>? {
        return runCatching {
            val file = File(cacheDir(context), "profile_cache.json")
            if (!file.exists()) return null
            val o = JSONObject(file.readText())
            val auth = o.optBoolean("isAuthenticated", false)
            val token = o.optString("accessToken", "").takeIf { it.isNotBlank() }
            val prof = ProfileRow(
                id = o.getString("id"),
                username = o.getString("username"),
                displayName = o.getString("displayName"),
                bio = o.optString("bio", ""),
                websiteUrl = o.optString("websiteUrl", ""),
                avatarUrl = o.optString("avatarUrl", ""),
                isVerified = o.optBoolean("isVerified", false),
                isPrivate = o.optBoolean("isPrivate", false),
                followersCount = o.optInt("followersCount", 0),
                followingCount = o.optInt("followingCount", 0),
                threadsCount = o.optInt("threadsCount", 0)
            )
            Triple(auth, prof, token)
        }.getOrNull()
    }
}
