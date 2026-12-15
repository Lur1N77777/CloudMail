package io.github.cloudmail.data

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.cloudmail.mail.MailParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.UUID

enum class MailBoxTab(val label: String) {
    Inbox("收件箱"),
    Spam("垃圾箱"),
    Sendbox("发件箱"),
    Unknown("未知"),
}

@Stable
class CloudMailController(val repo: CloudMailRepository) {
    // ─── Appearance & Preferences ────────────────────────────────────
    var themeMode by mutableStateOf(repo.getThemeMode())
        private set
    var monetEnabled by mutableStateOf(repo.getMonetEnabled())
        private set
    var navBarStyle by mutableStateOf(repo.getNavBarStyle())
        private set
    var refreshIntervalSec by mutableIntStateOf(repo.getRefreshIntervalSec())
        private set
    var htmlDarkAdapt by mutableStateOf(repo.getHtmlDarkAdapt())
        private set
    var cacheSizeBytes by mutableLongStateOf(repo.localCache.getCacheSizeBytes())
        private set

    // ─── Worker Profiles ─────────────────────────────────────────────
    var workerProfiles by mutableStateOf(repo.getWorkerProfiles())
        private set
    var activeWorkerId by mutableStateOf(
        repo.getActiveWorkerProfileId().ifBlank { repo.getWorkerProfiles().firstOrNull()?.id.orEmpty() }
    )
        private set

    val activeProfile: WorkerProfile?
        get() = workerProfiles.firstOrNull { it.id == activeWorkerId } ?: workerProfiles.firstOrNull()

    val isConfigured: Boolean
        get() = activeProfile?.let { it.workerUrl.isNotBlank() && it.adminPassword.isNotBlank() } == true

    val allDomainEntries: List<WorkerDomainEntry>
        get() = CloudMailRepository.buildDomainEntries(workerProfiles)

    // ─── Statistics & Site Settings ──────────────────────────────────
    var statistics by mutableStateOf<AdminStatistics?>(null)
        private set
    var siteSettings by mutableStateOf<SiteSettings?>(null)
        private set
    var isRefreshingStats by mutableStateOf(false)
        private set
    var isSyncingStats by mutableStateOf(false)
        private set
    var statsError by mutableStateOf<String?>(null)
        private set

    // ─── Mails (Shared between Global Inbox/Sendbox and Single-Address Views) ──
    var inboxMails by mutableStateOf<List<ParsedMail>>(emptyList())
        private set
    var inboxCount by mutableIntStateOf(0)
        private set
    var inboxHasMore by mutableStateOf(false)
        private set
    var isLoadingInbox by mutableStateOf(false)
        private set
    var isPullRefreshingInbox by mutableStateOf(false)
        private set
    private var inboxNextOffset = 0

    var sendboxMails by mutableStateOf<List<ParsedMail>>(emptyList())
        private set
    var sendboxCount by mutableIntStateOf(0)
        private set
    var sendboxHasMore by mutableStateOf(false)
        private set
    var isLoadingSendbox by mutableStateOf(false)
        private set
    var isPullRefreshingSendbox by mutableStateOf(false)
        private set
    private var sendboxNextOffset = 0

    var unknownMails by mutableStateOf<List<ParsedMail>>(emptyList())
        private set
    var unknownCount by mutableIntStateOf(0)
        private set
    var unknownHasMore by mutableStateOf(false)
        private set
    var isLoadingUnknown by mutableStateOf(false)
        private set
    var isPullRefreshingUnknown by mutableStateOf(false)
        private set
    private var unknownNextOffset = 0

    var mailError by mutableStateOf<String?>(null)
        private set

    // ─── Addresses & Users ───────────────────────────────────────────
    var addresses by mutableStateOf<List<AdminAddress>>(emptyList())
        private set
    var addressCount by mutableIntStateOf(0)
        private set
    var addressHasMore by mutableStateOf(false)
        private set
    var isLoadingAddresses by mutableStateOf(false)
        private set
    var isPullRefreshingAddresses by mutableStateOf(false)
        private set
    var addressError by mutableStateOf<String?>(null)
        private set
    private var addressNextOffset = 0

    var adminUsers by mutableStateOf<List<AdminUser>>(emptyList())
        private set

    // ─── Local Scoped State (Groups / Spam / Unread) ─────────────────
    var addressGroups by mutableStateOf<List<AddressGroup>>(emptyList())
        private set
    var groupMemberships by mutableStateOf<Map<String, List<String>>>(emptyMap())
        private set
    var blockedSenders by mutableStateOf<Set<String>>(emptySet())
        private set
    var unreadMailKeys by mutableStateOf<Set<String>>(emptySet())
        private set

