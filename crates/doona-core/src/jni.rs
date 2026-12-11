//! The JNI surface of `dev.doona.android.vpn.NativeCore`: the instance methods of a Kotlin
//! `object`, so the second argument is that object, which is ignored. Each export only converts
//! arguments and delegates to [`engine`].
//!
//! `native_method!` wraps every body in `catch_unwind`; [`ThrowInternal`] turns an escaped panic
//! or JNI failure into `IllegalStateException("internal")`, a fixed message that never carries
//! the payload. The macro's ABI check in jni-macros 0.22.4 expands to `AtomicBool::fetch_update`,
//! deprecated since Rust 1.99, hence `allow(deprecated)` on each declaration
//! (<https://github.com/jni-rs/jni-rs/issues/846>). The exports are bound by name, so a parameter
//! or result typed `JObject` here is the Kotlin type the declaration names (`SocketProtector`,
//! `ConnectionOwners`, `NativeResponse`, `Map`; `streamNext`'s `StreamItem`).

use crate::engine::{self, JavaOwners, JavaProtector, Options, Reply, StreamItem};
use honk_config::routing::{RoutingCondition, RoutingOutbound, RoutingRule};
use honk_core::routing::{GeositeKind, GeositeScan, Router, find_geoip_dat, find_geosite_dat};
use jni::errors::{ErrorPolicy, Result};
use jni::objects::{IntoAuto as _, JMap, JObject, JString, JValue};
use jni::sys::{jboolean, jint, jlong};
use jni::{Env, NativeMethod, jni_sig, jni_str, native_method};
use std::os::fd::BorrowedFd;
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering::Relaxed};
use std::sync::{Arc, Once};
use tracing_subscriber::filter::Targets;
use tracing_subscriber::prelude::*;

fn throw_internal(env: &mut Env<'_>) {
    if env.exception_check() {
        return;
    }
    // Err(JavaException) is the thrown exception itself; nothing else may follow it.
    let _ = env.throw_new(
        jni_str!("java/lang/IllegalStateException"),
        jni_str!("internal"),
    );
}

/// Drops a panic payload; its destructor may panic too, and that second payload is leaked.
fn discard_panic_payload(payload: Box<dyn std::any::Any + Send>) {
    let second = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| drop(payload)));
    if let Err(payload) = second {
        let _leaked = std::mem::ManuallyDrop::new(payload);
    }
}

/// Throws `IllegalStateException("internal")` unless an exception is already pending.
pub struct ThrowInternal;

impl<T: Default, E: std::error::Error> ErrorPolicy<T, E> for ThrowInternal {
    type Captures<'unowned_env_local: 'native_method, 'native_method> = ();

    fn on_error<'unowned_env_local: 'native_method, 'native_method>(
        env: &mut Env<'unowned_env_local>,
        _captures: &mut Self::Captures<'unowned_env_local, 'native_method>,
        _err: E,
    ) -> Result<T> {
        log::error!("jni call failed");
        throw_internal(env);
        Ok(T::default())
    }

    fn on_panic<'unowned_env_local: 'native_method, 'native_method>(
        env: &mut Env<'unowned_env_local>,
        _captures: &mut Self::Captures<'unowned_env_local, 'native_method>,
        payload: Box<dyn std::any::Any + Send + 'static>,
    ) -> Result<T> {
        discard_panic_payload(payload);
        throw_internal(env);
        Ok(T::default())
    }
}

/// Replaces the default hook, which prints the payload, with one that does nothing: the payload
/// may quote an address or a URL, and a hook that logged would wait forever on a logger that
/// panicked while it held its lock. Once, before `open` installs the crash hook over it
/// (`panics.rs`), which a second call would drop.
fn install_panic_hook() {
    static ONCE: Once = Once::new();
    ONCE.call_once(|| std::panic::set_hook(Box::new(|_| {})));
}

/// A new string, or Java `null` for none.
fn null_or<'local>(env: &mut Env<'local>, text: Option<String>) -> Result<JString<'local>> {
    match text {
        Some(text) => env.new_string(text),
        None => Ok(JString::null()),
    }
}

