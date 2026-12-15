package com.tygram.app

import android.graphics.Bitmap

object NativeBridge {
    private var libsLoaded = false

    init {
        libsLoaded = runCatching {
            System.loadLibrary("rust_engine")
            System.loadLibrary("tygram_media")
            true
        }.getOrDefault(false)
    }

    external fun getRustEngineStatus(): String
    external fun rankThreadScore(likes: Int, replies: Int, reposts: Int, ageMinutes: Long, isVerified: Boolean): Long
    external fun rankBatchThreads(
        likes: IntArray,
        replies: IntArray,
        reposts: IntArray,
        ageMinutes: LongArray,
        verifiedFlags: IntArray
    ): LongArray
    external fun fastMatchQuery(haystack: String, needle: String): Boolean
    external fun fastCacheHash(input: String): Long

    external fun getCppEngineVersion(): String
    external fun computeOptimalDimensions(srcWidth: Int, srcHeight: Int, maxEdge: Int): IntArray
    external fun analyzeBufferLuminance(argbPixels: IntArray): Int
    external fun applyCircularMaskInPlace(argbPixels: IntArray, width: Int, height: Int)

    fun safeRankScore(likes: Int, replies: Int, reposts: Int, ageMinutes: Long, isVerified: Boolean): Long {
        return if (libsLoaded) {
            runCatching { rankThreadScore(likes, replies, reposts, ageMinutes, isVerified) }.getOrDefault(likes.toLong())
        } else {
            (likes + replies * 3L + reposts * 2L)
        }
    }

    fun safeRankBatch(
        likes: IntArray,
        replies: IntArray,
        reposts: IntArray,
        ageMinutes: LongArray,
        verifiedFlags: IntArray
    ): LongArray {
        if (libsLoaded && likes.isNotEmpty()) {
            val res = runCatching {
                rankBatchThreads(likes, replies, reposts, ageMinutes, verifiedFlags)
            }.getOrNull()
            if (res != null && res.size == likes.size) return res
        }
        return LongArray(likes.size) { i ->
            likes[i] + replies[i] * 3L + reposts[i] * 2L
        }
    }

    fun safeComputeDimensions(width: Int, height: Int, maxEdge: Int = 1080): Pair<Int, Int> {
        return if (libsLoaded) {
            val arr = runCatching { computeOptimalDimensions(width, height, maxEdge) }.getOrNull()
            if (arr != null && arr.size == 2) Pair(arr[0], arr[1]) else Pair(width, height)
        } else {
            Pair(width, height)
        }
    }

    fun cropCircularBitmapNative(src: Bitmap, sizePx: Int = 144): Bitmap {
        val scaled = Bitmap.createScaledBitmap(src, sizePx, sizePx, true)
        val out = scaled.copy(Bitmap.Config.ARGB_8888, true)
        if (scaled != out) scaled.recycle()

        if (libsLoaded) {
            val pixels = IntArray(sizePx * sizePx)
            out.getPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
            runCatching { applyCircularMaskInPlace(pixels, sizePx, sizePx) }
            out.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
        }
        return out
    }
}
