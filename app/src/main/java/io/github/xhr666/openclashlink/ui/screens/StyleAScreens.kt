package io.github.xhr666.openclashlink.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.xhr666.openclashlink.NodeFilter
import io.github.xhr666.openclashlink.VpsYaml
import io.github.xhr666.openclashlink.data.*
import io.github.xhr666.openclashlink.state.AppStateHolder
import io.github.xhr666.openclashlink.ui.components.*
import io.github.xhr666.openclashlink.ui.icons.AppIcons
import io.github.xhr666.openclashlink.ui.theme.LocalSignalPalette
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

private data class PendingModeSwitch(
    val target: ProxyMode,
    val runMode: String,
    val title: String,
    val body: String,
    val danger: Boolean = false
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StyleAOverviewTab(state: AppStateHolder) {
    val p = LocalSignalPalette.current
    val ctx = LocalContext.current
    val ms = state.modeStatus
    val lg = ms.leakguard
    var useTunForOpenClash by remember { mutableStateOf(ms.tunUp) }
    var pendingSwitch by remember { mutableStateOf<PendingModeSwitch?>(null) }
    var confirmRollback by remember { mutableStateOf(false) }
    var notifDeniedHint by remember { mutableStateOf(false) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            notifDeniedHint = false
            state.toggleForegroundMonitor(true)
            Toast.makeText(ctx, "通知权限已授予，状态栏常驻监控已开启", Toast.LENGTH_SHORT).show()
        } else {
            notifDeniedHint = true
            state.toggleForegroundMonitor(enable = false, notifyResult = false)
            state.showNotice(false, "已取消：未授予通知权限，无法开启状态栏常驻监控")
            Toast.makeText(ctx, "已取消通知授权", Toast.LENGTH_SHORT).show()
        }
    }

    fun requestModeSwitch(target: ProxyMode, runMode: String = "enhanced") {
        // Safe no-op if already in the exact requested mode & runMode
        if (ms.mode == target && (target != ProxyMode.HY2 && target != ProxyMode.AIRPORT || (runMode == "tun") == ms.tunUp)) {
            return
        }
        val impact = when (target) {
            ProxyMode.AWG -> "将停止 OpenClash 并启动内核 AmneziaWG 隧道，局域网可能短暂中断 10–20 秒；校验失败将自动回滚。"
            ProxyMode.HY2 -> if (ms.mode == ProxyMode.AIRPORT && (runMode == "tun") == ms.tunUp) {
                "同内核热切到 VPS-Select（纯 Hysteria2），基本无断网。"
            } else {
                "将切换到 OpenClash 纯 Hysteria2 (${if (runMode == "tun") "TUN 兼容" else "增强 Fake-IP"})，局域网可能短暂中断 15–25 秒；校验失败将自动回滚。"
            }
            ProxyMode.AIRPORT -> if (ms.mode == ProxyMode.HY2 && (runMode == "tun") == ms.tunUp) {
                "同内核热切到 Airport-Select（机场节点），基本无断网。"
            } else {
                "将切换到 OpenClash 机场订阅 (${if (runMode == "tun") "TUN 兼容" else "增强 Fake-IP"})，局域网可能短暂中断 15–25 秒；校验失败将自动回滚。"
            }
            ProxyMode.DIRECT -> "警告：切换到直连模式将关闭全部代理，所有局域网设备将直接暴露真实宽带出口与 ISP DNS！"
        }
        pendingSwitch = PendingModeSwitch(
            target = target,
            runMode = runMode,
            title = "确认切换：${ms.mode.label} → ${target.label}",
            body = impact,
            danger = target == ProxyMode.DIRECT
        )
    }

    if (state.loadingWorkspace && ms.leakguard.ts == 0L && !ms.awgUp && !ms.openclashUp) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SkeletonCard(170.dp)
            SkeletonCard(135.dp)
            SkeletonCard(140.dp)
        }
        return
    }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(p.sectionGap),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        // 1. Hero Connection & Mode Status Card
        item {
            val modeTone = when (ms.mode) {
                ProxyMode.AWG -> p.awgTint
                ProxyMode.HY2 -> p.hy2Tint
                ProxyMode.AIRPORT -> p.airportTint
                ProxyMode.DIRECT -> p.warning
            }
            SignalCard(highlightBorder = modeTone.copy(alpha = 0.55f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(ms.mode.label, style = MaterialTheme.typography.headlineSmall, color = p.ink)
                        Text(
                            text = when (ms.mode) {
                                ProxyMode.AWG -> "内核直通 · ${ms.awgProfile.ifBlank { "当前配置" }} (${ms.awgEndpoint.ifBlank { "—" }})"
                                ProxyMode.HY2 -> "OpenClash · ${ms.vpsSelect.ifBlank { "VPS-Select" }}"
                                ProxyMode.AIRPORT -> "OpenClash · ${ms.airportSelect.ifBlank { "Airport-Select" }}"
                                ProxyMode.DIRECT -> "直连 WAN（未启用代理）"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    StatusPill(
                        text = if (lg.blocked) "已手动阻断" else lg.leakState.ifBlank { "运行中" },
                        tone = when {
                            lg.blocked -> p.danger
                            lg.leakState == "OK" || lg.leakState == "ALLOWED" -> p.healthy
                            lg.leakState == "DIRECT" -> p.warning
                            else -> p.danger
                        },
                        pulsing = !lg.blocked && lg.leakState == "OK"
                    )
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = p.hairline)
                Spacer(Modifier.height(10.dp))

                MetricKvRow(
                    "出口 IP / 地区",
                    buildString {
                        append(lg.egressIp.ifBlank { "等待检测" })
                        if (lg.egressLoc.isNotBlank()) append(" · ${lg.egressLoc}")
                        if (lg.egressCity.isNotBlank()) append(" ${lg.egressCity}")
                    }
                )
                MetricKvRow(
                    "DNS 解析器",
                    buildString {
                        append(lg.dnsIp.ifBlank { ms.dnsServers.ifBlank { "—" } })
                        if (lg.dnsGeo.isNotBlank()) append(" (${lg.dnsGeo})")
                    }
                )
                if (ms.mode == ProxyMode.AWG) {
                    AwgHandshakeTickerRow(
                        label = "AWG 握手状态",
                        baseAgeSec = ms.awgHandshakeAge,
                        syncedAtElapsedMs = state.modeStatusSyncedAtElapsedMs
                    )
                } else if (ms.openclashUp) {
                    MetricKvRow("转发模式", ms.enMode.ifBlank { "fake-ip" } + if (ms.tunUp) " · utun 已就绪" else "")
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StatusPill(
                        text = if (ms.dnsHijackActive) "DNS 53 重定向正常" else "DNS 53 未劫持",
                        tone = if (ms.dnsHijackActive) p.healthy else p.warning
                    )
                    StatusPill(
                        text = if (ms.chinaIpRoute == "0" || ms.chinaIpRoute.isBlank()) "全规则代理" else "已绕过中国大陆 IP",
                        tone = if (ms.chinaIpRoute == "0" || ms.chinaIpRoute.isBlank()) p.accent else p.warning
                    )
                }
            }
        }

        // 2. 4-Way Protocol & Exit Switcher Card (ALL switches require confirmation!)
        item {
            SignalCard {
                SectionHeader(
                    title = "协议与出口切换",
                    subtitle = "重要切换均需二次确认，自动备份并回读校验，失败自动回滚",
                    trailing = if (ms.canRollback) {
                        {
                            TextButton(contentPadding = TightButtonPadding, onClick = { confirmRollback = true }) {
                                Icon(AppIcons.Rollback, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                SingleLineLabel("回滚")
                            }
                        }
                    } else null
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ModeChoiceTile(
                        title = "内核 AWG",
                        subtitle = "纯 L3 · VPS",
                        icon = AppIcons.Tunnel,
                        selected = ms.mode == ProxyMode.AWG,
                        accent = p.awgTint,
                        modifier = Modifier.weight(1f),
                        onClick = { requestModeSwitch(ProxyMode.AWG) }
                    )
                    ModeChoiceTile(
                        title = "纯 Hy2",
                        subtitle = "VPS 节点",
                        icon = AppIcons.Bolt,
                        selected = ms.mode == ProxyMode.HY2,
                        accent = p.hy2Tint,
                        modifier = Modifier.weight(1f),
                        onClick = { requestModeSwitch(ProxyMode.HY2, if (useTunForOpenClash) "tun" else "enhanced") }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ModeChoiceTile(
                        title = "机场 Airport",
                        subtitle = "多源订阅",
                        icon = AppIcons.Globe,
                        selected = ms.mode == ProxyMode.AIRPORT,
                        accent = p.airportTint,
                        modifier = Modifier.weight(1f),
                        onClick = { requestModeSwitch(ProxyMode.AIRPORT, if (useTunForOpenClash) "tun" else "enhanced") }
                    )
                    ModeChoiceTile(
                        title = "直连模式",
                        subtitle = "临时关闭代理",
                        icon = AppIcons.Router,
                        selected = ms.mode == ProxyMode.DIRECT,
                        accent = p.warning,
                        modifier = Modifier.weight(1f),
                        onClick = { requestModeSwitch(ProxyMode.DIRECT) }
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("OpenClash 启用 TUN 兼容模式", style = MaterialTheme.typography.bodySmall, color = p.ink)
                        Text(
                            "仅作用于 Hy2/机场兼容 UDP/ICMP，不保证提速；AWG 本身已是内核 L3",
                            style = MaterialTheme.typography.labelSmall,
                            color = p.inkFaint
                        )
                    }
                    Switch(checked = useTunForOpenClash, onCheckedChange = { useTunForOpenClash = it })
                }
            }
        }

        // 3. Live Speed Sparkline Card (isolated composable so 4s ticks never recompose whole tab!)
        item(key = "live_speed") {
            LiveSpeedTelemetryCard(state)
        }

        // 3b. Quick Entrance to Integrated Router Kernel & Core Config Center
        item(key = "kernel_entry") {
            SignalCard(onClick = { state.openKernelConfig() }) {
                SectionHeader(
                    title = "内核与底层配置中心",
                    subtitle = "管理 Flow Offloading、AWG 内核参数、Mihomo 核心开关、Sysctl 与 Dnsmasq",
                    trailing = { StatusPill("进入配置", p.accent) }
                )
            }
        }

        // 4. Read-only LeakGuard Health Card (Manual Block requires 2-step confirmation)
        item {
            SignalCard {
                SectionHeader(
                    title = "LeakGuard 健康守卫",
                    subtitle = "默认只读健康监测与告警 · 每 ${state.lgConfig.checkInterval}s 自动检测 · 阻断需手动二次确认",
                    trailing = {
                        StatusPill(
                            text = if (lg.blocked) "阻断中" else "只读监测",
                            tone = if (lg.blocked) p.danger else p.healthy
                        )
                    }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        contentPadding = CompactButtonPadding,
                        onClick = { state.runLeakCheckNow() },
                        modifier = Modifier.weight(1f)
                    ) { SingleLineLabel("立即检测") }
                    if (lg.blocked) {
                        Button(
                            contentPadding = CompactButtonPadding,
                            onClick = { state.unblockTraffic() },
                            colors = ButtonDefaults.buttonColors(containerColor = p.healthy),
                            modifier = Modifier.weight(1f)
                        ) { SingleLineLabel("解除阻断") }
                    } else {
                        OutlinedButton(
                            contentPadding = CompactButtonPadding,
                            onClick = { state.showManualBlockDialog = true },
                            border = BorderStroke(1.dp, p.danger.copy(alpha = 0.6f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = p.danger),
                            modifier = Modifier.weight(1f)
                        ) { SingleLineLabel("手动阻断…") }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("状态栏常驻通知与告警监控", style = MaterialTheme.typography.bodySmall, color = p.ink)
                        Text("显示实时上下行、出口 IP 与异常提醒", style = MaterialTheme.typography.labelSmall, color = p.inkFaint)
                    }
                    Switch(
                        checked = state.notifyEnabled,
                        onCheckedChange = { wantEnable ->
                            if (!wantEnable) {
                                notifDeniedHint = false
                                state.toggleForegroundMonitor(false)
                            } else if (Build.VERSION.SDK_INT >= 33 &&
                                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                            ) {
                                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                notifDeniedHint = false
                                state.toggleForegroundMonitor(true)
                            }
                        }
                    )
                }
                if (notifDeniedHint) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.warning.copy(alpha = 0.12f))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("已取消通知授权，无法开启常驻通知", style = MaterialTheme.typography.labelSmall, color = p.warning, modifier = Modifier.weight(1f))
                        TextButton(
                            contentPadding = TightButtonPadding,
                            onClick = {
                                runCatching {
                                    ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
                                }
                            }
                        ) { SingleLineLabel("去设置开启") }
                    }
                }
            }
        }
    }

    pendingSwitch?.let { req ->
        TwoStepConfirmDialog(
            title = req.title,
            body = req.body,
            confirmLabel = "确认切换",
            checkboxLabel = if (req.danger) "我确认关闭代理并承担直连暴露风险" else "我已了解可能存在短暂网络波动，确认切换",
            danger = req.danger,
            onDismiss = { pendingSwitch = null },
            onConfirm = {
                pendingSwitch = null
                state.switchMode(req.target, req.runMode)
            }
        )
    }

    if (confirmRollback) {
        TwoStepConfirmDialog(
            title = "确认回滚到上一个模式？",
            body = "将把路由器恢复到上次模式切换前的配置快照，并重新加载对应服务。",
            confirmLabel = "确认回滚",
            checkboxLabel = null,
            danger = false,
            onDismiss = { confirmRollback = false },
            onConfirm = {
                confirmRollback = false
                state.manualModeRollback()
            }
        )
    }
}