    // ─── Toast / Status Feedback ─────────────────────────────────────
    var toastMessage by mutableStateOf<String?>(null)
        private set

    init {
        reloadScopedLocalState()
        hydrateFromLocalCache()
    }

    fun showToast(msg: String) {
        toastMessage = msg
    }

    fun clearToast() {
        toastMessage = null
    }

    fun refreshCacheSize() {
        cacheSizeBytes = repo.localCache.getCacheSizeBytes()
    }

    fun clearLocalCache() {
        repo.localCache.clearAllCache()
        statistics = null
        inboxMails = emptyList()
        inboxCount = 0
        inboxHasMore = false
        inboxNextOffset = 0
        sendboxMails = emptyList()
        sendboxCount = 0
        sendboxHasMore = false
        sendboxNextOffset = 0
        unknownMails = emptyList()
        unknownCount = 0
        unknownHasMore = false
        unknownNextOffset = 0
        addresses = emptyList()
        addressCount = 0
        addressHasMore = false
        addressNextOffset = 0
        cacheSizeBytes = repo.localCache.getCacheSizeBytes()
        showToast("本地缓存已清除")
    }

    // ─── Appearance Updates ──────────────────────────────────────────

    fun updateThemeMode(mode: ThemeMode) {
        themeMode = mode
        repo.setThemeMode(mode)
    }

    fun updateMonetEnabled(enabled: Boolean) {
        monetEnabled = enabled
        repo.setMonetEnabled(enabled)
    }

    fun updateNavBarStyle(style: NavBarStyle) {
        navBarStyle = style
        repo.setNavBarStyle(style)
    }

    fun updateRefreshInterval(seconds: Int) {
        refreshIntervalSec = seconds
        repo.setRefreshIntervalSec(seconds)
    }

    fun updateHtmlDarkAdapt(enabled: Boolean) {
        htmlDarkAdapt = enabled
        repo.setHtmlDarkAdapt(enabled)
    }

    // ─── Local Cache Hydration ───────────────────────────────────────

    private fun hydrateFromLocalCache() {
        val url = activeProfile?.workerUrl.orEmpty()
        if (url.isBlank()) {
            statistics = null
            inboxMails = emptyList()
            inboxCount = 0
            inboxHasMore = false
            inboxNextOffset = 0
            sendboxMails = emptyList()
            sendboxCount = 0
            sendboxHasMore = false
            sendboxNextOffset = 0
            unknownMails = emptyList()
            unknownCount = 0
            unknownHasMore = false
            unknownNextOffset = 0
            addresses = emptyList()
            addressCount = 0
            addressHasMore = false
            addressNextOffset = 0
            return
        }

        val cache = repo.localCache
        statistics = cache.loadStatistics(url)

        val cachedInbox = cache.loadMails(url, MailboxKind.Inbox)
        inboxMails = cachedInbox?.mails.orEmpty()
        inboxCount = cachedInbox?.totalCount ?: 0
        inboxNextOffset = inboxMails.size
        inboxHasMore = cachedInbox != null && (cachedInbox.mails.size < cachedInbox.totalCount || cachedInbox.mails.size >= PAGE_SIZE)

        val cachedSendbox = cache.loadMails(url, MailboxKind.Sendbox)
        sendboxMails = cachedSendbox?.mails.orEmpty()
        sendboxCount = cachedSendbox?.totalCount ?: 0
        sendboxNextOffset = sendboxMails.size
        sendboxHasMore = cachedSendbox != null && (cachedSendbox.mails.size < cachedSendbox.totalCount || cachedSendbox.mails.size >= PAGE_SIZE)

        val cachedUnknown = cache.loadMails(url, MailboxKind.Unknown)
        unknownMails = cachedUnknown?.mails.orEmpty()
        unknownCount = cachedUnknown?.totalCount ?: 0
        unknownNextOffset = unknownMails.size
        unknownHasMore = cachedUnknown != null && (cachedUnknown.mails.size < cachedUnknown.totalCount || cachedUnknown.mails.size >= PAGE_SIZE)

        val cachedAddrs = cache.loadAddresses(url)
        addresses = cachedAddrs?.addresses.orEmpty()
        addressCount = cachedAddrs?.totalCount ?: 0
        addressNextOffset = addresses.size
        addressHasMore = cachedAddrs != null && (cachedAddrs.addresses.size < cachedAddrs.totalCount || cachedAddrs.addresses.size >= ADDRESS_PAGE_SIZE)

        cacheSizeBytes = cache.getCacheSizeBytes()
    }

