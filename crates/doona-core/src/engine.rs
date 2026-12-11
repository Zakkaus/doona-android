//! The process's one honk engine (`EmbeddedRuntime`), opened once and kept for the life of the
//! process, and the plain Rust calls `jni.rs` makes on it: open, state, the tunnel, the network
//! and the in-process API, its requests and its SSE streams. Each call blocks the calling thread
//! (a Kotlin IO thread) on honk's runtime. Also the pieces that tie honk's threads to the JVM: the
//! socket protector, which calls `VpnService.protect`, the owner lookup, which calls
//! `getConnectionOwnerUid`, and the thread hooks that attach honk's threads.

use crate::diag::crash;
use crate::sse;
use axum::body::{Body, HttpBody as _};
use axum::http::{Method, Request, StatusCode, header};
use honk_core::control::UidResolver;
use honk_core::embed::{EmbedOptions, EmbedStartError, EmbeddedRuntime, ThreadHooks, TunnelConfig};
use honk_core::native_api::{ApiError, ConnectionTrackingGuard, ErrorCode};
use honk_outbound::util::SocketProtector;
use jni::objects::{Global, JObject, JValue};
use jni::signature::{Primitive, ReturnType};
use jni::{Env, JavaVM, jni_sig, jni_str};
use std::collections::BTreeMap;
use std::io;
use std::net::SocketAddr;
use std::os::fd::{BorrowedFd, RawFd};
use std::path::PathBuf;
use std::pin::Pin;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering::Relaxed, Ordering::SeqCst};
use std::sync::{Arc, Mutex, MutexGuard, OnceLock, PoisonError};
use std::task::{Context, Poll, Waker, ready};
use tower::ServiceExt as _;

/// The most of a response body the API reads.
const MAX_BODY: usize = 4 << 20;

/// What `open` needs. `crash_dir` is the app's crash directory, shared with `CrashFiles.kt`.
pub struct Options {
    pub data_dir: PathBuf,
    pub crash_dir: PathBuf,
    pub config: PathBuf,
    pub worker_threads: usize,
    pub hooks: ThreadHooks,
}

/// An API answer: the status and the body as text.
#[derive(Debug)]
pub struct Reply {
    pub status: u16,
    pub retry_after_secs: u32,
    pub body: String,
}

struct Engine {
    runtime: EmbeddedRuntime,
    router: axum::Router,
    /// Kept for the process's life: honk tracks connections only while it is held.
    _tracking: ConnectionTrackingGuard,
}

/// Published once `open` succeeds, recovery included.
static ENGINE: OnceLock<Engine> = OnceLock::new();
/// Serializes `open`: a second caller waits for the first and then finds the engine.
static OPENING: Mutex<()> = Mutex::new(());

/// Opens the engine, unless it is open: none when it is (in recovery too), else honk's
/// `EmbedStartError` as JSON. The crash files go to `crash_dir` before honk starts a thread.
pub fn open(options: Options) -> Option<String> {
    let _opening = OPENING.lock().unwrap_or_else(PoisonError::into_inner);
    if ENGINE.get().is_some() {
        return None;
    }
    crash::report_to(options.crash_dir);
    crate::panics::install();
    let mut embed = EmbedOptions::new(options.data_dir, options.config);
    // The 65535-byte Android MTU and the UDP registry share this cap with the TCP tasks, and honk charges each TCP flow
    // some 160 KB until a minute after it closes: 48 MiB ran out, and reset every new connection, at about 130 flows.
    embed.tun_memory_budget_bytes = 128 << 20;
    embed.logging.log_file = None;
    embed.worker_threads = options.worker_threads;
    embed.thread_hooks = options.hooks;
    let runtime = match EmbeddedRuntime::open(embed) {
        Ok(runtime) => runtime,
        Err(error) => return Some(error_json(&error)),
    };
    let engine = runtime.engine();
    let (router, tracking) = (engine.api_router(), engine.enable_connection_tracking());
    let _ = ENGINE.set(Engine {
        runtime,
        router,
        _tracking: tracking,
    });
    None
}

/// `standby`, `running`, `failed`, `recovery`, `closed`, or `unopened` before `open` succeeds.
pub fn state() -> &'static str {
    match ENGINE.get() {
        Some(e) => e.runtime.handle().block_on(e.runtime.engine().state()),
        None => "unopened",
    }
}

