package com.glassmail.app

import com.glassmail.domain.mail.MailCategory
import com.glassmail.domain.mail.MailListItem
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

data class PromotionsSummary(
    val unreadCount: Int,
    val totalCount: Int,
    val latestSender: String,
    val latestSubject: String,
    val latestPreview: String,
)

enum class SenderBadgeKind {
    NONE,
    PHOTO,
    PACKAGE,
    SECURITY,
    PROMO,
    ATTACHMENT,
}

data class DeliveryDateBadge(
    val dayOfWeek: String,
    val dayOfMonth: String,
)

enum class TimeSectionBucket(val label: String) {
    THIS_EVENING("This evening"),
    AFTERNOON("Afternoon"),
    EARLIER_TODAY("Earlier today"),
    YESTERDAY("Yesterday"),
    THIS_WEEK("This week"),
    OLDER("Older"),
}

data class TimeSectionGroup(
    val label: String,
    val messages: List<MailListItem>,
)

private val SECURITY_SUBJECT_REGEX = Regex(
    """\b(security|verify|verification|two-factor|2fa|one-time|otp|passcode|password|sign-in|signin|sign in|login alert|new login|suspicious|unauthorized|account alert|recovery code|passkey|authenticator)\b""",
    RegexOption.IGNORE_CASE,
)

private val SECURITY_SENDER_REGEX = Regex(
    """\b(security|verify|verification|account-security|accounts\.google\.com|auth)\b|security@|no-?reply@accounts\.""",
    RegexOption.IGNORE_CASE,
)

private val PACKAGE_SUBJECT_REGEX = Regex(
    """\b(shipped|shipment|out for delivery|arriving|expected by|delivered|delivery|tracking|package|parcel|dispatched|your order|order\s*#\s*\w+|in transit|ready for pickup)\b""",
    RegexOption.IGNORE_CASE,
)

private val PACKAGE_SENDER_REGEX = Regex(
    """\b(ups|fedex|usps|dhl|shipment|tracking|delivery|parcel)\b|ship-confirm@""",
    RegexOption.IGNORE_CASE,
)

private val PROMO_SUBJECT_REGEX = Regex(
    """\b(\d+%\s*off|percent off|flash sale|promo code|coupon|clearance|limited time offer|special offer|black friday|cyber monday|deals)\b""",
    RegexOption.IGNORE_CASE,
)

private val PROMO_SENDER_REGEX = Regex(
    """\b(deals|promo|promotions|offers|newsletter|marketing|discounts)\b""",
    RegexOption.IGNORE_CASE,
)

private val PHOTO_REGEX = Regex(
    """\b(photo|photos|album|picture|pictures|memories|snapshot|selfie|gallery|instagram|flickr)\b|photos\.google\.com""",
    RegexOption.IGNORE_CASE,
)

fun classifySenderBadge(row: MailListItem): SenderBadgeKind {
    val subject = row.subject
    val sender = row.sender

    if (SECURITY_SUBJECT_REGEX.containsMatchIn(subject) || SECURITY_SENDER_REGEX.containsMatchIn(sender)) {
        return SenderBadgeKind.SECURITY
    }
    if (PACKAGE_SUBJECT_REGEX.containsMatchIn(subject) || PACKAGE_SENDER_REGEX.containsMatchIn(sender)) {
        return SenderBadgeKind.PACKAGE
    }
    if (
        row.category == MailCategory.PROMOTIONS ||
        PROMO_SUBJECT_REGEX.containsMatchIn(subject) ||
        PROMO_SENDER_REGEX.containsMatchIn(sender)
    ) {
        return SenderBadgeKind.PROMO
    }
    if (PHOTO_REGEX.containsMatchIn(subject) || PHOTO_REGEX.containsMatchIn(sender)) {
        return SenderBadgeKind.PHOTO
    }
    if (row.hasAttachment) {
        return SenderBadgeKind.ATTACHMENT
    }
    return SenderBadgeKind.NONE
}

private const val WEEKDAY_PATTERN =
    """(Mon(?:day)?|Tue(?:s(?:day)?)?|Wed(?:nesday)?|Thu(?:r(?:s(?:day)?)?)?|Fri(?:day)?|Sat(?:urday)?|Sun(?:day)?)"""
private const val MONTH_PATTERN =
    """(Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:t(?:ember)?)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)"""
private const val DELIVERY_CUE_PREFIX =
    """(?:expected|arriving|arrives|arrive|delivery|deliver|delivered|estimated|scheduled|eta|ships?|shipping)\s*(?:by|on|for|:)?\s*"""

private val DELIVERY_CONTEXT_REGEX = Regex(
    """\b(order|orders|delivery|deliver|delivered|delivering|shipment|shipped|shipping|arriving|arrives|arrival|expected|package|parcel|tracking|dispatch|dispatched|courier|eta)\b""",
    RegexOption.IGNORE_CASE,
)

