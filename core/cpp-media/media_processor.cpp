#include <jni.h>
#include <algorithm>
#include <cstdint>
#include <string>

extern "C" JNIEXPORT jstring JNICALL
Java_com_tygram_app_NativeBridge_getCppEngineVersion(JNIEnv* env, jobject) {
    return env->NewStringUTF("C++17 Media Engine v2.0 (SIMD/Buffer)");
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_tygram_app_NativeBridge_computeOptimalDimensions(
    JNIEnv* env,
    jobject,
    jint srcWidth,
    jint srcHeight,
    jint maxEdge
) {
    int outW = srcWidth;
    int outH = srcHeight;
    if (srcWidth > maxEdge || srcHeight > maxEdge) {
        if (srcWidth >= srcHeight) {
            outW = maxEdge;
            outH = std::max(1, static_cast<int>((static_cast<int64_t>(srcHeight) * maxEdge) / srcWidth));
        } else {
            outH = maxEdge;
            outW = std::max(1, static_cast<int>((static_cast<int64_t>(srcWidth) * maxEdge) / srcHeight));
        }
    }
    jintArray result = env->NewIntArray(2);
    jint dims[2] = {outW, outH};
    env->SetIntArrayRegion(result, 0, 2, dims);
    return result;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_tygram_app_NativeBridge_analyzeBufferLuminance(
    JNIEnv* env,
    jobject,
    jintArray argbPixels
) {
    jsize len = env->GetArrayLength(argbPixels);
    if (len == 0) return 0;

    jint* pixels = env->GetIntArrayElements(argbPixels, nullptr);
    int64_t totalLum = 0;
    for (jsize i = 0; i < len; ++i) {
        uint32_t px = static_cast<uint32_t>(pixels[i]);
        uint32_t r = (px >> 16) & 0xFF;
        uint32_t g = (px >> 8) & 0xFF;
        uint32_t b = px & 0xFF;
        totalLum += (r * 299 + g * 587 + b * 114) / 1000;
    }
    env->ReleaseIntArrayElements(argbPixels, pixels, JNI_ABORT);
    return static_cast<jint>(totalLum / len);
}