/**
 * Isolated 1-second local AWG handshake ticker so seconds tick smoothly (12s -> 13s -> 14s...)
 * between 4-second router polls without recomposing the surrounding Overview/Nodes cards!
 */
@Composable
private fun AwgHandshakeTickerRow(
    label: String,
    baseAgeSec: Int,
    syncedAtElapsedMs: Long
) {
    val p = LocalSignalPalette.current
    var liveAge by remember(baseAgeSec, syncedAtElapsedMs) { mutableIntStateOf(baseAgeSec) }

    LaunchedEffect(baseAgeSec, syncedAtElapsedMs) {
        if (baseAgeSec < 0 || syncedAtElapsedMs <= 0L) {
            liveAge = baseAgeSec
            return@LaunchedEffect
        }
        while (true) {
            val deltaSec = ((SystemClock.elapsedRealtime() - syncedAtElapsedMs) / 1000L).toInt().coerceAtLeast(0)
            liveAge = baseAgeSec + deltaSec
            delay(1_000L)
        }
    }

    val hsText = if (liveAge >= 0) "${liveAge} 秒前握手" else "未握手"
    val tone = if (liveAge in 0..180) p.healthy else p.warning
    MetricKvRow(label, hsText, tone)
}

@Composable
private fun ModeChoiceTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val p = LocalSignalPalette.current
    val shape = RoundedCornerShape(14.dp)
    val bg = if (selected) accent.copy(alpha = if (p.isDark) 0.18f else 0.12f) else p.cardElevated
    val borderColor = if (selected) accent else p.hairline
    Column(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(if (selected) 1.5.dp else 1.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Icon(icon, contentDescription = null, tint = if (selected) accent else p.inkMuted, modifier = Modifier.size(20.dp))
            if (selected) {
                Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(accent))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = if (selected) accent else p.ink, maxLines = 1)
        Text(subtitle, style = MaterialTheme.typography.labelSmall, color = p.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// =========================================================================
// TAB 1: 节点 (AWG Active Profile Switcher OR Clash Groups + Scan)
// =========================================================================

@Composable
fun StyleANodesTab(state: AppStateHolder) {
    val p = LocalSignalPalette.current
    val ms = state.modeStatus
    var search by remember { mutableStateOf("") }
    var expandedGroup by remember { mutableStateOf("Airport-Select") }
    var pendingSwitch by remember { mutableStateOf<PendingModeSwitch?>(null) }
    var pendingAwgSelect by remember { mutableStateOf<AwgProfile?>(null) }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(p.sectionGap),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        if (ms.mode == ProxyMode.AWG) {
            item {
                SignalCard(highlightBorder = p.awgTint.copy(alpha = 0.55f)) {
                    SectionHeader(
                        title = "当前处于内核 AWG 模式",
                        subtitle = "LAN 流量直接走内核 AmneziaWG 隧道，无需 OpenClash 节点组"
                    )
                    MetricKvRow("激活配置", ms.awgProfile.ifBlank { "当前配置" })
                    MetricKvRow("VPS 端点", ms.awgEndpoint.ifBlank { "—" })
                    AwgHandshakeTickerRow("最近握手", ms.awgHandshakeAge, state.modeStatusSyncedAtElapsedMs)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = { state.styleATab = 2 },
                            modifier = Modifier.weight(1f),
                            contentPadding = CompactButtonPadding
                        ) {
                            SingleLineLabel("管理多 VPS")
                        }
                        OutlinedButton(
                            onClick = {
                                pendingSwitch = PendingModeSwitch(
                                    target = ProxyMode.AIRPORT,
                                    runMode = "enhanced",
                                    title = "确认切换：内核 AWG → 机场模式",
                                    body = "将停止内核 AWG 隧道并启动 OpenClash 机场订阅模式，局域网可能短暂中断 15–25 秒；校验失败将自动回滚。"
                                )
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = CompactButtonPadding
                        ) {
                            SingleLineLabel("切到机场选节点")
                        }
                    }
                }
            }
            if (state.awgProfiles.isNotEmpty()) {
                item { SectionHeader("快捷切换 Kernel AWG 配置", "切换后自动验证握手，失败回滚") }
                items(state.awgProfiles, key = { it.id }) { prof ->
                    SignalCard(
                        highlightBorder = if (prof.active) p.awgTint else null,
                        onClick = { if (!prof.active) pendingAwgSelect = prof }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(prof.label, style = MaterialTheme.typography.titleMedium, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${prof.endpoint} · MTU ${prof.mtu} · DNS ${prof.dns}", style = MaterialTheme.typography.labelSmall, color = p.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            StatusPill(if (prof.active) "使用中" else "切换", if (prof.active) p.awgTint else p.inkMuted)
                        }
                    }
                }
            }
            return@LazyColumn
        }

        if (!ms.openclashUp) {
            item {
                SignalCard {
                    Text("OpenClash 当前未运行（${ms.mode.label}）", style = MaterialTheme.typography.titleMedium, color = p.ink)
                    Spacer(Modifier.height(6.dp))
                    Text("切换到「纯 Hy2」或「机场模式」后即可浏览分组、测速扫描并切换节点。", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                pendingSwitch = PendingModeSwitch(
                                    target = ProxyMode.HY2,
                                    runMode = "enhanced",
                                    title = "确认切换：${ms.mode.label} → 纯 Hy2",
                                    body = "将启动 OpenClash 并切换到 VPS-Select（纯 Hysteria2），校验失败将自动回滚。"
                                )
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = CompactButtonPadding
                        ) { SingleLineLabel("启动纯 Hy2") }
                        OutlinedButton(
                            onClick = {
                                pendingSwitch = PendingModeSwitch(
                                    target = ProxyMode.AIRPORT,
                                    runMode = "enhanced",
                                    title = "确认切换：${ms.mode.label} → 机场模式",
                                    body = "将启动 OpenClash 并切换到机场订阅节点，校验失败将自动回滚。"
                                )
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = CompactButtonPadding
                        ) { SingleLineLabel("启动机场模式") }
                    }
                }
            }
            return@LazyColumn
        }

        // OpenClash active: Search + Latency Scan Bar
        item {
            SignalCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("筛选节点名称…") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { state.scanNodeLatencies() },
                        enabled = !state.scanningNodes,
                        contentPadding = CompactButtonPadding
                    ) {
                        SingleLineLabel(if (state.scanningNodes) "测速中" else "测延迟")
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text("说明：测延迟仅用于展示，绝不会自动改变你已选的节点；点击节点将执行真实 API 回读确认。", style = MaterialTheme.typography.labelSmall, color = p.inkFaint)
            }
        }

        items(state.clashGroups, key = { it.name }) { group ->
            val isOpen = expandedGroup == group.name
            val nodes = remember(group.all, search) {
                group.all.filter { n ->
                    NodeFilter.isRealNode(n) && (search.isBlank() || n.contains(search, ignoreCase = true))
                }
            }
            SignalCard(highlightBorder = if (isOpen) p.accent.copy(alpha = 0.5f) else null) {
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { expandedGroup = if (isOpen) "" else group.name },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(group.name, style = MaterialTheme.typography.titleMedium, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("当前：${group.now.ifBlank { "—" }} · ${nodes.size} 个可选", style = MaterialTheme.typography.bodySmall, color = p.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    StatusPill(if (isOpen) "收起" else "展开", p.inkMuted)
                }
                if (isOpen) {
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color = p.hairline)
                    Spacer(Modifier.height(6.dp))
                    nodes.forEach { node ->
                        val isNow = node == group.now
                        val msDelay = state.nodeLatencies[node]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isNow) p.accentSoft else Color.Transparent)
                                .clickable { state.switchClashNode(group.name, node) }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = (if (isNow) "● " else "○ ") + node,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isNow) p.accent else p.ink,
                                fontWeight = if (isNow) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (msDelay != null) {
                                val dTone = when {
                                    msDelay <= 0 -> p.danger
                                    msDelay < 250 -> p.healthy
                                    msDelay < 600 -> p.warning
                                    else -> p.danger
                                }
                                Text(
                                    text = if (msDelay > 0) "${msDelay} ms" else "超时",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = dTone
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    pendingSwitch?.let { req ->
        TwoStepConfirmDialog(
            title = req.title,
            body = req.body,
            confirmLabel = "确认切换",
            danger = req.danger,
            onDismiss = { pendingSwitch = null },
            onConfirm = {
                pendingSwitch = null
                state.switchMode(req.target, req.runMode)
            }
        )
    }

    pendingAwgSelect?.let { prof ->
        TwoStepConfirmDialog(
            title = "切换内核 AWG 配置？",
            body = "将重启 awg-router 并切换到「${prof.label}」(${prof.endpoint})，自动验证新握手，若握手失败将回滚到原配置。",
            confirmLabel = "确认切换",
            danger = false,
            onDismiss = { pendingAwgSelect = null },
            onConfirm = {
                pendingAwgSelect = null
                state.selectAwgProfile(prof.id)
            }
        )
    }
}

// =========================================================================
// TAB 2: 通道 (Multi-VPS Management + Multi-Airport Subscription Hub)
// =========================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StyleAChannelsTab(state: AppStateHolder) {
    val p = LocalSignalPalette.current
    var subTab by remember { mutableStateOf(0) } // 0 = 自建 VPS, 1 = 机场与订阅
    var showAddAwg by remember { mutableStateOf(false) }
    var showAirportDialog by remember { mutableStateOf(false) }
    var editingAirport by remember { mutableStateOf<AirportSource?>(null) }
    var vpsYamlDraft by remember(state.vpsProvider?.yaml) { mutableStateOf(state.vpsProvider?.yaml ?: "") }
    var vpsLog by remember { mutableStateOf("") }
    var showVpsWizard by remember { mutableStateOf(false) }

    var confirmAwgSelect by remember { mutableStateOf<AwgProfile?>(null) }
    var confirmAwgDelete by remember { mutableStateOf<AwgProfile?>(null) }
    var confirmVpsRollback by remember { mutableStateOf(false) }
    var confirmAirportDelete by remember { mutableStateOf<AirportSource?>(null) }
    var confirmRouterCfg by remember { mutableStateOf<RouterConfigItem?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Sub-tab segmented switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(p.cardElevated)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf("自建 VPS (AWG / Hy2)", "机场订阅与配置").forEachIndexed { idx, title ->
                val sel = subTab == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (sel) p.card else Color.Transparent)
                        .clickable { subTab = idx }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    SingleLineLabel(
                        text = title,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (sel) p.accent else p.inkMuted,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(p.sectionGap),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            if (subTab == 0) {
                // ---- Multi-Profile Kernel AWG VPS ----
                item {
                    SignalCard {
                        SectionHeader(
                            title = "内核 AmneziaWG VPS 配置",
                            subtitle = "私钥仅存路由器 (600)，列表不回传明文；切换自动验握手",
                            trailing = {
                                FilledTonalButton(
                                    onClick = { showAddAwg = true },
                                    contentPadding = CompactButtonPadding
                                ) { SingleLineLabel("新增 AWG") }
                            }
                        )
                        if (state.awgProfiles.isEmpty()) {
                            Text("暂未读取到 AWG 配置，请刷新或新增。", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                        } else {
                            state.awgProfiles.forEach { prof ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (prof.active) p.awgTint.copy(alpha = 0.12f) else p.cardElevated)
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                        Text(
                                            prof.label + if (prof.active) " · 激活中" else "",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = if (prof.active) p.awgTint else p.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "${prof.endpoint} · ${prof.address} · MTU ${prof.mtu}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = p.inkMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (!prof.active) {
                                            TextButton(
                                                onClick = { confirmAwgSelect = prof },
                                                contentPadding = TightButtonPadding
                                            ) { SingleLineLabel("启用") }
                                            TextButton(
                                                onClick = { confirmAwgDelete = prof },
                                                contentPadding = TightButtonPadding
                                            ) { SingleLineLabel("删除", color = p.danger) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // ---- OpenClash VPS Provider (Hy2 / VLESS-Reality / Trojan / WG / AWG) ----
                item {
                    SignalCard {
                        SectionHeader(
                            title = "OpenClash VPS 节点池 (VPS-Select)",
                            subtitle = "支持 Hysteria2 / VLESS-Reality / Trojan / WG / AWG；Mihomo 校验 + 自动回滚",
                            trailing = {
                                OutlinedButton(
                                    onClick = { showVpsWizard = !showVpsWizard },
                                    contentPadding = CompactButtonPadding
                                ) {
                                    SingleLineLabel(if (showVpsWizard) "收起向导" else "协议向导")
                                }
                            }
                        )
                        if (showVpsWizard) {
                            VpsProtocolFormCard(
                                onGenerated = { yaml ->
                                    vpsYamlDraft = yaml
                                    showVpsWizard = false
                                }
                            )
                            Spacer(Modifier.height(10.dp))
                        }
                        val vp = state.vpsProvider
                        if (vp != null) {
                            MetricKvRow("已载入节点", vp.nodes.joinToString(", ").ifBlank { "—" })
                            MetricKvRow("当前状态", if (vp.openclashRunning) "OpenClash 运行中 (${vp.current})" else "AWG 模式中（保存后切 Hy2 立即生效）")
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = vpsYamlDraft,
                            onValueChange = { vpsYamlDraft = it },
                            label = { Text("VPS Provider YAML (proxies:)") },
                            textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            minLines = 6,
                            maxLines = 12,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { state.validateVpsYaml(vpsYamlDraft) { vpsLog = it } },
                                modifier = Modifier.weight(1f),
                                contentPadding = CompactButtonPadding
                            ) {
                                SingleLineLabel("仅校验")
                            }
                            Button(
                                onClick = { state.saveVpsYaml(vpsYamlDraft) { vpsLog = it } },
                                modifier = Modifier.weight(1.25f),
                                contentPadding = CompactButtonPadding
                            ) {
                                SingleLineLabel("校验并保存")
                            }
                            OutlinedButton(
                                onClick = { confirmVpsRollback = true },
                                contentPadding = CompactButtonPadding
                            ) {
                                SingleLineLabel("回滚")
                            }
                        }
                        if (vpsLog.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(vpsLog, style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
                        }
                    }
                }
            } else {
                // ---- Multi-Source Airport Management ----
                item {
                    SignalCard {
                        SectionHeader(
                            title = "机场订阅来源管理",
                            subtitle = "内置节点 ${state.airportList.builtinNodeCount} 个 · 订阅与解密密钥均 600 权限脱敏存储",
                            trailing = {
                                FilledTonalButton(
                                    onClick = { editingAirport = null; showAirportDialog = true },
                                    contentPadding = CompactButtonPadding
                                ) { SingleLineLabel("添加机场") }
                            }
                        )
                        if (state.airportList.sources.isEmpty()) {
                            Text(
                                "当前使用主配置内置机场节点（${state.airportList.builtinNodeCount} 个）。点击「添加机场」可接入多机场订阅，支持完整 User-Agent、AES / AGE 加密订阅解密与自动更新周期（默认 1d），经 Mihomo 校验后合并进 Airport-Select。",
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkMuted
                            )
                        } else {
                            state.airportList.sources.forEach { ap ->
                                val updatedStr = if (ap.lastUpdated > 0) {
                                    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ap.lastUpdated * 1000))
                                } else "未拉取"
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(p.cardElevated)
                                        .padding(12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(ap.name, style = MaterialTheme.typography.titleMedium, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(ap.urlMasked, style = MaterialTheme.typography.labelSmall, color = p.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Switch(checked = ap.enabled, onCheckedChange = { state.toggleAirport(ap.id, it) })
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "节点：${ap.nodeCount} · 周期：${RouterApiParsers.formatInterval(ap.updateInterval)} · 更新：$updatedStr",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = p.inkMuted
                                    )
                                    if (ap.ua.isNotBlank()) {
                                        Text(
                                            "UA: ${ap.ua}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = p.inkFaint,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (ap.hasAesKey || ap.hasAgeKey) {
                                        Spacer(Modifier.height(6.dp))
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            if (ap.hasAesKey) StatusPill("AES 已配置", p.accent)
                                            if (ap.hasAgeKey) StatusPill("AGE 已配置", p.awgTint)
                                        }
                                    }
                                    if (ap.lastError.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text("上次失败：${ap.lastError}", style = MaterialTheme.typography.labelSmall, color = p.danger)
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        FilledTonalButton(
                                            onClick = { state.updateAirport(ap.id, ap.name) },
                                            contentPadding = CompactButtonPadding
                                        ) { SingleLineLabel("更新校验") }
                                        OutlinedButton(
                                            onClick = { editingAirport = ap; showAirportDialog = true },
                                            contentPadding = CompactButtonPadding
                                        ) { SingleLineLabel("编辑") }
                                        TextButton(
                                            onClick = { confirmAirportDelete = ap },
                                            contentPadding = TightButtonPadding
                                        ) { SingleLineLabel("删除", color = p.danger) }
                                    }
                                }
                            }
                        }
                    }
                }

                // ---- Router Config Files (Legacy Subscription Config Switcher) ----
                item {
                    SignalCard {
                        SectionHeader("路由器 OpenClash 配置文件", "点击切换主 YAML 配置")
                        if (state.routerConfigs.isEmpty()) {
                            Text("暂无配置文件", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                        } else {
                            state.routerConfigs.forEach { cfg ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(enabled = !cfg.active) { confirmRouterCfg = cfg }
                                        .padding(vertical = 8.dp, horizontal = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(
                                            cfg.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (cfg.active) p.accent else p.ink,
                                            fontWeight = if (cfg.active) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text("${cfg.size / 1024} KB · ${cfg.mtime}", style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
                                    }
                                    StatusPill(if (cfg.active) "使用中" else "切换", if (cfg.active) p.accent else p.inkMuted)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddAwg) {
        AddAwgProfileDialog(
            onDismiss = { showAddAwg = false },
            onSave = { payload -> state.saveAwgProfile(payload) { showAddAwg = false } }
        )
    }

    if (showAirportDialog) {
        AirportEditorDialog(
            initial = editingAirport,
            onDismiss = { showAirportDialog = false },
            onSave = { id, name, url, ua, interval, enabled, aesKey, ageKey, clearAes, clearAge ->
                state.saveAirport(
                    id = id,
                    name = name,
                    url = url,
                    ua = ua,
                    interval = interval,
                    enabled = enabled,
                    aesKey = aesKey,
                    ageKey = ageKey,
                    clearAesKey = clearAes,
                    clearAgeKey = clearAge
                ) { showAirportDialog = false }
            }
        )
    }

    confirmAwgSelect?.let { prof ->
        TwoStepConfirmDialog(
            title = "启用内核 AWG 配置？",
            body = "将重启 awg-router 并切换到「${prof.label}」(${prof.endpoint})，自动验证握手；失败时将自动回滚。",
            confirmLabel = "确认启用",
            danger = false,
            onDismiss = { confirmAwgSelect = null },
            onConfirm = {
                confirmAwgSelect = null
                state.selectAwgProfile(prof.id)
            }
        )
    }

    confirmAwgDelete?.let { prof ->
        TwoStepConfirmDialog(
            title = "删除 AWG 配置「${prof.label}」？",
            body = "将从路由器永久移除该 AWG 配置文件及其私钥，删除后无法恢复。",
            confirmLabel = "确认删除",
            danger = true,
            onDismiss = { confirmAwgDelete = null },
            onConfirm = {
                confirmAwgDelete = null
                state.deleteAwgProfile(prof.id)
            }
        )
    }

    if (confirmVpsRollback) {
        TwoStepConfirmDialog(
            title = "回滚 VPS Provider 备份？",
            body = "将使用上一版 vps-nodes.yaml.bak 覆盖当前 VPS 节点池配置，若 OpenClash 运行中将重启校验。",
            confirmLabel = "确认回滚",
            danger = false,
            onDismiss = { confirmVpsRollback = false },
            onConfirm = {
                confirmVpsRollback = false
                state.rollbackVpsYaml { vpsLog = it }
            }
        )
    }

    confirmAirportDelete?.let { ap ->
        TwoStepConfirmDialog(
            title = "删除机场订阅「${ap.name}」？",
            body = "将删除该机场来源配置、保存的解密密钥及对应节点缓存，并刷新 Airport-Select。",
            confirmLabel = "确认删除",
            danger = true,
            onDismiss = { confirmAirportDelete = null },
            onConfirm = {
                confirmAirportDelete = null
                state.deleteAirport(ap.id)
            }
        )
    }

    confirmRouterCfg?.let { cfg ->
        TwoStepConfirmDialog(
            title = "切换 OpenClash 主配置？",
            body = "将切换到路由器配置文件「${cfg.name}」并重新加载 OpenClash，可能导致短暂断网。",
            confirmLabel = "确认切换",
            danger = false,
            onDismiss = { confirmRouterCfg = null },
            onConfirm = {
                confirmRouterCfg = null
                state.useRouterConfig(cfg.name)
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VpsProtocolFormCard(onGenerated: (String) -> Unit) {
    val p = LocalSignalPalette.current
    var proto by remember { mutableStateOf(VpsYaml.HYSTERIA2) }
    var name by remember { mutableStateOf("My-VPS-Node") }
    var server by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("8443") }
    var password by remember { mutableStateOf("") }
    var sni by remember { mutableStateOf("") }
    var uuid by remember { mutableStateOf("") }
    var realityPub by remember { mutableStateOf("") }
    var wgIp by remember { mutableStateOf("") }
    var wgPriv by remember { mutableStateOf("") }
    var wgPub by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }

    val protocolOptions = remember {
        listOf(
            VpsYaml.HYSTERIA2 to "Hysteria2",
            VpsYaml.VLESS_REALITY to "VLESS-Reality",
            VpsYaml.TROJAN to "Trojan",
            VpsYaml.WIREGUARD to "WireGuard",
            VpsYaml.AMNEZIAWG to "AmneziaWG"
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(p.cardElevated)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("快速生成单节点 YAML（支持 5 种协议）", style = MaterialTheme.typography.labelMedium, color = p.accent)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            protocolOptions.forEach { (pr, label) ->
                val sel = proto == pr
                FilterChip(
                    selected = sel,
                    onClick = { proto = pr },
                    label = { SingleLineLabel(label, style = MaterialTheme.typography.labelMedium) }
                )
            }
        }
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("节点名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = server, onValueChange = { server = it }, label = { Text("服务器 IP/域名") }, singleLine = true, modifier = Modifier.weight(2f))
            OutlinedTextField(value = port, onValueChange = { port = it }, label = { Text("端口") }, singleLine = true, modifier = Modifier.weight(1f))
        }
        if (proto == VpsYaml.HYSTERIA2 || proto == VpsYaml.TROJAN) {
            OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("密码") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = sni, onValueChange = { sni = it }, label = { Text("SNI (可选)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        } else if (proto == VpsYaml.VLESS_REALITY) {
            OutlinedTextField(value = uuid, onValueChange = { uuid = it }, label = { Text("UUID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = sni, onValueChange = { sni = it }, label = { Text("Reality SNI") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = realityPub, onValueChange = { realityPub = it }, label = { Text("Reality 公钥") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        } else {
            OutlinedTextField(value = wgIp, onValueChange = { wgIp = it }, label = { Text("本地隧道 IP") }, placeholder = { Text("例如 10.0.0.2/32") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = wgPriv, onValueChange = { wgPriv = it }, label = { Text("Private Key") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = wgPub, onValueChange = { wgPub = it }, label = { Text("Peer Public Key") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        if (err.isNotBlank()) Text(err, style = MaterialTheme.typography.bodySmall, color = p.danger)
        Button(
            onClick = {
                try {
                    val map = mapOf(
                        "name" to name, "server" to server, "port" to port,
                        "password" to password, "sni" to sni, "servername" to sni,
                        "uuid" to uuid, "reality_public_key" to realityPub,
                        "ip" to wgIp, "private_key" to wgPriv, "public_key" to wgPub
                    )
                    onGenerated(VpsYaml.build(proto, map))
                } catch (e: Exception) {
                    err = e.message ?: "表单参数有误"
                }
            },
            modifier = Modifier.fillMaxWidth(),
            contentPadding = CompactButtonPadding
        ) {
            SingleLineLabel("填入下方 YAML 编辑器")
        }
    }
}

@Composable
private fun LiveSpeedTelemetryCard(state: AppStateHolder) {
    val p = LocalSignalPalette.current
    val isAwg = state.modeStatus.mode == ProxyMode.AWG
    SignalCard {
        SectionHeader(
            title = "实时流量遥测",
            subtitle = if (isAwg) "数据源：内核 AWG 网卡实时计数" else "数据源：路由器实时流量"
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("下行速度", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                Text(
                    RouterApiParsers.formatRate(state.liveDownBps),
                    style = MaterialTheme.typography.titleLarge,
                    color = p.healthy,
                    fontWeight = FontWeight.Bold
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("上行速度", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                Text(
                    RouterApiParsers.formatRate(state.liveUpBps),
                    style = MaterialTheme.typography.titleLarge,
                    color = p.accent,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        SpeedSparkline(points = state.speedHistory)
    }
}

@Composable
private fun AddAwgProfileDialog(onDismiss: () -> Unit, onSave: (JSONObject) -> Unit) {
    val p = LocalSignalPalette.current
    var id by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var endpoint by remember { mutableStateOf("") }
    var pubKey by remember { mutableStateOf("") }
    var privKey by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var dns by remember { mutableStateOf("") }
    var mtu by remember { mutableStateOf("1280") }
    var jc by remember { mutableStateOf("") }
    var jmin by remember { mutableStateOf("") }
    var jmax by remember { mutableStateOf("") }
    var s1 by remember { mutableStateOf("") }
    var s2 by remember { mutableStateOf("") }
    var s3 by remember { mutableStateOf("") }
    var s4 by remember { mutableStateOf("") }
    var h1 by remember { mutableStateOf("") }
    var h2 by remember { mutableStateOf("") }
    var h3 by remember { mutableStateOf("") }
    var h4 by remember { mutableStateOf("") }
    var keepalive by remember { mutableStateOf("25") }
    var err by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.card,
        title = { Text("添加内核 AWG VPS", fontWeight = FontWeight.Bold, color = p.ink) },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.heightIn(max = 460.dp)) {
                item {
                    Text(
                        "参数获取指引：在自建 VPS 的 AmneziaWG 客户端配置文件（或 /etc/amnezia/amneziawg/awg0.conf）中查看对应项。",
                        style = MaterialTheme.typography.labelSmall,
                        color = p.inkMuted
                    )
                }
                item { OutlinedTextField(value = id, onValueChange = { id = it }, label = { Text("配置 ID (英文/数字，如 vps-1)") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
                item { OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("显示名称") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
                item { OutlinedTextField(value = endpoint, onValueChange = { endpoint = it }, label = { Text("Endpoint (IP:Port)") }, placeholder = { Text("例如 203.0.113.10:51820") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
                item { OutlinedTextField(value = pubKey, onValueChange = { pubKey = it }, label = { Text("服务端 PublicKey") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
                item { OutlinedTextField(value = privKey, onValueChange = { privKey = it }, label = { Text("客户端 PrivateKey (路由器 600 权限存储)") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth()) }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("本地 IP") }, placeholder = { Text("10.0.0.2/32") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = dns, onValueChange = { dns = it }, label = { Text("隧道 DNS") }, placeholder = { Text("10.0.0.1") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = mtu, onValueChange = { mtu = it }, label = { Text("MTU") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = keepalive, onValueChange = { keepalive = it }, label = { Text("Keepalive") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = jc, onValueChange = { jc = it }, label = { Text("Jc") }, placeholder = { Text("4") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = jmin, onValueChange = { jmin = it }, label = { Text("Jmin") }, placeholder = { Text("40") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = jmax, onValueChange = { jmax = it }, label = { Text("Jmax") }, placeholder = { Text("70") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = s1, onValueChange = { s1 = it }, label = { Text("S1") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = s2, onValueChange = { s2 = it }, label = { Text("S2") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = s3, onValueChange = { s3 = it }, label = { Text("S3") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = s4, onValueChange = { s4 = it }, label = { Text("S4") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = h1, onValueChange = { h1 = it }, label = { Text("H1") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = h2, onValueChange = { h2 = it }, label = { Text("H2") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = h3, onValueChange = { h3 = it }, label = { Text("H3") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = h4, onValueChange = { h4 = it }, label = { Text("H4") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                }
                if (err.isNotBlank()) item { Text(err, color = p.danger, style = MaterialTheme.typography.bodySmall) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, contentPadding = CompactButtonPadding) { SingleLineLabel("取消") }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (id.isBlank() || endpoint.isBlank() || pubKey.isBlank() || privKey.isBlank()) {
                        err = "ID、Endpoint、公钥和私钥均不能为空"
                        return@Button
                    }
                    val body = JSONObject().apply {
                        put("id", id.trim())
                        put("label", label.ifBlank { id.trim() })
                        put("endpoint", endpoint.trim())
                        put("public_key", pubKey.trim())
                        put("private_key", privKey.trim())
                        put("address", address.trim().ifBlank { "10.0.0.2/32" })
                        put("dns", dns.trim().ifBlank { "10.0.0.1" })
                        put("mtu", mtu.toIntOrNull() ?: 1280)
                        put("keepalive", keepalive.toIntOrNull() ?: 25)
                        put("jc", jc.toIntOrNull() ?: 4)
                        put("jmin", jmin.toIntOrNull() ?: 40)
                        put("jmax", jmax.toIntOrNull() ?: 70)
                        put("s1", s1.toIntOrNull() ?: 0)
                        put("s2", s2.toIntOrNull() ?: 0)
                        put("s3", s3.toIntOrNull() ?: 0)
                        put("s4", s4.toIntOrNull() ?: 0)
                        if (h1.isNotBlank()) put("h1", h1.trim())
                        if (h2.isNotBlank()) put("h2", h2.trim())
                        if (h3.isNotBlank()) put("h3", h3.trim())
                        if (h4.isNotBlank()) put("h4", h4.trim())
                    }
                    onSave(body)
                },
                contentPadding = CompactButtonPadding
            ) { SingleLineLabel("保存配置") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AirportEditorDialog(
    initial: AirportSource?,
    onDismiss: () -> Unit,
    onSave: (
        id: String,
        name: String,
        url: String,
        ua: String,
        intervalSec: Int,
        enabled: Boolean,
        aesKey: String,
        ageKey: String,
        clearAesKey: Boolean,
        clearAgeKey: Boolean
    ) -> Unit
) {
    val p = LocalSignalPalette.current
    val isEdit = initial != null
    val defaultUa = "ClashMeta/1.19.33; mihomo/1.19.33"

    var name by remember(initial?.id) { mutableStateOf(initial?.name ?: "") }
    var url by remember(initial?.id) { mutableStateOf("") }
    var ua by remember(initial?.id) { mutableStateOf(initial?.ua?.ifBlank { defaultUa } ?: defaultUa) }
    var intervalSec by remember(initial?.id) { mutableIntStateOf(initial?.updateInterval ?: 86400) }
    var customHoursText by remember(initial?.id) {
        val sec = initial?.updateInterval ?: 86400
        mutableStateOf(if (sec <= 0) "0" else ((sec + 3599) / 3600).toString())
    }
    var aesKey by remember(initial?.id) { mutableStateOf("") }
    var ageKey by remember(initial?.id) { mutableStateOf("") }
    var clearAes by remember(initial?.id) { mutableStateOf(false) }
    var clearAge by remember(initial?.id) { mutableStateOf(false) }
    var showSecrets by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }

    val uaPresets = remember {
        listOf(
            "ClashMeta/1.19.33; mihomo/1.19.33" to "ClashMeta/Mihomo (默认)",
            "clash-verge/v2.4.5" to "Clash Verge",
            "ClashforWindows/0.20.39" to "Clash for Windows"
        )
    }
    val intervalPresets = remember {
        listOf(
            21600 to "6h",
            43200 to "12h",
            86400 to "1d (默认)",
            259200 to "3d",
            604800 to "7d",
            0 to "仅手动"
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.card,
        title = {
            Text(
                if (isEdit) "编辑机场订阅源" else "添加机场订阅源",
                fontWeight = FontWeight.Bold,
                color = p.ink
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 470.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("机场名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(if (isEdit) "订阅链接（留空保留原链接）" else "订阅链接 (https://...)") },
                    placeholder = {
                        Text(if (isEdit) "当前：${initial?.urlMasked.orEmpty()}" else "https://example.com/sub?...")
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = ua,
                    onValueChange = { ua = it },
                    label = { Text("User-Agent") },
                    placeholder = { Text(defaultUa) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    uaPresets.forEach { (presetVal, presetLabel) ->
                        FilterChip(
                            selected = ua.trim() == presetVal,
                            onClick = { ua = presetVal },
                            label = { SingleLineLabel(presetLabel, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                HorizontalDivider(color = p.hairline, modifier = Modifier.padding(vertical = 2.dp))
                Text("自动更新时间间隔（默认 1d）", style = MaterialTheme.typography.labelMedium, color = p.accent)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    intervalPresets.forEach { (sec, label) ->
                        FilterChip(
                            selected = intervalSec == sec,
                            onClick = {
                                intervalSec = sec
                                customHoursText = if (sec == 0) "0" else (sec / 3600).toString()
                            },
                            label = { SingleLineLabel(label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                OutlinedTextField(
                    value = customHoursText,
                    onValueChange = { v ->
                        val cleaned = v.filter { it.isDigit() }.take(4)
                        customHoursText = cleaned
                        val hrs = cleaned.toIntOrNull()
                        if (hrs != null) {
                            intervalSec = (hrs * 3600).coerceIn(0, 2592000)
                        }
                    },
                    label = { Text("自定义间隔（小时，24 = 1d，0 = 仅手动）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider(color = p.hairline, modifier = Modifier.padding(vertical = 2.dp))
                Text("加密订阅解密（可选，路由器 600 权限保存）", style = MaterialTheme.typography.labelMedium, color = p.accent)
                OutlinedTextField(
                    value = aesKey,
                    onValueChange = {
                        aesKey = it
                        if (it.isNotBlank()) clearAes = false
                    },
                    label = { Text("AES 解密密码 (可选)") },
                    placeholder = {
                        Text(if (initial?.hasAesKey == true) "已保存 AES 密码，留空保持不变" else "留空表示未启用 AES 加密")
                    },
                    visualTransformation = if (showSecrets) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (initial?.hasAesKey == true) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { clearAes = !clearAes }) {
                        Checkbox(checked = clearAes, onCheckedChange = { clearAes = it })
                        Text("清除已保存的 AES 解密密码", style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
                    }
                }
                OutlinedTextField(
                    value = ageKey,
                    onValueChange = {
                        ageKey = it
                        if (it.isNotBlank()) clearAge = false
                    },
                    label = { Text("AGE 解密密钥 (可选)") },
                    placeholder = {
                        Text(if (initial?.hasAgeKey == true) "已保存 AGE 密钥，留空保持不变" else "AGE-SECRET-KEY-1...")
                    },
                    visualTransformation = if (showSecrets) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (initial?.hasAgeKey == true) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { clearAge = !clearAge }) {
                        Checkbox(checked = clearAge, onCheckedChange = { clearAge = it })
                        Text("清除已保存的 AGE 解密密钥", style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { showSecrets = !showSecrets }) {
                    Checkbox(checked = showSecrets, onCheckedChange = { showSecrets = it })
                    Text("显示解密密钥明文", style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
                }
                Text(
                    "说明：AGE 密钥由路由器内置 Mihomo 原生解密（自动附带 X-Age-Public-Key）；AES 订阅解密需路由器安装 openssl-util。密钥仅存于路由器本地 (600)，列表绝不回传明文。",
                    style = MaterialTheme.typography.labelSmall,
                    color = p.inkFaint
                )
                if (err.isNotBlank()) Text(err, color = p.danger, style = MaterialTheme.typography.bodySmall)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, contentPadding = CompactButtonPadding) { SingleLineLabel("取消") }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmedUrl = url.trim()
                    if (name.isBlank()) {
                        err = "请填写机场名称"
                        return@Button
                    }
                    if (!isEdit && !trimmedUrl.startsWith("http://") && !trimmedUrl.startsWith("https://")) {
                        err = "请填写有效的 http:// 或 https:// 订阅地址"
                        return@Button
                    }
                    if (isEdit && trimmedUrl.isNotBlank() && !trimmedUrl.startsWith("http://") && !trimmedUrl.startsWith("https://")) {
                        err = "新的订阅地址必须以 http:// 或 https:// 开头"
                        return@Button
                    }
                    onSave(
                        initial?.id ?: "",
                        name.trim(),
                        trimmedUrl,
                        ua.trim().ifBlank { defaultUa },
                        intervalSec.coerceIn(0, 2592000),
                        initial?.enabled ?: true,
                        aesKey.trim(),
                        ageKey.trim(),
                        clearAes,
                        clearAge
                    )
                },
                contentPadding = CompactButtonPadding
            ) { SingleLineLabel("保存") }
        }
    )
}

// =========================================================================
// TAB 3: 工具 (ipleak, WebRTC/STUN/Purity/Sites, Ping Probe, ACL & Guard Lists)
// =========================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StyleAToolsTab(state: AppStateHolder) {
    val p = LocalSignalPalette.current
    val activity = LocalContext.current as? Activity
    val clipboard = LocalClipboardManager.current
    var ipLeakQuery by remember { mutableStateOf("") }
    var ipLeakFamily by remember { mutableStateOf("auto") }
    var probeTarget by remember { mutableStateOf("1.1.1.1") }
    var showAclDialog by remember { mutableStateOf(false) }
    var showGuardListDialog by remember { mutableStateOf(false) }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(p.sectionGap),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        // 1. Keyless ipleak.net IP / Domain / DNS Diagnostics
        item {
            SignalCard {
                SectionHeader(
                    title = "ipleak.net 出口与 DNS 泄漏诊断",
                    subtitle = "免密钥 · 固定 40 位 Session，每次 DNS 检测使用新 Label"
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    listOf("auto" to "自动", "ipv4" to "IPv4", "ipv6" to "IPv6").forEach { (k, label) ->
                        FilterChip(
                            selected = ipLeakFamily == k,
                            onClick = { ipLeakFamily = k },
                            label = { SingleLineLabel(label) }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = ipLeakQuery,
                    onValueChange = { ipLeakQuery = it },
                    label = { Text("留空查当前出口，或输入指定 IP / 域名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { state.queryIpLeak(ipLeakFamily, ipLeakQuery) },
                        enabled = !state.ipLeakBusy,
                        modifier = Modifier.weight(1f),
                        contentPadding = CompactButtonPadding
                    ) {
                        SingleLineLabel("检测出口/IP")
                    }
                    FilledTonalButton(
                        onClick = { state.detectIpLeakDns() },
                        enabled = !state.ipLeakBusy,
                        modifier = Modifier.weight(1f),
                        contentPadding = CompactButtonPadding
                    ) {
                        SingleLineLabel("DNS 泄漏检测")
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Session: ${state.ipLeakSession.take(12)}…", style = MaterialTheme.typography.labelSmall, color = p.inkFaint)
                    Row {
                        TextButton(onClick = { clipboard.setText(AnnotatedString(state.ipLeakSession)) }, contentPadding = TightButtonPadding) { SingleLineLabel("复制") }
                        TextButton(onClick = { state.resetIpLeakSession() }, contentPadding = TightButtonPadding) { SingleLineLabel("重置") }
                    }
                }
                if (state.ipLeakResult.isNotBlank()) {
                    HorizontalDivider(color = p.hairline, modifier = Modifier.padding(vertical = 6.dp))
                    Text(state.ipLeakResult, style = MaterialTheme.typography.labelSmall, color = p.ink)
                }
                if (state.ipLeakDnsResult.isNotBlank()) {
                    HorizontalDivider(color = p.hairline, modifier = Modifier.padding(vertical = 6.dp))
                    Text(state.ipLeakDnsResult, style = MaterialTheme.typography.labelSmall, color = p.accent)
                }
            }
        }

        // 2. WebRTC / STUN / IP Purity / Multi-Site Probe
        item {
            SignalCard {
                SectionHeader(
                    title = "综合泄漏与连通性探测",
                    subtitle = "WebRTC ICE · STUN UDP · 11 源 IP 纯净度 · 站点可达性",
                    trailing = {
                        Button(
                            onClick = { state.runFullDiagnostics(activity) },
                            enabled = !state.diagBusy,
                            contentPadding = CompactButtonPadding
                        ) {
                            SingleLineLabel(if (state.diagBusy) "检测中…" else "一键检测")
                        }
                    }
                )
                MetricKvRow("WebRTC 候选", state.webRtcResult)
                MetricKvRow("STUN 映射", state.stunResult)
                if (state.siteResults.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    state.siteResults.forEach { s ->
                        val ok = s.code in 200..399
                        MetricKvRow(s.name, if (ok) "HTTP ${s.code} · ${s.ms} ms" else (s.error ?: "失败"), if (ok) p.healthy else p.danger)
                    }
                }
                if (state.purityResults.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    HorizontalDivider(color = p.hairline)
                    Spacer(Modifier.height(6.dp))
                    val hits = state.purityResults.count { it.bad }
                    Text("IP 纯净度 (${state.purityResults.size} 源 · 告警 $hits 项)", style = MaterialTheme.typography.labelMedium, color = if (hits == 0) p.healthy else p.warning)
                    state.purityResults.take(8).forEach { src ->
                        MetricKvRow(src.name, "${src.status} ${src.detail}".trim(), if (src.bad) p.danger else p.inkMuted)
                    }
                }
            }
        }

        // 3. Router-side Latency & Loss Probe
        item {
            SignalCard {
                SectionHeader("路由器链路延迟 / 丢包探测", "真实 ICMP 5 包探测，超时如实报错不造假")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = probeTarget,
                        onValueChange = { probeTarget = it },
                        label = { Text("目标 IP/域名") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { state.runRouterSpeedProbe(probeTarget) },
                        contentPadding = CompactButtonPadding
                    ) { SingleLineLabel("探测") }
                }
                state.speedProbeResult?.let { r ->
                    Spacer(Modifier.height(8.dp))
                    MetricKvRow("目标", r.target)
                    MetricKvRow("丢包率 / 均值", "${r.lossPct}% · ${r.avgMs.ifBlank { "—" }} ms", if (r.lossPct == 0) p.healthy else p.warning)
                }
            }
        }

        // 4. Device Access Control & LeakGuard Lists
        item {
            SignalCard {
                SectionHeader("设备分流与守卫名单", "管理 OpenClash 黑白名单与 LeakGuard 允许/阻断名单")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { state.loadAclAndGuardLists(); showAclDialog = true },
                        modifier = Modifier.weight(1f),
                        contentPadding = CompactButtonPadding
                    ) {
                        SingleLineLabel("OpenClash ACL")
                    }
                    OutlinedButton(
                        onClick = { state.loadAclAndGuardLists(); showGuardListDialog = true },
                        modifier = Modifier.weight(1f),
                        contentPadding = CompactButtonPadding
                    ) {
                        SingleLineLabel("LeakGuard 名单")
                    }
                }
            }
        }
    }

    if (showAclDialog) {
        AclEditorDialog(state = state, onDismiss = { showAclDialog = false })
    }
    if (showGuardListDialog) {
        GuardListEditorDialog(state = state, onDismiss = { showGuardListDialog = false })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AclEditorDialog(state: AppStateHolder, onDismiss: () -> Unit) {
    val p = LocalSignalPalette.current
    val acl = state.aclState
    var mode by remember(acl) { mutableStateOf(acl?.mode ?: "black") }
    var selected by remember(acl, mode) {
        mutableStateOf(if (mode == "white") acl?.whiteIps.orEmpty() else acl?.blackIps.orEmpty())
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.card,
        title = { Text("OpenClash 设备分流 (ACL)", fontWeight = FontWeight.Bold, color = p.ink) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    FilterChip(selected = mode == "black", onClick = { mode = "black" }, label = { SingleLineLabel("黑名单(直连)") })
                    FilterChip(selected = mode == "white", onClick = { mode = "white" }, label = { SingleLineLabel("白名单(仅代理)") })
                }
                val leases = acl?.leases.orEmpty()
                if (acl == null) {
                    Text("正在从路由器读取设备列表…", color = p.inkMuted)
                } else if (leases.isEmpty()) {
                    Text("暂无 DHCP 租约设备", color = p.inkMuted)
                } else {
                    leases.forEach { l ->
                        val checked = l.ip in selected
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable {
                                selected = if (checked) selected - l.ip else selected + l.ip
                            }
                        ) {
                            Checkbox(checked = checked, onCheckedChange = {
                                selected = if (checked) selected - l.ip else selected + l.ip
                            })
                            Column {
                                Text("${l.ip}  ${l.host}", style = MaterialTheme.typography.bodySmall, color = p.ink)
                                Text(l.mac, style = MaterialTheme.typography.labelSmall, color = p.inkFaint)
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, contentPadding = CompactButtonPadding) { SingleLineLabel("取消") }
        },
        confirmButton = {
            Button(
                enabled = acl != null,
                onClick = {
                    val black = if (mode == "black") selected else acl?.blackIps.orEmpty()
                    val white = if (mode == "white") selected else acl?.whiteIps.orEmpty()
                    state.saveAcl(mode, black, white)
                    onDismiss()
                },
                contentPadding = CompactButtonPadding
            ) { SingleLineLabel("保存") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GuardListEditorDialog(state: AppStateHolder, onDismiss: () -> Unit) {
    val p = LocalSignalPalette.current
    val gl = state.guardListState
    var tab by remember { mutableStateOf("allow") }
    var allowIps by remember(gl) { mutableStateOf(gl?.allowIps.orEmpty()) }
    var blockIps by remember(gl) { mutableStateOf(gl?.blockIps.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.card,
        title = { Text("LeakGuard 设备名单", fontWeight = FontWeight.Bold, color = p.ink) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    FilterChip(selected = tab == "allow", onClick = { tab = "allow" }, label = { SingleLineLabel("允许名单 (${allowIps.size})") })
                    FilterChip(selected = tab == "block", onClick = { tab = "block" }, label = { SingleLineLabel("阻断名单 (${blockIps.size})") })
                }
                val leases = gl?.leases.orEmpty()
                if (gl == null) {
                    Text("正在从路由器读取设备列表…", color = p.inkMuted)
                } else if (leases.isEmpty()) {
                    Text("暂无 DHCP 租约设备", color = p.inkMuted)
                } else {
                    leases.forEach { l ->
                        val current = if (tab == "allow") allowIps else blockIps
                        val checked = l.ip in current
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable {
                                if (tab == "allow") allowIps = if (checked) allowIps - l.ip else allowIps + l.ip
                                else blockIps = if (checked) blockIps - l.ip else blockIps + l.ip
                            }
                        ) {
                            Checkbox(checked = checked, onCheckedChange = {
                                if (tab == "allow") allowIps = if (checked) allowIps - l.ip else allowIps + l.ip
                                else blockIps = if (checked) blockIps - l.ip else blockIps + l.ip
                            })
                            Column {
                                Text("${l.ip}  ${l.host}", style = MaterialTheme.typography.bodySmall, color = p.ink)
                                Text(l.mac, style = MaterialTheme.typography.labelSmall, color = p.inkFaint)
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, contentPadding = CompactButtonPadding) { SingleLineLabel("取消") }
        },
        confirmButton = {
            Button(
                enabled = gl != null,
                onClick = {
                    state.saveGuardList(allowIps, blockIps)
                    onDismiss()
                },
                contentPadding = CompactButtonPadding
            ) { SingleLineLabel("保存") }
        }
    )
}
