package dev.doona.android.vpn

import android.os.SystemClock
import dev.doona.android.data.network.BootstrapDns
import dev.doona.android.engine.ErrorCode
import dev.doona.android.engine.FailureReason
import dev.doona.android.engine.PerApp
import dev.doona.android.engine.Status
import dev.doona.android.engine.trafficHeld
import dev.doona.android.honk.nativeJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/** Serializes capture changes; accepting a command invalidates any older command before it can publish. */
internal class TunnelController(
    private val core: HonkCore,
    private val opener: CoreOpener,
    private val perApp: suspend () -> PerApp,
    /** Runs the stop watchdogs; must not share a thread with [run]. */
    private val scope: CoroutineScope,
    private val killProcess: () -> Unit,
    private val endDebugCapture: () -> Unit,
    private val expireDebugCapture: () -> Job?,
    private val startBoundMs: Long = START_BOUND_MS,
    private val stopDeadlineMs: Long = STOP_DEADLINE_MS,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    /** 設定's 關閉 IPv6, read at each start as [perApp] is. */
    private val ipv6Off: suspend () -> Boolean = { false },
) {
    private val _status = MutableStateFlow<Status>(Status.Stopped)
    val status: StateFlow<Status> = _status.asStateFlow()
    private val _session = MutableStateFlow(Session(0, Status.Stopped))

    /** [status] with its generation, for following one session to its end. */
    val session: StateFlow<Session> = _session.asStateFlow()

    private val lock = Any()
    private var generation = 0L // Guarded by lock.
    private var request = 0L // Guarded by lock; see Session.request.
    private var host: TunHost? = null // Guarded by lock; set while a session is in progress.
    private var systemOwned = false // Guarded by lock: only Android starts recover from core death.
    private var recovery: Job? = null // Guarded by lock; set only while waiting to retry.
    private var recoveryDelayMs = FIRST_RECOVERY_DELAY_MS // Guarded by lock.
    private var runningSinceMs = 0L // Guarded by lock; elapsed time at the last Running publication.
    private val commands = Channel<Command>(Channel.UNLIMITED)

    private var watcherJob: Job? = null // Owned by the command lane; stop joins it before restarting.
    private var lastEpoch = 0L // Guarded by lock.
    private var coreRunning = false // Touched only by run().
    private var laneTun: Tun? = null // Owned by run(): the original fd while starting or holding traffic.
    private var heldStartError: String? = null // Owned by run(): the error from the start on laneTun, if any.
    private var capturedAtMs: Long? = null // Touched only by run(): when the capture honk runs started.
    private var captureFailed = false // Guarded by lock: honk reported that capture dead.
    private var tunRoutes6 = emptyList<Ipv6Prefix>() // Guarded by lock; empty when IPv6 is blocked.
    private var nat64Route: Ipv6Prefix? = null // Guarded by lock; the current network, even if the lane is busy.
    private var hasNetworkReport = false // Guarded by lock; bootstrap reads only seed the route before the first report.
    private var lastReportedNat64: String? = null // Guarded by lock.
    private val opening = MutableStateFlow(false) // Set by run() while a start waits in opener.open(), which nothing bounds.
    private var dns: BootstrapDns? = null // Touched only by run(), like coreRunning: what the running tunnel has.
    private var pendingDns: BootstrapDns? = null // Touched only by run(): the latest report, not yet given to honk.

    private var handled = 0L // Guarded by lock; written only by run(): the generation of the last command it finished.

    /** Executes commands in order until cancelled. The owner launches it once, off the main thread. */
    suspend fun run() = try {
        runCommands()
    } finally {
        // If cancellation arrived in JNI, the lane still owns the capture it just started.
        withContext(NonCancellable) { stopCapture() }
    }

    private suspend fun runCommands() {
        for (command in commands) {
            when (command) {
                is Command.RefreshDns -> {
                    pendingDns = command.dns
                    applyPendingDns()
                }

                is Command.Open -> {
                    if (isCurrent(command.generation)) open(command)
                    synchronized(lock) { handled = command.generation }
                }

                is Command.Close -> runClose(command)
            }
        }
    }

    /**
     * Shows [Status.Starting] before the service exists. The service's [start] must carry the returned generation.
     * A held tunnel or recovery wait retries on the existing service without returning a new start request.
     */
    fun requestStart(): Long? = synchronized(lock) {
        if (_session.value.recovering) {
            retryNow()
            return null
        }
        if (_session.value.rebuildFailure != null || _status.value.trafficHeld) {
            rebuild()
            return null
        }
        if (!_status.value.ended) return null
        generation++
        host = null
        request = generation
        show(generation, Status.Starting)
        generation
    }

    fun retryHeld(expected: Status.Failed) = rebuild { it === expected && it.trafficHeld }

    /**
     * After a restore: retries the failed start [requested] while it is still the last one asked for, as [requestStart]
     * does; null otherwise, as after a stop or a newer start.
     */
    fun restartAfterRestore(requested: Long): Long? = synchronized(lock) {
        val status = _status.value
        if (requested == 0L || requested != request || _session.value.recovering || !(status.ended || status.trafficHeld)) return null
        requestStart()
    }

    /** Takes a system start without an app request. Only the system-owned session can recover after core death. */
    fun startSystem(host: TunHost, startBlock: VpnStartBlock? = null): Long? = synchronized(lock) {
        if (!_status.value.ended || _session.value.recovering) return null
        systemOwned = true
        recoveryDelayMs = FIRST_RECOVERY_DELAY_MS
        request = ++generation
        enqueueStart(generation, host, startBlock)
        generation
    }

    /** Builds the tunnel [requested]; false when a stop or another command replaced the request before it arrived. */
    fun start(host: TunHost, requested: Long, startBlock: VpnStartBlock? = null): Boolean = synchronized(lock) {
        if (requested != generation || _status.value != Status.Starting || this.host != null) return false
        enqueueStart(requested, host, startBlock)
        true
    }

    private fun enqueueStart(g: Long, host: TunHost, startBlock: VpnStartBlock? = null) {
        this.host = host
        show(g, Status.Starting)
        commands.trySend(Command.Open(g, host, startBlock))
    }

    /** Updates capture coverage immediately; the lane installs missing NAT64 routes and updates honk's resolvers. */
    fun refreshBootstrapDns(network: Long?, servers: List<String>, nat64: String? = null) {
        synchronized(lock) {
            val next = BootstrapDns(network, servers, nat64)
            if (!hasNetworkReport || nat64 != lastReportedNat64) nat64Route = TunRoutes.nat64Route(nat64)
            hasNetworkReport = true
            lastReportedNat64 = nat64
            val held = _status.value as? Status.Failed
            if (held?.trafficHeld == true) {
                val covered = coversNat64()
                if (held.routesCovered != covered) show(generation, held.copy(routesCovered = covered), startError = _session.value.startError)
            }
            commands.trySend(Command.RefreshDns(next))
        }
    }

    /** Also invalidates an unfinished restore after a failed start. A revoke already in progress owns teardown. */
    fun stop() {
        close(accept = {
            request = 0
            canStop(it)
        }, terminal = Status.Stopped)
    }

    /** Fence the owning session before waiting to tell a takeover from a plain disconnect. */
    fun revoke(host: TunHost, awaitTakeover: (suspend () -> Boolean)? = null) {
        close({ it != Status.Stopping && ownsSession(host, it) }, Status.Failed(FailureReason.Revoked), awaitTakeover = awaitTakeover)
    }

    /** Ends only the session this service took, including one it can no longer resume after a restore. */
    fun release(host: TunHost): Boolean = close({ ownsSession(host, it) }, Status.Stopped)

    private fun ownsSession(host: TunHost, status: Status): Boolean {
        if (this.host !== host || !canStop(status)) return false
        request = 0
        return true
    }

    private fun canStop(status: Status) = status.active || _session.value.recovering || (status == Status.Stopping && systemOwned)

    /** The start [requested] never reached the service: ends it, unless the service took it or a newer command replaced it. */
    fun abandon(requested: Long) {
        close({ requested == generation && host == null }, Status.Stopped)
    }

    /**
     * The core cannot be opened: shows [reason] before any session, so the UI does not wait for it; a start retries. Once
     * a command took a generation, that session's own terminal status stands.
     */
    fun unavailable(reason: FailureReason) = synchronized(lock) {
        if (generation == 0L) show(generation, Status.Failed(reason))
    }

    /**
     * Builds the session's tunnel again with the current per-app policy and IPv6 choice; a start not yet taken reads them
     * anyway. Without a replacement, a usable running or held capture stays in place.
     */
    fun rebuild() = rebuild { it.active }

    private fun rebuild(accept: (Status) -> Boolean) = submit(Status.Starting, accept = { host != null && accept(it) }) { g ->
        Command.Open(g, checkNotNull(host))
    }

    /** Only the observed generation may fail; two generations may have the same running timestamp. */
    fun coreStopped(observed: Session, reason: FailureReason = FailureReason.CoreStopped) {
        close({ it is Status.Running && _session.value == observed }, Status.Failed(reason), recover = reason != FailureReason.IncompatibleCore)
    }

    private fun close(accept: (Status) -> Boolean, terminal: Status, recover: Boolean = false, awaitTakeover: (suspend () -> Boolean)? = null): Boolean {
        val g = submit(Status.Stopping, accept) { g ->
            if (!recover) {
                systemOwned = false
                recovery?.cancel()
                recovery = null
            } else if (systemOwned && clock() - runningSinceMs >= STABLE_SESSION_MS) {
                recoveryDelayMs = FIRST_RECOVERY_DELAY_MS
            }
            Command.Close(g, terminal, recover && systemOwned, awaitTakeover)
        } ?: return false
        // A blocked native start can keep the lane from reaching stop. Opening honk holds no tun and is unbounded.
        val bound = startBoundMs + stopDeadlineMs + if (awaitTakeover == null) 0 else TAKEOVER_WAIT_MS
        scope.launch {
            opening.first { !it }
            delay(bound)
            // Under the lock, so the stop cannot publish its status between this check and the kill.
            synchronized(lock) {
                if (handled < g) {
                    VpnLog.action("stop", "deadline", "failed", ErrorCode.Internal.name, bound)
                    killProcess()
                }
            }
        }
        return true
    }

    private suspend fun runClose(command: Command.Close) {
        // Keep the capture until takeover is decided. Disconnect is already fenced by Stopping.
        val taken = command.awaitTakeover?.let { withTimeoutOrNull(TAKEOVER_WAIT_MS) { it() } == true }
        val terminal = if (taken == false) Status.Stopped else command.terminal
        stopCapture()
        synchronized(lock) {
            if (command.generation == generation) {
                if (command.recover) {
                    scheduleRecovery(command.generation, terminal)
                } else {
                    host = null
                    show(command.generation, terminal)
                }
            }
            // Publish completion under the same lock as the terminal status.
            handled = command.generation
        }
    }

    /** A failed retry and a new core death both consume the next delay for this system session. */
    private fun scheduleRecovery(g: Long, failure: Status) {
        val wait = recoveryDelayMs
        recoveryDelayMs = (wait * 2).coerceAtMost(MAX_RECOVERY_DELAY_MS)
        recovery = scope.launch {
            delay(wait)
            synchronized(lock) {
                if (generation == g) retryNow()
            }
        }
        show(g, failure, recovering = true)
    }

    /** Called under lock, either by the timer or a Connect tap during its wait. */
    private fun retryNow() {
        recovery?.cancel()
        recovery = null
        enqueueStart(++generation, checkNotNull(host))
    }

    /** The new generation, or null when [accept] refused the current status. */
    private inline fun submit(next: Status, accept: (Status) -> Boolean, command: (Long) -> Command): Long? = synchronized(lock) {
        if (!accept(_status.value)) return null
        generation++
        show(generation, next)
        // Queued under the lock, so the queue order is the generation order.
        commands.trySend(command(generation))
        generation
    }

    private fun isCurrent(g: Long) = synchronized(lock) { g == generation }

    /** Publishes [status] only if [g] is still the latest generation. A start honk refused for its configuration is not retried. */
    private fun publish(g: Long, status: Status, startBlock: VpnStartBlock? = null, startError: String? = null): Boolean = synchronized(lock) {
        (g == generation).also { current ->
            if (current) {
                if (status is Status.Failed && !status.trafficHeld && startBlock == null && startError?.let(::isConfigError) != true &&
                    systemOwned &&
                    status.reason !in NO_RECOVERY
                ) {
                    scheduleRecovery(g, status)
                } else {
                    if (status.ended) {
                        host = null
                        systemOwned = false
                    }
                    if (status is Status.Running) runningSinceMs = clock()
                    val covered = if (status is Status.Failed && status.trafficHeld) status.copy(routesCovered = coversNat64()) else status
                    show(g, covered, startBlock, startError = startError)
                }
            }
        }
    }

    /**
     * The rebuild [g] failed for [reason] before the capture it was to replace ended: the session goes on with that one
     * and says why. False when there is none to keep: no tunnel ran, honk failed meanwhile, or the core is unusable.
     */
    private fun keepCapture(g: Long, reason: FailureReason): Boolean = synchronized(lock) {
        val since = capturedAtMs ?: return false
        if (captureFailed || reason == FailureReason.IncompatibleCore) return false
        // A superseded rebuild leaves the capture to the command that replaced it.
        if (g == generation) {
            show(g, Status.Running(since), rebuildFailure = reason)
            if (watcherJob == null) watch()
        }
        true
    }

    /** The caller holds [lock]. */
    private fun show(
        g: Long,
        status: Status,
        startBlock: VpnStartBlock? = null,
        recovering: Boolean = false,
        startError: String? = null,
        rebuildFailure: FailureReason? = null,
    ) {
        // A flow collector may miss a short-lived session or its terminal status before the next start.
        if (status.ended && !_status.value.ended) endDebugCapture()
        // Publish the session first: a status collector can read session.value as soon as it wakes.
        _session.value = Session(g, status, startBlock, recovering, startError, request, rebuildFailure)
        _status.value = status
    }

    private suspend fun open(command: Command.Open) {
        val (g, host) = command
        val begun = System.nanoTime()
        val failure = try {
            val block = command.startBlock
            if (block != null) {
                VpnLog.action("start", "complete", "failed", block.name)
                publish(g, Status.Failed(FailureReason.StartFailed), block)
                return
            }
            startCore(g, host)
                .also { currentCoroutineContext().ensureActive() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            StartFailure(FailureReason.StartFailed)
        } catch (_: LinkageError) {
            opener.disable()
            StartFailure(FailureReason.IncompatibleCore)
        }
        val ms = (System.nanoTime() - begun) / 1_000_000
        when {
            failure != null -> {
                VpnLog.action("start", "complete", "failed", failure.error?.let(::startErrorCode) ?: failure.reason.name, ms)
                if (!keepCapture(g, failure.reason)) {
                    // Do not report traffic held until a throwing start's duplicate has been reclaimed.
                    stopCore()
                    val held = laneTun != null
                    // Keep the tun unread so the kernel drops traffic instead of routing it outside the VPN.
                    if (held && failure.error != null) heldStartError = failure.error
                    publish(g, Status.Failed(failure.reason, trafficHeld = held), startError = if (held) heldStartError else failure.error)
                }
            }

            publish(g, Status.Running(capturedAtMs ?: System.currentTimeMillis())) -> {
                watch()
                VpnLog.action("start", "complete", "ok", "ok", ms)
            }

            // The command that superseded this one is queued: a close stops honk, a rebuild hands the tun over.
            else -> VpnLog.action("start", "complete", "superseded", "ok", ms)
        }
    }

    /** Null once honk runs the tunnel, or when a newer command superseded [g] before the tun was built. */
    private suspend fun startCore(g: Long, host: TunHost): StartFailure? {
        opening.value = true
        val opened = try {
            // Checked once the close deadline can see the flag: a close before this waits for no open.
            if (!isCurrent(g)) return null
            opener.open()
        } finally {
            opening.value = false
        }
        if (opened is CoreState.Failed) return StartFailure(opened.reason)
        val routing = AppRouting.resolve(perApp(), host.selfPackage, host::installed) ?: return StartFailure(FailureReason.NoAllowedApps)
        val mtu = host.mtu
        val noIpv6 = ipv6Off()
        expireDebugCapture()?.join()
        if (!isCurrent(g)) return null
        // With no resolvers to read now, the last ones reported let honk resolve until the network reports again.
        val live = host.bootstrapDns()
        val snapshot = live.takeIf { it.servers.isNotEmpty() } ?: pendingDns ?: dns ?: live
        val nat64 = synchronized(lock) {
            if (!hasNetworkReport) nat64Route = TunRoutes.nat64Route(live.nat64)
            nat64Route
        }
        return startWithTun(g, host, routing, noIpv6, mtu, snapshot, nat64)
    }

    private suspend fun startWithTun(g: Long, host: TunHost, routing: AppRouting, noIpv6: Boolean, mtu: Int, snapshot: BootstrapDns, nat64: Ipv6Prefix?): StartFailure? {
        if (!isCurrent(g)) return null
        val tun = host.establish(routing, noIpv6, mtu, nat64) ?: return StartFailure(FailureReason.VpnNotEstablished)
        val previous = laneTun
        val replacing = coreRunning || previous != null
        laneTun = tun
        heldStartError = null
        synchronized(lock) { tunRoutes6 = if (noIpv6) emptyList() else TunRoutes.IPV6 + listOfNotNull(nat64) }
        try {
            // Android has switched to the new tun. Never pass the old tun's queued packets to a fresh core.
            try {
                previous?.close()
            } finally {
                stopCore()
            }
            if (!isCurrent(g)) return null
            coreRunning = true // If JNI throws, stop must confirm it reclaimed its duplicate.
            val error = core.startTunnel(tun.fd, mtu, snapshot.servers.joinToString(","), host.protector, host.owners)
            if (error != null) {
                coreRunning = false
                return StartFailure(FailureReason.StartFailed, coreStartError(error))
            }
            closeTun()
        } finally {
            if (!replacing) synchronized(lock) { if (g == generation) closeTun() }
        }
        capturedAtMs = System.currentTimeMillis()
        // Reports queued during the start come next and are compared with the network the start read.
        dns = snapshot
        pendingDns = null
        return null
    }

    private fun applyPendingDns() {
        val next = checkNotNull(pendingDns)
        if (coreRunning) updateDns(next)
        if (coreRunning || laneTun != null) {
            synchronized(lock) { if (!coversNat64()) rebuild() }
            if (coreRunning) pendingDns = null
        }
    }

    private fun updateDns(next: BootstrapDns) {
        val last = dns
        if (next == last || (last != null && next.network == last.network && next.servers.isEmpty())) return
        try {
            core.networkChanged(next.servers.joinToString(","))
            dns = next
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            VpnLog.warn("networkChanged failed: ${e.javaClass.simpleName}")
        } catch (e: LinkageError) {
            opener.disable()
            coreStopped(_session.value, FailureReason.IncompatibleCore)
        }
    }

    private fun coversNat64() = tunRoutes6.isEmpty() || nat64Route?.let { prefix -> tunRoutes6.any { prefix in it } } != false

    /** Follows the running capture until it ends. A rebuild that keeps it hands it to a later session. */
    private fun watch() {
        val since = synchronized(lock) { lastEpoch }
        watcherJob = scope.launch {
            val epoch = try {
                val event = core.awaitFailure(since)
                if (event.isEmpty()) return@launch
                nativeJson.parseToJsonElement(event).jsonObject.getValue("epoch").jsonPrimitive.long
            } catch (e: CancellationException) {
                throw e
            } catch (_: LinkageError) {
                opener.disable()
                captureDied(FailureReason.IncompatibleCore)
                return@launch
            } catch (_: Exception) {
                captureDied()
                return@launch
            }
            synchronized(lock) {
                if (epoch > lastEpoch) {
                    lastEpoch = epoch
                    captureDied()
                }
            }
        }
    }

    /** Fails the running session; during a rebuild there is none, and [keepCapture] reads the flag instead. */
    private fun captureDied(reason: FailureReason = FailureReason.CoreStopped) = synchronized(lock) {
        captureFailed = true
        coreStopped(_session.value, reason)
    }

    private fun closeTun() {
        val tun = laneTun
        laneTun = null
        heldStartError = null
        tun?.close()
    }

    private suspend fun stopCapture() {
        try {
            closeTun()
        } finally {
            stopCore()
        }
    }

    private suspend fun stopCore() {
        if (!coreRunning) return
        coreRunning = false
        capturedAtMs = null
        val begun = System.nanoTime()
        // A native call cannot be cancelled: if stop hangs, only ending the process frees the tun.
        val watchdog = scope.launch {
            delay(stopDeadlineMs)
            VpnLog.action("stop", "deadline", "failed", ErrorCode.Internal.name, stopDeadlineMs)
            killProcess()
        }
        val state = try {
            core.stopTunnel().also {
                withContext(NonCancellable) { watcherJob?.join() }
                watcherJob = null
            }
        } catch (e: Exception) {
            null
        } catch (e: LinkageError) {
            null
        } finally {
            watchdog.cancel()
        }
        // A failed cleanup or unexpected state leaves teardown unconfirmed.
        if (state != HonkState.STANDBY) {
            VpnLog.action("stop", "complete", "failed", ErrorCode.Internal.name)
            // honk may still hold the duplicate fd: nothing may report the tunnel stopped until the process is gone.
            killProcess()
            awaitCancellation()
        }
        synchronized(lock) { captureFailed = false }
        VpnLog.action("stop", "complete", "ok", "ok", (System.nanoTime() - begun) / 1_000_000)
    }

    /** A start that failed for [reason], with honk's `EmbedStartError` JSON when honk refused it. */
    private class StartFailure(val reason: FailureReason, val error: String? = null)

    private sealed interface Command {
        data class Open(val generation: Long, val host: TunHost, val startBlock: VpnStartBlock? = null) : Command

        data class Close(val generation: Long, val terminal: Status, val recover: Boolean, val awaitTakeover: (suspend () -> Boolean)?) : Command

        data class RefreshDns(val dns: BootstrapDns) : Command
    }

    companion object {
        private val NO_RECOVERY = setOf(FailureReason.IncompatibleCore, FailureReason.NoAllowedApps, FailureReason.VpnNotEstablished)

        /** `startTunnel` returns within this. */
        const val START_BOUND_MS = 10_000L
        const val STOP_DEADLINE_MS = 5_000L
        private const val TAKEOVER_WAIT_MS = 3_000L
        private const val FIRST_RECOVERY_DELAY_MS = 1_000L
        private const val MAX_RECOVERY_DELAY_MS = 60_000L
        private const val STABLE_SESSION_MS = 60_000L
    }
}
