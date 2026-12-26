package io.github.xhr666.openclashlink.data

import androidx.compose.runtime.Immutable

/**
 * Strongly-typed immutable models for OpenClash Link v3 (Style A + Style B + Kernel Config).
 * Annotated with @Immutable so Jetpack Compose skips unchanged subtrees cleanly at 120Hz.
 */

enum class ProxyMode(val wire: String, val label: String, val subtitle: String) {
    AWG("awg", "内核 AWG", "AmneziaWG 直通 VPS"),
    HY2("hy2", "纯 Hy2", "OpenClash · VPS 节点"),
    AIRPORT("airport", "机场模式", "OpenClash · 机场订阅"),
    DIRECT("direct", "直连", "不使用代理");

    companion object {
        fun fromWire(value: String?): ProxyMode =
            entries.firstOrNull { it.wire.equals(value?.trim(), ignoreCase = true) } ?: DIRECT
    }
}

enum class AwgTransport(val wire: String, val label: String, val shortLabel: String, val subtitle: String) {
    DIRECT("direct", "直连", "直连", "原生 AWG 混淆 · 0 放大 · 省 CPU"),
    FEC("fec", "FEC 抗丢包", "FEC", "UDPspeeder mode 0 (20:10) · 低耗快稳"),
    FEC_FAKETCP("fec_faketcp", "FEC + 伪装 TCP", "FakeTCP", "UDPspeeder + udp2raw AES-128 · 抗 UDP 限速");

    companion object {
        fun fromWire(value: String?): AwgTransport =
            entries.firstOrNull { it.wire.equals(value?.trim(), ignoreCase = true) } ?: DIRECT
    }
}

@Immutable
data class AwgTransportStatus(
    val transport: AwgTransport = AwgTransport.DIRECT,
    val fecAvailable: Boolean = false,
    val faketcpAvailable: Boolean = false,
    val fecRunning: Boolean = false,
    val udp2rawRunning: Boolean = false,
    val fecServer: String = "",
    val rawServer: String = "",
    val fecMode: Int = 0,
    val fecParam: String = "20:10",
    val fecTimeout: Int = 8,
    val fecInterval: String = "",
    val fecMtu: Int = 0,
    val fecSockBuf: Int = 2048,
    val directEndpoint: String = "",
    val hasKey: Boolean = false
)

enum class UpdateChannel(val key: String, val label: String) {
    STABLE("stable", "正式 Release"),
    PRE_RELEASE("prerelease", "Pre-release 预发布");

    companion object {
        fun fromKey(k: String?): UpdateChannel =
            entries.firstOrNull { it.key.equals(k?.trim(), ignoreCase = true) } ?: STABLE
    }
}

@Immutable
data class AppReleaseInfo(
    val tagName: String,
    val name: String,
    val body: String,
    val preRelease: Boolean,
    val publishedAt: String,
    val htmlUrl: String,
    val apkName: String,
    val apkUrl: String,
    val apkSize: Long,
    val sha256Url: String = ""
)

@Immutable
data class UpdateCheckState(
    val checking: Boolean = false,
    val downloading: Boolean = false,
    val downloadProgress: Int = 0,
    val currentVersion: String = "",
    val latest: AppReleaseInfo? = null,
    val hasUpdate: Boolean = false,
    val message: String = "",
    val error: String = "",
    val sha256Verified: Boolean? = null,
    val downloadedPath: String = ""
)

enum class AppStyle(val key: String, val label: String) {
    OPENCLASH("style_a", "OpenClash 简洁"),
    OPENWRT("style_b", "OpenWrt 全管理");

    companion object {
        fun fromKey(k: String?): AppStyle =
            entries.firstOrNull { it.key == k } ?: OPENCLASH
    }
}

data class ApiError(
    override val message: String,
    val code: String = "ERR_UNKNOWN",
    val stage: String = "",
    val retryable: Boolean = true,
    val rolledBack: Boolean = false,
    val log: String = ""
) : Exception(message)

@Immutable
data class LeakGuardSnapshot(
    val mode: String = "",
    val leakState: String = "UNKNOWN",
    val blocked: Boolean = false,
    val manualBlock: Boolean = false,
    val recoverable: Boolean = false,
    val readOnly: Boolean = true,
    val autoBlock: Boolean = false,
    val autoCheck: Boolean = true,
    val checkInterval: Int = 30,
    val dryRun: Boolean = false,
    val proxyMode: String = "",
    val direct: Boolean = false,
    val proxySource: String = "",
    val proxyChain: String = "",
    val proxyNode: String = "",
    val egressIp: String = "",
    val egressLoc: String = "",
    val egressCity: String = "",
    val dnsIp: String = "",
    val dnsGeo: String = "",
    val dnsProbeOk: Boolean = true,
    val awgHandshakeAge: Int = -1,
    val mismatch: Boolean = false,
    val mismatchCount: Int = 0,
    val rxBps: Long = 0,
    val txBps: Long = 0,
    val ts: Long = 0
)