#[allow(deprecated)]
const _: NativeMethod = native_method! {
    java_type = "dev.doona.android.vpn.NativeCore",
    fn valid_geo_asset(path: JString) -> jboolean,
    export = "Java_dev_doona_android_vpn_NativeCore_validGeoAsset",
    error_policy = ThrowInternal,
};

fn valid_geo_asset(env: &mut Env, _this: JObject, path: JString) -> Result<jboolean> {
    let path = PathBuf::from(path.try_to_string(env)?);
    let Some(name) = path.file_name().and_then(|name| name.to_str()) else {
        return Ok(false);
    };
    let (required, find): (&str, fn() -> Option<PathBuf>) = match name {
        "geoip.dat" => ("cn telegram", find_geoip_dat),
        "geosite.dat" => (
            "anthropic apple bahamut bilibili blizzard category-ads-all category-games cn discord \
             disney docker ea epicgames facebook gfw github google google-gemini hbo instagram \
             line microsoft netease netflix nintendo openai playstation primevideo riot spotify \
             steam telegram tiktok twitch twitter ubisoft whatsapp xbox youtube",
            find_geosite_dat,
        ),
        _ => return Ok(false),
    };
    let Some(dir) = path.parent().and_then(|dir| dir.canonicalize().ok()) else {
        return Ok(false);
    };
    if honk_config::paths::set_data_dir(&dir).is_err() || find().as_ref() != Some(&dir.join(name)) {
        return Ok(false);
    }

    let mut codes: Vec<_> = required
        .split_ascii_whitespace()
        .map(str::to_owned)
        .collect();
    if name == "geosite.dat" {
        // The routing loader compiles regexes only in categories named by rules.
        let Ok(scan) = GeositeScan::load(&path) else {
            return Ok(false);
        };
        for category in scan.categories() {
            if category
                .entries
                .iter()
                .any(|entry| entry.kind == GeositeKind::Regex)
            {
                let code = category.code.to_lowercase();
                if !codes.contains(&code) {
                    codes.push(code);
                }
            }
        }
    }
    let rules: Vec<_> = codes
        .into_iter()
        .map(|code| {
            let mut condition = RoutingCondition::default();
            if name == "geoip.dat" {
                condition.geo_ip.push(code);
            } else {
                condition.geosite.push(code);
            }
            RoutingRule {
                name: String::new(),
                condition,
                outbound: RoutingOutbound::Simple("direct".into()),
                priority: 0,
                must: false,
                mark: None,
            }
        })
        .collect();
    // Honk reports malformed DATs and zero-match categories as routing warnings.
    let warned = Arc::new(AtomicBool::new(false));
    let warnings = tracing_subscriber::fmt::layer()
        .with_writer({
            let warned = Arc::clone(&warned);
            move || {
                warned.store(true, Relaxed);
                std::io::sink()
            }
        })
        .with_filter(Targets::new().with_target("honk_core::routing::geo", tracing::Level::WARN));
    let router =
        tracing::subscriber::with_default(tracing_subscriber::registry().with(warnings), || {
            Router::new(&rules, "direct")
        });
    Ok(router.is_ok() && !warned.load(Relaxed))
}

#[allow(deprecated)]
const _: NativeMethod = native_method! {
    java_type = "dev.doona.android.vpn.NativeCore",
    fn open(data_dir: JString, crash_dir: JString, config_path: JString, worker_threads: jint) -> JString,
    export = "Java_dev_doona_android_vpn_NativeCore_open",
    error_policy = ThrowInternal,
};

