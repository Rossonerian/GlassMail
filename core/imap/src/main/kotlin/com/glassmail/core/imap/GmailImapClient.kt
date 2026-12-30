package com.glassmail.core.imap

import com.glassmail.core.model.GmailInboxSnapshot
import com.glassmail.core.model.ImapMailbox
import com.glassmail.core.model.ImapMessageMetadata
import com.glassmail.core.model.ImapSelectedMailbox
import com.glassmail.core.model.ImapStorageQuota
import com.glassmail.core.model.ImapRemoteDraft
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.mail.internet.InternetAddress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

sealed class ImapException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Authentication : ImapException("IMAP authentication failed")
    class Transport(cause: Throwable) : ImapException("IMAP transport failed", cause)
    class Protocol(message: String) : ImapException(message)
    class UidValidityChanged(val expected: Long, val actual: Long) :
        ImapException("INBOX UIDVALIDITY changed from $expected to $actual")
}

data class OlderInboxPage(val snapshot: GmailInboxSnapshot, val hasMoreOlder: Boolean)

class GmailImapClient(
    private val host: String = "imap.gmail.com",
    private val port: Int = 993,
    private val connectTimeoutMillis: Int = 15_000,
    private val readTimeoutMillis: Int = 30_000,
) {
    /** Store an accepted outbound RFC 822 message in the server's special-use Sent mailbox. */
    suspend fun appendSent(email: String, password: CharArray, rawMessage: ByteArray) =
        appendSpecialUse(email, password, rawMessage, "\\Sent", listOf("[Gmail]/Sent Mail", "Sent", "Sent Items"), "\\Seen")

    /** Store the current local draft as a remote IMAP draft. */
    suspend fun appendDraft(email: String, password: CharArray, rawMessage: ByteArray) =
        appendSpecialUse(email, password, rawMessage, "\\Drafts", listOf("[Gmail]/Drafts", "Drafts", "Draft"), "\\Draft")

    suspend fun replaceRemoteDraft(email: String, password: CharArray, draftId: String, rawMessage: ByteArray) =
        withContext(Dispatchers.IO.limitedParallelism(1)) {
            require(draftId.matches(Regex("[A-Za-z0-9._-]{1,128}"))) { "Invalid draft identifier" }
            require(rawMessage.isNotEmpty() && rawMessage.size <= MAX_APPEND_BYTES) { "Draft exceeds IMAP APPEND limit" }
            TlsImapConnection.withConnection(host, port, connectTimeoutMillis, readTimeoutMillis) { connection ->
                val client = ImapCommandClient(connection)
                client.requireGreeting()
                val capabilities = client.capability()
                client.login(email, password)
                val folders = client.listMailboxes()
                val folder = folders.firstOrNull { box -> box.attributes.any { it.equals("\\Drafts", ignoreCase = true) } }?.name
                    ?: listOf("[Gmail]/Drafts", "Drafts", "Draft").firstOrNull { name -> folders.any { it.name.equals(name, true) } }
                    ?: throw ImapException.Protocol("Server did not advertise a Drafts mailbox")
                client.selectMailbox(folder)
                client.replaceDraft(draftId, folder, rawMessage, capabilities)
            }
        }

    suspend fun deleteRemoteDraft(email: String, password: CharArray, draftId: String) =
        withContext(Dispatchers.IO.limitedParallelism(1)) {
            if (!draftId.matches(Regex("[A-Za-z0-9._-]{1,128}"))) return@withContext
            TlsImapConnection.withConnection(host, port, connectTimeoutMillis, readTimeoutMillis) { connection ->
                val client = ImapCommandClient(connection)
                client.requireGreeting()
                val capabilities = client.capability()
                client.login(email, password)
                val folders = client.listMailboxes()
                val folder = folders.firstOrNull { box -> box.attributes.any { it.equals("\\Drafts", ignoreCase = true) } }?.name
                    ?: listOf("[Gmail]/Drafts", "Drafts", "Draft").firstOrNull { name -> folders.any { it.name.equals(name, true) } }
                    ?: return@withConnection
                client.selectMailbox(folder)
                client.deleteDraft(draftId, capabilities)
            }
        }

    suspend fun fetchRemoteDrafts(email: String, password: CharArray, limit: Int = 100): List<ImapRemoteDraft> =
        withContext(Dispatchers.IO.limitedParallelism(1)) {
            require(limit in 1..250)
            TlsImapConnection.withConnection(host, port, connectTimeoutMillis, readTimeoutMillis) { connection ->
                val client = ImapCommandClient(connection)
                client.requireGreeting()
                client.login(email, password)
                val folders = client.listMailboxes()
                val folder = folders.firstOrNull { box -> box.attributes.any { it.equals("\\Drafts", ignoreCase = true) } }?.name
                    ?: listOf("[Gmail]/Drafts", "Drafts", "Draft").firstOrNull { name -> folders.any { it.name.equals(name, true) } }
                    ?: return@withConnection emptyList()
                client.selectMailbox(folder)
                client.fetchDrafts(limit)
            }
        }

    private suspend fun appendSpecialUse(
        email: String,
        password: CharArray,
        rawMessage: ByteArray,
        specialUse: String,
        fallbacks: List<String>,
        flag: String,
    ) = withContext(Dispatchers.IO.limitedParallelism(1)) {
        require(rawMessage.isNotEmpty() && rawMessage.size <= MAX_APPEND_BYTES) { "Message exceeds IMAP APPEND limit" }
        TlsImapConnection.withConnection(host, port, connectTimeoutMillis, readTimeoutMillis) { connection ->
            val client = ImapCommandClient(connection)
            client.requireGreeting()
            client.login(email, password)
            val mailboxes = client.listMailboxes()
            val mailbox = mailboxes.firstOrNull { box -> box.attributes.any { it.equals(specialUse, ignoreCase = true) } }?.name
                ?: fallbacks.firstOrNull { fallback -> mailboxes.any { it.name.equals(fallback, ignoreCase = true) } }
                ?: throw ImapException.Protocol("Server did not advertise a $specialUse mailbox")
            client.append(mailbox, flag, rawMessage)
        }
    }

    suspend fun applyInboxMutations(
        email: String,
        password: CharArray,
        operations: List<ImapMutation>,
        expectedUidValidity: Long?,
    ) {
        if (operations.isEmpty()) return
        withContext(Dispatchers.IO.limitedParallelism(1)) {
            TlsImapConnection.withConnection(host, port, connectTimeoutMillis, readTimeoutMillis) { connection ->
                val client = ImapCommandClient(connection)
                client.requireGreeting()
                client.login(email, password)
                val inbox = client.selectInbox()
                applySelectedInboxMutations(inbox.uidValidity, expectedUidValidity, operations, client::applyMutation)
            }
        }
    }

    /** Resolve the complete Gmail conversation in the server's All Mail namespace. */
    suspend fun applyThreadMutation(email: String, password: CharArray, gmailThreadId: String, type: String) =
        withContext(Dispatchers.IO.limitedParallelism(1)) {
            TlsImapConnection.withConnection(host, port, connectTimeoutMillis, readTimeoutMillis) { connection ->
                val client = ImapCommandClient(connection)
                client.requireGreeting()
                client.login(email, password)
                client.applyThreadMutation(gmailThreadId, type)
            }
        }

    suspend fun fetchLatestInbox(email: String, password: CharArray, limit: Int = 50): GmailInboxSnapshot =
        withContext(Dispatchers.IO.limitedParallelism(1)) {
            coroutineContext.ensureActive()
            TlsImapConnection.withConnection(host, port, connectTimeoutMillis, readTimeoutMillis) { connection ->
                val client = ImapCommandClient(connection)
                client.requireGreeting()
                val capabilities = client.capability()
                client.login(email, password)
                val authenticatedCapabilities = client.capability() + capabilities
                val mailboxes = client.listMailboxes()
                val inbox = client.selectInbox()
                val messages = client.fetchLatestMetadata(
                    limit = limit,
                    messageCount = inbox.messageCount,
                    supportsGmailExtensions = "X-GM-EXT-1" in authenticatedCapabilities,
                )
                GmailInboxSnapshot(
                    capabilities = authenticatedCapabilities,
                    mailboxes = mailboxes,
                    inbox = inbox,
                    messages = messages,
                    requestedThroughUid = (inbox.uidNext - 1).coerceAtLeast(0),
                )
            }
        }

    /**
     * Reads one UID page. A caller persists its highest UID before requesting the next page,
     * so incremental catch-up survives process death.
     */
    suspend fun fetchInboxPage(
        email: String,
        password: CharArray,
        afterUid: Long,
        limit: Int = 200,
    ): GmailInboxSnapshot = withContext(Dispatchers.IO.limitedParallelism(1)) {
        require(limit in 1..250) { "IMAP page limit must be bounded" }
        coroutineContext.ensureActive()
        TlsImapConnection.withConnection(host, port, connectTimeoutMillis, readTimeoutMillis) { connection ->
            val client = ImapCommandClient(connection)
            client.requireGreeting()
            val capabilities = client.capability()
            client.login(email, password)
            val authenticatedCapabilities = client.capability() + capabilities
            val mailboxes = client.listMailboxes()
            val inbox = client.selectInbox()
            val firstUid = (afterUid + 1).coerceAtLeast(1)
            val lastUid = minOf(inbox.uidNext - 1, firstUid + limit - 1)
            val messages = if (lastUid < firstUid) emptyList() else client.fetchMetadata(
                "$firstUid:$lastUid",
                "X-GM-EXT-1" in authenticatedCapabilities,
            )
            GmailInboxSnapshot(
                capabilities = authenticatedCapabilities,
                mailboxes = mailboxes,
                inbox = inbox,
                messages = messages,
                requestedThroughUid = lastUid.coerceAtLeast(0),
            )
        }
    }

    /** Flags, labels and fallback dates in commands covering at most 500 UIDs; no bodies. */
    suspend fun fetchFlagsAndLabels(
        email: String,
        password: CharArray,
        uidRanges: List<LongRange>,
        expectedUidValidity: Long,
    ): List<ImapMessageMetadata> = withContext(Dispatchers.IO.limitedParallelism(1)) {
        require(uidRanges.all { !it.isEmpty() && it.first > 0 })
        TlsImapConnection.withConnection(host, port, connectTimeoutMillis, readTimeoutMillis) { connection ->
            val client = ImapCommandClient(connection)
            client.requireGreeting()
            client.login(email, password)
            val capabilities = client.capability()
            client.selectInbox(expectedUidValidity)
            val fields = if ("X-GM-EXT-1" in capabilities) "FLAGS X-GM-LABELS INTERNALDATE" else "FLAGS INTERNALDATE"
            buildList {
                uidRanges.asSequence().flatMap { it.asSequence() }.chunked(500).forEach { uids ->
                    coroutineContext.ensureActive()
                    addAll(client.fetchFlagsAndLabels(uids.joinToString(","), fields))
                }
            }
        }
    }

    /** Search actual UIDs so a sparse mailbox still returns a full older page. */
    suspend fun fetchOlderInbox(
        email: String,
        password: CharArray,
        beforeUid: Long,
        expectedUidValidity: Long,
        limit: Int = 50,
    ): OlderInboxPage = withContext(Dispatchers.IO.limitedParallelism(1)) {
        require(beforeUid > 1 && limit in 1..200)
        TlsImapConnection.withConnection(host, port, connectTimeoutMillis, readTimeoutMillis) { connection ->
            val client = ImapCommandClient(connection)
            client.requireGreeting()
            client.login(email, password)
            val capabilities = client.capability()
            val inbox = client.selectInbox(expectedUidValidity)
            val uids = client.searchOlderUids(beforeUid)
            val selected = uids.takeLast(limit)
            coroutineContext.ensureActive()
            val messages = if (selected.isEmpty()) emptyList() else client.fetchMetadata(
                selected.joinToString(","), "X-GM-EXT-1" in capabilities,
            ).filter { it.uid in selected }
            // If messages vanished between SEARCH and FETCH, allow retry rather than
            // falsely declaring older history exhausted.
            OlderInboxPage(
                GmailInboxSnapshot(capabilities, client.listMailboxes(), inbox, messages),
                hasMoreOlder = uids.size > selected.size || messages.size < selected.size,
            )
        }
    }

    suspend fun fetchAttachment(
        email: String,
        password: CharArray,
        mailbox: String,
        uid: Long,
        partId: String,
        expectedUidValidity: Long? = null,
    ): ByteArray =
        withContext(Dispatchers.IO.limitedParallelism(1)) {
            require(uid > 0 && partId.matches(Regex("[0-9.]+"))) { "Invalid attachment reference" }
            TlsImapConnection.withConnection(host, port, connectTimeoutMillis, readTimeoutMillis) { connection ->
                val client = ImapCommandClient(connection)
                client.requireGreeting()
                client.login(email, password)
                client.selectMailbox(mailbox, expectedUidValidity)
                client.fetchBodyPart(uid, partId)
            }
        }

    suspend fun fetchMessageBody(
        email: String,
        password: CharArray,
        mailbox: String,
        uid: Long,
        expectedUidValidity: Long? = null,
    ): ParsedMessageBody = withContext(Dispatchers.IO.limitedParallelism(1)) {
        require(uid > 0) { "Invalid message UID" }
        TlsImapConnection.withConnection(host, port, connectTimeoutMillis, readTimeoutMillis) { connection ->
            val client = ImapCommandClient(connection)
            client.requireGreeting()
            client.login(email, password)
            client.selectMailbox(mailbox, expectedUidValidity)
            client.fetchMessageBody(uid)
        }
    }

    /** Signs in and changes nothing; used to check a new App Password before it replaces the stored one. */
    suspend fun verifyLogin(email: String, password: CharArray) =
        withContext(Dispatchers.IO.limitedParallelism(1)) {
            TlsImapConnection.withConnection(host, port, connectTimeoutMillis, readTimeoutMillis) { connection ->
                val client = ImapCommandClient(connection)
                client.requireGreeting()
                client.login(email, password)
            }
        }

    suspend fun fetchStorageQuota(email: String, password: CharArray): ImapStorageQuota? =
        withContext(Dispatchers.IO.limitedParallelism(1)) {
            TlsImapConnection.withConnection(host, port, connectTimeoutMillis, readTimeoutMillis) { connection ->
                val client = ImapCommandClient(connection)
                client.requireGreeting()
                client.login(email, password)
                client.getStorageQuota()
            }
        }

    /** Stay in IMAP IDLE for a bounded interval and return when the server ends it. */
    suspend fun idle(email: String, password: CharArray, onMailboxChanged: suspend () -> Unit) =
        withContext(Dispatchers.IO.limitedParallelism(1)) {
            TlsImapConnection.withConnection(host, port, connectTimeoutMillis, IDLE_WINDOW_MILLIS.toInt() + 60_000) { connection ->
                val client = ImapCommandClient(connection)
                client.requireGreeting()
                client.login(email, password)
                client.selectInbox()
                client.idle(IDLE_WINDOW_MILLIS, onMailboxChanged)
            }
        }
}

