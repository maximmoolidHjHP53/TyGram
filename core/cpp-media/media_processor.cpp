#include <jni.h>
#include <string>

extern "C" JNIEXPORT jstring JNICALL
Java_com_tygram_app_NativeBridge_getCppEngineVersion(JNIEnv* env, jobject) {
    return env->NewStringUTF("TyGram C++ Media Engine v1.0 Ready");
}