/// Starts the tunnel on a duplicate of `tun`, which honk then owns: none when it runs, else the
/// error as JSON. honk asks `owners` for the app behind each new connection until the tunnel stops, and
/// with `ipv6_off` answers its AAAA questions with no address.
pub fn start_tunnel(
    tun: BorrowedFd<'_>,
    mtu: i32,
    dns: &str,
    ipv6_off: bool,
    protector: Arc<dyn SocketProtector>,
    owners: UidResolver,
) -> Option<String> {
    let Some(e) = ENGINE.get() else {
        return Some(internal("the engine is not open"));
    };
    let Ok(mtu) = u16::try_from(mtu) else {
        return Some(internal("the MTU is out of range"));
    };
    let tun = match tun.try_clone_to_owned() {
        Ok(tun) => tun,
        Err(e) => {
            return Some(error_json(&EmbedStartError::TunnelIo {
                summary: "cannot duplicate the tun descriptor".to_owned(),
                os_errno: e.raw_os_error(),
            }));
        }
    };
    let config = TunnelConfig {
        tun_fd: tun,
        mtu,
        protector,
        fallback_dns: match crate::fallback_dns::servers(dns) {
            Ok(servers) => servers,
            Err(_) => return Some(internal("invalid fallback DNS")),
        },
        disable_ipv6: ipv6_off,
    };
    let engine = e.runtime.engine();
    let started = e.runtime.handle().block_on(async {
        // Before the start, so the tunnel's first connections are looked up too.
        engine.set_uid_resolver(Some(owners)).await;
        let started = engine.start_tunnel(config).await;
        if started.is_err() {
            engine.set_uid_resolver(None).await;
        }
        started
    });
    started.err().map(|error| error_json(&error))
}

/// Logs a failed stop and returns the state; it is `standby` only if honk reclaimed the capture.
/// The owner lookup goes with the tunnel, failed stop or not.
pub fn stop_tunnel() -> io::Result<&'static str> {
    if let Some(e) = ENGINE.get() {
        let engine = e.runtime.engine();
        let stopped = e.runtime.handle().block_on(async {
            let stopped = engine.stop_tunnel().await;
            engine.set_uid_resolver(None).await;
            stopped
        });
        *lock(&TUNNEL_EXIT) = None;
        if let Err(error) = stopped {
            let worker = error.downcast_ref::<honk_core::embed::WorkerExited>();
            *lock(&TUNNEL_EXIT) =
                Some(worker.map_or_else(|| exit_words(&*error), |w| exit_words(&*w.0)));
            if worker.is_none() {
                log::warn!("stopping the tunnel failed: {error}");
            }
        }
    }
    Ok(state())
}

/// Why the tunnel [`stop_tunnel`] last stopped had failed already, as [`exit_words`] says it.
static TUNNEL_EXIT: Mutex<Option<String>> = Mutex::new(None);

pub fn tunnel_exit() -> Option<String> {
    lock(&TUNNEL_EXIT).clone()
}

/// honk's messages for the ways its packet worker ends, and the words the report has for them.
const EXITS: [(&str, &str); 10] = [
    ("TUN packet reader reached EOF", "eof"),
    ("TUN packet read", "read"),
    ("TUN record exceeds", "oversize"),
    ("TUN packet boundary violation", "short_write"),
    ("TUN packet scope ended", "scope_ended"),
    ("TUN Endpoint admission", "admission"),
    ("invalid TUN transmit metadata", "transmit"),
    ("packet endpoint closed", "endpoint"),
    ("tunnel stop owner dropped", "owner"),
    ("packet thread panicked", "panic"),
];