data class ImapMutation(
    val uid: Long,
    val type: String,
    val payload: String? = null,
)

/** Called immediately after SELECT, before any UID command is sent on that connection. */
internal fun applySelectedInboxMutations(
    selectedUidValidity: Long,
    expectedUidValidity: Long?,
    operations: List<ImapMutation>,
    apply: (ImapMutation) -> Unit,
) {
    if (expectedUidValidity != null && expectedUidValidity != selectedUidValidity) {
        throw ImapException.UidValidityChanged(expectedUidValidity, selectedUidValidity)
    }
    operations.forEach(apply)
}

internal interface ImapCommandConnection {
    fun readResponse(): ImapResponse
    fun write(command: String)
    fun writeLogin(tag: String, email: String, password: CharArray)
    fun writeLiteral(bytes: ByteArray)
}

private class TlsImapConnection private constructor(private val socket: SSLSocket) : AutoCloseable, ImapCommandConnection {
    private val input = BufferedInputStream(socket.inputStream)
    private val output = BufferedOutputStream(socket.outputStream)

    override fun readResponse(): ImapResponse {
        val literals = mutableListOf<ByteArray>()
        val assembled = StringBuilder()
        var line = readLine()
        while (true) {
            val literalMarker = LITERAL_SUFFIX.find(line)
            if (literalMarker == null) {
                assembled.append(line)
                break
            }
            assembled.append(line.substring(0, literalMarker.range.first))
            val length = literalMarker.groupValues[1].toIntOrNull()
                ?: throw ImapException.Protocol("Invalid IMAP literal length")
            literals += readExactly(length)
            assembled.append(' ').append('\u0000').append('L').append(literals.lastIndex).append('\u0000')
            line = readLine()
        }
        return try {
            ImapResponseParser.parse(assembled.toString(), literals)
        } catch (error: ImapException) {
            throw error
        } catch (_: Exception) {
            throw ImapException.Protocol("Malformed IMAP response")
        }
    }

