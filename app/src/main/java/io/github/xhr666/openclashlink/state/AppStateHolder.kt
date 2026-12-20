package io.github.xhr666.openclashlink.state

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.xhr666.openclashlink.*
import io.github.xhr666.openclashlink.data.*
import io.github.xhr666.openclashlink.ui.theme.AppPrefs
import io.github.xhr666.openclashlink.ui.theme.AppearanceSettings
import kotlinx.coroutines.*
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Single source of truth for the Compose dual-style UI (Style A + Style B).
 * Uses ActionFeedback for re-entry protection and honest read-back confirmation.
 */
@Stable
class AppStateHolder(private val appContext: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val diagExecutor = Executors.newCachedThreadPool()

    // Appearance & Dual-style
    var appearance by mutableStateOf(AppPrefs.loadAppearance(appContext))
    var currentStyle by mutableStateOf(appearance.defaultStyle)
    var styleATab by mutableStateOf(0) // 0=概览, 1=节点, 2=通道, 3=工具
    var styleBTab by mutableStateOf(0) // 0=仪表盘, 1=网络终端, 2=路由防护, 3=系统运维

    // Profiles & active router
    var profiles by mutableStateOf<List<Profile>>(ProfileStore.load(appContext))
    var activeProfile by mutableStateOf<Profile?>(ProfileStore.getActive(appContext))
    var showProfilesScreen by mutableStateOf(activeProfile == null)
    var showSettingsScreen by mutableStateOf(false)
    var showKernelConfigScreen by mutableStateOf(false)

    // Feedback state machine (re-entry safe)
    private val feedbackEngine = ActionFeedback()
    var feedbackSnapshot by mutableStateOf(feedbackEngine.snapshot())

    // Core Mode & Style A State
    var loadingWorkspace by mutableStateOf(false)
    var modeStatus by mutableStateOf(ModeStatus())
    var modeStatusSyncedAtElapsedMs by mutableStateOf(0L)
    var activeModeTask by mutableStateOf<ModeSwitchTask?>(null)
    var lgConfig by mutableStateOf(LeakGuardConfig())
    var notifyEnabled by mutableStateOf(AppPrefs.isNotifyEnabled(appContext))
    var clashGroups by mutableStateOf<List<ProxyGroupInfo>>(emptyList())
    var nodeLatencies by mutableStateOf<Map<String, Int>>(emptyMap())
    var scanningNodes by mutableStateOf(false)
    var awgProfiles by mutableStateOf<List<AwgProfile>>(emptyList())
    var vpsProvider by mutableStateOf<VpsProviderState?>(null)
    var airportList by mutableStateOf(AirportListResult(0, emptyList()))
    var routerConfigs by mutableStateOf<List<RouterConfigItem>>(emptyList())
    var aclState by mutableStateOf<AclState?>(null)
    var guardListState by mutableStateOf<GuardListState?>(null)

    // Live throughput sparkline ring buffer (30 points)
    val speedHistory = mutableStateListOf<SpeedPoint>()
    var liveDownBps by mutableStateOf(0L)
    var liveUpBps by mutableStateOf(0L)

    // Diagnostics state (ipleak, WebRTC, STUN, Purity, SiteProbes, Router Ping)
    var ipLeakSession by mutableStateOf(loadOrCreateIpLeakSession())
    var ipLeakResult by mutableStateOf("")
    var ipLeakDnsResult by mutableStateOf("")
    var ipLeakBusy by mutableStateOf(false)
    var webRtcResult by mutableStateOf("未检测")
    var stunResult by mutableStateOf("未检测")
    var purityResults by mutableStateOf<List<IpIntel.Source>>(emptyList())
    var siteResults by mutableStateOf<List<SiteProbe.Result>>(emptyList())
    var speedProbeResult by mutableStateOf<SpeedProbeResult?>(null)
    var diagBusy by mutableStateOf(false)

    // Style B: OpenWrt Full Mobile Manager State
    var wrtOverview by mutableStateOf<RouterOverview?>(null)
    var wrtInterfaces by mutableStateOf<List<RouterInterface>>(emptyList())
    var wrtClients by mutableStateOf<List<RouterClient>>(emptyList())
    var wrtWifi by mutableStateOf<List<RouterWifiRadio>>(emptyList())
    var wrtRouting by mutableStateOf<RouterRouting?>(null)
    var wrtFirewall by mutableStateOf<RouterFirewall?>(null)
    var wrtDns by mutableStateOf<RouterDnsInfo?>(null)
    var wrtServices by mutableStateOf<List<RouterServiceItem>>(emptyList())
    var wrtLogs by mutableStateOf("")
    var wrtProcesses by mutableStateOf("")
    var wrtPackagesTotal by mutableStateOf(0)
    var wrtPackagesText by mutableStateOf("")
    var wrtBackups by mutableStateOf<List<RouterBackupItem>>(emptyList())
    var wrtKernelConfig by mutableStateOf<RouterKernelConfig?>(null)
    var kernelConfigBusy by mutableStateOf(false)

    // Global 2-step Manual Block dialog trigger (also used when opened from notification!)
    var showManualBlockDialog by mutableStateOf(false)

    private var pollJob: Job? = null

    private fun api(): RouterApiClient {
        val p = activeProfile ?: throw ApiError("尚未选择路由器设备", code = "NO_PROFILE", retryable = false)
        return RouterApiClient(p.controlUrl, p.controlToken)
    }

    private fun clash(): ClashClient {
        val p = activeProfile ?: throw ApiError("尚未选择路由器设备", code = "NO_PROFILE", retryable = false)
        return ClashClient(p.controllerUrl, p.controllerSecret)
    }

    private fun publishFeedback() {
        feedbackSnapshot = feedbackEngine.snapshot()
    }

    fun dismissFeedback() {
        feedbackEngine.reset()
        publishFeedback()
    }

    fun updateAppearance(newSettings: AppearanceSettings) {
        appearance = newSettings
        AppPrefs.saveAppearance(appContext, newSettings)
    }

    fun switchStyle(style: AppStyle) {
        currentStyle = style
        if (style == AppStyle.OPENWRT && wrtOverview == null) {
            refreshOpenWrtAll()
        }
    }

    fun reloadProfiles() {
        profiles = ProfileStore.load(appContext)
        activeProfile = ProfileStore.getActive(appContext)
    }

    private fun applyModeStatus(ms: ModeStatus) {
        modeStatus = ms
        modeStatusSyncedAtElapsedMs = SystemClock.elapsedRealtime()
    }

    fun showNotice(success: Boolean, message: String) {
        feedbackEngine.reset()
        feedbackEngine.begin("notice", message)
        feedbackEngine.finish("notice", success, message)
        publishFeedback()
    }

    fun selectProfile(profile: Profile) {
        ProfileStore.touch(appContext, profile)
        activeProfile = profile
        profiles = ProfileStore.load(appContext)
        showProfilesScreen = false
        showKernelConfigScreen = false
        speedHistory.clear()
        liveDownBps = 0L
        liveUpBps = 0L
        modeStatus = ModeStatus()
        modeStatusSyncedAtElapsedMs = 0L
        activeModeTask = null
        clashGroups = emptyList()
        nodeLatencies = emptyMap()
        awgProfiles = emptyList()
        vpsProvider = null
        airportList = AirportListResult(0, emptyList())
        routerConfigs = emptyList()
        aclState = null
        guardListState = null
        wrtOverview = null
        wrtInterfaces = emptyList()
        wrtClients = emptyList()
        wrtWifi = emptyList()
        wrtRouting = null
        wrtFirewall = null
        wrtDns = null
        wrtServices = emptyList()
        wrtLogs = ""
        wrtProcesses = ""
        wrtPackagesTotal = 0
        wrtPackagesText = ""
        wrtBackups = emptyList()
        wrtKernelConfig = null
        refreshAll(initial = true)
        startLiveTelemetry()
    }

    fun deleteProfile(id: String) {
        ProfileStore.delete(appContext, id)
        reloadProfiles()
        if (activeProfile == null) {
            stopLiveTelemetry()
            showProfilesScreen = true
        }
    }

    fun validateAndSaveProfile(draft: Profile, onSuccess: () -> Unit, onError: (String) -> Unit) {
        if (!feedbackEngine.begin("profile_save", "正在验证路由器控制端…")) {
            onError("已有操作正在进行，请稍后再试")
            return
        }
        publishFeedback()
        scope.launch {
            try {
                val (mode, clashOk) = withContext(Dispatchers.IO) {
                    RouterApiClient.validateProfile(draft)
                }
                ProfileStore.upsert(appContext, draft)
                reloadProfiles()
                activeProfile = draft
                applyModeStatus(mode)
                showProfilesScreen = false
                val note = if (clashOk) "设备已保存（控制端与 OpenClash 均在线）"
                else "设备已保存（当前为 ${mode.mode.label} 模式，控制端在线）"
                feedbackEngine.finish("profile_save", true, note)
                publishFeedback()
                onSuccess()
                refreshAll(initial = true)
                startLiveTelemetry()
            } catch (e: Exception) {
                val msg = friendlyError(e)
                feedbackEngine.finish("profile_save", false, "验证失败：$msg")
                publishFeedback()
                onError(msg)
            }
        }
    }

    fun startLiveTelemetry() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive) {
                if (activeProfile != null && !showProfilesScreen) {
                    try {
                        val ms = withContext(Dispatchers.IO) { api().modeGet() }
                        applyModeStatus(ms)
                        val down = ms.leakguard.rxBps.coerceAtLeast(0L)
                        val up = ms.leakguard.txBps.coerceAtLeast(0L)
                        liveDownBps = down
                        liveUpBps = up
                        speedHistory.add(SpeedPoint(down, up))
                        while (speedHistory.size > 30) speedHistory.removeAt(0)
                    } catch (_: Exception) {
                        // Silent background telemetry miss; user-initiated refresh shows explicit error
                    }
                }
                delay(4_000)
            }
        }
    }

    fun stopLiveTelemetry() {
        pollJob?.cancel()
        pollJob = null
    }

    fun refreshAll(initial: Boolean = false) {
        if (activeProfile == null) return
        if (!feedbackEngine.begin("refresh", "正在读取路由器真实状态…")) return
        publishFeedback()
        if (initial) loadingWorkspace = true
        scope.launch {
            try {
                val ms = withContext(Dispatchers.IO) { api().modeGet() }
                applyModeStatus(ms)
                liveDownBps = ms.leakguard.rxBps.coerceAtLeast(0L)
                liveUpBps = ms.leakguard.txBps.coerceAtLeast(0L)
                if (speedHistory.isEmpty()) {
                    speedHistory.add(SpeedPoint(liveDownBps, liveUpBps))
                }
                val cfg = withContext(Dispatchers.IO) { runCatching { api().lgConfigGet() }.getOrNull() }
                if (cfg != null) lgConfig = cfg

                // Load channels & nodes in parallel
                val awgDef = async(Dispatchers.IO) { runCatching { api().awgProfileList() }.getOrNull() }
                val apDef = async(Dispatchers.IO) { runCatching { api().airportList() }.getOrNull() }
                val vpsDef = async(Dispatchers.IO) { runCatching { api().vpsGet() }.getOrNull() }
                val cfgListDef = async(Dispatchers.IO) { runCatching { api().configList() }.getOrNull() }
                val groupsDef = async(Dispatchers.IO) {
                    if (ms.openclashUp) runCatching { RouterApiParsers.parseProxyGroups(clash().proxies()) }.getOrNull()
                    else emptyList()
                }
                awgDef.await()?.let { awgProfiles = it }
                apDef.await()?.let { airportList = it }
                vpsDef.await()?.let { vpsProvider = it }
                cfgListDef.await()?.let { routerConfigs = it }
                groupsDef.await()?.let { clashGroups = it }

                if (currentStyle == AppStyle.OPENWRT) {
                    refreshOpenWrtInternal()
                }
                feedbackEngine.finish("refresh", true, "已同步实时状态（${ms.mode.label}）")
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("refresh", false, "状态读取失败：${friendlyError(e)}")
                publishFeedback()
            } finally {
                loadingWorkspace = false
            }
        }
    }

    // ---- Mode Switching (Async Task + Real Read-Back + Rollback) ----

    fun switchMode(target: ProxyMode, runMode: String = "enhanced", node: String = "") {
        if (!feedbackEngine.begin("mode_switch", "正在切换到 ${target.label}…")) return
        publishFeedback()
        scope.launch {
            try {
                val started = withContext(Dispatchers.IO) { api().modeSet(target, runMode, node) }
                activeModeTask = started
                var latest = started
                var transientErrs = 0
                val deadline = System.currentTimeMillis() + 90_000L
                while (System.currentTimeMillis() < deadline && !latest.isDone) {
                    delay(1_800)
                    try {
                        latest = withContext(Dispatchers.IO) { api().modeTask() }
                        transientErrs = 0
                        activeModeTask = latest
                        feedbackEngine.update("mode_switch", "${latest.message} (${latest.progress}%)")
                        publishFeedback()
                    } catch (pollErr: Exception) {
                        transientErrs++
                        if (transientErrs >= 6) throw pollErr
                        feedbackEngine.update("mode_switch", "路由器正在重载网络，等待重新连接… ($transientErrs/6)")
                        publishFeedback()
                    }
                }
                if (!latest.isDone) {
                    latest = latest.copy(
                        state = "failed",
                        stage = "timeout",
                        progress = 100,
                        error = "等待路由器状态回读超时（90s），请关闭弹窗后点刷新确认实际状态"
                    )
                    activeModeTask = latest
                }
                if (latest.state == "succeeded") {
                    val ms = withContext(Dispatchers.IO) { api().modeGet() }
                    applyModeStatus(ms)
                    if (ms.openclashUp) {
                        clashGroups = withContext(Dispatchers.IO) {
                            runCatching { RouterApiParsers.parseProxyGroups(clash().proxies()) }.getOrDefault(emptyList())
                        }
                    } else {
                        clashGroups = emptyList()
                    }
                    feedbackEngine.finish("mode_switch", true, "已切换到 ${ms.mode.label} 并回读确认")
                } else if (latest.rolledBack || latest.state == "rolled_back") {
                    runCatching { withContext(Dispatchers.IO) { api().modeGet() } }.getOrNull()?.let { applyModeStatus(it) }
                    feedbackEngine.finish("mode_switch", false, "切换失败已自动回滚：${latest.error}")
                } else {
                    feedbackEngine.finish("mode_switch", false, "切换未完成：${latest.error.ifBlank { latest.state }}")
                }
                publishFeedback()
            } catch (e: Exception) {
                val errMsg = friendlyError(e)
                activeModeTask = (activeModeTask ?: ModeSwitchTask(to = target.wire)).copy(
                    state = "failed",
                    stage = "error",
                    progress = 100,
                    error = errMsg
                )
                feedbackEngine.finish("mode_switch", false, "切换请求失败：$errMsg")
                publishFeedback()
            }
        }
    }

    fun manualModeRollback() {
        if (!feedbackEngine.begin("mode_rollback", "正在执行模式回滚…")) return
        publishFeedback()
        scope.launch {
            try {
                withContext(Dispatchers.IO) { api().modeRollback() }
                val ms = withContext(Dispatchers.IO) { api().modeGet() }
                applyModeStatus(ms)
                activeModeTask = null
                feedbackEngine.finish("mode_rollback", true, "已回滚到 ${ms.mode.label} 模式")
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("mode_rollback", false, "回滚失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    // ---- Node Switching & Latency Scan ----

    fun switchClashNode(group: String, node: String) {
        if (!feedbackEngine.begin("node_switch", NodeSwitchVerifier.runningMessage(group, node))) return
        publishFeedback()
        scope.launch {
            try {
                val readBack = withContext(Dispatchers.IO) {
                    val c = clash()
                    c.selectProxy(group, node)
                    c.proxyNow(group)
                }
                if (NodeSwitchVerifier.confirmed(node, readBack)) {
                    clashGroups = withContext(Dispatchers.IO) {
                        RouterApiParsers.parseProxyGroups(clash().proxies())
                    }
                    withContext(Dispatchers.IO) { runCatching { api().modeGet() }.getOrNull() }?.let { applyModeStatus(it) }
                    feedbackEngine.finish("node_switch", true, NodeSwitchVerifier.successMessage(group, node))
                } else {
                    feedbackEngine.finish(
                        "node_switch", false,
                        NodeSwitchVerifier.failureMessage(group, node, "回读值=${readBack.ifBlank { "空" }}")
                    )
                }
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("node_switch", false, NodeSwitchVerifier.failureMessage(group, node, friendlyError(e)))
                publishFeedback()
            }
        }
    }

    fun scanNodeLatencies() {
        if (scanningNodes || !modeStatus.openclashUp) return
        scanningNodes = true
        feedbackEngine.begin("node_scan", "正在并行测试所有节点延迟（不会改变当前节点）…")
        publishFeedback()
        scope.launch(Dispatchers.IO) {
            NodeScanner.scan(clash(), object : NodeScanner.Callback {
                override fun onFinished(latencies: MutableMap<String, Int>) {
                    scope.launch {
                        nodeLatencies = latencies.toMap()
                        scanningNodes = false
                        val okCnt = latencies.values.count { it > 0 }
                        feedbackEngine.finish("node_scan", true, "延迟扫描完成：$okCnt / ${latencies.size} 个节点可达")
                        publishFeedback()
                    }
                }
                override fun onError(e: Exception) {
                    scope.launch {
                        scanningNodes = false
                        feedbackEngine.finish("node_scan", false, "延迟扫描失败：${friendlyError(e)}")
                        publishFeedback()
                    }
                }
            })
        }
    }

    // ---- LeakGuard Actions (Read-only default, Manual 2-Step Block, Configurable Interval) ----

    fun runLeakCheckNow() {
        if (!feedbackEngine.begin("lg_check", "正在执行实时出口与 DNS 健康检测…")) return
        publishFeedback()
        scope.launch {
            try {
                val lg = withContext(Dispatchers.IO) { api().checkNow() }
                modeStatus = modeStatus.copy(leakguard = lg)
                feedbackEngine.finish("lg_check", true, "检测完成：${lg.leakState} · ${lg.egressIp} (${lg.egressLoc})")
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("lg_check", false, "健康检测失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun confirmManualBlock() {
        if (!feedbackEngine.begin("lg_block", "正在执行手动全网阻断…")) return
        publishFeedback()
        scope.launch {
            try {
                withContext(Dispatchers.IO) { api().blockManualConfirmed() }
                applyModeStatus(withContext(Dispatchers.IO) { api().modeGet() })
                feedbackEngine.finish("lg_block", true, "已按二次确认执行手动阻断（可随时点击解除）")
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("lg_block", false, "手动阻断失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun unblockTraffic() {
        if (!feedbackEngine.begin("lg_allow", "正在解除阻断并恢复流量…")) return
        publishFeedback()
        scope.launch {
            try {
                withContext(Dispatchers.IO) { api().allowUnblock() }
                applyModeStatus(withContext(Dispatchers.IO) { api().modeGet() })
                feedbackEngine.finish("lg_allow", true, "阻断已解除，网络已恢复")
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("lg_allow", false, "解除阻断失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun saveLeakGuardConfig(intervalSec: Int, autoCheck: Boolean) {
        if (!feedbackEngine.begin("lg_cfg", "正在保存自动健康检测周期…")) return
        publishFeedback()
        scope.launch {
            try {
                val updated = withContext(Dispatchers.IO) {
                    api().lgConfigSet(checkInterval = intervalSec, autoCheck = autoCheck, autoBlock = false)
                }
                lgConfig = updated
                feedbackEngine.finish(
                    "lg_cfg", true,
                    "已保存：自动检测${if (updated.autoCheck) "开启（每 ${updated.checkInterval}s）" else "暂停"} · 仅只读告警"
                )
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("lg_cfg", false, "保存失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun toggleForegroundMonitor(enable: Boolean, notifyResult: Boolean = true) {
        notifyEnabled = enable
        AppPrefs.setNotifyEnabled(appContext, enable)
        val intent = Intent(appContext, LinkService::class.java)
        try {
            if (enable) {
                if (Build.VERSION.SDK_INT >= 26) appContext.startForegroundService(intent)
                else appContext.startService(intent)
                if (notifyResult) showNotice(true, "已开启状态栏常驻监控服务")
            } else {
                appContext.stopService(intent)
                if (notifyResult) showNotice(true, "已关闭状态栏常驻监控服务")
            }
        } catch (e: Exception) {
            notifyEnabled = false
            AppPrefs.setNotifyEnabled(appContext, false)
            AppLog.log("service", "toggle failed: ${e.message}")
            if (notifyResult) showNotice(false, "开启常驻服务失败：${friendlyError(e)}")
        }
    }

    // ---- Kernel AWG Multi-VPS & OpenClash VPS Provider ----

    fun saveAwgProfile(payload: JSONObject, onDone: () -> Unit) {
        if (!feedbackEngine.begin("awg_save", "正在保存 Kernel AWG 配置…")) return
        publishFeedback()
        scope.launch {
            try {
                withContext(Dispatchers.IO) { api().awgProfileSave(payload) }
                awgProfiles = withContext(Dispatchers.IO) { api().awgProfileList() }
                feedbackEngine.finish("awg_save", true, "AWG VPS 配置已加密权限保存 (600)")
                publishFeedback()
                onDone()
            } catch (e: Exception) {
                feedbackEngine.finish("awg_save", false, "保存失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun selectAwgProfile(id: String) {
        if (!feedbackEngine.begin("awg_select", "正在切换 AWG VPS 配置并验证握手…")) return
        publishFeedback()
        scope.launch {
            try {
                withContext(Dispatchers.IO) { api().awgProfileSelect(id) }
                awgProfiles = withContext(Dispatchers.IO) { api().awgProfileList() }
                applyModeStatus(withContext(Dispatchers.IO) { api().modeGet() })
                feedbackEngine.finish("awg_select", true, "已切换到 AWG 配置 $id 并握手成功")
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("awg_select", false, "切换失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun deleteAwgProfile(id: String) {
        if (!feedbackEngine.begin("awg_del", "正在删除 AWG 配置…")) return
        publishFeedback()
        scope.launch {
            try {
                withContext(Dispatchers.IO) { api().awgProfileDelete(id) }
                awgProfiles = withContext(Dispatchers.IO) { api().awgProfileList() }
                feedbackEngine.finish("awg_del", true, "已删除配置 $id")
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("awg_del", false, "删除失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun validateVpsYaml(yaml: String, onLog: (String) -> Unit) {
        if (!feedbackEngine.begin("vps_val", "正在通过 Mihomo 校验 VPS YAML…")) return
        publishFeedback()
        scope.launch {
            try {
                val res = withContext(Dispatchers.IO) { api().vpsValidate(yaml) }
                val log = RouterApiParsers.decodeBase64Utf8(res.optString("log_b64", ""))
                onLog(log.ifBlank { "Mihomo 校验通过（未修改路由器）" })
                feedbackEngine.finish("vps_val", true, "Mihomo 校验通过")
                publishFeedback()
            } catch (e: Exception) {
                onLog(friendlyError(e))
                feedbackEngine.finish("vps_val", false, "校验失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun saveVpsYaml(yaml: String, onLog: (String) -> Unit) {
        if (!feedbackEngine.begin("vps_save", "正在备份、校验并保存 VPS Provider…")) return
        publishFeedback()
        scope.launch {
            try {
                val state = withContext(Dispatchers.IO) { api().vpsSave(yaml) }
                vpsProvider = state
                onLog(state.log.ifBlank { "VPS Provider 已保存（节点数：${state.nodes.size}）" })
                feedbackEngine.finish("vps_save", true, "VPS Provider 已保存并验证通过")
                publishFeedback()
            } catch (e: Exception) {
                onLog(friendlyError(e))
                feedbackEngine.finish("vps_save", false, "保存失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun rollbackVpsYaml(onLog: (String) -> Unit) {
        if (!feedbackEngine.begin("vps_rb", "正在回滚 VPS Provider 备份…")) return
        publishFeedback()
        scope.launch {
            try {
                val state = withContext(Dispatchers.IO) { api().vpsRollback() }
                vpsProvider = state
                onLog(state.log.ifBlank { "已恢复上一版 VPS Provider 备份" })
                feedbackEngine.finish("vps_rb", true, "VPS Provider 已回滚")
                publishFeedback()
            } catch (e: Exception) {
                onLog(friendlyError(e))
                feedbackEngine.finish("vps_rb", false, "回滚失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    // ---- Multi-Source Airport Management ----

    fun saveAirport(
        id: String,
        name: String,
        url: String,
        ua: String,
        interval: Int,
        enabled: Boolean,
        aesKey: String = "",
        ageKey: String = "",
        clearAesKey: Boolean = false,
        clearAgeKey: Boolean = false,
        onDone: () -> Unit
    ) {
        if (!feedbackEngine.begin("ap_save", "正在保存机场订阅来源…")) return
        publishFeedback()
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    api().airportSave(id, name, url, ua, interval, enabled, aesKey, ageKey, clearAesKey, clearAgeKey)
                }
                airportList = withContext(Dispatchers.IO) { api().airportList() }
                feedbackEngine.finish("ap_save", true, "机场来源「$name」已保存（URL 与密钥均 600 权限脱敏存储）")
                publishFeedback()
                onDone()
            } catch (e: Exception) {
                feedbackEngine.finish("ap_save", false, "保存失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun updateAirport(id: String, name: String) {
        if (!feedbackEngine.begin("ap_upd", "正在拉取并校验机场「$name」订阅…")) return
        publishFeedback()
        scope.launch {
            try {
                val r = withContext(Dispatchers.IO) { api().airportUpdate(id) }
                airportList = withContext(Dispatchers.IO) { api().airportList() }
                val cnt = r.optInt("node_count", 0)
                feedbackEngine.finish("ap_upd", true, "机场「$name」已更新：$cnt 个节点通过 Mihomo 校验")
                publishFeedback()
            } catch (e: Exception) {
                airportList = withContext(Dispatchers.IO) { runCatching { api().airportList() }.getOrDefault(airportList) }
                feedbackEngine.finish("ap_upd", false, "更新「$name」失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun toggleAirport(id: String, enabled: Boolean) {
        if (!feedbackEngine.begin("ap_tog", "正在更新机场启用状态…")) return
        publishFeedback()
        scope.launch {
            try {
                withContext(Dispatchers.IO) { api().airportToggle(id, enabled) }
                airportList = withContext(Dispatchers.IO) { api().airportList() }
                feedbackEngine.finish("ap_tog", true, if (enabled) "已启用该机场源" else "已禁用该机场源")
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("ap_tog", false, "切换失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun deleteAirport(id: String) {
        if (!feedbackEngine.begin("ap_del", "正在删除机场订阅来源…")) return
        publishFeedback()
        scope.launch {
            try {
                withContext(Dispatchers.IO) { api().airportDelete(id) }
                airportList = withContext(Dispatchers.IO) { api().airportList() }
                feedbackEngine.finish("ap_del", true, "已删除机场来源")
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("ap_del", false, "删除失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun useRouterConfig(name: String) {
        if (!feedbackEngine.begin("cfg_use", "正在切换 OpenClash 配置：$name…")) return
        publishFeedback()
        scope.launch {
            try {
                withContext(Dispatchers.IO) { api().configUse(name) }
                routerConfigs = withContext(Dispatchers.IO) { api().configList() }
                feedbackEngine.finish("cfg_use", true, "已激活配置 $name")
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("cfg_use", false, "切换失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    // ---- ACL & Guard Device Lists ----

    fun loadAclAndGuardLists() {
        scope.launch {
            aclState = withContext(Dispatchers.IO) { runCatching { api().aclGet() }.getOrNull() }
            guardListState = withContext(Dispatchers.IO) { runCatching { api().lgGet() }.getOrNull() }
        }
    }

    fun saveAcl(mode: String, blackIps: Set<String>, whiteIps: Set<String>) {
        if (!feedbackEngine.begin("acl_save", "正在保存 OpenClash 设备分流…")) return
        publishFeedback()
        scope.launch {
            try {
                val cur = aclState
                withContext(Dispatchers.IO) {
                    api().aclSet(mode, blackIps, cur?.blackMacs.orEmpty(), whiteIps, cur?.whiteMacs.orEmpty())
                }
                aclState = withContext(Dispatchers.IO) { api().aclGet() }
                feedbackEngine.finish("acl_save", true, "设备分流名单已保存")
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("acl_save", false, "保存失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun saveGuardList(allowIps: Set<String>, blockIps: Set<String>) {
        if (!feedbackEngine.begin("lg_list_save", "正在保存 LeakGuard 设备名单…")) return
        publishFeedback()
        scope.launch {
            try {
                withContext(Dispatchers.IO) { api().lgSet(allowIps, blockIps) }
                guardListState = withContext(Dispatchers.IO) { api().lgGet() }
                feedbackEngine.finish("lg_list_save", true, "LeakGuard 设备名单已保存")
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("lg_list_save", false, "保存失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun setOpenClashOption(key: String, value: String, label: String) {
        if (!feedbackEngine.begin("oc_opt", "正在设置 $label…")) return
        publishFeedback()
        scope.launch {
            try {
                withContext(Dispatchers.IO) { api().setOpenClashOption(key, value) }
                applyModeStatus(withContext(Dispatchers.IO) { api().modeGet() })
                feedbackEngine.finish("oc_opt", true, "$label 已更新")
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("oc_opt", false, "$label 更新失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    // ---- Diagnostics (ipleak, WebRTC, STUN, Purity, Sites, Router Ping) ----

    private fun loadOrCreateIpLeakSession(): String {
        val prefs = appContext.getSharedPreferences("openclash_link", Context.MODE_PRIVATE)
        val saved = prefs.getString("ipleak_session", "") ?: ""
        if (IpLeakClient.isValidSession(saved)) return saved
        val fresh = IpLeakClient.newSession()
        prefs.edit().putString("ipleak_session", fresh).apply()
        return fresh
    }

    fun resetIpLeakSession() {
        val fresh = IpLeakClient.newSession()
        appContext.getSharedPreferences("openclash_link", Context.MODE_PRIVATE)
            .edit().putString("ipleak_session", fresh).apply()
        ipLeakSession = fresh
    }

    fun queryIpLeak(family: String, query: String) {
        if (ipLeakBusy) return
        ipLeakBusy = true
        feedbackEngine.begin("ipleak_q", "正在查询 ipleak.net…")
        publishFeedback()
        scope.launch {
            try {
                val host = IpLeakClient.hostForFamily(family)
                val sum = withContext(Dispatchers.IO) {
                    IpLeakClient.query(host, query, 8000, 14000)
                }
                ipLeakResult = IpLeakClient.formatSummary(sum)
                feedbackEngine.finish("ipleak_q", true, "ipleak 查询完成")
            } catch (e: Exception) {
                ipLeakResult = "查询失败：${friendlyError(e)}"
                feedbackEngine.finish("ipleak_q", false, "ipleak 失败：${friendlyError(e)}")
            } finally {
                ipLeakBusy = false
                publishFeedback()
            }
        }
    }

    fun detectIpLeakDns() {
        if (ipLeakBusy) return
        ipLeakBusy = true
        feedbackEngine.begin("ipleak_dns", "正在用新 Label 执行 ipleak DNS 泄漏检测…")
        publishFeedback()
        scope.launch {
            try {
                val label = IpLeakClient.newLabel()
                val res = withContext(Dispatchers.IO) {
                    IpLeakClient.detectDns(ipLeakSession, label, 8000, 14000)
                }
                ipLeakDnsResult = IpLeakClient.formatDns(res)
                feedbackEngine.finish("ipleak_dns", true, "DNS 解析器检测完成（发现 ${res.resolvers.size} 个解析器）")
            } catch (e: Exception) {
                ipLeakDnsResult = "DNS 检测失败：${friendlyError(e)}"
                feedbackEngine.finish("ipleak_dns", false, "DNS 检测失败：${friendlyError(e)}")
            } finally {
                ipLeakBusy = false
                publishFeedback()
            }
        }
    }

    fun runFullDiagnostics(activity: Activity?) {
        if (diagBusy) return
        diagBusy = true
        feedbackEngine.begin("full_diag", "正在运行 STUN / WebRTC / IP 纯净度 / 多站点探测…")
        publishFeedback()

        // WebRTC requires Activity main thread
        if (activity != null) {
            WebRtcProbe.run(activity) { ips, err ->
                scope.launch {
                    webRtcResult = when {
                        !err.isNullOrBlank() -> "错误：$err"
                        ips.isEmpty() -> "未暴露公网候选地址（本地 mDNS 已隐藏）"
                        else -> "检出公网候选：${ips.joinToString(", ")}"
                    }
                }
            }
        }
        StunProbe.run(diagExecutor) { mapped, server, err ->
            scope.launch {
                stunResult = if (!mapped.isNullOrBlank()) "$mapped（经 $server）" else "不可用：${err ?: "无响应"}"
            }
        }
        scope.launch {
            try {
                val sitesDef = async(Dispatchers.IO) { SiteProbe.run(diagExecutor) }
                val egress = modeStatus.leakguard.egressIp
                val purityDef = async(Dispatchers.IO) {
                    if (egress.isNotBlank()) IpIntel.run(diagExecutor, egress) else emptyList()
                }
                siteResults = sitesDef.await()
                purityResults = purityDef.await()
                feedbackEngine.finish("full_diag", true, "综合网络诊断完成")
            } catch (e: Exception) {
                feedbackEngine.finish("full_diag", false, "诊断部分失败：${friendlyError(e)}")
            } finally {
                diagBusy = false
                publishFeedback()
            }
        }
    }

    fun runRouterSpeedProbe(target: String) {
        if (!feedbackEngine.begin("speed_probe", "路由器正在探测 $target 延迟与丢包…")) return
        publishFeedback()
        scope.launch {
            try {
                val res = withContext(Dispatchers.IO) { api().routerSpeedProbe(target) }
                speedProbeResult = res
                feedbackEngine.finish("speed_probe", true, "探测完成：$target 丢包 ${res.lossPct}% · 均值 ${res.avgMs.ifBlank { "—" }} ms")
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("speed_probe", false, "探测失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    // ---- Style B: OpenWrt Mobile Manager ----

    fun refreshOpenWrtAll() {
        if (!feedbackEngine.begin("wrt_refresh", "正在读取 OpenWrt 完整系统与网络数据…")) return
        publishFeedback()
        scope.launch {
            try {
                refreshOpenWrtInternal()
                feedbackEngine.finish("wrt_refresh", true, "OpenWrt 系统数据已刷新")
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("wrt_refresh", false, "OpenWrt 读取失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    private suspend fun refreshOpenWrtInternal() = coroutineScope {
        val ov = async(Dispatchers.IO) { api().routerOverview() }
        val ifs = async(Dispatchers.IO) { runCatching { api().routerInterfaces() }.getOrDefault(emptyList()) }
        val cli = async(Dispatchers.IO) { runCatching { api().routerClients() }.getOrDefault(emptyList()) }
        val wifi = async(Dispatchers.IO) { runCatching { api().routerWifi() }.getOrDefault(emptyList()) }
        val rt = async(Dispatchers.IO) { runCatching { api().routerRouting() }.getOrNull() }
        val fw = async(Dispatchers.IO) { runCatching { api().routerFirewall() }.getOrNull() }
        val dns = async(Dispatchers.IO) { runCatching { api().routerDns() }.getOrNull() }
        val svcs = async(Dispatchers.IO) { runCatching { api().routerServices() }.getOrDefault(emptyList()) }
        val baks = async(Dispatchers.IO) { runCatching { api().routerBackups() }.getOrDefault(emptyList()) }

        wrtOverview = ov.await()
        wrtInterfaces = ifs.await()
        wrtClients = cli.await()
        wrtWifi = wifi.await()
        wrtRouting = rt.await()
        wrtFirewall = fw.await()
        wrtDns = dns.await()
        wrtServices = svcs.await()
        wrtBackups = baks.await()
    }

    fun loadRouterLogs(filter: String = "") {
        scope.launch {
            wrtLogs = withContext(Dispatchers.IO) { runCatching { api().routerLogs(100, filter) }.getOrElse { "读取失败：${it.message}" } }
        }
    }

    fun loadRouterProcessesAndPackages(pkgFilter: String = "") {
        scope.launch {
            wrtProcesses = withContext(Dispatchers.IO) { runCatching { api().routerProcesses() }.getOrDefault("") }
            val (tot, txt) = withContext(Dispatchers.IO) { runCatching { api().routerPackages(pkgFilter) }.getOrDefault(0 to "") }
            wrtPackagesTotal = tot
            wrtPackagesText = txt
        }
    }

    fun createRouterBackup() {
        if (!feedbackEngine.begin("wrt_bak", "正在路由器创建配置备份…")) return
        publishFeedback()
        scope.launch {
            try {
                val res = withContext(Dispatchers.IO) { api().routerBackupCreate() }
                wrtBackups = withContext(Dispatchers.IO) { api().routerBackups() }
                feedbackEngine.finish("wrt_bak", true, "备份已创建：${res.optString("name")} (MD5 ${res.optString("md5").take(10)}…)")
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("wrt_bak", false, "创建备份失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun controlRouterService(service: String, op: String) {
        if (!feedbackEngine.begin("wrt_svc", "正在对服务 $service 执行 $op…")) return
        publishFeedback()
        scope.launch {
            try {
                withContext(Dispatchers.IO) { api().routerServiceAction(service, op) }
                delay(1500)
                wrtServices = withContext(Dispatchers.IO) { api().routerServices() }
                feedbackEngine.finish("wrt_svc", true, "已发送服务动作：$service $op")
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("wrt_svc", false, "服务操作失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun saveWifiConfig(section: String, enabled: Boolean?, ssid: String?, password: String?, onDone: () -> Unit) {
        if (!feedbackEngine.begin("wrt_wifi", "正在安全重载 WiFi 配置 (wifi reload)…")) return
        publishFeedback()
        scope.launch {
            try {
                withContext(Dispatchers.IO) { api().routerWifiSet(section, enabled, ssid, password) }
                delay(2000)
                wrtWifi = withContext(Dispatchers.IO) { api().routerWifi() }
                feedbackEngine.finish("wrt_wifi", true, "WiFi 配置已提交并触发 wifi reload")
                publishFeedback()
                onDone()
            } catch (e: Exception) {
                feedbackEngine.finish("wrt_wifi", false, "修改 WiFi 失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun rebootRouterConfirmed() {
        if (!feedbackEngine.begin("wrt_reboot", "已发送二次确认重启指令…")) return
        publishFeedback()
        scope.launch {
            try {
                withContext(Dispatchers.IO) { api().routerRebootConfirmed() }
                feedbackEngine.finish("wrt_reboot", true, "路由器将在 2 秒后重启，请稍候重新连接")
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("wrt_reboot", false, "重启指令失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun openKernelConfig() {
        showKernelConfigScreen = true
        refreshKernelConfig()
    }

    fun refreshKernelConfig() {
        if (activeProfile == null) return
        kernelConfigBusy = true
        scope.launch {
            try {
                wrtKernelConfig = withContext(Dispatchers.IO) { api().routerKernelGet() }
            } catch (e: Exception) {
                if (feedbackEngine.begin("kernel_get", "读取内核配置…")) {
                    feedbackEngine.finish("kernel_get", false, "读取内核配置失败：${friendlyError(e)}")
                    publishFeedback()
                }
            } finally {
                kernelConfigBusy = false
            }
        }
    }

    fun saveKernelConfig(payload: JSONObject, actionLabel: String = "保存内核与底层配置", onDone: () -> Unit = {}) {
        if (!feedbackEngine.begin("kernel_set", "正在应用：$actionLabel…")) return
        publishFeedback()
        kernelConfigBusy = true
        scope.launch {
            try {
                val updated = withContext(Dispatchers.IO) { api().routerKernelSet(payload) }
                wrtKernelConfig = updated
                // Refresh mode status in case DNS hijack or OpenClash options changed
                runCatching { withContext(Dispatchers.IO) { api().modeGet() } }.getOrNull()?.let { applyModeStatus(it) }
                feedbackEngine.finish("kernel_set", true, "$actionLabel 已生效并完成回读校验")
                publishFeedback()
                onDone()
            } catch (e: Exception) {
                feedbackEngine.finish("kernel_set", false, "$actionLabel 失败：${friendlyError(e)}")
                publishFeedback()
            } finally {
                kernelConfigBusy = false
            }
        }
    }

    fun destroy() {
        stopLiveTelemetry()
        scope.cancel()
        diagExecutor.shutdownNow()
    }

    private fun friendlyError(e: Throwable): String {
        val m = e.message?.trim()
        return if (m.isNullOrEmpty()) e.javaClass.simpleName else m.take(220)
    }
}
