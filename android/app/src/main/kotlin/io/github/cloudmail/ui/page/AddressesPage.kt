package io.github.cloudmail.ui.page

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.cloudmail.data.AddressCredential
import io.github.cloudmail.data.AddressGroupColor
import io.github.cloudmail.data.AdminAddress
import io.github.cloudmail.data.CloudMailController
import io.github.cloudmail.data.CreatedAddress
import io.github.cloudmail.ui.component.BarBackdropContent
import io.github.cloudmail.ui.component.BarBlurHost
import io.github.cloudmail.ui.component.CloudCard
import io.github.cloudmail.ui.component.CloudChip
import io.github.cloudmail.ui.component.CloudSearchField
import io.github.cloudmail.ui.component.CloudSettingsRow
import io.github.cloudmail.ui.component.CloudTextField
import io.github.cloudmail.ui.component.CloudTopAppBar
import io.github.cloudmail.ui.component.CloudTopBarIconButton
import io.github.cloudmail.ui.component.LocalRootBottomBarPadding
import io.github.cloudmail.ui.component.PlatformActions
import io.github.cloudmail.ui.component.imageVector
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Clear
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Key
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.icon.symbol.MultiSelect
import top.yukonga.miuix.kmp.icon.symbol.NewMessage
import top.yukonga.miuix.kmp.icon.symbol.Tags
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical

@Composable
fun AddressesPage(
    controller: CloudMailController,
    isActive: Boolean,
    onOpenAddressDetail: (AdminAddress) -> Unit,
    onComposeFromAddress: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()

    var query by remember { mutableStateOf("") }
    var selectedUserId by remember { mutableStateOf<String?>(null) }
    var selectedGroupId by remember { mutableStateOf<String?>(null) }

    var showCreateSheet by remember { mutableStateOf(false) }
    var showGroupManager by remember { mutableStateOf(false) }
    var actionTarget by remember { mutableStateOf<AdminAddress?>(null) }
    var groupAssignTarget by remember { mutableStateOf<AdminAddress?>(null) }
    var credentialResult by remember { mutableStateOf<Pair<AdminAddress, AddressCredential>?>(null) }

    var batchMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showBatchSheet by remember { mutableStateOf(false) }

    LaunchedEffect(isActive, controller.activeProfile?.id) {
        if (isActive && controller.isConfigured) {
            controller.loadAddresses(loadMore = false, userInitiated = false)
            if (controller.adminUsers.isEmpty()) controller.loadAdminUsers()
        }
    }

    val filteredAddresses = remember(
        controller.addresses,
        query,
        selectedGroupId,
        controller.groupMemberships,
    ) {
        val needle = query.trim().lowercase()
        controller.addresses.filter { item ->
            val groupOk = if (selectedGroupId == null) {
                true
            } else {
                controller.groupMemberships[item.name.trim().lowercase()]?.contains(selectedGroupId) == true
            }
            if (!groupOk) return@filter false
            if (needle.isEmpty()) return@filter true
            item.name.lowercase().contains(needle) ||
                item.id.toString().contains(needle) ||
                (item.userEmail?.lowercase()?.contains(needle) == true)
        }
    }

    BarBlurHost {
        Scaffold(
            topBar = {
                CloudTopAppBar(
                    title = if (batchMode) "已选 ${selectedIds.size} 个" else "邮箱地址",
                    subtitle = "共 ${controller.addressCount} 个托管地址",
                    scrollBehavior = scrollBehavior,
                    actions = {
                        CloudTopBarIconButton(onClick = { showGroupManager = true }) {
                            Icon(MiuixIcons.Symbol.Tags.imageVector, contentDescription = "分组")
                        }
                        CloudTopBarIconButton(
                            onClick = {
                                if (batchMode) {
                                    batchMode = false
                                    selectedIds = emptySet()
                                } else {
                                    batchMode = true
                                }
                            },
                        ) {
                            Icon(MiuixIcons.Symbol.MultiSelect.imageVector, contentDescription = "批量管理")
                        }
                        CloudTopBarIconButton(
                            onClick = { showCreateSheet = true },
                            enabled = controller.isConfigured,
                        ) {
                            Icon(MiuixIcons.Symbol.Add.imageVector, contentDescription = "创建邮箱")
                        }
                    },
                    bottomContent = {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CloudSearchField(
                                label = "搜索邮箱地址或 ID",
                                query = query,
                                onQueryChange = { query = it },
                            )
                            if (batchMode) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    CloudChip(
                                        label = if (selectedIds.size == filteredAddresses.size && filteredAddresses.isNotEmpty()) "取消全选" else "全选当前",
                                        selected = false,
                                        onClick = {
                                            selectedIds = if (selectedIds.size == filteredAddresses.size) {
                                                emptySet()
                                            } else {
                                                filteredAddresses.map { it.id }.toSet()
                                            }
                                        },
                                    )
                                    CloudChip(
                                        label = "批量操作 (${selectedIds.size})",
                                        selected = selectedIds.isNotEmpty(),
                                        onClick = {
                                            if (selectedIds.isNotEmpty()) showBatchSheet = true
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
            },
        ) { padding ->
            BarBackdropContent(modifier = Modifier.fillMaxSize()) {
                PullToRefresh(
                    isRefreshing = controller.isPullRefreshingAddresses,
                    onRefresh = {
                        scope.launch {
                            controller.loadAddresses(loadMore = false, query = query, userId = selectedUserId, userInitiated = true)
                            controller.loadAdminUsers()
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                    topAppBarScrollBehavior = scrollBehavior,
                    contentPadding = PaddingValues(top = padding.calculateTopPadding()),
                    refreshTexts = listOf("下拉刷新", "松开刷新", "加载地址中...", "已更新"),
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
                            bottom = 24.dp + LocalRootBottomBarPadding.current,
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (controller.adminUsers.isNotEmpty() || controller.addressGroups.isNotEmpty()) {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (controller.adminUsers.isNotEmpty()) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            CloudChip(
                                                label = "全部用户",
                                                selected = selectedUserId == null,
                                                onClick = {
                                                    selectedUserId = null
                                                    scope.launch { controller.loadAddresses(loadMore = false, userId = null) }
                                                },
                                            )
                                            controller.adminUsers.forEach { user ->
                                                CloudChip(
                                                    label = "${user.displayName} (${user.addressCount})",
                                                    selected = selectedUserId == user.id,
                                                    onClick = {
                                                        selectedUserId = user.id
                                                        scope.launch { controller.loadAddresses(loadMore = false, userId = user.id) }
                                                    },
                                                )
                                            }
                                        }
                                    }
                                    if (controller.addressGroups.isNotEmpty()) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            CloudChip(
                                                label = "全部分组",
                                                selected = selectedGroupId == null,
                                                onClick = { selectedGroupId = null },
                                            )
                                            controller.addressGroups.forEach { grp ->
                                                CloudChip(
                                                    label = grp.name,
                                                    selected = selectedGroupId == grp.id,
                                                    accentColor = Color(grp.color.argb),
                                                    onClick = {
                                                        selectedGroupId = if (selectedGroupId == grp.id) null else grp.id
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (!controller.addressError.isNullOrBlank()) {
                            item {
                                CloudCard(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = controller.addressError.orEmpty(),
                                        modifier = Modifier.padding(14.dp),
                                        color = MiuixTheme.colorScheme.error,
                                        fontSize = 13.sp,
                                    )
                                }
                            }
                        }

                        items(filteredAddresses, key = { it.id }) { addr ->
                            val groups = controller.groupsForAddress(addr.name)
                            val checked = addr.id in selectedIds
                            CloudCard(
                                modifier = Modifier.fillMaxWidth(),
                                pressFeedbackType = PressFeedbackType.Sink,
                                showIndication = true,
                                onClick = {
                                    if (batchMode) {
                                        selectedIds = if (checked) selectedIds - addr.id else selectedIds + addr.id
                                    } else {
                                        onOpenAddressDetail(addr)
                                    }
                                },
                                onLongPress = {
                                    if (!batchMode) actionTarget = addr
                                },
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    if (batchMode) {
                                        Checkbox(
                                            state = ToggleableState(checked),
                                            onClick = {
                                                selectedIds = if (checked) selectedIds - addr.id else selectedIds + addr.id
                                            },
                                        )
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = addr.name,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MiuixTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "ID #${addr.id}",
                                                fontSize = 12.sp,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            )
                                            Text(
                                                text = "收件 ${addr.mailCount}",
                                                fontSize = 12.sp,
                                                color = MiuixTheme.colorScheme.primary,
                                                fontWeight = FontWeight.Medium,
                                            )
                                            Text(
                                                text = "发件 ${addr.sendCount}",
                                                fontSize = 12.sp,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            )
                                        }
                                        if (groups.isNotEmpty()) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                modifier = Modifier.padding(top = 2.dp),
                                            ) {
                                                groups.forEach { g ->
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(8.dp))
                                                            .background(Color(g.color.argb).copy(alpha = 0.16f))
                                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                                    ) {
                                                        Text(
                                                            text = g.name,
                                                            fontSize = 11.sp,
                                                            color = Color(g.color.argb),
                                                            fontWeight = FontWeight.Medium,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (controller.addressHasMore && selectedUserId == null && query.isBlank()) {
                            item {
                                TextButton(
                                    text = if (controller.isLoadingAddresses) "加载中..." else "加载更多地址",
                                    enabled = !controller.isLoadingAddresses,
                                    onClick = { scope.launch { controller.loadAddresses(loadMore = true) } },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Create Address Sheet
    CreateAddressSheet(
        show = showCreateSheet,
        controller = controller,
        onDismiss = { showCreateSheet = false },
    )

    // Group Manager Sheet
    GroupManagerSheet(
        show = showGroupManager,
        controller = controller,
        onDismiss = { showGroupManager = false },
    )

    // Single Address Long-Press Action Sheet
    val currentAction = actionTarget
    OverlayBottomSheet(
        show = currentAction != null,
        title = currentAction?.name ?: "地址操作",
        onDismissRequest = { actionTarget = null },
    ) {
        if (currentAction != null) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CloudCard(modifier = Modifier.fillMaxWidth()) {
                    CloudSettingsRow(
                        title = "使用此地址发送邮件",
                        summary = "跳转到发送页并自动填入发件邮箱",
                        icon = MiuixIcons.Symbol.NewMessage.imageVector,
                        showArrow = false,
                        onClick = {
                            val from = currentAction.name
                            actionTarget = null
                            onComposeFromAddress(from)
                        },
                    )
                    CloudSettingsRow(
                        title = "复制邮箱地址",
                        icon = MiuixIcons.Symbol.Copy.imageVector,
                        showArrow = false,
                        onClick = {
                            PlatformActions.copyToClipboard(context, "邮箱地址", currentAction.name)
                            controller.showToast("已复制 ${currentAction.name}")
                            actionTarget = null
                        },
                    )
                    CloudSettingsRow(
                        title = "查看凭证 (JWT / 密码)",
                        icon = MiuixIcons.Symbol.Key.imageVector,
                        showArrow = false,
                        onClick = {
                            val target = currentAction
                            actionTarget = null
                            scope.launch {
                                controller.fetchAddressCredential(target.id)
                                    .onSuccess { credentialResult = target to it }
                                    .onFailure { controller.showToast("获取凭证失败：${it.message}") }
                            }
                        },
                    )
                    CloudSettingsRow(
                        title = "设置本地分组",
                        icon = MiuixIcons.Symbol.Tags.imageVector,
                        showArrow = false,
                        onClick = {
                            groupAssignTarget = currentAction
                            actionTarget = null
                        },
                    )
                    CloudSettingsRow(
                        title = "清空收件箱",
                        icon = MiuixIcons.Symbol.Clear.imageVector,
                        showArrow = false,
                        onClick = {
                            val target = currentAction
                            actionTarget = null
                            scope.launch {
                                controller.clearAddressInbox(target.name)
                                    .onFailure { controller.showToast("清空失败：${it.message}") }
                            }
                        },
                    )
                    CloudSettingsRow(
                        title = "删除邮箱地址",
                        summary = "永久删除此地址",
                        icon = MiuixIcons.Symbol.Delete.imageVector,
                        showArrow = false,
                        onClick = {
                            val target = currentAction
                            actionTarget = null
                            scope.launch {
                                controller.deleteAddress(target)
                                    .onFailure { controller.showToast("删除失败：${it.message}") }
                            }
                        },
                    )
                }
            }
        }
    }

    // Credential Dialog
    val credPair = credentialResult
    OverlayDialog(
        show = credPair != null,
        title = "邮箱凭证",
        summary = credPair?.first?.name,
        onDismissRequest = { credentialResult = null },
    ) {
        if (credPair != null) {
            val (_, cred) = credPair
            val loginUrl = cred.jwt?.let { controller.buildOneClickLoginUrl(it) }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!cred.jwt.isNullOrBlank()) {
                    CloudCard(modifier = Modifier.fillMaxWidth()) {
                        CloudSettingsRow(
                            title = "复制 JWT 凭证",
                            summary = cred.jwt.take(36) + "…",
                            icon = MiuixIcons.Symbol.Key.imageVector,
                            showArrow = false,
                            onClick = {
                                PlatformActions.copyToClipboard(context, "JWT", cred.jwt)
                                controller.showToast("JWT 已复制")
                            },
                        )
                        if (loginUrl != null) {
                            CloudSettingsRow(
                                title = "复制一键登录链接",
                                summary = loginUrl.take(42) + "…",
                                icon = MiuixIcons.Symbol.Link.imageVector,
                                showArrow = false,
                                onClick = {
                                    PlatformActions.copyToClipboard(context, "一键登录链接", loginUrl)
                                    controller.showToast("一键登录链接已复制")
                                },
                            )
                        }
                    }
                }
                if (!cred.password.isNullOrBlank()) {
                    CloudCard(modifier = Modifier.fillMaxWidth()) {
                        CloudSettingsRow(
                            title = "复制邮箱密码",
                            summary = cred.password,
                            icon = MiuixIcons.Symbol.Copy.imageVector,
                            showArrow = false,
                            onClick = {
                                PlatformActions.copyToClipboard(context, "邮箱密码", cred.password)
                                controller.showToast("邮箱密码已复制")
                            },
                        )
                    }
                }
                TextButton(
                    text = "关闭",
                    onClick = { credentialResult = null },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    // Assign Groups Sheet
    val assignTarget = groupAssignTarget
    OverlayBottomSheet(
        show = assignTarget != null,
        title = "分配分组",
        onDismissRequest = { groupAssignTarget = null },
    ) {
        if (assignTarget != null) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (controller.addressGroups.isEmpty()) {
                    Text(
                        "尚未创建分组，请先点击右上角标签图标创建分组。",
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                } else {
                    val assigned = controller.groupsForAddress(assignTarget.name).map { it.id }.toSet()
                    CloudCard(modifier = Modifier.fillMaxWidth()) {
                        controller.addressGroups.forEach { group ->
                            SwitchPreference(
                                title = group.name,
                                checked = group.id in assigned,
                                onCheckedChange = { checked ->
                                    controller.setAddressGroupMembership(assignTarget.name, group.id, checked)
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    // Batch Action Sheet
    OverlayBottomSheet(
        show = showBatchSheet,
        title = "批量操作 (${selectedIds.size} 个地址)",
        onDismissRequest = { showBatchSheet = false },
    ) {
        val chosen = filteredAddresses.filter { it.id in selectedIds }
        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CloudCard(modifier = Modifier.fillMaxWidth()) {
                CloudSettingsRow(
                    title = "批量清空收件箱",
                    summary = "清空所选 ${chosen.size} 个地址的收件",
                    showArrow = false,
                    onClick = {
                        showBatchSheet = false
                        scope.launch {
                            var ok = 0
                            chosen.forEach { addr ->
                                if (controller.clearAddressInbox(addr.name).isSuccess) ok++
                            }
                            batchMode = false
                            selectedIds = emptySet()
                            controller.showToast("已清空 $ok 个地址收件箱")
                        }
                    },
                )
                CloudSettingsRow(
                    title = "批量删除空邮箱",
                    summary = "仅删除收件与发件均为 0 的选中地址",
                    showArrow = false,
                    onClick = {
                        showBatchSheet = false
                        scope.launch {
                            val emptyTargets = chosen.filter { it.mailCount == 0 && it.sendCount == 0 }
                            var ok = 0
                            emptyTargets.forEach { addr ->
                                if (controller.deleteAddress(addr).isSuccess) ok++
                            }
                            batchMode = false
                            selectedIds = emptySet()
                            controller.showToast("已删除 $ok 个空邮箱")
                        }
                    },
                )
                CloudSettingsRow(
                    title = "批量删除地址",
                    summary = "永久删除所选 ${chosen.size} 个地址",
                    showArrow = false,
                    onClick = {
                        showBatchSheet = false
                        scope.launch {
                            var ok = 0
                            chosen.forEach { addr ->
                                if (controller.deleteAddress(addr).isSuccess) ok++
                            }
                            batchMode = false
                            selectedIds = emptySet()
                            controller.showToast("已删除 $ok 个地址")
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun CreateAddressSheet(
    show: Boolean,
    controller: CloudMailController,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val domainEntries = controller.allDomainEntries

    var localName by remember(show) { mutableStateOf("") }
    var subdomainPrefix by remember(show) { mutableStateOf("") }
    var selectedIdx by remember(show) { mutableStateOf(0) }
    var enablePrefix by remember(show) { mutableStateOf(true) }
    var enableRandomSub by remember(show) { mutableStateOf(false) }
    var isCreating by remember(show) { mutableStateOf(false) }
    var created by remember(show) { mutableStateOf<CreatedAddress?>(null) }

    val selectedEntry = domainEntries.getOrNull(selectedIdx) ?: domainEntries.firstOrNull()

    OverlayBottomSheet(
        show = show,
        title = "创建新邮箱",
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (created != null) {
                val item = created!!
                CloudCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("创建成功", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Text(item.address, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.primary)
                        if (!item.password.isNullOrBlank()) {
                            Text("密码：${item.password}", fontSize = 13.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                text = "复制地址",
                                onClick = {
                                    PlatformActions.copyToClipboard(context, "邮箱地址", item.address)
                                    controller.showToast("地址已复制")
                                },
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                text = "复制 JWT",
                                onClick = {
                                    PlatformActions.copyToClipboard(context, "JWT", item.jwt)
                                    controller.showToast("JWT 已复制")
                                },
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                TextButton(
                    text = "完成",
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CloudTextField(
                        value = localName,
                        onValueChange = { localName = it },
                        label = "邮箱前缀（如 alice）",
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = "随机",
                        onClick = {
                            val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
                            localName = (1..8).map { chars.random() }.joinToString("")
                        },
                    )
                }

                if (domainEntries.isNotEmpty()) {
                    Text(
                        text = "选择域名（自动路由对应 Worker）",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        domainEntries.forEachIndexed { idx, entry ->
                            val tag = if (controller.workerProfiles.size > 1) "${entry.domain} · ${entry.workerName}" else entry.label
                            CloudChip(
                                label = tag,
                                selected = idx == selectedIdx,
                                onClick = {
                                    selectedIdx = idx
                                    if (!entry.supportsRandom) enableRandomSub = false
                                },
                            )
                        }
                    }
                }

                CloudTextField(
                    value = subdomainPrefix,
                    onValueChange = { subdomainPrefix = it },
                    label = "子域名前缀（可选，如 vip）",
                )

                CloudCard(modifier = Modifier.fillMaxWidth()) {
                    SwitchPreference(
                        title = "启用站点前缀",
                        summary = "遵循后端配置的默认前缀规则",
                        checked = enablePrefix,
                        onCheckedChange = { enablePrefix = it },
                    )
                    if (selectedEntry?.supportsRandom == true) {
                        SwitchPreference(
                            title = "随机子域名",
                            summary = "由服务端自动生成随机子域名",
                            checked = enableRandomSub,
                            onCheckedChange = { enableRandomSub = it },
                        )
                    }
                }

                TextButton(
                    text = if (isCreating) "创建中..." else "创建邮箱",
                    enabled = !isCreating && localName.isNotBlank() && selectedEntry != null,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val entry = selectedEntry ?: return@TextButton
                        val finalDomain = if (!enableRandomSub && subdomainPrefix.isNotBlank()) {
                            "${subdomainPrefix.trim().trim('.')}.${entry.domain}"
                        } else {
                            entry.domain
                        }
                        isCreating = true
                        scope.launch {
                            controller.createAddress(
                                name = localName.trim(),
                                domain = finalDomain,
                                enablePrefix = enablePrefix,
                                enableRandomSubdomain = enableRandomSub,
                                targetProfileId = entry.workerProfileId,
                            ).onSuccess { created = it }
                                .onFailure { controller.showToast("创建失败：${it.message}") }
                            isCreating = false
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun GroupManagerSheet(
    show: Boolean,
    controller: CloudMailController,
    onDismiss: () -> Unit,
) {
    var groupName by remember(show) { mutableStateOf("") }
    var selectedColor by remember(show) { mutableStateOf(AddressGroupColor.Blue) }

    OverlayBottomSheet(
        show = show,
        title = "本地分组管理",
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CloudTextField(
                value = groupName,
                onValueChange = { groupName = it },
                label = "新分组名称",
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AddressGroupColor.entries.forEach { color ->
                    CloudChip(
                        label = color.label,
                        selected = selectedColor == color,
                        accentColor = Color(color.argb),
                        onClick = { selectedColor = color },
                    )
                }
            }
            TextButton(
                text = "添加分组",
                enabled = groupName.isNotBlank(),
                colors = ButtonDefaults.textButtonColorsPrimary(),
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    controller.createGroup(groupName, selectedColor)
                        .onSuccess { groupName = "" }
                        .onFailure { controller.showToast(it.message ?: "创建失败") }
                },
            )
            if (controller.addressGroups.isNotEmpty()) {
                CloudCard(modifier = Modifier.fillMaxWidth()) {
                    controller.addressGroups.forEach { group ->
                        CloudSettingsRow(
                            title = group.name,
                            summary = "点击删除此分组",
                            showArrow = false,
                            endContent = {
                                Icon(
                                    imageVector = MiuixIcons.Symbol.Delete.imageVector,
                                    contentDescription = "删除",
                                    modifier = Modifier.size(18.dp),
                                    tint = MiuixTheme.colorScheme.error,
                                )
                            },
                            onClick = { controller.deleteGroup(group.id) },
                        )
                    }
                }
            }
        }
    }
}