/// `error` as a place from [`EXITS`] and the system's error: the report carries these words, so no message of honk's is in
/// them. A write's error has no message of its own: `other` with an `os`.
fn exit_words(error: &(dyn std::error::Error + 'static)) -> String {
    let mut at = "other";
    let mut io = None;
    let mut cause = Some(error);
    while let Some(e) = cause {
        let text = e.to_string();
        if let Some((_, word)) = EXITS.iter().find(|(message, _)| text.starts_with(message)) {
            at = word;
        }
        io = e.downcast_ref::<io::Error>().or(io);
        cause = e.source();
    }
    match io.map(|e| (e.raw_os_error(), e.kind())) {
        Some((Some(os), _)) => format!("{at} os={os}"),
        Some((None, kind)) => format!("{at} kind={kind:?}"),
        None => at.to_owned(),
    }
}

/// Sample on the host's clock. Usage writes need only the slower session deadline.
pub fn sample_traffic(usage: bool) -> io::Result<()> {
    let e = ENGINE
        .get()
        .ok_or_else(|| io::Error::other("engine not open"))?;
    let engine = e.runtime.engine();
    e.runtime.handle().block_on(async {
        engine
            .sample_traffic_now()
            .await
            .map_err(io::Error::other)?;
        if usage {
            engine.sample_usage_now().await.map_err(io::Error::other)?;
        }
        Ok(())
    })
}

/// Waits on honk's retained failure epoch, never on its lifecycle lock. An idle capture ends the wait.
pub fn await_tunnel_failure(last: u64) -> io::Result<String> {
    use honk_core::embed::TunnelState;
    let e = ENGINE
        .get()
        .ok_or_else(|| io::Error::other("engine not open"))?;
    let mut rx = e.runtime.engine().subscribe_tunnel_state();
    e.runtime.handle().block_on(async {
        let state = rx
            .wait_for(|s| {
                matches!(s, TunnelState::Idle)
                    || matches!(s, TunnelState::Failed { epoch, .. } if *epoch > last)
            })
            .await
            .map_err(io::Error::other)?;
        match &*state {
            TunnelState::Failed { epoch, reason } => {
                Ok(serde_json::json!({"epoch":epoch,"reason":reason}).to_string())
            }
            _ => Ok(String::new()),
        }
    })
}

/// Notify only for a valid snapshot; malformed input must never clear existing resolvers.
pub fn network_changed(dns: &str) -> io::Result<()> {
    let servers = crate::fallback_dns::servers(dns).map_err(io::Error::other)?;
    if let Some(e) = ENGINE.get() {
        e.runtime
            .handle()
            .block_on(e.runtime.engine().network_changed(servers))
            .map_err(io::Error::other)?;
    }
    Ok(())
}

/// One call of honk's in-process API. Before the engine is published it answers 503 with honk's
/// error envelope, without waiting for an `open` in progress. A body without a content type is
/// sent as JSON. The error is a request that cannot be built, or a body past [`MAX_BODY`].
pub fn api(
    method: &str,
    path: &str,
    body: Option<String>,
    headers: &[(String, String)],
) -> Result<Reply, axum::Error> {
    let Some(e) = ENGINE.get() else {
        return Ok(unavailable());
    };
    let mut request = Request::builder()
        .method(Method::from_bytes(method.as_bytes()).map_err(axum::Error::new)?)
        .uri(path);
    for (name, value) in headers {
        request = request.header(name, value);
    }
    let typed = headers
        .iter()
        .any(|(name, _)| name.eq_ignore_ascii_case(header::CONTENT_TYPE.as_str()));
    if body.is_some() && !typed {
        request = request.header(header::CONTENT_TYPE, "application/json");
    }
    let request = request
        .body(body.map_or_else(Body::empty, Body::from))
        .map_err(axum::Error::new)?;
    let router = e.router.clone();
    e.runtime.handle().block_on(async move {
        let Ok(response) = router.oneshot(request).await;
        reply(response).await
    })
}

/// The status and the body as text, up to [`MAX_BODY`].
async fn reply(response: axum::response::Response) -> Result<Reply, axum::Error> {
    let status = response.status().as_u16();
    let retry_after_secs = response
        .headers()
        .get(header::RETRY_AFTER)
        .and_then(|value| value.to_str().ok()?.parse().ok())
        .unwrap_or_default();
    let bytes = axum::body::to_bytes(response.into_body(), MAX_BODY).await?;
    let body = String::from_utf8_lossy(&bytes).into_owned();
    Ok(Reply {
        status,
        body,
        retry_after_secs,
    })
}

/// What [`stream_next`] gives.
#[derive(Debug)]
pub enum StreamItem {
    Event(sse::Event),
    /// honk refused the stream: its status and error envelope. The stream ends after it.
    Refused(Reply),
    /// The stream ended: honk closed it, its body failed, or the app closed it.
    End,
}

/// An open stream. `closed` and `waker` let [`stream_close`] wake a [`stream_next`] that waits.
struct Stream {
    closed: AtomicBool,
    waker: Mutex<Option<Waker>>,
    feed: Mutex<Feed>,
}

enum Feed {
    Refused(Reply),
    Open(Body, sse::Parser),
    Ended,
}

/// The open streams by handle; a handle is never reused.
static STREAMS: Mutex<BTreeMap<u64, Arc<Stream>>> = Mutex::new(BTreeMap::new());
static NEXT_STREAM: AtomicU64 = AtomicU64::new(1);

fn lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex.lock().unwrap_or_else(PoisonError::into_inner)
}

