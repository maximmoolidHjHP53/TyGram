package com.tygram.app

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
    external fun fastMatchQuery(haystack: String, needle: String): Boolean

    external fun getCppEngineVersion(): String
    external fun computeOptimalDimensions(srcWidth: Int, srcHeight: Int, maxEdge: Int): IntArray
    external fun analyzeBufferLuminance(argbPixels: IntArray): Int

    fun safeRankScore(likes: Int, replies: Int, reposts: Int, ageMinutes: Long, isVerified: Boolean): Long {
        return if (libsLoaded) {
            runCatching { rankThreadScore(likes, replies, reposts, ageMinutes, isVerified) }.getOrDefault(likes.toLong())
        } else {
            (likes + replies * 3L + reposts * 2L)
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
}