    override fun write(command: String) {
        require(!command.contains('\r') && !command.contains('\n')) { "Invalid IMAP command" }
        output.write((command + "\r\n").toByteArray(StandardCharsets.UTF_8))
        output.flush()
    }

    override fun writeLogin(tag: String, email: String, password: CharArray) {
        require(email.none { it == '\r' || it == '\n' || it.code < 0x20 }) { "Invalid IMAP credential" }
        val prefix = "$tag LOGIN \"${email.replace("\\", "\\\\").replace("\"", "\\\"")}\" "
        output.write(prefix.toByteArray(StandardCharsets.UTF_8))

        var escapeCount = 0
        for (c in password) {
            require(c != '\r' && c != '\n') { "Invalid IMAP credential" }
            if (c == '\\' || c == '"') {
                escapeCount++
            }
        }

        val escapedPassword = CharArray(password.size + escapeCount + 2)
        escapedPassword[0] = '"'
        var i = 1
        for (c in password) {
            if (c == '\\' || c == '"') {
                escapedPassword[i++] = '\\'
            }
            escapedPassword[i++] = c
        }
        escapedPassword[i] = '"'

        val charBuffer = java.nio.CharBuffer.wrap(escapedPassword)
        val byteBuffer = StandardCharsets.UTF_8.encode(charBuffer)

        try {
            output.write(byteBuffer.array(), byteBuffer.arrayOffset() + byteBuffer.position(), byteBuffer.remaining())
            output.write("\r\n".toByteArray(StandardCharsets.UTF_8))
            output.flush()
        } finally {
            byteBuffer.array().fill(0.toByte())
            escapedPassword.fill('\u0000')
        }
    }

    override fun writeLiteral(bytes: ByteArray) {
        output.write(bytes)
        output.write("\r\n".toByteArray(StandardCharsets.US_ASCII))
        output.flush()
    }

    private fun readLine(): String = readImapLine(input)

    private fun readExactly(length: Int): ByteArray {
        if (length !in 0..MAX_LITERAL_BYTES) throw ImapException.Protocol("IMAP literal exceeds limit")
        val bytes = ByteArray(length)
        var offset = 0
        try {
            while (offset < length) {
                val read = input.read(bytes, offset, length - offset)
                if (read < 0) throw ImapException.Protocol("IMAP server disconnected in literal")
                offset += read
            }
        } catch (error: ImapException) {
            throw error
        } catch (error: IOException) {
            throw ImapException.Transport(error)
        }
        return bytes
    }

    override fun close() = runCatching { socket.close() }.getOrNull().let { }

    companion object {
        // The closing brace is a regex metacharacter too. Android's ICU regex engine
        // rejects an unescaped one during class initialization.
        private val LITERAL_SUFFIX = Regex("\\{(\\d+)\\+?\\}$")
        // Gmail delivers messages up to 25 MiB of content; base64 transfer encoding adds roughly one third.
        private const val MAX_LITERAL_BYTES = 36 * 1024 * 1024

        suspend fun <T> withConnection(
            host: String,
            port: Int,
            connectTimeoutMillis: Int,
            readTimeoutMillis: Int,
            block: suspend (TlsImapConnection) -> T,
        ): T = try {
            val socket = SSLSocketFactory.getDefault().createSocket() as SSLSocket
            socket.use {
                withConnectionCancellation(socket) {
                    // Register before connecting/handshaking: these can also block.
                    initializeSocket(socket, host, port, connectTimeoutMillis, readTimeoutMillis)
                    block(TlsImapConnection(socket))
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: ImapException) {
            throw error
        } catch (error: Exception) {
            coroutineContext.ensureActive()
            throw ImapException.Transport(error)
        }

        private fun initializeSocket(socket: SSLSocket, host: String, port: Int, connectTimeoutMillis: Int, readTimeoutMillis: Int) {
            socket.sslParameters = configureImapTlsParameters(socket.sslParameters, socket.supportedProtocols)
            socket.keepAlive = true
            socket.soTimeout = readTimeoutMillis
            socket.connect(InetSocketAddress(host, port), connectTimeoutMillis)
            socket.startHandshake()
        }
    }
}

internal fun configureImapTlsParameters(params: SSLParameters, supportedProtocols: Array<String>): SSLParameters =
    params.apply {
        endpointIdentificationAlgorithm = "HTTPS"
        protocols = supportedProtocols.filter { it == "TLSv1.2" || it == "TLSv1.3" }.toTypedArray()
    }

internal class ImapCommandClient(private val connection: ImapCommandConnection) {
    private var commandNumber = 1

    fun requireGreeting() {
        val greeting = connection.readResponse() as? ImapResponse.Untagged
            ?: throw ImapException.Protocol("Expected IMAP greeting")
        if (greeting.values.firstOrNull()?.atomValue()?.equals("OK", ignoreCase = true) != true) {
            throw ImapException.Protocol("IMAP server rejected connection")
        }
    }

    fun capability(): Set<String> = execute("CAPABILITY").flatMap { response ->
        (response as? ImapResponse.Untagged)?.values
            ?.takeIf { it.firstOrNull()?.atomValue()?.equals("CAPABILITY", ignoreCase = true) == true }
            ?.drop(1)
            ?.mapNotNull { it.atomValue() }
            .orEmpty()
    }.map { it.uppercase() }.toSet()

    fun login(email: String, password: CharArray) {
        val tag = "G${commandNumber++.toString().padStart(4, '0')}"
        connection.writeLogin(tag, email, password)
        while (true) {
            when (val response = connection.readResponse()) {
                is ImapResponse.Continuation -> throw ImapException.Protocol("Unsupported IMAP continuation")
                is ImapResponse.Untagged -> Unit
                is ImapResponse.Tagged -> if (response.tag == tag) {
                    when (response.status.uppercase()) {
                        "OK" -> return
                        "NO", "BAD" -> if (response.isTemporaryLoginFailure()) {
                            throw ImapException.Transport(IOException("IMAP server temporarily unavailable"))
                        } else {
                            throw ImapException.Authentication()
                        }
                        else -> throw ImapException.Protocol("Unknown IMAP completion status")
                    }
                } else {
                    throw ImapException.Protocol("Unexpected IMAP command tag")
                }
            }
        }
    }

    fun listMailboxes(): List<ImapMailbox> = execute("LIST \"\" \"*\"").mapNotNull { response ->
        val values = (response as? ImapResponse.Untagged)?.values ?: return@mapNotNull null
        if (values.firstOrNull()?.atomValue()?.equals("LIST", ignoreCase = true) != true) return@mapNotNull null
        val attributes = values.getOrNull(1)?.listValue().orEmpty().mapNotNull { it.atomValue() }.toSet()
        val name = values.getOrNull(3)?.atomValue() ?: return@mapNotNull null
        ImapMailbox(name = name, attributes = attributes)
    }

    fun getStorageQuota(): ImapStorageQuota? {
        val responses = execute("GETQUOTAROOT \"INBOX\"")
        val storage = responses.asSequence().filterIsInstance<ImapResponse.Untagged>()
            .mapNotNull { response ->
                val values = response.values
                if (values.firstOrNull()?.atomValue()?.equals("QUOTA", ignoreCase = true) != true) return@mapNotNull null
                values.drop(2).flatMap { it.listValue() }.firstOrNull { it.atomValue()?.equals("STORAGE", ignoreCase = true) == true }
                    ?.let { marker ->
                        val item = values.drop(2).flatMap { it.listValue() }
                        val at = item.indexOf(marker)
                        (item.getOrNull(at + 1)?.atomValue()?.toLongOrNull()) to (item.getOrNull(at + 2)?.atomValue()?.toLongOrNull())
                    }
            }.firstOrNull() ?: return null
        val used = storage.first ?: return null
        val limit = storage.second ?: return null
        if (used < 0 || limit <= 0) return null
        return ImapStorageQuota(used, limit)
    }

    fun replaceDraft(draftId: String, folder: String, rawMessage: ByteArray, capabilities: Set<String>) {
        val oldUids = searchDraftUids(draftId, capabilities)
        append(folder, "\\Draft", rawMessage)
        expungeDraftUids(oldUids)
    }

    fun deleteDraft(draftId: String, capabilities: Set<String>) {
        expungeDraftUids(searchDraftUids(draftId, capabilities))
    }

    private fun searchDraftUids(draftId: String, capabilities: Set<String>): List<Long> {
        val messageId = "<$draftId@glassmail.local>"
        val uids = execute("UID SEARCH HEADER MESSAGE-ID ${quote(messageId)}")
            .searchResponses()
        if (uids.isNotEmpty() && capabilities.none { it.equals("UIDPLUS", ignoreCase = true) }) {
            throw ImapException.Protocol("Server does not support safe draft replacement")
        }
        return uids
    }

    private fun expungeDraftUids(uids: List<Long>) {
        if (uids.isEmpty()) return
        val uidSet = uids.joinToString(",")
        execute("UID STORE $uidSet +FLAGS.SILENT (\\Deleted)")
        execute("UID EXPUNGE $uidSet")
    }

    fun fetchDrafts(limit: Int): List<ImapRemoteDraft> {
        val search = execute("UID SEARCH ALL")
            .searchResponses()
            .takeLast(limit)
        if (search.isEmpty()) return emptyList()
        return execute("UID FETCH ${search.joinToString(",")} (UID INTERNALDATE BODY.PEEK[])")
            .mapNotNull { response ->
                val values = (response as? ImapResponse.Untagged)?.values ?: return@mapNotNull null
                if (values.getOrNull(1)?.atomValue()?.equals("FETCH", true) != true) return@mapNotNull null
                val fields = values.getOrNull(2)?.listValue().orEmpty()
                val uid = fields.attribute("UID")?.atomValue()?.toLongOrNull() ?: return@mapNotNull null
                val raw = fields.attribute("BODY[]")?.bodyBytes() ?: return@mapNotNull null
                parseRemoteDraft(uid, fields.attribute("INTERNALDATE")?.atomValue(), raw)
            }
    }

    suspend fun idle(windowMillis: Long, onMailboxChanged: suspend () -> Unit) {
        val tag = "G${commandNumber++.toString().padStart(4, '0')}"
        connection.write("$tag IDLE")
        if (connection.readResponse() !is ImapResponse.Continuation) throw ImapException.Protocol("Server rejected IMAP IDLE")
        val scheduler = Executors.newSingleThreadScheduledExecutor()
        try {
            scheduler.schedule({ runCatching { connection.write("DONE") } }, windowMillis, TimeUnit.MILLISECONDS)
            while (true) {
                when (val response = connection.readResponse()) {
                    is ImapResponse.Continuation -> Unit
                    is ImapResponse.Untagged -> {
                        val values = response.values
                        if (values.firstOrNull()?.atomValue()?.toLongOrNull() != null &&
                            values.getOrNull(1)?.atomValue()?.uppercase() in setOf("EXISTS", "FETCH", "EXPUNGE")) onMailboxChanged()
                    }
                    is ImapResponse.Tagged -> if (response.tag == tag) {
                        if (response.status.equals("OK", ignoreCase = true)) return
                        throw ImapException.Protocol("Server ended IMAP IDLE with ${response.status}")
                    } else throw ImapException.Protocol("Unexpected IMAP IDLE command tag")
                }
            }
        } finally {
            scheduler.shutdownNow()
        }
    }

    fun append(mailbox: String, flag: String, rawMessage: ByteArray) {
        require(flag == "\\Seen" || flag == "\\Draft")
        val tag = "G${commandNumber++.toString().padStart(4, '0')}"
        connection.write("$tag APPEND ${quote(mailbox)} ($flag) {${rawMessage.size}}")
        when (val response = connection.readResponse()) {
            is ImapResponse.Continuation -> Unit
            is ImapResponse.Tagged -> throw ImapException.Protocol("IMAP APPEND was rejected (${response.status})")
            is ImapResponse.Untagged -> throw ImapException.Protocol("Unexpected response before IMAP APPEND literal")
        }
        connection.writeLiteral(rawMessage)
        while (true) {
            when (val response = connection.readResponse()) {
                is ImapResponse.Continuation -> throw ImapException.Protocol("Unexpected IMAP APPEND continuation")
                is ImapResponse.Untagged -> Unit
                is ImapResponse.Tagged -> if (response.tag == tag) {
                    if (response.status.equals("OK", ignoreCase = true)) return
                    throw ImapException.Protocol("IMAP APPEND was rejected (${response.status})")
                } else throw ImapException.Protocol("Unexpected IMAP command tag")
            }
        }
    }

    fun selectInbox(expectedUidValidity: Long? = null): ImapSelectedMailbox {
        return selectMailbox("INBOX", expectedUidValidity)
    }

    fun selectMailbox(mailbox: String, expectedUidValidity: Long? = null): ImapSelectedMailbox {
        val responses = execute("SELECT ${quote(mailbox)}")
        val uidValidity = responses.firstNotNullOfOrNull { response ->
            (response as? ImapResponse.Untagged)?.values?.uidResponse("UIDVALIDITY")
        }?.toLongOrNull() ?: throw ImapException.Protocol("SELECT response missing UIDVALIDITY")
        if (expectedUidValidity != null && uidValidity != expectedUidValidity) {
            throw ImapException.UidValidityChanged(expectedUidValidity, uidValidity)
        }
        val uidNext = responses.firstNotNullOfOrNull { response ->
            (response as? ImapResponse.Untagged)?.values?.uidResponse("UIDNEXT")
        }?.toLongOrNull() ?: throw ImapException.Protocol("SELECT response missing UIDNEXT")
        val count = responses.firstNotNullOfOrNull { response ->
            val values = (response as? ImapResponse.Untagged)?.values ?: return@firstNotNullOfOrNull null
            values.takeIf { it.size >= 2 && it[1].atomValue().equals("EXISTS", ignoreCase = true) }?.first()?.atomValue()?.toIntOrNull()
        } ?: 0
        return ImapSelectedMailbox(uidValidity = uidValidity, uidNext = uidNext, messageCount = count)
    }

    fun fetchLatestMetadata(
        limit: Int,
        messageCount: Int,
        supportsGmailExtensions: Boolean,
    ): List<ImapMessageMetadata> {
        require(limit in 1..250) { "IMAP page limit must be bounded" }
        if (messageCount <= 0) return emptyList()
        val firstSequence = (messageCount - limit + 1).coerceAtLeast(1)
        return fetchMetadata("$firstSequence:*", supportsGmailExtensions, useUid = false)
    }

    fun fetchMetadata(uidRange: String, supportsGmailExtensions: Boolean): List<ImapMessageMetadata> =
        fetchMetadata(uidRange, supportsGmailExtensions, useUid = true)

    private fun fetchMetadata(uidRange: String, supportsGmailExtensions: Boolean, useUid: Boolean): List<ImapMessageMetadata> {
        val fields = if (supportsGmailExtensions) {
            "UID FLAGS ENVELOPE INTERNALDATE RFC822.SIZE X-GM-MSGID X-GM-THRID X-GM-LABELS BODY.PEEK[HEADER.FIELDS (LIST-UNSUBSCRIBE LIST-UNSUBSCRIBE-POST PRECEDENCE LIST-ID)]"
        } else {
            "UID FLAGS ENVELOPE INTERNALDATE RFC822.SIZE BODY.PEEK[HEADER.FIELDS (LIST-UNSUBSCRIBE LIST-UNSUBSCRIBE-POST PRECEDENCE LIST-ID)]"
        }
        val prefix = if (useUid) "UID FETCH" else "FETCH"
        return execute("$prefix $uidRange ($fields)").mapNotNull { response -> GmailFetchMapper.map(response) }
    }

    fun fetchFlagsAndLabels(uidSet: String, fields: String): List<ImapMessageMetadata> =
        execute("UID FETCH $uidSet ($fields)").mapNotNull(GmailFetchMapper::map)

    fun searchOlderUids(beforeUid: Long): List<Long> {
        val responses = execute("UID SEARCH UID 1:${beforeUid - 1}")
        if (responses.searchLines().isEmpty()) {
            throw ImapException.Protocol("Missing UID SEARCH response")
        }
        return responses.searchResponses()
            .filter { it in 1 until beforeUid }.distinct().sorted()
    }

    /** Returns the DECODED bytes of one MIME part (base64 / quoted-printable undone). */
    fun fetchBodyPart(uid: Long, partId: String): ByteArray {
        val mimeHeaders = if (partId == "1") {
            try {
                fetchLiteral(uid, "1.MIME")
            } catch (_: ImapException.Protocol) {
                null
            }?.takeIf { it.isNotEmpty() }
                ?: fetchLiteral(uid, "HEADER.FIELDS (CONTENT-TRANSFER-ENCODING)")
        } else {
            fetchLiteral(uid, "$partId.MIME")
        }
        val encoding = mimeHeaders
            ?.toString(StandardCharsets.ISO_8859_1)
            ?.let { Regex("(?im)^content-transfer-encoding:\\s*([A-Za-z0-9-]+)").find(it)?.groupValues?.get(1) }
            ?.lowercase() ?: "7bit"
        val raw = fetchLiteral(uid, partId) ?: throw ImapException.Protocol("Attachment payload missing")
        return decodeTransferEncoding(raw, encoding)
    }

    private fun fetchLiteral(uid: Long, section: String): ByteArray? =
        execute("UID FETCH $uid (UID BODY.PEEK[$section])").firstFetchBodyBytes(uid)

    fun fetchMessageBody(uid: Long): ParsedMessageBody {
        val rawBytes = execute("UID FETCH $uid (UID BODY.PEEK[])").firstFetchBodyBytes(uid)
            ?: throw ImapException.Protocol("Message body payload missing")
        return MimeDecoder.parseRfc822(rawBytes)
    }

    private fun List<ImapResponse>.firstFetchBodyBytes(uid: Long): ByteArray? =
        asSequence()
            .filterIsInstance<ImapResponse.Untagged>()
            .filter { it.values.getOrNull(1)?.atomValue()?.equals("FETCH", ignoreCase = true) == true }
            .firstNotNullOfOrNull { item ->
                val fields = item.values.getOrNull(2)?.listValue().orEmpty()
                val frameUid = fields.attribute("UID")?.atomValue()?.toLongOrNull()
                if (frameUid != null && frameUid != uid) return@firstNotNullOfOrNull null
                (0 until fields.size - 1 step 2).firstNotNullOfOrNull { index ->
                    val key = fields[index].atomValue()
                    if (key != null && key.startsWith("BODY[", ignoreCase = true)) {
                        fields[index + 1].bodyBytes()
                    } else {
                        null
                    }
                }
            }

    private fun List<ImapResponse>.searchLines(): List<ImapResponse.Untagged> =
        filterIsInstance<ImapResponse.Untagged>()
            .filter { it.values.firstOrNull()?.atomValue()?.equals("SEARCH", true) == true }

    private fun List<ImapResponse>.searchResponses(): List<Long> =
        searchLines()
            .flatMap { it.values.drop(1) }
            .mapNotNull { it.atomValue()?.toLongOrNull() }

    fun applyThreadMutation(gmailThreadId: String, type: String) {
        if (!gmailThreadId.matches(Regex("[0-9]+"))) throw ImapException.Protocol("Invalid Gmail thread ID")
        if (type !in setOf("ARCHIVE", "DELETE", "MARK_READ", "MARK_UNREAD", "STAR", "UNSTAR")) {
            throw ImapException.Protocol("Unsupported conversation action")
        }
        val folders = listMailboxes()
        val allMail = folders.firstOrNull { box -> box.attributes.any { it.equals("\\All", true) } }?.name
            ?: listOf("[Gmail]/All Mail", "[Google Mail]/All Mail").firstOrNull { name -> folders.any { it.name.equals(name, true) } }
            ?: throw ImapException.Protocol("Server did not advertise All Mail")
        selectMailbox(allMail)
        val responses = execute("UID SEARCH X-GM-THRID $gmailThreadId")
        val searchLines = responses.searchLines()
        if (searchLines.isEmpty()) throw ImapException.Protocol("Missing thread SEARCH response")
        searchLines.forEach { line ->
            line.values.drop(1).forEach { value ->
                value.atomValue()?.toLongOrNull()?.takeIf { it > 0 }
                    ?: throw ImapException.Protocol("Invalid thread SEARCH UID")
            }
        }
        val uids = responses.searchResponses().distinct()
        // Commands are idempotent; a retry safely resolves UIDs again after transport loss.
        uids.chunked(200).forEach { chunk ->
            execute(buildStoreCommand(chunk.joinToString(","), type))
        }
    }

    fun applyMutation(mutation: ImapMutation) {
        execute(buildStoreCommand(mutation.uid.toString(), mutation.type, mutation.payload))
    }

    private fun buildStoreCommand(uidSet: String, type: String, payload: String? = null): String {
        val action = when (type) {
            "MARK_READ" -> "+FLAGS.SILENT (\\Seen)"
            "MARK_UNREAD" -> "-FLAGS.SILENT (\\Seen)"
            "STAR" -> "+FLAGS.SILENT (\\Flagged)"
            "UNSTAR" -> "-FLAGS.SILENT (\\Flagged)"
            "DELETE" -> "+X-GM-LABELS.SILENT (\\Trash)"
            "ARCHIVE" -> "-X-GM-LABELS.SILENT (\\Inbox)"
            "ADD_LABEL" -> "+X-GM-LABELS.SILENT (${quote(encodeImapUtf7(payload ?: throw ImapException.Protocol("Missing label")))})"
            "REMOVE_LABEL" -> "-X-GM-LABELS.SILENT (${quote(encodeImapUtf7(payload ?: throw ImapException.Protocol("Missing label")))})"
            else -> throw ImapException.Protocol("Unsupported pending mutation")
        }
        return "UID STORE $uidSet $action"
    }

    private fun execute(command: String, authenticationCommand: Boolean = false): List<ImapResponse> {
        val tag = "G${commandNumber++.toString().padStart(4, '0')}"
        connection.write("$tag $command")
        val responses = mutableListOf<ImapResponse>()
        while (true) {
            when (val response = connection.readResponse()) {
                is ImapResponse.Continuation -> throw ImapException.Protocol("Unsupported IMAP continuation")
                is ImapResponse.Untagged -> responses += response
                is ImapResponse.Tagged -> if (response.tag == tag) {
                    when (response.status.uppercase()) {
                        "OK" -> return responses
                        "NO", "BAD" -> if (authenticationCommand) {
                            throw ImapException.Authentication()
                        } else {
                            throw ImapException.Protocol("IMAP command was rejected")
                        }
                        else -> throw ImapException.Protocol("Unknown IMAP completion status")
                    }
                } else {
                    throw ImapException.Protocol("Unexpected IMAP command tag")
                }
            }
        }
    }

    private fun quote(value: String): String {
        require(value.none { it == '\r' || it == '\n' || it.code < 0x20 }) { "Invalid IMAP credential" }
        return "\"${value.replace("\\", "\\\\").replace("\"", "\\\"")}\""
    }
}

