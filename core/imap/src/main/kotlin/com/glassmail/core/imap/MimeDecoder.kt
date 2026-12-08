package com.glassmail.core.imap

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.Base64

data class ParsedMessageBody(
    val plainText: String?,
    val htmlText: String?,
    val previewSnippet: String,
    val attachments: List<ParsedAttachmentInfo> = emptyList(),
)

data class ParsedAttachmentInfo(
    val partId: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
)

object MimeDecoder {

    private val ENCODED_WORD_REGEX = Regex("=\\?([A-Za-z0-9_-]+)(?:\\*[A-Za-z0-9_-]+)?\\?([BbQq])\\?([^?\\s]+)\\?=")
    internal const val MAX_TOTAL_INLINE_DATA_URI_CHARS = 6 * 1024 * 1024
    private const val MAX_MIME_DEPTH = 32

    init {
        System.setProperty("mail.mime.decodefilename", "true")
        System.setProperty("mail.mime.decodeparameters", "true")
    }
    private val SAFE_INLINE_IMAGE_TYPES = setOf(
        "image/png",
        "image/jpeg",
        "image/jpg",
        "image/gif",
        "image/webp",
        "image/bmp",
        "image/avif",
    )

    /**
     * Decodes RFC 2047 encoded-words in headers (Subject, From, To, etc.).
     * E.g.: "=?UTF-8?Q?=E2=8F=B0_[$60_OFF]_Limited_Time!?=" -> "⏰ [$60 OFF] Limited Time!?"
     */
    fun decodeMimeWords(input: String?): String {
        if (input.isNullOrBlank()) return input.orEmpty()
        if (!input.contains("=?")) return input

        val result = StringBuilder()
        val pendingBytes = ByteArrayOutputStream()
        var pendingCharset: Charset? = null
        var lastEnd = 0

        fun flushPending() {
            val charset = pendingCharset ?: return
            if (pendingBytes.size() > 0) {
                result.append(pendingBytes.toByteArray().toString(charset))
                pendingBytes.reset()
            }
            pendingCharset = null
        }

        for (match in ENCODED_WORD_REGEX.findAll(input)) {
            val between = input.substring(lastEnd, match.range.first)
            if (pendingCharset != null && between.isBlank()) {
                // RFC 2047: whitespace between adjacent encoded-words is ignored.
            } else {
                flushPending()
                result.append(between)
            }

            val charsetName = match.groupValues[1]
            val encoding = match.groupValues[2].uppercase()
            val encodedText = match.groupValues[3]
            val charset = runCatching { Charset.forName(charsetName) }.getOrElse { StandardCharsets.UTF_8 }

            val decodedBytes = runCatching {
                when (encoding) {
                    "B" -> decodeBase64Bytes(encodedText)
                    "Q" -> decodeQuotedPrintableBytes(encodedText, charset, isHeader = true)
                    else -> null
                }
            }.getOrNull()

            if (decodedBytes == null) {
                flushPending()
                result.append(match.value)
            } else {
                if (pendingCharset != null && pendingCharset != charset) {
                    flushPending()
                }
                pendingCharset = charset
                pendingBytes.write(decodedBytes)
            }

            lastEnd = match.range.last + 1
        }

        flushPending()
        if (lastEnd < input.length) {
            result.append(input.substring(lastEnd))
        }
        return result.toString()
    }

    /**
     * Decodes Quoted-Printable encoded string or bytes.
     * In headers (RFC 2047), '_' represents space (0x20).
     */
    fun decodeQuotedPrintable(input: String, charset: Charset = StandardCharsets.UTF_8, isHeader: Boolean = false): String {
        return decodeQuotedPrintableBytes(input, charset, isHeader).toString(charset)
    }