@Immutable
data class ModeStatus(
    val mode: ProxyMode = ProxyMode.DIRECT,
    val awgUp: Boolean = false,
    val awgProfile: String = "",
    val awgEndpoint: String = "",
    val awgHandshakeAge: Int = -1,
    val awgTransport: AwgTransport = AwgTransport.DIRECT,
    val awgFecRunning: Boolean = false,
    val awgUdp2rawRunning: Boolean = false,
    val openclashUp: Boolean = false,
    val leakguardUp: Boolean = false,
    val tunUp: Boolean = false,
    val enMode: String = "",
    val mainSelect: String = "",
    val vpsSelect: String = "",
    val airportSelect: String = "",
    val dnsServers: String = "",
    val dnsHijackActive: Boolean = false,
    val chinaIpRoute: String = "0",
    val canRollback: Boolean = false,
    val companionVersion: String = "",
    val leakguard: LeakGuardSnapshot = LeakGuardSnapshot()
)

@Immutable
data class ModeSwitchTask(
    val taskId: String = "",
    val from: String = "",
    val to: String = "",
    val state: String = "idle", // idle | running | succeeded | blocked_awaiting_rollback | rolling_back | rolled_back | failed
    val stage: String = "",
    val progress: Int = 0,
    val message: String = "",
    val error: String = "",
    val rolledBack: Boolean = false
) {
    val isRunning: Boolean get() = state == "running" || state == "rolling_back"
    val awaitingRollback: Boolean get() = state == "blocked_awaiting_rollback"
    val isDone: Boolean get() = state == "succeeded" || state == "blocked_awaiting_rollback" || state == "rolled_back" || state == "failed"
}

@Immutable
data class AwgProfile(
    val id: String,
    val label: String,
    val endpoint: String,
    val publicKey: String,
    val address: String,
    val dns: String,
    val mtu: Int,
    val enabled: Boolean,
    val active: Boolean,
    val jc: Int = 0,
    val jmin: Int = 0,
    val jmax: Int = 0,
    val s1: Int = 0,
    val s2: Int = 0,
    val s3: Int = 0,
    val s4: Int = 0,
    val h1: String = "",
    val h2: String = "",
    val h3: String = "",
    val h4: String = "",
    val keepalive: Int = 25
)

@Immutable
data class AirportSource(
    val id: String,
    val name: String,
    val urlMasked: String,
    val ua: String,
    val updateInterval: Int,
    val enabled: Boolean,
    val lastUpdated: Long,
    val nodeCount: Int,
    val lastError: String,
    val userinfo: String,
    val hasAesKey: Boolean = false,
    val hasAgeKey: Boolean = false
)

@Immutable
data class AirportListResult(
    val builtinNodeCount: Int,
    val sources: List<AirportSource>
)

@Immutable
data class VpsProviderState(
    val openclashRunning: Boolean,
    val yaml: String,
    val nodes: List<String>,
    val current: String,
    val placeholder: Boolean,
    val log: String
)

@Immutable
data class ProxyGroupInfo(
    val name: String,
    val type: String,
    val now: String,
    val all: List<String>
)

@Immutable
data class RouterConfigItem(
    val name: String,
    val size: Long,
    val mtime: String,
    val active: Boolean
)

@Immutable
data class LeakGuardConfig(
    val checkInterval: Int = 30,
    val autoCheck: Boolean = true,
    val autoBlock: Boolean = false,
    val dryRun: Boolean = false,
    val graceSeconds: Int = 30,
    val allowSeconds: Int = 600
)

@Immutable
data class DeviceLease(
    val ip: String,
    val mac: String,
    val host: String
)

@Immutable
data class AclState(
    val mode: String, // black | white
    val blackIps: Set<String>,
    val blackMacs: Set<String>,
    val whiteIps: Set<String>,
    val whiteMacs: Set<String>,
    val leases: List<DeviceLease>
)

@Immutable
data class GuardListState(
    val allowIps: Set<String>,
    val blockIps: Set<String>,
    val leases: List<DeviceLease>
)

// ---- Style B: OpenWrt Mobile Management Models ----

@Immutable
data class StorageMount(
    val mount: String,
    val fs: String,
    val totalKb: Long,
    val usedKb: Long,
    val availKb: Long,
    val usePct: Int
)

@Immutable
data class RouterOverview(
    val hostname: String = "",
    val model: String = "",
    val version: String = "",
    val kernel: String = "",
    val uptimeSec: Long = 0,
    val load: List<String> = emptyList(),
    val cpuCores: Int = 1,
    val cpuPct: Int = 0,
    val tempC: Double = 0.0,
    val memTotalKb: Long = 0,
    val memFreeKb: Long = 0,
    val memAvailKb: Long = 0,
    val memBuffersKb: Long = 0,
    val memCachedKb: Long = 0,
    val lanIp: String = "",
    val wanIp: String = "",
    val clientCount: Int = 0,
    val mounts: List<StorageMount> = emptyList()
)

