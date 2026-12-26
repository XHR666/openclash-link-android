package io.github.xhr666.openclashlink

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import io.github.xhr666.openclashlink.data.AppStyle
import io.github.xhr666.openclashlink.state.AppStateHolder
import io.github.xhr666.openclashlink.ui.components.FeedbackBanner
import io.github.xhr666.openclashlink.ui.components.ModeSwitchProgressDialog
import io.github.xhr666.openclashlink.ui.components.PredictiveBackOverlay
import io.github.xhr666.openclashlink.ui.components.TwoStepConfirmDialog
import io.github.xhr666.openclashlink.ui.icons.AppIcons
import io.github.xhr666.openclashlink.ui.screens.*
import io.github.xhr666.openclashlink.ui.theme.AppPrefs
import io.github.xhr666.openclashlink.ui.theme.LocalSignalPalette
import io.github.xhr666.openclashlink.ui.theme.OpenClashLinkTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class MainStateViewModel(application: Application) : AndroidViewModel(application) {
    val state = AppStateHolder(application.applicationContext)
    var initialized = false

    override fun onCleared() {
        state.destroy()
        super.onCleared()
    }
}

class MainActivity : FragmentActivity() {
    companion object {
        const val ACTION_CONFIRM_BLOCK = "io.github.xhr666.openclashlink.CONFIRM_BLOCK"
    }

    private lateinit var vm: MainStateViewModel
    private val state: AppStateHolder get() = vm.state

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        vm = ViewModelProvider(this, ViewModelProvider.AndroidViewModelFactory.getInstance(application))
            .get(MainStateViewModel::class.java)
        handleIncomingIntent(intent)
        if (!vm.initialized) {
            vm.initialized = true
            if (state.activeProfile != null) {
                state.refreshAll(initial = true)
            }
            if (state.updateAutoCheck) {
                state.checkForUpdate(silent = true)
            }
            ensurePersistentServiceIfAuthorized()
        }

        setContent {
            OpenClashLinkTheme(settings = state.appearance) {
                val p = LocalSignalPalette.current
                val view = LocalView.current
                // Keep system status/nav bar icon luminance strictly aligned with Compose Light/Dark theme
                SideEffect {
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = !p.isDark
                    controller.isAppearanceLightNavigationBars = !p.isDark
                }
                Surface(modifier = Modifier.fillMaxSize(), color = p.canvas) {
                    OpenClashLinkRoot(state)
                }
            }
        }
    }

    private fun ensurePersistentServiceIfAuthorized() {
        if (!AppPrefs.isNotifyEnabled(this)) return
        val hasPerm = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            state.toggleForegroundMonitor(enable = true, notifyResult = false)
        } else {
            // Permission was revoked in system settings; keep UI switch honest
            state.notifyEnabled = false
            AppPrefs.setNotifyEnabled(this, false)
        }
    }

    override fun onStart() {
        super.onStart()
        if (::vm.isInitialized && state.activeProfile != null) {
            state.startLiveTelemetry()
        }
    }

    override fun onStop() {
        if (::vm.isInitialized) {
            state.stopLiveTelemetry()
        }
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == ACTION_CONFIRM_BLOCK && state.activeProfile != null) {
            state.showProfilesScreen = false
            state.showSettingsScreen = false
            state.showKernelConfigScreen = false
            state.showSshScreen = false
            state.showManualBlockDialog = true
        }
    }
}

private data class NavTabItem(val label: String, val icon: ImageVector)

@Composable
private fun OpenClashLinkRoot(state: AppStateHolder) {
    Box(modifier = Modifier.fillMaxSize()) {
        if (state.activeProfile == null) {
            ProfilesScreen(state, onBack = null)
        } else {
            DualStyleWorkspace(state)
        }

        PredictiveBackOverlay(
            visible = state.activeProfile != null && state.showProfilesScreen,
            onDismiss = { state.showProfilesScreen = false }
        ) {
            ProfilesScreen(state, onBack = { state.showProfilesScreen = false })
        }

        PredictiveBackOverlay(
            visible = state.activeProfile != null && state.showKernelConfigScreen,
            onDismiss = { state.showKernelConfigScreen = false }
        ) {
            KernelConfigScreen(state, onBack = { state.showKernelConfigScreen = false })
        }

        PredictiveBackOverlay(
            visible = state.showSettingsScreen,
            onDismiss = { state.showSettingsScreen = false }
        ) {
            SettingsScreen(state)
        }

        PredictiveBackOverlay(
            visible = state.showSshScreen,
            onDismiss = { state.showSshScreen = false }
        ) {
            SshScreen(state, onBack = { state.showSshScreen = false })
        }
    }

    state.activeModeTask?.let { task ->
        if (task.state != "idle") {
            ModeSwitchProgressDialog(
                task = task,
                onClose = { state.activeModeTask = null },
                onManualRollback = { state.manualModeRollback() },
                onKeepBlocked = { state.keepDisconnectedAfterSwitchFail() }
            )
        }
    }

    if (state.showManualBlockDialog) {
        TwoStepConfirmDialog(
            title = "二次确认：立即手动阻断全网？",
            body = "将在路由器注入 nftables 转发阻断规则（inet leakguard），阻止所有 LAN 终端访问外网；路由器控制端与 SSH 仍保持可达，可随时点击「解除阻断」恢复。",
            confirmLabel = "确认阻断",
            checkboxLabel = "我确认要立即阻断局域网外网访问",
            danger = true,
            onDismiss = { state.showManualBlockDialog = false },
            onConfirm = {
                state.showManualBlockDialog = false
                state.confirmManualBlock()
            }
        )
    }

    if (state.showGuardListDialog) {
        GuardListEditorDialog(state = state, onDismiss = { state.showGuardListDialog = false })
    }

    if (state.showAclDialog) {
        AclEditorDialog(state = state, onDismiss = { state.showAclDialog = false })
    }
}

