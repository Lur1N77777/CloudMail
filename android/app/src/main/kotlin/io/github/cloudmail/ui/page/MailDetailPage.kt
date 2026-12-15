package io.github.cloudmail.ui.page

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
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
import io.github.cloudmail.data.MailboxKind
import io.github.cloudmail.data.ParsedMail
import io.github.cloudmail.mail.MailParser
import io.github.cloudmail.mail.TimeUtils
import io.github.cloudmail.ui.component.BarBackdropContent
import io.github.cloudmail.ui.component.BarBlurHost
import io.github.cloudmail.ui.component.CloudCard
import io.github.cloudmail.ui.component.CloudSectionTitle
import io.github.cloudmail.ui.component.CloudTopAppBar
import io.github.cloudmail.ui.component.CloudTopBarIconButton
import io.github.cloudmail.ui.component.HtmlMailView
import io.github.cloudmail.ui.component.PlatformActions
import io.github.cloudmail.ui.component.imageVector
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.Blocklist
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.File
import top.yukonga.miuix.kmp.icon.symbol.Reply
import top.yukonga.miuix.kmp.icon.symbol.Share
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

@Composable
fun MailDetailPage(
    mail: ParsedMail,
    controller: CloudMailController,
    onReply: () -> Unit = {},
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()
    var showDeleteConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(mail.id) {
        if (mail.mailboxKind != MailboxKind.Sendbox) {
            controller.markMailRead(mail)
        }
    }

    val code = remember(mail.id, mail.subject, mail.text, mail.metadata) { MailParser.getVerificationCode(mail) }
    val isSent = mail.mailboxKind == MailboxKind.Sendbox
    val kindLabel = when (mail.mailboxKind) {
        MailboxKind.Sendbox -> "管理员发件"
        MailboxKind.Unknown -> "未创建地址收件"
        MailboxKind.Inbox -> "管理员收件"
    }
    val senderDisplay = remember(mail.id) {
        MailParser.formatMailboxDisplay(mail.from, addressFirst = true)
            .ifBlank { mail.ownerAddress ?: "—" }
    }
    val recipientDisplay = remember(mail.id) {
        MailParser.getRecipientsDisplay(mail, preferOwner = !isSent).ifBlank { "—" }
    }
    val shanghaiTime = remember(mail.date, mail.createdAt) {
        TimeUtils.formatShanghaiFull(mail.date.ifBlank { mail.createdAt })
    }
    val spamSender = mail.from?.address?.trim().orEmpty()
    val isSpam = controller.isMailSpam(mail)

    BarBlurHost {
        Scaffold(
            topBar = {
                CloudTopAppBar(
                    title = "邮件详情",
                    largeTitle = "邮件详情",
                    subtitle = kindLabel,
                    scrollBehavior = scrollBehavior,
                    navigationIcon = {
                        CloudTopBarIconButton(onClick = onBack) {
                            Icon(MiuixIcons.Symbol.Back.imageVector, contentDescription = "返回")
                        }
                    },
                    actions = {
                        if (!isSent && spamSender.isNotEmpty()) {
                            CloudTopBarIconButton(onClick = onReply) {
                                Icon(MiuixIcons.Symbol.Reply.imageVector, contentDescription = "回复邮件")
                            }
                        }
                        CloudTopBarIconButton(
                            onClick = {
                                PlatformActions.exportAndShareMail(context, mail)
                                    .onSuccess { controller.showToast("已导出 $it") }
                                    .onFailure { controller.showToast("分享失败：${it.message}") }
                            },
                        ) {
                            Icon(MiuixIcons.Symbol.Share.imageVector, contentDescription = "分享导出")
                        }
                        if (!isSent && spamSender.isNotEmpty()) {
                            CloudTopBarIconButton(
                                onClick = {
                                    if (isSpam) controller.unblockSender(spamSender)
                                    else controller.blockSender(spamSender)
                                },
                            ) {
                                Icon(
                                    imageVector = MiuixIcons.Symbol.Blocklist.imageVector,
                                    contentDescription = if (isSpam) "取消拒收" else "拒收发件人",
                                    tint = if (isSpam) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface,
                                )
                            }
                        }
                        CloudTopBarIconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(MiuixIcons.Symbol.Delete.imageVector, contentDescription = "删除")
                        }
                    },
                )
            },
        ) { padding ->
            BarBackdropContent(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .overScrollVertical()
                        .nestedScroll(scrollBehavior.nestedScrollConnection),
                    contentPadding = PaddingValues(
                        start = 14.dp,
                        end = 14.dp,
                        top = padding.calculateTopPadding() + 8.dp,
                        bottom = 36.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        Text(
                            text = mail.subject.ifBlank { "(无主题)" },
                            fontSize = 21.sp,
                            lineHeight = 28.sp,
                            fontWeight = FontWeight.Bold,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                    }

                    item {
                        CloudCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                MetaLine(
                                    label = "发件人",
                                    value = senderDisplay,
                                    copyValue = mail.from?.address,
                                    onCopy = { v ->
                                        PlatformActions.copyToClipboard(context, "发件人", v)
                                        controller.showToast("发件人已复制")
                                    },
                                )
                                MetaLine(
                                    label = "收件人",
                                    value = recipientDisplay,
                                    copyValue = mail.ownerAddress ?: mail.to.firstOrNull()?.address,
                                    onCopy = { v ->
                                        PlatformActions.copyToClipboard(context, "收件人", v)
                                        controller.showToast("收件人已复制")
                                    },
                                )
                                MetaLine(
                                    label = "时间",
                                    value = shanghaiTime,
                                    copyValue = null,
                                    onCopy = {},
                                )
                            }
                        }
                    }

                    if (!code.isNullOrBlank()) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
                                    .clickable {
                                        PlatformActions.copyToClipboard(context, "验证码", code)
                                        controller.showToast("验证码 $code 已复制")
                                    }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column {
                                    Text(
                                        text = "识别到验证码（点击复制）",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MiuixTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = code,
                                        fontSize = 24.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 1.sp,
                                        color = MiuixTheme.colorScheme.onSurface,
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(MiuixTheme.colorScheme.primary),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = MiuixIcons.Symbol.Copy.imageVector,
                                        contentDescription = "复制验证码",
                                        modifier = Modifier.size(18.dp),
                                        tint = Color.White,
                                    )
                                }
                            }
                        }
                    }

                    item {
                        HtmlMailView(
                            mail = mail,
                            defaultDarkAdapt = controller.htmlDarkAdapt,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    if (mail.attachments.isNotEmpty()) {
                        item {
                            CloudSectionTitle("附件 (${mail.attachments.size})")
                            CloudCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    mail.attachments.forEach { att ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(
                                                imageVector = MiuixIcons.Symbol.File.imageVector,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            )
                                            Text(
                                                text = att.filename,
                                                fontSize = 13.sp,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (att.size > 0) {
                                                Text(
                                                    text = String.format("%.1f KB", att.size / 1024f),
                                                    fontSize = 11.sp,
                                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        CloudSectionTitle("更多信息")
                        CloudCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                MetaLine("邮件 ID", "#${mail.id}", null) {}
                                if (!mail.ownerAddress.isNullOrBlank()) {
                                    MetaLine(
                                        label = if (isSent) "发件地址" else "系统地址",
                                        value = mail.ownerAddress,
                                        copyValue = mail.ownerAddress,
                                        onCopy = { v ->
                                            PlatformActions.copyToClipboard(context, "地址", v)
                                            controller.showToast("已复制 $v")
                                        },
                                    )
                                }
                                if (!mail.messageId.isNullOrBlank()) {
                                    MetaLine("Message-ID", mail.messageId, mail.messageId) { v ->
                                        PlatformActions.copyToClipboard(context, "Message-ID", v)
                                        controller.showToast("Message-ID 已复制")
                                    }
                                }
                                MetaLine("邮件类型", kindLabel, null) {}
                            }
                        }
                    }
                }
            }
        }
    }

    OverlayDialog(
        show = showDeleteConfirm,
        title = "删除邮件",
        summary = "确定从服务器永久删除「${mail.subject.take(40)}」吗？",
        onDismissRequest = { showDeleteConfirm = false },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TextButton(
                text = "取消",
                onClick = { showDeleteConfirm = false },
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = "删除",
                colors = ButtonDefaults.textButtonColorsPrimary(),
                modifier = Modifier.weight(1f),
                onClick = {
                    showDeleteConfirm = false
                    scope.launch {
                        controller.deleteMail(mail)
                            .onSuccess { onBack() }
                            .onFailure { controller.showToast("删除失败：${it.message}") }
                    }
                },
            )
        }
    }
}

@Composable
private fun MetaLine(
    label: String,
    value: String,
    copyValue: String?,
    onCopy: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .let { mod ->
                if (!copyValue.isNullOrBlank()) mod.clickable { onCopy(copyValue) } else mod
            },
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(top = 1.dp),
        )
        Text(
            text = value,
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (!copyValue.isNullOrBlank()) {
            Icon(
                imageVector = MiuixIcons.Symbol.Copy.imageVector,
                contentDescription = "复制",
                modifier = Modifier.size(14.dp).padding(top = 2.dp),
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        }
    }
}