@Immutable
data class RouterInterface(
    val name: String,
    val state: String,
    val mtu: Int,
    val mac: String,
    val ipv4: String,
    val ipv6: String,
    val rxBytes: Long,
    val txBytes: Long,
    val rxPackets: Long,
    val txPackets: Long
)

@Immutable
data class RouterClient(
    val ip: String,
    val mac: String,
    val host: String,
    val expires: Long,
    val state: String,
    val wifiBand: String,
    val signalDbm: Int,
    val rxRate: String,
    val txRate: String
)

@Immutable
data class RouterWifiRadio(
    val section: String,
    val device: String,
    val band: String,
    val channel: String,
    val ssid: String,
    val encryption: String,
    val enabled: Boolean,
    val clients: Int
)

@Immutable
data class RouterRouting(
    val rules: String = "",
    val main: String = "",
    val table200: String = ""
)

@Immutable
data class RouterFirewall(
    val defaults: String = "",
    val zones: String = "",
    val rules: String = "",
    val nftTables: String = ""
)

@Immutable
data class RouterDnsInfo(
    val servers: String = "",
    val noresolv: Boolean = false,
    val uciDnsRedirect: Boolean = false,
    val fwDnsHijack: Boolean = false,
    val filterAaaa: Boolean = false,
    val cachesize: Int = 0
)

@Immutable
data class RouterServiceItem(
    val name: String,
    val enabled: Boolean,
    val running: Boolean,
    val controllable: Boolean
)

@Immutable
data class RouterBackupItem(
    val name: String,
    val size: Long,
    val mtime: String
)

@Immutable
data class SpeedProbeResult(
    val target: String,
    val lossPct: Int,
    val avgMs: String,
    val raw: String
)

@Immutable
data class SpeedPoint(
    val downBps: Long,
    val upBps: Long
)

// ---- Integrated Kernel, Firewall Offloading, AWG Kernel & OpenClash Core Config Models ----

@Immutable
data class FirewallKernelConfig(
    val flowOffloading: Boolean = false,
    val flowOffloadingHw: Boolean = false,
    val fullcone: Boolean = true,
    val synFlood: Boolean = true,
    val dnsHijack: Boolean = true
)

@Immutable
data class SysctlKernelConfig(
    val tcpCc: String = "cubic",
    val tcpCcAvailable: List<String> = emptyList(),
    val defaultQdisc: String = "fq_codel",
    val conntrackMax: Int = 30720,
    val conntrackCount: Int = 0,
    val ipForward: Boolean = true
)

@Immutable
data class KernelAwgConfig(
    val moduleLoaded: Boolean = false,
    val iface: String = "",
    val active: Boolean = false,
    val mtu: Int = 1280,
    val listenPort: Int = 0,
    val handshakeAge: Int = -1,
    val jc: Int = 0,
    val jmin: Int = 0,
    val jmax: Int = 0,
    val s1: Int = 0,
    val s2: Int = 0,
    val s3: Int = 0,
    val s4: Int = 0,
    val h1: String = "",
    val h2: String = "",
    val h3: String = "",
    val h4: String = "",
    val keepalive: Int = 25
)

@Immutable
data class OpenClashPorts(
    val cn: Int = 9090,
    val http: Int = 7890,
    val socks: Int = 7891,
    val mixed: Int = 7893,
    val dns: Int = 7874,
    val tproxy: Int = 7895
)

@Immutable
data class GeoFileItem(
    val name: String,
    val size: Long,
    val mtime: String
)

@Immutable
data class OpenClashCoreConfig(
    val coreVersionStr: String = "",
    val coreArch: String = "",
    val configPath: String = "",
    val enMode: String = "fake-ip",
    val stackType: String = "gvisor",
    val chinaIpRoute: Boolean = false,
    val enableUdpProxy: Boolean = true,
    val ipv6Enable: Boolean = false,
    val ipv6Dns: Boolean = false,
    val enableRedirectDns: Boolean = true,
    val filterAaaaDns: Boolean = false,
    val commonPorts: Boolean = false,
    val ports: OpenClashPorts = OpenClashPorts(),
    val geoFiles: List<GeoFileItem> = emptyList()
)

@Immutable
data class DnsmasqConfig(
    val filterAaaa: Boolean = false,
    val rebindProtection: Boolean = true,
    val noresolv: Boolean = false,
    val dnsRedirect: Boolean = false,
    val cachesize: Int = 0,
    val minCacheTtl: Int = 0,
    val ednsPacketMax: Int = 1232,
    val servers: String = ""
)

@Immutable
data class RouterKernelConfig(
    val firewall: FirewallKernelConfig = FirewallKernelConfig(),
    val sysctl: SysctlKernelConfig = SysctlKernelConfig(),
    val kernelAwg: KernelAwgConfig = KernelAwgConfig(),
    val openclashCore: OpenClashCoreConfig = OpenClashCoreConfig(),
    val dnsmasq: DnsmasqConfig = DnsmasqConfig()
)