    // ─── Worker Profile Management ───────────────────────────────────

    private fun reloadScopedLocalState() {
        val url = activeProfile?.workerUrl.orEmpty()
        if (url.isBlank()) {
            addressGroups = emptyList()
            groupMemberships = emptyMap()
            blockedSenders = emptySet()
            unreadMailKeys = emptySet()
            return
        }
        val groupState = repo.loadAddressGroupState(url)
        addressGroups = groupState.groups
        groupMemberships = groupState.memberships
        blockedSenders = repo.loadBlockedSenders(url)
        unreadMailKeys = repo.loadUnreadKeys(url)
    }

    fun switchActiveWorker(profileId: String) {
        if (profileId == activeWorkerId) return
        val target = workerProfiles.firstOrNull { it.id == profileId } ?: return
        activeWorkerId = target.id
        repo.setActiveWorkerProfileId(target.id)
        siteSettings = null
        adminUsers = emptyList()
        statsError = null
        mailError = null
        addressError = null
        reloadScopedLocalState()
        hydrateFromLocalCache()
    }

    fun upsertWorkerProfile(profile: WorkerProfile, makeActive: Boolean = false): WorkerProfile {
        val normalizedUrl = CloudMailApi.normalizeUrl(profile.workerUrl)
        val cleaned = profile.copy(
            id = profile.id.ifBlank { CloudMailRepository.generateWorkerId(normalizedUrl) },
            name = profile.name.trim().ifBlank { "默认账号" },
            workerUrl = normalizedUrl,
            frontendUrl = CloudMailApi.normalizeUrl(profile.frontendUrl),
            adminPassword = profile.adminPassword.trim(),
            sitePassword = profile.sitePassword.trim(),
        )
        val exists = workerProfiles.any { it.id == cleaned.id }
        val next = if (exists) {
            workerProfiles.map { if (it.id == cleaned.id) cleaned else it }
        } else {
            workerProfiles + cleaned
        }
        workerProfiles = next
        repo.saveWorkerProfiles(next)
        if (makeActive || activeWorkerId.isBlank() || workerProfiles.none { it.id == activeWorkerId }) {
            activeWorkerId = cleaned.id
            repo.setActiveWorkerProfileId(cleaned.id)
            reloadScopedLocalState()
            hydrateFromLocalCache()
        }
        return cleaned
    }

    fun deleteWorkerProfile(profileId: String) {
        val next = workerProfiles.filterNot { it.id == profileId }
        workerProfiles = next
        repo.saveWorkerProfiles(next)
        if (activeWorkerId == profileId) {
            activeWorkerId = next.firstOrNull()?.id.orEmpty()
            repo.setActiveWorkerProfileId(activeWorkerId)
            siteSettings = null
            adminUsers = emptyList()
            reloadScopedLocalState()
            hydrateFromLocalCache()
        }
    }

    suspend fun testAndSaveWorkerProfile(draft: WorkerProfile, makeActive: Boolean = false): Result<WorkerProfile> {
        return runCatching {
            val cleaned = draft.copy(
                workerUrl = CloudMailApi.normalizeUrl(draft.workerUrl),
                frontendUrl = CloudMailApi.normalizeUrl(draft.frontendUrl),
                adminPassword = draft.adminPassword.trim(),
                sitePassword = draft.sitePassword.trim(),
                name = draft.name.trim().ifBlank { "默认账号" },
            )
            val settings = CloudMailApi.fetchSettings(cleaned)
            val stats = CloudMailApi.verifyAdminLogin(cleaned)
            val updated = cleaned.copy(
                domains = settings.domains,
                domainLabels = settings.domainLabels,
                defaultDomains = settings.defaultDomains,
                randomSubdomainDomains = settings.randomSubdomainDomains,
                status = WorkerStatus.Connected,
                lastCheckedAt = Instant.now().toString(),
                errorMessage = null,
            )
            val saved = upsertWorkerProfile(updated, makeActive = makeActive)
            if (saved.id == activeWorkerId) {
                siteSettings = settings
                statistics = stats
                withContext(Dispatchers.IO) {
                    repo.localCache.saveStatistics(saved.workerUrl, stats)
                }
                cacheSizeBytes = repo.localCache.getCacheSizeBytes()
            }
            saved
        }.onFailure { err ->
            val failed = draft.copy(
                status = WorkerStatus.Error,
                lastCheckedAt = Instant.now().toString(),
                errorMessage = err.message ?: "连接失败",
            )
            if (workerProfiles.any { it.id == failed.id }) {
                upsertWorkerProfile(failed)
            }
        }
    }

    // ─── Remote Data Refresh (Stale-While-Revalidate + Proper Pagination) ──

