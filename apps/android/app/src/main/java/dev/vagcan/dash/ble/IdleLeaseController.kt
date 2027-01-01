package dev.vagcan.dash.ble

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Active consumer holding a BLE telemetry session lease.
 */
enum class ClientSource {
    PHONE_UI,
    ANDROID_AUTO,
}

/**
 * Reference-counted lease controller shared between the Phone companion UI and Android Auto.
 *
 * - First [acquire] invokes [onBecameActive] once.
 * - Additional concurrent sources do not re-trigger [onBecameActive].
 * - Releasing all sources starts a cancellable [gracePeriodMs] (default 12 s) timer before firing
 *   [onIdleExpired] so transient Activity recreations or AA screen switches do not churn BLE.
 * - Re-acquiring any source during the grace window cancels the timer and keeps the link alive.
 * - [forceDisconnectNow] cancels any pending timer, clears all leases, and fires [onIdleExpired]
 *   immediately for explicit user disconnect.
 */
class IdleLeaseController(
    private val scope: CoroutineScope,
    private val gracePeriodMs: Long = BleConstants.IDLE_GRACE_MS,
    private val onBecameActive: () -> Unit,
    private val onIdleExpired: () -> Unit,
) {
    init {
        require(gracePeriodMs >= 0L) { "gracePeriodMs must be non-negative, got $gracePeriodMs" }
    }

    private val lock = Any()
    private val sources = LinkedHashSet<ClientSource>()
    private var sessionActive = false
    private var idleTimerJob: Job? = null

    fun acquire(source: ClientSource) {
        val shouldActivate = synchronized(lock) {
            sources.add(source)
            idleTimerJob?.cancel()
            idleTimerJob = null
            if (!sessionActive) {
                sessionActive = true
                true
            } else {
                false
            }
        }
        if (shouldActivate) {
            onBecameActive()
        }
    }

    fun release(source: ClientSource) {
        synchronized(lock) {
            sources.remove(source)
            if (!sessionActive || sources.isNotEmpty() || idleTimerJob != null) {
                return
            }
            lateinit var job: Job
            job = scope.launch(start = CoroutineStart.LAZY) {
                delay(gracePeriodMs)
                val shouldExpire = synchronized(lock) {
                    if (idleTimerJob === job && sources.isEmpty() && sessionActive) {
                        idleTimerJob = null
                        sessionActive = false
                        true
                    } else {
                        false
                    }
                }
                if (shouldExpire) {
                    onIdleExpired()
                }
            }
            idleTimerJob = job
            job.start()
        }
    }

    fun forceDisconnectNow() {
        synchronized(lock) {
            sources.clear()
            idleTimerJob?.cancel()
            idleTimerJob = null
            sessionActive = false
        }
        onIdleExpired()
    }

    fun activeSources(): Set<ClientSource> = synchronized(lock) { sources.toSet() }

    fun isActive(): Boolean = synchronized(lock) { sessionActive }

    fun isGraceTimerRunning(): Boolean = synchronized(lock) { idleTimerJob?.isActive == true }
}