internal object GmailFetchMapper {
    fun map(response: ImapResponse): ImapMessageMetadata? {
        val values = (response as? ImapResponse.Untagged)?.values ?: return null
        if (values.getOrNull(1)?.atomValue()?.equals("FETCH", ignoreCase = true) != true) return null
        val fields = values.getOrNull(2)?.listValue().orEmpty()
        val uid = fields.attribute("UID")?.atomValue()?.toLongOrNull() ?: return null
        val envelope = fields.attribute("ENVELOPE")?.listValue().orEmpty()
        val rawSubject = envelope.getOrNull(1)?.atomValue()
        val decodedSubject = rawSubject?.let(MimeDecoder::decodeMimeWords)

        val fromList = envelope.getOrNull(2)?.listValue().orEmpty().firstOrNull()?.listValue().orEmpty()
        val personalName = fromList.getOrNull(0)?.atomValue()?.let(MimeDecoder::decodeMimeWords)?.trim('"', ' ', '\t')
        val mailbox = fromList.getOrNull(2)?.atomValue()
        val host = fromList.getOrNull(3)?.atomValue()
        val emailAddress = listOfNotNull(mailbox, host).joinToString("@").ifBlank { null }

        val senderFormatted = when {
            !personalName.isNullOrBlank() && emailAddress != null -> "$personalName <$emailAddress>"
            !personalName.isNullOrBlank() -> personalName
            else -> emailAddress
        }

        val categoryHeaders = fields.attribute("BODY[HEADER.FIELDS (LIST-UNSUBSCRIBE LIST-UNSUBSCRIBE-POST PRECEDENCE LIST-ID)]")
            ?.literalValue()
            ?.toString(StandardCharsets.UTF_8)
            ?.let(::parseCategoryHeaders)
            .orEmpty()

        return ImapMessageMetadata(
            uid = uid,
            flags = fields.attribute("FLAGS")?.listValue().orEmpty().mapNotNull { it.atomValue() }.toSet(),
            gmailMessageId = fields.attribute("X-GM-MSGID")?.atomValue(),
            gmailThreadId = fields.attribute("X-GM-THRID")?.atomValue(),
            labels = fields.attribute("X-GM-LABELS")?.listValue().orEmpty().mapNotNull { it.atomValue() }.map(::decodeImapUtf7).toSet(),
            subject = decodedSubject,
            sender = senderFormatted,
            sentAtEpochMillis = ImapDates.header(envelope.getOrNull(0)?.atomValue())
                ?: ImapDates.internalDate(fields.attribute("INTERNALDATE")?.atomValue()),
            sizeBytes = fields.attribute("RFC822.SIZE")?.atomValue()?.toLongOrNull(),
            hasListUnsubscribe = !categoryHeaders["list-unsubscribe"].isNullOrBlank(),
            precedence = categoryHeaders["precedence"],
            listId = categoryHeaders["list-id"],
            listUnsubscribe = categoryHeaders["list-unsubscribe"],
            listUnsubscribePost = categoryHeaders["list-unsubscribe-post"],
            replyTo = envelope.addresses(4),
            to = envelope.addresses(5),
            cc = envelope.addresses(6),
            rfcMessageId = envelope.getOrNull(9)?.atomValue()?.trim()?.takeIf(RFC_MESSAGE_ID::matches),
        )
    }

