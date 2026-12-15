package io.github.cloudmail.ui.page

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.cloudmail.data.CloudMailController
import io.github.cloudmail.data.ComposeDraft
import io.github.cloudmail.data.OutgoingAttachment
import io.github.cloudmail.data.SendMailRequest
import io.github.cloudmail.ui.component.BarBackdropContent
import io.github.cloudmail.ui.component.BarBlurHost
import io.github.cloudmail.ui.component.CloudCard
import io.github.cloudmail.ui.component.CloudSectionTitle
import io.github.cloudmail.ui.component.CloudTextField
import io.github.cloudmail.ui.component.CloudTopAppBar
import io.github.cloudmail.ui.component.LocalRootBottomBarPadding
import io.github.cloudmail.ui.component.imageVector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.File
import top.yukonga.miuix.kmp.icon.symbol.Image
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import java.util.UUID

private const val MAX_TOTAL_ATTACHMENT_BYTES = 10 * 1024 * 1024 // 10 MB

@Composable
fun ComposePage(
    controller: CloudMailController,
    draft: ComposeDraft = ComposeDraft(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()

    // Default empty sender (only populated when explicitly jumped from Address long-press or Mail reply)
    var fromMail by remember { mutableStateOf("") }
    var fromName by remember { mutableStateOf("") }
    var toMail by remember { mutableStateOf("") }
    var toName by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var inReplyTo by remember { mutableStateOf<String?>(null) }
    var references by remember { mutableStateOf<String?>(null) }
    var attachments by remember { mutableStateOf<List<OutgoingAttachment>>(emptyList()) }
    var isSending by remember { mutableStateOf(false) }

    LaunchedEffect(draft.requestKey) {
        if (draft.requestKey > 0) {
            if (draft.fromMail.isNotBlank()) fromMail = draft.fromMail
            if (draft.fromName.isNotBlank()) fromName = draft.fromName
            if (draft.toMail.isNotBlank()) toMail = draft.toMail
            if (draft.toName.isNotBlank()) toName = draft.toName
            inReplyTo = draft.inReplyTo
            references = draft.references
            if (draft.subject.isNotBlank()) subject = draft.subject
            if (draft.content.isNotBlank()) content = draft.content
        }
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri -> readUriAsAttachment(context, uri, isInline = true) }
            }
            val currentSize = attachments.sumOf { it.size }
            val added = mutableListOf<OutgoingAttachment>()
            var running = currentSize
            for (item in loaded) {
                if (running + item.size > MAX_TOTAL_ATTACHMENT_BYTES) {
                    controller.showToast("附件总大小超过 10 MB，已跳过 ${item.filename}")
                    continue
                }
                running += item.size
                added.add(item)
            }
            if (added.isNotEmpty()) {
                attachments = attachments + added
                controller.showToast("已插入 ${added.size} 张内嵌图片（cid: 引用）")
            }
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri -> readUriAsAttachment(context, uri, isInline = false) }
            }
            val currentSize = attachments.sumOf { it.size }
            val added = mutableListOf<OutgoingAttachment>()
            var running = currentSize
            for (item in loaded) {
                if (running + item.size > MAX_TOTAL_ATTACHMENT_BYTES) {
                    controller.showToast("附件总大小超过 10 MB，已跳过 ${item.filename}")
                    continue
                }
                running += item.size
                added.add(item)
            }
            if (added.isNotEmpty()) {
                attachments = attachments + added
                controller.showToast("已添加 ${added.size} 个文件附件")
            }
        }
    }

    BarBlurHost {
        Scaffold(
            topBar = {
                CloudTopAppBar(
                    title = "发送邮件",
                    subtitle = controller.activeProfile?.name ?: "未配置 Worker",
                    scrollBehavior = scrollBehavior,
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
                        start = 12.dp,
                        end = 12.dp,
                        top = padding.calculateTopPadding() + 6.dp,
                        bottom = 28.dp + LocalRootBottomBarPadding.current,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Compact 2x2 From / To section (wider email field, narrower name field)
                    item {
                        CloudCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    CloudTextField(
                                        value = fromMail,
                                        onValueChange = { fromMail = it },
                                        label = "发件邮箱",
                                        modifier = Modifier.weight(1.75f),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                    )
                                    CloudTextField(
                                        value = fromName,
                                        onValueChange = { fromName = it },
                                        label = "发件名称",
                                        modifier = Modifier.weight(1f),
                                    )
                                }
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
                            }
                        }
                    }

                    // Subject + Enlarged Body Editor + Attachments
                    item {
                        CloudCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CloudTextField(
                                    value = subject,
                                    onValueChange = { subject = it },
                                    label = "邮件主题",
                                )
                                CloudTextField(
                                    value = content,
                                    onValueChange = { content = it },
                                    label = "正文内容（默认转为标准 HTML + 纯文本 MIME 发送）",
                                    singleLine = false,
                                    minLines = 12,
                                    maxLines = 26,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 240.dp),
                                )

                                // Attachment & Inline Image toolbar
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    AttachmentActionPill(
                                        icon = MiuixIcons.Symbol.Image.imageVector,
                                        label = "插入图片 (CID)",
                                        onClick = { imagePickerLauncher.launch("image/*") },
                                        modifier = Modifier.weight(1f),
                                    )
                                    AttachmentActionPill(
                                        icon = MiuixIcons.Symbol.File.imageVector,
                                        label = "添加文件",
                                        onClick = { filePickerLauncher.launch(arrayOf("*/*")) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }

                                if (attachments.isNotEmpty()) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        val totalKb = attachments.sumOf { it.size } / 1024f
                                        Text(
                                            text = "已添加 ${attachments.size} 项（共 ${String.format("%.1f KB", totalKb)}）",
                                            fontSize = 12.sp,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        )
                                        attachments.forEach { att ->
                                            AttachmentChipRow(
                                                attachment = att,
                                                onRemove = {
                                                    attachments = attachments.filterNot { it.id == att.id }
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        TextButton(
                            text = if (isSending) "正在发送..." else "发送邮件",
                            enabled = !isSending &&
                                controller.isConfigured &&
                                fromMail.isNotBlank() &&
                                toMail.isNotBlank() &&
                                subject.isNotBlank(),
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                isSending = true
                                scope.launch {
                                    controller.sendMail(
                                        SendMailRequest(
                                            fromMail = fromMail,
                                            fromName = fromName,
                                            toMail = toMail,
                                            toName = toName,
                                            subject = subject,
                                            isHtml = true,
                                            content = content,
                                            attachments = attachments,
                                            inReplyTo = inReplyTo,
                                            references = references,
                                        )
                                    ).onSuccess {
                                        subject = ""
                                        content = ""
                                        inReplyTo = null
                                        references = null
                                        attachments = emptyList()
                                    }.onFailure {
                                        controller.showToast("发送失败：${it.message}")
                                    }
                                    isSending = false
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun AttachmentActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            modifier = Modifier.size(16.dp),
            tint = MiuixTheme.colorScheme.primary,
        )
        Box(modifier = Modifier.size(6.dp))
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun AttachmentChipRow(
    attachment: OutgoingAttachment,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = if (attachment.isInline) MiuixIcons.Symbol.Image.imageVector else MiuixIcons.Symbol.File.imageVector,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MiuixTheme.colorScheme.primary,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = attachment.filename,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MiuixTheme.colorScheme.onSurface,
            )
            val tag = if (attachment.isInline) {
                "内嵌图片 · cid:${attachment.contentId} · ${formatSize(attachment.size)}"
            } else {
                "附件 · ${formatSize(attachment.size)}"
            }
            Text(
                text = tag,
                fontSize = 11.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = MiuixIcons.Symbol.Close1.imageVector,
            contentDescription = "移除",
            modifier = Modifier
                .size(18.dp)
                .clickable(onClick = onRemove),
            tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
        )
    }
}

internal fun readUriAsAttachment(
    context: Context,
    uri: Uri,
    isInline: Boolean,
): OutgoingAttachment? {
    return runCatching {
        val resolver = context.contentResolver
        var filename = ""
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) filename = cursor.getString(idx).orEmpty()
            }
        }
        val mimeType = resolver.getType(uri).orEmpty().ifBlank {
            if (isInline) "image/png" else "application/octet-stream"
        }
        if (filename.isBlank()) {
            val ext = mimeType.substringAfter('/', "bin").substringBefore(';')
            filename = if (isInline) "image_${System.currentTimeMillis() % 10000}.$ext" else "file_${System.currentTimeMillis() % 10000}.$ext"
        }
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val shortId = UUID.randomUUID().toString().replace("-", "").take(10)
        OutgoingAttachment(
            id = shortId,
            filename = filename,
            mimeType = mimeType,
            bytes = bytes,
            isInline = isInline,
            contentId = if (isInline) "img_$shortId@cloudmail" else null,
        )
    }.getOrNull()
}

private fun formatSize(bytes: Int): String = when {
    bytes >= 1024 * 1024 -> String.format("%.2f MB", bytes / (1024f * 1024f))
    bytes >= 1024 -> String.format("%.1f KB", bytes / 1024f)
    else -> "$bytes B"
}
