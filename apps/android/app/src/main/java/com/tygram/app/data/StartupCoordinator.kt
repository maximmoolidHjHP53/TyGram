package com.tygram.app.data

import android.content.Context
import android.os.SystemClock
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import java.io.File

/**
 * Meta/Instagram-style Startup & Cache Timing Telemetry:
 * - Tracks Time-to-Initial-Display (TTID) in milliseconds from process boot
 * - Tracks Disk Cache TTL age & Stale-While-Revalidate (SWR) freshness
 */
object StartupCoordinator {
    val processStartMs: Long = SystemClock.elapsedRealtime()
    var coldStartHydrationMs by mutableLongStateOf(0L)
    var cacheAgeSeconds by mutableLongStateOf(-1L)
    var isRevalidating by mutableStateOf(false)
    var isSocketLive by mutableStateOf(false)

    // 5-minute TTL window before cached feed triggers silent background revalidation
    const val CACHE_TTL_MS = 5 * 60 * 1000L

    fun recordHydrationComplete(context: Context) {
        if (coldStartHydrationMs == 0L) {
            coldStartHydrationMs = (SystemClock.elapsedRealtime() - processStartMs).coerceAtLeast(1L)
        }
        updateCacheAge(context)
    }

    fun updateCacheAge(context: Context) {
        val snapFile = File(context.filesDir, "tygram_persistent_cache/feed_snapshot.json")
        cacheAgeSeconds = if (snapFile.exists()) {
            ((System.currentTimeMillis() - snapFile.lastModified()) / 1000L).coerceAtLeast(0L)
        } else {
            0L
        }
    }

    fun isCacheStale(context: Context): Boolean {
        val snapFile = File(context.filesDir, "tygram_persistent_cache/feed_snapshot.json")
        if (!snapFile.exists()) return true
        return (System.currentTimeMillis() - snapFile.lastModified()) > CACHE_TTL_MS
    }

    fun formatTelemetrySummary(): String {
        val ageLabel = when {
            cacheAgeSeconds < 0L -> "Cache priming"
            cacheAgeSeconds < 60L -> "Cache ${cacheAgeSeconds}s old"
            else -> "Cache ${cacheAgeSeconds / 60L}m old"
        }
        val syncState = when {
            isRevalidating -> "Syncing..."
            isSocketLive -> "Realtime Live"
            else -> "SWR Ready"
        }
        return "Boot ${coldStartHydrationMs}ms • $ageLabel • $syncState"
    }
}

/**
 * Single Shared Shimmer Brush (avoids per-card animation controllers for 120fps)
 */
@Composable
fun rememberSharedShimmerBrush(): Brush {
    val transition = rememberInfiniteTransition(label = "tygram_shared_shimmer")
    val translateAnim by transition.animateFloat(
        initialValue = 0f,
        targetValue = 900f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_x"
    )
    return Brush.linearGradient(
        colors = listOf(
            Color(0xFF16181C),
            Color(0xFF242830),
            Color(0xFF16181C)
        ),
        start = Offset(translateAnim - 300f, 0f),
        end = Offset(translateAnim, 200f)
    )
}

@Composable
fun ThreadSkeletonCard(shimmerBrush: Brush) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(shimmerBrush)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .width(140.dp)
                    .height(14.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(shimmerBrush)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(shimmerBrush)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.72f)
                    .height(14.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(shimmerBrush)
            )
        }
    }
}
