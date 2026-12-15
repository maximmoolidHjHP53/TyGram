#include <jni.h>
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <string>

extern "C" JNIEXPORT jstring JNICALL
Java_com_tygram_app_NativeBridge_getCppEngineVersion(JNIEnv* env, jobject) {
    return env->NewStringUTF("C++17 Media Engine v3.0 (Fast Circle/Buffer)");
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

/// Native C++17 anti-aliased circle cropper for ARGB_8888 notification & profile avatars (<0.1ms)
extern "C" JNIEXPORT void JNICALL
Java_com_tygram_app_NativeBridge_applyCircularMaskInPlace(
    JNIEnv* env,
    jobject,
    jintArray argbPixels,
    jint width,
    jint height
) {
    jsize len = env->GetArrayLength(argbPixels);
    if (len < width * height || width <= 0 || height <= 0) return;

    jint* pixels = env->GetIntArrayElements(argbPixels, nullptr);
    const float cx = (width - 1) * 0.5f;
    const float cy = (height - 1) * 0.5f;
    const float radius = std::min(cx, cy);
    const float radiusSq = radius * radius;
    const float innerSq = (radius - 1.2f) * (radius - 1.2f);

    for (int y = 0; y < height; ++y) {
        const float dy = y - cy;
        const float dySq = dy * dy;
        jint* row = pixels + (y * width);
        for (int x = 0; x < width; ++x) {
            const float dx = x - cx;
            const float distSq = dx * dx + dySq;
            if (distSq >= radiusSq) {
                row[x] = 0x00000000;
            } else if (distSq > innerSq) {
                float alphaRatio = (radius - std::sqrt(distSq)) / 1.2f;
                uint32_t orig = static_cast<uint32_t>(row[x]);
                uint32_t origA = (orig >> 24) & 0xFF;
                uint32_t newA = static_cast<uint32_t>(origA * std::clamp(alphaRatio, 0.0f, 1.0f));
                row[x] = static_cast<jint>((newA << 24) | (orig & 0x00FFFFFF));
            }
        }
    }
    env->ReleaseIntArrayElements(argbPixels, pixels, 0);
}
