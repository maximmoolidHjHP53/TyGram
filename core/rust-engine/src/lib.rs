use jni::JNIEnv;
use jni::objects::{JClass, JString};
use jni::sys::{jint, jlong, jstring};
use std::ffi::{CStr, CString};
use std::os::raw::c_char;

/// Core ranking algorithm shared across Android (JNI) and iOS (C-FFI)
fn compute_rank_score(likes: i32, replies: i32, reposts: i32, age_minutes: i64, is_verified: bool) -> i64 {
    let engagement = (likes as f64) * 1.0 + (replies as f64) * 3.2 + (reposts as f64) * 2.4;
    let verified_boost = if is_verified { 1.15 } else { 1.0 };
    let age_hours = (age_minutes.max(1) as f64) / 60.0;
    let decay = (age_hours + 2.0).powf(1.45);
    ((engagement * verified_boost / decay) * 1000.0) as i64
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_tygram_app_NativeBridge_getRustEngineStatus<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
) -> jstring {
    env.new_string("Rust Core v2.0 (Ranker + FFI)")
        .expect("Failed to create Java string")
        .into_raw()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_tygram_app_NativeBridge_rankThreadScore<'local>(
    _env: JNIEnv<'local>,
    _class: JClass<'local>,
    likes: jint,
    replies: jint,
    reposts: jint,
    age_minutes: jlong,
    is_verified: u8,
) -> jlong {
    compute_rank_score(likes, replies, reposts, age_minutes, is_verified != 0)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_tygram_app_NativeBridge_fastMatchQuery<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    haystack: JString<'local>,
    needle: JString<'local>,
) -> u8 {
    let h: String = env.get_string(&haystack).map(|s| s.into()).unwrap_or_default();
    let n: String = env.get_string(&needle).map(|s| s.into()).unwrap_or_default();
    if n.is_empty() || h.to_lowercase().contains(&n.to_lowercase()) { 1 } else { 0 }
}

/// C-ABI Exports for Swift (iOS) interoperability
#[unsafe(no_mangle)]
pub extern "C" fn tygram_rust_rank_score(likes: i32, replies: i32, reposts: i32, age_minutes: i64, is_verified: bool) -> i64 {
    compute_rank_score(likes, replies, reposts, age_minutes, is_verified)
}

#[unsafe(no_mangle)]
pub extern "C" fn tygram_rust_version_c() -> *mut c_char {
    CString::new("Rust Core v2.0 C-FFI Active").unwrap().into_raw()
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn tygram_rust_free_str(ptr: *mut c_char) {
    if !ptr.is_null() {
        unsafe { let _ = CString::from_raw(ptr); }
    }
}