@Composable
private fun DualStyleWorkspace(state: AppStateHolder) {
    val p = LocalSignalPalette.current
    val scope = rememberCoroutineScope()
    val styleATabs = remember {
        listOf(
            NavTabItem("概览", AppIcons.Shield),
            NavTabItem("节点", AppIcons.Nodes),
            NavTabItem("通道", AppIcons.Server),
            NavTabItem("工具", AppIcons.Radar)
        )
    }
    val styleBTabs = remember {
        listOf(
            NavTabItem("仪表盘", AppIcons.Speed),
            NavTabItem("网络", AppIcons.Wifi),
            NavTabItem("防护", AppIcons.Firewall),
            NavTabItem("运维", AppIcons.Terminal)
        )
    }

    val isStyleA = state.currentStyle == AppStyle.OPENCLASH
    val activeTabs = if (isStyleA) styleATabs else styleBTabs

    val pagerA = rememberPagerState(initialPage = state.styleATab, pageCount = { 4 })
    val pagerB = rememberPagerState(initialPage = state.styleBTab, pageCount = { 4 })
    val activePager = if (isStyleA) pagerA else pagerB

    // Two-way sync between HorizontalPager swipes and programmatic tab changes (e.g., "管理多 VPS 配置")
    LaunchedEffect(pagerA.currentPage) {
        if (state.styleATab != pagerA.currentPage) state.styleATab = pagerA.currentPage
    }
    LaunchedEffect(pagerB.currentPage) {
        if (state.styleBTab != pagerB.currentPage) state.styleBTab = pagerB.currentPage
        if (state.currentStyle == AppStyle.OPENWRT) {
            state.ensureOpenWrtTabLoaded(pagerB.currentPage)
        }
    }
    LaunchedEffect(state.styleATab) {
        if (pagerA.currentPage != state.styleATab) {
            if (p.reduceMotion) pagerA.scrollToPage(state.styleATab)
            else pagerA.animateScrollToPage(state.styleATab)
        }
    }
    LaunchedEffect(state.styleBTab) {
        if (pagerB.currentPage != state.styleBTab) {
            if (p.reduceMotion) pagerB.scrollToPage(state.styleBTab)
            else pagerB.animateScrollToPage(state.styleBTab)
        }
    }

    var backTabProgress by remember { mutableFloatStateOf(0f) }
    val overlayOpen = state.showSettingsScreen || state.showProfilesScreen || state.showKernelConfigScreen || state.showSshScreen
    PredictiveBackHandler(enabled = !overlayOpen && activePager.currentPage > 0) { backEvents ->
        try {
            backEvents.collect { event ->
                backTabProgress = event.progress.coerceIn(0f, 1f)
            }
            backTabProgress = 0f
            activePager.animateScrollToPage(0, animationSpec = tween(if (p.reduceMotion) 0 else 220, easing = FastOutSlowInEasing))
        } catch (_: CancellationException) {
            backTabProgress = 0f
        }
    }

    val onSelectTab: (Int) -> Unit = { idx ->
        scope.launch {
            if (p.reduceMotion) activePager.scrollToPage(idx)
            else activePager.animateScrollToPage(
                idx,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium
                )
            )
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(p.canvas)) {
        val isWide = maxWidth >= 700.dp

        if (isWide) {
            Row(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                NavigationRail(
                    containerColor = p.card,
                    contentColor = p.ink,
                    header = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IconButton(onClick = { state.showProfilesScreen = true }) {
                                Icon(AppIcons.Router, contentDescription = "设备列表", tint = p.accent)
                            }
                            IconButton(onClick = { state.openSshScreen() }) {
                                Icon(
                                    AppIcons.Terminal,
                                    contentDescription = "SSH 终端",
                                    tint = if (state.sshConnectedHostId != null) p.healthy else p.ink
                                )
                            }
                        }
                    }
                ) {
                    activeTabs.forEachIndexed { idx, tab ->
                        NavigationRailItem(
                            selected = activePager.currentPage == idx,
                            onClick = { onSelectTab(idx) },
                            icon = { Icon(tab.icon, contentDescription = tab.label, modifier = Modifier.size(21.dp)) },
                            label = { Text(tab.label, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) }
                        )
                    }
                }
                VerticalDivider(color = p.hairline)
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    WorkspaceTopHeader(state)
                    Box(modifier = Modifier.weight(1f).padding(horizontal = 20.dp)) {
                        WorkspacePagerContent(state, isStyleA, pagerA, pagerB, backTabProgress)
                    }
                }
            }
        } else {
            Scaffold(
                containerColor = p.canvas,
                topBar = {
                    Column(modifier = Modifier.statusBarsPadding()) {
                        WorkspaceTopHeader(state)
                    }
                },
                bottomBar = {
                    NavigationBar(containerColor = p.card, tonalElevation = 0.dp) {
                        activeTabs.forEachIndexed { idx, tab ->
                            NavigationBarItem(
                                selected = activePager.currentPage == idx,
                                onClick = { onSelectTab(idx) },
                                icon = { Icon(tab.icon, contentDescription = tab.label, modifier = Modifier.size(22.dp)) },
                                label = { Text(tab.label, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = p.accent,
                                    selectedTextColor = p.accent,
                                    indicatorColor = p.accentSoft,
                                    unselectedIconColor = p.inkMuted,
                                    unselectedTextColor = p.inkMuted
                                )
                            )
                        }
                    }
                }
            ) { inner ->
                Box(modifier = Modifier.fillMaxSize().padding(inner).padding(horizontal = 16.dp)) {
                    WorkspacePagerContent(state, isStyleA, pagerA, pagerB, backTabProgress)
                }
            }
        }
    }
}

