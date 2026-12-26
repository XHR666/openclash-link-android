package io.github.xhr666.openclashlink

import io.github.xhr666.openclashlink.ssh.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

class SshEngineTest {

    @Test
    fun routePlannerResolvesRouterAutoLanThenWanAndSingleModePolicies() {
        val router = SshHostConfig(
            id = "r1",
            name = "Main Router",
            type = SshHostType.ROUTER,
            host = "192.168.1.1",
            port = 22,
            wanHost = "203.0.113.10",
            wanPort = 2222,
            routePolicy = SshRoutePolicy.AUTO_LAN_FIRST
        )
        val autoCands = SshRoutePlanner.resolveCandidates(router)
        assertEquals(2, autoCands.size)
        assertEquals("LAN", autoCands[0].routeLabel)
        assertEquals("192.168.1.1", autoCands[0].host)
        assertEquals(22, autoCands[0].port)
        assertEquals(3_500, autoCands[0].connectTimeoutMs)
        assertEquals("WAN", autoCands[1].routeLabel)
        assertEquals("203.0.113.10", autoCands[1].host)
        assertEquals(2222, autoCands[1].port)
        assertEquals(8_000, autoCands[1].connectTimeoutMs)

        val lanOnly = SshRoutePlanner.resolveCandidates(router, SshRoutePolicy.LAN_ONLY)
        assertEquals(1, lanOnly.size)
        assertEquals("LAN", lanOnly[0].routeLabel)

        val wanOnly = SshRoutePlanner.resolveCandidates(router, SshRoutePolicy.WAN_ONLY)
        assertEquals(1, wanOnly.size)
        assertEquals("WAN", wanOnly[0].routeLabel)
        assertEquals(2222, wanOnly[0].port)

        // Router with no WAN configured must fail cleanly if WAN_ONLY is forced
        val lanOnlyRouter = router.copy(wanHost = "")
        try {
            SshRoutePlanner.resolveCandidates(lanOnlyRouter, SshRoutePolicy.WAN_ONLY)
            fail("Expected IllegalArgumentException when WAN host is blank")
        } catch (_: IllegalArgumentException) {
            // expected
        }

        // Duplicate LAN == WAN address+port must not be probed twice
        val dupRouter = router.copy(wanHost = "192.168.1.1", wanPort = 22)
        assertEquals(1, SshRoutePlanner.resolveCandidates(dupRouter).size)

        // VPS uses single direct endpoint regardless of route policy
        val vps = SshHostConfig(
            id = "v1",
            name = "VPS",
            type = SshHostType.VPS,
            host = "198.51.100.20",
            port = 2200,
            wanHost = "ignored.example.com"
        )
        val vpsCands = SshRoutePlanner.resolveCandidates(vps, SshRoutePolicy.WAN_ONLY)
        assertEquals(1, vpsCands.size)
        assertEquals("VPS", vpsCands[0].routeLabel)
        assertEquals("198.51.100.20", vpsCands[0].host)
        assertEquals(2200, vpsCands[0].port)
    }

    @Test
    fun routePlannerValidatesHostStrings() {
        assertTrue(SshRoutePlanner.isValidHost("192.168.1.1"))
        assertTrue(SshRoutePlanner.isValidHost("router.example.com"))
        assertTrue(SshRoutePlanner.isValidHost("2001:db8::1"))
        assertFalse(SshRoutePlanner.isValidHost(""))
        assertFalse(SshRoutePlanner.isValidHost("192.168.1.1; rm -rf /"))
        assertFalse(SshRoutePlanner.isValidHost("root@192.168.1.1"))
        assertFalse(SshRoutePlanner.isValidHost("http://192.168.1.1"))
    }

    @Test
    fun hostKeyVerifierEnforcesStrictTofuAndDetectsMismatch() {
        val fpA = SshHostKeyVerifier.sha256Fingerprint("host-key-bytes-A".toByteArray())
        val fpB = SshHostKeyVerifier.sha256Fingerprint("host-key-bytes-B".toByteArray())
        assertTrue(fpA.startsWith("SHA256:"))
        assertFalse(fpA.endsWith("="))
        assertNotEquals(fpA, fpB)

        assertEquals(HostKeyVerdict.FIRST_TIME_TRUST_NEEDED, SshHostKeyVerifier.verify("", fpA))
        assertEquals(HostKeyVerdict.TRUSTED_MATCH, SshHostKeyVerifier.verify(fpA, fpA))
        assertEquals(HostKeyVerdict.MISMATCH_DANGER, SshHostKeyVerifier.verify(fpA, fpB))
        assertEquals(HostKeyVerdict.MISMATCH_DANGER, SshHostKeyVerifier.verify(fpA, ""))
    }

    @Test
    fun commandGuardRejectsEmptyAndFlagsDangerousCommands() {
        assertFalse(SshCommandGuard.assess("   \n\t ").valid)
        assertFalse(SshCommandGuard.assess("a".repeat(9000)).valid)

        val safe = SshCommandGuard.assess("  awg show && uptime  ")
        assertTrue(safe.valid)
        assertFalse(safe.highRisk)
        assertEquals("awg show && uptime", safe.normalizedCommand)

        val dangerousSamples = listOf(
            "rm -rf /tmp/foo",
            "reboot",
            "nft flush ruleset",
            "uci delete firewall",
            "/etc/init.d/dropbear stop",
            "dd if=/dev/zero of=/dev/mtd0"
        )
        dangerousSamples.forEach { cmd ->
            val res = SshCommandGuard.assess(cmd)
            assertTrue("Expected valid command: $cmd", res.valid)
            assertTrue("Expected highRisk=true for: $cmd", res.highRisk)
            assertTrue("Expected riskReason for: $cmd", res.riskReason.isNotBlank())
        }
    }