    private fun decodeQuotedPrintableBytes(input: String, charset: Charset, isHeader: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        var i = 0
        val len = input.length
        while (i < len) {
            val c = input[i]
            when {
                c == '_' && isHeader -> {
                    out.write(' '.code)
                    i++
                }
                c == '=' -> {
                    if (i + 1 < len && (input[i + 1] == '\r' || input[i + 1] == '\n')) {
                        // Soft line break: = followed by CRLF or LF
                        i++
                        if (i < len && input[i] == '\r') i++
                        if (i < len && input[i] == '\n') i++
                    } else if (i + 2 < len) {
                        val hex = input.substring(i + 1, i + 3)
                        val byteVal = hex.toIntOrNull(16)
                        if (byteVal != null) {
                            out.write(byteVal)
                            i += 3
                        } else {
                            out.write('='.code)
                            i++
                        }
                    } else {
                        out.write('='.code)
                        i++
                    }
                }
                c.code > 0x7F -> {
                    out.write(c.toString().toByteArray(charset))
                    i++
                }
                else -> {
                    out.write(c.code)
                    i++
                }
            }
        }
        return out.toByteArray()
    }

    private fun decodeBase64Bytes(input: String): ByteArray {
        val clean = input.filterNot { it.isWhitespace() }
        return Base64.getDecoder().decode(clean)
    }

    /**
     * Parses a full RFC 822 message into text, HTML (with small inline `cid:` images embedded as data URIs)
     * and attachment metadata. Part ids follow IMAP numbering so [GmailImapClient] can fetch one part.
     */
    fun parseRfc822(rawBytes: ByteArray): ParsedMessageBody = runCatching { parseWithJavaMail(rawBytes) }
        .getOrElse { parseRfc822Legacy(rawBytes) }

    private const val MAX_INLINE_IMAGE_BYTES = 1_572_864
    private const val MAX_TOTAL_INLINE_BYTES = 4_194_304

    private class PartCollector {
        var plain: String? = null
        var html: String? = null
        val attachments = mutableListOf<ParsedAttachmentInfo>()
        val inlineImages = linkedMapOf<String, Pair<String, ByteArray>>()
        var inlineBytes = 0
    }

    private fun parseWithJavaMail(rawBytes: ByteArray): ParsedMessageBody {
        System.setProperty("mail.mime.decodefilename", "true")
        System.setProperty("mail.mime.decodeparameters", "true")
        val message = javax.mail.internet.MimeMessage(
            javax.mail.Session.getInstance(java.util.Properties()),
            java.io.ByteArrayInputStream(rawBytes),
        )
        val collector = PartCollector()
        walkPart(message, "", collector)
        var html = collector.html
        if (html != null && collector.inlineImages.isNotEmpty()) {
            val encodedCache = HashMap<String, String>(collector.inlineImages.size)
            var totalDataUriChars = 0
            html = Regex("(?i)cid:([^\"'\\s>)]+)").replace(html) { match ->
                val key = match.groupValues[1].trim('<', '>').lowercase()
                val image = collector.inlineImages[key] ?: return@replace match.value
                val dataUri = encodedCache.getOrPut(key) {
                    "data:${image.first};base64,${Base64.getEncoder().encodeToString(image.second)}"
                }
                if (totalDataUriChars + dataUri.length > MAX_TOTAL_INLINE_DATA_URI_CHARS) {
                    return@replace match.value
                }
                totalDataUriChars += dataUri.length
                dataUri
            }
        }
        val cleanPlain = collector.plain?.let { normalizeWhitespace(it) }
        val cleanHtmlAsText = html?.let { htmlToPlainText(it) }
        val bestText = cleanPlain?.takeIf { it.isNotBlank() } ?: cleanHtmlAsText.orEmpty()
        return ParsedMessageBody(
            plainText = cleanPlain ?: cleanHtmlAsText,
            htmlText = html?.takeIf { it.isNotBlank() },
            previewSnippet = generateSnippet(bestText),
            attachments = collector.attachments,
        )
    }

