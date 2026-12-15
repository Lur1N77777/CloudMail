package io.github.cloudmail.mail

import io.github.cloudmail.data.OutgoingAttachment
import io.github.cloudmail.data.SendMailRequest
import java.nio.charset.StandardCharsets
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.UUID

/**
 * Builds standard HTML5 documents and RFC 2045/2046/2387 MIME messages for outbound emails:
 * - Always wraps body content in a standard `<!DOCTYPE html><html><head><meta charset="utf-8"></head><body>...</body></html>` skeleton.
 * - Converts plain text to clean HTML paragraphs automatically (like Gmail), while preserving authored HTML fragments.
 * - Always generates a paired `text/plain` alternative (`multipart/alternative`, quoted-printable UTF-8).
 * - Embeds inline images via `multipart/related` with `Content-ID: <cid>` and `cid:` references in HTML.
 * - Wraps regular file attachments in an outer `multipart/mixed` container with Base64 encoding and RFC 2047 filenames.
 */
object MimeMailBuilder {

    data class BuiltOutboundMail(
        val htmlDocument: String,
        val plainText: String,
        val rawMime: String,
        val inlineImages: List<OutgoingAttachment>,
        val fileAttachments: List<OutgoingAttachment>,
    )

    private val HTML_TAG_DETECT = Regex(
        """<(?:p|div|br|span|a|img|table|tr|td|ul|ol|li|h[1-6]|strong|em|b|i|blockquote|pre|code|hr|html|body)\b[^>]*>""",
        RegexOption.IGNORE_CASE,
    )

    fun build(request: SendMailRequest): BuiltOutboundMail {
        val inlineImages = request.attachments.filter { it.isInline && !it.contentId.isNullOrBlank() }
        val fileAttachments = request.attachments.filterNot { it.isInline && !it.contentId.isNullOrBlank() }

        val rawBody = request.content
        val looksLikeHtml = request.isHtml && HTML_TAG_DETECT.containsMatchIn(rawBody)

        // 1. Build HTML fragment + ensure all inline cid images are referenced in HTML
        val bodyFragmentBase = if (looksLikeHtml) {
            stripOuterDocumentWrapper(rawBody)
        } else {
            plainTextToHtmlFragment(rawBody)
        }

        val unreferencedCids = inlineImages.filter { img ->
            val cid = img.contentId.orEmpty()
            cid.isNotBlank() && !bodyFragmentBase.contains("cid:$cid", ignoreCase = true)
        }
        val cidAppendix = if (unreferencedCids.isEmpty()) {
            ""
        } else {
            buildString {
                append("\n<div style=\"margin-top:12px;\">")
                for (img in unreferencedCids) {
                    val escapedAlt = escapeHtml(img.filename)
                    append(
                        "\n<p style=\"margin:8px 0;\"><img src=\"cid:${img.contentId}\" alt=\"$escapedAlt\" " +
                            "style=\"max-width:100%;height:auto;border-radius:6px;\" /></p>"
                    )
                }
                append("\n</div>")
            }
        }

        val fullHtml = wrapHtmlSkeleton(bodyFragmentBase + cidAppendix)

        // 2. Build paired text/plain version
        val plainText = if (looksLikeHtml) {
            MailParser.stripHtmlToText(bodyFragmentBase).ifBlank { rawBody.trim() }
        } else {
            rawBody.replace("\r\n", "\n").trim()
        }.let { base ->
            if (inlineImages.isEmpty()) base
            else {
                val imgNotes = inlineImages.joinToString("\n") { "[图片: ${it.filename}]" }
                if (base.isBlank()) imgNotes else "$base\n\n$imgNotes"
            }
        }

        // 3. Assemble standards-compliant MIME hierarchy
        val rawMime = assembleMime(
            fromMail = request.fromMail.trim(),
            fromName = request.fromName.trim(),
            toMail = request.toMail.trim(),
            toName = request.toName.trim(),
            subject = request.subject.trim(),
            plainText = plainText,
            htmlDocument = fullHtml,
            inlineImages = inlineImages,
            fileAttachments = fileAttachments,
        )

        return BuiltOutboundMail(
            htmlDocument = fullHtml,
            plainText = plainText,
            rawMime = rawMime,
            inlineImages = inlineImages,
            fileAttachments = fileAttachments,
        )
    }

