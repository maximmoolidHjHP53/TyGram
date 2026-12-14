package com.tygram.app

object NativeBridge {
    init {
        System.loadLibrary("rust_engine")
        System.loadLibrary("tygram_media")
    }

    external fun getRustEngineStatus(): String
    external fun getCppEngineVersion(): String
}
