package io.github.xhr666.openclashlink.ssh

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.UserInfo
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Direct TCP SSH session manager powered by modern mwiede/jsch (Ed25519, RSA-SHA2, ECDSA).
 * - Connects directly from Android (works on Router LAN Wi-Fi, WAN SSH over 4G/5G, or VPS public IP).
 * - Supports automatic LAN -> WAN failover via SshRoutePlanner.
 * - Strict TOFU host-key SHA-256 verification (never silently ignores MITM key changes).
 * - Streams stdout/stderr with bounded memory cap and immediate cancellation support.
 */
class SshClientManager {

    sealed class ConnectOutcome {
        data class Connected(
            val hostId: String,
            val endpointDisplay: String,
            val routeLabel: String,
            val fingerprint: String,
            val fallbackNotice: String = ""
        ) : ConnectOutcome()

        data class HostKeyPromptRequired(
            val prompt: SshHostKeyPrompt
        ) : ConnectOutcome()

        data class Failed(val message: String) : ConnectOutcome()
    }

    data class ExecResult(
        val output: String,
        val exitCode: Int?,
        val cancelled: Boolean = false
    )

    @Volatile
    private var activeSession: Session? = null
    @Volatile
    private var activeHostId: String? = null
    @Volatile
    private var activeEndpoint: String = ""
    @Volatile
    private var activeRoute: String = ""
    @Volatile
    private var activeChannel: ChannelExec? = null
    private val cancelRequested = AtomicBoolean(false)

    val isConnected: Boolean
        get() = activeSession?.isConnected == true

    val connectedHostId: String?
        get() = if (isConnected) activeHostId else null

    val connectedEndpoint: String
        get() = if (isConnected) activeEndpoint else ""

    val connectedRoute: String
        get() = if (isConnected) activeRoute else ""

    @Synchronized
    fun disconnect() {
        cancelRequested.set(true)
        runCatching { activeChannel?.disconnect() }
        activeChannel = null
        runCatching { activeSession?.disconnect() }
        activeSession = null
        activeHostId = null
        activeEndpoint = ""
        activeRoute = ""
    }

    fun cancelRunningCommand() {
        cancelRequested.set(true)
        runCatching { activeChannel?.disconnect() }
    }

