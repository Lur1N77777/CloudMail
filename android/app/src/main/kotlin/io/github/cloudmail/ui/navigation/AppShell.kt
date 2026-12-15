package io.github.cloudmail.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.cloudmail.R
import io.github.cloudmail.data.AdminAddress
import io.github.cloudmail.data.CloudMailController
import io.github.cloudmail.data.ComposeDraft
import io.github.cloudmail.data.NavBarStyle
import io.github.cloudmail.data.ParsedMail
import io.github.cloudmail.mail.MailParser
import io.github.cloudmail.mail.TimeUtils
import io.github.cloudmail.ui.component.BarBackdropContent
import io.github.cloudmail.ui.component.BarBlurHost
import io.github.cloudmail.ui.component.LocalBarBackdrop
import io.github.cloudmail.ui.component.LocalRootBottomBarPadding
import io.github.cloudmail.ui.component.imageVector
import io.github.cloudmail.ui.page.AddressDetailPage
import io.github.cloudmail.ui.page.AddressesPage
import io.github.cloudmail.ui.page.ComposePage
import io.github.cloudmail.ui.page.MailDetailPage
import io.github.cloudmail.ui.page.MailsPage
import io.github.cloudmail.ui.page.OverviewPage
import io.github.cloudmail.ui.page.SettingsPage
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarItem
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ContactsBook
import top.yukonga.miuix.kmp.icon.symbol.Email
import top.yukonga.miuix.kmp.icon.symbol.HomeScreen
import top.yukonga.miuix.kmp.icon.symbol.NewMessage
import top.yukonga.miuix.kmp.icon.symbol.Settings

private enum class RootTab(@StringRes val labelRes: Int, val icon: ImageVector) {
    Overview(R.string.nav_overview, MiuixIcons.Symbol.HomeScreen.imageVector),
    Mails(R.string.nav_mails, MiuixIcons.Symbol.Email.imageVector),
    Addresses(R.string.nav_addresses, MiuixIcons.Symbol.ContactsBook.imageVector),
    Compose(R.string.nav_compose, MiuixIcons.Symbol.NewMessage.imageVector),
    Settings(R.string.nav_settings, MiuixIcons.Symbol.Settings.imageVector),
}

