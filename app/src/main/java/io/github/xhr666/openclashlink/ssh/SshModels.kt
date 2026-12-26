package io.github.xhr666.openclashlink.ssh

import androidx.compose.runtime.Immutable
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

enum class SshHostType(val wire: String, val label: String, val shortLabel: String) {
    ROUTER("router", "路由器 (OpenWrt)", "路由器"),
    VPS("vps", "VPS 服务器", "VPS");

    companion object {
        fun fromWire(v: String?): SshHostType =
            entries.firstOrNull { it.wire.equals(v?.trim(), ignoreCase = true) } ?: ROUTER
    }
}

enum class SshAuthType(val wire: String, val label: String, val shortLabel: String) {
    PASSWORD("password", "密码登录", "密码"),
    PRIVATE_KEY("private_key", "SSH 私钥", "私钥");

    companion object {
        fun fromWire(v: String?): SshAuthType =
            entries.firstOrNull { it.wire.equals(v?.trim(), ignoreCase = true) } ?: PASSWORD
    }
}

enum class SshRoutePolicy(val wire: String, val label: String, val shortLabel: String) {
    AUTO_LAN_FIRST("auto", "自动：先 LAN 后 WAN", "自动"),
    LAN_ONLY("lan_only", "仅局域网 (主地址)", "仅 LAN"),
    WAN_ONLY("wan_only", "仅远程 WAN 地址", "仅 WAN");

    companion object {
        fun fromWire(v: String?): SshRoutePolicy =
            entries.firstOrNull { it.wire.equals(v?.trim(), ignoreCase = true) } ?: AUTO_LAN_FIRST
    }
}

/**
 * Persisted non-secret SSH host metadata. Passwords & private keys are NEVER stored here;
 * they live strictly inside Android Keystore AES-256-GCM encrypted SshVault.
 */
@Immutable
data class SshHostConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val type: SshHostType = SshHostType.ROUTER,
    val host: String = "",
    val port: Int = 22,
    val wanHost: String = "",
    val wanPort: Int = 22,
    val username: String = "root",
    val authType: SshAuthType = SshAuthType.PASSWORD,
    val routePolicy: SshRoutePolicy = SshRoutePolicy.AUTO_LAN_FIRST,
    val hasSecret: Boolean = false,
    val hasPassphrase: Boolean = false,
    val trustedFingerprint: String = "",
    val lastConnected: Long = 0L,
    val lastRoute: String = ""
) {
    val primaryDisplay: String
        get() = "${username.ifBlank { "root" }}@${host.ifBlank { "—" }}:$port"

    val wanDisplay: String
        get() = if (wanHost.isNotBlank()) "${username.ifBlank { "root" }}@$wanHost:$wanPort" else ""
}

data class SshEndpointCandidate(
    val host: String,
    val port: Int,
    val routeLabel: String, // "LAN" | "WAN" | "VPS"
    val connectTimeoutMs: Int
)

/**
 * Pure JVM planner resolving ordered SSH target endpoints for Router (LAN/WAN failover) and VPS.
 */
object SshRoutePlanner {
    fun resolveCandidates(cfg: SshHostConfig, overridePolicy: SshRoutePolicy? = null): List<SshEndpointCandidate> {
        val primaryHost = cfg.host.trim()
        val primaryPort = cfg.port.coerceIn(1, 65535)
        val wanHost = cfg.wanHost.trim()
        val wanPort = cfg.wanPort.coerceIn(1, 65535)

        if (cfg.type == SshHostType.VPS) {
            if (primaryHost.isBlank()) throw IllegalArgumentException("VPS 地址不能为空")
            return listOf(SshEndpointCandidate(primaryHost, primaryPort, "VPS", 8_000))
        }

        val policy = overridePolicy ?: cfg.routePolicy
        return when (policy) {
            SshRoutePolicy.LAN_ONLY -> {
                if (primaryHost.isBlank()) throw IllegalArgumentException("路由器局域网地址不能为空")
                listOf(SshEndpointCandidate(primaryHost, primaryPort, "LAN", 4_500))
            }
            SshRoutePolicy.WAN_ONLY -> {
                if (wanHost.isBlank()) throw IllegalArgumentException("尚未配置路由器 WAN 远程地址")
                listOf(SshEndpointCandidate(wanHost, wanPort, "WAN", 8_000))
            }
            SshRoutePolicy.AUTO_LAN_FIRST -> {
                val out = mutableListOf<SshEndpointCandidate>()
                if (primaryHost.isNotBlank()) {
                    // Fast LAN probe (3.5s) when WAN fallback exists so 5G/outside failover feels instant
                    val lanTimeout = if (wanHost.isNotBlank()) 3_500 else 6_000
                    out.add(SshEndpointCandidate(primaryHost, primaryPort, "LAN", lanTimeout))
                }
                if (wanHost.isNotBlank() && !(wanHost.equals(primaryHost, ignoreCase = true) && wanPort == primaryPort)) {
                    out.add(SshEndpointCandidate(wanHost, wanPort, "WAN", 8_000))
                }
                if (out.isEmpty()) throw IllegalArgumentException("请至少填写路由器局域网地址或 WAN 远程地址")
                out
            }
        }
    }

