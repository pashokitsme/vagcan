package dev.vagcan.dash.ble

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/**
 * Pure-Kotlin coroutine serializer ensuring at most one Android `BluetoothGatt` operation is in
 * flight at any moment. Prevents Android's silent drop of overlapping GATT calls, recovers cleanly
 * on `initiate() == false` or callback timeout, and aborts the active operation on disconnect via
 * [failAll].
 */
class GattOperationQueue(
    private val defaultTimeoutMs: Long = BleConstants.GATT_OP_TIMEOUT_MS,
) {
    private val mutex = Mutex()
    private val stateLock = Any()
    private var inFlight: CompletableDeferred<Int>? = null

    val hasInFlight: Boolean
        get() = synchronized(stateLock) { inFlight != null }

    /**
     * Enqueues a single GATT operation. [initiate] is invoked while holding the serialization lock;
     * if it returns `false`, this call fails immediately without waiting or deadlocking subsequent
     * operations. Otherwise it awaits [complete] up to [timeoutMs] and transforms the GATT status via
     * [onComplete].
     */
    suspend fun <T> enqueue(
        timeoutMs: Long = defaultTimeoutMs,
        initiate: () -> Boolean,
        onComplete: (status: Int) -> T,
    ): Result<T> = mutex.withLock {
        val deferred = CompletableDeferred<Int>()
        synchronized(stateLock) {
            inFlight = deferred
        }
        try {
            if (!initiate()) {
                return Result.failure(IllegalStateException("GATT operation initiation returned false"))
            }
            val status = withTimeout(timeoutMs) { deferred.await() }
            Result.success(onComplete(status))
        } catch (e: TimeoutCancellationException) {
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            synchronized(stateLock) {
                if (inFlight === deferred) {
                    inFlight = null
                }
            }
        }
    }

    /** Completes the currently in-flight GATT operation from an Android Binder callback thread. */
    fun complete(status: Int): Boolean {
        val active = synchronized(stateLock) { inFlight } ?: return false
        return active.complete(status)
    }

    /** Aborts the currently in-flight GATT operation (e.g., on unexpected disconnect or close). */
    fun failAll(cause: Throwable) {
        val active = synchronized(stateLock) {
            val current = inFlight
            inFlight = null
            current
        }
        active?.completeExceptionally(cause)
    }
}