fn open<'local>(
    env: &mut Env<'local>,
    _this: JObject<'local>,
    data_dir: JString<'local>,
    crash_dir: JString<'local>,
    config_path: JString<'local>,
    worker_threads: jint,
) -> Result<JString<'local>> {
    let options = Options {
        data_dir: PathBuf::from(data_dir.try_to_string(env)?),
        crash_dir: PathBuf::from(crash_dir.try_to_string(env)?),
        config: PathBuf::from(config_path.try_to_string(env)?),
        worker_threads: usize::try_from(worker_threads).unwrap_or(0),
        hooks: engine::attach_hooks(env.get_java_vm()?),
    };
    // Before honk's threads exist, so the crash hook sees every panic.
    install_panic_hook();
    let failed = engine::open(options);
    null_or(env, failed)
}

#[allow(deprecated)]
const _: NativeMethod = native_method! {
    java_type = "dev.doona.android.vpn.NativeCore",
    fn state() -> JString,
    export = "Java_dev_doona_android_vpn_NativeCore_state",
    error_policy = ThrowInternal,
};

fn state<'local>(env: &mut Env<'local>, _this: JObject<'local>) -> Result<JString<'local>> {
    env.new_string(engine::state())
}

#[allow(deprecated)]
const _: NativeMethod = native_method! {
    java_type = "dev.doona.android.vpn.NativeCore",
    fn start_tunnel(tun_fd: jint, mtu: jint, dns: JString, ipv6_off: jboolean, protector: JObject, owners: JObject) -> JString,
    export = "Java_dev_doona_android_vpn_NativeCore_startTunnel",
    error_policy = ThrowInternal,
};

#[allow(clippy::too_many_arguments)] // NativeCore.startTunnel's own parameters.
fn start_tunnel<'local>(
    env: &mut Env<'local>,
    _this: JObject<'local>,
    tun_fd: jint,
    mtu: jint,
    dns: JString<'local>,
    ipv6_off: jboolean,
    protector: JObject<'local>,
    owners: JObject<'local>,
) -> Result<JString<'local>> {
    let dns = dns.try_to_string(env)?;
    let protector = Arc::new(JavaProtector::new(env, &protector)?);
    let owners = JavaOwners::new(env, &owners)?.resolver();
    let failed = if tun_fd < 0 {
        Some(engine::internal("no tun descriptor"))
    } else {
        // SAFETY: the caller keeps `tun_fd` open for this call; honk gets its own duplicate.
        let tun = unsafe { BorrowedFd::borrow_raw(tun_fd) };
        engine::start_tunnel(tun, mtu, &dns, ipv6_off, protector, owners)
    };
    null_or(env, failed)
}

#[allow(deprecated)]
const _: NativeMethod = native_method! {
    java_type = "dev.doona.android.vpn.NativeCore",
    fn stop_tunnel() -> JString,
    export = "Java_dev_doona_android_vpn_NativeCore_stopTunnel",
    error_policy = ThrowInternal,
};

fn stop_tunnel<'local>(env: &mut Env<'local>, _this: JObject<'local>) -> Result<JString<'local>> {
    match engine::stop_tunnel() {
        Ok(state) => env.new_string(state),
        Err(_) => {
            throw_internal(env);
            Ok(JString::null())
        }
    }
}

#[allow(deprecated)]
const _: NativeMethod = native_method! {
    java_type = "dev.doona.android.vpn.NativeCore",
    fn tunnel_exit() -> JString,
    export = "Java_dev_doona_android_vpn_NativeCore_tunnelExit",
    error_policy = ThrowInternal,
};

fn tunnel_exit<'local>(env: &mut Env<'local>, _this: JObject<'local>) -> Result<JString<'local>> {
    null_or(env, engine::tunnel_exit())
}

#[allow(deprecated)]
const _: NativeMethod = native_method! {
    java_type = "dev.doona.android.vpn.NativeCore",
    fn sample_traffic(usage: jboolean) -> void,
    export = "Java_dev_doona_android_vpn_NativeCore_sampleTraffic",
    error_policy = ThrowInternal,
};

fn sample_traffic(env: &mut Env, _this: JObject, usage: jboolean) -> Result<()> {
    if engine::sample_traffic(usage).is_err() {
        throw_internal(env);
    }
    Ok(())
}

