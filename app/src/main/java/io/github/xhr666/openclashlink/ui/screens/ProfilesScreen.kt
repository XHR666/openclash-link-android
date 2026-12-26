package io.github.xhr666.openclashlink.ui.screens

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.xhr666.openclashlink.ControlClient
import io.github.xhr666.openclashlink.Profile
import io.github.xhr666.openclashlink.data.AppUpdater
import io.github.xhr666.openclashlink.data.RouterApiParsers
import io.github.xhr666.openclashlink.state.AppStateHolder
import io.github.xhr666.openclashlink.ui.components.CompactButtonPadding
import io.github.xhr666.openclashlink.ui.components.FeedbackBanner
import io.github.xhr666.openclashlink.ui.components.SignalBottomSheet
import io.github.xhr666.openclashlink.ui.components.SignalCard
import io.github.xhr666.openclashlink.ui.components.SingleLineLabel
import io.github.xhr666.openclashlink.ui.components.StatusPill
import io.github.xhr666.openclashlink.ui.icons.AppIcons
import io.github.xhr666.openclashlink.ui.theme.LocalSignalPalette
import java.net.Inet4Address
import java.net.Inet6Address
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun ProfilesScreen(state: AppStateHolder, onBack: (() -> Unit)? = null) {
    val p = LocalSignalPalette.current
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var editingProfile by remember { mutableStateOf<Profile?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<Profile?>(null) }
    var showExportSheet by remember { mutableStateOf(false) }
    var exportIncludeSecrets by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val incSecrets = exportIncludeSecrets
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val json = state.exportProfilesToJson(incSecrets)
                    ctx.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                }
            }
            res.onSuccess {
                Toast.makeText(
                    ctx,
                    if (incSecrets) "已导出完整备份（含敏感密钥，请妥善保管）" else "已导出脱敏备份（不含 Token 与密钥）",
                    Toast.LENGTH_LONG
                ).show()
            }.onFailure {
                Toast.makeText(ctx, "导出失败：${it.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = ctx.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    state.importProfilesFromJson(raw)
                }
            }
            res.onSuccess { msg -> Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show() }
                .onFailure { Toast.makeText(ctx, "导入失败：${it.message}", Toast.LENGTH_LONG).show() }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                if (onBack != null && state.activeProfile != null) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = p.ink)
                    }
                }
                Column {
                    Text("OpenClash Link", style = MaterialTheme.typography.headlineSmall, color = p.ink)
                    Text("已配对的 OpenWrt / 代理路由器", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { state.openSshScreen() }) {
                    Icon(
                        AppIcons.Terminal,
                        contentDescription = "SSH 终端",
                        tint = if (state.sshConnectedHostId != null) p.healthy else p.ink
                    )
                }
                IconButton(onClick = { state.showSettingsScreen = true }) {
                    Icon(Icons.Default.Settings, contentDescription = "设置", tint = p.ink)
                }
                FilledTonalButton(
                    onClick = {
                        editingProfile = null
                        showEditor = true
                    },
                    contentPadding = CompactButtonPadding
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    SingleLineLabel("添加")
                }
            }
        }

        FeedbackBanner(snapshot = state.feedbackSnapshot, onDismiss = { state.dismissFeedback() })

        if (state.profiles.isEmpty()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp)
            ) {
                item {
                    SignalCard(highlightBorder = p.accent.copy(alpha = 0.45f)) {
                        Icon(AppIcons.Router, contentDescription = null, tint = p.accent, modifier = Modifier.size(34.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("欢迎使用 OpenClash Link", style = MaterialTheme.typography.titleLarge, color = p.ink)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "本软件为 OpenWrt 局域网控制器（非手机 VPN），支持纯内核 AWG（含 FEC / FakeTCP）、纯 Hy2、机场订阅与 OpenWrt 移动管理。请按以下 3 步完成首次启用：",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkMuted
                        )
                        Spacer(Modifier.height(12.dp))
                        GuideCmdItem(
                            title = "第 1 步 · 在 OpenWrt SSH 中部署控制端脚本（点击复制）",
                            cmd = AppUpdater.ROUTER_INSTALL_CMD,
                            onCopy = {
                                clipboard.setText(AnnotatedString(it))
                                Toast.makeText(ctx, "已复制安装命令", Toast.LENGTH_SHORT).show()
                            }
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "若路由器暂不能直连 GitHub，可在电脑下载源码后离线推送：tar czf - router | ssh root@路由器IP 'mkdir -p /tmp/oclink && tar xzf - -C /tmp/oclink && sh /tmp/oclink/router/install.sh'",
                            style = MaterialTheme.typography.labelSmall,
                            color = p.inkFaint
                        )
                        Spacer(Modifier.height(8.dp))
                        GuideCmdItem(
                            title = "第 2 步 · 读取控制端 Bearer Token（点击复制）",
                            cmd = "cat /etc/leakguard.token",
                            onCopy = {
                                clipboard.setText(AnnotatedString(it))
                                Toast.makeText(ctx, "已复制查看命令", Toast.LENGTH_SHORT).show()
                            }
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "第 3 步 · 手机连接路由器局域网 Wi-Fi，点击下方按钮并填入 Token。若需配合 OpenClash 使用，请确保配置中 external-controller 监听 0.0.0.0:9090 并点击「部署文档」核对策略组名称。",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkMuted
                        )
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = { editingProfile = null; showEditor = true },
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = CompactButtonPadding
                        ) { SingleLineLabel("添加路由器设备") }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                                modifier = Modifier.weight(1f),
                                contentPadding = CompactButtonPadding
                            ) { SingleLineLabel("导入备份") }
                            OutlinedButton(
                                onClick = { state.openSshScreen() },
                                modifier = Modifier.weight(1f),
                                contentPadding = CompactButtonPadding
                            ) { SingleLineLabel("SSH 终端") }
                            OutlinedButton(
                                onClick = {
                                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AppUpdater.DEPLOY_DOC_URL))) }
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = CompactButtonPadding
                            ) { SingleLineLabel("部署文档") }
                        }
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                    modifier = Modifier.weight(1f),
                    contentPadding = CompactButtonPadding
                ) { SingleLineLabel("导入备份") }
                OutlinedButton(
                    onClick = { showExportSheet = true },
                    modifier = Modifier.weight(1f),
                    contentPadding = CompactButtonPadding
                ) { SingleLineLabel("导出备份") }
                FilledTonalButton(
                    onClick = { state.openSshScreen() },
                    modifier = Modifier.weight(1f),
                    contentPadding = CompactButtonPadding
                ) { SingleLineLabel("SSH 终端") }
            }
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(state.profiles, key = { it.id }) { prof ->
                    val isActive = state.activeProfile?.id == prof.id
                    SignalCard(
                        highlightBorder = if (isActive) p.accent else null,
                        onClick = { state.selectProfile(prof) }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(AppIcons.Router, contentDescription = null, tint = p.accent, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(prof.name.ifBlank { "未命名路由器" }, style = MaterialTheme.typography.titleMedium, color = p.ink)
                                    Text(prof.controlUrl.ifBlank { prof.controllerUrl }, style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
                                }
                            }
                            if (isActive) {
                                StatusPill("当前", p.accent)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val timeStr = if (prof.lastConnected > 0) {
                                SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(prof.lastConnected))
                            } else "未连接"
                            Text("上次连接：$timeStr", style = MaterialTheme.typography.bodySmall, color = p.inkFaint)
                            Row {
                                IconButton(onClick = { editingProfile = prof; showEditor = true }) {
                                    Icon(Icons.Default.Edit, contentDescription = "编辑", tint = p.inkMuted, modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { deleteTarget = prof }) {
                                    Icon(Icons.Default.Delete, contentDescription = "删除", tint = p.danger, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditor) {
        ProfileEditorDialog(
            initial = editingProfile,
            onDismiss = { showEditor = false },
            onValidateSave = { draft, onErr ->
                state.validateAndSaveProfile(draft, onSuccess = { showEditor = false }, onError = onErr)
            }
        )
    }

    if (showExportSheet) {
        SignalBottomSheet(
            title = "导出路由器配置备份",
            onDismiss = { showExportSheet = false },
            footer = {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { showExportSheet = false }, modifier = Modifier.weight(1f), contentPadding = CompactButtonPadding) {
                        SingleLineLabel("取消")
                    }
                    Button(
                        onClick = {
                            showExportSheet = false
                            exportLauncher.launch("openclash-link-profiles.json")
                        },
                        modifier = Modifier.weight(1.3f),
                        contentPadding = CompactButtonPadding
                    ) { SingleLineLabel("选择保存位置") }
                }
            }
        ) {
            Text("将已保存的路由器地址与名称导出为 JSON 文件，方便换机或重装后导入。", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.cardElevated)
                    .clickable { exportIncludeSecrets = !exportIncludeSecrets }
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Checkbox(checked = exportIncludeSecrets, onCheckedChange = { exportIncludeSecrets = it })
                Text("包含明文 Bearer Token 与控制密钥（默认关闭，勾选后请仅本地私密保管）", style = MaterialTheme.typography.bodySmall, color = p.ink)
            }
        }
    }

    deleteTarget?.let { target ->
        SignalBottomSheet(
            title = "删除设备「${target.name}」？",
            titleColor = p.danger,
            onDismiss = { deleteTarget = null },
            footer = {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { deleteTarget = null }, modifier = Modifier.weight(1f), contentPadding = CompactButtonPadding) {
                        SingleLineLabel("取消")
                    }
                    Button(
                        onClick = { state.deleteProfile(target.id); deleteTarget = null },
                        modifier = Modifier.weight(1.2f),
                        contentPadding = CompactButtonPadding,
                        colors = ButtonDefaults.buttonColors(containerColor = p.danger)
                    ) { SingleLineLabel("确认删除") }
                }
            }
        ) {
            Text("仅从本机移除配对配置，不会修改路由器本身。", style = MaterialTheme.typography.bodyMedium, color = p.inkMuted)
        }
    }
}