    @Test
    fun executionGateEnforcesFreshSingleUseLoginProof() {
        val now = AtomicLong(1_000_000L)
        val gate = SshExecutionGate(proofTtlMs = 30_000L, clockMs = { now.get() })

        // Missing proof rejected
        assertTrue(gate.verifyLoginProof("host-1", null).isFailure)

        // Wrong purpose rejected
        val cmdProof = BiometricAuthProof(
            purpose = BiometricPurpose.SSH_EXECUTE_COMMAND,
            boundHostId = "host-1",
            issuedAtMs = now.get()
        )
        assertTrue(gate.verifyLoginProof("host-1", cmdProof).isFailure)

        // Wrong host rejected
        val otherHostProof = BiometricAuthProof(
            purpose = BiometricPurpose.SSH_ONE_TAP_LOGIN,
            boundHostId = "host-2",
            issuedAtMs = now.get()
        )
        assertTrue(gate.verifyLoginProof("host-1", otherHostProof).isFailure)

        // Expired proof rejected
        val expiredProof = BiometricAuthProof(
            purpose = BiometricPurpose.SSH_ONE_TAP_LOGIN,
            boundHostId = "host-1",
            issuedAtMs = now.get() - 31_000L
        )
        assertTrue(gate.verifyLoginProof("host-1", expiredProof).isFailure)

        // Fresh valid proof succeeds once, then replay is rejected
        val freshProof = BiometricAuthProof(
            purpose = BiometricPurpose.SSH_ONE_TAP_LOGIN,
            boundHostId = "host-1",
            issuedAtMs = now.get()
        )
        assertTrue(gate.verifyLoginProof("host-1", freshProof).isSuccess)
        assertTrue("Replayed login nonce must be rejected", gate.verifyLoginProof("host-1", freshProof).isFailure)
    }

    @Test
    fun executionGateEnforcesSessionPreviewAndFreshBiometricForCommands() {
        val now = AtomicLong(2_000_000L)
        val gate = SshExecutionGate(proofTtlMs = 30_000L, clockMs = { now.get() })

        val preview = PendingSshCommandConfirm(
            hostId = "host-1",
            hostName = "Main Router",
            endpointDisplay = "root@192.168.1.1:22",
            routeLabel = "LAN",
            command = "awg show",
            highRisk = false,
            riskReason = ""
        )
        val validProof = BiometricAuthProof(
            purpose = BiometricPurpose.SSH_EXECUTE_COMMAND,
            boundHostId = "host-1",
            boundCommand = "awg show",
            issuedAtMs = now.get()
        )

        // 1. Disconnected session rejected
        assertTrue(gate.verifyCommandProof(null, preview, validProof).isFailure)

        // 2. Missing preview rejected
        assertTrue(gate.verifyCommandProof("host-1", null, validProof).isFailure)

        // 3. Missing biometric proof rejected
        assertTrue(gate.verifyCommandProof("host-1", preview, null).isFailure)

        // 4. Login proof cannot be reused for command execution
        val loginProof = BiometricAuthProof(
            purpose = BiometricPurpose.SSH_ONE_TAP_LOGIN,
            boundHostId = "host-1",
            boundCommand = "awg show",
            issuedAtMs = now.get()
        )
        assertTrue(gate.verifyCommandProof("host-1", preview, loginProof).isFailure)

        // 5. Command tampered after biometric proof rejected
        val tamperedPreview = preview.copy(command = "reboot")
        assertTrue(gate.verifyCommandProof("host-1", tamperedPreview, validProof).isFailure)

        // 6. Expired proof rejected
        val staleProof = validProof.copy(nonce = "stale-1", issuedAtMs = now.get() - 35_000L)
        assertTrue(gate.verifyCommandProof("host-1", preview, staleProof).isFailure)

        // 7. Valid preview + matching fresh proof succeeds once, then replay is rejected
        val ok = gate.verifyCommandProof("host-1", preview, validProof)
        assertTrue(ok.isSuccess)
        assertEquals("awg show", ok.getOrNull())
        assertTrue("Replayed command nonce must be rejected", gate.verifyCommandProof("host-1", preview, validProof).isFailure)
    }

    @Test
    fun jschBouncyCastleEd25519AndX25519BackendsInitializeCleanly() {
        val ed = Class.forName("com.jcraft.jsch.bc.SignatureEd25519").getDeclaredConstructor().newInstance()
        val initEd = ed.javaClass.getMethod("init")
        initEd.invoke(ed)

        val xdh = Class.forName("com.jcraft.jsch.bc.XDH").getDeclaredConstructor().newInstance()
        val initXdh = xdh.javaClass.getMethod("init", String::class.java, Int::class.javaPrimitiveType)
        initXdh.invoke(xdh, "X25519", 32)
        val pub = xdh.javaClass.getMethod("getQ").invoke(xdh) as ByteArray
        assertEquals(32, pub.size)
    }
}
