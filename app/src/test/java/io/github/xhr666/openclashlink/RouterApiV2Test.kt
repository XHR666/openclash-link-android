package io.github.xhr666.openclashlink

import io.github.xhr666.openclashlink.data.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.atomic.AtomicReference

class RouterApiV2Test {

    private class MiniHttpStub(
        private val handler: (method: String, pathAndQuery: String, headers: Map<String, String>) -> String
    ) : AutoCloseable {
        private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val port: Int get() = server.localPort
        @Volatile private var running = true
        private val thread = Thread {
            while (running) {
                try {
                    val sock = server.accept()
                    sock.soTimeout = 3000
                    sock.use { s ->
                        val reader = BufferedReader(InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8))
                        val reqLine = reader.readLine() ?: return@use
                        val parts = reqLine.split(" ")
                        val method = parts.getOrElse(0) { "GET" }
                        val target = parts.getOrElse(1) { "/" }
                        val headers = LinkedHashMap<String, String>()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            val idx = line.indexOf(':')
                            if (idx > 0) {
                                headers[line.substring(0, idx).trim().lowercase()] =
                                    line.substring(idx + 1).trim()
                            }
                        }
                        val body = handler(method, target, headers).toByteArray(StandardCharsets.UTF_8)
                        val out = s.getOutputStream()
                        val respHead = "HTTP/1.1 200 OK\r\n" +
                            "Content-Type: application/json\r\n" +
                            "Content-Length: ${body.size}\r\n" +
                            "Connection: close\r\n\r\n"
                        out.write(respHead.toByteArray(StandardCharsets.US_ASCII))
                        out.write(body)
                        out.flush()
                    }
                } catch (_: SocketException) {
                    break
                } catch (_: Exception) {
                }
            }
        }.apply { isDaemon = true; start() }

        override fun close() {
            running = false
            try { server.close() } catch (_: Exception) {}
            try { thread.join(500) } catch (_: Exception) {}
        }
    }

    @Test
    fun requireOkDecodesStructuredErrorAndLog() {
        val logB64 = Base64.getEncoder().encodeToString("mihomo syntax line 3".toByteArray())
        val raw = """{"ok":false,"error":"校验失败","code":"VALIDATE_FAILED","stage":"validate","retryable":false,"rolled_back":true,"log_b64":"$logB64"}"""
        try {
            RouterApiParsers.requireOk(raw)
            fail("Expected ApiError")
        } catch (e: ApiError) {
            assertEquals("VALIDATE_FAILED", e.code)
            assertEquals("validate", e.stage)
            assertFalse(e.retryable)
            assertTrue(e.rolledBack)
            assertTrue(e.message.contains("校验失败"))
            assertTrue(e.message.contains("mihomo syntax line 3"))
        }
    }

    @Test
    fun parseModeStatusHandlesAwgAndReadOnlyLeakGuard() {
        val json = JSONObject("""
            {
              "ok":true,"mode":"awg","awg_up":true,"awg_profile":"primary-vps",
              "awg_endpoint":"203.0.113.10:51820","awg_handshake_age":18,
              "openclash_up":false,"leakguard_up":true,"tun_up":false,
              "dns_servers":"10.0.0.1","dns_hijack_active":true,"china_ip_route":"0","can_rollback":true,
              "leakguard":{"mode":"awg","leak_state":"OK","blocked":false,"read_only":true,"auto_block":false,"auto_check":true,"check_interval":30,"egress_ip":"203.0.113.10","egress_loc":"JP","dns_ip":"203.0.113.10","dns_geo":"JP","rx_bps":123456,"tx_bps":65432}
            }
        """.trimIndent())
        val ms = RouterApiParsers.parseModeStatus(json)
        assertEquals(ProxyMode.AWG, ms.mode)
        assertTrue(ms.awgUp)
        assertFalse(ms.openclashUp)
        assertTrue(ms.dnsHijackActive)
        assertTrue(ms.canRollback)
        assertEquals(18, ms.awgHandshakeAge)
        assertEquals("OK", ms.leakguard.leakState)
        assertTrue(ms.leakguard.readOnly)
        assertFalse(ms.leakguard.autoBlock)
        assertEquals(30, ms.leakguard.checkInterval)
        assertEquals(123456L, ms.leakguard.rxBps)
    }

    @Test
    fun parseProxyGroupsPrioritizesCoreGroups() {
        val root = JSONObject("""
            {"proxies":{
              "Z-Custom":{"type":"Selector","now":"A","all":["A","B"]},
              "Airport-Select":{"type":"Selector","now":"JP-2","all":["JP-1","JP-2"]},
              "Main-Select":{"type":"Selector","now":"VPS-Select","all":["Airport-Select","VPS-Select"]},
              "VPS-Select":{"type":"Selector","now":"VPS-Hy2","all":["VPS-Hy2"]},
              "VPS-Hy2":{"type":"Hysteria2"}
            }}
        """.trimIndent())
        val groups = RouterApiParsers.parseProxyGroups(root)
        assertEquals(listOf("Main-Select", "VPS-Select", "Airport-Select", "Z-Custom"), groups.map { it.name })
    }

    @Test
    fun parseRouterOverviewAndStyleBResources() {
        val ov = RouterApiParsers.parseRouterOverview(JSONObject("""
            {"ok":true,"hostname":"OpenWrt","model":"Generic ARM64 Router","version":"25.12.0","kernel":"6.12.0",
             "uptime_sec":90061,"load":["0.05","0.08","0.04"],"cpu_cores":2,"cpu_pct":12,"temp_c":54.5,
             "mem_total_kb":489616,"mem_avail_kb":280000,"lan_ip":"192.168.1.1/24","wan_ip":"198.51.100.2/24","client_count":1,
             "mounts":[{"mount":"/overlay","fs":"/dev/fitrw","total_kb":287846,"used_kb":227942,"avail_kb":59904,"use_pct":79}]}
        """.trimIndent()))
        assertEquals("Generic ARM64 Router", ov.model)
        assertEquals(12, ov.cpuPct)
        assertEquals(54.5, ov.tempC, 0.01)
        assertEquals(1, ov.mounts.size)
        assertEquals("1天 1小时 1分钟", RouterApiParsers.formatUptime(ov.uptimeSec))

        val awgs = RouterApiParsers.parseAwgProfiles(JSONObject("""
            {"ok":true,"active":"primary-vps","profiles":[
              {"id":"primary-vps","label":"Primary VPS","endpoint":"203.0.113.10:51820","address":"10.0.0.2/24","mtu":1280,"dns":"10.0.0.1","public_key":"PUBKEY==","active":true,"jc":4,"s3":12,"s4":8}
            ]}
        """.trimIndent()))
        assertEquals(1, awgs.size)
        assertEquals("primary-vps", awgs[0].id)
        assertEquals(12, awgs[0].s3)
        assertTrue(awgs[0].active)

        val aps = RouterApiParsers.parseAirportList(JSONObject("""
            {"ok":true,"builtin_node_count":10,"sources":[
              {"id":"ap1","name":"Main Airport","url_masked":"https://example.com/***?***","ua":"ClashMeta/1.19.33; mihomo/1.19.33","update_interval":86400,"enabled":true,"node_count":24,"last_error":"","has_aes_key":true,"has_age_key":true}
            ]}
        """.trimIndent()))
        assertEquals(10, aps.builtinNodeCount)
        assertEquals(1, aps.sources.size)
        assertEquals(24, aps.sources[0].nodeCount)
        assertEquals(86400, aps.sources[0].updateInterval)
        assertTrue(aps.sources[0].ua.contains("ClashMeta/1.19.33"))
        assertTrue(aps.sources[0].hasAesKey)
        assertTrue(aps.sources[0].hasAgeKey)
        assertTrue(aps.sources[0].urlMasked.contains("***"))
        assertEquals("每 1 天", RouterApiParsers.formatInterval(86400))
    }

    @Test
    fun parseAwgTransportStatusAndModeStatusTransportFields() {
        val ms = RouterApiParsers.parseModeStatus(JSONObject("""
            {"ok":true,"mode":"awg","awg_up":true,"awg_profile":"default-vps","awg_endpoint":"203.0.113.10:51820","awg_handshake_age":12,"awg_transport":"fec_faketcp","awg_fec_running":true,"awg_udp2raw_running":true,"leakguard":{"dns_probe_ok":false,"leak_state":"OK"}}
        """.trimIndent()))
        assertEquals(AwgTransport.FEC_FAKETCP, ms.awgTransport)
        assertTrue(ms.awgFecRunning)
        assertTrue(ms.awgUdp2rawRunning)
        assertFalse(ms.leakguard.dnsProbeOk)

        val ts = RouterApiParsers.parseAwgTransportStatus(JSONObject("""
            {"ok":true,"transport":"fec","fec_available":true,"faketcp_available":true,"fec_running":true,"udp2raw_running":false,"fec_server":"203.0.113.10:4098","raw_server":"203.0.113.10:4099","fec_mode":0,"fec_param":"20:10","fec_timeout":8,"fec_interval":5,"fec_mtu":1410,"fec_sock_buf":2048,"direct_endpoint":"203.0.113.10:51820","has_key":true}
        """.trimIndent()))
        assertEquals(AwgTransport.FEC, ts.transport)
        assertTrue(ts.fecAvailable)
        assertTrue(ts.faketcpAvailable)
        assertTrue(ts.fecRunning)
        assertFalse(ts.udp2rawRunning)
        assertEquals("203.0.113.10:4098", ts.fecServer)
        assertEquals("203.0.113.10:4099", ts.rawServer)
        assertEquals(0, ts.fecMode)
        assertEquals("20:10", ts.fecParam)
        assertEquals(8, ts.fecTimeout)
        assertEquals("5", ts.fecInterval)
        assertEquals(1410, ts.fecMtu)
        assertEquals(2048, ts.fecSockBuf)
        assertEquals("203.0.113.10:51820", ts.directEndpoint)
        assertTrue(ts.hasKey)
        assertEquals(AwgTransport.DIRECT, AwgTransport.fromWire("unknown_mode"))
    }

    @Test
    fun clientSendsBearerHeaderNotQueryTokenAndConfirmOnBlock() {
        val seenAuth = AtomicReference("")
        val seenQuery = AtomicReference("")
        MiniHttpStub { _, target, headers ->
            seenAuth.set(headers["authorization"] ?: "")
            val query = target.substringAfter('?', "")
            seenQuery.set(query)
            when {
                query.contains("action=block") ->
                    if (query.contains("confirm=1"))
                        """{"ok":true,"action":"block","blocked":true}"""
                    else
                        """{"ok":false,"error":"confirm required","code":"CONFIRM_REQUIRED"}"""
                query.contains("action=lg_config_set") ->
                    """{"ok":true,"check_interval":60,"auto_check":true,"auto_block":false}"""
                else ->
                    """{"ok":true,"mode":"awg","awg_up":true,"openclash_up":false,"leakguard":{"leak_state":"OK","auto_block":false}}"""
            }
        }.use { server ->
            val url = "http://127.0.0.1:${server.port}/cgi-bin/oc"
            val client = RouterApiClient(url, "MY_BEARER_TOK")
            val ms = client.modeGet()
            assertEquals(ProxyMode.AWG, ms.mode)
            assertEquals("Bearer MY_BEARER_TOK", seenAuth.get())
            assertFalse("Token must NEVER be sent in query string", seenQuery.get().contains("MY_BEARER_TOK"))

            val blk = client.blockManualConfirmed()
            assertTrue(blk.getBoolean("blocked"))
            assertTrue("Manual block MUST send confirm=1", seenQuery.get().contains("confirm=1"))

            val cfg = client.lgConfigSet(checkInterval = 60, autoCheck = true, autoBlock = false)
            assertEquals(60, cfg.checkInterval)
            assertFalse(cfg.autoBlock)

            // Validate profile succeeds in AWG mode even when OpenClash :9090 is closed
            val prof = Profile().apply {
                name = "TestRouter"
                controlUrl = url
                controlToken = "MY_BEARER_TOK"
                controllerUrl = "http://127.0.0.1:1" // closed port
                controllerSecret = "sec"
            }
            val (validatedMode, clashOk) = RouterApiClient.validateProfile(prof)
            assertEquals(ProxyMode.AWG, validatedMode.mode)
            assertFalse(clashOk)
        }
    }

    @Test
    fun validateProfileFailsWhenOpenClashRunningButControllerUnreachable() {
        MiniHttpStub { _, _, _ ->
            """{"ok":true,"mode":"hy2","awg_up":false,"openclash_up":true}"""
        }.use { server ->
            val prof = Profile().apply {
                name = "Hy2Router"
                controlUrl = "http://127.0.0.1:${server.port}/cgi-bin/oc"
                controlToken = "TOK"
                controllerUrl = "http://127.0.0.1:1"
                controllerSecret = "sec"
            }
            try {
                RouterApiClient.validateProfile(prof)
                fail("Should fail when OpenClash is running but :9090 is unreachable")
            } catch (e: ApiError) {
                assertEquals("CLASH_API_FAIL", e.code)
            }
        }
    }

    @Test
    fun parseKernelConfigAndWriteRequiresConfirm() {
        val seenQuery = AtomicReference("")
        val payload = """
            {
              "ok":true,
              "firewall":{"flow_offloading":false,"flow_offloading_hw":false,"fullcone":true,"syn_flood":true,"dns_hijack":true},
              "sysctl":{"tcp_cc":"cubic","tcp_cc_available":["reno","cubic"],"default_qdisc":"fq_codel","conntrack_max":30720,"conntrack_count":120,"ip_forward":true},
              "kernel_awg":{"module_loaded":true,"iface":"awg0","active":true,"mtu":1280,"listen_port":51820,"handshake_age":15,"jc":4,"jmin":40,"jmax":70,"s1":10,"s2":20,"s3":30,"s4":40,"h1":"1","h2":"2","h3":"3","h4":"4","keepalive":25},
              "openclash_core":{"core_version_str":"Mihomo Meta v1.19","core_arch":"linux-arm64","config_path":"/etc/openclash/config/main.yaml","en_mode":"fake-ip","stack_type":"gvisor","china_ip_route":false,"enable_udp_proxy":true,"ipv6_enable":false,"ipv6_dns":false,"enable_redirect_dns":true,"filter_aaaa_dns":false,"common_ports":false,"ports":{"cn":9090,"http":7890,"socks":7891,"mixed":7893,"dns":7874,"tproxy":7895},"geo_files":[{"name":"Country.mmdb","size":4096,"mtime":"2026-12-19 12:00"}]},
              "dnsmasq":{"filter_aaaa":false,"rebind_protection":true,"noresolv":true,"dns_redirect":true,"cachesize":0,"min_cache_ttl":3600,"ednspacket_max":1232,"servers":"10.0.0.1"}
            }
        """.trimIndent()
        MiniHttpStub { _, target, _ ->
            seenQuery.set(target.substringAfter('?', ""))
            if (target.contains("action=router_kernel_set") && !target.contains("confirm=1")) {
                """{"ok":false,"error":"confirm required","code":"CONFIRM_REQUIRED"}"""
            } else {
                payload
            }
        }.use { server ->
            val client = RouterApiClient("http://127.0.0.1:${server.port}/cgi-bin/oc", "TOK")
            val got = client.routerKernelGet()
            assertFalse(got.firewall.flowOffloading)
            assertFalse(got.firewall.flowOffloadingHw)
            assertTrue(got.firewall.fullcone)
            assertEquals("cubic", got.sysctl.tcpCc)
            assertEquals(listOf("reno", "cubic"), got.sysctl.tcpCcAvailable)
            assertEquals(30, got.kernelAwg.s3)
            assertEquals("gvisor", got.openclashCore.stackType)
            assertEquals(1, got.openclashCore.geoFiles.size)

            val saved = client.routerKernelSet(JSONObject().put("firewall", JSONObject().put("flow_offloading", false)))
            assertTrue("Kernel config writes MUST send confirm=1", seenQuery.get().contains("confirm=1"))
            assertFalse(saved.firewall.flowOffloading)
        }
    }

    @Test
    fun dnsHijackOnAndLgGraceAllowTuningAndIpCidrValidation() {
        val seenQueries = mutableListOf<String>()
        MiniHttpStub { _, target, _ ->
            val q = target.substringAfter('?', "")
            seenQueries.add(q)
            when {
                q.contains("action=dns_hijack_on") ->
                    if (q.contains("confirm=1")) """{"ok":true,"dns_hijack":true}"""
                    else """{"ok":false,"error":"confirm required","code":"CONFIRM_REQUIRED"}"""
                q.contains("action=lg_config_set") ->
                    """{"ok":true,"check_interval":45,"auto_check":true,"auto_block":false,"grace_seconds":20,"allow_seconds":900}"""
                else -> """{"ok":true}"""
            }
        }.use { server ->
            val client = RouterApiClient("http://127.0.0.1:${server.port}/cgi-bin/oc", "TOK")
            val dh = client.dnsHijackOnConfirmed()
            assertTrue(dh.getBoolean("dns_hijack"))
            assertTrue("dns_hijack_on MUST send confirm=1", seenQueries.last().contains("confirm=1"))

            val cfg = client.lgConfigSet(checkInterval = 45, autoCheck = true, autoBlock = false, graceSeconds = 20, allowSeconds = 900)
            assertEquals(45, cfg.checkInterval)
            assertEquals(20, cfg.graceSeconds)
            assertEquals(900, cfg.allowSeconds)
            assertTrue(seenQueries.last().contains("grace_seconds=20"))
            assertTrue(seenQueries.last().contains("allow_seconds=900"))
        }

        // Valid IPv4, IPv4 CIDR, IPv6, IPv6 CIDR
        assertTrue(RouterApiParsers.isValidIpOrCidr("192.168.1.20"))
        assertTrue(RouterApiParsers.isValidIpOrCidr("192.168.1.0/24"))
        assertTrue(RouterApiParsers.isValidIpOrCidr("10.0.0.1/32"))
        assertTrue(RouterApiParsers.isValidIpOrCidr("fd00::1"))
        assertTrue(RouterApiParsers.isValidIpOrCidr("fd00::/64"))

        // Invalid / malformed / injection inputs rejected
        assertFalse(RouterApiParsers.isValidIpOrCidr(""))
        assertFalse(RouterApiParsers.isValidIpOrCidr("999.1.1.1"))
        assertFalse(RouterApiParsers.isValidIpOrCidr("192.168.1.1/33"))
        assertFalse(RouterApiParsers.isValidIpOrCidr("192.168.1.1;rm -rf /"))
        assertFalse(RouterApiParsers.isValidIpOrCidr("192.168.1.1,10.0.0.1"))
        assertFalse(RouterApiParsers.isValidIpOrCidr("not-an-ip"))
    }

    @Test
    fun parseAwgConfTextAndNormalizeIpv6RouterUrl() {
        val conf = """
            [Interface]
            PrivateKey = DUMMY_PRIV_KEY
            Address = 10.0.0.2/32, fd00::2/128
            DNS = 10.0.0.1, 1.1.1.1
            MTU = 1380
            Jc = 6
            S1 = 15
            H1 = 111111
            [Peer]
            PublicKey = DUMMY_PUB_KEY
            Endpoint = 203.0.113.10:51820 # test comment
            PersistentKeepalive = 25
        """.trimIndent()
        val parsed = RouterApiParsers.parseAwgConfText(conf)
        assertEquals("DUMMY_PRIV_KEY", parsed["privatekey"])
        assertEquals("10.0.0.2/32", parsed["address"])
        assertEquals("10.0.0.1", parsed["dns"])
        assertEquals("1380", parsed["mtu"])
        assertEquals("6", parsed["jc"])
        assertEquals("203.0.113.10:51820", parsed["endpoint"])
        assertEquals("25", parsed["persistentkeepalive"])

        // Bare IPv6 with path must bracket only the host, never the path
        assertEquals("http://[2001:db8::1]/cgi-bin/oc", RouterApiParsers.normalizeRouterUrl("2001:db8::1/cgi-bin/oc"))
        assertEquals("http://[2001:db8::1]", RouterApiParsers.normalizeRouterUrl("2001:db8::1"))
        assertEquals("http://192.168.1.1:8081/cgi-bin/oc", RouterApiParsers.normalizeRouterUrl("192.168.1.1:8081/cgi-bin/oc/"))
    }
}
