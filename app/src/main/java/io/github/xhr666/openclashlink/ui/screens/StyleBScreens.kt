package io.github.xhr666.openclashlink.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.xhr666.openclashlink.data.RouterApiParsers
import io.github.xhr666.openclashlink.data.RouterServiceItem
import io.github.xhr666.openclashlink.data.RouterWifiRadio
import io.github.xhr666.openclashlink.state.AppStateHolder
import io.github.xhr666.openclashlink.ui.components.*
import io.github.xhr666.openclashlink.ui.theme.LocalSignalPalette

// =========================================================================
// STYLE B · TAB 0: 仪表盘 (Hardware Gauges, Storage, Backups, Guarded Reboot)
// =========================================================================

@Composable
fun StyleBDashboardTab(state: AppStateHolder) {
    val p = LocalSignalPalette.current
    val ov = state.wrtOverview
    var showRebootConfirm by remember { mutableStateOf(false) }

    if (ov == null) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SkeletonCard(150.dp)
            SkeletonCard(130.dp)
            SkeletonCard(120.dp)
        }
        LaunchedEffect(Unit) { state.ensureOpenWrtTabLoaded(0) }
        return
    }

    val memUsedKb = (ov.memTotalKb - ov.memAvailKb).coerceAtLeast(0L)
    val memPct = if (ov.memTotalKb > 0) (memUsedKb.toFloat() / ov.memTotalKb.toFloat()) else 0f
    val overlayMount = ov.mounts.firstOrNull { it.mount == "/overlay" } ?: ov.mounts.firstOrNull()
    val overlayPct = (overlayMount?.usePct ?: 0) / 100f

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(p.sectionGap),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        // 1. Hardware Identity & Load
        item {
            SignalCard(highlightBorder = p.accent.copy(alpha = 0.45f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(ov.model.ifBlank { ov.hostname }, style = MaterialTheme.typography.headlineSmall, color = p.ink)
                        Text("${ov.version} · Kernel ${ov.kernel}", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                    }
                    StatusPill(state.modeStatus.mode.label, p.awgTint)
                }
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = p.hairline)
                Spacer(Modifier.height(8.dp))
                MetricKvRow("运行时长", RouterApiParsers.formatUptime(ov.uptimeSec))
                MetricKvRow("平均负载 (1/5/15m)", ov.load.joinToString("  /  ").ifBlank { "—" })
                MetricKvRow("LAN / WAN IP", "${ov.lanIp.ifBlank { "—" }}  ·  ${ov.wanIp.ifBlank { "—" }}")
                MetricKvRow("在线 DHCP 终端", "${ov.clientCount} 台")
            }
        }

        // 2. Animated Gauges (CPU, RAM, Overlay)
        item {
            SignalCard {
                SectionHeader("实时系统资源", "CPU ${ov.cpuCores} 核 · 温度 ${ov.tempC}°C")
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    GaugeRing(
                        fraction = ov.cpuPct / 100f,
                        label = "CPU 占用",
                        valueText = "${ov.cpuPct}%",
                        subText = "${ov.tempC}°C",
                        tone = if (ov.cpuPct > 80) p.danger else p.accent
                    )
                    GaugeRing(
                        fraction = memPct,
                        label = "内存占用",
                        valueText = "${(memPct * 100).toInt()}%",
                        subText = "${ov.memAvailKb / 1024}M 可用",
                        tone = if (memPct > 0.85f) p.warning else p.healthy
                    )
                    GaugeRing(
                        fraction = overlayPct,
                        label = "/overlay",
                        valueText = "${overlayMount?.usePct ?: 0}%",
                        subText = "${(overlayMount?.availKb ?: 0) / 1024}M 剩",
                        tone = if (overlayPct > 0.85f) p.danger else p.awgTint
                    )
                }
            }
        }

        // 3. Storage Mounts
        item {
            SignalCard {
                SectionHeader("存储与挂载点", "路由器各分区及外接挂载点实时容量")
                ov.mounts.forEach { m ->
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${m.mount} (${m.fs})",
                                style = MaterialTheme.typography.bodySmall,
                                color = p.ink,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            Text(
                                "${RouterApiParsers.formatBytes(m.usedKb * 1024)} / ${RouterApiParsers.formatBytes(m.totalKb * 1024)} (${m.usePct}%)",
                                style = MaterialTheme.typography.labelSmall,
                                color = p.inkMuted,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { (m.usePct / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(99.dp)),
                            color = if (m.usePct > 85) p.danger else p.accent,
                            trackColor = p.hairline
                        )
                    }
                }
            }
        }

        // 4. Backups & Guarded System Reboot
        item {
            SignalCard {
                SectionHeader(
                    title = "配置备份与电源管理",
                    subtitle = "备份以 600 权限保存于路由器持久化备份目录",
                    trailing = {
                        FilledTonalButton(contentPadding = CompactButtonPadding, onClick = { state.createRouterBackup() }) { SingleLineLabel("立即备份") }
                    }
                )
                if (state.wrtBackups.isEmpty()) {
                    Text("暂无手动备份", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                } else {
                    state.wrtBackups.take(6).forEach { b ->
                        MetricKvRow(b.name, "${RouterApiParsers.formatBytes(b.size)} · ${b.mtime}")
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    contentPadding = CompactButtonPadding,
                    onClick = { showRebootConfirm = true },
                    border = BorderStroke(1.dp, p.danger.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = p.danger),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SingleLineLabel("重启路由器…")
                }
            }
        }
    }

    if (showRebootConfirm) {
        TwoStepConfirmDialog(
            title = "确认重启路由器？",
            body = "重启期间全屋 WiFi 与有线网络将中断约 40–60 秒。重启完成后路由器将按当前开机自启模式恢复。",
            confirmLabel = "确认重启",
            checkboxLabel = "我确认当前可以短暂断网",
            requiredKeyword = "REBOOT",
            danger = true,
            onDismiss = { showRebootConfirm = false },
            onConfirm = {
                showRebootConfirm = false
                state.rebootRouterConfirmed()
            }
        )
    }
}

