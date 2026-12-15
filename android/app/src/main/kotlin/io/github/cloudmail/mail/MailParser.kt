package io.github.cloudmail.mail

import io.github.cloudmail.data.Mailbox
import io.github.cloudmail.data.MailboxKind
import io.github.cloudmail.data.ParsedAttachment
import io.github.cloudmail.data.ParsedMail
import io.github.cloudmail.data.RawMail
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64

object MailParser {

    private val MIME_WORD_REGEX = Regex("""=\?([^?]+)\?([BbQq])\?([^?]*)\?=""")
    private val ADJACENT_MIME_WORD_REGEX = Regex("""(\?=)\s+(=\?)""")
    private val EMAIL_REGEX = Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""")
    private val SCRIPT_REGEX = Regex("""<script[^>]*>[\s\S]*?</script>""", RegexOption.IGNORE_CASE)
    private val STYLE_REGEX = Regex("""<style[^>]*>[\s\S]*?</style>""", RegexOption.IGNORE_CASE)
    private val IFRAME_REGEX = Regex("""<iframe[^>]*>[\s\S]*?</iframe>""", RegexOption.IGNORE_CASE)
    private val OBJECT_REGEX = Regex("""<object[^>]*>[\s\S]*?</object>""", RegexOption.IGNORE_CASE)
    private val EMBED_REGEX = Regex("""<embed[^>]*>[\s\S]*?</embed>""", RegexOption.IGNORE_CASE)
    private val ON_EVENT_DQ_REGEX = Regex("""\s+on[a-z]+\s*=\s*"[^"]*"""", RegexOption.IGNORE_CASE)
    private val ON_EVENT_SQ_REGEX = Regex("""\s+on[a-z]+\s*=\s*'[^']*'""", RegexOption.IGNORE_CASE)
    private val ON_EVENT_RAW_REGEX = Regex("""\s+on[a-z]+\s*=\s*[^\s>]+""", RegexOption.IGNORE_CASE)
    private val JS_URL_REGEX = Regex("""(href|src)\s*=\s*(['"])\s*javascript:[^'"]*\2""", RegexOption.IGNORE_CASE)

    private val DIRECT_CODE_PATTERNS = listOf(
        Regex("""(?:验证码|校验码|动态码|动态密码|验证代码|登录码|安全码)\s*(?:是|为|:|：)?\s*([A-Z0-9]{4,8})""", RegexOption.IGNORE_CASE),
        Regex("""(?:verification code|security code|one[- ]?time code|login code|passcode|otp)(?:\s+is|\s*[:：\-])\s*([A-Z0-9]{4,8})""", RegexOption.IGNORE_CASE),
    )
    private val CODE_KEYWORD_REGEX = Regex("""(验证码|校验码|动态码|verification|security code|one[- ]?time|passcode|otp)""", RegexOption.IGNORE_CASE)
    private val CODE_CANDIDATE_REGEX = Regex("""\b[A-Z0-9]{4,8}\b""", RegexOption.IGNORE_CASE)

    fun parseMail(rawMail: RawMail, defaultKind: MailboxKind = MailboxKind.Inbox): ParsedMail {
        parseSendPayload(rawMail, defaultKind)?.let { return it }

        val rawCandidate = rawMail.raw
        val sourceCandidate = rawMail.source
        val rawContent = when {
            looksLikeMimeSource(rawCandidate) -> rawCandidate
            looksLikeMimeSource(sourceCandidate) -> sourceCandidate
            rawCandidate.isNotBlank() -> rawCandidate
            else -> sourceCandidate
        }

        if (rawContent.isBlank()) {
            return ParsedMail(
                id = rawMail.id,
                messageId = rawMail.messageId,
                subject = decodeMimeWords(rawMail.subject).ifBlank { "(无内容)" },
                raw = "",
                createdAt = rawMail.createdAt,
                date = rawMail.createdAt,
                ownerAddress = rawMail.address,
                mailboxKind = defaultKind,
                metadata = rawMail.metadata,
            )
        }

        val (headersText, bodyText) = splitHeaderAndBody(rawContent)
        val headers = parseHeaders(headersText)

        val fromHeader = headers["from"].orEmpty()
        val toHeader = headers["to"].orEmpty()
        val subjectHeader = headers["subject"].orEmpty()
        val dateHeader = headers["date"].orEmpty()
        val messageIdHeader = headers["message-id"]?.trim()
        val referencesHeader = headers["references"]?.trim()?.ifBlank { null }

        val from = parseMailboxValue(fromHeader)
            ?: if (!looksLikeMimeSource(sourceCandidate)) parseMailboxValue(sourceCandidate) else null
        val to = parseAddressList(toHeader)
        val subject = decodeMimeWords(
            subjectHeader.ifBlank { rawMail.subject.orEmpty() }
        ).ifBlank { "(无主题)" }

        val extracted = extractMimeParts(headers, bodyText)
        val rawHtml = replaceCidSources(sanitizeMailHtml(extracted.html), extracted.attachments)
        val plainText = normalizePlainText(
            extracted.text.ifBlank { stripHtmlToText(rawHtml) }
        )

        return ParsedMail(
            id = rawMail.id,
            messageId = messageIdHeader?.ifBlank { null } ?: rawMail.messageId,
            references = referencesHeader,
            from = from,
            to = to,
            subject = subject,
            text = plainText,
            html = rawHtml,
            date = dateHeader.ifBlank { rawMail.createdAt },
            attachments = extracted.attachments,
            raw = rawContent,
            createdAt = rawMail.createdAt,
            ownerAddress = rawMail.address,
            mailboxKind = defaultKind,
            metadata = rawMail.metadata,
        )
    }

    private fun parseSendPayload(rawMail: RawMail, defaultKind: MailboxKind): ParsedMail? {
        val rawContent = rawMail.raw.ifBlank { rawMail.source }.trim()
        if (!rawContent.startsWith("{") || !rawContent.endsWith("}")) return null
        val obj = runCatching { JSONObject(rawContent) }.getOrNull() ?: return null

        val isSendLike = obj.optString("version") == "v2" ||
            obj.has("to_mail") ||
            obj.has("personalizations") ||
            obj.has("content") ||
            obj.has("from_mail")
        if (!isSendLike) return null

        val recipients = mutableListOf<Mailbox>()
        val toMail = obj.optString("to_mail").trim()
        val toName = obj.optString("to_name").trim()
        if (toMail.isNotEmpty()) {
            recipients.add(Mailbox(name = toName.ifEmpty { null }, address = toMail))
        }
        val personalizations = obj.optJSONArray("personalizations")
        if (personalizations != null) {
            for (i in 0 until personalizations.length()) {
                val p = personalizations.optJSONObject(i) ?: continue
                val toArr = p.optJSONArray("to") ?: continue
                for (j in 0 until toArr.length()) {
                    val r = toArr.optJSONObject(j) ?: continue
                    val email = r.optString("email").trim()
                    val name = r.optString("name").trim()
                    if (email.isNotEmpty() && recipients.none { it.address.equals(email, true) }) {
                        recipients.add(Mailbox(name = name.ifEmpty { null }, address = email))
                    }
                }
            }
        }

        val fromObj = obj.optJSONObject("from")
        val from = when {
            fromObj != null && fromObj.optString("email").isNotBlank() -> Mailbox(
                name = fromObj.optString("name").trim().ifEmpty { null },
                address = fromObj.optString("email").trim(),
            )
            obj.optString("from_mail").isNotBlank() -> Mailbox(
                name = obj.optString("from_name").trim().ifEmpty { null },
                address = obj.optString("from_mail").trim(),
            )
            !rawMail.address.isNullOrBlank() -> Mailbox(
                name = obj.optString("from_name").trim().ifEmpty { null },
                address = rawMail.address,
            )
            else -> null
        }

        var html = ""
        var text = ""
        val contentVal = obj.opt("content")
        when (contentVal) {
            is String -> {
                val isHtml = obj.optBoolean("is_html", false) ||
                    contentVal.trimStart().startsWith("<")
                if (isHtml) {
                    html = contentVal
                    text = stripHtmlToText(contentVal)
                } else {
                    text = contentVal
                }
            }
            is JSONArray -> {
                for (i in 0 until contentVal.length()) {
                    val item = contentVal.optJSONObject(i) ?: continue
                    val type = item.optString("type").lowercase()
                    val value = item.optString("value")
                    if (type == "text/html" && html.isEmpty()) html = value
                    if (type == "text/plain" && text.isEmpty()) text = value
                }
                if (text.isEmpty() && html.isNotEmpty()) {
                    text = stripHtmlToText(html)
                }
            }
        }

        val subject = decodeMimeWords(
            obj.optString("subject").trim().ifEmpty { rawMail.subject.orEmpty() }
        ).ifBlank { "(无主题)" }

        return ParsedMail(
            id = rawMail.id,
            messageId = rawMail.messageId,
            from = from,
            to = recipients,
            subject = subject,
            text = normalizePlainText(text),
            html = sanitizeMailHtml(html),
            date = rawMail.createdAt,
            raw = rawContent,
            createdAt = rawMail.createdAt,
            ownerAddress = rawMail.address,
            mailboxKind = defaultKind,
            metadata = rawMail.metadata,
        )
    }

    private data class ExtractedMime(
        val html: String = "",
        val text: String = "",
        val attachments: List<ParsedAttachment> = emptyList(),
    )

    private fun extractMimeParts(headers: Map<String, String>, bodyText: String, depth: Int = 0): ExtractedMime {
        if (depth > 8) return ExtractedMime()
        val contentType = headers["content-type"].orEmpty()
        val transferEncoding = headers["content-transfer-encoding"].orEmpty()
        val disposition = headers["content-disposition"].orEmpty()
        val contentId = headers["content-id"]?.trim()?.removePrefix("<")?.removeSuffix(">")?.ifBlank { null }

        if (contentType.contains("multipart/", ignoreCase = true)) {
            val boundary = parseHeaderParam(contentType, "boundary")
            if (boundary.isNotEmpty()) {
                var html = ""
                var text = ""
                val attachments = mutableListOf<ParsedAttachment>()
                for (segment in splitMultipartBody(bodyText, boundary)) {
                    val (subHeadersText, subBody) = splitHeaderAndBody(segment)
                    val subHeaders = parseHeaders(subHeadersText)
                    val part = extractMimeParts(subHeaders, subBody, depth + 1)
                    if (html.isEmpty() && part.html.isNotEmpty()) html = part.html
                    if (text.isEmpty() && part.text.isNotEmpty()) text = part.text
                    attachments.addAll(part.attachments)
                }
                return ExtractedMime(html = html, text = text, attachments = attachments)
            }
        }

        val mimeType = contentType.substringBefore(';').trim().lowercase().ifEmpty { "text/plain" }
        val isExplicitAttachment = disposition.contains("attachment", ignoreCase = true)
        val isInlineBinary = contentId != null && !mimeType.startsWith("text/")
        val isNonTextPart = !mimeType.startsWith("text/") && contentType.isNotBlank()

        if (isExplicitAttachment || isInlineBinary || isNonTextPart) {
            val bytes = decodeBodyToBytes(bodyText, transferEncoding)
            val filename = decodeMimeWords(
                parseHeaderParam(disposition, "filename")
                    .ifBlank { parseHeaderParam(contentType, "name") }
                    .ifBlank { contentId ?: "attachment" }
            )
            return ExtractedMime(
                attachments = listOf(
                    ParsedAttachment(
                        filename = filename,
                        mimeType = mimeType,
                        content = bytes,
                        contentId = contentId,
                        size = bytes.size,
                    )
                )
            )
        }

        val charset = parseHeaderParam(contentType, "charset").ifBlank { "utf-8" }
        val decoded = decodeMimeTextBody(bodyText, transferEncoding, charset)

        return when {
            mimeType == "text/html" -> ExtractedMime(
                html = decoded,
                text = stripHtmlToText(decoded),
            )
            mimeType == "text/plain" -> ExtractedMime(text = decoded)
            decoded.contains("<html", true) || decoded.contains("<body", true) || decoded.contains("<table", true) -> {
                ExtractedMime(html = decoded, text = stripHtmlToText(decoded))
            }
            else -> ExtractedMime(text = decoded)
        }
    }

    private fun replaceCidSources(html: String, attachments: List<ParsedAttachment>): String {
        if (html.isEmpty() || attachments.isEmpty()) return html
        var result = html
        for (att in attachments) {
            val cid = att.contentId ?: continue
            val bytes = att.content ?: continue
            val base64 = Base64.getEncoder().encodeToString(bytes)
            val dataUri = "data:${att.mimeType};base64,$base64"
            result = result.replace(Regex("cid:${Regex.escape(cid)}", RegexOption.IGNORE_CASE), dataUri)
        }
        return result
    }

    fun sanitizeMailHtml(html: String): String {
        if (html.isBlank()) return ""
        return html
            .replace(SCRIPT_REGEX, "")
            .replace(IFRAME_REGEX, "")
            .replace(OBJECT_REGEX, "")
            .replace(EMBED_REGEX, "")
            .replace(ON_EVENT_DQ_REGEX, "")
            .replace(ON_EVENT_SQ_REGEX, "")
            .replace(ON_EVENT_RAW_REGEX, "")
            .replace(JS_URL_REGEX, "$1=\"#\"")
    }

    fun stripHtmlToText(html: String): String {
        if (html.isBlank()) return ""
        val noStyleScript = html
            .replace(STYLE_REGEX, "")
            .replace(SCRIPT_REGEX, "")
        val withBreaks = noStyleScript
            .replace(Regex("<(br|/p|/div|/li|/tr|/h\\d)[^>]*>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<li[^>]*>", RegexOption.IGNORE_CASE), "• ")
            .replace(Regex("</td>\\s*<td[^>]*>", RegexOption.IGNORE_CASE), " | ")
            .replace(Regex("<[^>]+>"), " ")
        return normalizePlainText(decodeHtmlEntities(withBreaks))
    }

    fun decodeHtmlEntities(value: String): String {
        var out = value
            .replace("&nbsp;", " ", ignoreCase = true)
            .replace("&amp;", "&", ignoreCase = true)
            .replace("&lt;", "<", ignoreCase = true)
            .replace("&gt;", ">", ignoreCase = true)
            .replace("&quot;", "\"", ignoreCase = true)
            .replace("&#39;", "'")
            .replace("&apos;", "'", ignoreCase = true)
        out = Regex("&#(\\d+);").replace(out) { m ->
            m.groupValues[1].toIntOrNull()?.let { runCatching { String(Character.toChars(it)) }.getOrNull() } ?: m.value
        }
        out = Regex("&#x([0-9A-Fa-f]+);").replace(out) { m ->
            m.groupValues[1].toIntOrNull(16)?.let { runCatching { String(Character.toChars(it)) }.getOrNull() } ?: m.value
        }
        return out
    }

    fun decodeMimeWords(value: String?): String {
        if (value.isNullOrBlank()) return ""
        val joined = ADJACENT_MIME_WORD_REGEX.replace(value, "$1$2")
        val decoded = MIME_WORD_REGEX.replace(joined) { match ->
            val charset = match.groupValues[1]
            val encoding = match.groupValues[2].uppercase()
            val payload = match.groupValues[3]
            runCatching {
                val bytes = if (encoding == "B") {
                    decodeBase64Lenient(payload)
                } else {
                    decodeQuotedPrintableToBytes(payload.replace('_', ' '))
                }
                decodeBytesToText(bytes, charset)
            }.getOrDefault(match.value)
        }
        return normalizePlainText(decoded).ifEmpty { value.trim() }
    }

    fun resolveCharset(name: String?): Charset {
        val raw = name?.trim()?.trim('"', '\'')?.lowercase().orEmpty()
        val mapped = when (raw) {
            "", "utf8", "utf-8" -> "UTF-8"
            "gb2312", "gbk", "gb_2312", "gb_2312-80", "csgb2312", "x-gbk", "cp936", "ms936", "gb18030" -> "GB18030"
            "big5", "big5-hkscs", "csbig5" -> "Big5"
            "latin1", "iso-8859-1", "iso_8859-1" -> "ISO-8859-1"
            "win-1252", "windows-1252", "cp1252" -> "windows-1252"
            else -> raw
        }
        return runCatching { Charset.forName(mapped) }.getOrDefault(StandardCharsets.UTF_8)
    }

    fun decodeBytesToText(bytes: ByteArray, charsetName: String?): String {
        val charset = resolveCharset(charsetName)
        return runCatching { String(bytes, charset) }
            .getOrElse { String(bytes, StandardCharsets.UTF_8) }
    }

    private fun decodeMimeTextBody(bodyText: String, transferEncoding: String, charsetName: String): String {
        val encoding = transferEncoding.lowercase()
        val decoded = when {
            encoding.contains("base64") -> {
                runCatching { decodeBytesToText(decodeBase64Lenient(bodyText), charsetName) }
                    .getOrDefault(bodyText)
            }
            encoding.contains("quoted-printable") -> {
                decodeBytesToText(decodeQuotedPrintableToBytes(bodyText), charsetName)
            }
            else -> {
                val cs = resolveCharset(charsetName)
                if (cs != StandardCharsets.UTF_8 && bodyText.all { it.code <= 255 }) {
                    // Preserve raw 8-bit bytes encoded as ISO-8859-1 in JSON string
                    String(bodyText.toByteArray(StandardCharsets.ISO_8859_1), cs)
                } else {
                    bodyText
                }
            }
        }
        return decoded.replace("\r\n", "\n").trim()
    }

    private fun decodeBodyToBytes(bodyText: String, transferEncoding: String): ByteArray {
        val encoding = transferEncoding.lowercase()
        return when {
            encoding.contains("base64") -> runCatching { decodeBase64Lenient(bodyText) }.getOrDefault(ByteArray(0))
            encoding.contains("quoted-printable") -> decodeQuotedPrintableToBytes(bodyText)
            else -> bodyText.toByteArray(StandardCharsets.ISO_8859_1)
        }
    }

    private fun decodeBase64Lenient(input: String): ByteArray {
        val cleaned = input.replace(Regex("\\s+"), "").replace('-', '+').replace('_', '/')
        val pad = (4 - (cleaned.length % 4)) % 4
        return Base64.getDecoder().decode(cleaned + "=".repeat(pad))
    }

    private fun decodeQuotedPrintableToBytes(input: String): ByteArray {
        val unfolded = input.replace(Regex("=\\r?\\n"), "")
        val out = ByteArrayOutputStream(unfolded.length)
        var i = 0
        while (i < unfolded.length) {
            val ch = unfolded[i]
            if (ch == '=' && i + 2 < unfolded.length) {
                val hex = unfolded.substring(i + 1, i + 3)
                val b = hex.toIntOrNull(16)
                if (b != null) {
                    out.write(b)
                    i += 3
                    continue
                }
            }
            if (ch.code <= 0xFF) {
                out.write(ch.code)
            } else {
                out.write(ch.toString().toByteArray(StandardCharsets.UTF_8))
            }
            i++
        }
        return out.toByteArray()
    }

    private fun splitHeaderAndBody(raw: String): Pair<String, String> {
        val sep = Regex("\\r?\\n\\r?\\n").find(raw) ?: return "" to raw
        return raw.substring(0, sep.range.first) to raw.substring(sep.range.last + 1)
    }

    private fun parseHeaders(headersText: String): Map<String, String> {
        if (headersText.isBlank()) return emptyMap()
        val unfolded = headersText.replace(Regex("\\r?\\n[ \\t]+"), " ")
        val map = LinkedHashMap<String, String>()
        for (line in unfolded.split(Regex("\\r?\\n"))) {
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            val key = line.substring(0, idx).trim().lowercase()
            val value = line.substring(idx + 1).trim()
            if (key.isEmpty()) continue
            map[key] = if (map.containsKey(key)) "${map[key]}, $value" else value
        }
        return map
    }

    private fun parseHeaderParam(headerValue: String, paramName: String): String {
        if (headerValue.isBlank()) return ""
        // RFC2231 extended parameter e.g. filename*=UTF-8''%E6%B5%8B%E8%AF%95.txt
        val extRegex = Regex("""${Regex.escape(paramName)}\*\s*=\s*(?:"([^"]+)"|([^;\s]+))""", RegexOption.IGNORE_CASE)
        extRegex.find(headerValue)?.let { m ->
            val raw = (m.groupValues[1].ifEmpty { m.groupValues[2] }).trim()
            val parts = raw.split("'", limit = 3)
            if (parts.size == 3) {
                return decodePercentEncoded(parts[2], parts[0])
            }
        }
        val stdRegex = Regex("""${Regex.escape(paramName)}\s*=\s*(?:"([^"]+)"|([^;\s]+))""", RegexOption.IGNORE_CASE)
        val match = stdRegex.find(headerValue) ?: return ""
        return (match.groupValues[1].ifEmpty { match.groupValues[2] }).trim()
    }

    private fun decodePercentEncoded(value: String, charsetName: String): String {
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < value.length) {
            if (value[i] == '%' && i + 2 < value.length) {
                val b = value.substring(i + 1, i + 3).toIntOrNull(16)
                if (b != null) {
                    out.write(b)
                    i += 3
                    continue
                }
            }
            out.write(value[i].code)
            i++
        }
        return decodeBytesToText(out.toByteArray(), charsetName)
    }

    private fun splitMultipartBody(bodyText: String, boundary: String): List<String> {
        val normalized = bodyText.replace("\r\n", "\n")
        val marker = "--$boundary"
        val endMarker = "--$boundary--"
        val segments = mutableListOf<String>()
        var cursor = normalized.indexOf(marker)
        while (cursor >= 0) {
            cursor += marker.length
            if (normalized.startsWith("--", cursor)) break
            if (cursor < normalized.length && normalized[cursor] == '\n') cursor++
            val next = normalized.indexOf("\n$marker", cursor)
            val end = if (next >= 0) next else normalized.indexOf(endMarker, cursor)
            val chunk = if (end >= 0) normalized.substring(cursor, end) else normalized.substring(cursor)
            val trimmed = chunk.trim()
            if (trimmed.isNotEmpty()) segments.add(trimmed)
            if (next < 0) break
            cursor = next + 1
        }
        return segments
    }

    private fun looksLikeMimeSource(value: String?): Boolean {
        if (value.isNullOrBlank()) return false
        return Regex("""(^|\n)(from|subject|to|date|content-type|mime-version|received):""", RegexOption.IGNORE_CASE)
            .containsMatchIn(value.take(2000))
    }

    private fun splitAddressHeader(value: String): List<String> {
        val items = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuote = false
        var angleDepth = 0
        for (i in value.indices) {
            val ch = value[i]
            if (ch == '"' && (i == 0 || value[i - 1] != '\\')) {
                inQuote = !inQuote
                cur.append(ch)
                continue
            }
            if (!inQuote) {
                when (ch) {
                    '<' -> angleDepth++
                    '>' -> if (angleDepth > 0) angleDepth--
                    ',', ';' -> if (angleDepth == 0) {
                        val s = cur.toString().trim()
                        if (s.isNotEmpty()) items.add(s)
                        cur.setLength(0)
                        continue
                    }
                }
            }
            cur.append(ch)
        }
        val tail = cur.toString().trim()
        if (tail.isNotEmpty()) items.add(tail)
        return items
    }

    fun parseMailboxValue(value: String?): Mailbox? {
        val cleaned = normalizePlainText(value?.replace(Regex("\\s+"), " ").orEmpty())
        if (cleaned.isEmpty()) return null
        val angleMatch = Regex("""^(.*?)<([^>]+)>""").find(cleaned)
        if (angleMatch != null) {
            val address = angleMatch.groupValues[2].trim()
            val name = decodeMimeWords(angleMatch.groupValues[1].trim().trim('"', '\''))
            return Mailbox(
                name = name.takeIf { it.isNotBlank() && !it.equals(address, true) },
                address = address,
            )
        }
        val emailMatch = EMAIL_REGEX.find(cleaned)
        if (emailMatch != null) {
            val address = emailMatch.value.trim()
            val name = decodeMimeWords(cleaned.replace(address, "").replace(Regex("[<>()\"']"), "").trim())
            return Mailbox(
                name = name.takeIf { it.isNotBlank() && !it.equals(address, true) },
                address = address,
            )
        }
        return Mailbox(name = decodeMimeWords(cleaned))
    }

    private fun parseAddressList(value: String?): List<Mailbox> {
        if (value.isNullOrBlank()) return emptyList()
        val seen = HashSet<String>()
        val list = mutableListOf<Mailbox>()
        for (item in splitAddressHeader(value)) {
            val mb = parseMailboxValue(item) ?: continue
            val key = (mb.address ?: mb.name)?.lowercase() ?: continue
            if (seen.add(key)) list.add(mb)
        }
        return list
    }

    fun normalizePlainText(text: String): String =
        text.replace("\r\n", "\n")
            .replace('\u00A0', ' ')
            .replace(Regex("[ \t]+\n"), "\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()

    fun getMailBodyText(mail: ParsedMail): String {
        val text = normalizePlainText(mail.text)
        if (text.isNotEmpty()) return text
        val htmlText = stripHtmlToText(mail.html)
        if (htmlText.isNotEmpty()) return htmlText
        return normalizePlainText(mail.raw)
    }

    fun getMailPreview(mail: ParsedMail, maxLength: Int = 110): String {
        val text = getMailBodyText(mail).replace(Regex("\\s+"), " ").trim()
        return if (text.length <= maxLength) text else "${text.take(maxLength).trim()}…"
    }

    fun getSenderDisplay(mail: ParsedMail): String {
        val fromName = mail.from?.name?.trim().orEmpty()
        val fromAddr = mail.from?.address?.trim().orEmpty()
        if (fromName.isNotEmpty()) return fromName
        if (fromAddr.isNotEmpty()) return fromAddr
        if (mail.mailboxKind == MailboxKind.Sendbox) return mail.ownerAddress.orEmpty().ifBlank { "未知发件人" }
        return "未知发件人"
    }

    fun formatMailboxDisplay(mailbox: Mailbox?, addressFirst: Boolean = false): String {
        val name = mailbox?.name?.trim().orEmpty()
        val address = mailbox?.address?.trim().orEmpty()
        if (name.isNotEmpty() && address.isNotEmpty() && !name.equals(address, true)) {
            return if (addressFirst) "$address · $name" else "$name <$address>"
        }
        return address.ifEmpty { name }
    }

    fun getRecipientsDisplay(mail: ParsedMail, preferOwner: Boolean = false): String {
        if (preferOwner && !mail.ownerAddress.isNullOrBlank()) return mail.ownerAddress
        val joined = mail.to.mapNotNull { formatMailboxDisplay(it).ifBlank { null } }.joinToString(", ")
        return joined.ifBlank { mail.ownerAddress.orEmpty() }
    }

    fun getVerificationCode(mail: ParsedMail): String? {
        extractAiCode(mail.metadata)?.let { return it.uppercase() }

        val bodyText = getMailBodyText(mail)
        val directSources = listOf(bodyText, mail.subject)
        for (source in directSources) {
            for (pattern in DIRECT_CODE_PATTERNS) {
                val match = pattern.find(source)
                if (match != null) return match.groupValues[1].uppercase()
            }
        }

        val corpus = "${mail.subject}\n$bodyText"
        if (CODE_KEYWORD_REGEX.containsMatchIn(corpus)) {
            val candidates = CODE_CANDIDATE_REGEX.findAll(corpus).map { it.value }.toList()
            val withDigit = candidates.firstOrNull { c -> c.any { it.isDigit() } }
            if (withDigit != null) return withDigit.uppercase()
            if (candidates.isNotEmpty()) return candidates.first().uppercase()
        }
        return null
    }

    private fun extractAiCode(metadata: String?): String? {
        if (metadata.isNullOrBlank()) return null
        return runCatching {
            val root = JSONObject(metadata)
            val aiRaw = root.opt("ai_extract") ?: return null
            val aiObj = when (aiRaw) {
                is JSONObject -> aiRaw
                is String -> JSONObject(aiRaw)
                else -> return null
            }
            val type = aiObj.optString("type")
            val result = aiObj.optString("result").trim()
            val resultText = aiObj.optString("result_text").trim()
            if (type == "auth_code" && result.isNotEmpty()) return result
            val merged = listOf(result, resultText).filter { it.isNotEmpty() }.joinToString(" ")
            if (merged.isEmpty()) return null
            CODE_CANDIDATE_REGEX.find(merged)?.value?.uppercase()
        }.getOrNull()
    }

    fun buildReadKey(mail: ParsedMail): String {
        val mid = mail.messageId?.trim()?.removePrefix("<")?.removeSuffix(">")?.lowercase().orEmpty()
        if (mid.isNotEmpty()) return "mid:${sha256Hex(mid)}"
        val recipients = mail.to.mapNotNull { it.address?.trim()?.lowercase() }.sorted().joinToString(",")
        val payload = listOf(
            mail.from?.address?.trim()?.lowercase().orEmpty(),
            recipients,
            mail.subject.trim().lowercase().take(200),
            TimeUtils.toEpochMillis(mail.date.ifBlank { mail.createdAt }).toString(),
            getMailBodyText(mail).take(300).lowercase(),
        ).joinToString("|")
        return "fp:${sha256Hex(payload)}"
    }

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