@Composable
private fun WorkspaceTopHeader(state: AppStateHolder) {
    val p = LocalSignalPalette.current
    val prof = state.activeProfile
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { state.showProfilesScreen = true }
                    .padding(vertical = 2.dp)
            ) {
                Text(
                    text = prof?.name?.ifBlank { "OpenClash Link" } ?: "OpenClash Link",
                    style = MaterialTheme.typography.titleLarge,
                    color = p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${state.modeStatus.mode.label} · 点击切换设备",
                    style = MaterialTheme.typography.labelSmall,
                    color = p.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { state.openSshScreen() }) {
                    Icon(
                        AppIcons.Terminal,
                        contentDescription = "SSH 终端",
                        tint = if (state.sshConnectedHostId != null) p.healthy else p.ink
                    )
                }
                IconButton(onClick = {
                    if (state.currentStyle == AppStyle.OPENWRT) state.refreshOpenWrtAll()
                    else state.refreshAll()
                }) {
                    Icon(Icons.Default.Refresh, contentDescription = "刷新", tint = p.ink)
                }
                IconButton(onClick = { state.showSettingsScreen = true }) {
                    Icon(Icons.Default.Settings, contentDescription = "设置", tint = p.ink)
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        val targetSlide = if (state.currentStyle == AppStyle.OPENCLASH) 0f else 1f
        val slideProgress by animateFloatAsState(
            targetValue = targetSlide,
            animationSpec = if (p.reduceMotion) tween(0) else spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "stylePill"
        )
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(p.cardElevated)
                .padding(4.dp)
        ) {
            val halfWidthPx = with(LocalDensity.current) { (maxWidth / 2f).toPx() }
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.5f)
                    .fillMaxHeight()
                    .graphicsLayer { translationX = slideProgress * halfWidthPx }
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.card)
            )
            Row(modifier = Modifier.fillMaxSize()) {
                AppStyle.entries.forEach { st ->
                    val selected = state.currentStyle == st
                    val interaction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable(interactionSource = interaction, indication = null) { state.switchStyle(st) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = st.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) p.accent else p.inkMuted,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkspacePagerContent(
    state: AppStateHolder,
    isStyleA: Boolean,
    pagerA: androidx.compose.foundation.pager.PagerState,
    pagerB: androidx.compose.foundation.pager.PagerState,
    backProgress: Float
) {
    Column(modifier = Modifier.fillMaxSize()) {
        FeedbackBanner(snapshot = state.feedbackSnapshot, onDismiss = { state.dismissFeedback() })
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .graphicsLayer {
                    if (backProgress > 0.005f) {
                        val s = 1f - backProgress * 0.03f
                        scaleX = s
                        scaleY = s
                        translationX = backProgress * 48.dp.toPx()
                    }
                }
        ) {
            if (isStyleA) {
                HorizontalPager(
                    state = pagerA,
                    beyondViewportPageCount = 1,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    when (page) {
                        0 -> StyleAOverviewTab(state)
                        1 -> StyleANodesTab(state)
                        2 -> StyleAChannelsTab(state)
                        else -> StyleAToolsTab(state)
                    }
                }
            } else {
                HorizontalPager(
                    state = pagerB,
                    beyondViewportPageCount = 1,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    when (page) {
                        0 -> StyleBDashboardTab(state)
                        1 -> StyleBNetworkTab(state)
                        2 -> StyleBFirewallTab(state)
                        else -> StyleBSystemTab(state)
                    }
                }
            }
        }
    }
}
