package com.glassmail.core.imap

import com.glassmail.domain.mail.MailAccount
import com.glassmail.domain.mail.MailSender
import com.glassmail.domain.mail.OutgoingMail
import com.sun.mail.smtp.SMTPSendFailedException
import javax.mail.SendFailedException
import com.glassmail.domain.mail.SendMailError
import com.glassmail.domain.mail.SendMailResult
import com.glassmail.domain.mail.validateAddresses
import com.glassmail.domain.mail.estimatedOutgoingMessageBytes
import java.util.Properties
import java.io.ByteArrayOutputStream
import javax.mail.Message
import javax.mail.AuthenticationFailedException
import javax.mail.MessagingException
import javax.mail.Session
import javax.mail.Transport
import javax.mail.Multipart
import javax.activation.DataHandler
import javax.mail.internet.AddressException
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeMessage
import javax.mail.internet.MimeBodyPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

interface SmtpCredentialProvider {
    suspend fun <T> withCredential(accountId: String, block: suspend (CharArray) -> T): T?
}

class GmailSmtpMailSender(
    private val credentialProvider: SmtpCredentialProvider,
    private val imapClient: GmailImapClient? = null,
    private val host: String = "smtp.gmail.com",
    private val port: Int = 587,
    private val smtpSubmitOverride: (suspend (host: String, port: Int, email: String, password: CharArray, rawMessage: ByteArray) -> Unit)? = null,
) : MailSender {
    override suspend fun send(account: MailAccount, mail: OutgoingMail): SendMailResult {
        if (mail.accountId != account.accountId || mail.from != account.email || !validateAddresses(mail.to + mail.cc + mail.bcc)) {
            return SendMailResult.Failed(SendMailError.InvalidMessage)
        }
        var smtpAccepted = false
        return try {
            credentialProvider.withCredential(account.accountId) { password ->
                withContext(Dispatchers.IO) {
                    coroutineContext.ensureActive()
                    val properties = smtpProperties(host, port, TIMEOUT_MILLIS)
                    val session = Session.getInstance(properties)
                    if (estimatedOutgoingMessageBytes(mail) > MAX_ESTIMATED_MESSAGE_BYTES) {
                        return@withContext SendMailResult.Failed(SendMailError.InvalidMessage)
                    }
                    val message = createMimeMessage(session, mail)
                    message.saveChanges()
                    val rawMessage = ByteArrayOutputStream().use { output ->
                        message.writeTo(output)
                        output.toByteArray()
                    }
                    if (smtpSubmitOverride != null) {
                        smtpSubmitOverride.invoke(host, port, account.email, password, rawMessage)
                        smtpAccepted = true
                    } else {
                        val transport = session.getTransport("smtp")
                        try {
                            transport.connect(host, port, account.email, String(password))
                            try {
                                transport.sendMessage(message, message.allRecipients)
                                smtpAccepted = true
                            } catch (error: SendFailedException) {
                                throw error // the server answered with a definite rejection
                            } catch (error: MessagingException) {
                                // An I/O failure after the DATA phase may have started leaves the outcome unknown.
                                if (error.hasIoCause()) return@withContext SendMailResult.Uncertain
                                throw error
                            }
                        } finally {
                            // A failing QUIT must never turn an accepted message into a failure (duplicate on retry).
                            runCatching { transport.close() }
                        }
                    }
                    // SMTP has accepted the message at this point. Filing is best-effort.
                    if (imapClient != null) {
                        withContext(kotlinx.coroutines.NonCancellable) {
                            fileAcceptedSmtpMessage(
                                host,
                                deleteDraft = { imapClient.deleteRemoteDraft(account.email, password, mail.operationId) },
                                appendSent = { imapClient.appendSent(account.email, password, rawMessage) },
                            )
                        }
                    }
                    SendMailResult.Sent
                }
            } ?: SendMailResult.Failed(SendMailError.Authentication)
        } catch (error: CancellationException) {
            if (smtpAccepted) SendMailResult.Sent else throw error
        } catch (_: AddressException) {
            SendMailResult.Failed(SendMailError.InvalidMessage)
        } catch (_: AuthenticationFailedException) {
            SendMailResult.Failed(SendMailError.Authentication)
        } catch (error: SendFailedException) {
            SendMailResult.Failed(
                if (error is SMTPSendFailedException && error.returnCode in 400..499) SendMailError.Network else SendMailError.Protocol,
            )
        } catch (_: MessagingException) {
            SendMailResult.Failed(SendMailError.Network)
        } catch (_: IllegalArgumentException) {
            SendMailResult.Failed(SendMailError.InvalidMessage)
        } catch (_: java.io.IOException) {
            // Raised while encoding (for example an unreadable attachment), before anything reached the server.
            SendMailResult.Failed(SendMailError.Attachment)
        }
    }

    private companion object {
        const val TIMEOUT_MILLIS = 30_000
        const val MAX_ESTIMATED_MESSAGE_BYTES = 24L * 1024 * 1024

    }
}

