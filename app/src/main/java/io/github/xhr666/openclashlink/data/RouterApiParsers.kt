package io.github.xhr666.openclashlink.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import java.util.Locale

/**
 * Pure JVM JSON parsers for OpenClash Link v2 Router Control API.
 * Strictly typed, tolerant of missing fields, explicit on ok=false errors.
 */
object RouterApiParsers {

    fun decodeBase64Utf8(b64: String?): String {
        if (b64.isNullOrBlank()) return ""
        return try {
            String(Base64.getMimeDecoder().decode(b64.trim()), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    fun requireOk(body: String): JSONObject {
        if (body.isBlank()) throw ApiError("控制端返回空响应", code = "EMPTY_BODY")
        val obj = try {
            JSONObject(body)
        } catch (e: Exception) {
            throw ApiError("控制端响应不是有效 JSON: ${body.take(120)}", code = "BAD_JSON")
        }
        if (!obj.optBoolean("ok", false)) {
            val msg = obj.optString("error", "控制端返回错误").ifBlank { "控制端返回错误" }
            val code = obj.optString("code", "ERR_UNKNOWN")
            val stage = obj.optString("stage", "")
            val retryable = obj.optBoolean("retryable", true)
            val rolledBack = obj.optBoolean("rolled_back", false)
            val log = decodeBase64Utf8(obj.optString("log_b64", ""))
            throw ApiError(
                message = if (log.isBlank()) msg else "$msg\n$log",
                code = code,
                stage = stage,
                retryable = retryable,
                rolledBack = rolledBack,
                log = log
            )
        }
        return obj
    }

    fun parseLeakGuard(obj: JSONObject?): LeakGuardSnapshot {
        if (obj == null) return LeakGuardSnapshot()
        return LeakGuardSnapshot(
            mode = obj.optString("mode", obj.optString("lg_mode", "")),
            leakState = obj.optString("leak_state", "UNKNOWN"),
            blocked = obj.optBoolean("blocked", false),
            manualBlock = obj.optBoolean("manual_block", false),
            recoverable = obj.optBoolean("recoverable", false),
            readOnly = obj.optBoolean("read_only", !obj.optBoolean("auto_block", false)),
            autoBlock = obj.optBoolean("auto_block", false),
            autoCheck = obj.optBoolean("auto_check", true),
            checkInterval = obj.optInt("check_interval", 30),
            dryRun = obj.optBoolean("dry_run", false),
            proxySource = obj.optString("proxy_source", ""),
            proxyChain = obj.optString("proxy_chain", ""),
            proxyNode = obj.optString("proxy_node", ""),
            egressIp = obj.optString("egress_ip", ""),
            egressLoc = obj.optString("egress_loc", ""),
            egressCity = obj.optString("egress_city", ""),
            dnsIp = obj.optString("dns_ip", ""),
            dnsGeo = obj.optString("dns_geo", ""),
            dnsProbeOk = obj.optBoolean("dns_probe_ok", true),
            awgHandshakeAge = obj.optInt("awg_handshake_age", -1),
            mismatch = obj.optBoolean("mismatch", false),
            mismatchCount = obj.optInt("mismatch_count", 0),
            rxBps = obj.optLong("rx_bps", 0L),
            txBps = obj.optLong("tx_bps", 0L),
            ts = obj.optLong("ts", 0L)
        )
    }

    fun parseModeStatus(obj: JSONObject): ModeStatus {
        return ModeStatus(
            mode = ProxyMode.fromWire(obj.optString("mode", "direct")),
            awgUp = obj.optBoolean("awg_up", false),
            awgProfile = obj.optString("awg_profile", ""),
            awgEndpoint = obj.optString("awg_endpoint", ""),
            awgHandshakeAge = obj.optInt("awg_handshake_age", -1),
            awgTransport = AwgTransport.fromWire(obj.optString("awg_transport", "direct")),
            awgFecRunning = obj.optBoolean("awg_fec_running", false),
            awgUdp2rawRunning = obj.optBoolean("awg_udp2raw_running", false),
            openclashUp = obj.optBoolean("openclash_up", false),
            leakguardUp = obj.optBoolean("leakguard_up", false),
            tunUp = obj.optBoolean("tun_up", false),
            enMode = obj.optString("en_mode", ""),
            mainSelect = obj.optString("main_select", ""),
            vpsSelect = obj.optString("vps_select", ""),
            airportSelect = obj.optString("airport_select", ""),
            dnsServers = obj.optString("dns_servers", ""),
            dnsHijackActive = obj.optBoolean("dns_hijack_active", false),
            chinaIpRoute = obj.optString("china_ip_route", "0").ifBlank { "0" },
            canRollback = obj.optBoolean("can_rollback", false),
            companionVersion = obj.optString("companion_version", ""),
            leakguard = parseLeakGuard(obj.optJSONObject("leakguard"))
        )
    }

    fun parseModeTask(obj: JSONObject): ModeSwitchTask {
        return ModeSwitchTask(
            taskId = obj.optString("task_id", ""),
            from = obj.optString("from", ""),
            to = obj.optString("to", ""),
            state = obj.optString("state", "idle"),
            stage = obj.optString("stage", ""),
            progress = obj.optInt("progress", 0),
            message = obj.optString("message", ""),
            error = obj.optString("error", ""),
            rolledBack = obj.optBoolean("rolled_back", false)
        )
    }

    fun parseAwgTransportStatus(obj: JSONObject): AwgTransportStatus {
        return AwgTransportStatus(
            transport = AwgTransport.fromWire(obj.optString("transport", "direct")),
            fecAvailable = obj.optBoolean("fec_available", false),
            faketcpAvailable = obj.optBoolean("faketcp_available", false),
            fecRunning = obj.optBoolean("fec_running", false),
            udp2rawRunning = obj.optBoolean("udp2raw_running", false),
            fecServer = obj.optString("fec_server", ""),
            rawServer = obj.optString("raw_server", ""),
            fecMode = obj.optInt("fec_mode", 0),
            fecParam = obj.optString("fec_param", "20:10").ifBlank { "20:10" },
            fecTimeout = obj.optInt("fec_timeout", 8),
            fecInterval = obj.optString("fec_interval", ""),
            fecMtu = obj.optInt("fec_mtu", 0),
            fecSockBuf = obj.optInt("fec_sock_buf", 2048),
            directEndpoint = obj.optString("direct_endpoint", ""),
            hasKey = obj.optBoolean("has_key", false)
        )
    }

    fun parseAwgProfiles(obj: JSONObject): List<AwgProfile> {
        val arr = obj.optJSONArray("profiles") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val p = arr.optJSONObject(i) ?: return@mapNotNull null
            AwgProfile(
                id = p.optString("id", ""),
                label = p.optString("label", p.optString("id", "")),
                endpoint = p.optString("endpoint", ""),
                publicKey = p.optString("public_key", ""),
                address = p.optString("address", ""),
                dns = p.optString("dns", ""),
                mtu = p.optInt("mtu", 1280),
                enabled = p.optBoolean("enabled", true),
                active = p.optBoolean("active", false),
                jc = p.optInt("jc", 0),
                jmin = p.optInt("jmin", 0),
                jmax = p.optInt("jmax", 0),
                s1 = p.optInt("s1", 0),
                s2 = p.optInt("s2", 0),
                s3 = p.optInt("s3", 0),
                s4 = p.optInt("s4", 0),
                h1 = p.optString("h1", ""),
                h2 = p.optString("h2", ""),
                h3 = p.optString("h3", ""),
                h4 = p.optString("h4", ""),
                keepalive = p.optInt("keepalive", 25)
            )
        }
    }

    fun parseAirportList(obj: JSONObject): AirportListResult {
        val arr = obj.optJSONArray("sources")
        val list = if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { i ->
            val s = arr.optJSONObject(i) ?: return@mapNotNull null
            AirportSource(
                id = s.optString("id", ""),
                name = s.optString("name", ""),
                urlMasked = s.optString("url_masked", "***"),
                ua = s.optString("ua", "ClashMeta/1.19.33; mihomo/1.19.33"),
                updateInterval = s.optInt("update_interval", 86400),
                enabled = s.optBoolean("enabled", true),
                lastUpdated = s.optLong("last_updated", 0L),
                nodeCount = s.optInt("node_count", 0),
                lastError = s.optString("last_error", ""),
                userinfo = s.optString("userinfo", ""),
                hasAesKey = s.optBoolean("has_aes_key", false),
                hasAgeKey = s.optBoolean("has_age_key", false)
            )
        }
        return AirportListResult(
            builtinNodeCount = obj.optInt("builtin_node_count", 0),
            sources = list
        )
    }

    fun parseVpsProvider(obj: JSONObject): VpsProviderState {
        return VpsProviderState(
            openclashRunning = obj.optBoolean("openclash_running", false),
            yaml = decodeBase64Utf8(obj.optString("yaml_b64", "")),
            nodes = toStringList(obj.optJSONArray("all")),
            current = decodeBase64Utf8(obj.optString("now_b64", "")),
            placeholder = obj.optBoolean("placeholder", false),
            log = decodeBase64Utf8(obj.optString("log_b64", ""))
        )
    }

    fun parseLeakGuardConfig(obj: JSONObject): LeakGuardConfig {
        return LeakGuardConfig(
            checkInterval = obj.optInt("check_interval", 30),
            autoCheck = obj.optBoolean("auto_check", true),
            autoBlock = obj.optBoolean("auto_block", false),
            dryRun = obj.optBoolean("dry_run", false),
            graceSeconds = obj.optInt("grace_seconds", 30),
            allowSeconds = obj.optInt("allow_seconds", 600)
        )
    }

    fun parseConfigList(obj: JSONObject): List<RouterConfigItem> {
        val arr = obj.optJSONArray("configs") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val c = arr.optJSONObject(i) ?: return@mapNotNull null
            RouterConfigItem(
                name = c.optString("name", ""),
                size = c.optLong("size", 0L),
                mtime = c.optString("mtime", ""),
                active = c.optBoolean("active", false)
            )
        }
    }

    fun parseAclState(obj: JSONObject): AclState {
        return AclState(
            mode = if (obj.optString("mode", "black") == "white") "white" else "black",
            blackIps = toStringList(obj.optJSONArray("black_ips")).toSet(),
            blackMacs = toStringList(obj.optJSONArray("black_macs")).toSet(),
            whiteIps = toStringList(obj.optJSONArray("white_ips")).toSet(),
            whiteMacs = toStringList(obj.optJSONArray("white_macs")).toSet(),
            leases = parseLeases(obj.optJSONArray("leases"))
        )
    }

    fun parseGuardList(obj: JSONObject): GuardListState {
        return GuardListState(
            allowIps = toStringList(obj.optJSONArray("allow_ips")).toSet(),
            blockIps = toStringList(obj.optJSONArray("block_ips")).toSet(),
            leases = parseLeases(obj.optJSONArray("leases"))
        )
    }

    fun parseRouterOverview(obj: JSONObject): RouterOverview {
        val mArr = obj.optJSONArray("mounts")
        val mounts = if (mArr == null) emptyList() else (0 until mArr.length()).mapNotNull { i ->
            val m = mArr.optJSONObject(i) ?: return@mapNotNull null
            StorageMount(
                mount = m.optString("mount", ""),
                fs = m.optString("fs", ""),
                totalKb = m.optLong("total_kb", 0L),
                usedKb = m.optLong("used_kb", 0L),
                availKb = m.optLong("avail_kb", 0L),
                usePct = m.optInt("use_pct", 0)
            )
        }
        return RouterOverview(
            hostname = obj.optString("hostname", "OpenWrt"),
            model = obj.optString("model", ""),
            version = obj.optString("version", ""),
            kernel = obj.optString("kernel", ""),
            uptimeSec = obj.optLong("uptime_sec", 0L),
            load = toStringList(obj.optJSONArray("load")),
            cpuCores = obj.optInt("cpu_cores", 1),
            cpuPct = obj.optInt("cpu_pct", 0),
            tempC = obj.optDouble("temp_c", 0.0),
            memTotalKb = obj.optLong("mem_total_kb", 0L),
            memFreeKb = obj.optLong("mem_free_kb", 0L),
            memAvailKb = obj.optLong("mem_avail_kb", 0L),
            memBuffersKb = obj.optLong("mem_buffers_kb", 0L),
            memCachedKb = obj.optLong("mem_cached_kb", 0L),
            lanIp = obj.optString("lan_ip", ""),
            wanIp = obj.optString("wan_ip", ""),
            clientCount = obj.optInt("client_count", 0),
            mounts = mounts
        )
    }

    fun parseInterfaces(obj: JSONObject): List<RouterInterface> {
        val arr = obj.optJSONArray("interfaces") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val x = arr.optJSONObject(i) ?: return@mapNotNull null
            RouterInterface(
                name = x.optString("name", ""),
                state = x.optString("state", "unknown"),
                mtu = x.optInt("mtu", 0),
                mac = x.optString("mac", ""),
                ipv4 = x.optString("ipv4", ""),
                ipv6 = x.optString("ipv6", ""),
                rxBytes = x.optLong("rx_bytes", 0L),
                txBytes = x.optLong("tx_bytes", 0L),
                rxPackets = x.optLong("rx_packets", 0L),
                txPackets = x.optLong("tx_packets", 0L)
            )
        }
    }

