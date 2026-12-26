package io.github.xhr666.openclashlink.ui.screens

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.xhr666.openclashlink.AppLog
import io.github.xhr666.openclashlink.LinkService
import io.github.xhr666.openclashlink.data.AppStyle
import io.github.xhr666.openclashlink.data.AppUpdater
import io.github.xhr666.openclashlink.data.UpdateChannel
import io.github.xhr666.openclashlink.state.AppStateHolder
import io.github.xhr666.openclashlink.ui.components.*
import io.github.xhr666.openclashlink.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.StandardCharsets

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(state: AppStateHolder) {
    val p = LocalSignalPalette.current
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val appSet = state.appearance

    var intervalDraft by remember(state.lgConfig.checkInterval) { mutableStateOf(state.lgConfig.checkInterval.toString()) }
    var autoCheckDraft by remember(state.lgConfig.autoCheck) { mutableStateOf(state.lgConfig.autoCheck) }
    var allowSecDraft by remember(state.lgConfig.allowSeconds) { mutableStateOf(state.lgConfig.allowSeconds.toString()) }
    var graceSecDraft by remember(state.lgConfig.graceSeconds) { mutableStateOf(state.lgConfig.graceSeconds.toString()) }
    var logDialogType by remember { mutableStateOf<String?>(null) }
    var logDialogContent by remember { mutableStateOf("") }
    var notifDeniedHint by remember { mutableStateOf(false) }

    // Android 13-16 runtime POST_NOTIFICATIONS launcher with explicit cancellation feedback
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

    val versionName = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "3.0.0" }.getOrDefault("3.0.0")
    }

    LaunchedEffect(logDialogType) {
        val t = logDialogType ?: return@LaunchedEffect
        logDialogContent = "正在加载日志…"
        logDialogContent = withContext(Dispatchers.IO) { AppLog.read(t) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { state.showSettingsScreen = false }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = p.ink)
            }
            Text("应用与守卫设置", style = MaterialTheme.typography.headlineSmall, color = p.ink)
        }

        FeedbackBanner(snapshot = state.feedbackSnapshot, onDismiss = { state.dismissFeedback() })

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(p.sectionGap),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            // 1. LeakGuard Auto-Check Interval & Read-only Policy
            if (state.activeProfile != null) {
                item(key = "lg_interval") {
                    SignalCard(highlightBorder = p.healthy.copy(alpha = 0.45f)) {
                        SectionHeader(
                            title = "LeakGuard 健康检测周期",
                            subtitle = "只做只读健康检测与告警，绝不自动断网；阻断仅限手动二次确认"
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("开启定时自动健康检测", style = MaterialTheme.typography.bodyMedium, color = p.ink)
                            Switch(checked = autoCheckDraft, onCheckedChange = { autoCheckDraft = it })
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("快捷选择检测周期", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf(10, 30, 60, 180, 300).forEach { sec ->
                                val sel = intervalDraft == sec.toString()
                                FilterChip(
                                    selected = sel,
                                    onClick = { intervalDraft = sec.toString() },
                                    label = {
                                        SingleLineLabel(if (sec >= 60) "${sec / 60}分" else "${sec}秒")
                                    }
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = allowSecDraft,
                                onValueChange = { allowSecDraft = it.filter { ch -> ch.isDigit() }.take(5) },
                                label = { Text("解除阻断放行 (30–86400s)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = graceSecDraft,
                                onValueChange = { graceSecDraft = it.filter { ch -> ch.isDigit() }.take(4) },
                                label = { Text("宽限秒数 (0–3600s)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = intervalDraft,
                                onValueChange = { intervalDraft = it.filter { ch -> ch.isDigit() }.take(4) },
                                label = { Text("自定义间隔 (5–3600 秒)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                contentPadding = CompactButtonPadding,
                                onClick = {
                                    val sec = intervalDraft.toIntOrNull()?.coerceIn(5, 3600) ?: 30
                                    val aSec = allowSecDraft.toIntOrNull()?.coerceIn(30, 86400) ?: 600
                                    val gSec = graceSecDraft.toIntOrNull()?.coerceIn(0, 3600) ?: 30
                                    intervalDraft = sec.toString()
                                    allowSecDraft = aSec.toString()
                                    graceSecDraft = gSec.toString()
                                    state.saveLeakGuardConfig(sec, autoCheckDraft, graceSeconds = gSec, allowSeconds = aSec)
                                }
                            ) {
                                SingleLineLabel("保存到路由")
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        HorizontalDivider(color = p.hairline)
                        Spacer(Modifier.height(10.dp))
                        val allowCnt = state.guardListState?.allowIps?.size ?: 0
                        val blockCnt = state.guardListState?.blockIps?.size ?: 0
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                contentPadding = CompactButtonPadding,
                                onClick = { state.openGuardListDialog() },
                                modifier = Modifier.weight(1.2f)
                            ) { SingleLineLabel("allow_ips / 阻断名单 ($allowCnt/$blockCnt)") }
                            OutlinedButton(
                                contentPadding = CompactButtonPadding,
                                onClick = { state.openAclDialog() },
                                modifier = Modifier.weight(1f)
                            ) { SingleLineLabel("OpenClash ACL") }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "allow_ips 白名单中的设备在切换失败自动断网或手动阻断时仍可保留外网访问；支持手动输入静态 IP / CIDR 网段。",
                            style = MaterialTheme.typography.labelSmall,
                            color = p.inkFaint
                        )
                    }
                }
            }

            // 2. Notifications & System Overlay (with Android 13-16 runtime permission dialog!)
            item(key = "notif_overlay") {
                val hasNotifPerm = Build.VERSION.SDK_INT < 33 ||
                    ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                SignalCard {
                    SectionHeader(
                        title = "常驻通知与悬浮提醒",
                        subtitle = if (hasNotifPerm) "通知权限已就绪 · 支持 AWG / Hy2 / 机场全模式常驻" else "开启常驻监控时将弹出系统通知授权询问"
                    )
                    SettingToggleRow("状态栏常驻监控服务", "静音常驻显示模式、实时速率、出口 IP 与 DNS 健康状态", state.notifyEnabled) { wantEnable ->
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
                    if (notifDeniedHint || (!hasNotifPerm && Build.VERSION.SDK_INT >= 33)) {
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(p.warning.copy(alpha = 0.12f))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (notifDeniedHint) "已取消通知授权；如系统不再弹窗可前往应用设置开启" else "当前尚未授予系统通知权限",
                                style = MaterialTheme.typography.labelSmall,
                                color = p.warning,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            TextButton(
                                contentPadding = TightButtonPadding,
                                onClick = {
                                    runCatching {
                                        val i = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                            .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                                        ctx.startActivity(i)
                                    }
                                }
                            ) {
                                SingleLineLabel("去设置开启")
                            }
                        }
                    }
                    val canOverlay = Settings.canDrawOverlays(ctx)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            contentPadding = CompactButtonPadding,
                            onClick = {
                                runCatching {
                                    ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            SingleLineLabel(if (canOverlay) "悬浮窗已授权" else "开启悬浮窗权限")
                        }
                        FilledTonalButton(
                            contentPadding = CompactButtonPadding,
                            onClick = {
                                if (!Settings.canDrawOverlays(ctx)) {
                                    Toast.makeText(ctx, "请先开启「悬浮窗权限」后再预览提醒", Toast.LENGTH_LONG).show()
                                    runCatching {
                                        ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
                                    }
                                    return@FilledTonalButton
                                }
                                val intent = Intent(ctx, LinkService::class.java).setAction(LinkService.ACTION_PREVIEW)
                                val ok = runCatching {
                                    if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(intent) else ctx.startService(intent)
                                }
                                Toast.makeText(
                                    ctx,
                                    if (ok.isSuccess) "已发送悬浮提醒预览" else "启动预览失败：${ok.exceptionOrNull()?.message ?: "系统限制"}",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            modifier = Modifier.weight(1f)
                        ) { SingleLineLabel("预览悬浮提醒") }
                    }
                }
            }

            // 3. Appearance, Theme, Accent, Density, Accessibility & Default Style
            item(key = "appearance") {
                SignalCard {
                    SectionHeader("外观、动效与双样式偏好", "实时生效，支持无障碍大字号与减弱动效")
                    Text("明暗主题", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(vertical = 6.dp)
                    ) {
                        ThemePreference.entries.forEach { t ->
                            FilterChip(
                                selected = appSet.theme == t,
                                onClick = { state.updateAppearance(appSet.copy(theme = t)) },
                                label = { SingleLineLabel(t.label) }
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Text("强调色调", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(vertical = 8.dp)
                    ) {
                        AccentPalette.entries.forEach { acc ->
                            val c = Color(if (p.isDark) acc.darkHex else acc.lightHex)
                            val sel = appSet.accent == acc
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(if (sel) 3.dp else 1.dp, if (sel) p.ink else p.hairline, CircleShape)
                                    .clickable { state.updateAppearance(appSet.copy(accent = acc)) }
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Text("默认启动样式", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(vertical = 6.dp)
                    ) {
                        AppStyle.entries.forEach { st ->
                            FilterChip(
                                selected = appSet.defaultStyle == st,
                                onClick = {
                                    state.updateAppearance(appSet.copy(defaultStyle = st))
                                    state.switchStyle(st)
                                },
                                label = { SingleLineLabel(st.label) }
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Text("信息密度", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(vertical = 6.dp)
                    ) {
                        UiDensity.entries.forEach { d ->
                            FilterChip(
                                selected = appSet.density == d,
                                onClick = { state.updateAppearance(appSet.copy(density = d)) },
                                label = { SingleLineLabel(d.label) }
                            )
                        }
                    }

                    SettingToggleRow("大字号显示（无障碍）", "放大全局正文与指标字号", appSet.largeFont) {
                        state.updateAppearance(appSet.copy(largeFont = it))
                    }
                    SettingToggleRow("减弱动效", "关闭脉冲、骨架屏动画与弹性过渡", appSet.reduceMotion) {
                        state.updateAppearance(appSet.copy(reduceMotion = it))
                    }
                }
            }

            // 4. In-App GitHub Releases Updater
            item(key = "app_update") {
                val us = state.updateState
                SignalCard(highlightBorder = if (us.hasUpdate) p.accent.copy(alpha = 0.65f) else null) {
                    SectionHeader(
                        title = "应用更新（GitHub Releases）",
                        subtitle = "当前版本 v$versionName · 源：${AppUpdater.REPO_SLUG}",
                        trailing = {
                            if (us.hasUpdate && us.latest != null) {
                                StatusPill("有新版 ${us.latest.tagName}", p.accent)
                            } else {
                                StatusPill(if (state.updateChannel == UpdateChannel.STABLE) "正式通道" else "预发布", p.inkMuted)
                            }
                        }
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        UpdateChannel.entries.forEach { ch ->
                            FilterChip(
                                selected = state.updateChannel == ch,
                                onClick = { state.setUpdateChannelPref(ch, recheck = false) },
                                label = { SingleLineLabel(ch.label) }
                            )
                        }
                    }
                    SettingToggleRow("启动时自动检查更新", "仅静默查询 GitHub，绝不自动下载或安装", state.updateAutoCheck) {
                        state.setUpdateAutoCheckPref(it)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            enabled = !us.checking && !us.downloading,
                            contentPadding = CompactButtonPadding,
                            onClick = { state.checkForUpdate(silent = false) },
                            modifier = Modifier.weight(1f)
                        ) { SingleLineLabel(if (us.checking) "检查中…" else "检查更新") }
                        if (us.hasUpdate && us.latest != null) {
                            Button(
                                enabled = !us.downloading,
                                contentPadding = CompactButtonPadding,
                                onClick = { state.downloadAndInstallUpdate(ctx) },
                                modifier = Modifier.weight(1.2f)
                            ) {
                                SingleLineLabel(
                                    when {
                                        us.downloading -> "下载中 ${us.downloadProgress}%"
                                        us.downloadedPath.isNotBlank() -> "立即安装"
                                        else -> "下载并安装"
                                    }
                                )
                            }
                        }
                    }
                    if (us.downloading) {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { (us.downloadProgress / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(99.dp)),
                            color = p.accent,
                            trackColor = p.hairline
                        )
                    }
                    if (us.message.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(us.message, style = MaterialTheme.typography.bodySmall, color = if (us.hasUpdate) p.accent else p.inkMuted)
                        if (state.updateChannel == UpdateChannel.STABLE && us.latest == null && us.message.contains("Pre-release")) {
                            TextButton(
                                contentPadding = TightButtonPadding,
                                onClick = { state.setUpdateChannelPref(UpdateChannel.PRE_RELEASE, recheck = true) }
                            ) { SingleLineLabel("切到 Pre-release 检查") }
                        }
                    }
                    if (us.error.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(us.error, style = MaterialTheme.typography.bodySmall, color = p.danger)
                    }
                    us.latest?.let { rel ->
                        Spacer(Modifier.height(8.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(p.cardElevated)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                "${rel.name} (${rel.tagName})${if (rel.preRelease) " · Pre-release" else ""} · ${AppUpdater.formatBytes(rel.apkSize)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = p.ink,
                                fontWeight = FontWeight.Bold
                            )
                            if (rel.publishedAt.isNotBlank()) {
                                Text("发布日期：${rel.publishedAt}", style = MaterialTheme.typography.labelSmall, color = p.inkFaint)
                            }
                            if (rel.body.isNotBlank()) {
                                Text(rel.body.take(400), style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
                            }
                            TextButton(
                                contentPadding = TightButtonPadding,
                                onClick = {
                                    if (rel.htmlUrl.startsWith("https://")) {
                                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(rel.htmlUrl))) }
                                    }
                                }
                            ) { SingleLineLabel("在 GitHub 查看完整说明") }
                        }
                    }
                }
            }

            // 5. About, Router Companion Compatibility & Docs
            item(key = "about") {
                val compVer = state.modeStatus.companionVersion.ifBlank { if (state.activeProfile != null) "旧版/未上报" else "未配对" }
                SignalCard {
                    SectionHeader("关于、开源与路由器配套", "MIT 开源 · 仅作局域网控制器，不创建本机 VPN")
                    MetricKvRow("客户端版本", "v$versionName")
                    MetricKvRow("路由器配套脚本", compVer, if (state.companionOutdated) p.warning else p.ink)
                    if (state.companionOutdated) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "检测到路由器脚本较旧，部分新功能（如传输层切换、失败断网保护）需更新路由器伴侣脚本。",
                            style = MaterialTheme.typography.labelSmall,
                            color = p.warning
                        )
                        Spacer(Modifier.height(4.dp))
                        OutlinedButton(
                            contentPadding = CompactButtonPadding,
                            onClick = {
                                clipboard.setText(AnnotatedString(AppUpdater.ROUTER_INSTALL_CMD))
                                Toast.makeText(ctx, "已复制路由器一键升级命令", Toast.LENGTH_SHORT).show()
                            }
                        ) { SingleLineLabel("复制路由器升级命令") }
                    }
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        OutlinedButton(
                            contentPadding = TightButtonPadding,
                            onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AppUpdater.REPO_URL))) } }
                        ) { SingleLineLabel("README") }
                        OutlinedButton(
                            contentPadding = TightButtonPadding,
                            onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AppUpdater.DEPLOY_DOC_URL))) } }
                        ) { SingleLineLabel("部署文档") }
                        OutlinedButton(
                            contentPadding = TightButtonPadding,
                            onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AppUpdater.CONTROL_API_URL))) } }
                        ) { SingleLineLabel("API 文档") }
                        OutlinedButton(
                            contentPadding = TightButtonPadding,
                            onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AppUpdater.CHANGELOG_URL))) } }
                        ) { SingleLineLabel("更新日志") }
                        OutlinedButton(
                            contentPadding = TightButtonPadding,
                            onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AppUpdater.LICENSE_URL))) } }
                        ) { SingleLineLabel("MIT 协议") }
                    }
                }
            }

            // 6. Logs, Export & Maintenance (async I/O off main thread)
            item(key = "logs") {
                SignalCard {
                    SectionHeader("日志与维护", "OpenClash Link v$versionName")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            contentPadding = TightButtonPadding,
                            onClick = { logDialogType = AppLog.RUNTIME },
                            modifier = Modifier.weight(1f)
                        ) { SingleLineLabel("运行日志") }
                        OutlinedButton(
                            contentPadding = TightButtonPadding,
                            onClick = { logDialogType = AppLog.ANR },
                            modifier = Modifier.weight(1f)
                        ) { SingleLineLabel("ANR 日志") }
                        OutlinedButton(
                            contentPadding = TightButtonPadding,
                            onClick = { logDialogType = AppLog.CRASH },
                            modifier = Modifier.weight(1f)
                        ) { SingleLineLabel("崩溃日志") }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        TextButton(
                            contentPadding = CompactButtonPadding,
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    AppLog.clearAll()
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(ctx, "日志已清空", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { SingleLineLabel("清空日志") }
                        TextButton(
                            contentPadding = CompactButtonPadding,
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    ctx.cacheDir?.deleteRecursively()
                                    withContext(Dispatchers.Main) {
                                        state.clearUpdateCacheState()
                                        Toast.makeText(ctx, "缓存已清理", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { SingleLineLabel("清理缓存") }
                    }
                }
            }
        }
    }

    logDialogType?.let { type ->
        val isLoading = logDialogContent == "正在加载日志…" || logDialogContent.isEmpty()
        SignalBottomSheet(
            title = AppLog.title(type),
            onDismiss = { logDialogType = null },
            footer = {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        contentPadding = CompactButtonPadding,
                        enabled = !isLoading,
                        onClick = {
                            clipboard.setText(AnnotatedString(logDialogContent))
                            Toast.makeText(ctx, "已复制", Toast.LENGTH_SHORT).show()
                        }
                    ) { SingleLineLabel("复制") }
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        contentPadding = CompactButtonPadding,
                        enabled = !isLoading,
                        onClick = {
                            val snapshot = logDialogContent
                            val appCtx = ctx.applicationContext
                            state.scope.launch {
                                val msg = withContext(Dispatchers.IO) { exportLogToDownloads(appCtx, type, snapshot) }
                                Toast.makeText(appCtx, msg, Toast.LENGTH_LONG).show()
                            }
                            logDialogType = null
                        }
                    ) { SingleLineLabel("导出") }
                    Button(
                        modifier = Modifier.weight(1f),
                        contentPadding = CompactButtonPadding,
                        onClick = { logDialogType = null }
                    ) { SingleLineLabel("关闭") }
                }
            }
        ) {
            // Fixed height container prevents any vertical jumping while logs load asynchronously
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.cardElevated)
                    .padding(12.dp),
                contentAlignment = if (isLoading) Alignment.Center else Alignment.TopStart
            ) {
                if (isLoading) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), color = p.accent, strokeWidth = 2.5.dp)
                        Text("正在加载日志…", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        item {
                            Text(
                                logDialogContent.ifBlank { "（暂无日志记录）" },
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = p.inkMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val p = LocalSignalPalette.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = p.ink)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = p.inkFaint)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private fun exportLogToDownloads(ctx: android.content.Context, type: String, content: String): String {
    return try {
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, AppLog.fileName(type))
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/OpenClashLink")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                ?: return "导出失败：无法创建文件"
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray(StandardCharsets.UTF_8)) }
            cv.clear()
            cv.put(MediaStore.Downloads.IS_PENDING, 0)
            ctx.contentResolver.update(uri, cv, null, null)
            "已导出至 Download/OpenClashLink"
        } else {
            val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "OpenClashLink")
            dir.mkdirs()
            val out = File(dir, AppLog.fileName(type))
            out.writeText(content, StandardCharsets.UTF_8)
            "已导出至 ${out.absolutePath}"
        }
    } catch (e: Exception) {
        "导出失败：${e.message}"
    }
}
