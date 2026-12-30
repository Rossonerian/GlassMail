package com.glassmail.domain.mail

import java.util.Locale
import java.io.InputStream

data class OutgoingMail(
    val operationId: String,
    val accountId: String,
    val from: String,
    val to: List<String>,
    val cc: List<String> = emptyList(),
    val bcc: List<String> = emptyList(),
    val subject: String,
    val body: String,
    val inReplyTo: String? = null,
    val references: List<String> = emptyList(),
    val attachments: List<OutgoingAttachment> = emptyList(),
)

data class OutgoingAttachment(
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val openStream: () -> InputStream,
)

sealed interface SendMailResult {
    data object Sent : SendMailResult
    data class Failed(val error: SendMailError) : SendMailResult

    /** The connection failed after the message may have been accepted; retrying could duplicate it. */
    data object Uncertain : SendMailResult
}

sealed interface SendMailError {
    data object Authentication : SendMailError
    data object Network : SendMailError
    data object Protocol : SendMailError
    data object InvalidMessage : SendMailError
    data object Attachment : SendMailError
}

interface MailSender {
    suspend fun send(account: MailAccount, mail: OutgoingMail): SendMailResult
}

interface DraftRepository {
    fun observeDrafts(accountId: String): kotlinx.coroutines.flow.Flow<List<MailDraft>>
    fun observeDraft(draftId: String): kotlinx.coroutines.flow.Flow<MailDraft?>
    suspend fun saveDraft(draft: MailDraft)
    suspend fun deleteDraft(draftId: String)
}

data class MailDraft(
    val draftId: String,
    val accountId: String,
    val to: List<String> = emptyList(),
    val cc: List<String> = emptyList(),
    val bcc: List<String> = emptyList(),
    val subject: String = "",
    val body: String = "",
    val inReplyTo: String? = null,
    val references: List<String> = emptyList(),
    val status: DraftStatus = DraftStatus.DRAFT,
    val updatedAtEpochMillis: Long = 0,
    val attachments: List<DraftAttachment> = emptyList(),
)

data class DraftAttachment(
    val uri: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
)

fun MailDraft.isBlankContent(): Boolean =
    to.all(String::isBlank) &&
        cc.all(String::isBlank) &&
        bcc.all(String::isBlank) &&
        subject.isBlank() &&
        body.isBlank() &&
        attachments.isEmpty()

fun sanitizeAttachmentName(raw: String): String = raw.substringAfterLast('/').substringAfterLast('\\')
    .replace(Regex("[^\\p{L}\\p{N}._ -]"), "_").trimStart('.', ' ').take(120).ifBlank { "attachment" }

fun estimatedOutgoingMessageBytes(mail: OutgoingMail): Long = mail.body.toByteArray(Charsets.UTF_8).size.toLong() +
    (mail.attachments.sumOf { it.sizeBytes.coerceAtLeast(0) } * 4 / 3) + mail.attachments.size * 1024L + 16_384

enum class DraftStatus { DRAFT, QUEUED, SENDING, SENT, FAILED, UNCERTAIN }

fun normalizeAddresses(raw: String): List<String> = raw.split(',', ';', '\n')
    .map(String::trim)
    .filter(String::isNotBlank)
    .distinctBy(String::lowercase)

fun validateAddresses(addresses: List<String>): Boolean = addresses.isNotEmpty() && addresses.all { address ->
    address.length <= 254 && address.count { it == '@' } == 1 &&
        address.substringBefore('@').isNotBlank() && address.substringAfter('@').contains('.') &&
        address.none { it.isWhitespace() || it == '\r' || it == '\n' }
}

fun replySubject(subject: String): String = if (subject.trim().lowercase(Locale.ROOT).startsWith("re:")) subject else "Re: $subject"

/** The bare address from either `name@host` or `Name <name@host>`. */
fun emailAddress(raw: String): String =
    raw.substringAfterLast('<', missingDelimiterValue = raw).substringBefore('>').trim()

/** Replies go to Reply-To, then the sender. A reply to your own message goes to the people you wrote to. */
fun replyRecipients(message: MailMessage, ownAddress: String): List<String> {
    val sender = emailAddress(message.sender)
    val recipients = if (sender.equals(ownAddress, ignoreCase = true)) message.to else message.replyTo.ifEmpty { listOf(sender) }
    return recipients.withoutOwn(ownAddress)
}

fun replyAllRecipients(message: ReceivedMailHeaders, ownAddress: String): List<String> =
    (message.replyTo + message.to + message.cc).withoutOwn(ownAddress)

private fun List<String>.withoutOwn(ownAddress: String): List<String> = map(::emailAddress)
    .filter { it.isNotBlank() && !it.equals(ownAddress, ignoreCase = true) }
    .distinctBy(String::lowercase)

data class ReceivedMailHeaders(
    val replyTo: List<String> = emptyList(),
    val to: List<String> = emptyList(),
    val cc: List<String> = emptyList(),
    val messageId: String? = null,
    val references: List<String> = emptyList(),
)

fun forwardSubject(subject: String): String = if (subject.trim().lowercase(Locale.ROOT).startsWith("fwd:")) subject else "Fwd: $subject"

fun referencesForReply(messageId: String?, references: List<String>): List<String> =
    (references + listOfNotNull(messageId)).distinct()
