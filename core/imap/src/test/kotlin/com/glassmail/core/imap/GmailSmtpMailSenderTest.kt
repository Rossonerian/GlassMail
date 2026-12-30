package com.glassmail.core.imap

import com.glassmail.domain.mail.MailAccount
import com.glassmail.domain.mail.OutgoingAttachment
import com.glassmail.domain.mail.OutgoingMail
import com.glassmail.domain.mail.SendMailError
import com.glassmail.domain.mail.SendMailResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GmailSmtpMailSenderTest {
    private val account = MailAccount("a", "me@example.com", "IDLE")
    private val provider = object : SmtpCredentialProvider {
        override suspend fun <T> withCredential(accountId: String, block: suspend (CharArray) -> T): T? = block(charArrayOf('x'))
    }

    @Test fun `Gmail SMTP deletes remote draft without appending a second Sent copy`() = runBlocking {
        for (host in listOf("smtp.gmail.com", "smtp.googlemail.com", "SMTP.GMAIL.COM.", "relay.gmail.com")) {
            var deleted = 0
            var appended = 0
            fileAcceptedSmtpMessage(host, deleteDraft = { deleted++ }, appendSent = { appended++ })
            assertEquals("draft deletion for $host", 1, deleted)
            assertEquals("Sent APPEND for $host", 0, appended)
        }
    }

    @Test fun `non Gmail SMTP still appends Sent even if draft deletion fails`() = runBlocking {
        var appended = 0
        fileAcceptedSmtpMessage("smtp.example.com", deleteDraft = { error("draft deletion failed") }, appendSent = { appended++ })
        assertEquals(1, appended)
    }

    @Test fun `accepted SMTP filing failures remain best effort`() = runBlocking {
        fileAcceptedSmtpMessage("smtp.example.com", deleteDraft = {}, appendSent = { error("APPEND failed") })
    }

    @Test fun `invalid outgoing recipient is rejected before transport`() = runBlocking {
        val result = GmailSmtpMailSender(provider).send(account, OutgoingMail("op", "a", account.email, listOf("bad"), subject = "x", body = "x"))
        assertEquals(SendMailResult.Failed(SendMailError.InvalidMessage), result)
    }

    @Test fun `missing credential becomes authentication failure`() = runBlocking {
        val missing = object : SmtpCredentialProvider {
            override suspend fun <T> withCredential(accountId: String, block: suspend (CharArray) -> T): T? = null
        }
        val result = GmailSmtpMailSender(missing).send(account, OutgoingMail("op", "a", account.email, listOf("to@example.com"), subject = "x", body = "x"))
        assertEquals(SendMailResult.Failed(SendMailError.Authentication), result)
    }

    @Test fun `oversized outgoing message returns InvalidMessage error`() = runBlocking {
        val oversizedMail = OutgoingMail(
            operationId = "op",
            accountId = "a",
            from = account.email,
            to = listOf("to@example.com"),
            subject = "Large",
            body = "x",
            attachments = listOf(
                OutgoingAttachment(
                    fileName = "big.bin",
                    mimeType = "application/octet-stream",
                    sizeBytes = 25L * 1024 * 1024,
                    openStream = { java.io.ByteArrayInputStream(ByteArray(0)) }
                )
            )
        )
        val result = GmailSmtpMailSender(provider).send(account, oversizedMail)
        assertEquals(SendMailResult.Failed(SendMailError.InvalidMessage), result)
    }

    @Test fun `smtpProperties enables STARTTLS hostname verification and TLS 1_2 plus floor`() {
        val props = smtpProperties("smtp.gmail.com", 587)
        assertEquals("true", props.getProperty("mail.smtp.ssl.checkserveridentity"))
        assertEquals("TLSv1.2 TLSv1.3", props.getProperty("mail.smtp.ssl.protocols"))
    }

    @Test fun `Rfc822MessageEncoder rejects CRLF and NUL in header fields`() {
        for (bad in listOf("id\r\nBcc: evil@example.com", "id\n", "id\u0000")) {
            assertThrows(IllegalArgumentException::class.java) {
                Rfc822MessageEncoder.encode(
                    OutgoingMail(bad, "a", account.email, listOf("to@example.com"), subject = "x", body = "x")
                )
            }
            assertThrows(IllegalArgumentException::class.java) {
                Rfc822MessageEncoder.encode(
                    OutgoingMail("op", "a", account.email, listOf("to@example.com"), subject = "x", body = "x", inReplyTo = bad)
                )
            }
            assertThrows(IllegalArgumentException::class.java) {
                Rfc822MessageEncoder.encode(
                    OutgoingMail("op", "a", account.email, listOf("to@example.com"), subject = "x", body = "x", references = listOf(bad))
                )
            }
            assertThrows(IllegalArgumentException::class.java) {
                Rfc822MessageEncoder.encode(
                    OutgoingMail("op", "a", "me$bad@example.com", listOf("to@example.com"), subject = "x", body = "x")
                )
            }
            assertThrows(IllegalArgumentException::class.java) {
                Rfc822MessageEncoder.encode(
                    OutgoingMail("op", "a", account.email, listOf("to@example.com$bad"), subject = "x", body = "x")
                )
            }
            assertThrows(IllegalArgumentException::class.java) {
                Rfc822MessageEncoder.encode(
                    OutgoingMail("op", "a", account.email, listOf("to@example.com"), cc = listOf("cc@example.com$bad"), subject = "x", body = "x")
                )
            }
            assertThrows(IllegalArgumentException::class.java) {
                Rfc822MessageEncoder.encode(
                    OutgoingMail("op", "a", account.email, listOf("to@example.com"), bcc = listOf("bcc@example.com$bad"), subject = "x", body = "x")
                )
            }
            assertThrows(IllegalArgumentException::class.java) {
                Rfc822MessageEncoder.encode(
                    OutgoingMail("op", "a", account.email, listOf("to@example.com"), subject = "sub$bad", body = "x")
                )
            }
        }
    }

    @Test fun `send returns InvalidMessage when header fields contain CRLF`() = runBlocking {
        val result = GmailSmtpMailSender(provider).send(
            account,
            OutgoingMail("op", "a", account.email, listOf("to@example.com"), subject = "x", body = "x", inReplyTo = "<id>\r\nBcc: evil@example.com")
        )
        assertEquals(SendMailResult.Failed(SendMailError.InvalidMessage), result)
    }

    @Test fun `Rfc822MessageEncoder sanitizes CRLF in attachment mimeType`() {
        val mail = OutgoingMail(
            operationId = "op",
            accountId = "a",
            from = account.email,
            to = listOf("to@example.com"),
            subject = "x",
            body = "x",
            attachments = listOf(
                OutgoingAttachment(
                    fileName = "file.txt",
                    mimeType = "text/plain\r\nX-Injected: bad",
                    sizeBytes = 3L,
                    openStream = { java.io.ByteArrayInputStream(byteArrayOf(1, 2, 3)) }
                )
            )
        )
        val encoded = Rfc822MessageEncoder.encode(mail).toString(Charsets.UTF_8)
        assertTrue(encoded.contains("application/octet-stream"))
        assertTrue(!encoded.contains("X-Injected"))
    }

    @Test fun `Rfc822MessageEncoder sanitizes CRLF and NUL in attachment fileName`() {
        val mail = OutgoingMail(
            operationId = "op",
            accountId = "a",
            from = account.email,
            to = listOf("to@example.com"),
            subject = "x",
            body = "x",
            attachments = listOf(
                OutgoingAttachment(
                    fileName = "report\r\nX-Injected: evil\nname\u0000.pdf",
                    mimeType = "application/pdf",
                    sizeBytes = 3L,
                    openStream = { java.io.ByteArrayInputStream(byteArrayOf(1, 2, 3)) }
                )
            )
        )
        val encoded = Rfc822MessageEncoder.encode(mail).toString(Charsets.UTF_8)
        assertTrue("Expected no injected header line, got:\n$encoded", encoded.lines().none { it.startsWith("X-Injected:") })
        assertTrue(!encoded.contains('\u0000'))
        assertTrue("Expected sanitized filename in:\n$encoded", encoded.contains("report__X-Injected: evil_name_.pdf"))
    }
}