    private fun walkPart(part: javax.mail.Part, id: String, collector: PartCollector, depth: Int = 0) {
        if (depth > MAX_MIME_DEPTH) return
        if (part.isMimeType("multipart/*")) {
            val multipart = part.content as javax.mail.Multipart
            for (index in 0 until multipart.count) {
                walkPart(multipart.getBodyPart(index), if (id.isEmpty()) "${index + 1}" else "$id.${index + 1}", collector, depth + 1)
            }
            return
        }
        val partId = id.ifEmpty { "1" }
        val mimeType = part.contentType.substringBefore(';').trim().lowercase().ifBlank { "text/plain" }
        val disposition = part.disposition?.lowercase()
        val fileName = runCatching { part.fileName }.getOrNull()?.let(::decodeMimeWords)?.takeIf { it.isNotBlank() }
        val contentId = (part as? javax.mail.internet.MimePart)?.contentID?.trim('<', '>', ' ')?.lowercase()
        val isText = mimeType == "text/plain" || mimeType == "text/html"
        val inlineImage = mimeType in SAFE_INLINE_IMAGE_TYPES && contentId != null && disposition != "attachment"
        when {
            inlineImage -> {
                val bytes = runCatching { part.inputStream.use { it.readNBytes(MAX_INLINE_IMAGE_BYTES + 1) } }.getOrNull()
                if (bytes != null && bytes.size <= MAX_INLINE_IMAGE_BYTES &&
                    collector.inlineBytes + bytes.size <= MAX_TOTAL_INLINE_BYTES
                ) {
                    collector.inlineBytes += bytes.size
                    collector.inlineImages[contentId!!] = mimeType to bytes
                } else if (fileName != null) {
                    collector.attachments += ParsedAttachmentInfo(partId, fileName, mimeType, part.size.coerceAtLeast(0).toLong())
                }
            }
            isText && disposition != "attachment" && fileName == null -> {
                val text = readText(part)
                if (mimeType == "text/html") { if (collector.html == null) collector.html = text }
                else if (collector.plain == null) collector.plain = text
            }
            disposition == "attachment" || fileName != null || !isText -> {
                val name = fileName ?: "attachment-$partId" + extensionFor(mimeType)
                collector.attachments += ParsedAttachmentInfo(partId, name, mimeType, part.size.coerceAtLeast(0).toLong())
            }
        }
    }

    private fun readText(part: javax.mail.Part): String = try {
        part.content as? String ?: ""
    } catch (_: Exception) {
        val bytes = part.inputStream.use { it.readBytes() }
        val charsetName = Regex("charset=\"?([^\";\\s]+)", RegexOption.IGNORE_CASE).find(part.contentType)?.groupValues?.get(1)
        val charset = charsetName?.let { runCatching { Charset.forName(it) }.getOrNull() } ?: StandardCharsets.UTF_8
        String(bytes, charset)
    }

    private fun extensionFor(mimeType: String): String = when (mimeType) {
        "application/pdf" -> ".pdf"
        "image/jpeg" -> ".jpg"
        "image/png" -> ".png"
        "message/rfc822" -> ".eml"
        "text/calendar" -> ".ics"
        else -> ""
    }

    private fun parseRfc822Legacy(rawBytes: ByteArray): ParsedMessageBody {
        val content = rawBytes.toString(StandardCharsets.ISO_8859_1)
        val headerEnd = findHeaderEnd(content)
        val headerSection = if (headerEnd > 0) content.substring(0, headerEnd) else ""
        val bodySection = if (headerEnd > 0) content.substring(headerEnd) else content

        val headers = parseHeaders(headerSection)
        val contentType = headers["content-type"] ?: "text/plain; charset=utf-8"
        val transferEncoding = headers["content-transfer-encoding"]?.lowercase()?.trim() ?: "7bit"

        val (plain, html) = parseBodyParts(contentType, transferEncoding, bodySection)

        val cleanPlain = plain?.let { normalizeWhitespace(it) }
        val cleanHtmlAsText = html?.let { htmlToPlainText(it) }

        val bestText = when {
            !cleanPlain.isNullOrBlank() -> cleanPlain
            !cleanHtmlAsText.isNullOrBlank() -> cleanHtmlAsText
            else -> ""
        }

        val preview = generateSnippet(bestText)

        return ParsedMessageBody(
            plainText = cleanPlain ?: cleanHtmlAsText,
            htmlText = html,
            previewSnippet = preview,
        )
    }

