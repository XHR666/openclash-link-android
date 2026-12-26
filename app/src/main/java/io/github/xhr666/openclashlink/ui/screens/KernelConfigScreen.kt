package io.github.xhr666.openclashlink.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.xhr666.openclashlink.data.RouterApiParsers
import io.github.xhr666.openclashlink.state.AppStateHolder
import io.github.xhr666.openclashlink.ui.components.*
import io.github.xhr666.openclashlink.ui.theme.LocalSignalPalette
import org.json.JSONObject

/**
 * Integrated Router Kernel, Firewall Offloading, Kernel AWG, OpenClash Core & Dnsmasq Config Center.
 * All writes require explicit confirmation and perform real read-back verification.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KernelConfigScreen(state: AppStateHolder, onBack: () -> Unit) {
    val p = LocalSignalPalette.current
    val cfg = state.wrtKernelConfig

    LaunchedEffect(Unit) {
        if (state.wrtKernelConfig == null) state.refreshKernelConfig()
    }

    var pendingConfirm by remember { mutableStateOf<Pair<String, JSONObject>?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = p.ink)
                }
                Column {
                    Text("内核与底层配置", style = MaterialTheme.typography.headlineSmall, color = p.ink)
                    Text("防火墙加速 · AWG 内核 · Mihomo · Sysctl · Dnsmasq", style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
                }
            }
            IconButton(onClick = { state.refreshKernelConfig() }, enabled = !state.kernelConfigBusy) {
                Icon(Icons.Default.Refresh, contentDescription = "刷新", tint = p.ink)
            }
        }

        FeedbackBanner(snapshot = state.feedbackSnapshot, onDismiss = { state.dismissFeedback() })

        if (cfg == null) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SkeletonCard(150.dp)
                SkeletonCard(170.dp)
                SkeletonCard(180.dp)
            }
            return
        }

        // Editable drafts synced from authoritative router read-back
        var foSw by remember(cfg.firewall.flowOffloading) { mutableStateOf(cfg.firewall.flowOffloading) }
        var foHw by remember(cfg.firewall.flowOffloadingHw) { mutableStateOf(cfg.firewall.flowOffloadingHw) }
        var fullcone by remember(cfg.firewall.fullcone) { mutableStateOf(cfg.firewall.fullcone) }
        var synFlood by remember(cfg.firewall.synFlood) { mutableStateOf(cfg.firewall.synFlood) }
        var dnsHijack by remember(cfg.firewall.dnsHijack) { mutableStateOf(cfg.firewall.dnsHijack) }

        var mtuDraft by remember(cfg.kernelAwg.mtu) { mutableStateOf(cfg.kernelAwg.mtu.toString()) }

        var enModeDraft by remember(cfg.openclashCore.enMode) { mutableStateOf(cfg.openclashCore.enMode) }
        var stackDraft by remember(cfg.openclashCore.stackType) { mutableStateOf(cfg.openclashCore.stackType) }
        var chinaRouteDraft by remember(cfg.openclashCore.chinaIpRoute) { mutableStateOf(cfg.openclashCore.chinaIpRoute) }
        var udpProxyDraft by remember(cfg.openclashCore.enableUdpProxy) { mutableStateOf(cfg.openclashCore.enableUdpProxy) }
        var ipv6Draft by remember(cfg.openclashCore.ipv6Enable) { mutableStateOf(cfg.openclashCore.ipv6Enable) }
        var ipv6DnsDraft by remember(cfg.openclashCore.ipv6Dns) { mutableStateOf(cfg.openclashCore.ipv6Dns) }
        var redirDnsDraft by remember(cfg.openclashCore.enableRedirectDns) { mutableStateOf(cfg.openclashCore.enableRedirectDns) }
        var filterAaaaOcDraft by remember(cfg.openclashCore.filterAaaaDns) { mutableStateOf(cfg.openclashCore.filterAaaaDns) }
        var commonPortsDraft by remember(cfg.openclashCore.commonPorts) { mutableStateOf(cfg.openclashCore.commonPorts) }
        var applyOpenClashNow by remember { mutableStateOf(true) }

        var tcpCcDraft by remember(cfg.sysctl.tcpCc) { mutableStateOf(cfg.sysctl.tcpCc) }
        var ctMaxDraft by remember(cfg.sysctl.conntrackMax) { mutableStateOf(cfg.sysctl.conntrackMax.toString()) }

        var dmFilterAaaa by remember(cfg.dnsmasq.filterAaaa) { mutableStateOf(cfg.dnsmasq.filterAaaa) }
        var dmRebind by remember(cfg.dnsmasq.rebindProtection) { mutableStateOf(cfg.dnsmasq.rebindProtection) }
        var dmCache by remember(cfg.dnsmasq.cachesize) { mutableStateOf(cfg.dnsmasq.cachesize.toString()) }
        var dmMinTtl by remember(cfg.dnsmasq.minCacheTtl) { mutableStateOf(cfg.dnsmasq.minCacheTtl.toString()) }

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(p.sectionGap),
            contentPadding = PaddingValues(bottom = 32.dp)
        ) {
            // 1. Firewall & Flow Offloading Engine
            item(key = "fw_offload") {
                SignalCard(highlightBorder = if (foHw) p.warning.copy(alpha = 0.55f) else p.healthy.copy(alpha = 0.45f)) {
                    SectionHeader(
                        title = "防火墙与流加速引擎",
                        subtitle = "使用内核 AWG / OpenClash 隧道转发时建议关闭硬件流加速，避免转发异常与丢包降速"
                    )
                    ToggleSettingRow(
                        title = "软件流加速 (Flow Offloading)",
                        subtitle = "绕过部分 Linux 转发路径以降低 CPU 占用；隧道代理场景建议关闭",
                        checked = foSw,
                        onCheckedChange = {
                            foSw = it
                            if (!it) foHw = false
                        }
                    )
                    ToggleSettingRow(
                        title = "硬件流加速 (Hardware Flow Offloading)",
                        subtitle = "依赖芯片硬件 PPE；与 AWG / TProxy / 策略路由冲突，推荐保持关闭",
                        checked = foHw,
                        onCheckedChange = {
                            foHw = it
                            if (it) foSw = true
                        }
                    )
                    ToggleSettingRow(
                        title = "FullCone NAT",
                        subtitle = "优化联机游戏与 P2P UDP 穿透（NAT 类型更宽松）",
                        checked = fullcone,
                        onCheckedChange = { fullcone = it }
                    )
                    ToggleSettingRow(
                        title = "SYN Flood 防护",
                        subtitle = "基础连接洪泛保护",
                        checked = synFlood,
                        onCheckedChange = { synFlood = it }
                    )
                    ToggleSettingRow(
                        title = "LAN 53 端口 DNS 强制劫持",
                        subtitle = "将局域网终端硬编码的 53 端口 DNS 请求统一重定向到路由器解析",
                        checked = dnsHijack,
                        onCheckedChange = { dnsHijack = it }
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        enabled = !state.kernelConfigBusy,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val body = JSONObject().put("firewall", JSONObject().apply {
                                put("flow_offloading", foSw)
                                put("flow_offloading_hw", foHw)
                                put("fullcone", fullcone)
                                put("syn_flood", synFlood)
                                put("dns_hijack", dnsHijack)
                            })
                            pendingConfirm = "应用防火墙与流加速配置（将触发 firewall reload）" to body
                        }
                    ) {
                        Text("保存并重载防火墙")
                    }
                }
            }

            // 2. Kernel AmneziaWG Module & Live MTU / Obfuscation Audit
            item(key = "kernel_awg") {
                val awg = cfg.kernelAwg
                SignalCard {
                    SectionHeader(
                        title = "内核 AmneziaWG 模块与参数",
                        subtitle = if (awg.moduleLoaded) "内核模块 amneziawg 已加载 · 接口 ${awg.iface.ifBlank { "—" }}" else "未检测到 amneziawg 内核模块",
                        trailing = {
                            StatusPill(
                                text = if (awg.active) "隧道在线" else "未激活",
                                tone = if (awg.active) p.healthy else p.inkMuted
                            )
                        }
                    )
                    MetricKvRow("监听端口 / 握手", "${if (awg.listenPort > 0) awg.listenPort else "—"}  ·  ${if (awg.handshakeAge >= 0) "${awg.handshakeAge}s 前" else "—"}")
                    MetricKvRow("混淆参数 (Jc/Jmin/Jmax)", "${awg.jc} / ${awg.jmin} / ${awg.jmax}")
                    MetricKvRow("包头填充 (S1/S2/S3/S4)", "${awg.s1} / ${awg.s2} / ${awg.s3} / ${awg.s4}")
                    MetricKvRow("Keepalive", "${awg.keepalive} 秒")
                    if (awg.h1.isNotBlank() || awg.h2.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(p.cardElevated)
                                .padding(8.dp)
                        ) {
                            Text(
                                "H1=${awg.h1}  H2=${awg.h2}\nH3=${awg.h3}  H4=${awg.h4}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = p.inkMuted
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("实时调节内核 AWG MTU（1200–1500，保存即时生效）", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        listOf(1280, 1340, 1380, 1420).forEach { preset ->
                            FilterChip(
                                selected = mtuDraft == preset.toString(),
                                onClick = { mtuDraft = preset.toString() },
                                label = { SingleLineLabel("$preset") }
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = mtuDraft,
                            onValueChange = { mtuDraft = it.filter(Char::isDigit).take(4) },
                            label = { Text("MTU") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            contentPadding = CompactButtonPadding,
                            enabled = !state.kernelConfigBusy,
                            onClick = {
                                val m = mtuDraft.toIntOrNull()?.coerceIn(1200, 1500) ?: 1280
                                mtuDraft = m.toString()
                                val body = JSONObject().put("kernel_awg", JSONObject().put("mtu", m))
                                pendingConfirm = "更新内核 AWG MTU 为 $m（立即生效）" to body
                            }
                        ) { SingleLineLabel("应用 MTU") }
                    }
                }
            }

            // 3. OpenClash / Mihomo Core & UCI Switches
            item(key = "openclash_core") {
                val oc = cfg.openclashCore
                SignalCard {
                    SectionHeader(
                        title = "OpenClash / Mihomo 内核配置",
                        subtitle = oc.coreVersionStr.ifBlank { "未检测到 Mihomo 内核" }
                    )
                    MetricKvRow("内核架构 / 配置文件", "${oc.coreArch.ifBlank { "—" }}  ·  ${oc.configPath.substringAfterLast('/').ifBlank { "—" }}")
                    MetricKvRow("核心端口", "API ${oc.ports.cn} · HTTP ${oc.ports.http} · Mixed ${oc.ports.mixed} · DNS ${oc.ports.dns}")
                    if (oc.geoFiles.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(p.cardElevated)
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text("本地 Geo 规则库", style = MaterialTheme.typography.labelSmall, color = p.accent, fontWeight = FontWeight.Bold)
                            oc.geoFiles.forEach { g ->
                                Text(
                                    "${g.name}  ·  ${RouterApiParsers.formatBytes(g.size)}  ·  ${g.mtime}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = p.inkMuted
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Text("运行模式 (en_mode)", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    ) {
                        listOf("fake-ip" to "增强 Fake-IP", "fake-ip-tun" to "TUN 兼容", "fake-ip-mix" to "混合模式").forEach { (k, lbl) ->
                            FilterChip(
                                selected = enModeDraft == k,
                                onClick = { enModeDraft = k },
                                label = { SingleLineLabel(lbl) }
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Text("TUN 协议栈 (stack_type)", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    ) {
                        listOf("gvisor" to "gVisor (推荐)", "system" to "System", "mixed" to "Mixed").forEach { (k, lbl) ->
                            FilterChip(
                                selected = stackDraft == k,
                                onClick = { stackDraft = k },
                                label = { SingleLineLabel(lbl) }
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    ToggleSettingRow(
                        title = "绕过中国大陆 IP (china_ip_route)",
                        subtitle = "关闭时全部流量按规则经代理；如需国内应用/游戏同样走代理请保持关闭",
                        checked = chinaRouteDraft,
                        onCheckedChange = { chinaRouteDraft = it }
                    )
                    ToggleSettingRow(
                        title = "启用 UDP 流量转发 (enable_udp_proxy)",
                        subtitle = "游戏、语音与 QUIC 协议必需",
                        checked = udpProxyDraft,
                        onCheckedChange = { udpProxyDraft = it }
                    )
                    ToggleSettingRow(
                        title = "DNS 劫持转发 (enable_redirect_dns)",
                        subtitle = "配合 Dnsmasq 避免局域网 DNS 旁路泄漏",
                        checked = redirDnsDraft,
                        onCheckedChange = { redirDnsDraft = it }
                    )
                    ToggleSettingRow(
                        title = "屏蔽 IPv6 AAAA 解析 (filter_aaaa_dns)",
                        subtitle = "在纯 IPv4 隧道环境下减少 IPv6 超时与泄漏风险",
                        checked = filterAaaaOcDraft,
                        onCheckedChange = { filterAaaaOcDraft = it }
                    )
                    ToggleSettingRow(
                        title = "IPv6 代理 / IPv6 DNS",
                        subtitle = "仅当代理节点与上级网络完整支持 IPv6 时开启",
                        checked = ipv6Draft,
                        onCheckedChange = {
                            ipv6Draft = it
                            ipv6DnsDraft = it
                        }
                    )
                    ToggleSettingRow(
                        title = "仅代理常用端口 (common_ports)",
                        subtitle = "建议关闭，避免游戏与自定义端口被漏掉",
                        checked = commonPortsDraft,
                        onCheckedChange = { commonPortsDraft = it }
                    )
                    ToggleSettingRow(
                        title = "保存后若 OpenClash 运行中则自动重启生效",
                        subtitle = "当前若在纯内核 AWG 模式仅写入 UCI，不会启动 OpenClash",
                        checked = applyOpenClashNow,
                        onCheckedChange = { applyOpenClashNow = it }
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        enabled = !state.kernelConfigBusy,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val body = JSONObject().apply {
                                put("apply_openclash", applyOpenClashNow)
                                put("openclash_core", JSONObject().apply {
                                    put("en_mode", enModeDraft)
                                    put("stack_type", stackDraft)
                                    put("china_ip_route", chinaRouteDraft)
                                    put("enable_udp_proxy", udpProxyDraft)
                                    put("ipv6_enable", ipv6Draft)
                                    put("ipv6_dns", ipv6DnsDraft)
                                    put("enable_redirect_dns", redirDnsDraft)
                                    put("filter_aaaa_dns", filterAaaaOcDraft)
                                    put("common_ports", commonPortsDraft)
                                })
                            }
                            pendingConfirm = "写入 OpenClash 内核配置" to body
                        }
                    ) { Text("保存 OpenClash 内核配置") }
                }
            }

            // 4. Linux Sysctl Network Stack
            item(key = "sysctl") {
                val sy = cfg.sysctl
                val ctFrac = if (sy.conntrackMax > 0) (sy.conntrackCount.toFloat() / sy.conntrackMax.toFloat()).coerceIn(0f, 1f) else 0f
                SignalCard {
                    SectionHeader(
                        title = "Linux 内核网络栈 (Sysctl)",
                        subtitle = "拥塞控制、队列调度与连接追踪表（重启后通过 /etc/sysctl.d/99-oclink.conf 保持）"
                    )
                    MetricKvRow("队列调度 (default_qdisc)", sy.defaultQdisc)
                    MetricKvRow("连接追踪活跃数", "${sy.conntrackCount} / ${sy.conntrackMax} (${(ctFrac * 100).toInt()}%)")
                    LinearProgressIndicator(
                        progress = { ctFrac },
                        modifier = Modifier.fillMaxWidth().height(6.dp).padding(vertical = 4.dp).clip(RoundedCornerShape(3.dp)),
                        color = if (ctFrac > 0.8f) p.danger else p.accent,
                        trackColor = p.hairline
                    )
                    if (sy.tcpCcAvailable.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("TCP 拥塞控制算法（当前内核可用）", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                        ) {
                            sy.tcpCcAvailable.forEach { algo ->
                                FilterChip(
                                    selected = tcpCcDraft == algo,
                                    onClick = { tcpCcDraft = algo },
                                    label = { SingleLineLabel(algo) }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        listOf(16384, 30720, 65536, 131072).forEach { preset ->
                            FilterChip(
                                selected = ctMaxDraft == preset.toString(),
                                onClick = { ctMaxDraft = preset.toString() },
                                label = { SingleLineLabel("${preset / 1024}K") }
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = ctMaxDraft,
                            onValueChange = { ctMaxDraft = it.filter(Char::isDigit).take(6) },
                            label = { Text("nf_conntrack_max") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            contentPadding = CompactButtonPadding,
                            enabled = !state.kernelConfigBusy,
                            onClick = {
                                val cm = ctMaxDraft.toIntOrNull()?.coerceIn(8192, 262144) ?: sy.conntrackMax
                                ctMaxDraft = cm.toString()
                                val body = JSONObject().put("sysctl", JSONObject().apply {
                                    put("tcp_cc", tcpCcDraft)
                                    put("conntrack_max", cm)
                                })
                                pendingConfirm = "应用 Sysctl 内核网络参数 (TCP=$tcpCcDraft, Conntrack=$cm)" to body
                            }
                        ) { SingleLineLabel("应用 Sysctl") }
                    }
                }
            }

            // 5. Dnsmasq DNS Engine
            item(key = "dnsmasq") {
                val dm = cfg.dnsmasq
                SignalCard {
                    SectionHeader(
                        title = "Dnsmasq 底层解析参数",
                        subtitle = "当前上游：${dm.servers.ifBlank { "跟随 WAN" }} · EDNS ${dm.ednsPacketMax}B"
                    )
                    MetricKvRow("noresolv / dns_redirect", "${if (dm.noresolv) "开启" else "关闭"}  /  ${if (dm.dnsRedirect) "开启" else "关闭"}")
                    ToggleSettingRow(
                        title = "过滤 IPv6 AAAA 记录 (filter_aaaa)",
                        subtitle = "纯 IPv4 隧道无 IPv6 出口时强烈建议开启，避免 Android/Google 应用先连不可达 IPv6 导致报错或慢回落",
                        checked = dmFilterAaaa,
                        onCheckedChange = { dmFilterAaaa = it }
                    )
                    ToggleSettingRow(
                        title = "DNS 重绑定保护 (rebind_protection)",
                        subtitle = "防止公网域名解析到内网私有 IP 造成安全风险",
                        checked = dmRebind,
                        onCheckedChange = { dmRebind = it }
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("最小缓存 TTL (min_cache_ttl，过高如 3600s 易缓存过期 Google/CDN IP，推荐 0 或 60)", style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp)
                    ) {
                        listOf(0 to "0s (遵循上游)", 60 to "60s (推荐)", 300 to "300s", 3600 to "3600s").forEach { (sec, lbl) ->
                            FilterChip(
                                selected = dmMinTtl == sec.toString(),
                                onClick = { dmMinTtl = sec.toString() },
                                label = { SingleLineLabel(lbl) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = dmCache,
                            onValueChange = { dmCache = it.filter(Char::isDigit).take(5) },
                            label = { Text("缓存条数 (0–10000)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = dmMinTtl,
                            onValueChange = { dmMinTtl = it.filter(Char::isDigit).take(4) },
                            label = { Text("最小 TTL (0–3600s)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        contentPadding = CompactButtonPadding,
                        enabled = !state.kernelConfigBusy,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val cs = dmCache.toIntOrNull()?.coerceIn(0, 10000) ?: 0
                            val ttl = dmMinTtl.toIntOrNull()?.coerceIn(0, 3600) ?: 60
                            dmCache = cs.toString()
                            dmMinTtl = ttl.toString()
                            val body = JSONObject().put("dnsmasq", JSONObject().apply {
                                put("filter_aaaa", dmFilterAaaa)
                                put("rebind_protection", dmRebind)
                                put("cachesize", cs)
                                put("min_cache_ttl", ttl)
                            })
                            pendingConfirm = "保存 Dnsmasq 配置（filter_aaaa=$dmFilterAaaa, cache=$cs, min_ttl=${ttl}s）并重启解析服务" to body
                        }
                    ) { SingleLineLabel("保存 DNS 配置并重启 Dnsmasq") }
                }
            }
        }
    }

    pendingConfirm?.let { (desc, payload) ->
        TwoStepConfirmDialog(
            title = "确认修改路由器底层配置？",
            body = "$desc\n\n提交后路由器将自动重载对应模块并回读核验。",
            confirmLabel = "确认应用",
            checkboxLabel = "我了解修改底层网络参数可能引起短暂波动",
            danger = false,
            onDismiss = { pendingConfirm = null },
            onConfirm = {
                pendingConfirm = null
                state.saveKernelConfig(payload, desc)
            }
        )
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val p = LocalSignalPalette.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = p.ink, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = p.inkFaint)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
