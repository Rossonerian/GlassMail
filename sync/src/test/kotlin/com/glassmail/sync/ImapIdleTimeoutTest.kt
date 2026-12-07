package com.glassmail.sync

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImapIdleTimeoutTest {
    @Test
    fun onTimeoutIsDeclaredWithAndroid15Signature() {
        val method = ImapIdleService::class.java.getDeclaredMethod(
            "onTimeout",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
        )

        assertEquals("onTimeout", method.name)
        assertEquals(Void.TYPE, method.returnType)
    }

    @Test
    fun handleIdleTimeoutCancelsScopeClearsJobsStopsForegroundAndCallsStopSelf() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val childJob = scope.launch { awaitCancellation() }
        val jobs = mutableMapOf<String, Job>("acc-1" to childJob)
        val calls = mutableListOf<String>()

        handleIdleTimeout(
            scope = scope,
            jobs = jobs,
            stopForeground = { calls += "stopForeground" },
            stopSelf = { calls += "stopSelf" },
        )

        assertFalse(scope.isActive)
        assertTrue(childJob.isCancelled)
        assertTrue(jobs.isEmpty())
        assertEquals(listOf("stopForeground", "stopSelf"), calls)

        // Calling handleIdleTimeout again is idempotent.
        handleIdleTimeout(
            scope = scope,
            jobs = jobs,
            stopForeground = { calls += "stopForeground" },
            stopSelf = { calls += "stopSelf" },
        )
        assertFalse(scope.isActive)
        assertTrue(jobs.isEmpty())
        assertEquals(listOf("stopForeground", "stopSelf", "stopForeground", "stopSelf"), calls)
    }

    @Test
    fun idleRuntimeCancelAccountCancelsAndBlocksUntilAllowAccount() = runBlocking {
        val accountId = "idle-runtime-test-acc"
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            IdleRuntime.allowAccount(accountId)

            val started = CompletableDeferred<Unit>()
            val activeJob = scope.launch {
                started.complete(Unit)
                awaitCancellation()
            }
            IdleRuntime.register(accountId, activeJob)
            started.await()
            assertTrue(activeJob.isActive)

            IdleRuntime.cancelAccount(accountId)
            assertTrue(activeJob.isCancelled)
            assertTrue(activeJob.isCompleted)

            // Registrations while account is stopped are cancelled immediately.
            val blockedJob = scope.launch { awaitCancellation() }
            IdleRuntime.register(accountId, blockedJob)
            assertTrue(blockedJob.isCancelled)

            // Re-allowing the account permits new registrations again.
            IdleRuntime.allowAccount(accountId)
            val readdedStarted = CompletableDeferred<Unit>()
            val readdedJob = scope.launch {
                readdedStarted.complete(Unit)
                awaitCancellation()
            }
            IdleRuntime.register(accountId, readdedJob)
            readdedStarted.await()
            assertTrue(readdedJob.isActive)
        } finally {
            IdleRuntime.cancelAccount(accountId)
            IdleRuntime.allowAccount(accountId)
            scope.coroutineContext[Job]?.cancel()
        }
    }
}