private val CUE_WEEKDAY_MONTH_DAY_REGEX = Regex(
    """\b$DELIVERY_CUE_PREFIX$WEEKDAY_PATTERN[,\s]+$MONTH_PATTERN\s+(\d{1,2})(?:st|nd|rd|th)?\b""",
    RegexOption.IGNORE_CASE,
)

private val CUE_WEEKDAY_DAY_MONTH_REGEX = Regex(
    """\b$DELIVERY_CUE_PREFIX$WEEKDAY_PATTERN[,\s]+(\d{1,2})(?:st|nd|rd|th)?\s+$MONTH_PATTERN\b""",
    RegexOption.IGNORE_CASE,
)

private val WEEKDAY_MONTH_DAY_REGEX = Regex(
    """\b$WEEKDAY_PATTERN[,\s]+$MONTH_PATTERN\s+(\d{1,2})(?:st|nd|rd|th)?\b""",
    RegexOption.IGNORE_CASE,
)

private val WEEKDAY_DAY_MONTH_REGEX = Regex(
    """\b$WEEKDAY_PATTERN[,\s]+(\d{1,2})(?:st|nd|rd|th)?\s+$MONTH_PATTERN\b""",
    RegexOption.IGNORE_CASE,
)

private val CUE_MONTH_DAY_REGEX = Regex(
    """\b$DELIVERY_CUE_PREFIX$MONTH_PATTERN\s+(\d{1,2})(?:st|nd|rd|th)?(?:\s*,\s*(\d{4}))?\b""",
    RegexOption.IGNORE_CASE,
)

private val CUE_ISO_DATE_REGEX = Regex(
    """\b$DELIVERY_CUE_PREFIX(\d{4})-(\d{2})-(\d{2})\b""",
    RegexOption.IGNORE_CASE,
)

fun extractDeliveryDateBadge(row: MailListItem): DeliveryDateBadge? {
    val combined = "${row.subject}\n${row.preview}"
    val mentionsDelivery = DELIVERY_CONTEXT_REGEX.containsMatchIn(combined)
    val isUpdatesWithoutSecurity = row.category == MailCategory.UPDATES &&
        !SECURITY_SUBJECT_REGEX.containsMatchIn(row.subject)
    if (!mentionsDelivery && !isUpdatesWithoutSecurity) return null

    val texts = listOf(row.subject, row.preview)
    for (text in texts) {
        extractCueDate(text, row.sentAtEpochMillis)?.let { return it }
    }
    for (text in texts) {
        extractGeneralWeekdayDate(text)?.let { return it }
    }
    return null
}

private fun extractCueDate(text: String, sentAtEpochMillis: Long?): DeliveryDateBadge? {
    CUE_WEEKDAY_MONTH_DAY_REGEX.find(text)?.let { match ->
        buildWeekdayBadge(
            weekdayToken = match.groupValues[1],
            monthToken = match.groupValues[2],
            dayToken = match.groupValues[3],
        )?.let { return it }
    }
    CUE_WEEKDAY_DAY_MONTH_REGEX.find(text)?.let { match ->
        buildWeekdayBadge(
            weekdayToken = match.groupValues[1],
            monthToken = match.groupValues[3],
            dayToken = match.groupValues[2],
        )?.let { return it }
    }
    CUE_MONTH_DAY_REGEX.find(text)?.let { match ->
        val month = parseMonth(match.groupValues[1]) ?: return@let
        val day = match.groupValues[2].toIntOrNull() ?: return@let
        val explicitYear = match.groupValues[3].toIntOrNull()
        val date = resolveLocalDate(month, day, explicitYear, sentAtEpochMillis) ?: return@let
        return DeliveryDateBadge(
            dayOfWeek = shortDayOfWeek(date.dayOfWeek),
            dayOfMonth = date.dayOfMonth.toString(),
        )
    }
    CUE_ISO_DATE_REGEX.find(text)?.let { match ->
        val year = match.groupValues[1].toIntOrNull() ?: return@let
        val month = match.groupValues[2].toIntOrNull() ?: return@let
        val day = match.groupValues[3].toIntOrNull() ?: return@let
        val date = runCatching { LocalDate.of(year, month, day) }.getOrNull() ?: return@let
        return DeliveryDateBadge(
            dayOfWeek = shortDayOfWeek(date.dayOfWeek),
            dayOfMonth = date.dayOfMonth.toString(),
        )
    }
    return null
}

private fun extractGeneralWeekdayDate(text: String): DeliveryDateBadge? {
    WEEKDAY_MONTH_DAY_REGEX.find(text)?.let { match ->
        buildWeekdayBadge(
            weekdayToken = match.groupValues[1],
            monthToken = match.groupValues[2],
            dayToken = match.groupValues[3],
        )?.let { return it }
    }
    WEEKDAY_DAY_MONTH_REGEX.find(text)?.let { match ->
        buildWeekdayBadge(
            weekdayToken = match.groupValues[1],
            monthToken = match.groupValues[3],
            dayToken = match.groupValues[2],
        )?.let { return it }
    }
    return null
}