    private val RFC_MESSAGE_ID = Regex("<[^<>\\s]+>")

    /** Bare addresses from one ENVELOPE address list. Group markers have no host and are skipped. */
    private fun List<ImapValue>.addresses(index: Int): List<String> =
        getOrNull(index)?.listValue().orEmpty().mapNotNull { entry ->
            val parts = entry.listValue().orEmpty()
            val mailbox = parts.getOrNull(2)?.atomValue()
            val host = parts.getOrNull(3)?.atomValue()
            if (mailbox.isNullOrBlank() || host.isNullOrBlank()) null else "$mailbox@$host"
        }.filter { address -> address.none { it.isWhitespace() || it == ',' } }

    private fun parseCategoryHeaders(rawHeaders: String): Map<String, String> = buildMap {
        var currentName: String? = null
        val currentValue = StringBuilder()
        fun flush() {
            currentName?.let { put(it, currentValue.toString().trim()) }
            currentValue.clear()
        }
        rawHeaders.lineSequence().forEach { line ->
            if (line.startsWith(' ') || line.startsWith('\t')) {
                if (currentName != null) currentValue.append(' ').append(line.trim())
            } else {
                flush()
                val colon = line.indexOf(':')
                if (colon > 0) {
                    currentName = line.substring(0, colon).trim().lowercase()
                    currentValue.append(line.substring(colon + 1).trim())
                } else {
                    currentName = null
                }
            }
        }
        flush()
    }

}