    suspend fun refreshOverview(userInitiated: Boolean = false) {
        val profile = activeProfile ?: return
        if (isSyncingStats) return
        isSyncingStats = true
        if (userInitiated || statistics == null) {
            isRefreshingStats = true
        }
        statsError = null
        try {
            val stats = CloudMailApi.fetchAdminStatistics(profile)
            val settings = runCatching { CloudMailApi.fetchSettings(profile) }.getOrNull()
            if (activeProfile?.id != profile.id) return
            statistics = stats
            withContext(Dispatchers.IO) {
                repo.localCache.saveStatistics(profile.workerUrl, stats)
            }
            cacheSizeBytes = repo.localCache.getCacheSizeBytes()
            if (settings != null) {
                siteSettings = settings
                if (settings.domains != profile.domains || profile.status != WorkerStatus.Connected) {
                    upsertWorkerProfile(
                        profile.copy(
                            domains = settings.domains,
                            domainLabels = settings.domainLabels,
                            defaultDomains = settings.defaultDomains,
                            randomSubdomainDomains = settings.randomSubdomainDomains,
                            status = WorkerStatus.Connected,
                            lastCheckedAt = Instant.now().toString(),
                            errorMessage = null,
                        )
                    )
                }
            }
        } catch (e: Exception) {
            statsError = e.message ?: "获取统计信息失败"
        } finally {
            isSyncingStats = false
            isRefreshingStats = false
        }
    }

    suspend fun loadInboxMails(loadMore: Boolean = false, userInitiated: Boolean = false) {
        val profile = activeProfile ?: return
        if (isLoadingInbox) return
        isLoadingInbox = true
        if (userInitiated && !loadMore) {
            isPullRefreshingInbox = true
        }
        mailError = null
        try {
            val offset = if (loadMore) inboxNextOffset else 0
            val page = CloudMailApi.fetchAdminMails(profile, limit = PAGE_SIZE, offset = offset)
            val parsed = withContext(Dispatchers.Default) {
                page.results.map { MailParser.parseMail(it, MailboxKind.Inbox) }
            }
            if (activeProfile?.id != profile.id) return
            val merged = if (loadMore) {
                mergeMails(inboxMails, parsed)
            } else {
                mergeFreshHeadPage(existing = inboxMails, freshPage = parsed)
            }
            inboxNextOffset = offset + page.results.size
            val knownTotal = if (page.count > 0) page.count else maxOf(inboxCount, merged.size)
            inboxMails = merged
            inboxCount = knownTotal
            // Note: backend returns count=0 for offset>0 pages; rely on page fullness for loadMore!
            inboxHasMore = page.results.size >= PAGE_SIZE && (page.count <= 0 || inboxNextOffset < page.count)
            unreadMailKeys = repo.reconcileReadState(profile.workerUrl, merged, allowMarkUnread = !loadMore)
            withContext(Dispatchers.IO) {
                repo.localCache.saveMails(profile.workerUrl, MailboxKind.Inbox, merged, inboxCount)
            }
            cacheSizeBytes = repo.localCache.getCacheSizeBytes()
        } catch (e: Exception) {
            if (userInitiated || inboxMails.isEmpty()) {
                mailError = e.message ?: "加载收件失败"
            }
        } finally {
            isLoadingInbox = false
            isPullRefreshingInbox = false
        }
    }

    suspend fun loadSendboxMails(loadMore: Boolean = false, userInitiated: Boolean = false) {
        val profile = activeProfile ?: return
        if (isLoadingSendbox) return
        isLoadingSendbox = true
        if (userInitiated && !loadMore) {
            isPullRefreshingSendbox = true
        }
        mailError = null
        try {
            val offset = if (loadMore) sendboxNextOffset else 0
            val page = CloudMailApi.fetchAdminSendbox(profile, limit = PAGE_SIZE, offset = offset)
            val parsed = withContext(Dispatchers.Default) {
                page.results.map { MailParser.parseMail(it, MailboxKind.Sendbox) }
            }
            if (activeProfile?.id != profile.id) return
            val merged = if (loadMore) {
                mergeMails(sendboxMails, parsed)
            } else {
                mergeFreshHeadPage(existing = sendboxMails, freshPage = parsed)
            }
            sendboxNextOffset = offset + page.results.size
            val knownTotal = if (page.count > 0) page.count else maxOf(sendboxCount, merged.size)
            sendboxMails = merged
            sendboxCount = knownTotal
            sendboxHasMore = page.results.size >= PAGE_SIZE && (page.count <= 0 || sendboxNextOffset < page.count)
            withContext(Dispatchers.IO) {
                repo.localCache.saveMails(profile.workerUrl, MailboxKind.Sendbox, merged, sendboxCount)
            }
            cacheSizeBytes = repo.localCache.getCacheSizeBytes()
        } catch (e: Exception) {
            if (userInitiated || sendboxMails.isEmpty()) {
                mailError = e.message ?: "加载发件失败"
            }
        } finally {
            isLoadingSendbox = false
            isPullRefreshingSendbox = false
        }
    }