internal fun smtpProperties(host: String, port: Int, timeoutMillis: Int = 30_000): Properties = Properties().apply {
    put("mail.smtp.host", host)
    put("mail.smtp.port", port.toString())
    put("mail.smtp.auth", "true")
    put("mail.smtp.starttls.enable", "true")
    put("mail.smtp.starttls.required", "true")
    put("mail.smtp.ssl.checkserveridentity", "true")
    put("mail.smtp.ssl.protocols", "TLSv1.2 TLSv1.3")
    put("mail.smtp.connectiontimeout", timeoutMillis.toString())
    put("mail.smtp.timeout", timeoutMillis.toString())
    put("mail.smtp.writetimeout", timeoutMillis.toString())
}

/** Gmail SMTP already files Sent mail; other configurable SMTP hosts still need APPEND. */
internal suspend fun fileAcceptedSmtpMessage(
    host: String,
    deleteDraft: suspend () -> Unit,
    appendSent: suspend () -> Unit,
) {
    runCatching { deleteDraft() }
    val normalizedHost = host.trimEnd('.').lowercase(java.util.Locale.ROOT)
    val gmailHost = normalizedHost == "gmail.com" || normalizedHost.endsWith(".gmail.com") ||
        normalizedHost == "googlemail.com" || normalizedHost.endsWith(".googlemail.com")
    if (!gmailHost) runCatching { appendSent() }
}

/** Shared RFC 822 encoder for SMTP submission and IMAP draft synchronization. */
object Rfc822MessageEncoder {
    fun encode(mail: OutgoingMail): ByteArray = ByteArrayOutputStream().use { output ->
        val message = createMimeMessage(Session.getInstance(Properties()), mail)
        message.saveChanges()
        message.writeTo(output)
        output.toByteArray()
    }
}

private val HEADER_CONTROL_CHARS = Regex("[\\r\\n\\u0000]")

private fun createMimeMessage(session: Session, mail: OutgoingMail): MimeMessage {
    require(!HEADER_CONTROL_CHARS.containsMatchIn(mail.operationId)) { "Invalid operationId" }
    require(!HEADER_CONTROL_CHARS.containsMatchIn(mail.from)) { "Invalid from" }
    mail.to.forEach { require(!HEADER_CONTROL_CHARS.containsMatchIn(it)) { "Invalid to" } }
    mail.cc.forEach { require(!HEADER_CONTROL_CHARS.containsMatchIn(it)) { "Invalid cc" } }
    mail.bcc.forEach { require(!HEADER_CONTROL_CHARS.containsMatchIn(it)) { "Invalid bcc" } }
    require(!HEADER_CONTROL_CHARS.containsMatchIn(mail.subject)) { "Invalid subject" }
    mail.inReplyTo?.let { require(!HEADER_CONTROL_CHARS.containsMatchIn(it)) { "Invalid inReplyTo" } }
    mail.references.forEach { require(!HEADER_CONTROL_CHARS.containsMatchIn(it)) { "Invalid reference" } }
    return object : MimeMessage(session) {
        // saveChanges() would otherwise replace the stable id that remote draft replace/delete searches for.
        override fun updateMessageID() {
            setHeader("Message-ID", "<${mail.operationId}@glassmail.local>")
        }
    }.apply {
        sentDate = java.util.Date()
        setFrom(InternetAddress(mail.from, true))
        if (mail.to.isNotEmpty()) setRecipients(Message.RecipientType.TO, mail.to.map(::InternetAddress).toTypedArray())
        if (mail.cc.isNotEmpty()) setRecipients(Message.RecipientType.CC, mail.cc.map(::InternetAddress).toTypedArray())
        if (mail.bcc.isNotEmpty()) setRecipients(Message.RecipientType.BCC, mail.bcc.map(::InternetAddress).toTypedArray())
        subject = mail.subject
        if (mail.attachments.isEmpty()) {
            setText(mail.body, Charsets.UTF_8.name())
        } else {
            val body = MimeBodyPart().apply { setText(mail.body, Charsets.UTF_8.name()) }
            val multipart: Multipart = javax.mail.internet.MimeMultipart().apply { addBodyPart(body) }
            mail.attachments.forEach { attachment ->
                val part = MimeBodyPart()
                val safeMimeType = attachment.mimeType.takeIf { it.isNotBlank() && !HEADER_CONTROL_CHARS.containsMatchIn(it) }
                    ?: "application/octet-stream"
                part.dataHandler = DataHandler(object : javax.activation.DataSource {
                    override fun getInputStream() = attachment.openStream()
                    override fun getOutputStream() = throw UnsupportedOperationException("read-only attachment")
                    override fun getContentType() = safeMimeType
                    override fun getName() = attachment.fileName
                })
                part.fileName = attachment.fileName.replace(HEADER_CONTROL_CHARS, "_")
                multipart.addBodyPart(part)
            }
            setContent(multipart)
        }
        mail.inReplyTo?.let { setHeader("In-Reply-To", it) }
        if (mail.references.isNotEmpty()) setHeader("References", mail.references.joinToString(" "))
        setHeader("Message-ID", "<${mail.operationId}@glassmail.local>")
    }
}

internal fun MessagingException.hasIoCause(): Boolean =
    generateSequence<Throwable>(this) { it.cause ?: (it as? MessagingException)?.nextException }
        .any { it is java.io.IOException }