    private fun findHeaderEnd(content: String): Int {
        val crlfcrlf = content.indexOf("\r\n\r\n")
        if (crlfcrlf != -1) return crlfcrlf + 4
        val lflf = content.indexOf("\n\n")
        if (lflf != -1) return lflf + 2
        return -1
    }

    private fun parseHeaders(headerText: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val lines = headerText.lines()
        var currentKey: String? = null
        val currentValue = StringBuilder()

        for (line in lines) {
            if (line.startsWith(" ") || line.startsWith("\t")) {
                if (currentKey != null) {
                    currentValue.append(" ").append(line.trim())
                }
            } else {
                if (currentKey != null) {
                    map[currentKey.lowercase()] = currentValue.toString()
                }
                val colon = line.indexOf(':')
                if (colon != -1) {
                    currentKey = line.substring(0, colon).trim()
                    currentValue.setLength(0)
                    currentValue.append(line.substring(colon + 1).trim())
                } else {
                    currentKey = null
                }
            }
        }
        if (currentKey != null) {
            map[currentKey.lowercase()] = currentValue.toString()
        }
        return map
    }

    private fun parseBodyParts(
        contentType: String,
        transferEncoding: String,
        rawBody: String,
        depth: Int = 0,
    ): Pair<String?, String?> {
        if (depth > MAX_MIME_DEPTH) return Pair(null, null)
        val mimeType = contentType.substringBefore(';').trim().lowercase()

        if (mimeType.startsWith("multipart/")) {
            val boundary = extractParameter(contentType, "boundary")
            if (!boundary.isNullOrBlank()) {
                return parseMultipart(rawBody, boundary, depth + 1)
            }
        }

        // Single part
        val charset = extractCharset(contentType)
        val decoded = decodeTransferEncoding(rawBody, transferEncoding, charset)

        return if (mimeType == "text/html") {
            Pair(null, decoded)
        } else {
            Pair(decoded, null)
        }
    }

    private fun parseMultipart(body: String, boundary: String, depth: Int = 0): Pair<String?, String?> {
        if (depth > MAX_MIME_DEPTH) return Pair(null, null)
        val marker = "--$boundary"
        val parts = body.split(marker)
        var bestPlain: String? = null
        var bestHtml: String? = null

        for (part in parts) {
            val trimmed = part.trim()
            if (trimmed.isEmpty() || trimmed == "--") continue

            val headerEnd = findHeaderEnd(trimmed)
            val headerSection = if (headerEnd > 0) trimmed.substring(0, headerEnd) else ""
            val bodySection = if (headerEnd > 0) trimmed.substring(headerEnd) else trimmed

            val partHeaders = parseHeaders(headerSection)
            val partType = partHeaders["content-type"] ?: "text/plain"
            val partEncoding = partHeaders["content-transfer-encoding"]?.lowercase()?.trim() ?: "7bit"

            val (subPlain, subHtml) = parseBodyParts(partType, partEncoding, bodySection, depth + 1)
            if (subPlain != null && bestPlain == null) bestPlain = subPlain
            if (subHtml != null && bestHtml == null) bestHtml = subHtml
        }

        return Pair(bestPlain, bestHtml)
    }