/// Opens honk's SSE stream at `path` (`/api/v1/events` or `/api/v1/logs`, with its query), after
/// `last_id` when given, and returns its handle. Before the engine is published, or when honk
/// refuses the stream, its one item is that refusal. The error is a request that cannot be built.
pub fn stream_open(path: &str, last_id: Option<&str>) -> Result<u64, axum::Error> {
    let feed = match ENGINE.get() {
        None => Feed::Refused(unavailable()),
        Some(e) => {
            let mut request = Request::get(path).header(header::ACCEPT, "text/event-stream");
            if let Some(id) = last_id {
                request = request.header("last-event-id", id);
            }
            let request = request.body(Body::empty()).map_err(axum::Error::new)?;
            let router = e.router.clone();
            e.runtime.handle().block_on(async move {
                let Ok(response) = router.oneshot(request).await;
                if response.status() == StatusCode::OK {
                    Ok(Feed::Open(response.into_body(), sse::Parser::default()))
                } else {
                    reply(response).await.map(Feed::Refused)
                }
            })?
        }
    };
    let handle = NEXT_STREAM.fetch_add(1, Relaxed);
    let stream = Stream {
        closed: AtomicBool::new(false),
        waker: Mutex::new(None),
        feed: Mutex::new(feed),
    };
    lock(&STREAMS).insert(handle, Arc::new(stream));
    Ok(handle)
}

/// Waits for the stream's next item, in order; after a refusal or the end, every call is the end.
/// One caller at a time; [`stream_close`] from another thread wakes it with the end.
pub fn stream_next(handle: u64) -> StreamItem {
    let Some(stream) = lock(&STREAMS).get(&handle).cloned() else {
        return StreamItem::End;
    };
    let mut feed = lock(&stream.feed);
    match std::mem::replace(&mut *feed, Feed::Ended) {
        Feed::Refused(reply) => StreamItem::Refused(reply),
        Feed::Ended => StreamItem::End,
        Feed::Open(mut body, mut parser) => {
            // A feed is open only once the engine is.
            let Some(e) = ENGINE.get() else {
                return StreamItem::End;
            };
            let poll = std::future::poll_fn(|cx| stream.poll_event(cx, &mut body, &mut parser));
            let next = e.runtime.handle().block_on(poll);
            match next {
                Some(event) => {
                    *feed = Feed::Open(body, parser);
                    StreamItem::Event(event)
                }
                None => StreamItem::End,
            }
        }
    }
}

/// Ends the stream and forgets its handle; a [`stream_next`] waiting on it returns the end first.
/// honk's subscription is gone when this returns. A handle already closed is ignored.
pub fn stream_close(handle: u64) {
    let stream = lock(&STREAMS).remove(&handle);
    if let Some(stream) = stream {
        stream.closed.store(true, SeqCst);
        if let Some(waker) = lock(&stream.waker).take() {
            waker.wake();
        }
        *lock(&stream.feed) = Feed::Ended;
    }
}

impl Stream {
    /// The next whole event of `body`; none once the stream is closed, the body ends or fails, or
    /// an event grows past [`MAX_BODY`]. The waker goes in before `closed` is read, so a close
    /// either is seen here or wakes this poll.
    fn poll_event(
        &self,
        cx: &mut Context<'_>,
        body: &mut Body,
        parser: &mut sse::Parser,
    ) -> Poll<Option<sse::Event>> {
        *lock(&self.waker) = Some(cx.waker().clone());
        if self.closed.load(SeqCst) {
            return Poll::Ready(None);
        }
        loop {
            if let Some(event) = parser.next_event() {
                return Poll::Ready(Some(event));
            }
            if parser.pending() > MAX_BODY {
                return Poll::Ready(None);
            }
            match ready!(Pin::new(&mut *body).poll_frame(cx)) {
                Some(Ok(frame)) => {
                    if let Ok(data) = frame.into_data() {
                        parser.push(&data);
                    }
                }
                Some(Err(_)) | None => return Poll::Ready(None),
            }
        }
    }
}

/// honk's own answer while its control plane is not there.
fn unavailable() -> Reply {
    let error = ApiError::new(
        StatusCode::SERVICE_UNAVAILABLE,
        ErrorCode::TemporarilyUnavailable,
        "Embedded control plane is not available",
        None,
    );
    Reply {
        status: StatusCode::SERVICE_UNAVAILABLE.as_u16(),
        retry_after_secs: 0,
        body: serde_json::to_string(&error).unwrap_or_default(),
    }
}

/// An `internal` start error as JSON.
pub(crate) fn internal(summary: &str) -> String {
    error_json(&EmbedStartError::Internal {
        summary: summary.to_owned(),
    })
}

fn error_json(error: &EmbedStartError) -> String {
    crate::start_error::project(error).to_string()
}

/// Calls the app's `SocketProtector.protect(int)`, which calls `VpnService.protect`, on whatever
/// honk thread dials. The method was looked up on the starting Java thread, so no class lookup
/// happens on a native thread.
pub(crate) struct JavaProtector {
    vm: JavaVM,
    target: Global<JObject<'static>>,
    protect: jni::objects::JMethodID,
}