    fun wrapHtmlSkeleton(fragment: String): String {
        val trimmed = fragment.trim()
        if (Regex("^<!doctype\\s+html", RegexOption.IGNORE_CASE).containsMatchIn(trimmed) &&
            Regex("<html[\\s>]", RegexOption.IGNORE_CASE).containsMatchIn(trimmed) &&
            Regex("<meta[^>]+charset", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)
        ) {
            return trimmed
        }
        return buildString {
            append("<!DOCTYPE html>")
            append("<html>")
            append("<head>")
            append("<meta charset=\"utf-8\">")
            append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1.0\">")
            append("</head>")
            append("<body style=\"margin:0;padding:0;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,'PingFang SC','Microsoft YaHei',sans-serif;font-size:15px;line-height:1.68;color:#1f2937;\">")
            append(trimmed)
            append("</body>")
            append("</html>")
        }
    }

    private fun stripOuterDocumentWrapper(html: String): String {
        val bodyMatch = Regex("<body[^>]*>([\\s\\S]*?)</body>", RegexOption.IGNORE_CASE).find(html)
        return bodyMatch?.groupValues?.get(1)?.trim() ?: html.trim()
    }

    fun plainTextToHtmlFragment(text: String): String {
        val normalized = text.replace("\r\n", "\n").replace("\r", "\n")
        if (normalized.isBlank()) return "<p></p>"
        val paragraphs = normalized.split(Regex("\n{2,}"))
        return paragraphs.joinToString("\n") { para ->
            val escaped = escapeHtml(para).replace("\n", "<br>\n")
            "<p style=\"margin:0 0 12px 0;\">$escaped</p>"
        }
    }

    fun escapeHtml(input: String): String =
        input.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")

    private fun assembleMime(
        fromMail: String,
        fromName: String,
        toMail: String,
        toName: String,
        subject: String,
        plainText: String,
        htmlDocument: String,
        inlineImages: List<OutgoingAttachment>,
        fileAttachments: List<OutgoingAttachment>,
    ): String {
        val domain = fromMail.substringAfter('@', "cloudmail.local").ifBlank { "cloudmail.local" }
        val messageId = "<${UUID.randomUUID()}@$domain>"
        val dateHeader = DateTimeFormatter.RFC_1123_DATE_TIME.format(ZonedDateTime.now(ZoneOffset.UTC))

        val altBoundary = "cm_alt_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val relBoundary = "cm_rel_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val mixBoundary = "cm_mix_${UUID.randomUUID().toString().replace("-", "").take(16)}"

        val altBody = buildString {
            append("--$altBoundary\r\n")
            append("Content-Type: text/plain; charset=\"utf-8\"\r\n")
            append("Content-Transfer-Encoding: quoted-printable\r\n\r\n")
            append(encodeQuotedPrintable(plainText))
            append("\r\n--$altBoundary\r\n")
            append("Content-Type: text/html; charset=\"utf-8\"\r\n")
            append("Content-Transfer-Encoding: quoted-printable\r\n\r\n")
            append(encodeQuotedPrintable(htmlDocument))
            append("\r\n--$altBoundary--\r\n")
        }

        val relatedBody = if (inlineImages.isNotEmpty()) {
            buildString {
                append("--$relBoundary\r\n")
                append("Content-Type: multipart/alternative; boundary=\"$altBoundary\"\r\n\r\n")
                append(altBody)
                for (img in inlineImages) {
                    val cid = img.contentId.orEmpty()
                    val encodedName = encodeHeaderWord(img.filename)
                    append("\r\n--$relBoundary\r\n")
                    append("Content-Type: ${img.mimeType}; name=\"$encodedName\"\r\n")
                    append("Content-Transfer-Encoding: base64\r\n")
                    append("Content-ID: <$cid>\r\n")
                    append("Content-Disposition: inline; filename=\"$encodedName\"\r\n\r\n")
                    append(encodeBase64Mime(img.bytes))
                    append("\r\n")
                }
                append("--$relBoundary--\r\n")
            }
        } else {
            null
        }

        val topContentType: String
        val topBody: String

        when {
            fileAttachments.isNotEmpty() -> {
                topContentType = "multipart/mixed; boundary=\"$mixBoundary\""
                topBody = buildString {
                    append("--$mixBoundary\r\n")
                    if (relatedBody != null) {
                        append("Content-Type: multipart/related; type=\"multipart/alternative\"; boundary=\"$relBoundary\"\r\n\r\n")
                        append(relatedBody)
                    } else {
                        append("Content-Type: multipart/alternative; boundary=\"$altBoundary\"\r\n\r\n")
                        append(altBody)
                    }
                    for (att in fileAttachments) {
                        val encodedName = encodeHeaderWord(att.filename)
                        append("\r\n--$mixBoundary\r\n")
                        append("Content-Type: ${att.mimeType}; name=\"$encodedName\"\r\n")
                        append("Content-Transfer-Encoding: base64\r\n")
                        append("Content-Disposition: attachment; filename=\"$encodedName\"\r\n\r\n")
                        append(encodeBase64Mime(att.bytes))
                        append("\r\n")
                    }
                    append("--$mixBoundary--\r\n")
                }
            }
            relatedBody != null -> {
                topContentType = "multipart/related; type=\"multipart/alternative\"; boundary=\"$relBoundary\""
                topBody = relatedBody
            }
            else -> {
                topContentType = "multipart/alternative; boundary=\"$altBoundary\""
                topBody = altBody
            }
        }

        return buildString {
            append("MIME-Version: 1.0\r\n")
            append("Date: $dateHeader\r\n")
            append("Message-ID: $messageId\r\n")
            append("From: ${formatHeaderAddress(fromName, fromMail)}\r\n")
            append("To: ${formatHeaderAddress(toName, toMail)}\r\n")
            append("Subject: ${encodeHeaderWord(subject)}\r\n")
            append("Content-Type: $topContentType\r\n")
            append("\r\n")
            append(topBody)
        }
    }

    private fun formatHeaderAddress(name: String, email: String): String {
        if (name.isBlank()) return email
        return "${encodeHeaderWord(name)} <$email>"
    }

    fun encodeHeaderWord(value: String): String {
        if (value.isEmpty()) return ""
        val isAsciiSafe = value.all { it.code in 32..126 && it != '"' && it != '\\' }
        if (isAsciiSafe) return value
        val b64 = Base64.getEncoder().encodeToString(value.toByteArray(StandardCharsets.UTF_8))
        return "=?UTF-8?B?$b64?="
    }

    /** RFC 2045 Quoted-Printable encoder for UTF-8 text with 76-char soft line breaks. */
    fun encodeQuotedPrintable(text: String): String {
        val bytes = text.replace("\r\n", "\n").replace("\n", "\r\n").toByteArray(StandardCharsets.UTF_8)
        val out = StringBuilder(bytes.size + bytes.size / 4)
        var lineLen = 0

        fun appendToken(token: String) {
            if (lineLen + token.length > 75) {
                out.append("=\r\n")
                lineLen = 0
            }
            out.append(token)
            lineLen += token.length
        }

        var i = 0
        while (i < bytes.size) {
            val b = bytes[i].toInt() and 0xFF
            if (b == '\r'.code && i + 1 < bytes.size && (bytes[i + 1].toInt() and 0xFF) == '\n'.code) {
                out.append("\r\n")
                lineLen = 0
                i += 2
                continue
            }
            val isTrailingSpace = (b == 0x20 || b == 0x09) && (
                i + 1 >= bytes.size ||
                    (bytes[i + 1].toInt() and 0xFF) == '\r'.code ||
                    (bytes[i + 1].toInt() and 0xFF) == '\n'.code
                )
            val safeLiteral = !isTrailingSpace && ((b in 33..60) || (b in 62..126) || b == 0x20 || b == 0x09)
            if (safeLiteral) {
                appendToken(b.toChar().toString())
            } else {
                appendToken(String.format("=%02X", b))
            }
            i++
        }
        return out.toString()
    }

    private fun encodeBase64Mime(bytes: ByteArray): String =
        Base64.getMimeEncoder(76, "\r\n".toByteArray(StandardCharsets.US_ASCII)).encodeToString(bytes)
}
