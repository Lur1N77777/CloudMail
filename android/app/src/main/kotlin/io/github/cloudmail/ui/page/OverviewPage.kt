package io.github.cloudmail.ui.page

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.cloudmail.BuildConfig
import io.github.cloudmail.data.CloudMailController
import io.github.cloudmail.data.WorkerStatus
import io.github.cloudmail.ui.component.BarBackdropContent
import io.github.cloudmail.ui.component.BarBlurHost
import io.github.cloudmail.ui.component.CloudCard
import io.github.cloudmail.ui.component.CloudSectionTitle
import io.github.cloudmail.ui.component.CloudSettingsRow
import io.github.cloudmail.ui.component.CloudTopAppBar
import io.github.cloudmail.ui.component.CloudTopBarIconButton
import io.github.cloudmail.ui.component.LocalRootBottomBarPadding
import io.github.cloudmail.ui.component.imageVector
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.CloudFill
import top.yukonga.miuix.kmp.icon.symbol.ContactsBook
import top.yukonga.miuix.kmp.icon.symbol.Email
import top.yukonga.miuix.kmp.icon.symbol.NewMessage
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical

private val ConnectedAccent = Color(0xFF2DC653)
private val ConnectedBgLight = Color(0xFFDFFAE4)
private val ConnectedBgDark = Color(0xFF142E1D)
private val DisconnectedAccent = Color(0xFFFF5A52)
private val DisconnectedBgLight = Color(0xFFFFE5E3)
private val DisconnectedBgDark = Color(0xFF331817)