@Composable
fun CloudMailAppShell(controller: CloudMailController) {
    val destinations = RootTab.entries
    val initialTab = if (controller.isConfigured) RootTab.Mails else RootTab.Settings
    val pagerState = rememberPagerState(
        initialPage = destinations.indexOf(initialTab),
        pageCount = { destinations.size },
    )
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val density = LocalDensity.current
    var bottomBarHeightPx by remember { mutableIntStateOf(0) }

    // Detail navigation stack (AddressDetail -> MailDetail)
    var openedAddress by remember { mutableStateOf<AdminAddress?>(null) }
    var openedMail by remember { mutableStateOf<ParsedMail?>(null) }
    var renderedAddress by remember { mutableStateOf<AdminAddress?>(null) }
    var renderedMail by remember { mutableStateOf<ParsedMail?>(null) }
    var composeDraft by remember { mutableStateOf(ComposeDraft()) }

    fun openComposeWithDraft(builder: (Int) -> ComposeDraft) {
        val nextKey = composeDraft.requestKey + 1
        composeDraft = builder(nextKey)
        openedMail = null
        openedAddress = null
        val idx = destinations.indexOf(RootTab.Compose)
        if (idx in destinations.indices) {
            scope.launch { pagerState.animateScrollToPage(idx) }
        }
    }

    fun replyToMail(mail: ParsedMail) {
        val replyToAddr = mail.from?.address?.trim().orEmpty()
        val replyToName = mail.from?.name?.trim().orEmpty()
        val replyFrom = mail.ownerAddress?.trim().orEmpty()
        val rawSubj = mail.subject.trim()
        val replySubject = when {
            rawSubj.startsWith("Re:", ignoreCase = true) || rawSubj.startsWith("回复:") || rawSubj.startsWith("回复：") -> rawSubj
            else -> "Re: $rawSubj"
        }
        val origFrom = MailParser.formatMailboxDisplay(mail.from).ifBlank { replyToAddr }
        val origTime = TimeUtils.formatShanghaiFull(mail.date.ifBlank { mail.createdAt })
        val origExcerpt = MailParser.getMailBodyText(mail).take(400)
        val quoted = buildString {
            append("\n\n-------- 原始邮件 --------\n")
            if (origFrom.isNotBlank()) append("发件人：$origFrom\n")
            if (origTime.isNotBlank()) append("时间：$origTime\n")
            append("主题：$rawSubj\n\n")
            append(origExcerpt)
        }
        val origMsgId = mail.messageId?.trim()?.takeIf { it.isNotEmpty() }
        val origRefs = mail.references?.trim()?.takeIf { it.isNotEmpty() }
        val replyRefs = listOfNotNull(origRefs, origMsgId).joinToString(" ").ifBlank { null }
        openComposeWithDraft { key ->
            ComposeDraft(
                fromMail = replyFrom,
                toMail = replyToAddr,
                toName = replyToName,
                subject = replySubject,
                content = quoted,
                inReplyTo = origMsgId,
                references = replyRefs,
                requestKey = key,
            )
        }
    }

    val showAddressDetail = openedAddress != null
    val showMailDetail = openedMail != null
    val hideBottomBar = showAddressDetail || showMailDetail

    // Observe transient toast messages and display via Miuix SnackbarHost
    LaunchedEffect(controller.toastMessage) {
        val msg = controller.toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        controller.clearToast()
    }

    BackHandler(enabled = showMailDetail) {
        openedMail = null
    }
    BackHandler(enabled = showAddressDetail && !showMailDetail) {
        openedAddress = null
    }

    fun jumpTo(tab: RootTab) {
        val idx = destinations.indexOf(tab)
        if (idx in destinations.indices) {
            scope.launch { pagerState.animateScrollToPage(idx) }
        }
    }

    BarBlurHost {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(with(density) { bottomBarHeightPx.toDp() }),
                )
            },
        ) { padding ->
            Box(modifier = Modifier.fillMaxSize()) {
                BarBackdropContent(modifier = Modifier.fillMaxSize()) {
                    CompositionLocalProvider(
                        LocalRootBottomBarPadding provides padding.calculateBottomPadding(),
                    ) {
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxSize(),
                            beyondViewportPageCount = 1,
                        ) { page ->
                            when (destinations[page]) {
                                RootTab.Overview -> OverviewPage(
                                    controller = controller,
                                    isActive = pagerState.settledPage == page,
                                    onJumpToMails = { jumpTo(RootTab.Mails) },
                                    onJumpToAddresses = { jumpTo(RootTab.Addresses) },
                                    onJumpToCompose = { jumpTo(RootTab.Compose) },
                                    onJumpToSettings = { jumpTo(RootTab.Settings) },
                                )
                                RootTab.Mails -> MailsPage(
                                    controller = controller,
                                    isActive = pagerState.settledPage == page,
                                    onOpenMail = { mail ->
                                        renderedMail = mail
                                        openedMail = mail
                                    },
                                    onReplyMail = ::replyToMail,
                                    onJumpToSettings = { jumpTo(RootTab.Settings) },
                                )
                                RootTab.Addresses -> AddressesPage(
                                    controller = controller,
                                    isActive = pagerState.settledPage == page,
                                    onOpenAddressDetail = { addr ->
                                        renderedAddress = addr
                                        openedAddress = addr
                                    },
                                    onComposeFromAddress = { fromEmail ->
                                        openComposeWithDraft { key ->
                                            ComposeDraft(fromMail = fromEmail, requestKey = key)
                                        }
                                    },
                                )
                                RootTab.Compose -> ComposePage(
                                    controller = controller,
                                    draft = composeDraft,
                                )
                                RootTab.Settings -> SettingsPage(
                                    controller = controller,
                                    onWorkerConnected = {
                                        scope.launch {
                                            controller.refreshOverview()
                                            controller.loadInboxMails()
                                        }
                                        jumpTo(RootTab.Mails)
                                    },
                                )
                            }
                        }
                    }
                }

                // Bottom Navigation Bar overlay (supports Glass / Floating / Default like HyperIsland)
                if (!hideBottomBar) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .onSizeChanged { bottomBarHeightPx = it.height },
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        val backdrop = LocalBarBackdrop.current
                        val onSelect: (Int) -> Unit = { idx ->
                            if (idx in destinations.indices && pagerState.targetPage != idx) {
                                scope.launch { pagerState.animateScrollToPage(idx) }
                            }
                        }
                        when (controller.navBarStyle) {
                            NavBarStyle.Glass -> GlassNavigationBar(
                                selectedIndex = pagerState.currentPage.coerceIn(destinations.indices),
                                onSelect = onSelect,
                                items = destinations.map { dest ->
                                    GlassNavigationItem(
                                        icon = dest.icon,
                                        label = stringResource(dest.labelRes),
                                    )
                                },
                                backdrop = backdrop,
                                modifier = Modifier
                                    .padding(horizontal = 10.dp)
                                    .widthIn(
                                        max = 76.dp * destinations.size +
                                            GlassNavigationBarDefaults.ContentPaddingHorizontal * 2
                                    ),
                            )
                            NavBarStyle.Floating -> FloatingNavigationBar {
                                destinations.forEachIndexed { idx, dest ->
                                    FloatingNavigationBarItem(
                                        selected = pagerState.currentPage == idx,
                                        onClick = { onSelect(idx) },
                                        icon = dest.icon,
                                        label = stringResource(dest.labelRes),
                                    )
                                }
                            }
                            NavBarStyle.Default -> NavigationBar {
                                destinations.forEachIndexed { idx, dest ->
                                    NavigationBarItem(
                                        selected = pagerState.currentPage == idx,
                                        onClick = { onSelect(idx) },
                                        icon = dest.icon,
                                        label = stringResource(dest.labelRes),
                                    )
                                }
                            }
                        }
                    }
                }

                // Layer 1: Single Address Detail Page
                AnimatedVisibility(
                    visible = showAddressDetail,
                    modifier = Modifier.fillMaxSize(),
                    enter = slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { it },
                    exit = slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { it },
                ) {
                    val addr = renderedAddress
                    if (addr != null) {
                        AddressDetailPage(
                            address = addr,
                            controller = controller,
                            onOpenMail = { mail ->
                                renderedMail = mail
                                openedMail = mail
                            },
                            onReplyMail = ::replyToMail,
                            onBack = { openedAddress = null },
                        )
                    }
                }

                // Layer 2: Mail Detail Page (can be pushed from MailsPage or AddressDetailPage)
                AnimatedVisibility(
                    visible = showMailDetail,
                    modifier = Modifier.fillMaxSize(),
                    enter = slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { it },
                    exit = slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { it },
                ) {
                    val mail = renderedMail
                    if (mail != null) {
                        MailDetailPage(
                            mail = mail,
                            controller = controller,
                            onReply = { replyToMail(mail) },
                            onBack = { openedMail = null },
                        )
                    }
                }
            }
        }
    }
}
