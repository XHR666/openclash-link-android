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
import io.github.xhr666.openclashlink.ssh.*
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
    var showSshScreen by mutableStateOf(false)

    // Biometric-protected SSH Terminal Engine (Router LAN/WAN + VPS)
    private val sshClient = SshClientManager()
    private val sshGate = SshExecutionGate()
    private var sshExecJob: Job? = null
    var sshHosts by mutableStateOf<List<SshHostConfig>>(SshVault.loadHosts(appContext))
    var sshSelectedHostId by mutableStateOf<String?>(sshHosts.firstOrNull()?.id)
    var sshConnectedHostId by mutableStateOf<String?>(null)
    var sshConnectedEndpoint by mutableStateOf("")
    var sshConnectedRoute by mutableStateOf("")
    var sshConnecting by mutableStateOf(false)
    var sshRunning by mutableStateOf(false)
    var sshCommandInput by mutableStateOf("")
    val sshRecords = mutableStateListOf<SshCommandRecord>()
    var sshPendingCommandConfirm by mutableStateOf<PendingSshCommandConfirm?>(null)
    var sshHostKeyPrompt by mutableStateOf<SshHostKeyPrompt?>(null)
    var sshError by mutableStateOf("")
    var sshNotice by mutableStateOf("")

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
    var awgTransportStatus by mutableStateOf(AwgTransportStatus())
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

    // Global 2-step Manual Block & shared device list dialogs (accessible from Overview, Settings, Tools)
    var showManualBlockDialog by mutableStateOf(false)
    var showGuardListDialog by mutableStateOf(false)
    var showAclDialog by mutableStateOf(false)

    // Style A & B lazy-load tracking (prevents unnecessary CGI bursts on router CPU)
    private val wrtLoadedTabs = mutableSetOf<Int>()
    private val wrtDirtyTabs = mutableSetOf<Int>()
    private val wrtTabLoading = mutableSetOf<Int>()
    private var styleAChannelsLoaded = false
    private var styleAChannelsLoading = false

    // In-app GitHub Releases updater state
    var updateChannel by mutableStateOf(UpdateChannel.fromKey(AppPrefs.getUpdateChannel(appContext)))
    var updateAutoCheck by mutableStateOf(AppPrefs.isUpdateAutoCheck(appContext))
    var updateState by mutableStateOf(UpdateCheckState(currentVersion = readAppVersion()))
    val companionOutdated: Boolean
        get() {
            val ver = modeStatus.companionVersion.trim()
            if (activeProfile == null || modeStatusSyncedAtElapsedMs == 0L) return false
            if (ver.isBlank()) return true
            return AppUpdater.compareVersions(ver, AppUpdater.LATEST_COMPANION_MIN) < 0
        }

    private fun readAppVersion(): String =
        runCatching {
            appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName ?: "3.1.0"
        }.getOrDefault("3.1.0")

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
        if (style == AppStyle.OPENWRT) {
            ensureOpenWrtTabLoaded(styleBTab)
        } else if (activeProfile != null) {
            if (!styleAChannelsLoaded && !styleAChannelsLoading) {
                styleAChannelsLoading = true
                scope.launch {
                    try {
                        val ms = withContext(Dispatchers.IO) { api().modeGet() }
                        applyModeStatus(ms)
                        loadStyleAChannelsInternal(ms)
                    } catch (_: Exception) {
                    } finally {
                        styleAChannelsLoading = false
                    }
                }
            } else if (SystemClock.elapsedRealtime() - modeStatusSyncedAtElapsedMs > 2_500L) {
                scope.launch {
                    runCatching { withContext(Dispatchers.IO) { api().modeGet() } }.getOrNull()?.let { applyModeStatus(it) }
                }
            }
        }
    }

    fun openGuardListDialog() {
        loadAclAndGuardLists()
        showGuardListDialog = true
    }

    fun openAclDialog() {
        loadAclAndGuardLists()
        showAclDialog = true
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

    private fun resetRouterWorkspaceState() {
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
        awgTransportStatus = AwgTransportStatus()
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
        wrtLoadedTabs.clear()
        wrtDirtyTabs.clear()
        wrtTabLoading.clear()
        styleAChannelsLoaded = false
        styleAChannelsLoading = false
    }

    fun selectProfile(profile: Profile) {
        ProfileStore.touch(appContext, profile)
        activeProfile = profile
        profiles = ProfileStore.load(appContext)
        showProfilesScreen = false
        resetRouterWorkspaceState()
        refreshAll(initial = true)
        startLiveTelemetry()
    }

    fun deleteProfile(id: String) {
        ProfileStore.delete(appContext, id)
        reloadProfiles()
        if (activeProfile == null) {
            stopLiveTelemetry()
            resetRouterWorkspaceState()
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
                val previousId = activeProfile?.id
                draft.lastConnected = System.currentTimeMillis()
                ProfileStore.upsert(appContext, draft)
                reloadProfiles()
                if (previousId != draft.id) {
                    resetRouterWorkspaceState()
                }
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
                if (activeProfile != null && !showProfilesScreen && !showSshScreen) {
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
                delay(6_000)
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

                if (currentStyle == AppStyle.OPENWRT) {
                    // Style B cold start: load ONLY active OpenWrt tab; defer Style A channel CGIs until Style A is opened
                    refreshOpenWrtTabInternal(styleBTab, skipModeGet = true)
                } else {
                    loadStyleAChannelsInternal(ms)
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

    private suspend fun loadStyleAChannelsInternal(ms: ModeStatus) = coroutineScope {
        val awgDef = async(Dispatchers.IO) { runCatching { api().awgProfileList() }.getOrNull() }
        val transDef = async(Dispatchers.IO) { runCatching { api().awgTransportGet() }.getOrNull() }
        val apDef = async(Dispatchers.IO) { runCatching { api().airportList() }.getOrNull() }
        val vpsDef = async(Dispatchers.IO) { runCatching { api().vpsGet() }.getOrNull() }
        val cfgListDef = async(Dispatchers.IO) { runCatching { api().configList() }.getOrNull() }
        val guardDef = async(Dispatchers.IO) { runCatching { api().lgGet() }.getOrNull() }
        val groupsDef = async(Dispatchers.IO) {
            if (ms.openclashUp) runCatching { RouterApiParsers.parseProxyGroups(clash().proxies()) }.getOrNull()
            else emptyList()
        }
        awgDef.await()?.let { awgProfiles = it }
        transDef.await()?.let { awgTransportStatus = it }
        apDef.await()?.let { airportList = it }
        vpsDef.await()?.let { vpsProvider = it }
        cfgListDef.await()?.let { routerConfigs = it }
        guardDef.await()?.let { guardListState = it }
        groupsDef.await()?.let { clashGroups = it }
        styleAChannelsLoaded = true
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
                    syncAfterMutation(dns = true, fw = true, routing = true, services = true, kernel = true)
                    feedbackEngine.finish("mode_switch", true, "已切换到 ${ms.mode.label} 并回读确认")
                } else if (latest.awaitingRollback) {
                    runCatching { withContext(Dispatchers.IO) { api().modeGet() } }.getOrNull()?.let { applyModeStatus(it) }
                    feedbackEngine.finish("mode_switch", false, "切换失败已自动断开外网（非白名单），请选择是否回滚")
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
                syncAfterMutation(dns = true, fw = true, routing = true, services = true, kernel = true)
                feedbackEngine.finish("mode_rollback", true, "已回滚到 ${ms.mode.label} 模式")
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("mode_rollback", false, "回滚失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun keepDisconnectedAfterSwitchFail() {
        activeModeTask = null
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { api().modeGet() } }.getOrNull()?.let { applyModeStatus(it) }
        }
        showNotice(false, "已保持断网保护（非 allow_ips 设备阻断中），确认安全后可回滚或解除阻断")
    }

    // ---- In-App GitHub Updater ----

    fun setUpdateChannelPref(channel: UpdateChannel, recheck: Boolean = false) {
        updateChannel = channel
        AppPrefs.setUpdateChannel(appContext, channel.key)
        updateState = updateState.copy(latest = null, hasUpdate = false, message = "", error = "", downloadedPath = "", sha256Verified = null)
        if (recheck) checkForUpdate(silent = false)
    }

    fun setUpdateAutoCheckPref(enabled: Boolean) {
        updateAutoCheck = enabled
        AppPrefs.setUpdateAutoCheck(appContext, enabled)
    }

    fun checkForUpdate(silent: Boolean = false) {
        if (updateState.checking || updateState.downloading) return
        val curVer = readAppVersion()
        updateState = updateState.copy(
            checking = true,
            currentVersion = curVer,
            error = "",
            message = if (silent) updateState.message else "正在检查 GitHub ${updateChannel.label}…"
        )
        scope.launch {
            try {
                val rel = withContext(Dispatchers.IO) { AppUpdater.checkLatest(updateChannel) }
                if (rel == null) {
                    val msg = if (updateChannel == UpdateChannel.STABLE) {
                        "当前 GitHub 尚无正式版 Release，可切换到 Pre-release 查看最新测试版"
                    } else {
                        "未在 GitHub 找到包含 APK 附件的发布版本"
                    }
                    updateState = updateState.copy(
                        checking = false,
                        latest = null,
                        hasUpdate = false,
                        message = msg,
                        error = ""
                    )
                    return@launch
                }
                val newer = AppUpdater.isNewer(rel.tagName, curVer)
                val tagChanged = updateState.latest?.tagName != rel.tagName
                updateState = updateState.copy(
                    checking = false,
                    latest = rel,
                    hasUpdate = newer,
                    downloadedPath = if (tagChanged) "" else updateState.downloadedPath,
                    sha256Verified = if (tagChanged) null else updateState.sha256Verified,
                    downloadProgress = if (tagChanged) 0 else updateState.downloadProgress,
                    message = if (newer) "发现新版本 ${rel.tagName}${if (rel.preRelease) " (Pre-release)" else ""}" else "当前已是最新版本（v$curVer）",
                    error = ""
                )
            } catch (e: Exception) {
                if (silent) {
                    updateState = updateState.copy(checking = false)
                } else {
                    updateState = updateState.copy(
                        checking = false,
                        error = "检查更新失败：${friendlyError(e)}",
                        message = ""
                    )
                }
            }
        }
    }

    fun clearUpdateCacheState() {
        updateState = updateState.copy(downloadedPath = "", sha256Verified = null, downloadProgress = 0)
    }

    fun downloadAndInstallUpdate(launchContext: Context) {
        val rel = updateState.latest ?: return
        if (updateState.downloading) return
        if (!AppUpdater.canInstallPackages(appContext)) {
            updateState = updateState.copy(message = "请先授予「安装未知应用」权限后再次点击安装")
            runCatching { AppUpdater.openInstallPermissionSettings(appContext) }
            return
        }
        val expectedSafe = rel.apkName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "update.apk" }
        val expectedFinal = if (expectedSafe.endsWith(".apk", ignoreCase = true)) expectedSafe else "$expectedSafe.apk"
        val existing = updateState.downloadedPath.takeIf { it.isNotBlank() }?.let { java.io.File(it) }
        if (existing != null && existing.isFile && existing.name.equals(expectedFinal, ignoreCase = true) && existing.length() > 100_000L) {
            runCatching { AppUpdater.launchInstaller(appContext, existing) }
                .onFailure { updateState = updateState.copy(error = "拉起安装器失败：${friendlyError(it)}") }
            return
        }
        updateState = updateState.copy(downloading = true, downloadProgress = 0, error = "", message = "正在下载 ${rel.apkName}…")
        scope.launch {
            try {
                var lastUiStep = -1
                val res = withContext(Dispatchers.IO) {
                    AppUpdater.downloadApk(appContext, rel) { pct ->
                        if (pct == 100 || pct - lastUiStep >= 4) {
                            lastUiStep = pct
                            scope.launch(Dispatchers.Main.immediate) {
                                updateState = updateState.copy(downloadProgress = pct)
                            }
                        }
                    }
                }
                val verifyText = if (res.sha256Verified == true) "SHA-256 校验通过" else "未提供校验文件，请确认来源可信"
                updateState = updateState.copy(
                    downloading = false,
                    downloadProgress = 100,
                    sha256Verified = res.sha256Verified,
                    downloadedPath = res.file.absolutePath,
                    message = "下载完成（$verifyText），正在打开安装器…"
                )
                AppUpdater.launchInstaller(appContext, res.file)
            } catch (e: Exception) {
                updateState = updateState.copy(
                    downloading = false,
                    downloadProgress = 0,
                    error = "下载失败：${friendlyError(e)}",
                    message = ""
                )
            }
        }
    }

    // ---- Profile Backup Export / Import (SAF JSON) ----

    fun exportProfilesToJson(includeSecrets: Boolean): String {
        val arr = org.json.JSONArray()
        profiles.forEach { prof ->
            val o = org.json.JSONObject().apply {
                put("name", prof.name)
                put("control_url", prof.controlUrl)
                put("controller_url", prof.controllerUrl)
                if (includeSecrets) {
                    put("control_token", prof.controlToken)
                    put("controller_secret", prof.controllerSecret)
                }
            }
            arr.put(o)
        }
        return org.json.JSONObject().apply {
            put("app", "openclash-link")
            put("version", 1)
            put("includes_secrets", includeSecrets)
            put("profiles", arr)
        }.toString(2)
    }

    fun importProfilesFromJson(raw: String): String {
        val root = org.json.JSONObject(raw)
        val arr = root.optJSONArray("profiles") ?: throw ApiError("备份文件格式无效：缺少 profiles 数组", code = "BAD_BACKUP")
        val existing = ProfileStore.load(appContext).toMutableList()
        var added = 0
        var updated = 0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("name", "").trim()
            val controlUrl = o.optString("control_url", o.optString("controlUrl", "")).trim()
            val controllerUrl = o.optString("controller_url", o.optString("controllerUrl", "")).trim()
            val controlToken = o.optString("control_token", o.optString("controlToken", "")).trim()
            val controllerSecret = o.optString("controller_secret", o.optString("controllerSecret", "")).trim()
            if (name.isBlank() || controlUrl.isBlank()) continue
            val match = existing.firstOrNull { it.controlUrl.equals(controlUrl, ignoreCase = true) }
            if (match != null) {
                match.name = name
                if (controllerUrl.isNotBlank()) match.controllerUrl = controllerUrl
                if (controlToken.isNotBlank()) match.controlToken = controlToken
                if (controllerSecret.isNotBlank()) match.controllerSecret = controllerSecret
                updated++
            } else {
                existing.add(Profile().apply {
                    this.name = name
                    this.controlUrl = controlUrl
                    this.controllerUrl = controllerUrl
                    this.controlToken = controlToken
                    this.controllerSecret = controllerSecret
                })
                added++
            }
        }
        ProfileStore.save(appContext, existing)
        reloadProfiles()
        val missingTok = existing.count { it.controlToken.isBlank() }
        val suffix = if (missingTok > 0) "（其中 $missingTok 台未含 Token，请点编辑补充）" else ""
        return "已导入：新增 $added 台，更新 $updated 台$suffix"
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
        if (!feedbackEngine.begin("node_scan", "正在并行测试所有节点延迟（不会改变当前节点）…")) return
        scanningNodes = true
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

    fun enableDnsHijack() {
        if (!feedbackEngine.begin("dns_hijack", "正在启用 LAN 53 端口 DNS 强制劫持…")) return
        publishFeedback()
        scope.launch {
            try {
                withContext(Dispatchers.IO) { api().dnsHijackOnConfirmed() }
                applyModeStatus(withContext(Dispatchers.IO) { api().modeGet() })
                syncAfterMutation(dns = true, fw = true, kernel = true)
                feedbackEngine.finish("dns_hijack", true, "DNS 53 强制劫持已生效并完成回读校验")
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("dns_hijack", false, "开启 DNS 53 劫持失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun saveLeakGuardConfig(
        intervalSec: Int,
        autoCheck: Boolean,
        graceSeconds: Int? = null,
        allowSeconds: Int? = null
    ) {
        if (!feedbackEngine.begin("lg_cfg", "正在保存 LeakGuard 守卫配置…")) return
        publishFeedback()
        scope.launch {
            try {
                val updated = withContext(Dispatchers.IO) {
                    api().lgConfigSet(
                        checkInterval = intervalSec,
                        autoCheck = autoCheck,
                        autoBlock = null,
                        graceSeconds = graceSeconds,
                        allowSeconds = allowSeconds
                    )
                }
                lgConfig = updated
                runCatching { withContext(Dispatchers.IO) { api().modeGet() } }.getOrNull()?.let { applyModeStatus(it) }
                feedbackEngine.finish(
                    "lg_cfg", true,
                    "已保存：自动检测${if (updated.autoCheck) "开启（每 ${updated.checkInterval}s）" else "暂停"} · 放行宽限 ${updated.allowSeconds}s"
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
                syncAfterMutation(dns = true, routing = true, kernel = true)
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

    fun switchAwgTransport(target: AwgTransport) {
        if (!feedbackEngine.begin("awg_trans", "正在切换 AWG 传输层到「${target.label}」并校验握手…")) return
        publishFeedback()
        scope.launch {
            try {
                val updated = withContext(Dispatchers.IO) { api().awgTransportSet(target) }
                awgTransportStatus = updated
                applyModeStatus(withContext(Dispatchers.IO) { api().modeGet() })
                syncAfterMutation(routing = true, services = true, kernel = true)
                feedbackEngine.finish("awg_trans", true, "AWG 传输层已切换到「${updated.transport.label}」并握手成功")
                publishFeedback()
            } catch (e: Exception) {
                runCatching { withContext(Dispatchers.IO) { api().awgTransportGet() } }.getOrNull()?.let { awgTransportStatus = it }
                runCatching { withContext(Dispatchers.IO) { api().modeGet() } }.getOrNull()?.let { applyModeStatus(it) }
                feedbackEngine.finish("awg_trans", false, "传输层切换失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun saveAwgTransportConfig(target: AwgTransport, payload: JSONObject, onDone: () -> Unit) {
        if (!feedbackEngine.begin("awg_trans_save", "正在保存 AWG 传输层参数…")) return
        publishFeedback()
        scope.launch {
            try {
                val updated = withContext(Dispatchers.IO) { api().awgTransportSet(target, payload) }
                awgTransportStatus = updated
                applyModeStatus(withContext(Dispatchers.IO) { api().modeGet() })
                syncAfterMutation(routing = true, services = true, kernel = true)
                feedbackEngine.finish("awg_trans_save", true, "传输层参数已保存（当前：${updated.transport.label}）")
                publishFeedback()
                onDone()
            } catch (e: Exception) {
                feedbackEngine.finish("awg_trans_save", false, "保存失败：${friendlyError(e)}")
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
            withContext(Dispatchers.IO) { runCatching { api().aclGet() }.getOrNull() }?.let { aclState = it }
            withContext(Dispatchers.IO) { runCatching { api().lgGet() }.getOrNull() }?.let { guardListState = it }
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
                runCatching { withContext(Dispatchers.IO) { api().modeGet() } }.getOrNull()?.let { applyModeStatus(it) }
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
                runCatching { withContext(Dispatchers.IO) { api().modeGet() } }.getOrNull()?.let { applyModeStatus(it) }
                feedbackEngine.finish("lg_list_save", true, "LeakGuard 设备名单已保存（白名单 ${allowIps.size} · 阻断 ${blockIps.size}）")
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
                syncAfterMutation(dns = true, fw = true, kernel = true)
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
        ipLeakResult = ""
        ipLeakDnsResult = ""
        showNotice(true, "已重置 ipleak Session 并清空测试结果")
    }

    fun clearIpLeakResults() {
        ipLeakResult = ""
        ipLeakDnsResult = ""
    }

    fun formatIpLeakCopyText(): String = buildString {
        appendLine("ipleak.net 诊断结果")
        appendLine("Session: $ipLeakSession")
        if (ipLeakResult.isNotBlank()) {
            appendLine("--- 出口 / IP 检测 ---")
            appendLine(ipLeakResult.trim())
        }
        if (ipLeakDnsResult.isNotBlank()) {
            appendLine("--- DNS 泄漏检测 ---")
            appendLine(ipLeakDnsResult.trim())
        }
    }.trim()

    fun clearFullDiagnostics() {
        webRtcResult = "未检测"
        stunResult = "未检测"
        siteResults = emptyList()
        purityResults = emptyList()
    }

    fun formatFullDiagnosticsCopyText(): String = buildString {
        appendLine("综合泄漏与连通性探测结果")
        appendLine("WebRTC 候选: $webRtcResult")
        appendLine("STUN 映射: $stunResult")
        if (siteResults.isNotEmpty()) {
            appendLine("--- 站点可达性 ---")
            siteResults.forEach { s ->
                val st = if (s.code in 200..399) "HTTP ${s.code} (${s.ms} ms)" else (s.error ?: "失败")
                appendLine("${s.name}: $st")
            }
        }
        if (purityResults.isNotEmpty()) {
            val hits = purityResults.count { it.bad }
            appendLine("--- IP 纯净度 (${purityResults.size} 源 · 告警 $hits 项) ---")
            purityResults.forEach { src ->
                appendLine("${src.name}: ${src.status} ${src.detail}".trim())
            }
        }
    }.trim()

    fun clearSpeedProbe() {
        speedProbeResult = null
    }

    fun formatSpeedProbeCopyText(): String {
        val r = speedProbeResult ?: return ""
        return buildString {
            appendLine("路由器链路探测：${r.target}")
            appendLine("丢包率：${r.lossPct}% · 均值延迟：${r.avgMs.ifBlank { "—" }} ms")
            if (r.raw.isNotBlank()) {
                appendLine(r.raw.trim())
            }
        }.trim()
    }

    fun queryIpLeak(family: String, query: String) {
        if (ipLeakBusy) return
        if (!feedbackEngine.begin("ipleak_q", "正在查询 ipleak.net…")) return
        ipLeakBusy = true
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
        if (!feedbackEngine.begin("ipleak_dns", "正在用新 Label 执行 ipleak DNS 泄漏检测…")) return
        ipLeakBusy = true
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
        if (!feedbackEngine.begin("full_diag", "正在运行 STUN / WebRTC / IP 纯净度 / 多站点探测…")) return
        diagBusy = true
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

    // ---- Style B: OpenWrt Mobile Manager (Tab-scoped, low-CPU paced refresh) ----

    fun refreshOpenWrtAll() = refreshOpenWrtTab(styleBTab)

    fun refreshOpenWrtTab(tab: Int = styleBTab, forcePackages: Boolean = false) {
        if (activeProfile == null) return
        val tabName = when (tab) {
            0 -> "仪表盘"
            1 -> "网络与终端"
            2 -> "路由与防护"
            else -> "系统运维"
        }
        if (!feedbackEngine.begin("wrt_refresh", "正在刷新 OpenWrt「$tabName」…")) return
        publishFeedback()
        scope.launch {
            try {
                refreshOpenWrtTabInternal(tab, forcePackages = forcePackages)
                feedbackEngine.finish("wrt_refresh", true, "OpenWrt「$tabName」已刷新")
                publishFeedback()
            } catch (e: Exception) {
                feedbackEngine.finish("wrt_refresh", false, "OpenWrt 读取失败：${friendlyError(e)}")
                publishFeedback()
            }
        }
    }

    fun ensureOpenWrtTabLoaded(tab: Int) {
        if (activeProfile == null) return
        if (tab in wrtLoadedTabs && tab !in wrtDirtyTabs) return
        if (!wrtTabLoading.add(tab)) return
        scope.launch {
            try {
                refreshOpenWrtTabInternal(tab, forcePackages = false)
            } catch (_: Exception) {
                // Silent auto-load; manual refresh surfaces explicit errors
            } finally {
                wrtTabLoading.remove(tab)
            }
        }
    }

    private suspend fun refreshOpenWrtTabInternal(
        tab: Int,
        forcePackages: Boolean = false,
        skipModeGet: Boolean = false
    ) {
        // Keep Style A/B mode header synced while avoiding duplicate mode_get calls within 2.5s
        if (!skipModeGet && (SystemClock.elapsedRealtime() - modeStatusSyncedAtElapsedMs > 2_500L)) {
            runCatching { withContext(Dispatchers.IO) { api().modeGet() } }.getOrNull()?.let { applyModeStatus(it) }
        }
        when (tab) {
            0 -> {
                wrtOverview = withContext(Dispatchers.IO) { api().routerOverview() }
                wrtBackups = withContext(Dispatchers.IO) { runCatching { api().routerBackups() }.getOrDefault(wrtBackups) }
            }
            1 -> {
                wrtWifi = withContext(Dispatchers.IO) { runCatching { api().routerWifi() }.getOrDefault(wrtWifi) }
                wrtClients = withContext(Dispatchers.IO) { runCatching { api().routerClients() }.getOrDefault(wrtClients) }
                wrtInterfaces = withContext(Dispatchers.IO) { runCatching { api().routerInterfaces() }.getOrDefault(wrtInterfaces) }
            }
            2 -> {
                wrtDns = withContext(Dispatchers.IO) { api().routerDns() }
                wrtRouting = withContext(Dispatchers.IO) { runCatching { api().routerRouting() }.getOrDefault(wrtRouting) }
                wrtFirewall = withContext(Dispatchers.IO) { runCatching { api().routerFirewall() }.getOrDefault(wrtFirewall) }
            }
            else -> {
                wrtServices = withContext(Dispatchers.IO) { api().routerServices() }
                wrtLogs = withContext(Dispatchers.IO) { runCatching { api().routerLogs(100, "") }.getOrDefault(wrtLogs) }
                wrtProcesses = withContext(Dispatchers.IO) { runCatching { api().routerProcesses() }.getOrDefault(wrtProcesses) }
                if (forcePackages || wrtPackagesText.isBlank()) {
                    val (tot, txt) = withContext(Dispatchers.IO) { runCatching { api().routerPackages("") }.getOrDefault(wrtPackagesTotal to wrtPackagesText) }
                    wrtPackagesTotal = tot
                    wrtPackagesText = txt
                }
            }
        }
        wrtLoadedTabs.add(tab)
        wrtDirtyTabs.remove(tab)
    }

    private suspend fun syncAfterMutation(
        dns: Boolean = false,
        fw: Boolean = false,
        routing: Boolean = false,
        services: Boolean = false,
        kernel: Boolean = false
    ) {
        if (dns || fw || routing) wrtDirtyTabs.add(2)
        if (services) {
            wrtDirtyTabs.add(0)
            wrtDirtyTabs.add(3)
        }
        // Immediately refresh already-loaded slices so Style B / KernelConfig never show stale values
        if (dns && 2 in wrtLoadedTabs) {
            runCatching { withContext(Dispatchers.IO) { api().routerDns() } }.getOrNull()?.let { wrtDns = it }
        }
        if (fw && 2 in wrtLoadedTabs) {
            runCatching { withContext(Dispatchers.IO) { api().routerFirewall() } }.getOrNull()?.let { wrtFirewall = it }
        }
        if (routing && 2 in wrtLoadedTabs) {
            runCatching { withContext(Dispatchers.IO) { api().routerRouting() } }.getOrNull()?.let { wrtRouting = it }
        }
        if (services && 3 in wrtLoadedTabs) {
            runCatching { withContext(Dispatchers.IO) { api().routerServices() } }.getOrNull()?.let { wrtServices = it }
        }
        if (kernel && wrtKernelConfig != null) {
            runCatching { withContext(Dispatchers.IO) { api().routerKernelGet() } }.getOrNull()?.let { wrtKernelConfig = it }
        }
        if (2 in wrtLoadedTabs && (!dns || wrtDns != null) && (!fw || wrtFirewall != null) && (!routing || wrtRouting != null)) {
            wrtDirtyTabs.remove(2)
        }
    }

    fun loadRouterLogs(filter: String = "") {
        scope.launch {
            wrtLogs = withContext(Dispatchers.IO) { runCatching { api().routerLogs(100, filter) }.getOrElse { "读取失败：${it.message}" } }
        }
    }

    fun loadRouterProcessesAndPackages(pkgFilter: String = "") {
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { api().routerProcesses() }.getOrNull() }?.let { wrtProcesses = it }
            withContext(Dispatchers.IO) { runCatching { api().routerPackages(pkgFilter) }.getOrNull() }?.let { (tot, txt) ->
                wrtPackagesTotal = tot
                wrtPackagesText = txt
            }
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
                runCatching { withContext(Dispatchers.IO) { api().modeGet() } }.getOrNull()?.let { applyModeStatus(it) }
                val touchNet = service in setOf("dnsmasq", "firewall", "awg-router", "openclash")
                if (touchNet) syncAfterMutation(dns = true, fw = true, routing = true, kernel = true)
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
                // Immediately synchronize Style A (modeStatus) and Style B (DNS / Firewall / Routing)
                runCatching { withContext(Dispatchers.IO) { api().modeGet() } }.getOrNull()?.let { applyModeStatus(it) }
                syncAfterMutation(dns = true, fw = true, routing = true)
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

    // ---- Biometric-Protected SSH Terminal (Router LAN/WAN + VPS) ----

    fun openSshScreen(preferredType: SshHostType? = null) {
        sshHosts = SshVault.loadHosts(appContext)
        if (preferredType != null) {
            val match = sshHosts.firstOrNull { it.type == preferredType }
            if (match != null) sshSelectedHostId = match.id
        }
        if (sshSelectedHostId == null || sshHosts.none { it.id == sshSelectedHostId }) {
            sshSelectedHostId = sshHosts.firstOrNull()?.id
        }
        if (sshConnectedHostId != null && !sshClient.isConnected) {
            sshConnectedHostId = null
            sshConnectedEndpoint = ""
            sshConnectedRoute = ""
        }
        showSshScreen = true
    }

    fun selectSshHost(hostId: String) {
        sshSelectedHostId = hostId
        sshError = ""
    }

    fun buildRouterSshDraftFromActiveProfile(): SshHostConfig {
        val prof = activeProfile
        val lanFromUrl = prof?.controlUrl?.let {
            runCatching { android.net.Uri.parse(it).host.orEmpty() }.getOrDefault("")
        }.orEmpty()
        val lanHost = wrtOverview?.lanIp?.takeIf { it.isNotBlank() } ?: lanFromUrl
        val wanHost = wrtOverview?.wanIp?.takeIf { it.isNotBlank() } ?: ""
        return SshHostConfig(
            name = prof?.name?.takeIf { it.isNotBlank() }?.let { "$it (SSH)" } ?: "OpenWrt 路由器",
            type = SshHostType.ROUTER,
            host = lanHost,
            port = 22,
            wanHost = wanHost,
            wanPort = 22,
            username = "root",
            authType = SshAuthType.PASSWORD,
            routePolicy = SshRoutePolicy.AUTO_LAN_FIRST
        )
    }

    fun saveSshHost(config: SshHostConfig, newSecret: String?, newPassphrase: String?) {
        if (sshConnectedHostId == config.id) {
            disconnectSsh(silent = true)
        }
        sshHosts = SshVault.upsertHost(appContext, config, newSecret, newPassphrase)
        sshSelectedHostId = config.id
        sshError = ""
        sshNotice = "已保存主机「${config.name.ifBlank { config.host }}」（凭据由 Android Keystore AES-256 加密存储）"
    }

    fun deleteSshHost(hostId: String) {
        if (sshConnectedHostId == hostId) {
            disconnectSsh(silent = true)
        }
        sshHosts = SshVault.deleteHost(appContext, hostId)
        if (sshSelectedHostId == hostId) {
            sshSelectedHostId = sshHosts.firstOrNull()?.id
        }
        sshError = ""
        sshNotice = "已删除 SSH 主机及其加密凭据"
    }

    fun oneTapSshLogin(
        hostId: String,
        proof: BiometricAuthProof?,
        overridePolicy: SshRoutePolicy? = null,
        acceptFingerprint: String? = null
    ) {
        if (sshConnecting || sshRunning) return
        val gate = sshGate.verifyLoginProof(hostId, proof)
        if (gate.isFailure) {
            sshError = gate.exceptionOrNull()?.message ?: "生物识别校验未通过"
            return
        }
        val host = sshHosts.firstOrNull { it.id == hostId }
        if (host == null) {
            sshError = "未找到对应的 SSH 主机配置"
            return
        }
        sshSelectedHostId = hostId
        sshError = ""
        sshNotice = ""
        sshHostKeyPrompt = null
        sshPendingCommandConfirm = null
        sshConnecting = true

        scope.launch {
            try {
                val (secret, passphrase) = withContext(Dispatchers.IO) {
                    SshVault.readSecret(appContext, hostId) to SshVault.readPassphrase(appContext, hostId)
                }
                if (secret.isNullOrBlank()) {
                    sshConnecting = false
                    sshError = "未读取到已加密的登录凭据，请编辑主机重新填写密码或私钥"
                    return@launch
                }
                val outcome = withContext(Dispatchers.IO) {
                    sshClient.connect(
                        config = host,
                        secret = secret,
                        passphrase = passphrase,
                        overridePolicy = overridePolicy,
                        acceptFingerprint = acceptFingerprint
                    )
                }
                when (outcome) {
                    is SshClientManager.ConnectOutcome.Connected -> {
                        sshHosts = SshVault.updateFingerprintAndStats(
                            ctx = appContext,
                            hostId = hostId,
                            fingerprint = outcome.fingerprint.takeIf { it.isNotBlank() },
                            lastRoute = outcome.routeLabel,
                            lastConnected = System.currentTimeMillis()
                        )
                        sshConnectedHostId = outcome.hostId
                        sshConnectedEndpoint = outcome.endpointDisplay
                        sshConnectedRoute = outcome.routeLabel
                        sshNotice = outcome.fallbackNotice.ifBlank {
                            "一键登录成功：${outcome.endpointDisplay}（${outcome.routeLabel}）"
                        }
                    }
                    is SshClientManager.ConnectOutcome.HostKeyPromptRequired -> {
                        sshConnectedHostId = null
                        sshConnectedEndpoint = ""
                        sshConnectedRoute = ""
                        sshHostKeyPrompt = outcome.prompt
                    }
                    is SshClientManager.ConnectOutcome.Failed -> {
                        sshConnectedHostId = null
                        sshConnectedEndpoint = ""
                        sshConnectedRoute = ""
                        sshError = outcome.message
                    }
                }
            } catch (e: Exception) {
                sshConnectedHostId = null
                sshConnectedEndpoint = ""
                sshConnectedRoute = ""
                sshError = "SSH 登录异常：${friendlyError(e)}"
            } finally {
                sshConnecting = false
            }
        }
    }

    fun dismissSshHostKeyPrompt() {
        sshHostKeyPrompt = null
    }

    fun requestSshCommandPreview(rawCommand: String = sshCommandInput) {
        if (sshRunning) {
            sshError = "当前已有命令正在执行，请等待完成或先点击中断"
            return
        }
        val activeId = sshConnectedHostId
        if (activeId.isNullOrBlank() || !sshClient.isConnected) {
            sshConnectedHostId = null
            sshConnectedEndpoint = ""
            sshConnectedRoute = ""
            sshError = "SSH 会话未连接或已断开，请先完成指纹一键登录"
            return
        }
        val assessment = SshCommandGuard.assess(rawCommand)
        if (!assessment.valid) {
            sshError = assessment.error
            return
        }
        val host = sshHosts.firstOrNull { it.id == activeId }
        sshError = ""
        sshPendingCommandConfirm = PendingSshCommandConfirm(
            hostId = activeId,
            hostName = host?.name?.ifBlank { host.host } ?: sshConnectedEndpoint,
            endpointDisplay = sshConnectedEndpoint,
            routeLabel = sshConnectedRoute,
            command = assessment.normalizedCommand,
            highRisk = assessment.highRisk,
            riskReason = assessment.riskReason
        )
    }

    fun dismissSshCommandPreview() {
        sshPendingCommandConfirm = null
    }

    fun executeConfirmedSshCommand(proof: BiometricAuthProof?) {
        if (sshRunning) return
        val preview = sshPendingCommandConfirm
        val gate = sshGate.verifyCommandProof(sshConnectedHostId, preview, proof)
        if (gate.isFailure) {
            sshError = gate.exceptionOrNull()?.message ?: "命令执行认证未通过"
            return
        }
        val cmd = gate.getOrThrow()
        val hostName = preview?.hostName.orEmpty()
        val routeLabel = preview?.routeLabel.orEmpty()
        sshPendingCommandConfirm = null
        sshError = ""
        sshNotice = ""
        sshRunning = true

        val rec = SshCommandRecord(
            hostName = hostName,
            routeLabel = routeLabel,
            command = cmd,
            output = "",
            exitCode = null,
            running = true
        )
        sshRecords.add(0, rec)
        while (sshRecords.size > 30) sshRecords.removeAt(sshRecords.lastIndex)

        sshExecJob = scope.launch {
            var lastUiUpdateMs = 0L
            try {
                val res = withContext(Dispatchers.IO) {
                    sshClient.execute(cmd) { partial ->
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastUiUpdateMs >= 80L) {
                            lastUiUpdateMs = now
                            scope.launch(Dispatchers.Main.immediate) {
                                val idx = sshRecords.indexOfFirst { it.id == rec.id }
                                if (idx >= 0) sshRecords[idx] = sshRecords[idx].copy(output = partial)
                            }
                        }
                    }
                }
                val idx = sshRecords.indexOfFirst { it.id == rec.id }
                if (idx >= 0) {
                    sshRecords[idx] = sshRecords[idx].copy(
                        output = res.output,
                        exitCode = res.exitCode,
                        running = false
                    )
                }
                sshNotice = when {
                    res.cancelled -> "命令已中断"
                    res.exitCode == 0 -> "命令执行完成（exit 0）"
                    else -> "命令执行完成（exit ${res.exitCode ?: "?"}）"
                }
            } catch (e: Exception) {
                val msg = friendlyError(e)
                val idx = sshRecords.indexOfFirst { it.id == rec.id }
                if (idx >= 0) {
                    sshRecords[idx] = sshRecords[idx].copy(
                        output = (sshRecords[idx].output + "\n[错误] $msg").trim(),
                        exitCode = -1,
                        running = false
                    )
                }
                if (!sshClient.isConnected) {
                    sshConnectedHostId = null
                    sshConnectedEndpoint = ""
                    sshConnectedRoute = ""
                }
                sshError = "执行失败：$msg"
            } finally {
                sshRunning = false
            }
        }
    }

    fun cancelSshCommand() {
        sshClient.cancelRunningCommand()
    }

    fun disconnectSsh(silent: Boolean = false) {
        sshExecJob?.cancel()
        sshExecJob = null
        sshClient.disconnect()
        sshConnectedHostId = null
        sshConnectedEndpoint = ""
        sshConnectedRoute = ""
        sshRunning = false
        sshPendingCommandConfirm = null
        if (!silent) {
            sshError = ""
            sshNotice = "已安全断开 SSH 会话"
        }
    }

    fun clearSshRecords() {
        sshRecords.clear()
    }

    fun destroy() {
        stopLiveTelemetry()
        sshClient.disconnect()
        scope.cancel()
        diagExecutor.shutdownNow()
    }

    private fun friendlyError(e: Throwable): String {
        val m = e.message?.trim().orEmpty()
        return when (e) {
            is java.net.ConnectException, is java.net.NoRouteToHostException ->
                "无法连接路由器控制端，请确认手机与路由器在同一局域网 Wi-Fi 且未开启手机 VPN（$m）"
            is java.net.SocketTimeoutException ->
                "连接超时，请检查路由器局域网地址、Wi-Fi 连接及控制端端口（:8081）"
            is java.net.UnknownHostException ->
                "无法解析地址，请检查网络或路由器 IP/域名（$m）"
            else -> if (m.isEmpty()) e.javaClass.simpleName else m.take(220)
        }
    }
}
