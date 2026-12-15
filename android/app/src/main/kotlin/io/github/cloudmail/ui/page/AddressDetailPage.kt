package io.github.cloudmail.ui.page

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import io.github.cloudmail.data.OutgoingAttachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.icon.symbol.File
import top.yukonga.miuix.kmp.icon.symbol.Image
import top.yukonga.miuix.kmp.icon.symbol.Reply
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.cloudmail.data.AdminAddress
import io.github.cloudmail.data.CloudMailController
import io.github.cloudmail.data.MailboxKind
import io.github.cloudmail.data.ParsedMail
import io.github.cloudmail.data.SendMailRequest
import io.github.cloudmail.ui.component.BarBackdropContent
import io.github.cloudmail.ui.component.BarBlurHost
import io.github.cloudmail.ui.component.CloudCard
import io.github.cloudmail.ui.component.CloudSegmentedTabs
import io.github.cloudmail.ui.component.CloudSettingsRow
import io.github.cloudmail.ui.component.CloudTextField
import io.github.cloudmail.ui.component.CloudTopAppBar
import io.github.cloudmail.ui.component.CloudTopBarIconButton
import io.github.cloudmail.ui.component.PlatformActions
import io.github.cloudmail.ui.component.imageVector
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.Clear
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Key
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

@Composable
fun AddressDetailPage(
    address: AdminAddress,
    controller: CloudMailController,
    onOpenMail: (ParsedMail) -> Unit,
    onReplyMail: (ParsedMail) -> Unit = {},
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()

    var selectedTab by remember { mutableIntStateOf(0) } // 0=收件箱, 1=发件箱, 2=发邮件
    var isLoading by remember { mutableStateOf(false) }
    var isPullRefreshing by remember { mutableStateOf(false) }

    var inboxNextOffset by remember(address.name) { mutableIntStateOf(0) }
    var inboxHasMore by remember(address.name) { mutableStateOf(false) }
    var sentNextOffset by remember(address.name) { mutableIntStateOf(0) }
    var sentHasMore by remember(address.name) { mutableStateOf(false) }

    // Directly backed by the shared controller.inboxMails / controller.sendboxMails cache!
    val inboxList = remember(controller.inboxMails, address.name) {
        controller.inboxMails.filter { it.ownerAddress.equals(address.name, ignoreCase = true) }
    }
    val sentList = remember(controller.sendboxMails, address.name) {
        controller.sendboxMails.filter { it.ownerAddress.equals(address.name, ignoreCase = true) }
    }

    // Compose form state scoped to this address
    var fromName by remember(address.name) { mutableStateOf("") }
    var toMail by remember(address.name) { mutableStateOf("") }
    var toName by remember(address.name) { mutableStateOf("") }
    var subject by remember(address.name) { mutableStateOf("") }
    var content by remember(address.name) { mutableStateOf("") }
    var attachments by remember(address.name) { mutableStateOf<List<OutgoingAttachment>>(emptyList()) }
    var isSending by remember { mutableStateOf(false) }
    var actionTargetMail by remember { mutableStateOf<ParsedMail?>(null) }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                uris.mapNotNull { readUriAsAttachment(context, it, isInline = true) }
            }
            if (loaded.isNotEmpty()) {
                attachments = attachments + loaded
                controller.showToast("已插入 ${loaded.size} 张内嵌图片（cid:）")
            }
        }
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                uris.mapNotNull { readUriAsAttachment(context, it, isInline = false) }
            }
            if (loaded.isNotEmpty()) {
                attachments = attachments + loaded
                controller.showToast("已添加 ${loaded.size} 个文件附件")
            }
        }
    }

    fun loadMails(loadMore: Boolean = false, userInitiated: Boolean = false) {
        if (isLoading) return
        val kind = if (selectedTab == 1) MailboxKind.Sendbox else MailboxKind.Inbox
        val offset = if (loadMore) {
            if (kind == MailboxKind.Sendbox) sentNextOffset else inboxNextOffset
        } else {
            0
        }
        scope.launch {
            isLoading = true
            if (userInitiated && !loadMore) isPullRefreshing = true
            controller.loadAddressMailsIntoSharedCache(
                address = address.name,
                kind = kind,
                offset = offset,
                limit = CloudMailController.PAGE_SIZE,
            ).onSuccess { meta ->
                if (kind == MailboxKind.Sendbox) {
                    sentNextOffset = offset + meta.fetchedCount
                    sentHasMore = meta.hasMore
                } else {
                    inboxNextOffset = offset + meta.fetchedCount
                    inboxHasMore = meta.hasMore
                }
            }.onFailure { err ->
                val activeList = if (kind == MailboxKind.Sendbox) sentList else inboxList
                if (userInitiated || activeList.isEmpty()) {
                    controller.showToast("加载失败：${err.message}")
                }
            }
            isLoading = false
            isPullRefreshing = false
        }
    }

    LaunchedEffect(address.name, selectedTab) {
        if (selectedTab == 0 || selectedTab == 1) {
            loadMails(loadMore = false, userInitiated = false)
        }
    }

    BarBlurHost {
        Scaffold(
            topBar = {
                CloudTopAppBar(
                    title = "单地址管理",
                    largeTitle = "单地址管理",
                    subtitle = if (isLoading && selectedTab != 2) "${address.name} · 同步中" else address.name,
                    scrollBehavior = scrollBehavior,
                    navigationIcon = {
                        CloudTopBarIconButton(onClick = onBack) {
                            Icon(MiuixIcons.Symbol.Back.imageVector, contentDescription = "返回")
                        }
                    },
                    actions = {
                        CloudTopBarIconButton(
                            onClick = {
                                PlatformActions.copyToClipboard(context, "邮箱地址", address.name)
                                controller.showToast("地址已复制")
                            },
                        ) {
                            Icon(MiuixIcons.Symbol.Copy.imageVector, contentDescription = "复制地址")
                        }
                        CloudTopBarIconButton(
                            onClick = {
                                scope.launch {
                                    controller.fetchAddressCredential(address.id)
                                        .onSuccess { cred ->
                                            val jwt = cred.jwt.orEmpty()
                                            if (jwt.isNotBlank()) {
                                                PlatformActions.copyToClipboard(context, "JWT", jwt)
                                                controller.showToast("JWT 凭证已复制")
                                            } else {
                                                controller.showToast("该地址未返回 JWT")
                                            }
                                        }
                                        .onFailure { controller.showToast("获取凭证失败：${it.message}") }
                                }
                            },
                        ) {
                            Icon(MiuixIcons.Symbol.Key.imageVector, contentDescription = "复制 JWT")
                        }
                        if (selectedTab != 2) {
                            CloudTopBarIconButton(
                                onClick = {
                                    scope.launch {
                                        val res = if (selectedTab == 0) {
                                            controller.clearAddressInbox(address.name)
                                        } else {
                                            controller.clearAddressSent(address.name)
                                        }
                                        res.onFailure { controller.showToast("清空失败：${it.message}") }
                                    }
                                },
                            ) {
                                Icon(MiuixIcons.Symbol.Clear.imageVector, contentDescription = "清空")
                            }
                        }
                    },
                    bottomContent = {
                        CloudSegmentedTabs(
                            tabs = listOf("收件箱", "发件箱", "发邮件"),
                            selectedIndex = selectedTab,
                            onSelect = { selectedTab = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    },
                )
            },
        ) { padding ->
            BarBackdropContent(modifier = Modifier.fillMaxSize()) {
                if (selectedTab == 2) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .overScrollVertical()
                            .nestedScroll(scrollBehavior.nestedScrollConnection),
                        contentPadding = PaddingValues(
                            start = 14.dp,
                            end = 14.dp,
                            top = padding.calculateTopPadding() + 8.dp,
                            bottom = 32.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item {
                            CloudCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = "发件身份：${address.name}",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MiuixTheme.colorScheme.primary,
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        CloudTextField(
                                            value = toMail,
                                            onValueChange = { toMail = it },
                                            label = "收件邮箱",
                                            modifier = Modifier.weight(1.75f),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                        )
                                        CloudTextField(
                                            value = toName,
                                            onValueChange = { toName = it },
                                            label = "收件名称",
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        CloudTextField(
                                            value = subject,
                                            onValueChange = { subject = it },
                                            label = "邮件主题",
                                            modifier = Modifier.weight(1.75f),
                                        )
                                        CloudTextField(
                                            value = fromName,
                                            onValueChange = { fromName = it },
                                            label = "发件名称",
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    CloudTextField(
                                        value = content,
                                        onValueChange = { content = it },
                                        label = "正文内容（默认转为标准 HTML + 纯文本 MIME 发送）",
                                        singleLine = false,
                                        minLines = 10,
                                        maxLines = 22,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 210.dp),
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        AttachmentActionPill(
                                            icon = MiuixIcons.Symbol.Image.imageVector,
                                            label = "插入图片 (CID)",
                                            onClick = { imagePicker.launch("image/*") },
                                            modifier = Modifier.weight(1f),
                                        )
                                        AttachmentActionPill(
                                            icon = MiuixIcons.Symbol.File.imageVector,
                                            label = "添加文件",
                                            onClick = { filePicker.launch(arrayOf("*/*")) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    if (attachments.isNotEmpty()) {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            attachments.forEach { att ->
                                                AttachmentChipRow(
                                                    attachment = att,
                                                    onRemove = { attachments = attachments.filterNot { it.id == att.id } },
                                                )
                                            }
                                        }
                                    }
                                    TextButton(
                                        text = if (isSending) "正在发送..." else "发送邮件",
                                        enabled = !isSending && toMail.isNotBlank() && subject.isNotBlank(),
                                        colors = ButtonDefaults.textButtonColorsPrimary(),
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = {
                                            isSending = true
                                            scope.launch {
                                                controller.sendMail(
                                                    SendMailRequest(
                                                        fromMail = address.name,
                                                        fromName = fromName,
                                                        toMail = toMail,
                                                        toName = toName,
                                                        subject = subject,
                                                        isHtml = true,
                                                        content = content,
                                                        attachments = attachments,
                                                    )
                                                ).onSuccess {
                                                    subject = ""
                                                    content = ""
                                                    attachments = emptyList()
                                                }.onFailure { controller.showToast("发送失败：${it.message}") }
                                                isSending = false
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                } else {
                    val activeList = if (selectedTab == 0) inboxList else sentList
                    val hasMore = if (selectedTab == 0) inboxHasMore else sentHasMore
                    PullToRefresh(
                        isRefreshing = isPullRefreshing,
                        onRefresh = { loadMails(loadMore = false, userInitiated = true) },
                        modifier = Modifier.fillMaxSize(),
                        topAppBarScrollBehavior = scrollBehavior,
                        contentPadding = PaddingValues(top = padding.calculateTopPadding()),
                        refreshTexts = listOf("下拉刷新", "松开刷新", "拉取邮件中...", "已更新"),
                    ) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .overScrollVertical()
                                .nestedScroll(scrollBehavior.nestedScrollConnection),
                            contentPadding = PaddingValues(
                                start = 12.dp,
                                end = 12.dp,
                                top = padding.calculateTopPadding() + 6.dp,
                                bottom = 32.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "ID #${address.id}",
                                        fontSize = 12.sp,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                    Text(
                                        text = "已缓存 ${activeList.size} 封",
                                        fontSize = 12.sp,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                }
                            }
                            if (activeList.isEmpty() && !isLoading) {
                                item {
                                    CloudCard(modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            text = if (selectedTab == 0) "这个地址还没有收到邮件" else "这个地址还没有发件记录",
                                            modifier = Modifier.padding(24.dp),
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        )
                                    }
                                }
                            }
                            items(activeList, key = { "${selectedTab}-${it.id}" }) { mail ->
                                MailListItemCard(
                                    mail = mail,
                                    isUnread = selectedTab == 0 && controller.isMailUnread(mail),
                                    isSent = selectedTab == 1,
                                    onClick = {
                                        controller.markMailRead(mail)
                                        onOpenMail(mail)
                                    },
                                    onLongPress = {
                                        if (selectedTab == 0) actionTargetMail = mail
                                    },
                                    onCopyCode = { code ->
                                        PlatformActions.copyToClipboard(context, "验证码", code)
                                        controller.markMailRead(mail)
                                        controller.showToast("验证码 $code 已复制")
                                    },
                                )
                            }
                            if (hasMore) {
                                item {
                                    TextButton(
                                        text = if (isLoading) "加载中..." else "加载更多",
                                        enabled = !isLoading,
                                        onClick = { loadMails(loadMore = true, userInitiated = false) },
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

    val target = actionTargetMail
    OverlayBottomSheet(
        show = target != null,
        title = target?.subject ?: "邮件操作",
        onDismissRequest = { actionTargetMail = null },
    ) {
        if (target != null) {
            val senderAddr = target.from?.address?.trim().orEmpty()
            Column(
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CloudCard(modifier = Modifier.fillMaxWidth()) {
                    if (senderAddr.isNotEmpty()) {
                        CloudSettingsRow(
                            title = "回复此邮件",
                            summary = "回复给 $senderAddr",
                            icon = MiuixIcons.Symbol.Reply.imageVector,
                            showArrow = false,
                            onClick = {
                                val r = target
                                actionTargetMail = null
                                onReplyMail(r)
                            },
                        )
                    }
                }
            }
        }
    }
}