private fun buildWeekdayBadge(
    weekdayToken: String,
    monthToken: String,
    dayToken: String,
): DeliveryDateBadge? {
    val dayOfWeek = parseDayOfWeek(weekdayToken) ?: return null
    val month = parseMonth(monthToken) ?: return null
    val day = dayToken.toIntOrNull() ?: return null
    if (day !in 1..month.maxLength()) return null
    return DeliveryDateBadge(
        dayOfWeek = shortDayOfWeek(dayOfWeek),
        dayOfMonth = day.toString(),
    )
}

private fun resolveLocalDate(
    month: Month,
    day: Int,
    explicitYear: Int?,
    sentAtEpochMillis: Long?,
): LocalDate? {
    if (explicitYear != null) {
        return runCatching { LocalDate.of(explicitYear, month, day) }.getOrNull()
    }
    val referenceDate = Instant.ofEpochMilli(sentAtEpochMillis ?: System.currentTimeMillis())
        .atZone(ZoneId.systemDefault())
        .toLocalDate()
    val candidate = runCatching { LocalDate.of(referenceDate.year, month, day) }.getOrNull()
    return if (candidate != null && !candidate.isBefore(referenceDate.minusMonths(6))) {
        candidate
    } else {
        runCatching { LocalDate.of(referenceDate.year + 1, month, day) }.getOrNull() ?: candidate
    }
}

private fun parseDayOfWeek(token: String): DayOfWeek? = when (token.lowercase(Locale.US)) {
    "mon", "monday" -> DayOfWeek.MONDAY
    "tue", "tues", "tuesday" -> DayOfWeek.TUESDAY
    "wed", "wednesday" -> DayOfWeek.WEDNESDAY
    "thu", "thur", "thurs", "thursday" -> DayOfWeek.THURSDAY
    "fri", "friday" -> DayOfWeek.FRIDAY
    "sat", "saturday" -> DayOfWeek.SATURDAY
    "sun", "sunday" -> DayOfWeek.SUNDAY
    else -> null
}

private fun shortDayOfWeek(dayOfWeek: DayOfWeek): String =
    dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.US)

private fun parseMonth(token: String): Month? = when (token.lowercase(Locale.US)) {
    "jan", "january" -> Month.JANUARY
    "feb", "february" -> Month.FEBRUARY
    "mar", "march" -> Month.MARCH
    "apr", "april" -> Month.APRIL
    "may" -> Month.MAY
    "jun", "june" -> Month.JUNE
    "jul", "july" -> Month.JULY
    "aug", "august" -> Month.AUGUST
    "sep", "sept", "september" -> Month.SEPTEMBER
    "oct", "october" -> Month.OCTOBER
    "nov", "november" -> Month.NOVEMBER
    "dec", "december" -> Month.DECEMBER
    else -> null
}

fun groupMessagesByTime(
    messages: List<MailListItem>,
    nowEpochMillis: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): List<TimeSectionGroup> {
    if (messages.isEmpty()) return emptyList()
    val nowZoned = Instant.ofEpochMilli(nowEpochMillis).atZone(zoneId)
    val today = nowZoned.toLocalDate()
    val grouped = LinkedHashMap<TimeSectionBucket, MutableList<MailListItem>>()
    for (message in messages) {
        val bucket = classifyTimeBucket(message.sentAtEpochMillis, today, zoneId)
        grouped.getOrPut(bucket) { mutableListOf() }.add(message)
    }
    return TimeSectionBucket.entries.mapNotNull { bucket ->
        grouped[bucket]?.let { bucketMessages ->
            TimeSectionGroup(label = bucket.label, messages = bucketMessages)
        }
    }
}

private fun classifyTimeBucket(
    sentAtEpochMillis: Long?,
    today: LocalDate,
    zoneId: ZoneId,
): TimeSectionBucket {
    val epochMillis = sentAtEpochMillis ?: return TimeSectionBucket.OLDER
    val messageZoned = Instant.ofEpochMilli(epochMillis).atZone(zoneId)
    val messageDate = messageZoned.toLocalDate()
    val daysAgo = ChronoUnit.DAYS.between(messageDate, today)
    return when {
        daysAgo < 0 -> TimeSectionBucket.THIS_EVENING
        daysAgo == 0L -> when {
            messageZoned.hour >= 17 -> TimeSectionBucket.THIS_EVENING
            messageZoned.hour >= 12 -> TimeSectionBucket.AFTERNOON
            else -> TimeSectionBucket.EARLIER_TODAY
        }
        daysAgo == 1L -> TimeSectionBucket.YESTERDAY
        daysAgo in 2L..6L -> TimeSectionBucket.THIS_WEEK
        else -> TimeSectionBucket.OLDER
    }
}
