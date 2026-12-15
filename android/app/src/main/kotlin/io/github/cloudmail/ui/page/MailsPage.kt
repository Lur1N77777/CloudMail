package io.github.cloudmail.ui.page

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.cloudmail.data.CloudMailController
import io.github.cloudmail.data.MailBoxTab
import io.github.cloudmail.data.MailboxKind
import io.github.cloudmail.data.ParsedMail
import io.github.cloudmail.mail.MailParser
import io.github.cloudmail.mail.TimeUtils
import io.github.cloudmail.ui.component.BarBackdropContent
import io.github.cloudmail.ui.component.BarBlurHost
import io.github.cloudmail.ui.component.CloudCard
import io.github.cloudmail.ui.component.CloudChip
import io.github.cloudmail.ui.component.CloudSearchField
import io.github.cloudmail.ui.component.CloudSegmentedTabs
import io.github.cloudmail.ui.component.CloudSettingsRow
import io.github.cloudmail.ui.component.CloudTopAppBar
import io.github.cloudmail.ui.component.CloudTopBarIconButton
import io.github.cloudmail.ui.component.LocalRootBottomBarPadding
import io.github.cloudmail.ui.component.PlatformActions
import io.github.cloudmail.ui.component.imageVector
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.AddCircle
import top.yukonga.miuix.kmp.icon.symbol.Blocklist
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.MarkAllAsRead
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Reply
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical

@Composable
fun MailsPage(
    controller: CloudMailController,
    isActive: Boolean,
    onOpenMail: (ParsedMail) -> Unit,
    onReplyMail: (ParsedMail) -> Unit,
    onJumpToSettings: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()

    var selectedTab by remember { mutableStateOf(MailBoxTab.Inbox) }
    var query by remember { mutableStateOf("") }
    var selectedGroupId by remember { mutableStateOf<String?>(null) }
    var actionTargetMail by remember { mutableStateOf<ParsedMail?>(null) }
    var showWorkerSwitcher by remember { mutableStateOf(false) }

    val activeProfile = controller.activeProfile

    fun triggerRefresh(loadMore: Boolean = false, userInitiated: Boolean = true) {
        scope.launch {
            when (selectedTab) {
                MailBoxTab.Inbox, MailBoxTab.Spam -> controller.loadInboxMails(loadMore, userInitiated)
                MailBoxTab.Sendbox -> controller.loadSendboxMails(loadMore, userInitiated)
                MailBoxTab.Unknown -> controller.loadUnknownMails(loadMore, userInitiated)
            }
        }
    }

    // Silent background sync on tab entry / cold start: cached emails show immediately without spinning
    LaunchedEffect(isActive, selectedTab, activeProfile?.id) {
        if (!isActive || !controller.isConfigured) return@LaunchedEffect
        when (selectedTab) {
            MailBoxTab.Inbox, MailBoxTab.Spam -> controller.loadInboxMails(loadMore = false, userInitiated = false)
            MailBoxTab.Sendbox -> controller.loadSendboxMails(loadMore = false, userInitiated = false)
            MailBoxTab.Unknown -> controller.loadUnknownMails(loadMore = false, userInitiated = false)
        }
    }

    // Auto-refresh timer for active inbox (silent background sync)
    LaunchedEffect(isActive, controller.refreshIntervalSec, activeProfile?.id, selectedTab) {
        val interval = controller.refreshIntervalSec
        if (!isActive || !controller.isConfigured || interval <= 0) return@LaunchedEffect
        while (true) {
            delay(interval * 1000L)
            if (selectedTab == MailBoxTab.Inbox) {
                controller.loadInboxMails(loadMore = false, userInitiated = false)
            }
        }
    }

    val rawList = when (selectedTab) {
        MailBoxTab.Inbox -> controller.inboxMails.filterNot { controller.isMailSpam(it) }
        MailBoxTab.Spam -> controller.inboxMails.filter { controller.isMailSpam(it) }
        MailBoxTab.Sendbox -> controller.sendboxMails
        MailBoxTab.Unknown -> controller.unknownMails
    }

    val filteredList = remember(rawList, query, selectedGroupId, controller.groupMemberships) {
        val needle = query.trim().lowercase()
        rawList.filter { mail ->
            val groupMatch = if (selectedGroupId == null) {
                true
            } else {
                val owner = mail.ownerAddress?.trim()?.lowercase().orEmpty()
                controller.groupMemberships[owner]?.contains(selectedGroupId) == true
            }
            if (!groupMatch) return@filter false
            if (needle.isEmpty()) return@filter true
            val code = MailParser.getVerificationCode(mail).orEmpty()
            listOfNotNull(
                mail.subject,
                mail.from?.name,
                mail.from?.address,
                mail.ownerAddress,
                MailParser.getRecipientsDisplay(mail),
                code,
                MailParser.getMailPreview(mail, 200),
            ).any { it.lowercase().contains(needle) }
        }
    }

    // Keep newly arrived top emails cleanly below the top bar instead of shifting under tabs
    val topMailId = filteredList.firstOrNull()?.id
    LaunchedEffect(topMailId, selectedTab) {
        if (topMailId != null && listState.firstVisibleItemIndex <= 1) {
            listState.scrollToItem(0, 0)
            scrollBehavior.state.heightOffset = 0f
            scrollBehavior.state.contentOffset = 0f
        }
    }

    val isSyncing = when (selectedTab) {
        MailBoxTab.Inbox, MailBoxTab.Spam -> controller.isLoadingInbox
        MailBoxTab.Sendbox -> controller.isLoadingSendbox
        MailBoxTab.Unknown -> controller.isLoadingUnknown
    }
    // Only drive PullToRefresh indicator when user explicitly pulls to refresh (not during silent startup sync)
    val isPullRefreshing = when (selectedTab) {
        MailBoxTab.Inbox, MailBoxTab.Spam -> controller.isPullRefreshingInbox
        MailBoxTab.Sendbox -> controller.isPullRefreshingSendbox
        MailBoxTab.Unknown -> controller.isPullRefreshingUnknown
    }
    val hasMore = when (selectedTab) {
        MailBoxTab.Inbox, MailBoxTab.Spam -> controller.inboxHasMore
        MailBoxTab.Sendbox -> controller.sendboxHasMore
        MailBoxTab.Unknown -> controller.unknownHasMore
    }

    val topSubtitle = when {
        activeProfile == null -> "请先配置 Worker"
        isSyncing && rawList.isNotEmpty() -> "${activeProfile.name} · 后台同步中"
        isSyncing -> "${activeProfile.name} · 首次加载中"
        else -> activeProfile.name
    }

    BarBlurHost {
        Scaffold(
            topBar = {
                CloudTopAppBar(
                    title = "邮件",
                    subtitle = topSubtitle,
                    scrollBehavior = scrollBehavior,
                    expandable = false,
                    actions = {
                        if (selectedTab == MailBoxTab.Inbox && controller.unreadMailKeys.isNotEmpty()) {
                            CloudTopBarIconButton(onClick = { controller.markAllRead() }) {
                                Icon(MiuixIcons.Symbol.MarkAllAsRead.imageVector, contentDescription = "全部已读")
                            }
                        }
                        CloudTopBarIconButton(
                            onClick = { triggerRefresh(loadMore = false, userInitiated = true) },
                            enabled = controller.isConfigured && !isSyncing,
                        ) {
                            Icon(MiuixIcons.Symbol.Refresh.imageVector, contentDescription = "刷新")
                        }
                    },
                    bottomContent = {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CloudSegmentedTabs(
                                tabs = MailBoxTab.entries.map { it.label },
                                selectedIndex = MailBoxTab.entries.indexOf(selectedTab),
                                onSelect = { idx -> selectedTab = MailBoxTab.entries[idx] },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            CloudSearchField(
                                label = "搜索发件人、收件地址、主题或验证码",
                                query = query,
                                onQueryChange = { query = it },
                            )
                        }
                    },
                )
            },
        ) { padding ->
            BarBackdropContent(modifier = Modifier.fillMaxSize()) {
                if (!controller.isConfigured) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CloudCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text("尚未配置 Worker 节点", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "请前往设置页添加 Cloudflare Temp Email 的 Worker 地址和管理员密码。",
                                    fontSize = 14.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                                TextButton(
                                    text = "前往配置",
                                    onClick = onJumpToSettings,
                                    colors = ButtonDefaults.textButtonColorsPrimary(),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                } else {
                    PullToRefresh(
                        isRefreshing = isPullRefreshing,
                        onRefresh = { triggerRefresh(loadMore = false, userInitiated = true) },
                        modifier = Modifier.fillMaxSize(),
                        topAppBarScrollBehavior = scrollBehavior,
                        contentPadding = PaddingValues(top = padding.calculateTopPadding()),
                        refreshTexts = listOf("下拉刷新", "松开刷新", "正在拉取邮件...", "已更新"),
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .overScrollVertical()
                                .nestedScroll(scrollBehavior.nestedScrollConnection),
                            contentPadding = PaddingValues(
                                start = 12.dp,
                                end = 12.dp,
                                top = padding.calculateTopPadding() + 10.dp,
                                bottom = 24.dp + LocalRootBottomBarPadding.current,
                            ),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            // Fixed-key anchor at index 0 prevents prepended new emails from shifting scroll under topBar
                            item(key = "list-top-anchor") {
                                Spacer(Modifier.height(1.dp))
                            }
                            if (controller.workerProfiles.size > 1 || controller.addressGroups.isNotEmpty()) {
                                item {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (controller.workerProfiles.size > 1) {
                                            CloudChip(
                                                label = "节点：${activeProfile?.name.orEmpty()} ▾",
                                                selected = true,
                                                onClick = { showWorkerSwitcher = true },
                                            )
                                        }
                                        if (controller.addressGroups.isNotEmpty()) {
                                            CloudChip(
                                                label = "全部分组",
                                                selected = selectedGroupId == null,
                                                onClick = { selectedGroupId = null },
                                            )
                                            controller.addressGroups.forEach { group ->
                                                CloudChip(
                                                    label = group.name,
                                                    selected = selectedGroupId == group.id,
                                                    accentColor = Color(group.color.argb),
                                                    onClick = {
                                                        selectedGroupId = if (selectedGroupId == group.id) null else group.id
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (!controller.mailError.isNullOrBlank()) {
                                item {
                                    CloudCard(
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = "加载提示：${controller.mailError}",
                                            modifier = Modifier.padding(14.dp),
                                            color = MiuixTheme.colorScheme.error,
                                            fontSize = 13.sp,
                                        )
                                    }
                                }
                            }

                            if (filteredList.isEmpty() && !isSyncing) {
                                item {
                                    CloudCard(modifier = Modifier.fillMaxWidth()) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(28.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = if (query.isNotBlank()) "未找到匹配的邮件" else "当前列表暂无邮件",
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Medium,
                                            )
                                            Text(
                                                text = "下拉可刷新最新邮件",
                                                fontSize = 13.sp,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            )
                                        }
                                    }
                                }
                            } else if (filteredList.isEmpty() && isSyncing) {
                                item {
                                    CloudCard(modifier = Modifier.fillMaxWidth()) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(28.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = "正在首次同步邮件...",
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Medium,
                                            )
                                            Text(
                                                text = "完成后会自动缓存到本地，下次秒开",
                                                fontSize = 13.sp,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            )
                                        }
                                    }
                                }
                            }

                            items(
                                items = filteredList,
                                key = { "${selectedTab.name}-${it.id}" },
                            ) { mail ->
                                MailListItemCard(
                                    mail = mail,
                                    isUnread = controller.isMailUnread(mail),
                                    isSent = selectedTab == MailBoxTab.Sendbox,
                                    onClick = {
                                        controller.markMailRead(mail)
                                        onOpenMail(mail)
                                    },
                                    onLongPress = { actionTargetMail = mail },
                                    onCopyCode = { code ->
                                        if (PlatformActions.copyToClipboard(context, "验证码", code)) {
                                            controller.markMailRead(mail)
                                            controller.showToast("验证码 $code 已复制")
                                        }
                                    },
                                )
                            }

                            if (hasMore && query.isBlank()) {
                                item {
                                    TextButton(
                                        text = if (isSyncing) "加载中..." else "加载更多",
                                        enabled = !isSyncing,
                                        onClick = { triggerRefresh(loadMore = true, userInitiated = false) },
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Long-press mail action sheet
    val targetMail = actionTargetMail
    OverlayBottomSheet(
        show = targetMail != null,
        title = targetMail?.subject ?: "邮件操作",
        onDismissRequest = { actionTargetMail = null },
    ) {
        if (targetMail != null) {
            val code = remember(targetMail.id) { MailParser.getVerificationCode(targetMail) }
            val senderAddr = targetMail.from?.address?.trim().orEmpty()
            val isSpam = controller.isMailSpam(targetMail)

            Column(
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CloudCard(modifier = Modifier.fillMaxWidth()) {
                    if (targetMail.mailboxKind != MailboxKind.Sendbox && senderAddr.isNotEmpty()) {
                        CloudSettingsRow(
                            title = "回复此邮件",
                            summary = "回复给 $senderAddr",
                            icon = MiuixIcons.Symbol.Reply.imageVector,
                            showArrow = false,
                            onClick = {
                                val replyTarget = targetMail
                                actionTargetMail = null
                                onReplyMail(replyTarget)
                            },
                        )
                    }
                    if (!code.isNullOrBlank()) {
                        CloudSettingsRow(
                            title = "复制验证码：$code",
                            icon = MiuixIcons.Symbol.Copy.imageVector,
                            showArrow = false,
                            onClick = {
                                PlatformActions.copyToClipboard(context, "验证码", code)
                                controller.markMailRead(targetMail)
                                controller.showToast("验证码 $code 已复制")
                                actionTargetMail = null
                            },
                        )
                    }
                    if (targetMail.mailboxKind == MailboxKind.Unknown && !targetMail.ownerAddress.isNullOrBlank()) {
                        val fullAddr = targetMail.ownerAddress
                        val parts = fullAddr.split("@")
                        if (parts.size == 2) {
                            CloudSettingsRow(
                                title = "一键创建此邮箱",
                                summary = fullAddr,
                                icon = MiuixIcons.Symbol.AddCircle.imageVector,
                                showArrow = false,
                                onClick = {
                                    actionTargetMail = null
                                    scope.launch {
                                        controller.createAddress(
                                            name = parts[0],
                                            domain = parts[1],
                                            enablePrefix = false,
                                            enableRandomSubdomain = false,
                                        ).onFailure { controller.showToast("创建失败：${it.message}") }
                                    }
                                },
                            )
                        }
                    }
                    if (targetMail.mailboxKind != MailboxKind.Sendbox && senderAddr.isNotEmpty()) {
                        CloudSettingsRow(
                            title = if (isSpam) "取消拒收发件人" else "拒收此发件人",
                            summary = senderAddr,
                            icon = MiuixIcons.Symbol.Blocklist.imageVector,
                            showArrow = false,
                            onClick = {
                                if (isSpam) controller.unblockSender(senderAddr) else controller.blockSender(senderAddr)
                                actionTargetMail = null
                            },
                        )
                    }
                    CloudSettingsRow(
                        title = "删除邮件",
                        summary = "从服务器永久移除",
                        icon = MiuixIcons.Symbol.Delete.imageVector,
                        showArrow = false,
                        onClick = {
                            actionTargetMail = null
                            scope.launch {
                                controller.deleteMail(targetMail)
                                    .onFailure { controller.showToast("删除失败：${it.message}") }
                            }
                        },
                    )
                }
            }
        }
    }

    // Worker Switcher Bottom Sheet
    OverlayBottomSheet(
        show = showWorkerSwitcher,
        title = "切换 Worker 节点",
        onDismissRequest = { showWorkerSwitcher = false },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CloudCard(modifier = Modifier.fillMaxWidth()) {
                controller.workerProfiles.forEach { wp ->
                    val active = wp.id == activeProfile?.id
                    CloudSettingsRow(
                        title = wp.name + if (active) "（当前）" else "",
                        summary = wp.workerUrl,
                        showArrow = false,
                        onClick = {
                            controller.switchActiveWorker(wp.id)
                            showWorkerSwitcher = false
                            scope.launch {
                                controller.refreshOverview()
                                controller.loadInboxMails()
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun MailListItemCard(
    mail: ParsedMail,
    isUnread: Boolean,
    isSent: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onCopyCode: (String) -> Unit,
) {
    val preview = remember(mail.id, mail.text, mail.html) { MailParser.getMailPreview(mail, 95) }
    val code = remember(mail.id, mail.subject, mail.text, mail.metadata) { MailParser.getVerificationCode(mail) }
    val timeText = remember(mail.date, mail.createdAt) {
        TimeUtils.formatShanghaiRelative(mail.date.ifBlank { mail.createdAt })
    }
    val primaryParty = remember(mail.id, isSent) {
        if (isSent) {
            MailParser.getRecipientsDisplay(mail).ifBlank { mail.ownerAddress ?: "未知收件人" }
        } else {
            MailParser.getSenderDisplay(mail)
        }
    }

    CloudCard(
        modifier = Modifier.fillMaxWidth(),
        pressFeedbackType = PressFeedbackType.Sink,
        showIndication = true,
        onClick = onClick,
        onLongPress = onLongPress,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isUnread) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(MiuixTheme.colorScheme.primary),
                        )
                        Spacer(Modifier.width(7.dp))
                    }
                    Text(
                        text = primaryParty,
                        fontSize = 14.sp,
                        fontWeight = if (isUnread) FontWeight.Bold else FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = timeText,
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }

            Text(
                text = mail.subject.ifBlank { "(无主题)" },
                fontSize = 15.sp,
                fontWeight = if (isUnread) FontWeight.SemiBold else FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (preview.isNotBlank()) {
                Text(
                    text = preview,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val targetAddr = if (isSent) mail.from?.address ?: mail.ownerAddress else mail.ownerAddress
                if (!targetAddr.isNullOrBlank()) {
                    Text(
                        text = (if (isSent) "发自 " else "收件 ") + targetAddr,
                        fontSize = 11.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }

                if (!code.isNullOrBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.14f))
                            .clickable { onCopyCode(code) }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "码 $code",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = MiuixTheme.colorScheme.primary,
                        )
                        Icon(
                            imageVector = MiuixIcons.Symbol.Copy.imageVector,
                            contentDescription = "复制验证码",
                            modifier = Modifier.size(13.dp),
                            tint = MiuixTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}
