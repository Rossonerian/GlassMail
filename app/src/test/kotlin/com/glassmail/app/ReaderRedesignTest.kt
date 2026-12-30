package com.glassmail.app

import com.glassmail.domain.mail.MailMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderRedesignTest {

    private fun message(
        id: String = "m1",
        sender: String = "Alice <alice@example.com>",
    ) = MailMessage(
        messageId = id,
        threadId = "t1",
        sender = sender,
        subject = "Subject",
        preview = "Preview",
        body = "Body",
        html = false,
        sentAtEpochMillis = 1_000L,
        unread = false,
        starred = false,
        labels = emptyList(),
    )

    @Test
    fun `mapReaderUiState maps not found and ready states`() {
        val notFound = mapReaderUiState(selected = null, thread = emptyList(), failedBodyIds = emptySet())
        assertEquals(ReaderStatus.NotFound, notFound.status)

        val msg = message()
        val readyFromSelected = mapReaderUiState(selected = msg, thread = emptyList(), failedBodyIds = emptySet())
        assertEquals(ReaderStatus.Ready, readyFromSelected.status)
        assertEquals(msg, readyFromSelected.selected)

        val readyFromThread = mapReaderUiState(selected = null, thread = listOf(msg), failedBodyIds = setOf("m1"))
        assertEquals(ReaderStatus.Ready, readyFromThread.status)
        assertEquals(msg, readyFromThread.selected)
        assertEquals(setOf("m1"), readyFromThread.failedBodyIds)
    }

    @Test
    fun `reply all is offered only when the message has other recipients`() {
        val alice = message(id = "m1", sender = "Alice <alice@example.com>").copy(to = listOf("me@example.com"))
        val group = alice.copy(cc = listOf("bob@example.com"))

        assertEquals(MainReplyAction.REPLY, resolveMainReplyAction(alice, "ME@EXAMPLE.COM"))
        assertEquals(MainReplyAction.REPLY_ALL, resolveMainReplyAction(group, "me@example.com"))
    }

    @Test
    fun `reply to a named sender uses the bare address and the real message id`() {
        val account = com.glassmail.domain.mail.MailAccount("a", "me@example.com", "IDLE")
        val received = message(id = "gmail:a:1", sender = "Alice Smith <alice@example.com>")
            .copy(to = listOf("me@example.com"), cc = listOf("bob@example.com"), rfcMessageId = "<one@example.com>")

        val reply = replyDraft(received, account, all = false)
        assertEquals(listOf("alice@example.com"), reply.to)
        assertTrue(com.glassmail.domain.mail.validateAddresses(reply.to))
        assertEquals("<one@example.com>", reply.inReplyTo)
        assertEquals(listOf("<one@example.com>"), reply.references)
        assertEquals(listOf("alice@example.com", "bob@example.com"), replyDraft(received, account, all = true).to)
        assertEquals(null, replyDraft(received.copy(rfcMessageId = null), account, all = false).inReplyTo)
    }

    @Test
    fun `dark wrapper CSS includes dark background text and link colors and preserves CSP`() {
        val doc = buildReaderHtmlDocument(
            sanitizedHtml = "<p>Hello <a href=\"https://example.com\">link</a></p>",
            textColor = 0xFFE9EDF2.toInt(),
            backgroundColor = 0xFF161C26.toInt(),
            linkColor = 0xFF5CBDB4.toInt(),
        )

        assertTrue(doc.contains("background: #161c26;"))
        assertTrue(doc.contains("color: #e9edf2;"))
        assertTrue(doc.contains("a { color: #5cbdb4; }"))
        assertTrue(doc.contains("default-src 'none'"))
    }

    @Test
    fun `htmlSetsOwnBackground detects explicit backgrounds and ignores transparent`() {
        assertTrue(htmlSetsOwnBackground("""<body bgcolor="#ffffff"><p>Hi</p></body>"""))
        assertTrue(htmlSetsOwnBackground("""<div style="background-color: #fafafa">Hi</div>"""))
        assertTrue(htmlSetsOwnBackground("""<table style="background: white"><tr><td>Hi</td></tr></table>"""))
        assertFalse(htmlSetsOwnBackground("""<p style="color: #222; background: transparent">Hi</p>"""))
        assertFalse(htmlSetsOwnBackground("""<p>Plain HTML without background</p>"""))
    }

    @Test
    fun `long HTML is not truncated by sanitizer or wrapper`() {
        val markerStart = "START_MARKER_0001"
        val markerEnd = "END_MARKER_9999"
        val repeatedBody = buildString {
            append("<p>$markerStart</p>")
            repeat(2_000) { index ->
                append("<p>Line $index: Long email content that must not be cut off or truncated.</p>")
            }
            append("<p>$markerEnd</p>")
        }

        val (cleaned, trackerCount) = stripTrackingPixels(repeatedBody)
        val doc = buildReaderHtmlDocument(
            sanitizedHtml = cleaned,
            textColor = 0xFF171A1F.toInt(),
        )

        assertEquals(0, trackerCount)
        assertTrue(doc.contains(markerStart))
        assertTrue(doc.contains(markerEnd))
        assertTrue(doc.contains(repeatedBody))
    }
}