    suspend fun loadUnknownMails(loadMore: Boolean = false, userInitiated: Boolean = false) {
        val profile = activeProfile ?: return
        if (isLoadingUnknown) return
        isLoadingUnknown = true
        if (userInitiated && !loadMore) {
            isPullRefreshingUnknown = true
        }
        mailError = null
        try {
            val offset = if (loadMore) unknownNextOffset else 0
            val page = CloudMailApi.fetchAdminUnknownMails(profile, limit = PAGE_SIZE, offset = offset)
            val parsed = withContext(Dispatchers.Default) {
                page.results.map { MailParser.parseMail(it, MailboxKind.Unknown) }
            }
            if (activeProfile?.id != profile.id) return
            val merged = if (loadMore) {
                mergeMails(unknownMails, parsed)
            } else {
                mergeFreshHeadPage(existing = unknownMails, freshPage = parsed)
            }
            unknownNextOffset = offset + page.results.size
            val knownTotal = if (page.count > 0) page.count else maxOf(unknownCount, merged.size)
            unknownMails = merged
            unknownCount = knownTotal
            unknownHasMore = page.results.size >= PAGE_SIZE && (page.count <= 0 || unknownNextOffset < page.count)
            withContext(Dispatchers.IO) {
                repo.localCache.saveMails(profile.workerUrl, MailboxKind.Unknown, merged, unknownCount)
            }
            cacheSizeBytes = repo.localCache.getCacheSizeBytes()
        } catch (e: Exception) {
            if (userInitiated || unknownMails.isEmpty()) {
                mailError = e.message ?: "加载未知收件失败"
            }
        } finally {
            isLoadingUnknown = false
            isPullRefreshingUnknown = false
        }
    }

    /**
     * Fetches inbox or sendbox mails for a specific address and merges them directly into the
     * shared [inboxMails] / [sendboxMails] state & persistent local cache.
     */
    data class AddressPageMeta(
        val fetchedCount: Int,
        val serverTotalCount: Int,
        val hasMore: Boolean,
    )

    suspend fun loadAddressMailsIntoSharedCache(
        address: String,
        kind: MailboxKind,
        offset: Int = 0,
        limit: Int = PAGE_SIZE,
    ): Result<AddressPageMeta> {
        val profile = activeProfile ?: return Result.failure(IllegalStateException("未配置 Worker"))
        return runCatching {
            val page = if (kind == MailboxKind.Sendbox) {
                CloudMailApi.fetchAdminSendbox(profile, limit = limit, offset = offset, address = address)
            } else {
                CloudMailApi.fetchAdminMails(profile, limit = limit, offset = offset, address = address)
            }
            val parsed = withContext(Dispatchers.Default) {
                page.results.map { raw ->
                    MailParser.parseMail(raw, kind).let { m ->
                        if (m.ownerAddress.isNullOrBlank()) m.copy(ownerAddress = address) else m
                    }
                }
            }
            if (activeProfile?.id == profile.id) {
                if (kind == MailboxKind.Sendbox) {
                    val merged = mergeAddressSliceIntoShared(
                        shared = sendboxMails,
                        address = address,
                        freshSlice = parsed,
                        isHeadPage = offset == 0,
                    )
                    sendboxMails = merged
                    sendboxCount = maxOf(sendboxCount, merged.size)
                    withContext(Dispatchers.IO) {
                        repo.localCache.saveMails(profile.workerUrl, MailboxKind.Sendbox, merged, sendboxCount)
                    }
                } else {
                    val merged = mergeAddressSliceIntoShared(
                        shared = inboxMails,
                        address = address,
                        freshSlice = parsed,
                        isHeadPage = offset == 0,
                    )
                    inboxMails = merged
                    inboxCount = maxOf(inboxCount, merged.size)
                    unreadMailKeys = repo.reconcileReadState(profile.workerUrl, parsed, allowMarkUnread = offset == 0)
                    withContext(Dispatchers.IO) {
                        repo.localCache.saveMails(profile.workerUrl, MailboxKind.Inbox, merged, inboxCount)
                    }
                }
                cacheSizeBytes = repo.localCache.getCacheSizeBytes()
            }
            val nextOffset = offset + page.results.size
            val hasMore = page.results.size >= limit && (page.count <= 0 || nextOffset < page.count)
            AddressPageMeta(
                fetchedCount = page.results.size,
                serverTotalCount = page.count,
                hasMore = hasMore,
            )
        }
    }