private fun parseRemoteDraft(uid: Long, internalDate: String?, raw: ByteArray): ImapRemoteDraft {
    val content = raw.toString(StandardCharsets.ISO_8859_1)
    val crlfSplit = content.indexOf("\r\n\r\n")
    val headerEnd = if (crlfSplit >= 0) crlfSplit else content.indexOf("\n\n")
    val headers = parseHeaderValues(if (headerEnd >= 0) content.substring(0, headerEnd) else "")
    val parsedBody = MimeDecoder.parseRfc822(raw)
    val messageId = headers["message-id"].orEmpty()
    val draftId = Regex("<([^<>@]+)@glassmail\\.local>", RegexOption.IGNORE_CASE).find(messageId)?.groupValues?.get(1)
    fun addresses(name: String): List<String> = runCatching {
        InternetAddress.parse(headers[name].orEmpty()).mapNotNull { it.address?.trim()?.takeIf(String::isNotBlank) }
    }.getOrDefault(emptyList())
    val updatedAt = ImapDates.internalDate(internalDate) ?: ImapDates.header(headers["date"]) ?: 0L
    return ImapRemoteDraft(
        uid = uid,
        draftId = draftId,
        to = addresses("to"),
        cc = addresses("cc"),
        bcc = addresses("bcc"),
        subject = MimeDecoder.decodeMimeWords(headers["subject"]),
        body = parsedBody.plainText ?: parsedBody.previewSnippet,
        inReplyTo = headers["in-reply-to"],
        references = headers["references"].orEmpty().split(Regex("\\s+")).filter(String::isNotBlank),
        updatedAtEpochMillis = updatedAt,
    )
}

