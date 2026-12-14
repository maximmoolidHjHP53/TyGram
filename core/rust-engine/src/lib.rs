use jni::JNIEnv;
use jni::objects::JClass;
use jni::sys::jstring;

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_tygram_app_NativeBridge_getRustEngineStatus<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
) -> jstring {
    let output = env
        .new_string("TyGram Rust Core v1.0 Active")
        .expect("Couldn't create Java string!");
    output.into_raw()
}