    suspend fun loadAddresses(
        loadMore: Boolean = false,
        query: String = "",
        userId: String? = null,
        userInitiated: Boolean = false,
    ) {
        val profile = activeProfile ?: return
        if (isLoadingAddresses) return
        isLoadingAddresses = true
        if (userInitiated && !loadMore) {
            isPullRefreshingAddresses = true
        }
        addressError = null
        try {
            val isUnfiltered = query.isBlank() && (userId.isNullOrBlank() || userId == "all")
            val offset = if (loadMore && isUnfiltered) addressNextOffset else 0
            val page = if (!userId.isNullOrBlank() && userId != "all") {
                CloudMailApi.fetchAdminUserAddresses(profile, userId)
            } else {
                CloudMailApi.fetchAdminAddresses(profile, limit = ADDRESS_PAGE_SIZE, offset = offset, query = query)
            }
            if (activeProfile?.id != profile.id) return
            val next = if (loadMore && (userId.isNullOrBlank() || userId == "all")) {
                val existing = addresses.map { it.id }.toHashSet()
                addresses + page.results.filter { it.id !in existing }
            } else {
                page.results
            }
            if (isUnfiltered) {
                addressNextOffset = offset + page.results.size
            }
            val knownTotal = if (page.count > 0) page.count else maxOf(addressCount, next.size)
            addresses = next
            addressCount = knownTotal
            addressHasMore = isUnfiltered && page.results.size >= ADDRESS_PAGE_SIZE && (page.count <= 0 || addressNextOffset < page.count)
            if (isUnfiltered) {
                withContext(Dispatchers.IO) {
                    repo.localCache.saveAddresses(profile.workerUrl, next, addressCount)
                }
                cacheSizeBytes = repo.localCache.getCacheSizeBytes()
            }
        } catch (e: Exception) {
            if (userInitiated || addresses.isEmpty()) {
                addressError = e.message ?: "加载地址列表失败"
            }
        } finally {
            isLoadingAddresses = false
            isPullRefreshingAddresses = false
        }
    }

    suspend fun loadAdminUsers() {
        val profile = activeProfile ?: return
        runCatching {
            val list = CloudMailApi.fetchAdminUsers(profile).results
            if (activeProfile?.id == profile.id) {
                adminUsers = list
            }
        }
    }

    // ─── Mail Actions ────────────────────────────────────────────────

    fun markMailRead(mail: ParsedMail) {
        val url = activeProfile?.workerUrl ?: return
        unreadMailKeys = repo.markMailRead(url, mail)
    }

    fun markAllRead() {
        val url = activeProfile?.workerUrl ?: return
        unreadMailKeys = repo.markAllMailsRead(url)
        showToast("已全部标记为已读")
    }

    fun isMailUnread(mail: ParsedMail): Boolean =
        mail.mailboxKind == MailboxKind.Inbox && MailParser.buildReadKey(mail) in unreadMailKeys

    fun isMailSpam(mail: ParsedMail): Boolean {
        val sender = mail.from?.address?.trim()?.lowercase().orEmpty()
        return sender.isNotEmpty() && sender in blockedSenders
    }

    fun blockSender(senderEmail: String) {
        val url = activeProfile?.workerUrl ?: return
        val normalized = senderEmail.trim().lowercase()
        if (normalized.isEmpty()) return
        val next = blockedSenders + normalized
        blockedSenders = next
        repo.saveBlockedSenders(url, next)
        showToast("已拒收 $normalized")
    }

    fun unblockSender(senderEmail: String) {
        val url = activeProfile?.workerUrl ?: return
        val normalized = senderEmail.trim().lowercase()
        val next = blockedSenders - normalized
        blockedSenders = next
        repo.saveBlockedSenders(url, next)
        showToast("已取消拒收 $normalized")
    }

