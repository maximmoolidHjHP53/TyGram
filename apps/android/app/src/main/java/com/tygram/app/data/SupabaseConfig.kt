package com.tygram.app.data

import com.tygram.app.BuildConfig

object SupabaseConfig {
    val SUPABASE_URL: String = BuildConfig.SUPABASE_URL
    val SUPABASE_PUBLISHABLE_KEY: String = BuildConfig.SUPABASE_PUBLISHABLE_KEY
    val GOOGLE_WEB_CLIENT_ID: String = BuildConfig.GOOGLE_WEB_CLIENT_ID

    val isLiveConnected: Boolean
        get() = SUPABASE_URL.isNotBlank() && SUPABASE_PUBLISHABLE_KEY.isNotBlank()

    object Tables {
        const val PROFILES = "profiles"
        const val USER_SETTINGS = "user_settings"
        const val THREADS = "threads"
        const val THREAD_POLLS = "thread_polls"
        const val POLL_OPTIONS = "poll_options"
        const val POLL_VOTES = "poll_votes"
        const val THREAD_MEDIA = "thread_media"
        const val THREAD_LIKES = "thread_likes"
        const val THREAD_REPOSTS = "thread_reposts"
        const val THREAD_BOOKMARKS = "thread_bookmarks"
        const val FOLLOWS = "follows"
        const val BLOCKS = "blocks"
        const val MUTES = "mutes"
        const val NOTIFICATIONS = "notifications"

        /** Every table the app reads or writes. The health check probes each one. */
        val ALL: List<String> = listOf(
            PROFILES, USER_SETTINGS, THREADS, THREAD_POLLS, POLL_OPTIONS, POLL_VOTES,
            THREAD_MEDIA, THREAD_LIKES, THREAD_REPOSTS, THREAD_BOOKMARKS, FOLLOWS, BLOCKS, MUTES, NOTIFICATIONS
        )
    }

    object Buckets {
        const val AVATARS = "avatars"
        const val THREAD_MEDIA = "thread-media"
    }
}
