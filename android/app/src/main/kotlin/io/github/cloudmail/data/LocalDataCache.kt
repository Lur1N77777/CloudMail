package io.github.cloudmail.data

import android.content.Context
import io.github.cloudmail.mail.MailParser
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Persistent local JSON file cache scoped by Worker URL.
 * Allows instant cold-start rendering of previously fetched mails, addresses, and statistics
 * while fresh data syncs asynchronously in the background.
 */
class LocalDataCache(context: Context) {
    private val cacheDir = File(context.applicationContext.filesDir, "cloudmail_cache_v1").apply {
        mkdirs()
    }

    data class CachedMails(
        val mails: List<ParsedMail>,
        val totalCount: Int,
    )

    data class CachedAddresses(
        val addresses: List<AdminAddress>,
        val totalCount: Int,
    )

    private fun scopeFile(workerUrl: String, name: String): File {
        val hash = MailParser.sha256Hex(CloudMailApi.normalizeUrl(workerUrl).lowercase().ifBlank { "default" }).take(16)
        return File(cacheDir, "${hash}_$name.json")
    }

    private fun writeAtomically(file: File, content: String) {
        runCatching {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(content, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(content, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    fun loadMails(workerUrl: String, kind: MailboxKind): CachedMails? {
        if (workerUrl.isBlank()) return null
        val file = scopeFile(workerUrl, "mails_${kind.name.lowercase()}")
        if (!file.exists()) return null
        return runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val totalCount = root.optInt("count", 0)
            val arr = root.optJSONArray("items") ?: JSONArray()
            val list = buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val fromObj = o.optJSONObject("from")
                    val from = fromObj?.let {
                        Mailbox(
                            name = it.optString("name").ifBlank { null },
                            address = it.optString("address").ifBlank { null },
                        )
                    }
                    val toArr = o.optJSONArray("to") ?: JSONArray()
                    val toList = buildList(toArr.length()) {
                        for (j in 0 until toArr.length()) {
                            val t = toArr.optJSONObject(j) ?: continue
                            add(
                                Mailbox(
                                    name = t.optString("name").ifBlank { null },
                                    address = t.optString("address").ifBlank { null },
                                )
                            )
                        }
                    }
                    val attArr = o.optJSONArray("attachments") ?: JSONArray()
                    val attachments = buildList(attArr.length()) {
                        for (j in 0 until attArr.length()) {
                            val a = attArr.optJSONObject(j) ?: continue
                            add(
                                ParsedAttachment(
                                    filename = a.optString("filename"),
                                    mimeType = a.optString("mimeType", "application/octet-stream"),
                                    size = a.optInt("size", 0),
                                )
                            )
                        }
                    }
                    add(
                        ParsedMail(
                            id = o.optLong("id", 0L),
                            messageId = o.optString("messageId").ifBlank { null },
                            from = from,
                            to = toList,
                            subject = o.optString("subject", "(无主题)"),
                            text = o.optString("text"),
                            html = o.optString("html"),
                            date = o.optString("date"),
                            attachments = attachments,
                            raw = o.optString("raw"),
                            createdAt = o.optString("createdAt"),
                            ownerAddress = o.optString("ownerAddress").ifBlank { null },
                            mailboxKind = kind,
                            metadata = o.optString("metadata").ifBlank { null },
                        )
                    )
                }
            }
            CachedMails(mails = list, totalCount = maxOf(totalCount, list.size))
        }.getOrNull()
    }

    fun saveMails(workerUrl: String, kind: MailboxKind, mails: List<ParsedMail>, totalCount: Int) {
        if (workerUrl.isBlank()) return
        val file = scopeFile(workerUrl, "mails_${kind.name.lowercase()}")
        val arr = JSONArray()
        for (m in mails.take(MAX_CACHED_MAILS)) {
            val obj = JSONObject()
                .put("id", m.id)
                .put("messageId", m.messageId.orEmpty())
                .put("subject", m.subject)
                .put("text", m.text.take(MAX_TEXT_LEN))
                .put("html", m.html.take(MAX_HTML_LEN))
                .put("date", m.date)
                // Skip duplicating giant raw MIME when text/html already parsed
                .put("raw", if (m.html.isBlank() && m.text.isBlank()) m.raw.take(MAX_TEXT_LEN) else "")
                .put("createdAt", m.createdAt)
                .put("ownerAddress", m.ownerAddress.orEmpty())
                .put("metadata", m.metadata.orEmpty())

            if (m.from != null) {
                obj.put(
                    "from",
                    JSONObject()
                        .put("name", m.from.name.orEmpty())
                        .put("address", m.from.address.orEmpty())
                )
            }
            val toArr = JSONArray()
            for (t in m.to) {
                toArr.put(
                    JSONObject()
                        .put("name", t.name.orEmpty())
                        .put("address", t.address.orEmpty())
                )
            }
            obj.put("to", toArr)

            val attArr = JSONArray()
            for (a in m.attachments) {
                attArr.put(
                    JSONObject()
                        .put("filename", a.filename)
                        .put("mimeType", a.mimeType)
                        .put("size", a.size)
                )
            }
            obj.put("attachments", attArr)
            arr.put(obj)
        }
        val root = JSONObject()
            .put("count", totalCount)
            .put("items", arr)
        writeAtomically(file, root.toString())
    }

    fun loadAddresses(workerUrl: String): CachedAddresses? {
        if (workerUrl.isBlank()) return null
        val file = scopeFile(workerUrl, "addresses")
        if (!file.exists()) return null
        return runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val totalCount = root.optInt("count", 0)
            val arr = root.optJSONArray("items") ?: JSONArray()
            val list = buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        AdminAddress(
                            id = o.optLong("id", 0L),
                            name = o.optString("name"),
                            mailCount = o.optInt("mailCount", 0),
                            sendCount = o.optInt("sendCount", 0),
                            createdAt = o.optString("createdAt").ifBlank { null },
                            updatedAt = o.optString("updatedAt").ifBlank { null },
                            userId = o.optString("userId").ifBlank { null },
                            userName = o.optString("userName").ifBlank { null },
                            userEmail = o.optString("userEmail").ifBlank { null },
                        )
                    )
                }
            }
            CachedAddresses(addresses = list, totalCount = maxOf(totalCount, list.size))
        }.getOrNull()
    }

    fun saveAddresses(workerUrl: String, addresses: List<AdminAddress>, totalCount: Int) {
        if (workerUrl.isBlank()) return
        val file = scopeFile(workerUrl, "addresses")
        val arr = JSONArray()
        for (a in addresses.take(MAX_CACHED_ADDRESSES)) {
            arr.put(
                JSONObject()
                    .put("id", a.id)
                    .put("name", a.name)
                    .put("mailCount", a.mailCount)
                    .put("sendCount", a.sendCount)
                    .put("createdAt", a.createdAt.orEmpty())
                    .put("updatedAt", a.updatedAt.orEmpty())
                    .put("userId", a.userId.orEmpty())
                    .put("userName", a.userName.orEmpty())
                    .put("userEmail", a.userEmail.orEmpty())
            )
        }
        val root = JSONObject()
            .put("count", totalCount)
            .put("items", arr)
        writeAtomically(file, root.toString())
    }

    fun loadStatistics(workerUrl: String): AdminStatistics? {
        if (workerUrl.isBlank()) return null
        val file = scopeFile(workerUrl, "statistics")
        if (!file.exists()) return null
        return runCatching {
            val o = JSONObject(file.readText(Charsets.UTF_8))
            AdminStatistics(
                addressCount = o.optInt("addressCount", 0),
                mailCount = o.optInt("mailCount", 0),
                sendCount = o.optInt("sendCount", 0),
                unknownMailCount = o.optInt("unknownMailCount", 0),
                activeAddressCount7Days = o.optInt("activeAddressCount7Days", 0),
                activeAddressCount30Days = o.optInt("activeAddressCount30Days", 0),
                userCount = o.optInt("userCount", 0),
            )
        }.getOrNull()
    }

    fun saveStatistics(workerUrl: String, stats: AdminStatistics) {
        if (workerUrl.isBlank()) return
        val file = scopeFile(workerUrl, "statistics")
        val o = JSONObject()
            .put("addressCount", stats.addressCount)
            .put("mailCount", stats.mailCount)
            .put("sendCount", stats.sendCount)
            .put("unknownMailCount", stats.unknownMailCount)
            .put("activeAddressCount7Days", stats.activeAddressCount7Days)
            .put("activeAddressCount30Days", stats.activeAddressCount30Days)
            .put("userCount", stats.userCount)
        writeAtomically(file, o.toString())
    }

    fun getCacheSizeBytes(): Long {
        return runCatching {
            cacheDir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
        }.getOrDefault(0L)
    }

    fun clearAllCache() {
        runCatching {
            cacheDir.listFiles()?.forEach { it.delete() }
        }
    }

    companion object {
        private const val MAX_CACHED_MAILS = 300
        private const val MAX_CACHED_ADDRESSES = 300
        private const val MAX_TEXT_LEN = 32_000
        private const val MAX_HTML_LEN = 180_000
    }
}