    fun parseClients(obj: JSONObject): List<RouterClient> {
        val arr = obj.optJSONArray("clients") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val c = arr.optJSONObject(i) ?: return@mapNotNull null
            RouterClient(
                ip = c.optString("ip", ""),
                mac = c.optString("mac", ""),
                host = c.optString("host", ""),
                expires = c.optLong("expires", 0L),
                state = c.optString("state", ""),
                wifiBand = c.optString("wifi_band", ""),
                signalDbm = c.optInt("signal_dbm", 0),
                rxRate = c.optString("rx_rate", ""),
                txRate = c.optString("tx_rate", "")
            )
        }
    }

    fun parseWifi(obj: JSONObject): List<RouterWifiRadio> {
        val arr = obj.optJSONArray("radios") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val r = arr.optJSONObject(i) ?: return@mapNotNull null
            RouterWifiRadio(
                section = r.optString("section", ""),
                device = r.optString("device", ""),
                band = r.optString("band", ""),
                channel = r.optString("channel", ""),
                ssid = r.optString("ssid", ""),
                encryption = r.optString("encryption", ""),
                enabled = r.optBoolean("enabled", false),
                clients = r.optInt("clients", 0)
            )
        }
    }

    fun parseRouting(obj: JSONObject): RouterRouting = RouterRouting(
        rules = obj.optString("rules", ""),
        main = obj.optString("main", ""),
        table200 = obj.optString("table200", "")
    )

    fun parseFirewall(obj: JSONObject): RouterFirewall = RouterFirewall(
        defaults = obj.optString("defaults", ""),
        zones = obj.optString("zones", ""),
        rules = obj.optString("rules", ""),
        nftTables = obj.optString("nft_tables", "")
    )

    fun parseDns(obj: JSONObject): RouterDnsInfo = RouterDnsInfo(
        servers = obj.optString("servers", ""),
        noresolv = obj.optBoolean("noresolv", false),
        uciDnsRedirect = obj.optBoolean("uci_dns_redirect", false),
        fwDnsHijack = obj.optBoolean("fw_dns_hijack", false),
        filterAaaa = obj.optBoolean("filter_aaaa", false),
        cachesize = obj.optInt("cachesize", 0)
    )

    fun parseServices(obj: JSONObject): List<RouterServiceItem> {
        val arr = obj.optJSONArray("services") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val s = arr.optJSONObject(i) ?: return@mapNotNull null
            RouterServiceItem(
                name = s.optString("name", ""),
                enabled = s.optBoolean("enabled", false),
                running = s.optBoolean("running", false),
                controllable = s.optBoolean("controllable", false)
            )
        }
    }

    fun parseBackups(obj: JSONObject): List<RouterBackupItem> {
        val arr = obj.optJSONArray("backups") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val b = arr.optJSONObject(i) ?: return@mapNotNull null
            RouterBackupItem(
                name = b.optString("name", ""),
                size = b.optLong("size", 0L),
                mtime = b.optString("mtime", "")
            )
        }
    }

    fun parseSpeedProbe(obj: JSONObject): SpeedProbeResult = SpeedProbeResult(
        target = obj.optString("target", ""),
        lossPct = obj.optInt("loss_pct", 100),
        avgMs = obj.optString("avg_ms", ""),
        raw = obj.optString("raw", "")
    )

    fun parseKernelConfig(obj: JSONObject): RouterKernelConfig {
        val fw = obj.optJSONObject("firewall") ?: JSONObject()
        val sy = obj.optJSONObject("sysctl") ?: JSONObject()
        val awg = obj.optJSONObject("kernel_awg") ?: JSONObject()
        val oc = obj.optJSONObject("openclash_core") ?: JSONObject()
        val ports = oc.optJSONObject("ports") ?: JSONObject()
        val dm = obj.optJSONObject("dnsmasq") ?: JSONObject()
        val geoArr = oc.optJSONArray("geo_files")
        val geoFiles = if (geoArr == null) emptyList() else (0 until geoArr.length()).mapNotNull { i ->
            val g = geoArr.optJSONObject(i) ?: return@mapNotNull null
            GeoFileItem(
                name = g.optString("name", ""),
                size = g.optLong("size", 0L),
                mtime = g.optString("mtime", "")
            )
        }
        return RouterKernelConfig(
            firewall = FirewallKernelConfig(
                flowOffloading = fw.optBoolean("flow_offloading", false),
                flowOffloadingHw = fw.optBoolean("flow_offloading_hw", false),
                fullcone = fw.optBoolean("fullcone", true),
                synFlood = fw.optBoolean("syn_flood", true),
                dnsHijack = fw.optBoolean("dns_hijack", true)
            ),
            sysctl = SysctlKernelConfig(
                tcpCc = sy.optString("tcp_cc", "cubic"),
                tcpCcAvailable = toStringList(sy.optJSONArray("tcp_cc_available")),
                defaultQdisc = sy.optString("default_qdisc", "fq_codel"),
                conntrackMax = sy.optInt("conntrack_max", 30720),
                conntrackCount = sy.optInt("conntrack_count", 0),
                ipForward = sy.optBoolean("ip_forward", true)
            ),
            kernelAwg = KernelAwgConfig(
                moduleLoaded = awg.optBoolean("module_loaded", false),
                iface = awg.optString("iface", ""),
                active = awg.optBoolean("active", false),
                mtu = awg.optInt("mtu", 1280),
                listenPort = awg.optInt("listen_port", 0),
                handshakeAge = awg.optInt("handshake_age", -1),
                jc = awg.optInt("jc", 0),
                jmin = awg.optInt("jmin", 0),
                jmax = awg.optInt("jmax", 0),
                s1 = awg.optInt("s1", 0),
                s2 = awg.optInt("s2", 0),
                s3 = awg.optInt("s3", 0),
                s4 = awg.optInt("s4", 0),
                h1 = awg.optString("h1", ""),
                h2 = awg.optString("h2", ""),
                h3 = awg.optString("h3", ""),
                h4 = awg.optString("h4", ""),
                keepalive = awg.optInt("keepalive", 25)
            ),
            openclashCore = OpenClashCoreConfig(
                coreVersionStr = oc.optString("core_version_str", ""),
                coreArch = oc.optString("core_arch", ""),
                configPath = oc.optString("config_path", ""),
                enMode = oc.optString("en_mode", "fake-ip"),
                stackType = oc.optString("stack_type", "gvisor"),
                chinaIpRoute = oc.optBoolean("china_ip_route", false),
                enableUdpProxy = oc.optBoolean("enable_udp_proxy", true),
                ipv6Enable = oc.optBoolean("ipv6_enable", false),
                ipv6Dns = oc.optBoolean("ipv6_dns", false),
                enableRedirectDns = oc.optBoolean("enable_redirect_dns", true),
                filterAaaaDns = oc.optBoolean("filter_aaaa_dns", false),
                commonPorts = oc.optBoolean("common_ports", false),
                ports = OpenClashPorts(
                    cn = ports.optInt("cn", 9090),
                    http = ports.optInt("http", 7890),
                    socks = ports.optInt("socks", 7891),
                    mixed = ports.optInt("mixed", 7893),
                    dns = ports.optInt("dns", 7874),
                    tproxy = ports.optInt("tproxy", 7895)
                ),
                geoFiles = geoFiles
            ),
            dnsmasq = DnsmasqConfig(
                filterAaaa = dm.optBoolean("filter_aaaa", false),
                rebindProtection = dm.optBoolean("rebind_protection", true),
                noresolv = dm.optBoolean("noresolv", false),
                dnsRedirect = dm.optBoolean("dns_redirect", false),
                cachesize = dm.optInt("cachesize", 0),
                minCacheTtl = dm.optInt("min_cache_ttl", 0),
                ednsPacketMax = dm.optInt("ednspacket_max", 1232),
                servers = dm.optString("servers", "")
            )
        )
    }

    fun parseProxyGroups(proxiesRoot: JSONObject): List<ProxyGroupInfo> {
        val proxies = proxiesRoot.optJSONObject("proxies") ?: return emptyList()
        val keys = proxies.names() ?: return emptyList()
        val groupTypes = setOf("Selector", "URLTest", "Fallback", "LoadBalance", "Relay")
        val priority = listOf("Main-Select", "VPS-Select", "Airport-Select", "GLOBAL")
        val groups = mutableListOf<ProxyGroupInfo>()
        for (i in 0 until keys.length()) {
            val name = keys.optString(i, "")
            val p = proxies.optJSONObject(name) ?: continue
            val type = p.optString("type", "")
            if (type !in groupTypes) continue
            val all = toStringList(p.optJSONArray("all"))
            groups.add(ProxyGroupInfo(name = name, type = type, now = p.optString("now", ""), all = all))
        }
        return groups.sortedWith(compareBy<ProxyGroupInfo> { g ->
            val idx = priority.indexOf(g.name)
            if (idx >= 0) idx else 100
        }.thenBy { it.name })
    }

    private fun parseLeases(arr: JSONArray?): List<DeviceLease> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val l = arr.optJSONObject(i) ?: return@mapNotNull null
            DeviceLease(
                ip = l.optString("ip", ""),
                mac = l.optString("mac", ""),
                host = l.optString("host", "")
            )
        }
    }

    private fun toStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val s = arr.optString(i, "")
            s.ifEmpty { null }
        }
    }

    /** Format byte rate consistently for tabular displays. */
    fun formatRate(bps: Long): String {
        val v = bps.coerceAtLeast(0L).toDouble()
        return when {
            v < 1024 -> String.format(Locale.US, "%.0f B/s", v)
            v < 1024 * 1024 -> String.format(Locale.US, "%.1f KB/s", v / 1024.0)
            else -> String.format(Locale.US, "%.2f MB/s", v / 1024.0 / 1024.0)
        }
    }

    fun formatBytes(bytes: Long): String {
        val v = bytes.coerceAtLeast(0L).toDouble()
        return when {
            v < 1024 -> "${bytes} B"
            v < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", v / 1024.0)
            v < 1024.0 * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", v / 1024.0 / 1024.0)
            else -> String.format(Locale.US, "%.2f GB", v / 1024.0 / 1024.0 / 1024.0)
        }
    }

    fun formatInterval(seconds: Int): String = when {
        seconds <= 0 -> "仅手动"
        seconds % 86400 == 0 -> "每 ${seconds / 86400} 天"
        seconds % 3600 == 0 -> "每 ${seconds / 3600} 小时"
        else -> "每 ${seconds / 60} 分钟"
    }

    /**
     * Validates a single IPv4 / IPv4 CIDR / IPv6 / IPv6 CIDR entry for allow_ips, block_ips, and ACL lists.
     */
    fun isValidIpOrCidr(raw: String): Boolean {
        val s = raw.trim()
        if (s.isEmpty() || s.length > 64) return false
        if (s.any { it.isWhitespace() || it == ',' || it == ';' }) return false
        val slash = s.indexOf('/')
        val addrPart = if (slash >= 0) s.substring(0, slash) else s
        val prefixPart = if (slash >= 0) s.substring(slash + 1) else null
        if (addrPart.isEmpty()) return false
        val isV4 = addrPart.contains('.') && !addrPart.contains(':')
        val isV6 = addrPart.contains(':') && !addrPart.contains('.')
        if (!isV4 && !isV6) return false
        if (isV4) {
            val octets = addrPart.split('.')
            if (octets.size != 4) return false
            for (o in octets) {
                if (o.isEmpty() || o.length > 3 || !o.all { it.isDigit() }) return false
                val v = o.toIntOrNull() ?: return false
                if (v !in 0..255) return false
            }
            if (prefixPart != null) {
                if (prefixPart.isEmpty() || !prefixPart.all { it.isDigit() }) return false
                val p = prefixPart.toIntOrNull() ?: return false
                if (p !in 0..32) return false
            }
            return true
        }
        // Basic IPv6 structural validation
        if (addrPart.count { it == ':' } < 2 || addrPart.contains(":::")) return false
        if (addrPart.split("::").size > 2) return false
        val groups = addrPart.split(':').filter { it.isNotEmpty() }
        if (groups.size > 8) return false
        if (groups.any { g -> g.length > 4 || !g.all { c -> c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F' } }) return false
        if (prefixPart != null) {
            if (prefixPart.isEmpty() || !prefixPart.all { it.isDigit() }) return false
            val p = prefixPart.toIntOrNull() ?: return false
            if (p !in 0..128) return false
        }
        return true
    }

    /**
     * Parses a standard AmneziaWG / WireGuard `.conf` INI text into normalized lowercase keys
     * (privatekey, publickey, endpoint, address, dns, mtu, persistentkeepalive, jc, jmin, jmax, s1..s4, h1..h4).
     */
    fun parseAwgConfText(raw: String): Map<String, String> {
        val out = linkedMapOf<String, String>()
        for (rawLine in raw.lineSequence()) {
            val line = rawLine.substringBefore('#').trim()
            if (line.isEmpty() || line.startsWith("[")) continue
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val k = line.substring(0, eq).trim().lowercase(Locale.ROOT)
            var v = line.substring(eq + 1).trim()
            if (k == "address" || k == "dns") {
                v = v.substringBefore(',').trim()
            }
            if (k.isNotEmpty() && v.isNotEmpty()) {
                out[k] = v
            }
        }
        return out
    }

    /**
     * Normalizes user-entered router URLs, properly bracketing bare IPv6 literals even when a path is present.
     */
    fun normalizeRouterUrl(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return ""
        if (!s.startsWith("http://", ignoreCase = true) && !s.startsWith("https://", ignoreCase = true)) {
            val slashIdx = s.indexOf('/')
            val hostPart = if (slashIdx >= 0) s.substring(0, slashIdx) else s
            val pathPart = if (slashIdx >= 0) s.substring(slashIdx) else ""
            s = if (hostPart.count { it == ':' } >= 2 && !hostPart.startsWith("[")) {
                "http://[$hostPart]$pathPart"
            } else {
                "http://$s"
            }
        }
        return s.trimEnd('/')
    }

    fun formatUptime(sec: Long): String {
        if (sec <= 0) return "—"
        val d = sec / 86400
        val h = (sec % 86400) / 3600
        val m = (sec % 3600) / 60
        return buildString {
            if (d > 0) append("${d}天 ")
            if (h > 0 || d > 0) append("${h}小时 ")
            append("${m}分钟")
        }.trim()
    }
}
