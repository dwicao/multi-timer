//! JNI bridge: Kotlin `com.dwicao.multitimer.NativeBridge` <-> `multitimer-core`.
//!
//! Contract: every function takes/returns JSON strings (or primitive
//! longs/booleans), so the boundary stays tiny and auditable. On core
//! errors the return is `{"error":"..."}`; arrays/states are serialized
//! core structs. The global engine is process-wide; Kotlin persists
//! `nativeExportState` output and rehydrates via `nativeImportState`.

use jni::objects::{JClass, JString};
use jni::sys::jstring;
use jni::JNIEnv;
use multitimer_core::{Engine, TimerSpec};
use std::sync::{Mutex, OnceLock};

static ENGINE: OnceLock<Mutex<Engine>> = OnceLock::new();

fn engine() -> &'static Mutex<Engine> {
    ENGINE.get_or_init(|| Mutex::new(Engine::new()))
}

fn with_engine<R>(f: impl FnOnce(&mut Engine) -> R) -> R {
    let mut guard = engine().lock().unwrap_or_else(|p| p.into_inner());
    f(&mut guard)
}

fn read_jstring(env: &mut JNIEnv, s: &JString) -> String {
    match env.get_string(s) {
        Ok(js) => js.to_string_lossy().into_owned(),
        Err(_) => String::new(),
    }
}

