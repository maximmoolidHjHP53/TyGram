use jni::JNIEnv;
use jni::objects::{JClass, JIntArray, JLongArray, JString};
use jni::sys::{jint, jlong, jlongArray, jstring};
use std::ffi::CString;
use std::os::raw::c_char;

/// Core ranking algorithm shared across Android (JNI) and iOS (C-FFI)
#[inline(always)]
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
    env.new_string("Rust Core v3.0 (Batch Ranker + FFI)")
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

/// Single-pass JNI batch ranker: ranks N threads in one native call with zero per-item JNI overhead
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_tygram_app_NativeBridge_rankBatchThreads<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    likes: JIntArray<'local>,
    replies: JIntArray<'local>,
    reposts: JIntArray<'local>,
    age_minutes: JLongArray<'local>,
    verified_flags: JIntArray<'local>,
) -> jlongArray {
    let len = env.get_array_length(&likes).unwrap_or(0) as usize;
    let mut l_buf = vec![0i32; len];
    let mut r_buf = vec![0i32; len];
    let mut rp_buf = vec![0i32; len];
    let mut age_buf = vec![0i64; len];
    let mut ver_buf = vec![0i32; len];

    let _ = env.get_int_array_region(&likes, 0, &mut l_buf);
    let _ = env.get_int_array_region(&replies, 0, &mut r_buf);
    let _ = env.get_int_array_region(&reposts, 0, &mut rp_buf);
    let _ = env.get_long_array_region(&age_minutes, 0, &mut age_buf);
    let _ = env.get_int_array_region(&verified_flags, 0, &mut ver_buf);

    let mut scores = Vec::with_capacity(len);
    for i in 0..len {
        scores.push(compute_rank_score(
            l_buf[i],
            r_buf[i],
            rp_buf[i],
            age_buf[i],
            ver_buf[i] != 0,
        ));
    }

    let out = env.new_long_array(len as i32).expect("Failed to allocate jlongArray");
    let _ = env.set_long_array_region(&out, 0, &scores);
    out.into_raw()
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

/// Fast FNV-1a 64-bit hash for instant cache key indexing
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_tygram_app_NativeBridge_fastCacheHash<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    input: JString<'local>,
) -> jlong {
    let s: String = env.get_string(&input).map(|v| v.into()).unwrap_or_default();
    let mut hash: u64 = 0xcbf29ce484222325;
    for byte in s.as_bytes() {
        hash ^= *byte as u64;
        hash = hash.wrapping_mul(0x100000001b3);
    }
    hash as jlong
}

/// C-ABI Exports for Swift (iOS) interoperability
#[unsafe(no_mangle)]
pub extern "C" fn tygram_rust_rank_score(likes: i32, replies: i32, reposts: i32, age_minutes: i64, is_verified: bool) -> i64 {
    compute_rank_score(likes, replies, reposts, age_minutes, is_verified)
}

#[unsafe(no_mangle)]
pub extern "C" fn tygram_rust_version_c() -> *mut c_char {
    CString::new("Rust Core v3.0 C-FFI Active").unwrap().into_raw()
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn tygram_rust_free_str(ptr: *mut c_char) {
    if !ptr.is_null() {
        unsafe { let _ = CString::from_raw(ptr); }
    }
}