@Composable
fun OverviewPage(
    controller: CloudMailController,
    isActive: Boolean,
    onJumpToMails: () -> Unit,
    onJumpToAddresses: () -> Unit,
    onJumpToCompose: () -> Unit,
    onJumpToSettings: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()
    val profile = controller.activeProfile
    val stats = controller.statistics
    val settings = controller.siteSettings

    LaunchedEffect(isActive, profile?.id) {
        if (isActive && controller.isConfigured) {
            controller.refreshOverview(userInitiated = false)
        }
    }

    BarBlurHost {
        Scaffold(
            topBar = {
                CloudTopAppBar(
                    title = "CloudMail",
                    subtitle = profile?.name ?: "未配置 Worker",
                    scrollBehavior = scrollBehavior,
                    actions = {
                        CloudTopBarIconButton(
                            onClick = { scope.launch { controller.refreshOverview(userInitiated = true) } },
                            enabled = controller.isConfigured && !controller.isSyncingStats,
                        ) {
                            Icon(MiuixIcons.Symbol.Refresh.imageVector, contentDescription = "刷新")
                        }
                    },
                )
            },
        ) { padding ->
            BarBackdropContent(modifier = Modifier.fillMaxSize()) {
                PullToRefresh(
                    isRefreshing = controller.isRefreshingStats,
                    onRefresh = { scope.launch { controller.refreshOverview(userInitiated = true) } },
                    modifier = Modifier.fillMaxSize(),
                    topAppBarScrollBehavior = scrollBehavior,
                    contentPadding = PaddingValues(top = padding.calculateTopPadding()),
                    refreshTexts = listOf("下拉刷新", "松开刷新", "正在同步...", "已更新"),
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .overScrollVertical()
                            .nestedScroll(scrollBehavior.nestedScrollConnection),
                        contentPadding = PaddingValues(
                            start = 12.dp,
                            end = 12.dp,
                            top = padding.calculateTopPadding() + 8.dp,
                            bottom = 24.dp + LocalRootBottomBarPadding.current,
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item {
                            OverviewStatusGrid(
                                connected = profile?.status == WorkerStatus.Connected && controller.statsError == null,
                                configured = controller.isConfigured,
                                workerName = profile?.name ?: "尚未配置",
                                versionLabel = settings?.version?.ifBlank { null } ?: "v${BuildConfig.VERSION_NAME}",
                                mailCount = stats?.mailCount ?: controller.inboxCount,
                                addressCount = stats?.addressCount ?: controller.addressCount,
                                onHeroClick = {
                                    if (controller.isConfigured) {
                                        scope.launch { controller.refreshOverview() }
                                    } else {
                                        onJumpToSettings()
                                    }
                                },
                                onOpenMails = onJumpToMails,
                                onOpenAddresses = onJumpToAddresses,
                            )
                        }

                        if (!controller.statsError.isNullOrBlank()) {
                            item {
                                CloudCard(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.defaultColors(
                                        color = MiuixTheme.colorScheme.errorContainer,
                                        contentColor = MiuixTheme.colorScheme.onErrorContainer,
                                    ),
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = "同步失败",
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 16.sp,
                                            color = MiuixTheme.colorScheme.onErrorContainer,
                                        )
                                        Text(
                                            text = controller.statsError.orEmpty(),
                                            fontSize = 13.sp,
                                            color = MiuixTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f),
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                MiniStatCard(
                                    title = "发件总数",
                                    value = (stats?.sendCount ?: controller.sendboxCount).toString(),
                                    modifier = Modifier.weight(1f),
                                    onClick = onJumpToMails,
                                )
                                MiniStatCard(
                                    title = "活跃地址 (7日)",
                                    value = (stats?.activeAddressCount7Days ?: 0).toString(),
                                    modifier = Modifier.weight(1f),
                                    onClick = onJumpToAddresses,
                                )
                                MiniStatCard(
                                    title = "用户数",
                                    value = (stats?.userCount ?: controller.adminUsers.size).toString(),
                                    modifier = Modifier.weight(1f),
                                    onClick = onJumpToAddresses,
                                )
                            }
                        }

                        item {
                            CloudSectionTitle("快捷操作")
                            CloudCard(modifier = Modifier.fillMaxWidth()) {
                                CloudSettingsRow(
                                    title = "收件与验证码",
                                    summary = "查看全部收件、垃圾信箱、发件与未知地址",
                                    icon = MiuixIcons.Symbol.Email.imageVector,
                                    onClick = onJumpToMails,
                                )
                                CloudSettingsRow(
                                    title = "管理邮箱地址",
                                    summary = "创建自定义/子域名邮箱、分组与批量管理",
                                    icon = MiuixIcons.Symbol.ContactsBook.imageVector,
                                    onClick = onJumpToAddresses,
                                )
                                CloudSettingsRow(
                                    title = "管理员发信",
                                    summary = "使用任意托管地址发送纯文本或 HTML 邮件",
                                    icon = MiuixIcons.Symbol.NewMessage.imageVector,
                                    onClick = onJumpToCompose,
                                )
                                CloudSettingsRow(
                                    title = "Worker 与外观设置",
                                    summary = "管理多 Worker 账号、自动刷新与 OLED 主题",
                                    icon = MiuixIcons.Symbol.Settings.imageVector,
                                    onClick = onJumpToSettings,
                                )
                            }
                        }

                        item {
                            CloudSectionTitle("当前节点信息")
                            CloudCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    InfoLine("Worker 节点", profile?.workerUrl?.ifBlank { "未配置" } ?: "未配置")
                                    InfoLine(
                                        "可用域名 (${profile?.domains?.size ?: 0})",
                                        profile?.domains?.takeIf { it.isNotEmpty() }?.joinToString(" · ")
                                            ?: "尚未获取域名",
                                    )
                                    InfoLine(
                                        "后端版本",
                                        settings?.version?.ifBlank { null } ?: "未知",
                                    )
                                    InfoLine(
                                        "客户端版本",
                                        "CloudMail Miuix ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OverviewStatusGrid(
    connected: Boolean,
    configured: Boolean,
    workerName: String,
    versionLabel: String,
    mailCount: Int,
    addressCount: Int,
    onHeroClick: () -> Unit,
    onOpenMails: () -> Unit,
    onOpenAddresses: () -> Unit,
) {
    val isDark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val heroBg = when {
        connected -> if (isDark) ConnectedBgDark else ConnectedBgLight
        else -> if (isDark) DisconnectedBgDark else DisconnectedBgLight
    }
    val heroAccent = if (connected) ConnectedAccent else DisconnectedAccent
    val heroTitleColor = if (isDark) Color.White else Color(0xFF101010)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CloudCard(
            modifier = Modifier.weight(1f).aspectRatio(1f),
            colors = CardDefaults.defaultColors(color = heroBg),
            pressFeedbackType = PressFeedbackType.Tilt,
            showIndication = true,
            onClick = onHeroClick,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier.fillMaxSize().offset(22.dp, 26.dp),
                    contentAlignment = Alignment.BottomEnd,
                ) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.CloudFill.imageVector,
                        contentDescription = null,
                        modifier = Modifier.size(104.dp),
                        tint = heroAccent.copy(alpha = 0.65f),
                    )
                }
                Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                    Text(
                        text = when {
                            connected -> "已连接"
                            configured -> "待验证"
                            else -> "未配置"
                        },
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = heroTitleColor,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = workerName,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = heroTitleColor.copy(alpha = 0.82f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = versionLabel,
                        fontSize = 12.sp,
                        color = heroAccent,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f).aspectRatio(1f),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MiniStatCard(
                title = "系统收件",
                value = mailCount.toString(),
                modifier = Modifier.weight(1f),
                onClick = onOpenMails,
            )
            MiniStatCard(
                title = "托管地址",
                value = addressCount.toString(),
                modifier = Modifier.weight(1f),
                onClick = onOpenAddresses,
            )
        }
    }
}

@Composable
private fun MiniStatCard(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    CloudCard(
        modifier = modifier.fillMaxWidth(),
        pressFeedbackType = PressFeedbackType.Tilt,
        showIndication = true,
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = title,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun InfoLine(title: String, content: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Text(
            text = content,
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}
