package io.github.cloudmail.ui.page

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.cloudmail.BuildConfig
import io.github.cloudmail.data.CloudMailController
import io.github.cloudmail.data.NavBarStyle
import io.github.cloudmail.data.ThemeMode
import io.github.cloudmail.data.WorkerProfile
import io.github.cloudmail.data.WorkerStatus
import io.github.cloudmail.ui.component.BarBackdropContent
import io.github.cloudmail.ui.component.BarBlurHost
import io.github.cloudmail.ui.component.CloudCard
import io.github.cloudmail.ui.component.CloudChip
import io.github.cloudmail.ui.component.CloudSectionTitle
import io.github.cloudmail.ui.component.CloudSettingsRow
import io.github.cloudmail.ui.component.CloudTextField
import io.github.cloudmail.ui.component.CloudTopAppBar
import io.github.cloudmail.ui.component.CloudTopBarIconButton
import io.github.cloudmail.ui.component.LocalRootBottomBarPadding
import io.github.cloudmail.ui.component.imageVector
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Blocklist
import top.yukonga.miuix.kmp.icon.symbol.Clear
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.HtmlViewer
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Theme
import top.yukonga.miuix.kmp.icon.symbol.Tune
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

private val REFRESH_OPTIONS = listOf(
    10 to "10 秒",
    30 to "30 秒",
    60 to "60 秒",
    120 to "2 分钟",
    300 to "5 分钟",
    0 to "关闭",
)