    fun isValidHost(raw: String): Boolean {
        val s = raw.trim()
        if (s.isEmpty() || s.length > 253) return false
        if (s.any { it.isWhitespace() || it == '/' || it == '@' || it == '\\' }) return false
        return true
    }
}

enum class HostKeyVerdict {
    TRUSTED_MATCH,
    FIRST_TIME_TRUST_NEEDED,
    MISMATCH_DANGER
}

object SshHostKeyVerifier {
    fun sha256Fingerprint(rawKeyBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(rawKeyBytes)
        val b64 = Base64.getEncoder().encodeToString(digest).trimEnd('=')
        return "SHA256:$b64"
    }

    fun verify(trustedFingerprint: String?, presentedFingerprint: String): HostKeyVerdict {
        val trusted = trustedFingerprint?.trim().orEmpty()
        val presented = presentedFingerprint.trim()
        if (presented.isEmpty()) return HostKeyVerdict.MISMATCH_DANGER
        if (trusted.isEmpty()) return HostKeyVerdict.FIRST_TIME_TRUST_NEEDED
        return if (trusted.equals(presented, ignoreCase = false)) {
            HostKeyVerdict.TRUSTED_MATCH
        } else {
            HostKeyVerdict.MISMATCH_DANGER
        }
    }
}

@Immutable
data class CommandRiskAssessment(
    val valid: Boolean,
    val normalizedCommand: String,
    val highRisk: Boolean,
    val riskReason: String = "",
    val error: String = ""
)

object SshCommandGuard {
    private val HIGH_RISK_RULES = listOf(
        Regex("""\brm\s+[^\n]*-[a-zA-Z]*r[a-zA-Z]*f|\brm\s+[^\n]*-[a-zA-Z]*f[a-zA-Z]*r|\brm\s+-rf\b""") to "包含递归强制删除 (rm -rf)",
        Regex("""\b(reboot|poweroff|halt|shutdown|firstboot|sysupgrade)\b""") to "将重启、关机或重置设备系统",
        Regex("""\b(mkfs|fdisk|parted)\b|\bdd\s+if=""") to "包含底层磁盘/分区写入操作",
        Regex("""\b(nft\s+flush|iptables\s+-F|ip6tables\s+-F)\b""") to "将清空防火墙规则，可能导致断网或失联",
        Regex("""\buci\s+delete\s+(network|firewall|dropbear)""") to "将删除核心网络/防火墙/SSH 配置",
        Regex("""/etc/init\.d/(network|dropbear|firewall)\s+stop\b""") to "将停止网络、防火墙或 SSH 服务，可能导致失联"
    )

    fun assess(rawCommand: String): CommandRiskAssessment {
        val cmd = rawCommand.trim()
        if (cmd.isEmpty()) {
            return CommandRiskAssessment(valid = false, normalizedCommand = "", highRisk = false, error = "请输入要执行的 SSH 命令")
        }
        if (cmd.length > 8192) {
            return CommandRiskAssessment(valid = false, normalizedCommand = "", highRisk = false, error = "单次命令长度超过 8192 字符上限")
        }
        for ((pat, reason) in HIGH_RISK_RULES) {
            if (pat.containsMatchIn(cmd)) {
                return CommandRiskAssessment(valid = true, normalizedCommand = cmd, highRisk = true, riskReason = reason)
            }
        }
        return CommandRiskAssessment(valid = true, normalizedCommand = cmd, highRisk = false)
    }
}

enum class BiometricPurpose {
    SSH_ONE_TAP_LOGIN,
    SSH_EXECUTE_COMMAND
}

/**
 * Single-use proof token minted exclusively by Android BiometricPrompt success callback.
 * Enforces that neither 1-tap login nor command execution can bypass biometric verification.
 */
data class BiometricAuthProof(
    val nonce: String = UUID.randomUUID().toString(),
    val purpose: BiometricPurpose,
    val boundHostId: String,
    val boundCommand: String = "",
    val issuedAtMs: Long = System.currentTimeMillis()
)

@Immutable
data class PendingSshCommandConfirm(
    val hostId: String,
    val hostName: String,
    val endpointDisplay: String,
    val routeLabel: String,
    val command: String,
    val highRisk: Boolean,
    val riskReason: String
)

/**
 * Pure JVM enforcement gate verifying:
 * 1) Login requires a fresh, single-use BiometricAuthProof bound to SSH_ONE_TAP_LOGIN + hostId.
 * 2) Command execution requires:
 *    - active session matching hostId,
 *    - on-screen command preview explicitly confirmed for exact command,
 *    - fresh, single-use BiometricAuthProof bound to SSH_EXECUTE_COMMAND + hostId + exact command.
 */
