package com.tygram.app.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.*
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.tygram.app.MainActivity
import com.tygram.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger

/**
 * Instagram-Grade Native Android Push Notification Engine:
 * - Downloads & crops the sender's profile picture into a crisp circular Bitmap (setLargeIcon)
 * - Falls back to a Material circular avatar with the sender's initial letter when avatarUrl is blank
 * - Registers 4 high-importance NotificationChannels (Likes, Comments, Follows, Reposts)
 * - Includes direct tap deep-linking + inline Follow Back / View Thread notification action buttons
 */
object NativePhoneNotifier {
    private const val CHANNEL_LIKES = "tygram_likes"
    private const val CHANNEL_COMMENTS = "tygram_comments"
    private const val CHANNEL_FOLLOWS = "tygram_follows"
    private const val CHANNEL_REPOSTS = "tygram_reposts"
    private const val GROUP_KEY_ACTIVITY = "com.tygram.app.ACTIVITY_GROUP"

    private val notifIdGenerator = AtomicInteger(2001)
    private var channelsInitialized = false

    fun ensureChannelsCreated(context: Context) {
        if (channelsInitialized) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channels = listOf(
                NotificationChannel(CHANNEL_LIKES, "Likes", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Alerts when someone likes your post or reply"
                    enableVibration(true)
                },
                NotificationChannel(CHANNEL_COMMENTS, "Comments & Replies", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Alerts when someone comments on your post"
                    enableVibration(true)
                },
                NotificationChannel(CHANNEL_FOLLOWS, "Followers & Follow-Backs", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Alerts when someone follows you or follows you back"
                    enableVibration(true)
                },
                NotificationChannel(CHANNEL_REPOSTS, "Reposts & Quotes", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Alerts when someone reposts or quotes your post"
                    enableVibration(true)
                }
            )
            channels.forEach { nm.createNotificationChannel(it) }
        }
        channelsInitialized = true
    }

    suspend fun dispatchSystemNotification(
        context: Context,
        type: String,
        actorName: String,
        actorUsername: String,
        actorAvatarUrl: String,
        actorId: String,
        threadId: String?,
        snippet: String,
        isMutualFollowBack: Boolean,
        settings: UserSettingsRow
    ) {
        val isAllowed = when (type) {
            "like" -> settings.pushLikes
            "reply", "mention" -> settings.pushReplies
            "follow" -> settings.pushFollows
            "repost", "quote" -> settings.pushReposts
            else -> true
        }
        if (!isAllowed) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        ensureChannelsCreated(context)

        // Fetch & crop sender's circular profile picture on IO thread
        val circularAvatarBitmap = loadCircularSenderBitmap(actorAvatarUrl, actorName)

        val (channelId, smallIconRes, titleText, bodyText) = when (type) {
            "like" -> Quad(
                CHANNEL_LIKES,
                R.drawable.ic_like_filled,
                "TyGram • $actorName",
                "liked your post${if (snippet.isNotBlank()) ": \"$snippet\"" else ""}"
            )
            "reply", "mention" -> Quad(
                CHANNEL_COMMENTS,
                R.drawable.ic_reply,
                "TyGram • $actorName",
                if (snippet.isNotBlank()) "commented: \"$snippet\"" else "commented on your post"
            )
            "follow" -> Quad(
                CHANNEL_FOLLOWS,
                R.drawable.ic_nav_profile,
                "TyGram • $actorName",
                if (isMutualFollowBack) "@$actorUsername followed you back" else "@$actorUsername started following you"
            )
            "repost", "quote" -> Quad(
                CHANNEL_REPOSTS,
                R.drawable.ic_repost,
                "TyGram • $actorName",
                if (type == "quote") "quoted your post: \"$snippet\"" else "reposted your post"
            )
            else -> Quad(
                CHANNEL_COMMENTS,
                R.drawable.ic_bell,
                "TyGram • $actorName",
                "interacted with your profile"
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

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(smallIconRes)
            .setLargeIcon(circularAvatarBitmap)
            .setContentTitle(titleText)
            .setContentText(bodyText)
            .setSubText("@$actorUsername")
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setGroup(GROUP_KEY_ACTIVITY)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        // Add Instagram-style Action Button inside Notification Shade
        if (type == "follow" && !isMutualFollowBack) {
            val followBackIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("deep_link_type", "follow_back_action")
                putExtra("deep_link_actor_id", actorId)
            }
            val followBackPi = PendingIntent.getActivity(
                context,
                reqCode + 50000,
                followBackIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(R.drawable.ic_nav_profile, "Follow back", followBackPi)
        } else if (!threadId.isNullOrBlank()) {
            builder.addAction(R.drawable.ic_reply, "Reply", pendingIntent)
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(reqCode, builder.build())
        }
    }

    private suspend fun loadCircularSenderBitmap(avatarUrl: String, displayName: String): Bitmap {
        val sizePx = 144
        val rawBitmap = if (avatarUrl.startsWith("http://") || avatarUrl.startsWith("https://")) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val conn = (URL(avatarUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 5000
                        readTimeout = 5000
                    }
                    conn.inputStream.use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
            }
        } else null

        val output = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        if (rawBitmap != null) {
            val rect = Rect(0, 0, sizePx, sizePx)
            canvas.drawCircle(sizePx / 2f, sizePx / 2f, sizePx / 2f, paint)
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            canvas.drawBitmap(rawBitmap, null, rect, paint)
            rawBitmap.recycle()
        } else {
            // Crisp circular initial avatar fallback
            paint.color = Color.parseColor("#1D9BF0")
            canvas.drawCircle(sizePx / 2f, sizePx / 2f, sizePx / 2f, paint)

            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 58f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val initial = displayName.trim().take(1).uppercase().ifBlank { "T" }
            val yPos = (canvas.height / 2f) - ((textPaint.descent() + textPaint.ascent()) / 2f)
            canvas.drawText(initial, canvas.width / 2f, yPos, textPaint)
        }
        return output
    }

    private data class Quad(val channel: String, val icon: Int, val title: String, val body: String)
}