    suspend fun deleteMail(mail: ParsedMail): Result<Unit> {
        val profile = activeProfile ?: return Result.failure(IllegalStateException("未配置 Worker"))
        return runCatching {
            if (mail.mailboxKind == MailboxKind.Sendbox) {
                CloudMailApi.adminDeleteSentMail(profile, mail.id)
                sendboxMails = sendboxMails.filterNot { it.id == mail.id }
                sendboxCount = (sendboxCount - 1).coerceAtLeast(0)
                withContext(Dispatchers.IO) {
                    repo.localCache.saveMails(profile.workerUrl, MailboxKind.Sendbox, sendboxMails, sendboxCount)
                }
            } else {
                CloudMailApi.adminDeleteMail(profile, mail.id)
                inboxMails = inboxMails.filterNot { it.id == mail.id }
                unknownMails = unknownMails.filterNot { it.id == mail.id }
                inboxCount = (inboxCount - 1).coerceAtLeast(0)
                withContext(Dispatchers.IO) {
                    repo.localCache.saveMails(profile.workerUrl, MailboxKind.Inbox, inboxMails, inboxCount)
                    repo.localCache.saveMails(profile.workerUrl, MailboxKind.Unknown, unknownMails, unknownCount)
                }
            }
            cacheSizeBytes = repo.localCache.getCacheSizeBytes()
            markMailRead(mail)
            showToast("邮件已删除")
        }
    }

    // ─── Address Actions ─────────────────────────────────────────────

    suspend fun createAddress(
        name: String,
        domain: String,
        enablePrefix: Boolean,
        enableRandomSubdomain: Boolean,
        targetProfileId: String? = null,
    ): Result<CreatedAddress> {
        val target = workerProfiles.firstOrNull { it.id == targetProfileId } ?: activeProfile
            ?: return Result.failure(IllegalStateException("请先配置 Worker"))
        return runCatching {
            val created = CloudMailApi.createAddress(
                profile = target,
                name = name,
                domain = domain,
                enablePrefix = enablePrefix,
                enableRandomSubdomain = enableRandomSubdomain,
            )
            if (target.id == activeProfile?.id) {
                loadAddresses(loadMore = false, userInitiated = false)
            }
            showToast("已创建 ${created.address}")
            created
        }
    }

    suspend fun deleteAddress(address: AdminAddress): Result<Unit> {
        val profile = activeProfile ?: return Result.failure(IllegalStateException("未配置 Worker"))
        return runCatching {
            CloudMailApi.adminDeleteAddress(profile, address.id)
            addresses = addresses.filterNot { it.id == address.id }
            addressCount = (addressCount - 1).coerceAtLeast(0)
            withContext(Dispatchers.IO) {
                repo.localCache.saveAddresses(profile.workerUrl, addresses, addressCount)
            }
            cacheSizeBytes = repo.localCache.getCacheSizeBytes()
            showToast("已删除 ${address.name}")
        }
    }

    suspend fun clearAddressInbox(addressName: String): Result<Unit> {
        val profile = activeProfile ?: return Result.failure(IllegalStateException("未配置 Worker"))
        return runCatching {
            CloudMailApi.adminClearInbox(profile, addressName)
            inboxMails = inboxMails.filterNot { it.ownerAddress.equals(addressName, ignoreCase = true) }
            withContext(Dispatchers.IO) {
                repo.localCache.saveMails(profile.workerUrl, MailboxKind.Inbox, inboxMails, inboxCount)
            }
            cacheSizeBytes = repo.localCache.getCacheSizeBytes()
            showToast("已清空 $addressName 收件箱")
        }
    }

    suspend fun clearAddressSent(addressName: String): Result<Unit> {
        val profile = activeProfile ?: return Result.failure(IllegalStateException("未配置 Worker"))
        return runCatching {
            CloudMailApi.adminClearSentItems(profile, addressName)
            sendboxMails = sendboxMails.filterNot { it.ownerAddress.equals(addressName, ignoreCase = true) }
            withContext(Dispatchers.IO) {
                repo.localCache.saveMails(profile.workerUrl, MailboxKind.Sendbox, sendboxMails, sendboxCount)
            }
            cacheSizeBytes = repo.localCache.getCacheSizeBytes()
            showToast("已清空 $addressName 发件箱")
        }
    }

    suspend fun fetchAddressCredential(addressId: Long): Result<AddressCredential> {
        val profile = activeProfile ?: return Result.failure(IllegalStateException("未配置 Worker"))
        return runCatching { CloudMailApi.adminShowAddressCredential(profile, addressId) }
    }

    fun buildOneClickLoginUrl(jwt: String): String? {
        val frontend = activeProfile?.frontendUrl?.trim()?.trimEnd('/').orEmpty()
        if (frontend.isBlank() || jwt.isBlank()) return null
        return "$frontend/?jwt=$jwt"
    }

    // ─── Address Groups ──────────────────────────────────────────────

    fun groupsForAddress(address: String?): List<AddressGroup> {
        val key = address?.trim()?.lowercase().orEmpty()
        if (key.isEmpty()) return emptyList()
        val ids = groupMemberships[key].orEmpty()
        if (ids.isEmpty()) return emptyList()
        val map = addressGroups.associateBy { it.id }
        return ids.mapNotNull { map[it] }
    }