class SshExecutionGate(
    private val proofTtlMs: Long = 30_000L,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val consumedNonces = mutableSetOf<String>()

    @Synchronized
    fun verifyLoginProof(hostId: String, proof: BiometricAuthProof?): Result<Unit> {
        if (proof == null) return Result.failure(SecurityException("一键登录必须先完成生物识别认证"))
        if (proof.purpose != BiometricPurpose.SSH_ONE_TAP_LOGIN) {
            return Result.failure(SecurityException("认证凭据用途不匹配（需要登录认证）"))
        }
        if (proof.boundHostId != hostId) {
            return Result.failure(SecurityException("认证凭据目标主机不匹配"))
        }
        val age = clockMs() - proof.issuedAtMs
        if (age < 0 || age > proofTtlMs) {
            return Result.failure(SecurityException("生物识别认证已过期，请重新验证"))
        }
        if (!consumedNonces.add(proof.nonce)) {
            return Result.failure(SecurityException("生物识别凭据已被使用，请重新验证"))
        }
        trimNonceCache()
        return Result.success(Unit)
    }

    @Synchronized
    fun verifyCommandProof(
        activeSessionHostId: String?,
        confirmedPreview: PendingSshCommandConfirm?,
        proof: BiometricAuthProof?
    ): Result<String> {
        if (activeSessionHostId.isNullOrBlank()) {
            return Result.failure(IllegalStateException("尚未建立 SSH 登录会话，请先一键登录"))
        }
        if (confirmedPreview == null) {
            return Result.failure(SecurityException("执行命令前必须先在屏幕上预览并确认命令"))
        }
        if (confirmedPreview.hostId != activeSessionHostId) {
            return Result.failure(SecurityException("待执行命令的目标主机与当前登录会话不一致"))
        }
        val assessment = SshCommandGuard.assess(confirmedPreview.command)
        if (!assessment.valid) {
            return Result.failure(IllegalArgumentException(assessment.error))
        }
        if (proof == null) {
            return Result.failure(SecurityException("执行命令前必须完成生物识别认证"))
        }
        if (proof.purpose != BiometricPurpose.SSH_EXECUTE_COMMAND) {
            return Result.failure(SecurityException("认证凭据用途不匹配（需要命令执行认证）"))
        }
        if (proof.boundHostId != activeSessionHostId) {
            return Result.failure(SecurityException("命令认证主机与当前会话不一致"))
        }
        if (proof.boundCommand != assessment.normalizedCommand) {
            return Result.failure(SecurityException("命令内容在认证后发生变更，已拒绝执行"))
        }
        val age = clockMs() - proof.issuedAtMs
        if (age < 0 || age > proofTtlMs) {
            return Result.failure(SecurityException("命令生物识别认证已过期，请重新验证"))
        }
        if (!consumedNonces.add(proof.nonce)) {
            return Result.failure(SecurityException("命令认证凭据不可重复使用，请重新验证"))
        }
        trimNonceCache()
        return Result.success(assessment.normalizedCommand)
    }

    private fun trimNonceCache() {
        if (consumedNonces.size > 128) {
            val iter = consumedNonces.iterator()
            repeat(64) { if (iter.hasNext()) { iter.next(); iter.remove() } }
        }
    }
}

@Immutable
data class SshCommandRecord(
    val id: String = UUID.randomUUID().toString(),
    val hostName: String,
    val routeLabel: String,
    val command: String,
    val output: String,
    val exitCode: Int?,
    val timestampMs: Long = System.currentTimeMillis(),
    val running: Boolean = false
)

@Immutable
data class SshHostKeyPrompt(
    val hostId: String,
    val hostName: String,
    val endpointDisplay: String,
    val routeLabel: String,
    val keyType: String,
    val presentedFingerprint: String,
    val previousFingerprint: String,
    val isMismatch: Boolean,
    val overridePolicy: SshRoutePolicy? = null
)

@Immutable
data class SshPresetCommand(
    val label: String,
    val command: String,
    val forType: SshHostType
)

object SshPresets {
    val defaults: List<SshPresetCommand> = listOf(
        // OpenWrt Router presets
        SshPresetCommand("AWG 状态", "awg show", SshHostType.ROUTER),
        SshPresetCommand("系统负载", "uptime && free -m", SshHostType.ROUTER),
        SshPresetCommand("重启 AWG", "/etc/init.d/awg-router restart", SshHostType.ROUTER),
        SshPresetCommand("查日志", "logread -l 40", SshHostType.ROUTER),
        SshPresetCommand("查路由表", "ip rule && ip route show table 200", SshHostType.ROUTER),
        SshPresetCommand("防火墙表", "nft list tables", SshHostType.ROUTER),
        // VPS presets
        SshPresetCommand("AWG 状态", "awg show", SshHostType.VPS),
        SshPresetCommand("系统负载", "uptime && free -h", SshHostType.VPS),
        SshPresetCommand("监听端口", "ss -lunpt", SshHostType.VPS),
        SshPresetCommand("FEC 状态", "systemctl status udpspeeder* udp2raw* --no-pager 2>/dev/null || ps -ef | grep -E 'speeder|udp2raw|awg'", SshHostType.VPS),
        SshPresetCommand("系统日志", "journalctl -n 40 --no-pager", SshHostType.VPS),
        SshPresetCommand("磁盘空间", "df -h", SshHostType.VPS)
    )
}