    private fun decodeTransferEncoding(content: String, encoding: String, charset: Charset): String {
        return when (encoding) {
            "quoted-printable" -> decodeQuotedPrintable(content, charset, isHeader = false)
            "base64" -> runCatching {
                val clean = content.filterNot { it.isWhitespace() }
                val bytes = Base64.getDecoder().decode(clean)
                String(bytes, charset)
            }.getOrElse { content }
            else -> {
                // If it was read as ISO_8859_1, re-encode to bytes and interpret with proper charset
                if (charset != StandardCharsets.ISO_8859_1) {
                    val bytes = content.toByteArray(StandardCharsets.ISO_8859_1)
                    String(bytes, charset)
                } else {
                    content
                }
            }
        }
    }

    private fun extractParameter(header: String, paramName: String): String? {
        val regex = Regex("$paramName=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE)
        return regex.find(header)?.groupValues?.get(1)?.trim()
    }

    private fun extractCharset(contentType: String): Charset {
        val charsetName = extractParameter(contentType, "charset") ?: "utf-8"
        return runCatching { Charset.forName(charsetName) }.getOrElse { StandardCharsets.UTF_8 }
    }

    /**
     * Converts basic HTML to clean plain text.
     */
    fun htmlToPlainText(html: String): String {
        var text = html
        // Remove style and script tags and their contents
        text = text.replace(Regex("(?is)<style.*?>.*?</style>"), "")
        text = text.replace(Regex("(?is)<script.*?>.*?</script>"), "")
        // Replace paragraph and break tags with newlines
        text = text.replace(Regex("(?i)<br\\s*/?>"), "\n")
        text = text.replace(Regex("(?i)</?(p|div|tr|h[1-6]|li)[^>]*>"), "\n")
        // Strip HTML comments before tags (e.g. MSO conditional comments)
        text = text.replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        // Strip remaining tags
        text = text.replace(Regex("<[^>]+>"), "")
        // Decode HTML entities
        text = decodeHtmlEntities(text)
        return normalizeWhitespace(text)
    }

    private val HTML_ENTITY_REGEX = Regex("&(#x[0-9a-fA-F]+|#\\d+|[A-Za-z]+);", RegexOption.IGNORE_CASE)

    private fun decodeHtmlEntities(input: String): String {
        return HTML_ENTITY_REGEX.replace(input) { match ->
            val token = match.groupValues[1]
            when {
                token.startsWith("#x", ignoreCase = true) -> {
                    val code = token.substring(2).toIntOrNull(16)
                    if (code != null && code in 1..0x10FFFF && code !in 0xD800..0xDFFF) {
                        String(Character.toChars(code))
                    } else {
                        match.value
                    }
                }
                token.startsWith("#") -> {
                    val code = token.substring(1).toIntOrNull()
                    if (code != null && code in 1..0x10FFFF && code !in 0xD800..0xDFFF) {
                        String(Character.toChars(code))
                    } else {
                        match.value
                    }
                }
                else -> when (token.lowercase()) {
                    "nbsp" -> " "
                    "amp" -> "&"
                    "lt" -> "<"
                    "gt" -> ">"
                    "quot" -> "\""
                    "apos" -> "'"
                    else -> match.value
                }
            }
        }
    }

    private fun normalizeWhitespace(text: String): String {
        val lines = text.lines().map { it.trim() }
        val out = mutableListOf<String>()
        var previousEmpty = false
        for (line in lines) {
            if (line.isEmpty()) {
                if (!previousEmpty && out.isNotEmpty()) {
                    out.add("")
                    previousEmpty = true
                }
            } else {
                out.add(line)
                previousEmpty = false
            }
        }
        return out.joinToString("\n").trim()
    }

    fun generateSnippet(text: String, maxLength: Int = 160): String {
        val singleLine = text.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), " ").replace(Regex("\\s+"), " ").trim()
        if (singleLine.length <= maxLength) return singleLine
        val truncated = singleLine.take(maxLength)
        val lastSpace = truncated.lastIndexOf(' ')
        return if (lastSpace > maxLength / 2) {
            truncated.substring(0, lastSpace) + "…"
        } else {
            truncated + "…"
        }
    }
}
