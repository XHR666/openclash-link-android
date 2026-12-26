package io.github.xhr666.openclashlink.ui.screens

import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import io.github.xhr666.openclashlink.ssh.*
import io.github.xhr666.openclashlink.state.AppStateHolder
import io.github.xhr666.openclashlink.ui.components.*
import io.github.xhr666.openclashlink.ui.icons.AppIcons
import io.github.xhr666.openclashlink.ui.theme.LocalSignalPalette
import java.text.SimpleDateFormat
import java.util.*

/**
 * Biometric-protected SSH Remote Terminal for both OpenWrt Router (LAN + WAN failover) and VPS.
 *
 * Security & UX invariants:
 * 1. One-tap login ALWAYS requires Android system Biometric / Device Credential authentication
 *    before decrypting Keystore-protected credentials and connecting.
 * 2. Executing ANY command ALWAYS opens an on-screen preview confirmation sheet showing target host
 *    and exact command, then requires a SECOND fresh system Biometric / Device Credential auth
 *    before sending the command over SSH.
 * 3. Preset chips only fill the input box; they never bypass preview or biometric auth.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SshScreen(state: AppStateHolder, onBack: () -> Unit) {
    val p = LocalSignalPalette.current
    val ctx = LocalContext.current
    val activity = remember(ctx) { ctx.findFragmentActivity() }
    val clipboard = LocalClipboardManager.current

    var showHostEditor by remember { mutableStateOf(false) }
    var editingHost by remember { mutableStateOf<SshHostConfig?>(null) }
    var deleteTarget by remember { mutableStateOf<SshHostConfig?>(null) }
    var routeOverride by remember(state.sshSelectedHostId) { mutableStateOf<SshRoutePolicy?>(null) }

    val selectedHost = state.sshHosts.firstOrNull { it.id == state.sshSelectedHostId }
        ?: state.sshHosts.firstOrNull()
    val isConnectedToSelected = selectedHost != null && state.sshConnectedHostId == selectedHost.id
    val connectedHost = state.sshHosts.firstOrNull { it.id == state.sshConnectedHostId }

    fun triggerBiometricLogin(
        host: SshHostConfig,
        overridePolicy: SshRoutePolicy? = routeOverride,
        acceptFingerprint: String? = null
    ) {
        val act = activity
        if (act == null) {
            state.sshError = "当前界面上下文无法调起系统生物识别认证"
            return
        }
        val title = if (acceptFingerprint != null) "验证指纹并信任主机指纹" else "指纹验证 · SSH 一键登录"
        val sub = "${host.name.ifBlank { host.host }} (${host.type.shortLabel})"
        BiometricAuthHelper.authenticate(
            activity = act,
            title = title,
            subtitle = sub,
            description = "验证通过后将自动解密凭据并登录主机",
            purpose = BiometricPurpose.SSH_ONE_TAP_LOGIN,
            boundHostId = host.id,
            onSuccess = { proof ->
                state.oneTapSshLogin(
                    hostId = host.id,
                    proof = proof,
                    overridePolicy = overridePolicy,
                    acceptFingerprint = acceptFingerprint
                )
            },
            onError = { errMsg ->
                state.sshError = errMsg
            }
        )
    }

    fun triggerBiometricCommandExec(pending: PendingSshCommandConfirm) {
        val act = activity
        if (act == null) {
            state.sshError = "当前界面上下文无法调起系统生物识别认证"
            return
        }
        val cmdPreview = pending.command.replace('\n', ' ').take(90)
        BiometricAuthHelper.authenticate(
            activity = act,
            title = if (pending.highRisk) "高危命令 · 验证指纹执行" else "验证指纹 · 执行 SSH 命令",
            subtitle = "${pending.hostName} (${pending.routeLabel})",
            description = cmdPreview,
            purpose = BiometricPurpose.SSH_EXECUTE_COMMAND,
            boundHostId = pending.hostId,
            boundCommand = pending.command,
            onSuccess = { proof ->
                state.executeConfirmedSshCommand(proof)
            },
            onError = { errMsg ->
                state.sshError = errMsg
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        // Top Header
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = p.ink)
                }
                Column {
                    Text("SSH 远程终端", style = MaterialTheme.typography.headlineSmall, color = p.ink)
                    Text("支持路由器 LAN / WAN 与 VPS · 双重生物识别", style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
                }
            }
            FilledTonalButton(
                onClick = {
                    editingHost = null
                    showHostEditor = true
                },
                contentPadding = CompactButtonPadding
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                SingleLineLabel("新增")
            }
        }

        // Inline error / notice banners
        if (state.sshError.isNotBlank()) {
            SshStatusBanner(
                text = state.sshError,
                tone = p.danger,
                onDismiss = { state.sshError = "" }
            )
            Spacer(Modifier.height(8.dp))
        } else if (state.sshNotice.isNotBlank()) {
            SshStatusBanner(
                text = state.sshNotice,
                tone = p.healthy,
                onDismiss = { state.sshNotice = "" }
            )
            Spacer(Modifier.height(8.dp))
        }

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(p.sectionGap),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            // 1. Host Manager & Selector Card
            item(key = "ssh_hosts") {
                SignalCard(
                    highlightBorder = if (state.sshConnectedHostId != null) p.healthy.copy(alpha = 0.55f) else p.accent.copy(alpha = 0.35f)
                ) {
                    SectionHeader(
                        title = "SSH 主机列表",
                        subtitle = "凭据由 Android Keystore AES-256 加密存储，不随普通配置导出",
                        trailing = if (state.sshConnectedHostId != null) {
                            { StatusPill("已连 · ${state.sshConnectedRoute}", p.healthy, pulsing = true) }
                        } else null
                    )

                    if (state.sshHosts.isEmpty()) {
                        Text(
                            "尚未添加 SSH 主机。支持同时添加 OpenWrt 路由器（可配局域网主地址 + 远程 WAN 地址自动切换）和 VPS 服务器。",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkMuted
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    editingHost = if (state.activeProfile != null) state.buildRouterSshDraftFromActiveProfile() else null
                                    showHostEditor = true
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = CompactButtonPadding
                            ) { SingleLineLabel("添加路由器") }
                            OutlinedButton(
                                onClick = {
                                    editingHost = SshHostConfig(
                                        name = "VPS 服务器",
                                        type = SshHostType.VPS,
                                        username = "root",
                                        port = 22
                                    )
                                    showHostEditor = true
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = CompactButtonPadding
                            ) { SingleLineLabel("添加 VPS") }
                        }
                    } else {
                        state.sshHosts.forEach { host ->
                            val isSel = selectedHost?.id == host.id
                            val isConn = state.sshConnectedHostId == host.id
                            val borderColor = when {
                                isConn -> p.healthy
                                isSel -> p.accent
                                else -> p.hairline
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (isSel) p.accentSoft else p.cardElevated)
                                    .border(if (isSel || isConn) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(14.dp))
                                    .clickable { state.selectSshHost(host.id) }
                                    .padding(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Icon(
                                            imageVector = if (host.type == SshHostType.ROUTER) AppIcons.Router else AppIcons.Server,
                                            contentDescription = null,
                                            tint = if (isConn) p.healthy else if (isSel) p.accent else p.inkMuted,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = host.name.ifBlank { host.host },
                                                style = MaterialTheme.typography.titleMedium,
                                                color = p.ink,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = host.primaryDisplay,
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                                color = p.inkMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (host.type == SshHostType.ROUTER && host.wanHost.isNotBlank()) {
                                                Text(
                                                    text = "WAN: ${host.wanDisplay}",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                                    color = p.accent,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        StatusPill(
                                            text = if (isConn) state.sshConnectedRoute else host.authType.shortLabel,
                                            tone = if (isConn) p.healthy else p.inkMuted
                                        )
                                        IconButton(
                                            onClick = { editingHost = host; showHostEditor = true },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(Icons.Default.Edit, contentDescription = "编辑", tint = p.inkMuted, modifier = Modifier.size(17.dp))
                                        }
                                        IconButton(
                                            onClick = { deleteTarget = host },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = "删除", tint = p.danger, modifier = Modifier.size(17.dp))
                                        }
                                    }
                                }
                            }
                        }

                        // Route override chips & One-tap Biometric Login button for selected host
                        if (selectedHost != null) {
                            Spacer(Modifier.height(10.dp))
                            if (selectedHost.type == SshHostType.ROUTER && selectedHost.wanHost.isNotBlank()) {
                                val effectivePolicy = routeOverride ?: selectedHost.routePolicy
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    SshRoutePolicy.entries.forEach { pol ->
                                        FilterChip(
                                            selected = effectivePolicy == pol,
                                            onClick = { routeOverride = pol },
                                            label = { SingleLineLabel(pol.shortLabel, style = MaterialTheme.typography.labelSmall) },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                if (isConnectedToSelected) {
                                    OutlinedButton(
                                        onClick = { state.disconnectSsh() },
                                        modifier = Modifier.weight(1f),
                                        border = BorderStroke(1.dp, p.danger.copy(alpha = 0.6f)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = p.danger),
                                        contentPadding = CompactButtonPadding
                                    ) { SingleLineLabel("断开连接") }
                                    FilledTonalButton(
                                        enabled = !state.sshConnecting && !state.sshRunning,
                                        onClick = { triggerBiometricLogin(selectedHost) },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = CompactButtonPadding
                                    ) { SingleLineLabel("重新登录") }
                                } else {
                                    Button(
                                        enabled = !state.sshConnecting && !state.sshRunning,
                                        onClick = {
                                            if (!selectedHost.hasSecret) {
                                                state.sshError = "该主机尚未保存密码或私钥，请先点击右侧编辑补充"
                                            } else {
                                                triggerBiometricLogin(selectedHost)
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        contentPadding = CompactButtonPadding
                                    ) {
                                        if (state.sshConnecting) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = Color.White
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            SingleLineLabel("正在连接…")
                                        } else {
                                            SingleLineLabel("指纹一键登录")
                                        }
                                    }
                                }
                            }
                            if (selectedHost.type == SshHostType.ROUTER && selectedHost.wanHost.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "自动策略：先快速探测局域网 (3.5s)，不在家或局域网不可达时自动切换 WAN 远程地址。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = p.inkFaint
                                )
                            }
                        }
                    }
                }
            }

            // 2. Command Execution Console (Requires Active Session + Preview + Biometric)
            item(key = "ssh_console") {
                val active = state.sshConnectedHostId != null && connectedHost != null
                SignalCard(
                    highlightBorder = if (active) p.accent.copy(alpha = 0.45f) else null
                ) {
                    SectionHeader(
                        title = "命令执行台",
                        subtitle = if (active) {
                            "当前会话：${state.sshConnectedEndpoint} · 执行前将屏幕预览并再次指纹确认"
                        } else {
                            "请先在上方点击「指纹一键登录」建立 SSH 会话"
                        }
                    )

                    // Quick Presets (ONLY fill input box — never execute directly)
                    val presetHostType = connectedHost?.type ?: selectedHost?.type ?: SshHostType.ROUTER
                    val presets = remember(presetHostType) {
                        SshPresets.defaults.filter { it.forType == presetHostType }
                    }
                    Text("常用运维命令（点击填入，仍需预览与指纹确认）", style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
                    Spacer(Modifier.height(4.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        presets.forEach { preset ->
                            AssistChip(
                                onClick = { state.sshCommandInput = preset.command },
                                label = { SingleLineLabel(preset.label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))

                    OutlinedTextField(
                        value = state.sshCommandInput,
                        onValueChange = { state.sshCommandInput = it },
                        label = { Text("输入 SSH 命令") },
                        placeholder = { Text(if (presetHostType == SshHostType.ROUTER) "例如：awg show 或 logread -l 30" else "例如：uptime && df -h") },
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        minLines = 2,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        if (state.sshRunning) {
                            Button(
                                onClick = { state.cancelSshCommand() },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = p.danger),
                                contentPadding = CompactButtonPadding
                            ) {
                                SingleLineLabel("中断当前命令")
                            }
                        } else {
                            OutlinedButton(
                                enabled = state.sshCommandInput.isNotBlank(),
                                onClick = { state.sshCommandInput = "" },
                                modifier = Modifier.weight(0.75f),
                                contentPadding = CompactButtonPadding
                            ) { SingleLineLabel("清空") }
                            Button(
                                enabled = active && state.sshCommandInput.isNotBlank(),
                                onClick = { state.requestSshCommandPreview(state.sshCommandInput) },
                                modifier = Modifier.weight(1.4f),
                                contentPadding = CompactButtonPadding
                            ) { SingleLineLabel("预览并指纹执行") }
                        }
                    }
                }
            }

            // 3. Execution Output History
            if (state.sshRecords.isNotEmpty()) {
                item(key = "ssh_history_hdr") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("执行输出记录 (${state.sshRecords.size})", style = MaterialTheme.typography.titleSmall, color = p.ink)
                        TextButton(
                            onClick = { state.clearSshRecords() },
                            contentPadding = TightButtonPadding
                        ) { SingleLineLabel("清空记录", color = p.inkMuted) }
                    }
                }
                items(state.sshRecords, key = { it.id }) { rec ->
                    SshRecordCard(
                        record = rec,
                        onCopy = { text ->
                            clipboard.setText(AnnotatedString(text))
                            Toast.makeText(ctx, "已复制命令与输出", Toast.LENGTH_SHORT).show()
                        },
                        onReuse = { cmd ->
                            state.sshCommandInput = cmd
                        }
                    )
                }
            }
        }
    }

    // ---- Modal 1: Add / Edit SSH Host Sheet ----
    if (showHostEditor) {
        SshHostEditorSheet(
            initial = editingHost,
            canImportRouter = state.activeProfile != null,
            onImportRouter = { state.buildRouterSshDraftFromActiveProfile() },
            onDismiss = { showHostEditor = false },
            onSave = { cfg, secret, passphrase ->
                state.saveSshHost(cfg, secret, passphrase)
                showHostEditor = false
            }
        )
    }

    // ---- Modal 2: Delete Host Confirmation ----
    deleteTarget?.let { target ->
        SignalBottomSheet(
            title = "删除主机「${target.name.ifBlank { target.host }}」？",
            titleColor = p.danger,
            onDismiss = { deleteTarget = null },
            footer = {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { deleteTarget = null }, modifier = Modifier.weight(1f), contentPadding = CompactButtonPadding) {
                        SingleLineLabel("取消")
                    }
                    Button(
                        onClick = {
                            state.deleteSshHost(target.id)
                            deleteTarget = null
                        },
                        modifier = Modifier.weight(1.2f),
                        colors = ButtonDefaults.buttonColors(containerColor = p.danger),
                        contentPadding = CompactButtonPadding
                    ) { SingleLineLabel("确认删除") }
                }
            }
        ) {
            Text("将从本机移除该主机配置及 Keystore 中的加密密码/私钥，不会影响远程设备本身。", style = MaterialTheme.typography.bodyMedium, color = p.inkMuted)
        }
    }

    // ---- Modal 3: TOFU Host Key Fingerprint Confirmation Sheet ----
    state.sshHostKeyPrompt?.let { prompt ->
        SshHostKeyConfirmSheet(
            prompt = prompt,
            onDismiss = { state.dismissSshHostKeyPrompt() },
            onTrust = {
                val host = state.sshHosts.firstOrNull { it.id == prompt.hostId }
                state.dismissSshHostKeyPrompt()
                if (host != null) {
                    triggerBiometricLogin(
                        host = host,
                        overridePolicy = prompt.overridePolicy,
                        acceptFingerprint = prompt.presentedFingerprint
                    )
                }
            }
        )
    }

    // ---- Modal 4: On-Screen Command Preview -> Triggers Second Biometric Auth ----
    state.sshPendingCommandConfirm?.let { pending ->
        SshCommandPreviewSheet(
            pending = pending,
            onDismiss = { state.dismissSshCommandPreview() },
            onConfirmBiometric = { triggerBiometricCommandExec(pending) }
        )
    }
}

@Composable
private fun SshStatusBanner(text: String, tone: Color, onDismiss: () -> Unit) {
    val p = LocalSignalPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(tone.copy(alpha = if (p.isDark) 0.16f else 0.10f))
            .border(1.dp, tone.copy(alpha = 0.40f), RoundedCornerShape(14.dp))
            .clickable(onClick = onDismiss)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = p.ink, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text("收起", style = MaterialTheme.typography.labelMedium, color = tone)
    }
}

@Composable
private fun SshRecordCard(
    record: SshCommandRecord,
    onCopy: (String) -> Unit,
    onReuse: (String) -> Unit
) {
    val p = LocalSignalPalette.current
    val timeStr = remember(record.timestampMs) {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(record.timestampMs))
    }
    val badgeTone = when {
        record.running -> p.accent
        record.exitCode == 0 -> p.healthy
        else -> p.danger
    }
    val badgeLabel = when {
        record.running -> "执行中"
        record.exitCode != null -> "exit ${record.exitCode}"
        else -> "已中断"
    }
    SignalCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${record.hostName} · ${record.routeLabel} · $timeStr",
                style = MaterialTheme.typography.labelSmall,
                color = p.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            StatusPill(badgeLabel, badgeTone, pulsing = record.running)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "$ ${record.command}",
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
            color = p.accent,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(p.cardElevated)
                .padding(10.dp)
        ) {
            Text(
                text = record.output.ifBlank { if (record.running) "等待远程输出…" else "(无输出)" },
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = p.ink
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            TextButton(
                onClick = { onReuse(record.command) },
                contentPadding = TightButtonPadding,
                modifier = Modifier.weight(1f)
            ) { SingleLineLabel("再次填入") }
            OutlinedButton(
                onClick = { onCopy("$ ${record.command}\n${record.output}") },
                contentPadding = TightButtonPadding,
                modifier = Modifier.weight(1f)
            ) { SingleLineLabel("复制输出") }
        }
    }
}

@Composable
private fun SshCommandPreviewSheet(
    pending: PendingSshCommandConfirm,
    onDismiss: () -> Unit,
    onConfirmBiometric: () -> Unit
) {
    val p = LocalSignalPalette.current
    var ackHighRisk by remember(pending) { mutableStateOf(!pending.highRisk) }

    SignalBottomSheet(
        title = if (pending.highRisk) "高危 SSH 命令确认" else "确认即将执行的 SSH 命令",
        titleColor = if (pending.highRisk) p.danger else p.ink,
        onDismiss = onDismiss,
        footer = {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(0.9f),
                    contentPadding = CompactButtonPadding
                ) { SingleLineLabel("取消") }
                Button(
                    enabled = ackHighRisk,
                    onClick = onConfirmBiometric,
                    modifier = Modifier.weight(1.4f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (pending.highRisk) p.danger else p.accent,
                        contentColor = Color.White
                    ),
                    contentPadding = CompactButtonPadding
                ) { SingleLineLabel("确认并验证指纹") }
            }
        }
    ) {
        MetricKvRow("目标主机", "${pending.hostName} (${pending.routeLabel})")
        MetricKvRow("连接端点", pending.endpointDisplay)
        if (pending.highRisk) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.danger.copy(alpha = 0.14f))
                    .border(1.dp, p.danger.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                    .padding(10.dp)
            ) {
                Text(
                    "高危提示：${pending.riskReason}。请仔细核对命令内容，避免设备断网或数据丢失。",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.danger,
                    fontWeight = FontWeight.Medium
                )
            }
        }
        Text("即将执行的完整命令：", style = MaterialTheme.typography.labelMedium, color = p.inkMuted)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp, max = 180.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(p.cardElevated)
                .border(1.dp, p.hairline, RoundedCornerShape(12.dp))
                .verticalScroll(rememberScrollState())
                .padding(12.dp)
        ) {
            Text(
                text = pending.command,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = p.ink
            )
        }
        if (pending.highRisk) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.cardElevated)
                    .clickable { ackHighRisk = !ackHighRisk }
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Checkbox(checked = ackHighRisk, onCheckedChange = { ackHighRisk = it })
                Spacer(Modifier.width(6.dp))
                Text("我已核对高危命令内容，确认继续验证指纹并执行", style = MaterialTheme.typography.bodySmall, color = p.ink)
            }
        } else {
            Text(
                "点击「确认并验证指纹」后将调起系统指纹/锁屏认证，认证通过才会发送该命令。",
                style = MaterialTheme.typography.labelSmall,
                color = p.inkFaint
            )
        }
    }
}

@Composable
private fun SshHostKeyConfirmSheet(
    prompt: SshHostKeyPrompt,
    onDismiss: () -> Unit,
    onTrust: () -> Unit
) {
    val p = LocalSignalPalette.current
    var ackMismatch by remember(prompt) { mutableStateOf(!prompt.isMismatch) }

    SignalBottomSheet(
        title = if (prompt.isMismatch) "警告：主机密钥指纹已变更！" else "首次连接 · 核对主机指纹",
        titleColor = if (prompt.isMismatch) p.danger else p.accent,
        onDismiss = onDismiss,
        footer = {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f), contentPadding = CompactButtonPadding) {
                    SingleLineLabel("取消")
                }
                Button(
                    enabled = ackMismatch,
                    onClick = onTrust,
                    modifier = Modifier.weight(1.3f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (prompt.isMismatch) p.danger else p.accent,
                        contentColor = Color.White
                    ),
                    contentPadding = CompactButtonPadding
                ) { SingleLineLabel(if (prompt.isMismatch) "信任新指纹" else "信任并登录") }
            }
        }
    ) {
        MetricKvRow("目标主机", "${prompt.hostName} (${prompt.routeLabel})")
        MetricKvRow("地址", prompt.endpointDisplay)
        MetricKvRow("密钥类型", prompt.keyType)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(p.cardElevated)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("服务端当前指纹：", style = MaterialTheme.typography.labelSmall, color = p.accent)
            Text(
                prompt.presentedFingerprint,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = p.ink
            )
            if (prompt.isMismatch && prompt.previousFingerprint.isNotBlank()) {
                HorizontalDivider(color = p.hairline)
                Text("上次记录的指纹：", style = MaterialTheme.typography.labelSmall, color = p.danger)
                Text(
                    prompt.previousFingerprint,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = p.inkMuted
                )
            }
        }
        if (prompt.isMismatch) {
            Text(
                "仅当设备重刷固件或重装系统后才会发生密钥变更；否则可能存在中间人攻击 (MITM)。",
                style = MaterialTheme.typography.bodySmall,
                color = p.danger
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.cardElevated)
                    .clickable { ackMismatch = !ackMismatch }
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Checkbox(checked = ackMismatch, onCheckedChange = { ackMismatch = it })
                Spacer(Modifier.width(6.dp))
                Text("我确认该设备已重装或更换密钥，覆盖保存新指纹", style = MaterialTheme.typography.bodySmall, color = p.ink)
            }
        } else {
            Text(
                "首次连接将记录此 SHA-256 指纹（TOFU）；后续登录若指纹变动会自动拦截警告。",
                style = MaterialTheme.typography.labelSmall,
                color = p.inkMuted
            )
        }
    }
}

@Composable
private fun SshHostEditorSheet(
    initial: SshHostConfig?,
    canImportRouter: Boolean,
    onImportRouter: () -> SshHostConfig,
    onDismiss: () -> Unit,
    onSave: (SshHostConfig, String?, String?) -> Unit
) {
    val p = LocalSignalPalette.current
    val isEdit = initial != null && initial.hasSecret

    var name by remember(initial?.id) { mutableStateOf(initial?.name ?: "") }
    var type by remember(initial?.id) { mutableStateOf(initial?.type ?: SshHostType.ROUTER) }
    var host by remember(initial?.id) { mutableStateOf(initial?.host ?: "") }
    var portText by remember(initial?.id) { mutableStateOf((initial?.port ?: 22).toString()) }
    var wanHost by remember(initial?.id) { mutableStateOf(initial?.wanHost ?: "") }
    var wanPortText by remember(initial?.id) { mutableStateOf((initial?.wanPort ?: 22).toString()) }
    var routePolicy by remember(initial?.id) { mutableStateOf(initial?.routePolicy ?: SshRoutePolicy.AUTO_LAN_FIRST) }
    var username by remember(initial?.id) { mutableStateOf(initial?.username ?: "root") }
    var authType by remember(initial?.id) { mutableStateOf(initial?.authType ?: SshAuthType.PASSWORD) }
    var secret by remember(initial?.id) { mutableStateOf("") }
    var passphrase by remember(initial?.id) { mutableStateOf("") }
    var showSecrets by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }

    SignalBottomSheet(
        title = if (isEdit) "编辑 SSH 主机" else "新增 SSH 主机",
        onDismiss = onDismiss,
        footer = {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f), contentPadding = CompactButtonPadding) {
                    SingleLineLabel("取消")
                }
                Button(
                    modifier = Modifier.weight(1.3f),
                    contentPadding = CompactButtonPadding,
                    onClick = {
                        val h = host.trim()
                        val wh = wanHost.trim()
                        val port = portText.toIntOrNull()
                        val wPort = wanPortText.toIntOrNull() ?: 22
                        val user = username.trim()
                        if (user.isBlank()) {
                            err = "请填写 SSH 用户名"
                            return@Button
                        }
                        if (port == null || port !in 1..65535) {
                            err = "主端口必须在 1–65535 之间"
                            return@Button
                        }
                        if (type == SshHostType.VPS && !SshRoutePlanner.isValidHost(h)) {
                            err = "请填写有效的 VPS IP 或域名"
                            return@Button
                        }
                        if (type == SshHostType.ROUTER) {
                            if (h.isBlank() && wh.isBlank()) {
                                err = "请至少填写路由器局域网地址或 WAN 远程地址"
                                return@Button
                            }
                            if (h.isNotBlank() && !SshRoutePlanner.isValidHost(h)) {
                                err = "局域网地址格式无效"
                                return@Button
                            }
                            if (wh.isNotBlank() && (!SshRoutePlanner.isValidHost(wh) || wPort !in 1..65535)) {
                                err = "WAN 远程地址或端口无效"
                                return@Button
                            }
                        }
                        val hadSecret = initial?.hasSecret == true
                        if (secret.isBlank() && !hadSecret) {
                            err = if (authType == SshAuthType.PASSWORD) "请填写 SSH 登录密码" else "请粘贴 SSH 私钥内容"
                            return@Button
                        }
                        if (authType == SshAuthType.PRIVATE_KEY && secret.isNotBlank() && !secret.contains("PRIVATE KEY")) {
                            err = "私钥格式不完整（应包含 OpenSSH / PEM 私钥头部）"
                            return@Button
                        }
                        val hostChanged = initial != null && (
                            !initial.host.equals(h, ignoreCase = true) ||
                                initial.port != port ||
                                !initial.wanHost.equals(wh, ignoreCase = true) ||
                                initial.wanPort != wPort
                            )
                        val cfg = SshHostConfig(
                            id = initial?.id ?: UUID.randomUUID().toString(),
                            name = name.trim().ifBlank { if (type == SshHostType.ROUTER) "OpenWrt 路由器" else h },
                            type = type,
                            host = h,
                            port = port,
                            wanHost = if (type == SshHostType.ROUTER) wh else "",
                            wanPort = if (type == SshHostType.ROUTER) wPort else 22,
                            username = user,
                            authType = authType,
                            routePolicy = if (type == SshHostType.ROUTER) routePolicy else SshRoutePolicy.AUTO_LAN_FIRST,
                            hasSecret = hadSecret || secret.isNotBlank(),
                            hasPassphrase = (initial?.hasPassphrase == true && passphrase.isEmpty()) || passphrase.isNotBlank(),
                            trustedFingerprint = if (hostChanged) "" else initial?.trustedFingerprint.orEmpty(),
                            lastConnected = initial?.lastConnected ?: 0L,
                            lastRoute = initial?.lastRoute.orEmpty()
                        )
                        onSave(
                            cfg,
                            secret.takeIf { it.isNotBlank() },
                            if (authType == SshAuthType.PRIVATE_KEY && passphrase.isNotBlank()) passphrase else null
                        )
                    }
                ) { SingleLineLabel("加密保存") }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = 430.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Host Type selector
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                SshHostType.entries.forEach { t ->
                    FilterChip(
                        selected = type == t,
                        onClick = { type = t },
                        label = { SingleLineLabel(t.shortLabel) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (type == SshHostType.ROUTER && canImportRouter && !isEdit) {
                OutlinedButton(
                    onClick = {
                        val draft = onImportRouter()
                        if (name.isBlank()) name = draft.name
                        if (draft.host.isNotBlank()) host = draft.host
                        if (draft.wanHost.isNotBlank()) wanHost = draft.wanHost
                    },
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = CompactButtonPadding
                ) { SingleLineLabel("填入当前路由器 IP") }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("主机名称") },
                placeholder = { Text(if (type == SshHostType.ROUTER) "例如：家庭主路由" else "例如：东京 VPS") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text(if (type == SshHostType.ROUTER) "局域网地址 (LAN)" else "VPS IP / 域名") },
                    placeholder = { Text(if (type == SshHostType.ROUTER) "192.168.1.1" else "203.0.113.10") },
                    singleLine = true,
                    modifier = Modifier.weight(2.1f)
                )
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                    label = { Text("端口") },
                    singleLine = true,
                    modifier = Modifier.weight(0.9f)
                )
            }

            if (type == SshHostType.ROUTER) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = wanHost,
                        onValueChange = { wanHost = it },
                        label = { Text("WAN 远程地址 (可选)") },
                        placeholder = { Text("公网/上级路由 IP 或 DDNS") },
                        singleLine = true,
                        modifier = Modifier.weight(2.1f)
                    )
                    OutlinedTextField(
                        value = wanPortText,
                        onValueChange = { wanPortText = it.filter(Char::isDigit).take(5) },
                        label = { Text("WAN 端口") },
                        singleLine = true,
                        modifier = Modifier.weight(0.9f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    SshRoutePolicy.entries.forEach { pol ->
                        FilterChip(
                            selected = routePolicy == pol,
                            onClick = { routePolicy = pol },
                            label = { SingleLineLabel(pol.shortLabel, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                if (wanHost.isNotBlank() && wanPortText.trim() == "22" && authType == SshAuthType.PASSWORD) {
                    Text(
                        "安全提示：若路由器已向 WAN 开放 22 端口，建议改用非默认端口或启用 SSH 私钥认证以减少公网爆破风险。",
                        style = MaterialTheme.typography.labelSmall,
                        color = p.warning
                    )
                }
            }

            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text("SSH 用户名") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                SshAuthType.entries.forEach { a ->
                    FilterChip(
                        selected = authType == a,
                        onClick = { authType = a },
                        label = { SingleLineLabel(a.label) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (authType == SshAuthType.PASSWORD) {
                OutlinedTextField(
                    value = secret,
                    onValueChange = { secret = it },
                    label = { Text("SSH 密码") },
                    placeholder = { Text(if (initial?.hasSecret == true) "已加密保存，留空保持不变" else "输入 SSH 登录密码") },
                    visualTransformation = if (showSecrets) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                OutlinedTextField(
                    value = secret,
                    onValueChange = { secret = it },
                    label = { Text("SSH 私钥 (OpenSSH / PEM)") },
                    placeholder = { Text(if (initial?.hasSecret == true) "已加密保存私钥，留空保持不变" else "粘贴 OpenSSH / PEM 私钥全文") },
                    textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text("私钥口令 Passphrase (无则留空)") },
                    visualTransformation = if (showSecrets) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { showSecrets = !showSecrets }) {
                Checkbox(checked = showSecrets, onCheckedChange = { showSecrets = it })
                Text("显示密码明文", style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
            }
            Text(
                "所有密码与私钥均使用 Android Keystore AES-256-GCM 硬件密钥库加密，仅在通过指纹/锁屏认证后才解密用于一键登录。",
                style = MaterialTheme.typography.labelSmall,
                color = p.inkFaint
            )
            if (err.isNotBlank()) {
                Text(err, style = MaterialTheme.typography.bodySmall, color = p.danger)
            }
        }
    }
}

private tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}
