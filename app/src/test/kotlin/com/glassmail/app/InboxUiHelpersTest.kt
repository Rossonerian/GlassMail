package com.glassmail.app

import com.glassmail.domain.mail.MailCategory
import com.glassmail.domain.mail.MailListItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class InboxUiHelpersTest {

    private fun item(
        id: String = "m1",
        sender: String = "Alex <alex@example.com>",
        subject: String = "Hello",
        preview: String = "",
        sentAtEpochMillis: Long? = 1_700_000_000_000L,
        unread: Boolean = false,
        hasAttachment: Boolean = false,
        category: String = MailCategory.PRIMARY,
    ) = MailListItem(
        messageId = id,
        threadId = null,
        sender = sender,
        subject = subject,
        preview = preview,
        sentAtEpochMillis = sentAtEpochMillis,
        unread = unread,
        starred = false,
        labels = emptyList(),
        hasAttachment = hasAttachment,
        category = category,
    )

    @Test
    fun `classifySenderBadge detects security package promo photo attachment and none`() {
        assertEquals(
            SenderBadgeKind.SECURITY,
            classifySenderBadge(item(sender = "Google <no-reply@accounts.google.com>", subject = "Security alert", category = MailCategory.UPDATES)),
        )
        assertEquals(
            SenderBadgeKind.SECURITY,
            classifySenderBadge(item(subject = "Your 2FA verification code")),
        )
        assertEquals(
            SenderBadgeKind.PACKAGE,
            classifySenderBadge(item(sender = "UPS <pkginfo@ups.com>", subject = "Delivery scheduled", category = MailCategory.UPDATES)),
        )
        assertEquals(
            SenderBadgeKind.PACKAGE,
            classifySenderBadge(item(subject = "Your order #4821 has shipped")),
        )
        assertEquals(
            SenderBadgeKind.PROMO,
            classifySenderBadge(item(sender = "Store <hello@store.com>", subject = "New collection", category = MailCategory.PROMOTIONS)),
        )
        assertEquals(
            SenderBadgeKind.PROMO,
            classifySenderBadge(item(sender = "Deals <deals@shop.com>", subject = "25% off weekend flash sale")),
        )
        assertEquals(
            SenderBadgeKind.PHOTO,
            classifySenderBadge(item(sender = "Google Photos <noreply@photos.google.com>", subject = "New memories")),
        )
        assertEquals(
            SenderBadgeKind.PHOTO,
            classifySenderBadge(item(subject = "Shared 12 photos from Yosemite")),
        )
        assertEquals(
            SenderBadgeKind.ATTACHMENT,
            classifySenderBadge(item(subject = "Q4 financial model", hasAttachment = true)),
        )
        assertEquals(
            SenderBadgeKind.NONE,
            classifySenderBadge(item(sender = "backups@company.com", subject = "Sales meeting notes")),
        )
        assertEquals(
            SenderBadgeKind.NONE,
            classifySenderBadge(item(sender = "   ", subject = "   ", preview = "   ", hasAttachment = false)),
        )
        assertEquals(
            SenderBadgeKind.ATTACHMENT,
            classifySenderBadge(item(sender = "", subject = "", hasAttachment = true)),
        )
    }

    @Test
    fun `extractDeliveryDateBadge parses expected and arriving formats and ignores non delivery emails`() {
        assertEquals(
            DeliveryDateBadge("Tue", "14"),
            extractDeliveryDateBadge(item(subject = "Expected by Tue, Jan 14", category = MailCategory.UPDATES)),
        )
        assertEquals(
            DeliveryDateBadge("Mon", "8"),
            extractDeliveryDateBadge(item(subject = "Your order", preview = "Arriving Mon, Dec 8")),
        )
        assertEquals(
            DeliveryDateBadge("Tue", "14"),
            extractDeliveryDateBadge(item(subject = "Delivery scheduled for Tuesday, January 14th")),
        )
        assertEquals(
            DeliveryDateBadge("Fri", "20"),
            extractDeliveryDateBadge(item(subject = "Shipment arriving Fri, 20 Dec")),
        )
        assertEquals(
            DeliveryDateBadge("Thu", "4"),
            extractDeliveryDateBadge(item(subject = "Order #1234", preview = "Placed Mon, Dec 1. Arriving Thu, Dec 4.")),
        )
        assertEquals(
            DeliveryDateBadge("Wed", "14"),
            extractDeliveryDateBadge(item(subject = "Shipment expected by 2026-01-14")),
        )
        assertNull(
            extractDeliveryDateBadge(item(sender = "", subject = "", preview = "", category = MailCategory.UPDATES)),
        )
        assertNull(
            extractDeliveryDateBadge(item(subject = "Order #123456", preview = "Expected in 2/3 days · ETA 12-08 · Total 14.99", category = MailCategory.UPDATES)),
        )
        assertNull(
            extractDeliveryDateBadge(item(subject = "Delivery may take 2 days", preview = "Tracking #987654", category = MailCategory.UPDATES)),
        )
        assertNull(
            extractDeliveryDateBadge(item(subject = "Team lunch on Tue, Jan 14", category = MailCategory.PRIMARY)),
        )
        assertNull(
            extractDeliveryDateBadge(item(subject = "Security alert: new sign-in on Mon, Dec 8", category = MailCategory.UPDATES)),
        )
        assertNull(
            extractDeliveryDateBadge(item(subject = "Delivery expected by Tue, Feb 31", category = MailCategory.UPDATES)),
        )
    }

    @Test
    fun `groupMessagesByTime buckets messages preserves order omits empty sections and respects zone`() {
        val zone = ZoneId.of("America/Los_Angeles")
        val now = ZonedDateTime.of(2026, 12, 3, 20, 30, 0, 0, zone).toInstant().toEpochMilli()
        fun at(year: Int, month: Int, day: Int, hour: Int, min: Int = 0) =
            ZonedDateTime.of(year, month, day, hour, min, 0, 0, zone).toInstant().toEpochMilli()

        val eveningBoundary = item(id = "e0", sentAtEpochMillis = at(2026, 12, 3, 17, 0))
        val evening1 = item(id = "e1", sentAtEpochMillis = at(2026, 12, 3, 19, 45))
        val evening2 = item(id = "e2", sentAtEpochMillis = at(2026, 12, 3, 17, 15))
        val afternoonStart = item(id = "a0", sentAtEpochMillis = at(2026, 12, 3, 12, 0))
        val afternoonEnd = item(id = "a1", sentAtEpochMillis = at(2026, 12, 3, 16, 59))
        val morningEnd = item(id = "m1", sentAtEpochMillis = at(2026, 12, 3, 11, 59))
        val yesterday = item(id = "y1", sentAtEpochMillis = at(2026, 12, 2, 23, 59))
        val twoDaysAgo = item(id = "w1", sentAtEpochMillis = at(2026, 12, 1, 0, 0))
        val sixDaysAgo = item(id = "w2", sentAtEpochMillis = at(2026, 11, 27, 0, 0))
        val sevenDaysAgo = item(id = "o1", sentAtEpochMillis = at(2026, 11, 26, 23, 59))
        val nullTime = item(id = "o2", sentAtEpochMillis = null)

        val groups = groupMessagesByTime(
            messages = listOf(
                evening1,
                evening2,
                eveningBoundary,
                afternoonEnd,
                afternoonStart,
                morningEnd,
                yesterday,
                twoDaysAgo,
                sixDaysAgo,
                sevenDaysAgo,
                nullTime,
            ),
            nowEpochMillis = now,
            zoneId = zone,
        )

        assertEquals(
            listOf(
                TimeSectionGroup("This evening", listOf(evening1, evening2, eveningBoundary)),
                TimeSectionGroup("Afternoon", listOf(afternoonEnd, afternoonStart)),
                TimeSectionGroup("Earlier today", listOf(morningEnd)),
                TimeSectionGroup("Yesterday", listOf(yesterday)),
                TimeSectionGroup("This week", listOf(twoDaysAgo, sixDaysAgo)),
                TimeSectionGroup("Older", listOf(sevenDaysAgo, nullTime)),
            ),
            groups,
        )
        assertEquals(emptyList<TimeSectionGroup>(), groupMessagesByTime(emptyList(), nowEpochMillis = now, zoneId = zone))
    }
}
