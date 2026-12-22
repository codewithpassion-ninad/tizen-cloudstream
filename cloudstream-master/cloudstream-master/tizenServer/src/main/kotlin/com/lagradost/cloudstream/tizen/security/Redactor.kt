package com.lagradost.cloudstream.tizen.security

object Redactor {
    private const val REDACTED = "[REDACTED]"
    private const val REDACTED_URL = "[REDACTED_URL]"

    private val urlRegex = Regex(
        """(?i)(?:https?|rtsp|ftp)://[^\s"'<>]+"""
    )

    private val bearerRegex = Regex(
        """(?i)\b(Bearer|Basic)\s+[A-Za-z0-9._\-~+/]+=*"""
    )

    private val secretKeyPattern =
        """(?:authorization|cookie|set-cookie|x-emby-token|x-mediabrowser-token|x-api-key|x-auth-token|api[-_]?key|(?:[a-z0-9_-]+[-_])?token|sessiontoken|password|passwd|(?:[a-z0-9_-]+[-_])?secret)"""

    private val jsonDoubleQuotedSecretRegex = Regex(
        """(?i)("$secretKeyPattern"\s*:\s*")((?:\\.|[^"\\])*)(")"""
    )

    private val jsonSingleQuotedSecretRegex = Regex(
        """(?i)('$secretKeyPattern'\s*:\s*')((?:\\.|[^'\\])*)(')"""
    )

    private val paramDoubleQuotedSecretRegex = Regex(
        """(?i)(\b$secretKeyPattern\b\s*[:=]\s*")((?:\\.|[^"\\])*)(")"""
    )

    private val paramSingleQuotedSecretRegex = Regex(
        """(?i)(\b$secretKeyPattern\b\s*[:=]\s*')((?:\\.|[^'\\])*)(')"""
    )

    private val kvSecretRegex = Regex(
        """(?i)(\b$secretKeyPattern\b\s*[:=]\s*)(?:(?:Bearer|Basic)\s+)?[^\s,;}"'\r\n&]+"""
    )

    fun redact(input: String): String {
        if (input.isEmpty()) return input
        var out = urlRegex.replace(input, REDACTED_URL)
        out = bearerRegex.replace(out) { match ->
            "${match.groupValues[1]} $REDACTED"
        }
        out = jsonDoubleQuotedSecretRegex.replace(out) { match ->
            "${match.groupValues[1]}$REDACTED${match.groupValues[3]}"
        }
        out = jsonSingleQuotedSecretRegex.replace(out) { match ->
            "${match.groupValues[1]}$REDACTED${match.groupValues[3]}"
        }
        out = paramDoubleQuotedSecretRegex.replace(out) { match ->
            "${match.groupValues[1]}$REDACTED${match.groupValues[3]}"
        }
        out = paramSingleQuotedSecretRegex.replace(out) { match ->
            "${match.groupValues[1]}$REDACTED${match.groupValues[3]}"
        }
        out = kvSecretRegex.replace(out) { match ->
            "${match.groupValues[1]}$REDACTED"
        }
        return out
    }

    fun redactNullable(input: String?): String? = input?.let(::redact)

    private val sensitiveHeaderKeyRegex = Regex("(?i)^$secretKeyPattern$")

    fun redactHeaders(headers: Map<String, String>): Map<String, String> {
        return headers.mapValues { (k, v) ->
            if (sensitiveHeaderKeyRegex.matches(k)) REDACTED else redact(v)
        }
    }
}
