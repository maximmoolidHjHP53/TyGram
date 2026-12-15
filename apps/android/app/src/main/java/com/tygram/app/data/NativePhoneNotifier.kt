package com.tygram.app.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.tygram.app.MainActivity
import com.tygram.app.R
import java.util.concurrent.atomic.AtomicInteger

/**
 * Instagram-style Native Android System Notification Engine:
 * - Registers grouped high-priority NotificationChannels (Likes, Replies, Follows, Reposts)
 * - Dispatches real Android status-bar & lock-screen notifications when Realtime events arrive
 * - Respects user's Settings toggles (pushLikes, pushReplies, pushFollows, pushReposts)
 * - Supports deep-link tap navigation straight to the thread or follower's profile
 */
object NativePhoneNotifier {
    private const val CHANNEL_LIKES = "tygram_likes"
    private const val CHANNEL_COMMENTS = "tygram_comments"
    private const val CHANNEL_FOLLOWS = "tygram_follows"
    private const val CHANNEL_REPOSTS = "tygram_reposts"
    private const val GROUP_KEY_ACTIVITY = "com.tygram.app.ACTIVITY_GROUP"

    private val notifIdGenerator = AtomicInteger(1001)
    private var channelsInitialized = false

    fun ensureChannelsCreated(context: Context) {
        if (channelsInitialized) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channels = listOf(
                NotificationChannel(CHANNEL_LIKES, "Likes", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Alerts when someone likes your thread or reply"
                },
                NotificationChannel(CHANNEL_COMMENTS, "Comments & Replies", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Alerts when someone comments on your post or replies"
                },
                NotificationChannel(CHANNEL_FOLLOWS, "Followers & Follow-Backs", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Alerts when someone follows you or follows you back"
                },
                NotificationChannel(CHANNEL_REPOSTS, "Reposts & Quotes", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Alerts when someone reposts or quotes your thread"
                }
            )
            channels.forEach { nm.createNotificationChannel(it) }
        }
        channelsInitialized = true
    }

    fun dispatchSystemNotification(
        context: Context,
        type: String,
        actorName: String,
        actorUsername: String,
        actorId: String,
        threadId: String?,
        snippet: String,
        isMutualFollowBack: Boolean,
        settings: UserSettingsRow
    ) {
        // Respect user's Settings toggles
        val isAllowed = when (type) {
            "like" -> settings.pushLikes
            "reply", "mention" -> settings.pushReplies
            "follow" -> settings.pushFollows
            "repost", "quote" -> settings.pushReposts
            else -> true
        }
        if (!isAllowed) return

        // Verify Android 13+ POST_NOTIFICATIONS runtime permission
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        ensureChannelsCreated(context)

        val (channelId, smallIconRes, titleText, bodyText) = when (type) {
            "like" -> Quad(
                CHANNEL_LIKES,
                R.drawable.ic_like_filled,
                "New like on TyGram",
                "$actorName (@$actorUsername) liked your post${if (snippet.isNotBlank()) ": \"$snippet\"" else ""}"
            )
            "reply", "mention" -> Quad(
                CHANNEL_COMMENTS,
                R.drawable.ic_reply,
                "$actorName commented on your post",
                if (snippet.isNotBlank()) "\"$snippet\"" else "@$actorUsername replied to your thread"
            )
            "follow" -> Quad(
                CHANNEL_FOLLOWS,
                R.drawable.ic_nav_profile,
                if (isMutualFollowBack) "New follow back" else "New follower",
                if (isMutualFollowBack) "$actorName (@$actorUsername) followed you back"
                else "$actorName (@$actorUsername) started following you"
            )
            "repost", "quote" -> Quad(
                CHANNEL_REPOSTS,
                R.drawable.ic_repost,
                if (type == "quote") "New quote thread" else "New repost",
                "$actorName (@$actorUsername) ${if (type == "quote") "quoted" else "reposted"} your thread"
            )
            else -> Quad(
                CHANNEL_COMMENTS,
                R.drawable.ic_bell,
                "TyGram Activity",
                "$actorName interacted with you"
            )
        }

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("deep_link_type", type)
            putExtra("deep_link_actor_id", actorId)
            if (!threadId.isNullOrBlank()) putExtra("deep_link_thread_id", threadId)
        }

        val reqCode = notifIdGenerator.getAndIncrement()
        val pendingIntent = PendingIntent.getActivity(
            context,
            reqCode,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(smallIconRes)
            .setContentTitle(titleText)
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setGroup(GROUP_KEY_ACTIVITY)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(reqCode, notification)
        }
    }

    private data class Quad(val channel: String, val icon: Int, val title: String, val body: String)
}