fn string_to_jstring(env: &mut JNIEnv, s: String) -> jstring {
    match env.new_string(s) {
        Ok(js) => js.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

fn error_json(e: impl std::fmt::Display) -> String {
    serde_json::json!({ "error": e.to_string() }).to_string()
}

fn to_json<T: serde::Serialize>(v: &T) -> String {
    serde_json::to_string(v).unwrap_or_else(|e| error_json(e))
}

#[no_mangle]
pub extern "system" fn Java_com_dwicao_multitimer_NativeBridge_nativeCreate(
    mut env: JNIEnv,
    _this: JClass,
    spec_json: JString,
    now_elapsed_ms: jni::sys::jlong,
    now_wall_ms: jni::sys::jlong,
) -> jstring {
    let raw = read_jstring(&mut env, &spec_json);
    let result = serde_json::from_str::<TimerSpec>(&raw)
        .map_err(|e| e.to_string())
        .and_then(|spec| {
            with_engine(|e| e.create(spec, now_elapsed_ms, now_wall_ms))
        });
    string_to_jstring(
        &mut env,
        match result {
            Ok(state) => to_json(&state),
            Err(e) => error_json(e),
        },
    )
}

#[no_mangle]
pub extern "system" fn Java_com_dwicao_multitimer_NativeBridge_nativePause(
    mut env: JNIEnv,
    _this: JClass,
    id: JString,
    now_elapsed_ms: jni::sys::jlong,
) -> jstring {
    let id = read_jstring(&mut env, &id);
    let result = with_engine(|e| e.pause(&id, now_elapsed_ms));
    string_to_jstring(
        &mut env,
        match result {
            Ok(state) => to_json(&state),
            Err(e) => error_json(e),
        },
    )
}

#[no_mangle]
pub extern "system" fn Java_com_dwicao_multitimer_NativeBridge_nativeResume(
    mut env: JNIEnv,
    _this: JClass,
    id: JString,
    now_elapsed_ms: jni::sys::jlong,
    now_wall_ms: jni::sys::jlong,
) -> jstring {
    let id = read_jstring(&mut env, &id);
    let result = with_engine(|e| e.resume(&id, now_elapsed_ms, now_wall_ms));
    string_to_jstring(
        &mut env,
        match result {
            Ok(state) => to_json(&state),
            Err(e) => error_json(e),
        },
    )
}

#[no_mangle]
pub extern "system" fn Java_com_dwicao_multitimer_NativeBridge_nativeReset(
    mut env: JNIEnv,
    _this: JClass,
    id: JString,
    now_elapsed_ms: jni::sys::jlong,
    now_wall_ms: jni::sys::jlong,
) -> jstring {
    let id = read_jstring(&mut env, &id);
    let result = with_engine(|e| e.reset(&id, now_elapsed_ms, now_wall_ms));
    string_to_jstring(
        &mut env,
        match result {
            Ok(state) => to_json(&state),
            Err(e) => error_json(e),
        },
    )
}

#[no_mangle]
pub extern "system" fn Java_com_dwicao_multitimer_NativeBridge_nativeAddTime(
    mut env: JNIEnv,
    _this: JClass,
    id: JString,
    delta_ms: jni::sys::jlong,
    now_elapsed_ms: jni::sys::jlong,
    now_wall_ms: jni::sys::jlong,
) -> jstring {
    let id = read_jstring(&mut env, &id);
    let result = with_engine(|e| e.add_time(&id, delta_ms, now_elapsed_ms, now_wall_ms));
    string_to_jstring(
        &mut env,
        match result {
            Ok(state) => to_json(&state),
            Err(e) => error_json(e),
        },
    )
}

#[no_mangle]
pub extern "system" fn Java_com_dwicao_multitimer_NativeBridge_nativeDismiss(
    mut env: JNIEnv,
    _this: JClass,
    id: JString,
) -> jstring {
    let id = read_jstring(&mut env, &id);
    let dismissed = with_engine(|e| e.dismiss(&id));
    string_to_jstring(
        &mut env,
        serde_json::json!({ "dismissed": dismissed }).to_string(),
    )
}

#[no_mangle]
pub extern "system" fn Java_com_dwicao_multitimer_NativeBridge_nativeTick(
    mut env: JNIEnv,
    _this: JClass,
    now_elapsed_ms: jni::sys::jlong,
    now_wall_ms: jni::sys::jlong,
) -> jstring {
    let events = with_engine(|e| e.tick(now_elapsed_ms, now_wall_ms));
    string_to_jstring(&mut env, to_json(&events))
}

#[no_mangle]
pub extern "system" fn Java_com_dwicao_multitimer_NativeBridge_nativeAll(
    mut env: JNIEnv,
    _this: JClass,
    now_elapsed_ms: jni::sys::jlong,
) -> jstring {
    let states = with_engine(|e| e.all(now_elapsed_ms));
    string_to_jstring(&mut env, to_json(&states))
}

#[no_mangle]
pub extern "system" fn Java_com_dwicao_multitimer_NativeBridge_nativeSnapshot(
    mut env: JNIEnv,
    _this: JClass,
    id: JString,
    now_elapsed_ms: jni::sys::jlong,
) -> jstring {
    let id = read_jstring(&mut env, &id);
    let result = with_engine(|e| e.snapshot(&id, now_elapsed_ms));
    string_to_jstring(
        &mut env,
        match result {
            Some(state) => to_json(&state),
            None => error_json(format!("unknown timer id: {id}")),
        },
    )
}

#[no_mangle]
pub extern "system" fn Java_com_dwicao_multitimer_NativeBridge_nativeExportState(
    mut env: JNIEnv,
    _this: JClass,
) -> jstring {
    let exported = with_engine(|e| e.export_state());
    string_to_jstring(&mut env, exported)
}

#[no_mangle]
pub extern "system" fn Java_com_dwicao_multitimer_NativeBridge_nativeImportState(
    mut env: JNIEnv,
    _this: JClass,
    json: JString,
    now_elapsed_ms: jni::sys::jlong,
    now_wall_ms: jni::sys::jlong,
) -> jstring {
    let raw = read_jstring(&mut env, &json);
    let result = with_engine(|e| e.import_state(&raw, now_elapsed_ms, now_wall_ms));
    string_to_jstring(
        &mut env,
        match result {
            Ok(()) => "{\"ok\":true}".to_string(),
            Err(e) => error_json(e),
        },
    )
}