private fun parseHeaderValues(raw: String): Map<String, String> = buildMap {
    var name: String? = null
    val value = StringBuilder()
    fun flush() {
        name?.let { put(it, value.toString().trim()) }
        value.clear()
    }
    raw.lineSequence().forEach { line ->
        if (line.startsWith(' ') || line.startsWith('\t')) {
            if (name != null) value.append(' ').append(line.trim())
        } else {
            flush()
            val colon = line.indexOf(':')
            if (colon > 0) {
                name = line.substring(0, colon).trim().lowercase()
                value.append(line.substring(colon + 1).trim())
            } else name = null
        }
    }
    flush()
}

private const val MAX_APPEND_BYTES = 32 * 1024 * 1024
private const val IDLE_WINDOW_MILLIS = 25 * 60 * 1000L
private val TEMPORARY_LOGIN_CODES = setOf("UNAVAILABLE", "INUSE", "LIMIT", "OVERQUOTA")

private fun ImapResponse.Tagged.isTemporaryLoginFailure(): Boolean {
    val responseCode = values.firstOrNull()?.listValue()?.firstOrNull()?.atomValue()?.uppercase()
    if (responseCode in TEMPORARY_LOGIN_CODES) return true
    val text = values.mapNotNull { it.atomValue() }.joinToString(" ")
    return text.contains("Too many simultaneous connections", ignoreCase = true)
}