// =========================================================================
// STYLE B · TAB 1: 网络与终端 (Interfaces, DHCP/WiFi Clients, Guarded WiFi Editor)
// =========================================================================

@Composable
fun StyleBNetworkTab(state: AppStateHolder) {
    val p = LocalSignalPalette.current
    var editingRadio by remember { mutableStateOf<RouterWifiRadio?>(null) }

    LaunchedEffect(Unit) { state.ensureOpenWrtTabLoaded(1) }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(p.sectionGap),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        // 1. WiFi Radios & Controlled Config
        item {
            SignalCard {
                SectionHeader("无线网络 (WiFi)", "修改仅调用 wifi reload，绝不触发高风险 network restart")
                if (state.wrtWifi.isEmpty()) {
                    Text("暂无无线接口数据", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                } else {
                    state.wrtWifi.forEach { w ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(p.cardElevated)
                                .clickable { editingRadio = w }
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${w.ssid} (${w.band.uppercase()})", style = MaterialTheme.typography.titleMedium, color = p.ink)
                                Text("信道 ${w.channel} · ${w.encryption} · ${w.clients} 台已连 · 点击编辑", style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
                            }
                            StatusPill(if (w.enabled) "已开启" else "已关闭", if (w.enabled) p.healthy else p.inkMuted)
                        }
                    }
                }
            }
        }

        // 2. Online Clients & DHCP Leases
        item {
            SignalCard {
                SectionHeader("在线终端与 DHCP 租约 (${state.wrtClients.size})", "含 ARP 存活状态、WiFi 频段、信号强度与协商速率")
                if (state.wrtClients.isEmpty()) {
                    Text("暂无租约记录", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                } else {
                    state.wrtClients.forEach { c ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(p.cardElevated)
                                .padding(12.dp)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    c.host.ifBlank { c.ip },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = p.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                )
                                StatusPill(
                                    text = if (c.wifiBand.isNotBlank()) "${c.wifiBand} · ${c.signalDbm} dBm" else (c.state.ifBlank { "LAN" }),
                                    tone = if (c.wifiBand.isNotBlank()) p.healthy else p.accent
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text("${c.ip}  ·  ${c.mac}", style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
                            if (c.rxRate.isNotBlank() || c.txRate.isNotBlank()) {
                                Text("速率：RX ${c.rxRate.ifBlank { "—" }}  /  TX ${c.txRate.ifBlank { "—" }}", style = MaterialTheme.typography.labelSmall, color = p.inkFaint)
                            }
                        }
                    }
                }
            }
        }

        // 3. Network Interfaces
        item {
            SignalCard {
                SectionHeader("网络接口 (${state.wrtInterfaces.size})", "只读实时接口状态、MTU 与收发统计")
                state.wrtInterfaces.forEach { iface ->
                    val up = iface.state.equals("up", true) || iface.state.equals("unknown", true) && iface.ipv4.isNotBlank()
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(iface.name, style = MaterialTheme.typography.titleMedium, color = p.ink)
                            StatusPill("${iface.state} · MTU ${iface.mtu}", if (up) p.healthy else p.inkMuted)
                        }
                        if (iface.ipv4.isNotBlank()) MetricKvRow("IPv4", iface.ipv4)
                        if (iface.ipv6.isNotBlank()) MetricKvRow("IPv6", iface.ipv6)
                        MetricKvRow(
                            "收 / 发流量",
                            "↓ ${RouterApiParsers.formatBytes(iface.rxBytes)}   ↑ ${RouterApiParsers.formatBytes(iface.txBytes)}"
                        )
                        HorizontalDivider(color = p.hairline.copy(alpha = 0.6f), modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
        }
    }

    editingRadio?.let { radio ->
        WifiEditDialog(
            radio = radio,
            onDismiss = { editingRadio = null },
            onSave = { enabled, ssid, pw ->
                state.saveWifiConfig(radio.section, enabled, ssid, pw) { editingRadio = null }
            }
        )
    }
}

@Composable
private fun WifiEditDialog(
    radio: RouterWifiRadio,
    onDismiss: () -> Unit,
    onSave: (Boolean, String, String?) -> Unit
) {
    val p = LocalSignalPalette.current
    var enabled by remember { mutableStateOf(radio.enabled) }
    var ssid by remember { mutableStateOf(radio.ssid) }
    var password by remember { mutableStateOf("") }
    var confirmed by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }

    SignalBottomSheet(
        title = "修改 WiFi (${radio.band.uppercase()})",
        onDismiss = onDismiss,
        footer = {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f), contentPadding = CompactButtonPadding) {
                    SingleLineLabel("取消")
                }
                Button(
                    enabled = confirmed,
                    modifier = Modifier.weight(1.3f),
                    contentPadding = CompactButtonPadding,
                    onClick = {
                        if (password.isNotEmpty() && password.length < 8) {
                            err = "密码长度至少 8 位"
                            return@Button
                        }
                        onSave(enabled, ssid.trim(), password.ifEmpty { null })
                    }
                ) { SingleLineLabel("确认重载 WiFi") }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = 380.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("启用此无线信号", color = p.ink)
                Switch(checked = enabled, onCheckedChange = { enabled = it })
            }
            OutlinedTextField(value = ssid, onValueChange = { ssid = it }, label = { Text("SSID 名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("新密码 (留空则不修改，至少 8 位)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.cardElevated)
                    .clickable { confirmed = !confirmed }
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Checkbox(checked = confirmed, onCheckedChange = { confirmed = it })
                Text("我已确认修改 WiFi 会导致无线短暂重连", style = MaterialTheme.typography.bodySmall, color = p.ink)
            }
            if (err.isNotBlank()) Text(err, color = p.danger, style = MaterialTheme.typography.bodySmall)
        }
    }
}

