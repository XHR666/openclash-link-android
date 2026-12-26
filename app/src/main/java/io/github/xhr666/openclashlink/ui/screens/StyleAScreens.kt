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
    LaunchedEffect(ms.openclashUp, ms.tunUp) {
        if (ms.openclashUp) useTunForOpenClash = ms.tunUp
    }
    var pendingSwitch by remember { mutableStateOf<PendingModeSwitch?>(null) }
    var pendingTransport by remember { mutableStateOf<AwgTransport?>(null) }
    var confirmRollback by remember { mutableStateOf(false) }
    var notifDeniedHint by remember { mutableStateOf(false) }
    var statusHelp by remember { mutableStateOf<StatusHelpInfo?>(null) }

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
            ProxyMode.AWG -> "将停止 OpenClash 并启动内核 AmneziaWG 隧道，局域网可能短暂中断 10–20 秒；若校验失败将自动断开非白名单外网防泄漏并弹窗询问是否回滚。"
            ProxyMode.HY2 -> if (ms.mode == ProxyMode.AIRPORT && (runMode == "tun") == ms.tunUp) {
                "同内核热切到 VPS-Select（纯 Hysteria2），基本无断网；若校验失败将自动断开非白名单外网并询问是否回滚。"
            } else {
                "将切换到 OpenClash 纯 Hysteria2 (${if (runMode == "tun") "TUN 兼容" else "增强 Fake-IP"})，局域网可能短暂中断 15–25 秒；若校验失败将自动断开非白名单外网防泄漏并弹窗询问是否回滚。"
            }
            ProxyMode.AIRPORT -> if (ms.mode == ProxyMode.HY2 && (runMode == "tun") == ms.tunUp) {
                "同内核热切到 Airport-Select（机场节点），基本无断网；若校验失败将自动断开非白名单外网并询问是否回滚。"
            } else {
                "将切换到 OpenClash 机场订阅 (${if (runMode == "tun") "TUN 兼容" else "增强 Fake-IP"})，局域网可能短暂中断 15–25 秒；若校验失败将自动断开非白名单外网防泄漏并弹窗询问是否回滚。"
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
        if (state.updateState.hasUpdate || state.companionOutdated) {
            item(key = "notices_banner") {
                SignalCard(
                    highlightBorder = (if (state.updateState.hasUpdate) p.accent else p.warning).copy(alpha = 0.55f),
                    onClick = { state.showSettingsScreen = true }
                ) {
                    val msg = buildString {
                        if (state.updateState.hasUpdate) append("发现新版本 ${state.updateState.latest?.tagName.orEmpty()}")
                        if (state.updateState.hasUpdate && state.companionOutdated) append(" · ")
                        if (state.companionOutdated) append("路由器配套脚本建议更新")
                    }
                    SectionHeader(
                        title = msg,
                        subtitle = "点击前往设置查看详情",
                        trailing = { StatusPill("去处理", if (state.updateState.hasUpdate) p.accent else p.warning) }
                    )
                }
            }
        }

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
                    val lgBadgeText = when {
                        lg.blocked && lg.manualBlock -> "已手动阻断"
                        lg.blocked -> "保护性断网"
                        else -> lg.leakState.ifBlank { "运行中" }
                    }
                    val lgBadgeTone = when {
                        lg.blocked -> p.danger
                        lg.leakState == "OK" || lg.leakState == "ALLOWED" -> p.healthy
                        lg.leakState == "DIRECT" -> p.warning
                        else -> p.danger
                    }
                    StatusPill(
                        text = lgBadgeText,
                        tone = lgBadgeTone,
                        pulsing = !lg.blocked && lg.leakState == "OK",
                        onClick = {
                            statusHelp = when {
                                lg.blocked -> StatusHelpInfo(
                                    title = if (lg.manualBlock) "当前处于手动全网阻断状态" else "当前处于切换失败保护断网状态",
                                    badgeText = lgBadgeText,
                                    tone = p.danger,
                                    summary = "路由器已启用 nftables inet leakguard 阻断规则，除 allow_ips 白名单外的所有局域网终端已禁止外网转发与路由器外部 53 端口查询。",
                                    riskOrDownside = "影响：非白名单设备当前无法上网（路由器控制端 :8081 与 SSH 仍保持可达）。",
                                    howToFix = "确认网络模式已恢复安全后，点击下方「解除阻断」或先执行「回滚」恢复原模式；也可把常用管理机加入 allow_ips 白名单。",
                                    primaryActionLabel = "解除阻断",
                                    onPrimaryAction = { state.unblockTraffic() }
                                )
                                lg.leakState == "AWG_DOWN" -> StatusHelpInfo(
                                    title = "内核 AWG 隧道握手超时或中断 (AWG_DOWN)",
                                    badgeText = "AWG_DOWN",
                                    tone = p.danger,
                                    summary = "AWG 网卡最近握手时间超过 300 秒或尚未建立握手，导致经隧道转发的 DNS（如 10.0.0.1）与外网访问超时。",
                                    riskOrDownside = "坏处：局域网所有走 AWG 的设备会显示无法上网或 DNS 超时；LeakGuard 仅告警不会擅自断网。",
                                    howToFix = "1) 检查上级宽带是否正常；2) 点击下方「立即重新检测」或前往「OpenWrt 全管理 → 运维」重启 awg-router；3) 晚高峰 UDP 丢包严重时可在上方切换到 FEC 传输层。",
                                    primaryActionLabel = "立即重新检测",
                                    onPrimaryAction = { state.runLeakCheckNow() }
                                )
                                lg.leakState == "LEAK" || lg.leakState == "MISMATCH" -> StatusHelpInfo(
                                    title = "出口 IP 与 DNS 归属地不一致 (${lg.leakState})",
                                    badgeText = lg.leakState,
                                    tone = p.danger,
                                    summary = "实时探测发现当前出口 (${lg.egressLoc.ifBlank { "未知" }}) 与 DNS 解析器 (${lg.dnsGeo.ifBlank { "未知" }}) 地区不匹配，或出口暴露为国内/探测超时。",
                                    riskOrDownside = "坏处：可能造成流媒体/账号风控（如 Meta/Google 地区漂移）、DNS 污染或隐私暴露。当前为只读模式，不会自动断网。",
                                    howToFix = "1) 先点「立即检测」排除晚高峰单次超时；2) 确认「DNS 53 重定向」已开启；3) 若确认存在真实泄漏，可手动触发「手动阻断」并排查节点或回滚模式。",
                                    primaryActionLabel = "立即重新检测",
                                    onPrimaryAction = { state.runLeakCheckNow() }
                                )
                                lg.leakState == "DIRECT" || ms.mode == ProxyMode.DIRECT -> StatusHelpInfo(
                                    title = "当前处于直连模式 (DIRECT)",
                                    badgeText = "DIRECT",
                                    tone = p.warning,
                                    summary = "路由器已关闭全部代理隧道，所有局域网设备直接通过上级宽带出口与运营商 DNS 上网。",
                                    riskOrDownside = "坏处：所有设备将暴露真实宽带 IP 与运营商 DNS，境外服务不可达。",
                                    howToFix = "调试完毕后，在下方「协议与出口切换」切回「内核 AWG」或「纯 Hy2 / 机场模式」。"
                                )
                                else -> StatusHelpInfo(
                                    title = "代理与 DNS 健康状态正常 (${lg.leakState.ifBlank { "OK" }})",
                                    badgeText = lgBadgeText,
                                    tone = p.healthy,
                                    summary = "当前出口 IP (${lg.egressIp.ifBlank { "—" }} ${lg.egressLoc}) 与 DNS 解析器 (${lg.dnsIp.ifBlank { "—" }} ${lg.dnsGeo}) 一致且链路正常。",
                                    riskOrDownside = "无异常风险。LeakGuard 每 ${state.lgConfig.checkInterval} 秒执行只读监测。",
                                    howToFix = "无需处理；如需随时复检可点击下方「立即检测」。",
                                    primaryActionLabel = "立即检测",
                                    onPrimaryAction = { state.runLeakCheckNow() }
                                )
                            }
                        }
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
                    Spacer(Modifier.height(6.dp))
                    AwgTransportQuickRow(
                        current = ms.awgTransport,
                        status = state.awgTransportStatus,
                        compact = true,
                        onSelect = { target ->
                            if (target != ms.awgTransport) pendingTransport = target
                        }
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
                        tone = if (ms.dnsHijackActive) p.healthy else p.warning,
                        onClick = {
                            statusHelp = if (ms.dnsHijackActive) {
                                StatusHelpInfo(
                                    title = "DNS 53 强制重定向正常",
                                    badgeText = "防护已生效",
                                    tone = p.healthy,
                                    summary = "路由器防火墙 (fw4 dstnat_lan / dnsmasq) 已强制接管局域网内所有发往外部 UDP/TCP 53 端口的 DNS 查询并重定向至路由器本机。",
                                    riskOrDownside = "几乎无负面影响；唯一注意点是若局域网某设备特意手动指定了其他明文 53 端口 DNS，也会统一由路由器代为解析。",
                                    howToFix = "当前状态正常，无需修改。"
                                )
                            } else {
                                StatusHelpInfo(
                                    title = "DNS 53 未劫持（存在旁路风险）",
                                    badgeText = "建议开启",
                                    tone = p.warning,
                                    summary = "路由器防火墙未检测到有效的 LAN 53 端口重定向规则（检查链：fw4 dstnat_lan / dstnat / table inet dnsmasq）。",
                                    riskOrDownside = "坏处：硬编码 223.5.5.5、114.114.114.114 或 8.8.8.8 等明文 DNS 的手机 App / 智能设备会绕过路由器上游 DNS，造成 DNS 泄漏、域名解析地区与出口 IP 不符（如 Meta/Google 归属地异常）或污染。",
                                    howToFix = "点击下方「立即开启 DNS 53 劫持」即可自动添加 OCLink-LAN-DNS-Redirect 规则并重载防火墙（不会断连管理口）；开启后若有硬编码外部明文 DNS 的设备将统一走路由器安全上游。",
                                    primaryActionLabel = "开启 DNS 53 劫持",
                                    onPrimaryAction = { state.enableDnsHijack() }
                                )
                            }
                        }
                    )
                    if (!lg.dnsProbeOk && ms.mode != ProxyMode.DIRECT && lg.ts > 0L) {
                        StatusPill(
                            text = "DNS 探针未就绪",
                            tone = p.warning,
                            onClick = {
                                statusHelp = StatusHelpInfo(
                                    title = "路由器 DNS 防泄漏探针未返回结果",
                                    badgeText = "DNS 探针未就绪",
                                    tone = p.warning,
                                    summary = "LeakGuard 未能从上游 DNS 获取 TXT 归属地响应（可能缺少 bind-dig / nslookup，或当前上游 DNS 超时）。",
                                    riskOrDownside = "坏处：在探针不可用期间，仅能校验出口 IP 而无法验证 DNS 是否存在地区漂移或泄漏。",
                                    howToFix = "1) 建议在 OpenWrt 安装 bind-dig（opkg install bind-dig 或 apk add bind-dig）；2) 点击下方「立即重新检测」排查上游 DNS 是否超时。",
                                    primaryActionLabel = "立即重新检测",
                                    onPrimaryAction = { state.runLeakCheckNow() }
                                )
                            }
                        )
                    }
                    val bypassCn = ms.chinaIpRoute != "0" && ms.chinaIpRoute.isNotBlank()
                    StatusPill(
                        text = if (!bypassCn) "全规则代理" else "已绕过中国大陆 IP",
                        tone = if (!bypassCn) p.accent else p.warning,
                        onClick = {
                            statusHelp = if (!bypassCn) {
                                StatusHelpInfo(
                                    title = "全规则代理模式（未绕过大陆 IP）",
                                    badgeText = "全规则代理",
                                    tone = p.accent,
                                    summary = "OpenClash 的 china_ip_route 处于关闭状态，所有目标 IP 均按配置规则或 AWG 隧道转发。",
                                    riskOrDownside = "注意点：国内游戏/应用流量也会按隧道或规则路径走（延迟取决于规则与当前模式），但能避免纯 IP 绕过导致的位置/归属地泄漏。",
                                    howToFix = "如仅在 OpenClash 模式下希望国内 IP 直连，可进入「内核与底层配置 → OpenClash」开启 china_ip_route。",
                                    primaryActionLabel = "前往内核配置",
                                    onPrimaryAction = { state.openKernelConfig() }
                                )
                            } else {
                                StatusHelpInfo(
                                    title = "已开启绕过中国大陆 IP",
                                    badgeText = "china_ip_route=开启",
                                    tone = p.warning,
                                    summary = "OpenClash 配置启用了 china_ip_route，命中大陆 IP 段的流量将直接走本地宽带 WAN 出口，不经过代理。",
                                    riskOrDownside = "坏处：在 OpenClash 模式下，访问国内域名或含国内 CDN 的海外 App（如 Meta 系部分请求）可能暴露真实宽带归属地；在纯内核 AWG 模式下该项不生效。",
                                    howToFix = "若希望彻底避免大陆 IP 旁路直连，请点击下方进入「内核与底层配置 → OpenClash」关闭「绕过中国大陆 IP」。",
                                    primaryActionLabel = "前往内核配置",
                                    onPrimaryAction = { state.openKernelConfig() }
                                )
                            }
                        }
                    )
                }
                Text(
                    "点击上方任意状态标签，可查看详细原因、影响（坏处）与一键修复建议",
                    style = MaterialTheme.typography.labelSmall,
                    color = p.inkFaint,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }

        // 2. 4-Way Protocol & Exit Switcher Card (ALL switches require confirmation!)
        item {
            SignalCard {
                SectionHeader(
                    title = "协议与出口切换",
                    subtitle = "重要切换均需二次确认，自动备份并回读校验；失败时自动断网防泄漏并询问是否回滚",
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
                val allowCnt = state.guardListState?.allowIps?.size ?: 0
                val blockCnt = state.guardListState?.blockIps?.size ?: 0
                OutlinedButton(
                    contentPadding = CompactButtonPadding,
                    onClick = { state.openGuardListDialog() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SingleLineLabel("设备名单 (白 $allowCnt / 阻 $blockCnt)")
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

    pendingTransport?.let { target ->
        TwoStepConfirmDialog(
            title = "切换 AWG 传输层：${ms.awgTransport.shortLabel} → ${target.shortLabel}",
            body = awgTransportSwitchBody(target),
            confirmLabel = "确认切换",
            checkboxLabel = "我已了解将重启 AWG 隧道并验证握手",
            danger = false,
            onDismiss = { pendingTransport = null },
            onConfirm = {
                pendingTransport = null
                state.switchAwgTransport(target)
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

    statusHelp?.let { info ->
        StatusDetailSheet(info = info, onDismiss = { statusHelp = null })
    }
}

/**
 * Smoothly slewed 1-second local AWG handshake ticker.
 * Spreads small polling/clock drift (±1..15s) gradually across ticks instead of jumping
 * seconds; snaps immediately only on initial load, very large drift, or a fresh handshake.
 */
@Composable
private fun AwgHandshakeTickerRow(
    label: String,
    baseAgeSec: Int,
    syncedAtElapsedMs: Long
) {
    val p = LocalSignalPalette.current
    var displayAge by remember { mutableIntStateOf(baseAgeSec) }
    val latestBase by rememberUpdatedState(baseAgeSec)
    val latestSyncMs by rememberUpdatedState(syncedAtElapsedMs)

    LaunchedEffect(baseAgeSec, syncedAtElapsedMs) {
        if (baseAgeSec < 0) {
            displayAge = -1
            return@LaunchedEffect
        }
        if (displayAge < 0 || baseAgeSec <= 3 && displayAge > 8) {
            displayAge = baseAgeSec
        } else if (kotlin.math.abs(baseAgeSec - displayAge) > 20) {
            displayAge = baseAgeSec
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            val base = latestBase
            val sync = latestSyncMs
            if (base < 0) {
                displayAge = -1
                delay(1_000L)
                continue
            }
            val elapsedSinceSync = if (sync > 0L) {
                ((SystemClock.elapsedRealtime() - sync) / 1000L).toInt().coerceAtLeast(0)
            } else 0
            val targetAge = base + elapsedSinceSync
            val drift = targetAge - displayAge
            val sleepMs = when {
                drift >= 3 -> 720L
                drift in 1..2 -> 840L
                drift in -2..-1 -> 1_180L
                drift <= -3 -> 1_320L
                else -> 1_000L
            }
            delay(sleepMs)
            // Keep monotonic +1s ticks unless a real fresh handshake or significant backward drift occurred
            if (drift <= -5 || (targetAge <= 3 && displayAge > 8)) {
                displayAge = targetAge
            } else {
                displayAge += 1
            }
        }
    }

    val hsText = if (displayAge >= 0) "${displayAge} 秒前握手" else "未握手"
    val tone = if (displayAge in 0..180) p.healthy else p.warning
    MetricKvRow(label, hsText, tone)
}

private fun awgTransportSwitchBody(target: AwgTransport): String = when (target) {
    AwgTransport.DIRECT ->
        "恢复原生内核 AWG 直连，关闭 UDPspeeder/udp2raw（0 流量放大、最低 CPU、最强原生混淆）。若 AWG 正在运行将重启隧道并验证握手，失败自动回滚。"
    AwgTransport.FEC ->
        "启用 UDPspeeder FEC（默认 mode 0，20:10），显著抗晚高峰丢包、保留 MTU 1280 和端到端 TCP RTT。约增加 1.52× 下行流量及 ~28% 单核 CPU。切换后自动验握手，失败自动回滚。"
    AwgTransport.FEC_FAKETCP ->
        "启用 UDPspeeder + udp2raw FakeTCP（AES-128-CBC + HMAC-SHA1），隐藏 UDP 与 FEC 特征以抗 UDP 限速。约占用 ~72% 单核 CPU。切换后自动验握手，失败自动回滚。"
}

@Composable
private fun AwgTransportQuickRow(
    current: AwgTransport,
    status: AwgTransportStatus,
    compact: Boolean,
    onSelect: (AwgTransport) -> Unit
) {
    val p = LocalSignalPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(p.cardElevated)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        AwgTransport.entries.forEach { tr ->
            val selected = current == tr
            val available = when (tr) {
                AwgTransport.DIRECT -> true
                AwgTransport.FEC -> status.fecAvailable
                AwgTransport.FEC_FAKETCP -> status.faketcpAvailable
            }
            val bg = if (selected) p.awgTint.copy(alpha = if (p.isDark) 0.24f else 0.16f) else Color.Transparent
            val border = if (selected) p.awgTint else Color.Transparent
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(9.dp))
                    .background(bg)
                    .border(if (selected) 1.dp else 0.dp, border, RoundedCornerShape(9.dp))
                    .clickable(enabled = !selected) { onSelect(tr) }
                    .padding(vertical = if (compact) 7.dp else 9.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                SingleLineLabel(
                    text = if (!available && !selected) "${tr.shortLabel}*" else tr.shortLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = when {
                        selected -> p.awgTint
                        !available -> p.inkFaint
                        else -> p.inkMuted
                    },
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                )
            }
        }
    }
    if (!compact && (!status.fecAvailable || !status.faketcpAvailable)) {
        Spacer(Modifier.height(4.dp))
        Text(
            "带 * 项表示路由器尚未安装对应组件（speederv2 / udp2raw / nft）",
            style = MaterialTheme.typography.labelSmall,
            color = p.inkFaint
        )
    }
}

@Composable
private fun AwgTransportEditorDialog(
    initial: AwgTransportStatus,
    onDismiss: () -> Unit,
    onSave: (AwgTransport, JSONObject) -> Unit
) {
    val p = LocalSignalPalette.current
    var target by remember(initial.transport) { mutableStateOf(initial.transport) }
    var fecServer by remember(initial.fecServer) { mutableStateOf(initial.fecServer) }
    var rawServer by remember(initial.rawServer) { mutableStateOf(initial.rawServer) }
    var fecMode by remember(initial.fecMode) { mutableStateOf(initial.fecMode.toString()) }
    var fecParam by remember(initial.fecParam) { mutableStateOf(initial.fecParam.ifBlank { "20:10" }) }
    var fecTimeout by remember(initial.fecTimeout) { mutableStateOf(initial.fecTimeout.toString()) }
    var fecInterval by remember(initial.fecInterval) { mutableStateOf(initial.fecInterval) }
    var fecMtu by remember(initial.fecMtu) { mutableStateOf(if (initial.fecMtu > 0) initial.fecMtu.toString() else "0") }
    var fecSockBuf by remember(initial.fecSockBuf) { mutableStateOf(initial.fecSockBuf.toString()) }
    var sharedKey by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }

    SignalBottomSheet(
        title = "配置 AWG 抗丢包传输层",
        onDismiss = onDismiss,
        footer = {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f), contentPadding = CompactButtonPadding) {
                    SingleLineLabel("取消")
                }
                Button(
                    modifier = Modifier.weight(1.3f),
                    onClick = {
                        val m = fecMode.toIntOrNull()
                        if (m != 0 && m != 1) {
                            err = "FEC 模式仅支持 0 或 1"
                            return@Button
                        }
                        val t = fecTimeout.toIntOrNull()
                        if (t == null || t !in 0..100) {
                            err = "FEC 超时须在 0–100 ms 之间"
                            return@Button
                        }
                        if (fecParam.isBlank()) {
                            err = "请填写 FEC 参数（如 20:10）"
                            return@Button
                        }
                        if (target == AwgTransport.FEC && fecServer.isBlank()) {
                            err = "启用 FEC 前请填写 FEC 服务端地址"
                            return@Button
                        }
                        if (target == AwgTransport.FEC_FAKETCP && rawServer.isBlank()) {
                            err = "启用 FakeTCP 前请填写 FakeTCP 服务端地址"
                            return@Button
                        }
                        if (target != AwgTransport.DIRECT && sharedKey.isBlank() && !initial.hasKey) {
                            err = "请填写传输层共享密钥"
                            return@Button
                        }
                        val ivClean = fecInterval.trim()
                        if (ivClean.isNotEmpty() && !Regex("""^\d+(:\d+)?$""").matches(ivClean)) {
                            err = "发包间隔 (-i) 留空或填写数字/比值（如 5）"
                            return@Button
                        }
                        val mtu = fecMtu.toIntOrNull()
                        if (mtu == null || (mtu != 0 && mtu !in 1000..1500)) {
                            err = "FEC MTU 填 0（默认）或在 1000–1500 之间"
                            return@Button
                        }
                        val sbuf = fecSockBuf.toIntOrNull()
                        if (sbuf == null || sbuf !in 64..16384) {
                            err = "Socket 缓冲须在 64–16384 KB 之间"
                            return@Button
                        }
                        val payload = JSONObject().apply {
                            put("transport", target.wire)
                            put("fec_server", fecServer.trim())
                            put("raw_server", rawServer.trim())
                            put("fec_mode", m)
                            put("fec_param", fecParam.trim())
                            put("fec_timeout", t)
                            if (ivClean.isNotEmpty()) put("fec_interval", ivClean)
                            put("fec_mtu", mtu)
                            put("fec_sock_buf", sbuf)
                            if (sharedKey.isNotBlank()) put("key", sharedKey.trim())
                        }
                        onSave(target, payload)
                    },
                    contentPadding = CompactButtonPadding
                ) { SingleLineLabel("保存并应用") }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
                Text(
                    "保存后将按所选模式重启并校验握手；共享密钥仅写入路由器 (600)，界面不回显明文。",
                    style = MaterialTheme.typography.labelSmall,
                    color = p.inkMuted
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AwgTransport.entries.forEach { tr ->
                        FilterChip(
                            selected = target == tr,
                            onClick = { target = tr },
                            label = { SingleLineLabel(tr.shortLabel, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                OutlinedTextField(
                    value = fecServer,
                    onValueChange = { fecServer = it },
                    label = { Text("FEC 服务端 (host:port)") },
                    placeholder = { Text("例如 203.0.113.10:4098") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = rawServer,
                    onValueChange = { rawServer = it },
                    label = { Text("FakeTCP 服务端 (IP:port)") },
                    placeholder = { Text("例如 203.0.113.10:4099") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = fecMode,
                        onValueChange = { fecMode = it.filter { c -> c == '0' || c == '1' }.take(1) },
                        label = { Text("模式 (0/1)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = fecParam,
                        onValueChange = { fecParam = it.filter { c -> c.isDigit() || c == ':' || c == ',' } },
                        label = { Text("FEC (-f)") },
                        placeholder = { Text("20:10") },
                        singleLine = true,
                        modifier = Modifier.weight(1.3f)
                    )
                    OutlinedTextField(
                        value = fecTimeout,
                        onValueChange = { fecTimeout = it.filter { c -> c.isDigit() }.take(3) },
                        label = { Text("超时 ms") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = fecInterval,
                        onValueChange = { fecInterval = it.filter { c -> c.isDigit() || c == ':' }.take(6) },
                        label = { Text("间隔 -i") },
                        placeholder = { Text("如 5") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = fecMtu,
                        onValueChange = { fecMtu = it.filter { c -> c.isDigit() }.take(4) },
                        label = { Text("MTU (0默认)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = fecSockBuf,
                        onValueChange = { fecSockBuf = it.filter { c -> c.isDigit() }.take(5) },
                        label = { Text("缓冲 KB") },
                        singleLine = true,
                        modifier = Modifier.weight(1.1f)
                    )
                }
                OutlinedTextField(
                    value = sharedKey,
                    onValueChange = { sharedKey = it },
                    label = { Text("共享密钥 (-k)") },
                    placeholder = {
                        Text(if (initial.hasKey) "已保存共享密钥，留空保持不变" else "与 VPS /etc/awg-transport/key 一致")
                    },
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { showKey = !showKey }) {
                    Checkbox(checked = showKey, onCheckedChange = { showKey = it })
                    Text("显示密钥输入明文", style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
                }
                if (err.isNotBlank()) Text(err, color = p.danger, style = MaterialTheme.typography.bodySmall)
        }
    }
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
    var pendingTransport by remember { mutableStateOf<AwgTransport?>(null) }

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
                    MetricKvRow("传输层", ms.awgTransport.label, if (ms.awgTransport == AwgTransport.DIRECT) p.ink else p.awgTint)
                    AwgHandshakeTickerRow("最近握手", ms.awgHandshakeAge, state.modeStatusSyncedAtElapsedMs)
                    Spacer(Modifier.height(6.dp))
                    AwgTransportQuickRow(
                        current = ms.awgTransport,
                        status = state.awgTransportStatus,
                        compact = true,
                        onSelect = { target ->
                            if (target != ms.awgTransport) pendingTransport = target
                        }
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = { state.styleATab = 2 },
                            modifier = Modifier.weight(1f),
                            contentPadding = CompactButtonPadding
                        ) {
                            SingleLineLabel("多 VPS")
                        }
                        OutlinedButton(
                            onClick = {
                                pendingSwitch = PendingModeSwitch(
                                    target = ProxyMode.AIRPORT,
                                    runMode = "enhanced",
                                    title = "确认切换：内核 AWG → 机场模式",
                                    body = "将停止内核 AWG 隧道并启动 OpenClash 机场订阅模式，局域网可能短暂中断 15–25 秒；若校验失败将自动断开非白名单外网防泄漏并弹窗询问是否回滚。"
                                )
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = CompactButtonPadding
                        ) {
                            SingleLineLabel("切机场节点")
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
                                    body = "将启动 OpenClash 并切换到 VPS-Select（纯 Hysteria2）；若校验失败将自动断开非白名单外网防泄漏并弹窗询问是否回滚。"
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
                                    body = "将启动 OpenClash 并切换到机场订阅节点；若校验失败将自动断开非白名单外网防泄漏并弹窗询问是否回滚。"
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

    pendingTransport?.let { target ->
        TwoStepConfirmDialog(
            title = "切换 AWG 传输层：${ms.awgTransport.shortLabel} → ${target.shortLabel}",
            body = awgTransportSwitchBody(target),
            confirmLabel = "确认切换",
            checkboxLabel = "我已了解将重启 AWG 隧道并验证握手",
            danger = false,
            onDismiss = { pendingTransport = null },
            onConfirm = {
                pendingTransport = null
                state.switchAwgTransport(target)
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
    var showTransportEditor by remember { mutableStateOf(false) }
    var showAirportDialog by remember { mutableStateOf(false) }
    var editingAirport by remember { mutableStateOf<AirportSource?>(null) }
    var vpsYamlDraft by remember(state.vpsProvider?.yaml) { mutableStateOf(state.vpsProvider?.yaml ?: "") }
    var vpsLog by remember { mutableStateOf("") }
    var showVpsWizard by remember { mutableStateOf(false) }

    var confirmAwgSelect by remember { mutableStateOf<AwgProfile?>(null) }
    var confirmAwgDelete by remember { mutableStateOf<AwgProfile?>(null) }
    var confirmTransport by remember { mutableStateOf<AwgTransport?>(null) }
    var confirmVpsRollback by remember { mutableStateOf(false) }
    var confirmAirportDelete by remember { mutableStateOf<AirportSource?>(null) }
    var confirmRouterCfg by remember { mutableStateOf<RouterConfigItem?>(null) }
    var statusHelp by remember { mutableStateOf<StatusHelpInfo?>(null) }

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
            listOf("自建 VPS", "机场订阅").forEachIndexed { idx, title ->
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

                // ---- AWG Pure-L3 Anti-Loss Transport Layer ----
                item {
                    val ts = state.awgTransportStatus
                    val curTrans = if (state.modeStatus.mode == ProxyMode.AWG) state.modeStatus.awgTransport else ts.transport
                    val fecRun = state.modeStatus.awgFecRunning || ts.fecRunning
                    val rawRun = state.modeStatus.awgUdp2rawRunning || ts.udp2rawRunning
                    SignalCard {
                        SectionHeader(
                            title = "AWG 抗丢包传输层（纯 L3）",
                            subtitle = "保留内核 AWG 与端到端 TCP RTT，可在直连 / FEC / FakeTCP 间切换",
                            trailing = {
                                OutlinedButton(
                                    onClick = { showTransportEditor = true },
                                    contentPadding = CompactButtonPadding
                                ) { SingleLineLabel("配置") }
                            }
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            StatusPill(
                                text = when {
                                    fecRun -> "UDPspeeder 运行中"
                                    ts.fecAvailable -> "UDPspeeder 就绪"
                                    else -> "UDPspeeder 未安装"
                                },
                                tone = when {
                                    fecRun -> p.healthy
                                    ts.fecAvailable -> p.accent
                                    else -> p.warning
                                },
                                onClick = {
                                    statusHelp = StatusHelpInfo(
                                        title = "UDPspeeder (FEC 抗丢包组件)",
                                        badgeText = if (fecRun) "运行中" else if (ts.fecAvailable) "已就绪" else "未安装",
                                        tone = if (fecRun) p.healthy else if (ts.fecAvailable) p.accent else p.warning,
                                        summary = if (ts.fecAvailable) "路由器已安装 /usr/local/bin/speederv2，可用于在晚高峰 15%–25% 丢包下为纯内核 AWG 提供前向纠错保护。" else "路由器尚未检测到 /usr/local/bin/speederv2 可执行文件。",
                                        riskOrDownside = "开启 FEC 的代价：增加约 1.5× 流量消耗与约 25–30% 路由器单核 CPU；不开 FEC 的坏处：晚高峰高丢包时段 Google 原生 App 与下载容易超时卡顿。",
                                        howToFix = if (ts.fecAvailable) "平时用「直连」省流量，晚高峰高丢包时点击下方「FEC」切换即可。" else "需在路由器与 VPS 部署 speederv2 二进制并配置相同共享密钥。"
                                    )
                                }
                            )
                            StatusPill(
                                text = when {
                                    rawRun -> "udp2raw 运行中"
                                    ts.faketcpAvailable -> "udp2raw 就绪"
                                    else -> "udp2raw 未安装"
                                },
                                tone = when {
                                    rawRun -> p.healthy
                                    ts.faketcpAvailable -> p.accent
                                    else -> p.warning
                                },
                                onClick = {
                                    statusHelp = StatusHelpInfo(
                                        title = "udp2raw (FakeTCP 伪装组件)",
                                        badgeText = if (rawRun) "运行中" else if (ts.faketcpAvailable) "已就绪" else "未安装",
                                        tone = if (rawRun) p.healthy else if (ts.faketcpAvailable) p.accent else p.warning,
                                        summary = if (ts.faketcpAvailable) "路由器已安装 /usr/local/bin/udp2raw 且 nftables 可用，可在运营商严重限速 UDP 时把 FEC+AWG 伪装成 TCP。" else "路由器尚未检测到 /usr/local/bin/udp2raw 或 nft 命令。",
                                        riskOrDownside = "开启 FakeTCP 的代价：路由器单核 CPU 占用较高（~70%）；若当前运营商未限速 UDP，使用 FEC 或直连更省电更稳。",
                                        howToFix = if (ts.faketcpAvailable) "仅当「直连」与「FEC」均被 UDP 限速时切到「FakeTCP」。" else "按部署文档在路由器与 VPS 安装 udp2raw。"
                                    )
                                }
                            )
                            StatusPill(
                                text = if (ts.hasKey) "共享密钥已配置" else "未配置密钥",
                                tone = if (ts.hasKey) p.healthy else p.warning,
                                onClick = {
                                    statusHelp = StatusHelpInfo(
                                        title = if (ts.hasKey) "传输层共享密钥已配置" else "传输层共享密钥未配置",
                                        badgeText = if (ts.hasKey) "已就绪" else "需先配置",
                                        tone = if (ts.hasKey) p.healthy else p.warning,
                                        summary = "UDPspeeder 与 udp2raw 需要路由器和 VPS 使用相同的共享密钥（路由器 600 权限保存于 /etc/awg/transport.key）。",
                                        riskOrDownside = if (ts.hasKey) "密钥仅保存在路由器本地，界面不回传明文，安全可控。" else "未配置密钥时无法启动 FEC 或 FakeTCP 模式（原生 AWG 直连不受影响）。",
                                        howToFix = "点击右上角「配置」按钮填写与 VPS 一致的共享密钥即可。",
                                        primaryActionLabel = if (!ts.hasKey) "立即配置" else null,
                                        onPrimaryAction = if (!ts.hasKey) ({ showTransportEditor = true }) else null
                                    )
                                }
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        MetricKvRow("直连端点", ts.directEndpoint.ifBlank { state.modeStatus.awgEndpoint.ifBlank { "—" } })
                        MetricKvRow("FEC 端点", ts.fecServer.ifBlank { "未设置" })
                        MetricKvRow("FakeTCP 端点", ts.rawServer.ifBlank { "未设置" })
                        val fecExtras = buildString {
                            if (ts.fecInterval.isNotBlank()) append(" · -i ${ts.fecInterval}")
                            if (ts.fecMtu > 0) append(" · MTU ${ts.fecMtu}")
                            if (ts.fecSockBuf > 0) append(" · buf ${ts.fecSockBuf}K")
                        }
                        MetricKvRow("FEC 参数", "mode ${ts.fecMode} · -f ${ts.fecParam} · ${ts.fecTimeout}ms$fecExtras")
                        Spacer(Modifier.height(10.dp))
                        AwgTransportQuickRow(
                            current = curTrans,
                            status = ts,
                            compact = false,
                            onSelect = { target ->
                                if (target != curTrans) confirmTransport = target
                            }
                        )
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

    if (showTransportEditor) {
        AwgTransportEditorDialog(
            initial = state.awgTransportStatus,
            onDismiss = { showTransportEditor = false },
            onSave = { target, payload ->
                state.saveAwgTransportConfig(target, payload) { showTransportEditor = false }
            }
        )
    }

    confirmTransport?.let { target ->
        val curTrans = if (state.modeStatus.mode == ProxyMode.AWG) state.modeStatus.awgTransport else state.awgTransportStatus.transport
        TwoStepConfirmDialog(
            title = "切换 AWG 传输层：${curTrans.shortLabel} → ${target.shortLabel}",
            body = awgTransportSwitchBody(target),
            confirmLabel = "确认切换",
            checkboxLabel = "我已了解将重启 AWG 隧道并验证握手",
            danger = false,
            onDismiss = { confirmTransport = null },
            onConfirm = {
                confirmTransport = null
                state.switchAwgTransport(target)
            }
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

    statusHelp?.let { info ->
        StatusDetailSheet(info = info, onDismiss = { statusHelp = null })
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
            SingleLineLabel("填入 YAML")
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
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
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

    SignalBottomSheet(
        title = "添加内核 AWG VPS",
        onDismiss = onDismiss,
        footer = {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f), contentPadding = CompactButtonPadding) {
                    SingleLineLabel("取消")
                }
                Button(
                    modifier = Modifier.weight(1.3f),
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
        }
    ) {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.heightIn(max = 420.dp)) {
                item {
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = CompactButtonPadding,
                        onClick = {
                            val raw = clipboard.getText()?.text.orEmpty()
                            val parsed = RouterApiParsers.parseAwgConfText(raw)
                            if (parsed.isEmpty() || (parsed["endpoint"].isNullOrBlank() && parsed["privatekey"].isNullOrBlank())) {
                                err = "剪贴板中未检测到有效的 AmneziaWG/WireGuard .conf 内容"
                            } else {
                                parsed["endpoint"]?.let { endpoint = it }
                                parsed["publickey"]?.let { pubKey = it }
                                parsed["privatekey"]?.let { privKey = it }
                                parsed["address"]?.let { address = it }
                                parsed["dns"]?.let { dns = it }
                                parsed["mtu"]?.let { mtu = it }
                                parsed["persistentkeepalive"]?.let { keepalive = it }
                                parsed["jc"]?.let { jc = it }
                                parsed["jmin"]?.let { jmin = it }
                                parsed["jmax"]?.let { jmax = it }
                                parsed["s1"]?.let { s1 = it }
                                parsed["s2"]?.let { s2 = it }
                                parsed["s3"]?.let { s3 = it }
                                parsed["s4"]?.let { s4 = it }
                                parsed["h1"]?.let { h1 = it }
                                parsed["h2"]?.let { h2 = it }
                                parsed["h3"]?.let { h3 = it }
                                parsed["h4"]?.let { h4 = it }
                                if (id.isBlank()) id = "vps-${System.currentTimeMillis() % 1000}"
                                err = ""
                                Toast.makeText(ctx, "已自动解析 ${parsed.size} 项 .conf 参数", Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) { SingleLineLabel("粘贴 .conf 解析") }
                }
                item {
                    Text(
                        "参数获取指引：复制自建 VPS 的 AmneziaWG 客户端 .conf 文件后点击上方按钮自动填充，或手动对照填写。",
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
    }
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
            "ClashMeta/1.19.33; mihomo/1.19.33" to "Mihomo (默认)",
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

    SignalBottomSheet(
        title = if (isEdit) "编辑机场订阅源" else "添加机场订阅源",
        onDismiss = onDismiss,
        footer = {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f), contentPadding = CompactButtonPadding) {
                    SingleLineLabel("取消")
                }
                Button(
                    modifier = Modifier.weight(1.3f),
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
        }
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = 420.dp)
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
    }
}

// =========================================================================
// TAB 3: 工具 (ipleak, WebRTC/STUN/Purity/Sites, Ping Probe, ACL & Guard Lists)
// =========================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StyleAToolsTab(state: AppStateHolder) {
    val p = LocalSignalPalette.current
    val ctx = LocalContext.current
    val activity = ctx as? Activity
    val clipboard = LocalClipboardManager.current
    var ipLeakQuery by remember { mutableStateOf("") }
    var ipLeakFamily by remember { mutableStateOf("auto") }
    var probeTarget by remember { mutableStateOf("1.1.1.1") }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(p.sectionGap),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        // 1. Keyless ipleak.net IP / Domain / DNS Diagnostics
        item {
            val hasIpLeakOutput = state.ipLeakResult.isNotBlank() || state.ipLeakDnsResult.isNotBlank()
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
                        TextButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(state.ipLeakSession))
                                Toast.makeText(ctx, "已复制 Session ID", Toast.LENGTH_SHORT).show()
                            },
                            contentPadding = TightButtonPadding
                        ) { SingleLineLabel("复制 ID") }
                        TextButton(
                            onClick = {
                                state.resetIpLeakSession()
                                Toast.makeText(ctx, "已重置 Session 并清空结果", Toast.LENGTH_SHORT).show()
                            },
                            contentPadding = TightButtonPadding
                        ) { SingleLineLabel("重置清空") }
                    }
                }
                if (hasIpLeakOutput) {
                    HorizontalDivider(color = p.hairline, modifier = Modifier.padding(vertical = 6.dp))
                    if (state.ipLeakResult.isNotBlank()) {
                        Text(state.ipLeakResult, style = MaterialTheme.typography.labelSmall, color = p.ink)
                    }
                    if (state.ipLeakDnsResult.isNotBlank()) {
                        if (state.ipLeakResult.isNotBlank()) {
                            HorizontalDivider(color = p.hairline.copy(alpha = 0.6f), modifier = Modifier.padding(vertical = 6.dp))
                        }
                        Text(state.ipLeakDnsResult, style = MaterialTheme.typography.labelSmall, color = p.accent)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(state.formatIpLeakCopyText()))
                                Toast.makeText(ctx, "已复制 ipleak 检测结果", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = TightButtonPadding
                        ) { SingleLineLabel("复制结果") }
                        TextButton(
                            onClick = {
                                state.clearIpLeakResults()
                                Toast.makeText(ctx, "已清空 ipleak 检测结果", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = TightButtonPadding
                        ) { SingleLineLabel("清空结果", color = p.inkMuted) }
                    }
                }
            }
        }

        // 2. WebRTC / STUN / IP Purity / Multi-Site Probe
        item {
            val hasFullDiag = state.webRtcResult != "未检测" || state.stunResult != "未检测" ||
                state.siteResults.isNotEmpty() || state.purityResults.isNotEmpty()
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
                    state.purityResults.forEach { src ->
                        MetricKvRow(src.name, "${src.status} ${src.detail}".trim(), if (src.bad) p.danger else p.inkMuted)
                    }
                }
                if (hasFullDiag) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(state.formatFullDiagnosticsCopyText()))
                                Toast.makeText(ctx, "已复制综合探测结果", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = TightButtonPadding
                        ) { SingleLineLabel("复制结果") }
                        TextButton(
                            onClick = {
                                state.clearFullDiagnostics()
                                Toast.makeText(ctx, "已清空综合探测结果", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = TightButtonPadding
                        ) { SingleLineLabel("清空结果", color = p.inkMuted) }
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
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(state.formatSpeedProbeCopyText()))
                                Toast.makeText(ctx, "已复制链路探测结果", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = TightButtonPadding
                        ) { SingleLineLabel("复制结果") }
                        TextButton(
                            onClick = { state.clearSpeedProbe() },
                            modifier = Modifier.weight(1f),
                            contentPadding = TightButtonPadding
                        ) { SingleLineLabel("清空结果", color = p.inkMuted) }
                    }
                }
            }
        }

        // 4. Device Access Control & LeakGuard Lists
        item {
            val allowCnt = state.guardListState?.allowIps?.size ?: 0
            val blockCnt = state.guardListState?.blockIps?.size ?: 0
            SignalCard {
                SectionHeader("设备分流与守卫名单", "支持手动输入静态 IP / CIDR 网段，以及勾选在线 DHCP 终端")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { state.openAclDialog() },
                        modifier = Modifier.weight(1f),
                        contentPadding = CompactButtonPadding
                    ) {
                        SingleLineLabel("分流 ACL")
                    }
                    OutlinedButton(
                        onClick = { state.openGuardListDialog() },
                        modifier = Modifier.weight(1.2f),
                        contentPadding = CompactButtonPadding
                    ) {
                        SingleLineLabel("守卫名单 ($allowCnt/$blockCnt)")
                    }
                }
            }
        }

        // 5. Biometric-Protected SSH Remote Terminal Entry
        item {
            SignalCard(
                highlightBorder = if (state.sshConnectedHostId != null) p.healthy.copy(alpha = 0.5f) else p.accent.copy(alpha = 0.35f),
                onClick = { state.openSshScreen() }
            ) {
                SectionHeader(
                    title = "SSH 远程终端（路由器 / VPS）",
                    subtitle = if (state.sshConnectedHostId != null) {
                        "已连接：${state.sshConnectedEndpoint}（${state.sshConnectedRoute}）"
                    } else {
                        "支持局域网 / 远程 WAN / VPS · 指纹一键登录与命令预览二次认证"
                    },
                    trailing = {
                        StatusPill(
                            text = if (state.sshConnectedHostId != null) "已连接" else "打开终端",
                            tone = if (state.sshConnectedHostId != null) p.healthy else p.accent
                        )
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AclEditorDialog(state: AppStateHolder, onDismiss: () -> Unit) {
    val p = LocalSignalPalette.current
    val acl = state.aclState
    var mode by remember(acl) { mutableStateOf(acl?.mode ?: "black") }
    var blackSelected by remember(acl) { mutableStateOf(acl?.blackIps.orEmpty()) }
    var whiteSelected by remember(acl) { mutableStateOf(acl?.whiteIps.orEmpty()) }
    var manualInput by remember { mutableStateOf("") }
    var inputErr by remember { mutableStateOf("") }
    val selected = if (mode == "white") whiteSelected else blackSelected
    fun updateSelected(next: Set<String>) {
        if (mode == "white") whiteSelected = next else blackSelected = next
    }
    SignalBottomSheet(
        title = "OpenClash 设备分流 (ACL)",
        onDismiss = onDismiss,
        footer = {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f), contentPadding = CompactButtonPadding) { SingleLineLabel("取消") }
                Button(
                    enabled = acl != null,
                    modifier = Modifier.weight(1.2f),
                    onClick = {
                        state.saveAcl(mode, blackSelected, whiteSelected)
                        onDismiss()
                    },
                    contentPadding = CompactButtonPadding
                ) { SingleLineLabel("保存") }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .heightIn(min = 200.dp, max = 420.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "仅对 OpenClash 模式（Hy2 / 机场）生效。支持手动输入 IP 或 CIDR 网段（如 192.168.1.20 或 192.168.1.0/28），也可直接勾选在线 DHCP 终端。",
                style = MaterialTheme.typography.labelSmall,
                color = p.inkMuted
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                FilterChip(
                    selected = mode == "black",
                    onClick = { mode = "black" },
                    label = { SingleLineLabel("直连黑名单 (${blackSelected.size})") },
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = mode == "white",
                    onClick = { mode = "white" },
                    label = { SingleLineLabel("代理白名单 (${whiteSelected.size})") },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = manualInput,
                    onValueChange = { manualInput = it; inputErr = "" },
                    label = { Text("手动添加 IP / CIDR") },
                    placeholder = { Text("192.168.1.20 或 192.168.1.0/28") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                    enabled = acl != null && manualInput.isNotBlank(),
                    contentPadding = CompactButtonPadding,
                    onClick = {
                        val candidate = manualInput.trim()
                        if (!RouterApiParsers.isValidIpOrCidr(candidate)) {
                            inputErr = "IP 或 CIDR 格式无效（示例：192.168.1.20 或 192.168.1.0/24）"
                        } else {
                            updateSelected(selected + candidate)
                            manualInput = ""
                            inputErr = ""
                        }
                    }
                ) { SingleLineLabel("添加") }
            }
            if (inputErr.isNotBlank()) {
                Text(inputErr, style = MaterialTheme.typography.labelSmall, color = p.danger)
            }
            if (selected.isNotEmpty()) {
                Text("已加入条目（点击移除）", style = MaterialTheme.typography.labelSmall, color = p.accent)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    selected.sorted().forEach { entry ->
                        InputChip(
                            selected = true,
                            onClick = { updateSelected(selected - entry) },
                            label = { SingleLineLabel("$entry  ×", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }
            HorizontalDivider(color = p.hairline)
            Text("在线 DHCP 终端快捷勾选", style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
            val leases = acl?.leases.orEmpty()
            if (acl == null) {
                Text("正在从路由器读取设备列表…", color = p.inkMuted)
            } else if (leases.isEmpty()) {
                Text("暂无在线 DHCP 租约，可在上方手动添加静态 IP / CIDR", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
            } else {
                leases.forEach { l ->
                    val checked = l.ip in selected
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable {
                            updateSelected(if (checked) selected - l.ip else selected + l.ip)
                        }
                    ) {
                        Checkbox(checked = checked, onCheckedChange = {
                            updateSelected(if (checked) selected - l.ip else selected + l.ip)
                        })
                        Column {
                            Text("${l.ip}  ${l.host}", style = MaterialTheme.typography.bodySmall, color = p.ink)
                            Text(l.mac, style = MaterialTheme.typography.labelSmall, color = p.inkFaint)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GuardListEditorDialog(state: AppStateHolder, onDismiss: () -> Unit) {
    val p = LocalSignalPalette.current
    val gl = state.guardListState
    var tab by remember { mutableStateOf("allow") }
    var allowIps by remember(gl) { mutableStateOf(gl?.allowIps.orEmpty()) }
    var blockIps by remember(gl) { mutableStateOf(gl?.blockIps.orEmpty()) }
    var manualInput by remember { mutableStateOf("") }
    var inputErr by remember { mutableStateOf("") }
    val current = if (tab == "allow") allowIps else blockIps
    fun updateCurrent(next: Set<String>) {
        if (tab == "allow") allowIps = next else blockIps = next
    }

    SignalBottomSheet(
        title = "LeakGuard 设备名单 (allow_ips / block_ips)",
        onDismiss = onDismiss,
        footer = {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f), contentPadding = CompactButtonPadding) { SingleLineLabel("取消") }
                Button(
                    enabled = gl != null,
                    modifier = Modifier.weight(1.2f),
                    onClick = {
                        state.saveGuardList(allowIps, blockIps)
                        onDismiss()
                    },
                    contentPadding = CompactButtonPadding
                ) { SingleLineLabel("保存到路由") }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .heightIn(min = 200.dp, max = 420.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "allow_ips（白名单）：切换失败自动断网或手动阻断时，名单内设备仍可正常访问外网（适合防失联的管理机/工作电脑）。block_ips（阻断名单）：名单内设备始终禁止外网访问。",
                style = MaterialTheme.typography.labelSmall,
                color = p.inkMuted
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                FilterChip(
                    selected = tab == "allow",
                    onClick = { tab = "allow" },
                    label = { SingleLineLabel("白名单 (${allowIps.size})") },
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = tab == "block",
                    onClick = { tab = "block" },
                    label = { SingleLineLabel("阻断名单 (${blockIps.size})") },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = manualInput,
                    onValueChange = { manualInput = it; inputErr = "" },
                    label = { Text("手动添加 IP / CIDR") },
                    placeholder = { Text("例如 192.168.1.20 或 192.168.1.0/28") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                    enabled = gl != null && manualInput.isNotBlank(),
                    contentPadding = CompactButtonPadding,
                    onClick = {
                        val candidate = manualInput.trim()
                        if (!RouterApiParsers.isValidIpOrCidr(candidate)) {
                            inputErr = "IP 或 CIDR 格式无效（示例：192.168.1.20 或 192.168.1.0/24）"
                        } else {
                            updateCurrent(current + candidate)
                            // Prevent conflicting simultaneous membership in both allow_ips and block_ips
                            if (tab == "allow") blockIps = blockIps - candidate else allowIps = allowIps - candidate
                            manualInput = ""
                            inputErr = ""
                        }
                    }
                ) { SingleLineLabel("添加") }
            }
            if (inputErr.isNotBlank()) {
                Text(inputErr, style = MaterialTheme.typography.labelSmall, color = p.danger)
            }
            if (current.isNotEmpty()) {
                Text("当前已加入（点击移除）", style = MaterialTheme.typography.labelSmall, color = if (tab == "allow") p.healthy else p.danger)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    current.sorted().forEach { entry ->
                        InputChip(
                            selected = true,
                            onClick = { updateCurrent(current - entry) },
                            label = { SingleLineLabel("$entry  ×", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }
            HorizontalDivider(color = p.hairline)
            Text("在线 DHCP 终端快捷勾选", style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
            val leases = gl?.leases.orEmpty()
            if (gl == null) {
                Text("正在从路由器读取设备列表…", color = p.inkMuted)
            } else if (leases.isEmpty()) {
                Text("暂无在线 DHCP 租约，可在上方手动添加静态 IP / CIDR", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
            } else {
                leases.forEach { l ->
                    val checked = l.ip in current
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable {
                            if (tab == "allow") {
                                allowIps = if (checked) allowIps - l.ip else allowIps + l.ip
                                if (!checked) blockIps = blockIps - l.ip
                            } else {
                                blockIps = if (checked) blockIps - l.ip else blockIps + l.ip
                                if (!checked) allowIps = allowIps - l.ip
                            }
                        }
                    ) {
                        Checkbox(checked = checked, onCheckedChange = {
                            if (tab == "allow") {
                                allowIps = if (checked) allowIps - l.ip else allowIps + l.ip
                                if (!checked) blockIps = blockIps - l.ip
                            } else {
                                blockIps = if (checked) blockIps - l.ip else blockIps + l.ip
                                if (!checked) allowIps = allowIps - l.ip
                            }
                        })
                        Column {
                            Text("${l.ip}  ${l.host}", style = MaterialTheme.typography.bodySmall, color = p.ink)
                            Text(l.mac, style = MaterialTheme.typography.labelSmall, color = p.inkFaint)
                        }
                    }
                }
            }
        }
    }
}