private fun List<ImapValue>.uidResponse(name: String): String? = getOrNull(1)?.listValue().orEmpty()
    .takeIf { getOrNull(0)?.atomValue()?.equals("OK", ignoreCase = true) == true }
    ?.attribute(name)
    ?.atomValue()

private fun decodeImapUtf7(raw: String): String {
    if ('&' !in raw) return raw
    val out = StringBuilder()
    var i = 0
    while (i < raw.length) {
        val c = raw[i]
        if (c != '&') { out.append(c); i++; continue }
        val end = raw.indexOf('-', i + 1)
        if (end < 0) { out.append(raw.substring(i)); break }
        val seg = raw.substring(i + 1, end)
        if (seg.isEmpty()) { out.append('&'); i = end + 1; continue }
        val b64 = seg.replace(',', '/')
        val bytes = runCatching { java.util.Base64.getDecoder().decode(b64) }.getOrNull()
        if (bytes == null) { out.append(raw.substring(i, end + 1)); i = end + 1; continue }
        var j = 0
        while (j + 1 < bytes.size) {
            out.append(((bytes[j].toInt() and 0xFF) shl 8 or (bytes[j + 1].toInt() and 0xFF)).toChar())
            j += 2
        }
        i = end + 1
    }
    return out.toString()
}

private fun encodeImapUtf7(text: String): String {
    val out = StringBuilder()
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c.code in 0x20..0x7e && c != '&') { out.append(c); i++; continue }
        if (c == '&') { out.append("&-"); i++; continue }
        val start = i
        while (i < text.length && !(text[i].code in 0x20..0x7e && text[i] != '&')) i++
        val chunk = text.substring(start, i)
        val bytes = ByteArray(chunk.length * 2)
        chunk.forEachIndexed { idx, ch ->
            bytes[idx * 2] = (ch.code shr 8).toByte()
            bytes[idx * 2 + 1] = (ch.code and 0xFF).toByte()
        }
        out.append('&').append(java.util.Base64.getEncoder().withoutPadding().encodeToString(bytes).replace('/', ',')).append('-')
    }
    return out.toString()
}