@Composable
private fun ProfileEditorDialog(
    initial: Profile?,
    onDismiss: () -> Unit,
    onValidateSave: (Profile, (String) -> Unit) -> Unit
) {
    val p = LocalSignalPalette.current
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var name by remember(initial?.id) { mutableStateOf(initial?.name ?: "") }
    var controlUrl by remember(initial?.id) { mutableStateOf(initial?.controlUrl ?: "") }
    var controlToken by remember(initial?.id) { mutableStateOf(initial?.controlToken ?: "") }
    var controllerUrl by remember(initial?.id) { mutableStateOf(initial?.controllerUrl ?: "") }
    var controllerSecret by remember(initial?.id) { mutableStateOf(initial?.controllerSecret ?: "") }
    var showSecrets by remember { mutableStateOf(false) }
    var showGuide by remember(initial?.id) { mutableStateOf(initial == null) }
    var errorMsg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    SignalBottomSheet(
        title = if (initial == null) "添加路由器" else "编辑路由器",
        dismissible = !busy,
        onDismiss = { if (!busy) onDismiss() },
        footer = {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onDismiss,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    contentPadding = CompactButtonPadding
                ) { SingleLineLabel("取消") }
                Button(
                    enabled = !busy,
                    modifier = Modifier.weight(1.3f),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = CompactButtonPadding,
                    onClick = {
                        val n = name.trim()
                        val cUrl = normalizeUrl(controllerUrl)
                        var lUrl = normalizeUrl(controlUrl)
                        if (lUrl.isBlank() && cUrl.isNotBlank()) lUrl = ControlClient.deriveFromController(cUrl)
                        val tok = controlToken.trim()
                        if (n.isBlank() || lUrl.isBlank() || tok.isBlank()) {
                            errorMsg = "设备名称、控制端地址与 Bearer Token 必须填写。"
                            return@Button
                        }
                        errorMsg = ""
                        busy = true
                        val draft = initial?.let { old ->
                            Profile().apply {
                                id = old.id
                                this.name = n
                                this.controllerUrl = cUrl
                                this.controllerSecret = controllerSecret.trim()
                                this.controlUrl = lUrl
                                this.controlToken = tok
                                this.lastConnected = old.lastConnected
                                this.subscriptionUrl = old.subscriptionUrl
                                this.subscriptionName = old.subscriptionName
                                this.subscriptionUserinfo = old.subscriptionUserinfo
                                this.subscriptionWebsite = old.subscriptionWebsite
                                this.subscriptionUpdated = old.subscriptionUpdated
                            }
                        } ?: Profile().apply {
                            this.name = n
                            this.controllerUrl = cUrl
                            this.controllerSecret = controllerSecret.trim()
                            this.controlUrl = lUrl
                            this.controlToken = tok
                        }
                        onValidateSave(draft) { err ->
                            busy = false
                            errorMsg = err
                        }
                    }
                ) { SingleLineLabel(if (busy) "验证中…" else "测试并保存") }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = 440.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
                // One-tap LAN Gateway auto-detection (works on any OpenWrt router!)
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = CompactButtonPadding,
                    onClick = {
                        val gw = detectLanGatewayIp(ctx)
                        if (gw != null) {
                            controlUrl = "http://$gw:8081/cgi-bin/oc"
                            controllerUrl = "http://$gw:9090"
                            if (name.isBlank()) name = "OpenWrt ($gw)"
                            Toast.makeText(ctx, "已自动识别当前网关：$gw", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(ctx, "未检测到局域网 WiFi 网关，请手动输入路由器内网 IP", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    SingleLineLabel("自动识别网关 IP")
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("设备名称（自定义）") },
                    placeholder = { Text("例如：家庭主路由") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = controlUrl,
                    onValueChange = { controlUrl = it },
                    label = { Text("控制端地址（必填）") },
                    placeholder = { Text("http://192.168.1.1:8081/cgi-bin/oc") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = controlToken,
                    onValueChange = { controlToken = it },
                    label = { Text("控制端 Bearer Token（必填）") },
                    placeholder = { Text("路由器 /etc/leakguard.token 内容") },
                    singleLine = true,
                    visualTransformation = if (showSecrets) VisualTransformation.None else PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = controllerUrl,
                    onValueChange = { controllerUrl = it },
                    label = { Text("OpenClash 外部控制地址（可选）") },
                    placeholder = { Text("http://192.168.1.1:9090") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = controllerSecret,
                    onValueChange = { controllerSecret = it },
                    label = { Text("OpenClash 控制密钥（Hy2/机场模式需要）") },
                    placeholder = { Text("LuCI OpenClash 外部控制密码") },
                    singleLine = true,
                    visualTransformation = if (showSecrets) VisualTransformation.None else PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = showSecrets, onCheckedChange = { showSecrets = it })
                        Text("显示密钥明文", style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                    }
                    TextButton(onClick = { showGuide = !showGuide }) {
                        Text(if (showGuide) "收起指引" else "参数在哪找？")
                    }
                }

                if (showGuide) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(p.cardElevated)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("OpenWrt 参数获取指引（点击命令可复制）", style = MaterialTheme.typography.labelMedium, color = p.accent, fontWeight = FontWeight.Bold)
                        GuideCmdItem(
                            title = "1. 查看路由器内网 IP（替换 192.168.1.1）",
                            cmd = "uci get network.lan.ipaddr",
                            onCopy = {
                                clipboard.setText(AnnotatedString(it))
                                Toast.makeText(ctx, "已复制命令", Toast.LENGTH_SHORT).show()
                            }
                        )
                        GuideCmdItem(
                            title = "2. 查看控制端 Bearer Token（需先运行 router/install.sh）",
                            cmd = "cat /etc/leakguard.token",
                            onCopy = {
                                clipboard.setText(AnnotatedString(it))
                                Toast.makeText(ctx, "已复制命令", Toast.LENGTH_SHORT).show()
                            }
                        )
                        GuideCmdItem(
                            title = "3. 查看 OpenClash 外部控制端口与密钥（纯 AWG 模式可留空）",
                            cmd = "uci get openclash.config.cn_port; uci get openclash.config.dashboard_password",
                            onCopy = {
                                clipboard.setText(AnnotatedString(it))
                                Toast.makeText(ctx, "已复制命令", Toast.LENGTH_SHORT).show()
                            }
                        )
                        Text(
                            "也可在浏览器登录 OpenWrt LuCI → 服务 → OpenClash → 全局设置 → 外部控制 中查看端口与管理密钥（需允许局域网访问 0.0.0.0:9090，且首次使用 VPS 节点池前请运行 /usr/sbin/vps-provider-init）。",
                            style = MaterialTheme.typography.labelSmall,
                            color = p.inkFaint
                        )
                    }
                }

                if (errorMsg.isNotBlank()) {
                    Text(errorMsg, style = MaterialTheme.typography.bodySmall, color = p.danger)
                }
        }
    }
}

@Composable
private fun GuideCmdItem(title: String, cmd: String, onCopy: (String) -> Unit) {
    val p = LocalSignalPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(p.card)
            .clickable { onCopy(cmd) }
            .padding(8.dp)
    ) {
        Text(title, style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
        Spacer(Modifier.height(2.dp))
        Text(cmd, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = p.ink)
    }
}

private fun detectLanGatewayIp(context: Context): String? {
    return try {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        val net = cm.activeNetwork ?: return null
        val lp = cm.getLinkProperties(net) ?: return null
        val v4 = lp.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway
            ?: lp.routes.firstOrNull { it.gateway is Inet4Address }?.gateway
        if (v4?.hostAddress != null && v4.hostAddress != "0.0.0.0") {
            return v4.hostAddress
        }
        val v6 = lp.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet6Address }?.gateway
        if (v6 != null && !v6.isLinkLocalAddress && !v6.isAnyLocalAddress) {
            val addr6 = v6.hostAddress?.substringBefore('%')
            if (!addr6.isNullOrBlank()) return "[$addr6]"
        }
        null
    } catch (_: Exception) {
        null
    }
}

private fun normalizeUrl(raw: String): String = RouterApiParsers.normalizeRouterUrl(raw)