    /**
     * Connects to [config] using decrypted [secret] (password or PEM private key) and optional [passphrase].
     * If [acceptFingerprint] matches the server's presented SHA-256 fingerprint, TOFU check succeeds and pins it.
     */
    fun connect(
        config: SshHostConfig,
        secret: String,
        passphrase: String?,
        overridePolicy: SshRoutePolicy? = null,
        acceptFingerprint: String? = null
    ): ConnectOutcome {
        disconnect()
        if (secret.isBlank()) {
            return ConnectOutcome.Failed("未保存登录凭据（密码或私钥），请先编辑主机补充")
        }

        val candidates = try {
            SshRoutePlanner.resolveCandidates(config, overridePolicy)
        } catch (e: Exception) {
            return ConnectOutcome.Failed(e.message ?: "主机地址无效")
        }

        val errors = mutableListOf<String>()
        for ((idx, cand) in candidates.withIndex()) {
            val endpointDisplay = "${config.username}@${cand.host}:${cand.port}"
            var promptNeeded: SshHostKeyPrompt? = null
            var verifiedFp = ""

            try {
                val jsch = JSch()
                if (config.authType == SshAuthType.PRIVATE_KEY) {
                    val keyBytes = secret.toByteArray(Charsets.UTF_8)
                    val passBytes = passphrase?.takeIf { it.isNotEmpty() }?.toByteArray(Charsets.UTF_8)
                    jsch.addIdentity("key-${config.id}", keyBytes, null, passBytes)
                }

                val expectedTrusted = acceptFingerprint?.takeIf { it.isNotBlank() } ?: config.trustedFingerprint
                jsch.hostKeyRepository = object : HostKeyRepository {
                    override fun check(host: String, key: ByteArray): Int {
                        val fp = SshHostKeyVerifier.sha256Fingerprint(key)
                        verifiedFp = fp
                        val verdict = SshHostKeyVerifier.verify(expectedTrusted, fp)
                        return when (verdict) {
                            HostKeyVerdict.TRUSTED_MATCH -> HostKeyRepository.OK
                            HostKeyVerdict.FIRST_TIME_TRUST_NEEDED -> {
                                promptNeeded = SshHostKeyPrompt(
                                    hostId = config.id,
                                    hostName = config.name.ifBlank { cand.host },
                                    endpointDisplay = endpointDisplay,
                                    routeLabel = cand.routeLabel,
                                    keyType = runCatching { HostKey(host, key).type }.getOrDefault("SSH"),
                                    presentedFingerprint = fp,
                                    previousFingerprint = "",
                                    isMismatch = false,
                                    overridePolicy = overridePolicy
                                )
                                HostKeyRepository.NOT_INCLUDED
                            }
                            HostKeyVerdict.MISMATCH_DANGER -> {
                                promptNeeded = SshHostKeyPrompt(
                                    hostId = config.id,
                                    hostName = config.name.ifBlank { cand.host },
                                    endpointDisplay = endpointDisplay,
                                    routeLabel = cand.routeLabel,
                                    keyType = runCatching { HostKey(host, key).type }.getOrDefault("SSH"),
                                    presentedFingerprint = fp,
                                    previousFingerprint = expectedTrusted,
                                    isMismatch = true,
                                    overridePolicy = overridePolicy
                                )
                                HostKeyRepository.CHANGED
                            }
                        }
                    }

                    override fun add(hostkey: HostKey?, ui: UserInfo?) {}
                    override fun remove(host: String?, type: String?) {}
                    override fun remove(host: String?, type: String?, key: ByteArray?) {}
                    override fun getKnownHostsRepositoryID(): String = "openclash-link-tofu"
                    override fun getHostKey(): Array<HostKey> = emptyArray()
                    override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
                }

                val session = jsch.getSession(config.username.ifBlank { "root" }, cand.host, cand.port)
                if (config.authType == SshAuthType.PASSWORD) {
                    session.setPassword(secret)
                    session.setConfig("PreferredAuthentications", "password,keyboard-interactive")
                } else {
                    session.setConfig("PreferredAuthentications", "publickey")
                }
                session.setConfig("StrictHostKeyChecking", "yes")
                session.setConfig("MaxAuthTries", "2")
                session.serverAliveInterval = 15_000
                session.serverAliveCountMax = 3
                session.timeout = 12_000

                session.connect(cand.connectTimeoutMs)

                activeSession = session
                activeHostId = config.id
                activeEndpoint = endpointDisplay
                activeRoute = cand.routeLabel
                val fallbackNotice = if (idx > 0) "局域网地址不可达，已自动通过 ${cand.routeLabel} 连接" else ""
                return ConnectOutcome.Connected(
                    hostId = config.id,
                    endpointDisplay = endpointDisplay,
                    routeLabel = cand.routeLabel,
                    fingerprint = verifiedFp.ifBlank { expectedTrusted },
                    fallbackNotice = fallbackNotice
                )
            } catch (e: Exception) {
                promptNeeded?.let { return ConnectOutcome.HostKeyPromptRequired(it) }
                val raw = e.message?.trim().orEmpty()
                val friendly = when {
                    raw.contains("Auth fail", ignoreCase = true) || raw.contains("Auth cancel", ignoreCase = true) ->
                        "${cand.routeLabel} 认证失败（用户名、密码或私钥错误）"
                    raw.contains("timeout", ignoreCase = true) || raw.contains("timed out", ignoreCase = true) ->
                        "${cand.routeLabel} (${cand.host}:${cand.port}) 连接超时"
                    raw.contains("ECONNREFUSED", ignoreCase = true) || raw.contains("Connection refused", ignoreCase = true) ->
                        "${cand.routeLabel} (${cand.host}:${cand.port}) 拒绝连接（请检查 SSH 端口/防火墙）"
                    raw.contains("EHOSTUNREACH", ignoreCase = true) || raw.contains("ENETUNREACH", ignoreCase = true) ->
                        "${cand.routeLabel} (${cand.host}:${cand.port}) 网络不可达"
                    else -> "${cand.routeLabel}: ${raw.ifBlank { e.javaClass.simpleName }}"
                }
                errors.add(friendly)
                // Do not fall back to WAN on authentication error — the LAN host IS reachable!
                if (raw.contains("Auth fail", ignoreCase = true) || raw.contains("Auth cancel", ignoreCase = true)) {
                    break
                }
            }
        }
        return ConnectOutcome.Failed(errors.joinToString("\n").ifBlank { "SSH 连接失败" })
    }

