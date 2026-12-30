package com.glassmail.sync

import androidx.work.ListenableWorker
import com.glassmail.core.model.MailSyncError
import com.glassmail.core.model.MailSyncResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountSyncWorkTest {
    @Test
    fun `loops while hasMore and returns success when caught up within cap`() = runTest {
        var calls = 0
        val result = runSyncPages(
            isStopped = { false },
            synchronize = {
                calls++
                MailSyncResult.Success(messageCount = 50, gmailExtensionsEnabled = true, hasMore = calls < 3)
            },
        )
        assertEquals(3, calls)
        assertEquals(ListenableWorker.Result.success(), result)
    }

    @Test
    fun `caps at 10 pages and returns retry when more remains`() = runTest {
        var calls = 0
        val result = runSyncPages(
            isStopped = { false },
            synchronize = {
                calls++
                MailSyncResult.Success(messageCount = 50, gmailExtensionsEnabled = true, hasMore = true)
            },
        )
        assertEquals(10, calls)
        assertEquals(ListenableWorker.Result.retry(), result)
    }

    @Test
    fun `stops early when worker is stopped and returns retry`() = runTest {
        var calls = 0
        var stopped = false
        val result = runSyncPages(
            isStopped = { stopped },
            synchronize = {
                calls++
                if (calls == 2) stopped = true
                MailSyncResult.Success(messageCount = 50, gmailExtensionsEnabled = true, hasMore = true)
            },
        )
        assertEquals(2, calls)
        assertEquals(ListenableWorker.Result.retry(), result)
    }

    @Test
    fun `preserves failure handling after earlier pages`() = runTest {
        var calls = 0
        val networkResult = runSyncPages(
            isStopped = { false },
            synchronize = {
                calls++
                if (calls == 1) MailSyncResult.Success(50, true, hasMore = true)
                else MailSyncResult.Failure(MailSyncError.Network)
            },
        )
        assertEquals(ListenableWorker.Result.retry(), networkResult)

        val authResult = runSyncPages(
            isStopped = { false },
            synchronize = { MailSyncResult.Failure(MailSyncError.Authentication) },
        )
        assertEquals(ListenableWorker.Result.failure(), authResult)

        var cancelled = false
        try {
            runSyncPages(
                isStopped = { false },
                synchronize = { MailSyncResult.Failure(MailSyncError.Cancelled) },
            )
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
    }
}
