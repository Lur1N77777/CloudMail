package io.github.cloudmail.data

import android.content.Context
import android.content.SharedPreferences
import io.github.cloudmail.mail.MailParser
import io.github.cloudmail.mail.TimeUtils
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

class CloudMailRepository(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val localCache: LocalDataCache = LocalDataCache(context)

    // ─── Appearance & App Prefs ──────────────────────────────────────

    fun getThemeMode(): ThemeMode = ThemeMode.fromKey(prefs.getString(KEY_THEME_MODE, ThemeMode.System.key))

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.key).apply()
    }

    fun getMonetEnabled(): Boolean = prefs.getBoolean(KEY_MONET_ENABLED, false)

    fun setMonetEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MONET_ENABLED, enabled).apply()
    }

    fun getNavBarStyle(): NavBarStyle = NavBarStyle.fromKey(prefs.getString(KEY_NAV_BAR_STYLE, NavBarStyle.Glass.key))

    fun setNavBarStyle(style: NavBarStyle) {
        prefs.edit().putString(KEY_NAV_BAR_STYLE, style.key).apply()
    }

    fun getRefreshIntervalSec(): Int = prefs.getInt(KEY_REFRESH_INTERVAL, 30)

    fun setRefreshIntervalSec(seconds: Int) {
        prefs.edit().putInt(KEY_REFRESH_INTERVAL, seconds).apply()
    }

    fun getHtmlDarkAdapt(): Boolean = prefs.getBoolean(KEY_HTML_DARK_ADAPT, true)

    fun setHtmlDarkAdapt(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HTML_DARK_ADAPT, enabled).apply()
    }

    // ─── Worker Profiles ─────────────────────────────────────────────

    fun getWorkerProfiles(): List<WorkerProfile> {
        val raw = prefs.getString(KEY_WORKER_PROFILES, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val url = CloudMailApi.normalizeUrl(o.optString("workerUrl"))
                    if (url.isBlank()) continue
                    add(
                        WorkerProfile(
                            id = o.optString("id").ifBlank { generateWorkerId(url) },
                            name = o.optString("name").ifBlank { "账号 ${i + 1}" },
                            workerUrl = url,
                            frontendUrl = CloudMailApi.normalizeUrl(o.optString("frontendUrl")),
                            adminPassword = o.optString("adminPassword"),
                            sitePassword = o.optString("sitePassword"),
                            domains = o.optJSONArray("domains").toStringList(),
                            domainLabels = o.optJSONArray("domainLabels").toStringList(),
                            defaultDomains = o.optJSONArray("defaultDomains").toStringList(),
                            randomSubdomainDomains = o.optJSONArray("randomSubdomainDomains").toStringList(),
                            status = runCatching { WorkerStatus.valueOf(o.optString("status")) }.getOrDefault(WorkerStatus.Unchecked),
                            lastCheckedAt = o.optString("lastCheckedAt").ifBlank { null },
                            errorMessage = o.optString("errorMessage").ifBlank { null },
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveWorkerProfiles(profiles: List<WorkerProfile>) {
        val arr = JSONArray()
        for (p in profiles) {
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("workerUrl", CloudMailApi.normalizeUrl(p.workerUrl))
                    .put("frontendUrl", CloudMailApi.normalizeUrl(p.frontendUrl))
                    .put("adminPassword", p.adminPassword)
                    .put("sitePassword", p.sitePassword)
                    .put("domains", JSONArray(p.domains))
                    .put("domainLabels", JSONArray(p.domainLabels))
                    .put("defaultDomains", JSONArray(p.defaultDomains))
                    .put("randomSubdomainDomains", JSONArray(p.randomSubdomainDomains))
                    .put("status", p.status.name)
                    .put("lastCheckedAt", p.lastCheckedAt.orEmpty())
                    .put("errorMessage", p.errorMessage.orEmpty())
            )
        }
        prefs.edit().putString(KEY_WORKER_PROFILES, arr.toString()).apply()
    }

    fun getActiveWorkerProfileId(): String = prefs.getString(KEY_ACTIVE_WORKER_ID, "").orEmpty()

    fun setActiveWorkerProfileId(id: String) {
        prefs.edit().putString(KEY_ACTIVE_WORKER_ID, id).apply()
    }

    // ─── Address Groups (Scoped by Worker URL) ───────────────────────

    data class AddressGroupState(
        val groups: List<AddressGroup> = emptyList(),
        val memberships: Map<String, List<String>> = emptyMap(),
    )

    private fun groupScopeKey(workerUrl: String): String =
        "$KEY_GROUPS_PREFIX:${CloudMailApi.normalizeUrl(workerUrl).lowercase().ifBlank { "default" }}"

    fun loadAddressGroupState(workerUrl: String): AddressGroupState {
        val raw = prefs.getString(groupScopeKey(workerUrl), null).orEmpty()
        if (raw.isBlank()) return AddressGroupState()
        return runCatching {
            val root = JSONObject(raw)
            val groupsArr = root.optJSONArray("groups") ?: JSONArray()
            val groups = buildList {
                for (i in 0 until groupsArr.length()) {
                    val o = groupsArr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    val name = o.optString("name").trim()
                    if (id.isEmpty() || name.isEmpty()) continue
                    add(
                        AddressGroup(
                            id = id,
                            name = name,
                            color = AddressGroupColor.fromKey(o.optString("color")),
                            createdAt = o.optString("createdAt"),
                            updatedAt = o.optString("updatedAt"),
                        )
                    )
                }
            }
            val validIds = groups.map { it.id }.toSet()
            val memberships = LinkedHashMap<String, List<String>>()
            val memObj = root.optJSONObject("memberships")
            if (memObj != null) {
                val keys = memObj.keys()
                while (keys.hasNext()) {
                    val addr = keys.next().trim().lowercase()
                    val ids = memObj.optJSONArray(addr).toStringList().filter { it in validIds }.distinct()
                    if (addr.isNotEmpty() && ids.isNotEmpty()) {
                        memberships[addr] = ids
                    }
                }
            }
            AddressGroupState(groups = groups, memberships = memberships)
        }.getOrDefault(AddressGroupState())
    }

    fun saveAddressGroupState(workerUrl: String, state: AddressGroupState) {
        val groupsArr = JSONArray()
        for (g in state.groups) {
            groupsArr.put(
                JSONObject()
                    .put("id", g.id)
                    .put("name", g.name)
                    .put("color", g.color.key)
                    .put("createdAt", g.createdAt)
                    .put("updatedAt", g.updatedAt)
            )
        }
        val memObj = JSONObject()
        for ((addr, ids) in state.memberships) {
            if (ids.isNotEmpty()) {
                memObj.put(addr.trim().lowercase(), JSONArray(ids.distinct()))
            }
        }
        val root = JSONObject()
            .put("groups", groupsArr)
            .put("memberships", memObj)
        prefs.edit().putString(groupScopeKey(workerUrl), root.toString()).apply()
    }

    // ─── Spam / Blocked Senders (Scoped by Worker URL) ───────────────

    private fun spamScopeKey(workerUrl: String): String =
        "$KEY_SPAM_PREFIX:${CloudMailApi.normalizeUrl(workerUrl).lowercase().ifBlank { "default" }}"

    fun loadBlockedSenders(workerUrl: String): Set<String> {
        val raw = prefs.getString(spamScopeKey(workerUrl), null).orEmpty()
        if (raw.isBlank()) return emptySet()
        return runCatching {
            val arr = JSONArray(raw)
            buildSet {
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i).trim().lowercase()
                    if (s.isNotEmpty()) add(s)
                }
            }
        }.getOrDefault(emptySet())
    }

    fun saveBlockedSenders(workerUrl: String, senders: Set<String>) {
        val arr = JSONArray(senders.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.sorted())
        prefs.edit().putString(spamScopeKey(workerUrl), arr.toString()).apply()
    }

    // ─── Unread Tracking (Scoped by Worker URL) ──────────────────────

    private fun readStateKey(workerUrl: String): String =
        "$KEY_READ_STATE_PREFIX:${CloudMailApi.normalizeUrl(workerUrl).lowercase().ifBlank { "default" }}"

    fun loadUnreadKeys(workerUrl: String): Set<String> {
        val raw = prefs.getString(readStateKey(workerUrl), null).orEmpty()
        if (raw.isBlank()) return emptySet()
        return runCatching {
            JSONObject(raw).optJSONArray("unread").toStringList().toSet()
        }.getOrDefault(emptySet())
    }

    fun reconcileReadState(workerUrl: String, mails: List<ParsedMail>, allowMarkUnread: Boolean): Set<String> {
        val key = readStateKey(workerUrl)
        val root = runCatching { JSONObject(prefs.getString(key, null) ?: "{}") }.getOrDefault(JSONObject())
        val hasBaseline = root.optBoolean("hasBaseline", false)
        val prevLatestMs = root.optLong("latestMailMs", 0L)
        val unread = root.optJSONArray("unread").toStringList().toMutableSet()
        val seenRead = root.optJSONArray("read").toStringList().toMutableSet()

        var latestMs = prevLatestMs
        val now = System.currentTimeMillis()
        for (mail in mails) {
            val mailKey = MailParser.buildReadKey(mail)
            val mailMs = TimeUtils.toEpochMillis(mail.date.ifBlank { mail.createdAt }).takeIf { it > 0 } ?: now
            if (mailMs > latestMs) latestMs = mailMs
            if (mailKey in seenRead) continue
            if (hasBaseline && allowMarkUnread && mailMs > prevLatestMs) {
                unread.add(mailKey)
            } else {
                seenRead.add(mailKey)
            }
        }

        // Trim seenRead to avoid unbounded growth
        val trimmedRead = if (seenRead.size > 1500) seenRead.toList().takeLast(1500) else seenRead.toList()
        val next = JSONObject()
            .put("hasBaseline", true)
            .put("latestMailMs", latestMs)
            .put("unread", JSONArray(unread.toList()))
            .put("read", JSONArray(trimmedRead))
        prefs.edit().putString(key, next.toString()).apply()
        return unread
    }

    fun markMailRead(workerUrl: String, mail: ParsedMail): Set<String> {
        val key = readStateKey(workerUrl)
        val root = runCatching { JSONObject(prefs.getString(key, null) ?: "{}") }.getOrDefault(JSONObject())
        val mailKey = MailParser.buildReadKey(mail)
        val unread = root.optJSONArray("unread").toStringList().toMutableSet()
        val seenRead = root.optJSONArray("read").toStringList().toMutableSet()
        unread.remove(mailKey)
        seenRead.add(mailKey)
        root.put("unread", JSONArray(unread.toList()))
        root.put("read", JSONArray(seenRead.toList()))
        prefs.edit().putString(key, root.toString()).apply()
        return unread
    }

    fun markAllMailsRead(workerUrl: String): Set<String> {
        val key = readStateKey(workerUrl)
        val root = runCatching { JSONObject(prefs.getString(key, null) ?: "{}") }.getOrDefault(JSONObject())
        val unread = root.optJSONArray("unread").toStringList()
        val seenRead = root.optJSONArray("read").toStringList().toMutableSet()
        seenRead.addAll(unread)
        root.put("unread", JSONArray())
        root.put("read", JSONArray(seenRead.toList()))
        prefs.edit().putString(key, root.toString()).apply()
        return emptySet()
    }

    companion object {
        private const val PREFS_NAME = "cloudmail_miuix_prefs"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_MONET_ENABLED = "monet_enabled"
        private const val KEY_NAV_BAR_STYLE = "nav_bar_style"
        private const val KEY_REFRESH_INTERVAL = "refresh_interval_sec"
        private const val KEY_HTML_DARK_ADAPT = "html_dark_adapt"
        private const val KEY_WORKER_PROFILES = "worker_profiles_v1"
        private const val KEY_ACTIVE_WORKER_ID = "active_worker_profile_id"
        private const val KEY_GROUPS_PREFIX = "address_groups_v1"
        private const val KEY_SPAM_PREFIX = "spam_senders_v1"
        private const val KEY_READ_STATE_PREFIX = "mail_read_state_v1"

        fun generateWorkerId(workerUrl: String): String {
            val normalized = CloudMailApi.normalizeUrl(workerUrl).lowercase()
            return "worker_${MailParser.sha256Hex(normalized.ifBlank { Instant.now().toString() }).take(12)}"
        }

        fun buildDomainEntries(profiles: List<WorkerProfile>): List<WorkerDomainEntry> {
            val counts = HashMap<String, Int>()
            for (p in profiles) {
                for (d in p.domains) {
                    val key = d.lowercase()
                    counts[key] = (counts[key] ?: 0) + 1
                }
            }
            return profiles.flatMap { p ->
                p.domains.mapIndexed { idx, domain ->
                    val label = p.domainLabels.getOrNull(idx)?.takeIf { it.isNotBlank() && it != domain }
                    WorkerDomainEntry(
                        domain = domain,
                        label = if (label != null) "$label（$domain）" else domain,
                        workerProfileId = p.id,
                        workerName = p.name,
                        supportsRandom = p.randomSubdomainDomains.contains(domain),
                        conflict = (counts[domain.lowercase()] ?: 0) > 1,
                    )
                }
            }
        }

        private fun JSONArray?.toStringList(): List<String> {
            if (this == null) return emptyList()
            return buildList(length()) {
                for (i in 0 until length()) {
                    val v = optString(i).trim()
                    if (v.isNotEmpty()) add(v)
                }
            }
        }
    }
}