    /**
     * Executes [command] over the currently connected SSH session, streaming chunks to [onChunk].
     * Caller MUST have already passed [SshExecutionGate.verifyCommandProof] with a fresh BiometricAuthProof.
     */
    fun execute(
        command: String,
        timeoutMs: Long = 120_000L,
        maxOutputBytes: Int = 256 * 1024,
        onChunk: (String) -> Unit
    ): ExecResult {
        val session = activeSession
        if (session == null || !session.isConnected) {
            throw IllegalStateException("SSH 连接已断开，请重新一键登录")
        }
        cancelRequested.set(false)
        val channel = session.openChannel("exec") as ChannelExec
        activeChannel = channel
        val outBuf = ByteArrayOutputStream()
        var truncated = false
        try {
            channel.setCommand(command)
            channel.setInputStream(null)
            val stdout: InputStream = channel.inputStream
            val stderr: InputStream = channel.errStream
            channel.connect(10_000)

            val buf = ByteArray(4096)
            val deadline = System.currentTimeMillis() + timeoutMs

            fun drain(stream: InputStream): Boolean {
                var readAny = false
                while (stream.available() > 0) {
                    val n = stream.read(buf, 0, minOf(buf.size, stream.available()))
                    if (n <= 0) break
                    readAny = true
                    if (outBuf.size() < maxOutputBytes) {
                        val allowed = minOf(n, maxOutputBytes - outBuf.size())
                        outBuf.write(buf, 0, allowed)
                        if (allowed < n) truncated = true
                    } else {
                        truncated = true
                    }
                    onChunk(formatBuffer(outBuf, truncated))
                }
                return readAny
            }

            while (true) {
                val gotOut = drain(stdout)
                val gotErr = drain(stderr)
                if (cancelRequested.get()) {
                    return ExecResult(
                        output = formatBuffer(outBuf, truncated) + "\n[已手动中断执行]",
                        exitCode = null,
                        cancelled = true
                    )
                }
                if (channel.isClosed) {
                    drain(stdout)
                    drain(stderr)
                    break
                }
                if (System.currentTimeMillis() > deadline) {
                    channel.disconnect()
                    return ExecResult(
                        output = formatBuffer(outBuf, truncated) + "\n[执行超过 ${timeoutMs / 1000}s 已超时断开]",
                        exitCode = null,
                        cancelled = true
                    )
                }
                if (!gotOut && !gotErr) {
                    Thread.sleep(45)
                }
            }
            val code = channel.exitStatus
            return ExecResult(
                output = formatBuffer(outBuf, truncated).ifEmpty { "(无输出)" },
                exitCode = code,
                cancelled = false
            )
        } finally {
            runCatching { channel.disconnect() }
            if (activeChannel === channel) activeChannel = null
        }
    }

    private fun formatBuffer(baos: ByteArrayOutputStream, truncated: Boolean): String {
        val text = baos.toString(Charsets.UTF_8.name())
        return if (truncated) "$text\n… [输出超过 256 KB，已截断]" else text
    }
}
