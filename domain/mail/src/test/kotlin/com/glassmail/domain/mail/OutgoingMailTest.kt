package com.glassmail.domain.mail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutgoingMailTest {
    @Test fun `normalizes and validates recipient input`() {
        assertEquals(listOf("a@example.com", "b@example.com"), normalizeAddresses(" a@example.com; b@example.com, a@example.com"))
        assertTrue(validateAddresses(listOf("a@example.com")))
        assertFalse(validateAddresses(listOf("not-an-address")))
    }

    @Test fun `reply all excludes own address and deduplicates`() {
        val headers = ReceivedMailHeaders(
            replyTo = listOf("reply@example.com"),
            to = listOf("me@example.com", "reply@example.com"),
            cc = listOf("copy@example.com"),
        )
        assertEquals(listOf("reply@example.com", "copy@example.com"), replyAllRecipients(headers, "me@example.com"))
    }

    @Test fun `reply prefers reply-to and answers own mail to its recipients`() {
        val mail = MailMessage("1", null, "News Team <news@example.com>", "", "", null, false, null, false, false, emptyList())
        assertEquals(listOf("news@example.com"), replyRecipients(mail, "me@example.com"))
        assertEquals(listOf("help@example.com"), replyRecipients(mail.copy(replyTo = listOf("help@example.com")), "me@example.com"))
        val own = mail.copy(sender = "Me <me@example.com>", replyTo = listOf("me@example.com"), to = listOf("friend@example.com"))
        assertEquals(listOf("friend@example.com"), replyRecipients(own, "me@example.com"))
    }

    @Test fun `reply and forward preserve prefixes and reference chain`() {
        assertEquals("Re: Status", replySubject("Status"))
        assertEquals("Fwd: Status", forwardSubject("Status"))
        assertEquals(listOf("<old>", "<current>"), referencesForReply("<current>", listOf("<old>")))
    }

    @Test fun `attachment names cannot escape storage`() {
        assertEquals("secret.txt", sanitizeAttachmentName("../../secret.txt"))
        assertEquals("a_b.txt", sanitizeAttachmentName("a:b.txt"))
    }
}