@Composable
fun SettingsPage(
    controller: CloudMailController,
    onWorkerConnected: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()

    var editingProfile by remember { mutableStateOf<WorkerProfile?>(null) }
    var isNewProfile by remember { mutableStateOf(false) }
    var testingProfileId by remember { mutableStateOf<String?>(null) }
    var showSpamManager by remember { mutableStateOf(false) }
    var showClearCacheConfirm by remember { mutableStateOf(false) }

    BarBlurHost {
        Scaffold(
            topBar = {
                CloudTopAppBar(
                    title = "设置",
                    subtitle = "Worker 节点与 Miuix 外观",
                    scrollBehavior = scrollBehavior,
                    actions = {
                        CloudTopBarIconButton(
                            onClick = {
                                isNewProfile = true
                                editingProfile = WorkerProfile(
                                    id = "",
                                    name = "账号 ${controller.workerProfiles.size + 1}",
                                    workerUrl = "",
                                    adminPassword = "",
                                )
                            },
                        ) {
                            Icon(MiuixIcons.Symbol.Add.imageVector, contentDescription = "添加 Worker")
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
                        bottom = 28.dp + LocalRootBottomBarPadding.current,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        CloudSectionTitle("Workers 节点配置")
                        if (controller.workerProfiles.isEmpty()) {
                            CloudCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = "添加你的第一个 Worker",
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = "支持多 Cloudflare 账号与多 Worker 节点，创建邮箱时按域名自动路由。",
                                        fontSize = 13.sp,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                    TextButton(
                                        text = "添加 Worker 节点",
                                        colors = ButtonDefaults.textButtonColorsPrimary(),
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = {
                                            isNewProfile = true
                                            editingProfile = WorkerProfile(
                                                id = "",
                                                name = "主节点",
                                                workerUrl = "",
                                                adminPassword = "",
                                            )
                                        },
                                    )
                                }
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                controller.workerProfiles.forEach { profile ->
                                    val isActive = profile.id == controller.activeProfile?.id
                                    val isTesting = testingProfileId == profile.id
                                    val statusColor = when (profile.status) {
                                        WorkerStatus.Connected -> Color(0xFF2DC653)
                                        WorkerStatus.Error -> MiuixTheme.colorScheme.error
                                        WorkerStatus.Unchecked -> MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    }
                                    val statusLabel = when (profile.status) {
                                        WorkerStatus.Connected -> "已连接"
                                        WorkerStatus.Error -> "连接失败"
                                        WorkerStatus.Unchecked -> "未检测"
                                    }
                                    CloudCard(
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = {
                                            isNewProfile = false
                                            editingProfile = profile
                                        },
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = profile.name,
                                                        fontSize = 16.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Text(
                                                        text = profile.workerUrl,
                                                        fontSize = 12.sp,
                                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                                Text(
                                                    text = (if (isActive) "当前 · " else "") + statusLabel,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = statusColor,
                                                )
                                            }
                                            if (profile.domains.isNotEmpty()) {
                                                Text(
                                                    text = "域名：${profile.domains.joinToString(", ")}",
                                                    fontSize = 12.sp,
                                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            if (!profile.errorMessage.isNullOrBlank()) {
                                                Text(
                                                    text = profile.errorMessage,
                                                    fontSize = 12.sp,
                                                    color = MiuixTheme.colorScheme.error,
                                                    maxLines = 2,
                                                )
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                if (!isActive) {
                                                    CloudChip(
                                                        label = "设为当前",
                                                        selected = false,
                                                        onClick = {
                                                            controller.switchActiveWorker(profile.id)
                                                            scope.launch {
                                                                controller.refreshOverview()
                                                                controller.loadInboxMails()
                                                            }
                                                        },
                                                    )
                                                }
                                                CloudChip(
                                                    label = if (isTesting) "检测中..." else "测试 / 刷新域名",
                                                    selected = true,
                                                    onClick = {
                                                        if (isTesting) return@CloudChip
                                                        testingProfileId = profile.id
                                                        scope.launch {
                                                            controller.testAndSaveWorkerProfile(profile)
                                                                .onSuccess {
                                                                    controller.showToast("连接成功，检测到 ${it.domains.size} 个域名")
                                                                }
                                                                .onFailure {
                                                                    controller.showToast("连接失败：${it.message}")
                                                                }
                                                            testingProfileId = null
                                                        }
                                                    },
                                                )
                                                CloudChip(
                                                    label = "编辑",
                                                    selected = false,
                                                    onClick = {
                                                        isNewProfile = false
                                                        editingProfile = profile
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        CloudSectionTitle("同步与阅读")
                        CloudCard(modifier = Modifier.fillMaxWidth()) {
                            val refreshIdx = REFRESH_OPTIONS.indexOfFirst { it.first == controller.refreshIntervalSec }
                                .coerceAtLeast(1)
                            OverlayDropdownPreference(
                                title = "自动刷新间隔",
                                summary = "收件箱自动轮询新邮件的频率",
                                items = REFRESH_OPTIONS.map { it.second },
                                selectedIndex = refreshIdx,
                                renderInRootScaffold = false,
                                startAction = {
                                    Icon(
                                        MiuixIcons.Symbol.Refresh.imageVector,
                                        contentDescription = null,
                                        modifier = Modifier.padding(end = 14.dp).size(22.dp),
                                        tint = MiuixTheme.colorScheme.onBackground,
                                    )
                                },
                                onSelectedIndexChange = { idx ->
                                    controller.updateRefreshInterval(REFRESH_OPTIONS[idx].first)
                                },
                            )
                            SwitchPreference(
                                title = "HTML 邮件深色自适应",
                                summary = "深色主题下自动优化浅底黑字 HTML 邮件的可读性",
                                checked = controller.htmlDarkAdapt,
                                startAction = {
                                    Icon(
                                        MiuixIcons.Symbol.HtmlViewer.imageVector,
                                        contentDescription = null,
                                        modifier = Modifier.padding(end = 14.dp).size(22.dp),
                                        tint = MiuixTheme.colorScheme.onBackground,
                                    )
                                },
                                onCheckedChange = { controller.updateHtmlDarkAdapt(it) },
                            )
                            CloudSettingsRow(
                                title = "拒收发件人列表",
                                summary = "当前已拒收 ${controller.blockedSenders.size} 个发件人",
                                icon = MiuixIcons.Symbol.Blocklist.imageVector,
                                onClick = { showSpamManager = true },
                            )
                            val cacheBytes = controller.cacheSizeBytes
                            val cacheText = when {
                                cacheBytes >= 1024 * 1024 -> String.format("%.2f MB", cacheBytes / (1024f * 1024f))
                                cacheBytes >= 1024 -> String.format("%.1f KB", cacheBytes / 1024f)
                                else -> "$cacheBytes B"
                            }
                            CloudSettingsRow(
                                title = "清除本地缓存",
                                summary = "当前缓存占用 $cacheText（仅清除本地缓存，不影响服务端邮件与配置）",
                                icon = MiuixIcons.Symbol.Clear.imageVector,
                                onClick = {
                                    controller.refreshCacheSize()
                                    showClearCacheConfirm = true
                                },
                            )
                        }
                    }

                    item {
                        CloudSectionTitle("外观与 HyperOS 风格")
                        CloudCard(modifier = Modifier.fillMaxWidth()) {
                            OverlayDropdownPreference(
                                title = "主题模式",
                                summary = "支持浅色、深色、OLED 纯黑与跟随系统",
                                items = ThemeMode.entries.map { it.label },
                                selectedIndex = ThemeMode.entries.indexOf(controller.themeMode),
                                startAction = {
                                    Icon(
                                        MiuixIcons.Symbol.Theme.imageVector,
                                        contentDescription = null,
                                        modifier = Modifier.padding(end = 14.dp).size(22.dp),
                                        tint = MiuixTheme.colorScheme.onBackground,
                                    )
                                },
                                onSelectedIndexChange = { idx ->
                                    controller.updateThemeMode(ThemeMode.entries[idx])
                                },
                            )
                            SwitchPreference(
                                title = "Monet 动态取色",
                                summary = "跟随系统壁纸主题色（OLED 黑模式下仍保持纯黑底色）",
                                checked = controller.monetEnabled,
                                startAction = {
                                    Icon(
                                        MiuixIcons.Symbol.Tune.imageVector,
                                        contentDescription = null,
                                        modifier = Modifier.padding(end = 14.dp).size(22.dp),
                                        tint = MiuixTheme.colorScheme.onBackground,
                                    )
                                },
                                onCheckedChange = { controller.updateMonetEnabled(it) },
                            )
                            OverlayDropdownPreference(
                                title = "底部导航栏样式",
                                summary = "参考 HyperIsland 的 Miuix 底栏样式",
                                items = NavBarStyle.entries.map { it.label },
                                selectedIndex = NavBarStyle.entries.indexOf(controller.navBarStyle),
                                onSelectedIndexChange = { idx ->
                                    controller.updateNavBarStyle(NavBarStyle.entries[idx])
                                },
                            )
                        }
                    }

                    item {
                        CloudSectionTitle("关于")
                        CloudCard(modifier = Modifier.fillMaxWidth()) {
                            CloudSettingsRow(
                                title = "CloudMail (Miuix 原生重构版)",
                                summary = "版本 ${BuildConfig.VERSION_NAME} · 适配 dreamhunter2333/cloudflare_temp_email",
                                icon = MiuixIcons.Symbol.Info.imageVector,
                                showArrow = false,
                                onClick = null,
                            )
                        }
                    }
                }
            }
        }
    }

    // Worker Editor Dialog
    val draftTarget = editingProfile
    WorkerEditDialog(
        profile = draftTarget,
        isNew = isNewProfile,
        canDelete = !isNewProfile && controller.workerProfiles.size > 1,
        onDismiss = { editingProfile = null },
        onDelete = { id ->
            controller.deleteWorkerProfile(id)
            editingProfile = null
        },
        onSaveAndTest = { updated ->
            scope.launch {
                val res = controller.testAndSaveWorkerProfile(updated, makeActive = isNewProfile || controller.workerProfiles.isEmpty())
                res.onSuccess { saved ->
                    controller.showToast("已连接「${saved.name}」（${saved.domains.size} 个域名）")
                    editingProfile = null
                    onWorkerConnected()
                }.onFailure { err ->
                    // Still allow saving locally if user only wants to fix later? Show clear error
                    controller.showToast("连接校验失败：${err.message}")
                }
            }
        },
        onSaveOnly = { updated ->
            controller.upsertWorkerProfile(updated, makeActive = isNewProfile || controller.workerProfiles.isEmpty())
            controller.showToast("配置已保存")
            editingProfile = null
        },
    )

    // Clear Cache Confirmation Dialog
    OverlayDialog(
        show = showClearCacheConfirm,
        title = "清除本地缓存",
        summary = "将清除已缓存的邮件、地址与统计数据，下次进入页面时重新从服务器同步（不会删除 Worker 配置、分组或拒收规则）。",
        onDismissRequest = { showClearCacheConfirm = false },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TextButton(
                text = "取消",
                onClick = { showClearCacheConfirm = false },
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = "清除",
                colors = ButtonDefaults.textButtonColorsPrimary(),
                modifier = Modifier.weight(1f),
                onClick = {
                    showClearCacheConfirm = false
                    controller.clearLocalCache()
                },
            )
        }
    }

    // Blocked Senders Sheet
    OverlayBottomSheet(
        show = showSpamManager,
        title = "已拒收的发件人",
        onDismissRequest = { showSpamManager = false },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (controller.blockedSenders.isEmpty()) {
                Text(
                    text = "当前没有拒收任何发件人。长按收件邮件可快速拒收。",
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            } else {
                CloudCard(modifier = Modifier.fillMaxWidth()) {
                    controller.blockedSenders.sorted().forEach { sender ->
                        CloudSettingsRow(
                            title = sender,
                            summary = "点击取消拒收",
                            showArrow = false,
                            endContent = {
                                Icon(
                                    imageVector = MiuixIcons.Symbol.Delete.imageVector,
                                    contentDescription = "取消拒收",
                                    modifier = Modifier.size(18.dp),
                                    tint = MiuixTheme.colorScheme.error,
                                )
                            },
                            onClick = { controller.unblockSender(sender) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkerEditDialog(
    profile: WorkerProfile?,
    isNew: Boolean,
    canDelete: Boolean,
    onDismiss: () -> Unit,
    onDelete: (String) -> Unit,
    onSaveAndTest: (WorkerProfile) -> Unit,
    onSaveOnly: (WorkerProfile) -> Unit,
) {
    var name by remember(profile) { mutableStateOf(profile?.name.orEmpty()) }
    var workerUrl by remember(profile) { mutableStateOf(profile?.workerUrl.orEmpty()) }
    var adminPassword by remember(profile) { mutableStateOf(profile?.adminPassword.orEmpty()) }
    var frontendUrl by remember(profile) { mutableStateOf(profile?.frontendUrl.orEmpty()) }
    var sitePassword by remember(profile) { mutableStateOf(profile?.sitePassword.orEmpty()) }
    var busy by remember(profile) { mutableStateOf(false) }

    OverlayDialog(
        show = profile != null,
        title = if (isNew) "添加 Worker 节点" else "编辑 Worker 节点",
        onDismissRequest = { if (!busy) onDismiss() },
    ) {
        if (profile != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CloudTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = "节点名称（如 主邮箱）",
                )
                CloudTextField(
                    value = workerUrl,
                    onValueChange = { workerUrl = it },
                    label = "Worker 地址（https://...）",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                CloudTextField(
                    value = adminPassword,
                    onValueChange = { adminPassword = it },
                    label = "管理员密码（必填）",
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                CloudTextField(
                    value = frontendUrl,
                    onValueChange = { frontendUrl = it },
                    label = "前端地址（可选，用于生成一键登录链接）",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                CloudTextField(
                    value = sitePassword,
                    onValueChange = { sitePassword = it },
                    label = "站点访问密码（可选）",
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )

                val built = profile.copy(
                    name = name,
                    workerUrl = workerUrl,
                    adminPassword = adminPassword,
                    frontendUrl = frontendUrl,
                    sitePassword = sitePassword,
                )

                TextButton(
                    text = if (busy) "正在校验连接..." else "校验连接并保存",
                    enabled = !busy && workerUrl.isNotBlank() && adminPassword.isNotBlank(),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        busy = true
                        onSaveAndTest(built)
                        busy = false
                    },
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        text = "取消",
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = "仅保存",
                        enabled = workerUrl.isNotBlank() && adminPassword.isNotBlank(),
                        onClick = { onSaveOnly(built) },
                        modifier = Modifier.weight(1f),
                    )
                }

                if (canDelete) {
                    TextButton(
                        text = "删除此节点",
                        onClick = { onDelete(profile.id) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