    fun createGroup(name: String, color: AddressGroupColor): Result<AddressGroup> {
        val url = activeProfile?.workerUrl ?: return Result.failure(IllegalStateException("未配置 Worker"))
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return Result.failure(IllegalArgumentException("请输入分组名称"))
        if (addressGroups.any { it.name.equals(trimmed, ignoreCase = true) }) {
            return Result.failure(IllegalArgumentException("分组名称已存在"))
        }
        val now = Instant.now().toString()
        val group = AddressGroup(
            id = "grp_${UUID.randomUUID().toString().take(8)}",
            name = trimmed,
            color = color,
            createdAt = now,
            updatedAt = now,
        )
        val nextGroups = addressGroups + group
        addressGroups = nextGroups
        repo.saveAddressGroupState(url, CloudMailRepository.AddressGroupState(nextGroups, groupMemberships))
        showToast("已创建分组「$trimmed」")
        return Result.success(group)
    }

    fun deleteGroup(groupId: String) {
        val url = activeProfile?.workerUrl ?: return
        val nextGroups = addressGroups.filterNot { it.id == groupId }
        val nextMem = groupMemberships.mapValues { (_, ids) -> ids.filterNot { it == groupId } }
            .filterValues { it.isNotEmpty() }
        addressGroups = nextGroups
        groupMemberships = nextMem
        repo.saveAddressGroupState(url, CloudMailRepository.AddressGroupState(nextGroups, nextMem))
        showToast("已删除分组")
    }

    fun setAddressGroupMembership(address: String, groupId: String, included: Boolean) {
        val url = activeProfile?.workerUrl ?: return
        val key = address.trim().lowercase()
        if (key.isEmpty()) return
        val current = groupMemberships[key].orEmpty()
        val nextIds = if (included) (current + groupId).distinct() else current.filterNot { it == groupId }
        val nextMem = groupMemberships.toMutableMap()
        if (nextIds.isEmpty()) nextMem.remove(key) else nextMem[key] = nextIds
        groupMemberships = nextMem
        repo.saveAddressGroupState(url, CloudMailRepository.AddressGroupState(addressGroups, nextMem))
    }

    // ─── Send Mail ───────────────────────────────────────────────────

    suspend fun sendMail(request: SendMailRequest): Result<Unit> {
        val profile = activeProfile ?: return Result.failure(IllegalStateException("未配置 Worker"))
        return runCatching {
            CloudMailApi.adminSendMail(profile, request)
            showToast("邮件已发送")
        }
    }

    private fun mergeMails(existing: List<ParsedMail>, incoming: List<ParsedMail>): List<ParsedMail> {
        val byId = LinkedHashMap<Long, ParsedMail>()
        for (m in existing) byId[m.id] = m
        for (m in incoming) byId[m.id] = m
        return byId.values.sortedByDescending { it.id }
    }

    private fun mergeFreshHeadPage(existing: List<ParsedMail>, freshPage: List<ParsedMail>): List<ParsedMail> {
        if (freshPage.isEmpty()) return emptyList()
        if (existing.isEmpty()) return freshPage.sortedByDescending { it.id }
        val minFreshId = freshPage.minOf { it.id }
        val freshIds = freshPage.map { it.id }.toHashSet()
        val olderCached = existing.filter { it.id < minFreshId && it.id !in freshIds }
        return (freshPage + olderCached).sortedByDescending { it.id }
    }

    /**
     * Merges a single-address page into the shared mail cache without disturbing other addresses' mails.
     */
    private fun mergeAddressSliceIntoShared(
        shared: List<ParsedMail>,
        address: String,
        freshSlice: List<ParsedMail>,
        isHeadPage: Boolean,
    ): List<ParsedMail> {
        val otherAddresses = shared.filterNot { it.ownerAddress.equals(address, ignoreCase = true) }
        val existingForAddr = shared.filter { it.ownerAddress.equals(address, ignoreCase = true) }
        val mergedForAddr = if (isHeadPage) {
            mergeFreshHeadPage(existingForAddr, freshSlice)
        } else {
            mergeMails(existingForAddr, freshSlice)
        }
        val byId = LinkedHashMap<Long, ParsedMail>()
        for (m in otherAddresses) byId[m.id] = m
        for (m in mergedForAddr) byId[m.id] = m
        return byId.values.sortedByDescending { it.id }
    }

    companion object {
        const val PAGE_SIZE = 30
        const val ADDRESS_PAGE_SIZE = 50
    }
}
