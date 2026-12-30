package com.glassmail.app

import android.content.Intent
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationOpenDecisionTest {
    @Test
    fun shouldHandleNotificationLaunchRejectsHistoryAndBlankIds() {
        assertTrue(shouldHandleNotificationLaunch(flags = 0, messageId = "gmail:acc:1"))
        assertFalse(shouldHandleNotificationLaunch(flags = Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY, messageId = "gmail:acc:1"))
        assertFalse(shouldHandleNotificationLaunch(flags = 0, messageId = null))
        assertFalse(shouldHandleNotificationLaunch(flags = 0, messageId = "   "))
    }

    @Test
    fun extractNotificationMessageIdRespectsHistoryFlagAndExtras() {
        assertNull(extractNotificationMessageId(null))

        val normalIntent = mockk<Intent> {
            every { flags } returns 0
            every { getStringExtra(NotificationOpenActivity.EXTRA_MESSAGE_ID) } returns "gmail:acc:42"
        }
        assertEquals("gmail:acc:42", extractNotificationMessageId(normalIntent))

        val historyIntent = mockk<Intent> {
            every { flags } returns Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY
            every { getStringExtra(NotificationOpenActivity.EXTRA_MESSAGE_ID) } returns "gmail:acc:42"
        }
        assertNull(extractNotificationMessageId(historyIntent))
    }
}