#[allow(deprecated)]
const _: NativeMethod = native_method! {
    java_type = "dev.doona.android.vpn.NativeCore",
    fn await_tunnel_failure(last_epoch: jlong) -> JString,
    export = "Java_dev_doona_android_vpn_NativeCore_awaitTunnelFailure",
    error_policy = ThrowInternal,
};

fn await_tunnel_failure<'local>(
    env: &mut Env<'local>,
    _this: JObject<'local>,
    last_epoch: jlong,
) -> Result<JString<'local>> {
    // The app passes back an epoch honk reported, never a negative one.
    match engine::await_tunnel_failure(last_epoch as u64) {
        Ok(event) => env.new_string(event),
        Err(_) => {
            throw_internal(env);
            Ok(JString::null())
        }
    }
}

#[allow(deprecated)]
const _: NativeMethod = native_method! {
    java_type = "dev.doona.android.vpn.NativeCore",
    fn network_changed(dns: JString) -> void,
    export = "Java_dev_doona_android_vpn_NativeCore_networkChanged",
    error_policy = ThrowInternal,
};

fn network_changed<'local>(
    env: &mut Env<'local>,
    _this: JObject<'local>,
    dns: JString<'local>,
) -> Result<()> {
    if engine::network_changed(&dns.try_to_string(env)?).is_err() {
        throw_internal(env);
    }
    Ok(())
}

#[allow(deprecated)]
const _: NativeMethod = native_method! {
    java_type = "dev.doona.android.vpn.NativeCore",
    fn dae_http_origins(text: JString) -> JString,
    export = "Java_dev_doona_android_vpn_NativeCore_daeHttpOriginsJson",
    error_policy = ThrowInternal,
};

fn dae_http_origins<'local>(
    env: &mut Env<'local>,
    _this: JObject<'local>,
    text: JString<'local>,
) -> Result<JString<'local>> {
    let origins = http_origins(&text.try_to_string(env)?);
    env.new_string(serde_json::json!(origins).to_string())
}

// This parses the picked file only; honk's store resolves includes during validation.
fn http_origins(text: &str) -> Vec<String> {
    use honk_config::parser::parse_dae_config_with_detailed_diagnostics;

    parse_dae_config_with_detailed_diagnostics(text, &mut Vec::new())
        .into_iter()
        .flat_map(|config| config.subscriptions)
        .filter_map(|subscription| url::Url::parse(&subscription.url).ok())
        .filter(|url| url.scheme() == "http")
        .map(|url| url.origin().ascii_serialization())
        .collect()
}

#[allow(deprecated)]
const _: NativeMethod = native_method! {
    java_type = "dev.doona.android.vpn.NativeCore",
    fn api(method: JString, path: JString, body: JString, headers: JMap) -> JObject,
    export = "Java_dev_doona_android_vpn_NativeCore_api",
    error_policy = ThrowInternal,
};

fn api<'local>(
    env: &mut Env<'local>,
    _this: JObject<'local>,
    method: JString<'local>,
    path: JString<'local>,
    body: JString<'local>,
    headers: JMap<'local>,
) -> Result<JObject<'local>> {
    let method = method.try_to_string(env)?;
    let path = path.try_to_string(env)?;
    let body = if body.is_null() {
        None
    } else {
        Some(body.try_to_string(env)?)
    };
    let headers = pairs(env, &headers)?;
    let Ok(reply) = engine::api(&method, &path, body, &headers) else {
        throw_internal(env);
        return Ok(JObject::null());
    };
    response(env, reply)
}

/// A `NativeResponse` of `reply`.
fn response<'local>(env: &mut Env<'local>, reply: Reply) -> Result<JObject<'local>> {
    let text = env.new_string(reply.body)?;
    env.new_object(
        jni_str!("dev/doona/android/honk/NativeResponse"),
        jni_sig!("(ILjava/lang/String;J)V"),
        &[
            JValue::Int(jint::from(reply.status)),
            JValue::Object(&text),
            JValue::Long(i64::from(reply.retry_after_secs)),
        ],
    )
}