// =========================================================================
// STYLE B · TAB 2: 路由与防护 (Policy Routing, Firewall/nft, DNS Hijack Status)
// =========================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StyleBFirewallTab(state: AppStateHolder) {
    val p = LocalSignalPalette.current
    val dns = state.wrtDns
    val rt = state.wrtRouting
    val fw = state.wrtFirewall
    var statusHelp by remember { mutableStateOf<StatusHelpInfo?>(null) }

    LaunchedEffect(Unit) { state.ensureOpenWrtTabLoaded(2) }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(p.sectionGap),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        item(key = "kernel_config_banner") {
            SignalCard(highlightBorder = p.accent.copy(alpha = 0.55f), onClick = { state.openKernelConfig() }) {
                SectionHeader(
                    title = "内核与底层配置中心",
                    subtitle = "开关 Flow Offloading / FullCone、调节 AWG MTU、管理 Mihomo 内核、Sysctl 与 Dnsmasq",
                    trailing = { StatusPill("配置", p.accent) }
                )
            }
        }
        item {
            SignalCard {
                SectionHeader("DNS 与防泄漏重定向", "展示真实 dnsmasq 与 fw4 dstnat_lan 53 端口规则 · 点击标签可看说明")
                if (dns == null) {
                    Text("正在读取 DNS 与防火墙状态…", color = p.inkMuted)
                } else {
                    MetricKvRow("上游解析服务器", dns.servers.ifBlank { "WAN DHCP / OpenClash" })
                    MetricKvRow("忽略上游 resolv (noresolv)", if (dns.noresolv) "开启" else "关闭")
                    MetricKvRow("fw4 53 端口强制重定向", if (dns.fwDnsHijack) "已生效 (防硬编码 DNS 泄漏)" else "未开启", if (dns.fwDnsHijack) p.healthy else p.warning)
                    MetricKvRow("过滤 IPv6 AAAA", if (dns.filterAaaa) "开启" else "关闭", if (dns.filterAaaa) p.healthy else p.warning)
                    MetricKvRow("DNS 缓存条数", "${dns.cachesize}")
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusPill(
                            text = if (dns.fwDnsHijack) "DNS 53 劫持已生效" else "DNS 53 未劫持",
                            tone = if (dns.fwDnsHijack) p.healthy else p.warning,
                            onClick = {
                                statusHelp = if (dns.fwDnsHijack) {
                                    StatusHelpInfo(
                                        title = "DNS 53 强制重定向已生效",
                                        badgeText = "防护正常",
                                        tone = p.healthy,
                                        summary = "fw4 dstnat_lan / dnsmasq 已将局域网设备发往外部 53 端口的硬编码 DNS 请求统一重定向到路由器本机。",
                                        riskOrDownside = "无负面影响；唯一注意是手机若手动配了非标准明文 53 端口 DNS 也会被接管到路由器上游。",
                                        howToFix = "当前已处于推荐状态，无需修改。"
                                    )
                                } else {
                                    StatusHelpInfo(
                                        title = "DNS 53 强制重定向未开启",
                                        badgeText = "存在泄漏风险",
                                        tone = p.warning,
                                        summary = "路由器防火墙未检测到针对局域网 53 端口的强制重定向规则。",
                                        riskOrDownside = "坏处：内置硬编码 DNS（如 223.5.5.5、114.114.114.114 或 8.8.8.8）的 App/IoT 设备会绕过路由器上游 DNS，导致 DNS 泄漏或解析归属地与出口 IP 不一致。",
                                        howToFix = "点击下方「立即开启 DNS 53 劫持」按钮（或在「内核与底层配置 → 防火墙」中开启并保存），系统将自动写入 OCLink-LAN-DNS-Redirect 规则并重载防火墙。",
                                        primaryActionLabel = "开启 DNS 53 劫持",
                                        onPrimaryAction = { state.enableDnsHijack() }
                                    )
                                }
                            }
                        )
                        StatusPill(
                            text = if (dns.filterAaaa) "已过滤 AAAA" else "未过滤 IPv6 AAAA",
                            tone = if (dns.filterAaaa) p.healthy else p.warning,
                            onClick = {
                                statusHelp = if (dns.filterAaaa) {
                                    StatusHelpInfo(
                                        title = "Dnsmasq 已过滤 IPv6 AAAA",
                                        badgeText = "纯 IPv4 隧道推荐",
                                        tone = p.healthy,
                                        summary = "路由器仅向局域网返回 IPv4 (A) 记录，屏蔽不可达的 IPv6 (AAAA) 记录。",
                                        riskOrDownside = "坏处：若未来开启了完整 IPv6 代理出口，开启此项会导致无法访问纯 IPv6 站点；在当前纯 IPv4 AWG 隧道下无副作用。",
                                        howToFix = "如需调整，可在「内核与底层配置 → Dnsmasq」中切换。",
                                        primaryActionLabel = "前往内核配置",
                                        onPrimaryAction = { state.openKernelConfig() }
                                    )
                                } else {
                                    StatusHelpInfo(
                                        title = "Dnsmasq 未过滤 IPv6 AAAA",
                                        badgeText = "纯 IPv4 隧道建议开启",
                                        tone = p.warning,
                                        summary = "当前路由器仍向手机返回 IPv6 AAAA 记录，但内核 AWG 隧道仅转发 IPv4（无 IPv6 默认路由）。",
                                        riskOrDownside = "坏处：当路由器 LAN 开启了 IPv6 ULA 广播时，Android 手机（尤其是 Google Play、YouTube、Gmail 等 Cronet 应用）会先尝试不可达的 IPv6 地址，放大连接超时或网络报错概率。",
                                        howToFix = "建议进入「内核与底层配置 → Dnsmasq」，开启「过滤 IPv6 AAAA 记录 (filter_aaaa)」并顺便把 min_cache_ttl 降为 0 或 60 秒。",
                                        primaryActionLabel = "前往内核配置",
                                        onPrimaryAction = { state.openKernelConfig() }
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }
        item {
            SignalCard {
                SectionHeader("策略路由 (ip rule / table 200 / main)", "只读内核路由表快照")
                MonoBlock("ip rule", rt?.rules ?: "—")
                Spacer(Modifier.height(8.dp))
                MonoBlock("table 200 (AWG 策略表)", rt?.table200?.ifBlank { "(当前无 table 200 路由)" } ?: "—")
                Spacer(Modifier.height(8.dp))
                MonoBlock("main 主路由表", rt?.main ?: "—")
            }
        }
        item {
            SignalCard {
                SectionHeader("防火墙与 nftables（只读审计）", "为防手机误触断联，防火墙核心规则当前为只读视图")
                MonoBlock("活跃 nftables 表", fw?.nftTables ?: "—")
                Spacer(Modifier.height(8.dp))
                MonoBlock("全局参数 (defaults)", fw?.defaults ?: "—")
                Spacer(Modifier.height(8.dp))
                MonoBlock("区域 (zones)", fw?.zones ?: "—")
            }
        }
    }

    statusHelp?.let { info ->
        StatusDetailSheet(info = info, onDismiss = { statusHelp = null })
    }
}

// =========================================================================
// STYLE B · TAB 3: 系统运维 (Services, Real-time Logs, Processes, Packages)
// =========================================================================

@Composable
fun StyleBSystemTab(state: AppStateHolder) {
    val p = LocalSignalPalette.current
    var logFilter by remember { mutableStateOf("") }
    var pkgFilter by remember { mutableStateOf("") }
    var confirmServiceAction by remember { mutableStateOf<Pair<RouterServiceItem, String>?>(null) }

    LaunchedEffect(Unit) {
        state.ensureOpenWrtTabLoaded(3)
    }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(p.sectionGap),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        // 0. Biometric-Protected SSH Remote Terminal (Router LAN/WAN + VPS)
        item(key = "ssh_entry_card") {
            SignalCard(
                highlightBorder = if (state.sshConnectedHostId != null) p.healthy.copy(alpha = 0.55f) else p.accent.copy(alpha = 0.45f),
                onClick = { state.openSshScreen() }
            ) {
                SectionHeader(
                    title = "SSH 远程终端（路由器 / VPS）",
                    subtitle = if (state.sshConnectedHostId != null) {
                        "已连接：${state.sshConnectedEndpoint}（${state.sshConnectedRoute}）"
                    } else {
                        "局域网 / 远程 WAN / VPS 直连 · 指纹一键登录与命令预览确认"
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

        // 1. Service Manager
        item {
            SignalCard {
                SectionHeader("核心服务管理", "仅允许对安全白名单服务执行二次确认启停/重启；SSH/网络锁定只读防失联")
                state.wrtServices.forEach { svc ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(svc.name, style = MaterialTheme.typography.titleMedium, color = p.ink)
                            Text(
                                (if (svc.running) "运行中" else "已停止") + " · " + (if (svc.enabled) "开机自启" else "未自启"),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (svc.running) p.healthy else p.inkMuted
                            )
                        }
                        if (svc.controllable) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(contentPadding = TightButtonPadding, onClick = { confirmServiceAction = svc to "restart" }) { SingleLineLabel("重启") }
                                TextButton(contentPadding = TightButtonPadding, onClick = { confirmServiceAction = svc to (if (svc.running) "stop" else "start") }) {
                                    SingleLineLabel(if (svc.running) "停止" else "启动", color = if (svc.running) p.danger else p.healthy)
                                }
                            }
                        } else {
                            StatusPill("受保护", p.inkFaint)
                        }
                    }
                    HorizontalDivider(color = p.hairline.copy(alpha = 0.5f))
                }
            }
        }

        // 2. System Logs (logread, auto-redacted)
        item {
            SignalCard {
                SectionHeader("路由器系统日志 (logread)", "已自动脱敏密钥、Token 与密码")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = logFilter, onValueChange = { logFilter = it }, label = { Text("关键词过滤") }, singleLine = true, modifier = Modifier.weight(1f))
                    Button(contentPadding = CompactButtonPadding, onClick = { state.loadRouterLogs(logFilter) }) { SingleLineLabel("刷新") }
                }
                Spacer(Modifier.height(8.dp))
                MonoBlock("最近 100 行", state.wrtLogs.ifBlank { "点击刷新加载日志" })
            }
        }

        // 3. Processes & Packages
        item {
            SignalCard {
                SectionHeader("进程与软件包 (${state.wrtPackagesTotal} 个已装)", "只读系统快照")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = pkgFilter, onValueChange = { pkgFilter = it }, label = { Text("搜索软件包 (如 amnezia)") }, singleLine = true, modifier = Modifier.weight(1f))
                    Button(contentPadding = CompactButtonPadding, onClick = { state.loadRouterProcessesAndPackages(pkgFilter) }) { SingleLineLabel("查询") }
                }
                Spacer(Modifier.height(8.dp))
                MonoBlock("软件包匹配结果", state.wrtPackagesText.ifBlank { "—" })
                Spacer(Modifier.height(8.dp))
                MonoBlock("运行中进程 (前 45 条)", state.wrtProcesses.ifBlank { "—" })
            }
        }
    }

    confirmServiceAction?.let { (svc, op) ->
        TwoStepConfirmDialog(
            title = "确认对服务 ${svc.name} 执行 $op？",
            body = "操作网络相关服务（如 dnsmasq/firewall/awg-router/openclash）可能导致数秒网络波动。",
            confirmLabel = "执行 $op",
            danger = op == "stop",
            onDismiss = { confirmServiceAction = null },
            onConfirm = {
                confirmServiceAction = null
                state.controlRouterService(svc.name, op)
            }
        )
    }
}

@Composable
private fun MonoBlock(title: String, content: String) {
    val p = LocalSignalPalette.current
    val clipboard = LocalClipboardManager.current
    val ctx = LocalContext.current
    val canCopy = content.isNotBlank() && content != "—"
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(p.cardElevated)
            .padding(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = p.accent, modifier = Modifier.weight(1f))
            if (canCopy) {
                Text(
                    text = "复制",
                    style = MaterialTheme.typography.labelSmall,
                    color = p.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            clipboard.setText(AnnotatedString(content))
                            Toast.makeText(ctx, "已复制「$title」", Toast.LENGTH_SHORT).show()
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = content.take(3500),
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = p.inkMuted
        )
    }
}
