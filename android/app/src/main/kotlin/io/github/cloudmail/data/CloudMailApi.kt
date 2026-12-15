package io.github.cloudmail.data

import io.github.cloudmail.mail.MailParser
import io.github.cloudmail.mail.MimeMailBuilder
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

class ApiException(
    message: String,
    val statusCode: Int = 0,
    val path: String = "",
) : IOException(message)

object CloudMailApi {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    fun normalizeUrl(raw: String): String = raw.trim().trimEnd('/')

    private suspend fun executeRequest(
        profile: WorkerProfile,
        path: String,
        method: String = "GET",
        bodyJson: JSONObject? = null,
        adminAuth: Boolean = false,
        jwt: String? = null,
    ): String = withContext(Dispatchers.IO) {
        val baseUrl = normalizeUrl(profile.workerUrl)
        if (baseUrl.isBlank() || baseUrl.toHttpUrlOrNull() == null) {
            throw ApiException("Worker 地址格式无效，请检查是否以 https:// 开头", path = path)
        }

        val url = "$baseUrl$path"
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("x-lang", "zh")

        if (profile.sitePassword.isNotBlank()) {
            reqBuilder.header("x-custom-auth", profile.sitePassword.trim())
        }
        if (adminAuth && profile.adminPassword.isNotBlank()) {
            reqBuilder.header("x-admin-auth", profile.adminPassword.trim())
        }
        if (!jwt.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer $jwt")
            reqBuilder.header("x-user-token", jwt)
        }

        val body = bodyJson?.toString()?.toRequestBody(jsonMediaType)
        when (method.uppercase()) {
            "GET" -> reqBuilder.get()
            "POST" -> reqBuilder.post(body ?: "{}".toRequestBody(jsonMediaType))
            "PUT" -> reqBuilder.put(body ?: "{}".toRequestBody(jsonMediaType))
            "DELETE" -> if (body != null) reqBuilder.delete(body) else reqBuilder.delete()
            else -> reqBuilder.method(method, body)
        }

        try {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val serverMsg = runCatching {
                        val errObj = JSONObject(text)
                        errObj.optString("message").ifBlank { errObj.optString("error") }
                    }.getOrNull().orEmpty()
                    val msg = when {
                        serverMsg.isNotBlank() -> serverMsg
                        resp.code == 401 || resp.code == 403 -> "认证失败（HTTP ${resp.code}），请检查管理员密码或站点密码"
                        text.isNotBlank() -> "HTTP ${resp.code}: ${text.take(180)}"
                        else -> "HTTP ${resp.code}"
                    }
                    throw ApiException(msg, statusCode = resp.code, path = path)
                }
                text
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException("网络请求失败：${e.message ?: e.javaClass.simpleName}", path = path)
        }
    }

    suspend fun fetchSettings(profile: WorkerProfile): SiteSettings {
        var lastError: Exception? = null
        for (path in listOf("/open_api/settings", "/api/settings")) {
            try {
                val raw = executeRequest(profile, path)
                val obj = JSONObject(raw)
                val domains = obj.optJSONArray("domains").toStringList()
                    .ifEmpty { obj.optJSONArray("defaultDomains").toStringList() }
                return SiteSettings(
                    title = obj.optString("title"),
                    prefix = obj.optString("prefix"),
                    minAddressLen = obj.optInt("minAddressLen", 1),
                    maxAddressLen = obj.optInt("maxAddressLen", 30),
                    needAuth = obj.optBoolean("needAuth", false),
                    domains = domains,
                    domainLabels = obj.optJSONArray("domainLabels").toStringList(),
                    defaultDomains = obj.optJSONArray("defaultDomains").toStringList(),
                    randomSubdomainDomains = obj.optJSONArray("randomSubdomainDomains").toStringList(),
                    enableSendMail = obj.optBoolean("enableSendMail", false),
                    enableAddressPassword = obj.optBoolean("enableAddressPassword", false),
                    enableCreateAddressSubdomainMatch = obj.optBoolean("enableCreateAddressSubdomainMatch", false),
                    version = obj.optString("version"),
                    rawJson = raw,
                )
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: ApiException("获取站点配置失败")
    }

    suspend fun verifyAdminLogin(profile: WorkerProfile): AdminStatistics {
        val pwd = profile.adminPassword.trim()
        if (pwd.isEmpty()) throw ApiException("请输入管理员密码")

        // Prefer verifying via /admin/statistics with x-admin-auth (gives stats immediately)
        try {
            return fetchAdminStatistics(profile)
        } catch (headerErr: ApiException) {
            if (headerErr.statusCode == 401 || headerErr.statusCode == 403) {
                throw headerErr
            }
            // Fallback to /open_api/admin_login
            try {
                executeRequest(
                    profile = profile,
                    path = "/open_api/admin_login",
                    method = "POST",
                    bodyJson = JSONObject().put("password", MailParser.sha256Hex(pwd)),
                )
                return AdminStatistics()
            } catch (_: Exception) {
                throw headerErr
            }
        }
    }

    suspend fun fetchAdminStatistics(profile: WorkerProfile): AdminStatistics {
        val raw = executeRequest(profile, "/admin/statistics", adminAuth = true)
        val obj = JSONObject(raw)
        return AdminStatistics(
            addressCount = obj.optIntAny("address_count", "addressCount"),
            mailCount = obj.optIntAny("mail_count", "mailCount"),
            sendCount = obj.optIntAny("send_count", "sendMailCount"),
            unknownMailCount = obj.optIntAny("unknow_mail_count", "unknowMailCount", "unknownMailCount"),
            activeAddressCount7Days = obj.optIntAny("activeAddressCount7days", "active_address_count_7d"),
            activeAddressCount30Days = obj.optIntAny("activeAddressCount30days", "active_address_count_30d"),
            userCount = obj.optIntAny("userCount", "user_count"),
        )
    }

    suspend fun fetchAdminAddresses(
        profile: WorkerProfile,
        limit: Int = 50,
        offset: Int = 0,
        query: String = "",
        userId: String? = null,
    ): AdminAddressPage {
        val qs = buildString {
            append("limit=$limit&offset=$offset")
            if (query.isNotBlank()) append("&query=${encodeParam(query.trim())}")
            if (!userId.isNullOrBlank() && userId != "all") append("&user_id=${encodeParam(userId)}")
        }
        val raw = executeRequest(profile, "/admin/address?$qs", adminAuth = true)
        return parseAddressPage(raw, limit, offset)
    }

    suspend fun fetchAdminUsers(
        profile: WorkerProfile,
        limit: Int = 100,
        offset: Int = 0,
    ): AdminUserPage {
        val raw = executeRequest(profile, "/admin/users?limit=$limit&offset=$offset", adminAuth = true)
        val trimmed = raw.trim()
        val arr = if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed).optJSONArray("results") ?: JSONArray()
        val count = if (trimmed.startsWith("{")) JSONObject(trimmed).optInt("count", arr.length()) else arr.length()
        val users = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    AdminUser(
                        id = o.opt("id")?.toString().orEmpty(),
                        name = o.optString("name").ifBlank { null },
                        username = o.optString("username").ifBlank { null },
                        email = o.optString("email").ifBlank { null },
                        userEmail = o.optString("user_email").ifBlank { null },
                        roleText = o.optString("role_text").takeIf { it.isNotBlank() && it != "null" },
                        addressCount = o.optInt("address_count", 0),
                        mailCount = o.optInt("mail_count", 0),
                        sendCount = o.optInt("send_count", 0),
                    )
                )
            }
        }
        return AdminUserPage(results = users, count = count)
    }

    suspend fun fetchAdminUserAddresses(
        profile: WorkerProfile,
        userId: String,
    ): AdminAddressPage {
        val raw = executeRequest(
            profile,
            "/admin/users/bind_address/${encodeParam(userId)}",
            adminAuth = true,
        )
        return parseAddressPage(raw, 200, 0, fallbackUserId = userId)
    }

    suspend fun createAddress(
        profile: WorkerProfile,
        name: String,
        domain: String,
        enablePrefix: Boolean = true,
        enableRandomSubdomain: Boolean = false,
    ): CreatedAddress {
        val body = JSONObject()
            .put("name", name.trim())
            .put("domain", domain.trim())
            .put("enablePrefix", enablePrefix)
            .put("enableRandomSubdomain", enableRandomSubdomain)
        val useAdmin = profile.adminPassword.isNotBlank()
        val raw = executeRequest(
            profile = profile,
            path = if (useAdmin) "/admin/new_address" else "/api/new_address",
            method = "POST",
            bodyJson = body,
            adminAuth = useAdmin,
        )
        val obj = JSONObject(raw)
        return CreatedAddress(
            jwt = obj.optString("jwt"),
            address = obj.optString("address"),
            addressId = if (obj.has("address_id") && !obj.isNull("address_id")) obj.optLong("address_id") else null,
            password = obj.optString("password").takeIf { it.isNotBlank() && it != "null" },
        )
    }

    suspend fun adminShowAddressCredential(
        profile: WorkerProfile,
        addressId: Long,
    ): AddressCredential {
        val raw = executeRequest(profile, "/admin/show_password/$addressId", adminAuth = true)
        val obj = JSONObject(raw)
        return AddressCredential(
            jwt = obj.optString("jwt").takeIf { it.isNotBlank() && it != "null" },
            password = obj.optString("password").takeIf { it.isNotBlank() && it != "null" },
            address = obj.optString("address").takeIf { it.isNotBlank() && it != "null" },
        )
    }

    suspend fun adminDeleteAddress(profile: WorkerProfile, addressId: Long) {
        executeRequest(profile, "/admin/delete_address/$addressId", method = "DELETE", adminAuth = true)
    }

    suspend fun adminClearInbox(profile: WorkerProfile, address: String) {
        executeRequest(profile, "/admin/clear_inbox/${encodeParam(address)}", method = "DELETE", adminAuth = true)
    }

    suspend fun adminClearSentItems(profile: WorkerProfile, address: String) {
        executeRequest(profile, "/admin/clear_sent_items/${encodeParam(address)}", method = "DELETE", adminAuth = true)
    }

    suspend fun fetchAdminMails(
        profile: WorkerProfile,
        limit: Int = 30,
        offset: Int = 0,
        address: String? = null,
    ): MailPage {
        val qs = buildString {
            append("limit=$limit&offset=$offset")
            if (!address.isNullOrBlank()) append("&address=${encodeParam(address.trim())}")
        }
        val raw = executeRequest(profile, "/admin/mails?$qs", adminAuth = true)
        return parseMailPage(raw)
    }

    suspend fun fetchAdminSendbox(
        profile: WorkerProfile,
        limit: Int = 30,
        offset: Int = 0,
        address: String? = null,
    ): MailPage {
        val qs = buildString {
            append("limit=$limit&offset=$offset")
            if (!address.isNullOrBlank()) append("&address=${encodeParam(address.trim())}")
        }
        val raw = executeRequest(profile, "/admin/sendbox?$qs", adminAuth = true)
        return parseMailPage(raw)
    }

    suspend fun fetchAdminUnknownMails(
        profile: WorkerProfile,
        limit: Int = 30,
        offset: Int = 0,
    ): MailPage {
        val raw = executeRequest(profile, "/admin/mails_unknow?limit=$limit&offset=$offset", adminAuth = true)
        return parseMailPage(raw)
    }

    suspend fun adminDeleteMail(profile: WorkerProfile, mailId: Long) {
        executeRequest(profile, "/admin/mails/$mailId", method = "DELETE", adminAuth = true)
    }

    suspend fun adminDeleteSentMail(profile: WorkerProfile, mailId: Long) {
        executeRequest(profile, "/admin/sendbox/$mailId", method = "DELETE", adminAuth = true)
    }

    suspend fun adminSendMail(profile: WorkerProfile, request: SendMailRequest) {
        val built = MimeMailBuilder.build(request)
        val allAttachments = built.inlineImages + built.fileAttachments
        val inReplyTo = request.inReplyTo?.trim()?.takeIf { it.isNotEmpty() }
        val references = request.references?.trim()?.takeIf { it.isNotEmpty() }

        if (allAttachments.isNotEmpty()) {
            val bindingBody = JSONObject()
                .put(
                    "from",
                    JSONObject()
                        .put("email", request.fromMail.trim())
                        .apply {
                            val name = request.fromName.trim()
                            if (name.isNotEmpty()) put("name", name)
                        }
                )
                .put(
                    "to",
                    JSONArray().put(
                        JSONObject()
                            .put("email", request.toMail.trim())
                            .apply {
                                val name = request.toName.trim()
                                if (name.isNotEmpty()) put("name", name)
                            }
                    )
                )
                .put("subject", request.subject.trim())
                .put("html", built.htmlDocument)
                .put("text", built.plainText)

            if (inReplyTo != null || references != null) {
                val headers = JSONObject()
                if (inReplyTo != null) headers.put("In-Reply-To", inReplyTo)
                if (references != null) headers.put("References", references)
                bindingBody.put("headers", headers)
            }

            val attArr = JSONArray()
            for (att in allAttachments) {
                val obj = JSONObject()
                    .put("filename", att.filename)
                    .put("content", Base64.getEncoder().encodeToString(att.bytes))
                    .put("encoding", "base64")
                    .put("contentType", att.mimeType)
                    .put("disposition", if (att.isInline) "inline" else "attachment")
                if (!att.contentId.isNullOrBlank()) {
                    obj.put("contentId", att.contentId)
                }
                attArr.put(obj)
            }
            bindingBody.put("attachments", attArr)

            val bindingSent = runCatching {
                executeRequest(
                    profile,
                    "/admin/send_mail_by_binding",
                    method = "POST",
                    bodyJson = bindingBody,
                    adminAuth = true,
                )
            }.isSuccess
            if (bindingSent) return
        }

        var fallbackHtml = built.htmlDocument
        for (att in built.inlineImages) {
            val cid = att.contentId ?: continue
            val dataUri = "data:${att.mimeType};base64,${Base64.getEncoder().encodeToString(att.bytes)}"
            fallbackHtml = fallbackHtml.replace("cid:$cid", dataUri)
        }

        val body = JSONObject()
            .put("from_mail", request.fromMail.trim())
            .put("from_name", request.fromName.trim())
            .put("to_mail", request.toMail.trim())
            .put("to_name", request.toName.trim())
            .put("subject", request.subject.trim())
            .put("is_html", true)
            .put("content", fallbackHtml)
            .put("text", built.plainText)
            .put("raw_mime", built.rawMime)
        if (inReplyTo != null) body.put("in_reply_to", inReplyTo)
        if (references != null) body.put("references", references)

        executeRequest(profile, "/admin/send_mail", method = "POST", bodyJson = body, adminAuth = true)
    }

    private fun parseMailPage(raw: String): MailPage {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return MailPage(emptyList(), 0)
        val arr: JSONArray
        val count: Int
        if (trimmed.startsWith("[")) {
            arr = JSONArray(trimmed)
            count = arr.length()
        } else {
            val obj = JSONObject(trimmed)
            arr = obj.optJSONArray("results") ?: JSONArray()
            count = obj.optInt("count", arr.length())
        }
        val list = buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    RawMail(
                        id = o.optLong("id", 0L),
                        messageId = o.optString("message_id").takeIf { it.isNotBlank() && it != "null" },
                        source = o.optString("source"),
                        raw = o.optString("raw"),
                        createdAt = o.optString("created_at"),
                        address = o.optString("address").takeIf { it.isNotBlank() && it != "null" },
                        subject = o.optString("subject").takeIf { it.isNotBlank() && it != "null" },
                        metadata = when (val m = o.opt("metadata")) {
                            is JSONObject -> m.toString()
                            is String -> m.takeIf { it.isNotBlank() && it != "null" }
                            else -> null
                        },
                    )
                )
            }
        }
        return MailPage(results = list, count = count)
    }

    private fun parseAddressPage(
        raw: String,
        limit: Int,
        offset: Int,
        fallbackUserId: String? = null,
    ): AdminAddressPage {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return AdminAddressPage(emptyList(), 0, false)
        val arr: JSONArray
        val hasCount: Boolean
        val rawCount: Int
        if (trimmed.startsWith("[")) {
            arr = JSONArray(trimmed)
            hasCount = false
            rawCount = arr.length()
        } else {
            val obj = JSONObject(trimmed)
            arr = obj.optJSONArray("results") ?: JSONArray()
            hasCount = obj.has("count") && !obj.isNull("count")
            rawCount = obj.optInt("count", arr.length())
        }
        val items = buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    AdminAddress(
                        id = o.optLong("id", 0L),
                        name = o.optString("name"),
                        mailCount = o.optInt("mail_count", 0),
                        sendCount = o.optInt("send_count", 0),
                        createdAt = o.optString("created_at").takeIf { it.isNotBlank() && it != "null" },
                        updatedAt = o.optString("updated_at").takeIf { it.isNotBlank() && it != "null" },
                        userId = o.opt("user_id")?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: fallbackUserId,
                        userName = o.optString("user_name").takeIf { it.isNotBlank() && it != "null" },
                        userEmail = o.optString("user_email").takeIf { it.isNotBlank() && it != "null" },
                    )
                )
            }
        }
        // Note: cloudflare_temp_email returns count=0 on offset>0 pages to skip COUNT(*).
        val hasMore = when {
            hasCount && rawCount > 0 -> offset + items.size < rawCount && items.size >= limit
            else -> items.size >= limit
        }
        return AdminAddressPage(results = items, count = rawCount, hasMore = hasMore)
    }

    private fun encodeParam(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        val seen = LinkedHashSet<String>()
        for (i in 0 until length()) {
            val v = optString(i).trim()
            if (v.isNotEmpty()) seen.add(v)
        }
        return seen.toList()
    }

    private fun JSONObject.optIntAny(vararg keys: String): Int {
        for (key in keys) {
            if (has(key) && !isNull(key)) {
                return optInt(key, 0)
            }
        }
        return 0
    }
}
