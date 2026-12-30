package com.glassmail.app

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

sealed interface UnsubscribeTarget {
    data class Https(val url: String, val host: String) : UnsubscribeTarget
    data class Mailto(val address: String, val subject: String?) : UnsubscribeTarget
}

object UnsubscribeTargetValidator {
    private val DNS_LABEL_REGEX = Regex("^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$")
    private val PUBLIC_TLD_REGEX = Regex("^(?:[a-z]{2,63}|xn--[a-z0-9-]{2,59})$")
    private val TARGET_BRACKET_REGEX = Regex("<([^>]+)>")

    fun parse(header: String, postHeader: String?): UnsubscribeTarget? {
        val targets = TARGET_BRACKET_REGEX.findAll(header).map { it.groupValues[1].trim() }.toList()
        val supportsOneClick = postHeader?.contains("list-unsubscribe=one-click", ignoreCase = true) == true
        if (supportsOneClick) {
            targets.firstNotNullOfOrNull(::validateHttps)?.let { return it }
        }
        return targets.firstNotNullOfOrNull(::parseMailto)
    }

    fun validateHttps(rawUrl: String): UnsubscribeTarget.Https? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || containsControlChars(trimmed)) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.rawUserInfo != null || uri.userInfo != null) return null
        val authority = uri.rawAuthority ?: return null
        if (authority.isBlank() || '@' in authority) return null
        val host = uri.host?.trim()?.trimEnd('.')?.lowercase(Locale.ROOT) ?: return null
        if (!isPublicHostName(host)) return null
        return UnsubscribeTarget.Https(url = trimmed, host = host)
    }

    fun parseMailto(rawUri: String): UnsubscribeTarget.Mailto? {
        val trimmed = rawUri.trim()
        if (trimmed.isEmpty() || containsControlChars(trimmed)) return null
        if (!trimmed.startsWith("mailto:", ignoreCase = true)) return null
        val withoutScheme = trimmed.substring(7)
        val rawAddress = withoutScheme.substringBefore('?')
        val decodedAddress = runCatching {
            percentDecode(rawAddress)
        }.getOrNull()?.trim() ?: return null
        if (!isValidEmailAddress(decodedAddress)) return null

        val query = withoutScheme.substringAfter('?', "")
        val subject = query.split('&')
            .asSequence()
            .mapNotNull { param ->
                val eq = param.indexOf('=')
                if (eq <= 0) null else param.substring(0, eq) to param.substring(eq + 1)
            }
            .firstOrNull { (key, _) -> key.equals("subject", ignoreCase = true) }
            ?.second
            ?.let { rawSubject ->
                runCatching { percentDecode(rawSubject) }.getOrNull()
            }
            ?.filterNot { it.code < 0x20 || it.code == 0x7F }
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        return UnsubscribeTarget.Mailto(address = decodedAddress, subject = subject)
    }

    internal fun isPublicHostName(host: String): Boolean {
        if (host.isEmpty() || host.length > 253) return false
        if (':' in host || '[' in host || ']' in host) return false
        if (host == "localhost" || host.endsWith(".localhost")) return false
        if (host == "local" || host.endsWith(".local")) return false
        if (host == "internal" || host.endsWith(".internal")) return false
        val labels = host.split('.')
        if (labels.size < 2) return false
        if (labels.any { it.isEmpty() || !DNS_LABEL_REGEX.matches(it) }) return false
        val tld = labels.last()
        return PUBLIC_TLD_REGEX.matches(tld)
    }

    private fun isValidEmailAddress(address: String): Boolean {
        if (address.length !in 3..254) return false
        if (containsControlChars(address) || address.any(Char::isWhitespace)) return false
        if (address.count { it == '@' } != 1) return false
        val local = address.substringBefore('@')
        val domain = address.substringAfter('@')
        return local.isNotBlank() && domain.contains('.') && isPublicHostName(domain.lowercase(Locale.ROOT))
    }

    /** In mailto URIs '+' is a literal character, not a space as in form encoding. */
    private fun percentDecode(value: String): String =
        URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8)

    private fun containsControlChars(value: String): Boolean =
        value.any { it.code < 0x20 || it.code == 0x7F }
}
