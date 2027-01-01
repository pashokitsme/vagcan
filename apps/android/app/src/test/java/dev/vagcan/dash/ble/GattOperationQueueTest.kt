package dev.vagcan.dash.ble

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GattOperationQueueTest {

    @Test
    fun concurrentEnqueueExecutesStrictlySequentially() = runTest {
        val queue = GattOperationQueue(defaultTimeoutMs = 5_000L)
        val events = mutableListOf<String>()

        val first = async {
            queue.enqueue(
                initiate = {
                    events.add("start-1")
                    true
                },
                onComplete = { status ->
                    events.add("end-1:$status")
                    status
                },
            )
        }
        val second = async {
            queue.enqueue(
                initiate = {
                    events.add("start-2")
                    true
                },
                onComplete = { status ->
                    events.add("end-2:$status")
                    status
                },
            )
        }

        runCurrent()
        assertEquals(listOf("start-1"), events)

        queue.complete(0)
        runCurrent()
        assertEquals(listOf("start-1", "end-1:0", "start-2"), events)

        queue.complete(133)
        runCurrent()
        assertEquals(listOf("start-1", "end-1:0", "start-2", "end-2:133"), events)

        assertEquals(Result.success(0), first.await())
        assertEquals(Result.success(133), second.await())
    }

    @Test
    fun initiateReturningFalseFailsImmediatelyWithoutBlockingNextOp() = runTest {
        val queue = GattOperationQueue(defaultTimeoutMs = 5_000L)

        val failed = queue.enqueue(
            initiate = { false },
            onComplete = { it },
        )
        assertTrue(failed.isFailure)
        assertTrue(failed.exceptionOrNull() is IllegalStateException)

        val next = async {
            queue.enqueue(
                initiate = { true },
                onComplete = { status -> "ok:$status" },
            )
        }
        runCurrent()
        queue.complete(0)
        runCurrent()

        assertEquals(Result.success("ok:0"), next.await())
    }

    @Test
    fun timeoutFailsWithTimeoutCancellationExceptionAndAllowsNextOp() = runTest {
        val queue = GattOperationQueue(defaultTimeoutMs = 5_000L)

        val timedOut = async {
            queue.enqueue(
                timeoutMs = 5_000L,
                initiate = { true },
                onComplete = { it },
            )
        }

        runCurrent()
        advanceTimeBy(4_999L)
        runCurrent()
        assertTrue(!timedOut.isCompleted)

        advanceTimeBy(1L)
        runCurrent()
        val result = timedOut.await()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is TimeoutCancellationException)

        val followUp = async {
            queue.enqueue(
                initiate = { true },
                onComplete = { status -> status + 1 },
            )
        }
        runCurrent()
        queue.complete(41)
        runCurrent()
        assertEquals(Result.success(42), followUp.await())
    }

    @Test
    fun failAllAbortsInFlightOperationOnDisconnect() = runTest {
        val queue = GattOperationQueue(defaultTimeoutMs = 5_000L)

        val inFlight = async {
            queue.enqueue(
                initiate = { true },
                onComplete = { it },
            )
        }
        runCurrent()

        val disconnectError = IllegalStateException("GATT disconnected")
        queue.failAll(disconnectError)
        runCurrent()

        val result = inFlight.await()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalStateException)
        assertEquals("GATT disconnected", result.exceptionOrNull()?.message)

        val recovered = async {
            queue.enqueue(
                initiate = { true },
                onComplete = { it },
            )
        }
        runCurrent()
        queue.complete(0)
        runCurrent()
        assertEquals(Result.success(0), recovered.await())
    }
}
