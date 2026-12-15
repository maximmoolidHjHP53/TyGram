# Keep Native JNI Bridge methods (Rust + C++17)
-keep class com.tygram.app.NativeBridge { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# Keep Jetpack Credential Manager & Google Identity Services
-keep class androidx.credentials.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }
-dontwarn androidx.credentials.**
-dontwarn com.google.android.libraries.identity.googleid.**

# Keep Coil Image & Animated GIF Decoders
-keep class coil.** { *; }
-dontwarn coil.**

# Keep OkHttp WebSocket classes for Supabase Realtime
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class okhttp3.** { *; }
