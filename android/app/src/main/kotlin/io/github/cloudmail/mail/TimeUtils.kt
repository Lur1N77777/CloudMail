package io.github.cloudmail.mail

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

object TimeUtils {
    private val shanghaiZone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val timeOnlyFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)
    private val monthDayTimeFmt = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.CHINA)
    private val fullDateTimeFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
    private val sqliteFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)

    fun parseToInstant(raw: String?): Instant? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null

        runCatching { return Instant.parse(text) }
        runCatching { return OffsetDateTime.parse(text).toInstant() }
        runCatching { return ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant() }
        // Cloudflare Temp Email D1 timestamps are UTC SQLite strings: "yyyy-MM-dd HH:mm:ss"
        runCatching {
            val ldt = LocalDateTime.parse(text.take(19), sqliteFmt)
            return ldt.atZone(ZoneId.of("UTC")).toInstant()
        }
        // RFC2822 variants without day-of-week or with extra timezone comments like "(PST)"
        val cleaned = text.replace(Regex("\\s*\\([^)]*\\)\\s*$"), "").trim()
        runCatching { return ZonedDateTime.parse(cleaned, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant() }
        val rfcAlt = DateTimeFormatter.ofPattern("d MMM yyyy HH:mm:ss Z", Locale.US)
        runCatching { return ZonedDateTime.parse(cleaned, rfcAlt).toInstant() }
        val rfcAlt2 = DateTimeFormatter.ofPattern("EEE, d MMM yyyy HH:mm:ss Z", Locale.US)
        runCatching { return ZonedDateTime.parse(cleaned, rfcAlt2).toInstant() }
        return null
    }

    fun formatShanghaiRelative(raw: String?): String {
        val instant = parseToInstant(raw) ?: return raw?.trim().orEmpty().ifEmpty { "—" }
        val target = instant.atZone(shanghaiZone)
        val now = Instant.now().atZone(shanghaiZone)
        return when {
            target.toLocalDate() == now.toLocalDate() -> target.format(timeOnlyFmt)
            target.toLocalDate() == now.toLocalDate().minusDays(1) -> "昨天 ${target.format(timeOnlyFmt)}"
            target.year == now.year -> target.format(monthDayTimeFmt)
            else -> target.format(DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.CHINA))
        }
    }

    fun formatShanghaiFull(raw: String?): String {
        val instant = parseToInstant(raw) ?: return raw?.trim().orEmpty().ifEmpty { "—" }
        return "${instant.atZone(shanghaiZone).format(fullDateTimeFmt)} 上海时间"
    }

    fun toEpochMillis(raw: String?): Long = parseToInstant(raw)?.toEpochMilli() ?: 0L
}