#[allow(deprecated)]
const _: NativeMethod = native_method! {
    java_type = "dev.doona.android.vpn.NativeCore",
    fn stream_open(path: JString, last_event_id: JString) -> jlong,
    export = "Java_dev_doona_android_vpn_NativeCore_streamOpen",
    error_policy = ThrowInternal,
};

fn stream_open<'local>(
    env: &mut Env<'local>,
    _this: JObject<'local>,
    path: JString<'local>,
    last_event_id: JString<'local>,
) -> Result<jlong> {
    let path = path.try_to_string(env)?;
    let last = if last_event_id.is_null() {
        None
    } else {
        Some(last_event_id.try_to_string(env)?)
    };
    match engine::stream_open(&path, last.as_deref()) {
        // Handles count up from 1, far below `jlong::MAX`.
        Ok(handle) => Ok(handle as jlong),
        Err(_) => {
            throw_internal(env);
            Ok(0)
        }
    }
}

#[allow(deprecated)]
const _: NativeMethod = native_method! {
    java_type = "dev.doona.android.vpn.NativeCore",
    fn stream_next(handle: jlong) -> JObject,
    export = "Java_dev_doona_android_vpn_NativeCore_streamNext",
    error_policy = ThrowInternal,
};

/// A `NativeEvent`, the `NativeResponse` honk refused the stream with, or null for the end.
fn stream_next<'local>(
    env: &mut Env<'local>,
    _this: JObject<'local>,
    handle: jlong,
) -> Result<JObject<'local>> {
    match engine::stream_next(handle as u64) {
        StreamItem::Event(event) => {
            let id = null_or(env, event.id)?;
            let name = env.new_string(event.event)?;
            let data = env.new_string(event.data)?;
            env.new_object(
                jni_str!("dev/doona/android/honk/NativeEvent"),
                jni_sig!("(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V"),
                &[
                    JValue::Object(&id),
                    JValue::Object(&name),
                    JValue::Object(&data),
                ],
            )
        }
        StreamItem::Refused(reply) => response(env, reply),
        StreamItem::End => Ok(JObject::null()),
    }
}

#[allow(deprecated)]
const _: NativeMethod = native_method! {
    java_type = "dev.doona.android.vpn.NativeCore",
    fn stream_close(handle: jlong) -> void,
    export = "Java_dev_doona_android_vpn_NativeCore_streamClose",
    error_policy = ThrowInternal,
};

fn stream_close(_env: &mut Env, _this: JObject, handle: jlong) -> Result<()> {
    engine::stream_close(handle as u64);
    Ok(())
}

/// A `Map<String, String>`'s entries; each iteration's references go before the next.
fn pairs(env: &mut Env<'_>, map: &JMap<'_>) -> Result<Vec<(String, String)>> {
    let mut pairs = Vec::new();
    if map.is_null() {
        return Ok(pairs);
    }
    let mut entries = map.iter(env)?;
    while let Some(entry) = entries.next(env)? {
        let entry = entry.auto();
        let (key, value) = (entry.key(env)?, entry.value(env)?);
        let key = env.cast_local::<JString>(key)?.auto();
        let value = env.cast_local::<JString>(value)?.auto();
        pairs.push((key.try_to_string(env)?, value.try_to_string(env)?));
    }
    Ok(pairs)
}

#[cfg(test)]
mod import_tests {
    use super::http_origins;

    #[test]
    fn an_unquoted_probe_with_a_brace_does_not_hide_a_public_subscription() {
        let text = "global { tcp_check_url: http://probe.example/{path }\n\
                    subscription { feed: 'http://feed.example/sub' }";
        assert_eq!(http_origins(text), ["http://feed.example"]);
    }

    #[test]
    fn a_malformed_subscription_url_has_no_http_origin() {
        let text =
            "subscription {\n  broken: 'http://[invalid/sub'\n  feed: 'http://feed.example/sub'\n}";
        assert_eq!(http_origins(text), ["http://feed.example"]);
    }
}