impl JavaProtector {
    /// Takes the VM, a global reference to `target` and its `protect(I)Z`.
    pub(crate) fn new(env: &mut Env<'_>, target: &JObject<'_>) -> jni::errors::Result<Self> {
        let class = env.get_object_class(target)?;
        let protect = env.get_method_id(&class, jni_str!("protect"), jni_sig!("(I)Z"))?;
        Ok(JavaProtector {
            vm: env.get_java_vm()?,
            target: env.new_global_ref(target)?,
            protect,
        })
    }
}

impl SocketProtector for JavaProtector {
    /// A thread the hooks attached calls at once; any other is attached for the call and detached
    /// after. The call's local references go with its frame. `false`, or an exception, which the
    /// attach clears, refuses the dial.
    fn protect(&self, fd: RawFd) -> io::Result<()> {
        let called = self.vm.attach_current_thread_for_scope(|env| {
            let fd = JValue::Int(fd).as_jni();
            let returns = ReturnType::Primitive(Primitive::Boolean);
            // SAFETY: `protect` was looked up on the class of `target` with descriptor (I)Z, which
            // takes this one int and returns this boolean.
            unsafe { env.call_method_unchecked(&self.target, self.protect, returns, &[fd]) }?.z()
        });
        match called {
            Ok(true) => Ok(()),
            Ok(false) => Err(io::Error::new(
                io::ErrorKind::PermissionDenied,
                "VpnService.protect refused the socket",
            )),
            Err(_) => Err(io::Error::other("SocketProtector.protect failed")),
        }
    }
}

/// Calls the app's `ConnectionOwners.owner(int, String, String)`, which calls
/// `ConnectivityManager.getConnectionOwnerUid`, on honk's lookup thread, once per new connection.
/// The method was looked up on the starting Java thread, as for [`JavaProtector`].
pub(crate) struct JavaOwners {
    vm: JavaVM,
    target: Global<JObject<'static>>,
    owner: jni::objects::JMethodID,
}

impl JavaOwners {
    /// Takes the VM, a global reference to `target` and its
    /// `owner(ILjava/lang/String;Ljava/lang/String;)I`.
    pub(crate) fn new(env: &mut Env<'_>, target: &JObject<'_>) -> jni::errors::Result<Self> {
        let class = env.get_object_class(target)?;
        let owner = env.get_method_id(
            &class,
            jni_str!("owner"),
            jni_sig!("(ILjava/lang/String;Ljava/lang/String;)I"),
        )?;
        Ok(JavaOwners {
            vm: env.get_java_vm()?,
            target: env.new_global_ref(target)?,
            owner,
        })
    }

    /// honk's resolver: the endpoints go as numeric `address:port`. A negative uid, a failed call
    /// or an exception, which the attach clears, is none.
    pub(crate) fn resolver(self) -> UidResolver {
        Arc::new(move |proto, src, dst| self.owner(proto, src, dst))
    }

    fn owner(&self, protocol: u8, local: SocketAddr, remote: SocketAddr) -> Option<u32> {
        let called = self.vm.attach_current_thread_for_scope(|env| {
            let local = env.new_string(local.to_string())?;
            let remote = env.new_string(remote.to_string())?;
            let args = [
                JValue::Int(i32::from(protocol)).as_jni(),
                JValue::Object(&local).as_jni(),
                JValue::Object(&remote).as_jni(),
            ];
            let returns = ReturnType::Primitive(Primitive::Int);
            // SAFETY: `owner` was looked up on the class of `target` with descriptor
            // (ILjava/lang/String;Ljava/lang/String;)I, which takes this int and these two strings
            // and returns this int.
            unsafe { env.call_method_unchecked(&self.target, self.owner, returns, &args) }?.i()
        });
        called.ok().and_then(|uid| u32::try_from(uid).ok())
    }
}

/// Hooks that attach each honk thread to the JVM once, when it starts. The jni crate's permanent
/// attach detaches the thread when it exits, so nothing runs when it stops.
pub(crate) fn attach_hooks(vm: JavaVM) -> ThreadHooks {
    ThreadHooks {
        on_start: Some(Arc::new(move || attach(&vm))),
        on_stop: None,
    }
}

fn attach(vm: &JavaVM) {
    if let Err(e) = vm.attach_current_thread(|_| Ok::<_, jni::errors::Error>(())) {
        log::warn!("attaching a honk thread failed: {e}");
    }
}

#[cfg(test)]
#[path = "engine_tests.rs"]
mod tests;
