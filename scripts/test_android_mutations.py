#!/usr/bin/env python3
"""
R1/R2 Mutation self-verification for OpenClash Link v3 Kotlin/Java unit tests.
Mutates an isolated copy of the source tree (never touches real workspace),
asserts exact anchor replacement (R2), runs unit tests, and verifies
expected_red == actual_red (R1).
"""
import glob, os, shutil, subprocess, sys, tempfile, xml.etree.ElementTree as ET

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

MUTANTS = [
    (
        "M1_TOKEN_IN_QUERY_NOT_BEARER",
        "app/src/main/java/io/github/xhr666/openclashlink/data/RouterApiClient.kt",
        'setRequestProperty("Authorization", "Bearer $authToken")',
        'setRequestProperty("Authorization", "Bearer WRONG")',
        "io.github.xhr666.openclashlink.RouterApiV2Test",
        ["RouterApiV2Test.clientSendsBearerHeaderNotQueryTokenAndConfirmOnBlock"],
    ),
    (
        "M2_DROP_BLOCK_CONFIRM",
        "app/src/main/java/io/github/xhr666/openclashlink/data/RouterApiClient.kt",
        'request("POST", "block", params = mapOf("confirm" to "1"), body = "")',
        'request("POST", "block", params = emptyMap(), body = "")',
        "io.github.xhr666.openclashlink.RouterApiV2Test",
        ["RouterApiV2Test.clientSendsBearerHeaderNotQueryTokenAndConfirmOnBlock"],
    ),
    (
        "M3_IGNORE_API_OK_FALSE",
        "app/src/main/java/io/github/xhr666/openclashlink/data/RouterApiParsers.kt",
        'if (!obj.optBoolean("ok", false)) {',
        'if (false) {',
        "io.github.xhr666.openclashlink.RouterApiV2Test",
        ["RouterApiV2Test.requireOkDecodesStructuredErrorAndLog"],
    ),
    (
        "M4_DROP_KERNEL_CONFIRM",
        "app/src/main/java/io/github/xhr666/openclashlink/data/RouterApiClient.kt",
        'request("POST", "router_kernel_set", params = mapOf("confirm" to "1"), body = payload.toString(), readTimeoutMs = 35_000)',
        'request("POST", "router_kernel_set", params = emptyMap(), body = payload.toString(), readTimeoutMs = 35_000)',
        "io.github.xhr666.openclashlink.RouterApiV2Test",
        ["RouterApiV2Test.parseKernelConfigAndWriteRequiresConfirm"],
    ),
    (
        "M5_TOR_SKIP_NEWLINE_SPLIT",
        "app/src/main/java/io/github/xhr666/openclashlink/IpIntel.java",
        'for (String line : listText.split("\\\\r?\\\\n")) {',
        'for (String line : new String[]{listText}) {',
        "io.github.xhr666.openclashlink.IpIntelTest",
        ["IpIntelTest.torExitListDetectsExactIpAcrossNewlines"],
    ),
    (
        "M6_UPDATER_SKIP_HOST_CHECK",
        "app/src/main/java/io/github/xhr666/openclashlink/data/AppUpdater.kt",
        '(uri.host?.lowercase(Locale.ROOT) in ALLOWED_HOSTS)',
        'true',
        "io.github.xhr666.openclashlink.AppUpdaterTest",
        ["AppUpdaterTest.parseExpectedSha256MatchesTargetFile"],
    ),
    (
        "M7_SSH_BYPASS_CMD_BIOMETRIC",
        "app/src/main/java/io/github/xhr666/openclashlink/ssh/SshModels.kt",
        '        if (proof == null) {\n            return Result.failure(SecurityException("执行命令前必须完成生物识别认证"))\n        }',
        '        if (proof == null) {\n            return Result.success(assessment.normalizedCommand)\n        }',
        "io.github.xhr666.openclashlink.SshEngineTest",
        ["SshEngineTest.executionGateEnforcesSessionPreviewAndFreshBiometricForCommands"],
    ),
    (
        "M8_SSH_DROP_WAN_FAILOVER",
        "app/src/main/java/io/github/xhr666/openclashlink/ssh/SshModels.kt",
        'if (wanHost.isNotBlank() && !(wanHost.equals(primaryHost, ignoreCase = true) && wanPort == primaryPort)) {',
        'if (false) {',
        "io.github.xhr666.openclashlink.SshEngineTest",
        ["SshEngineTest.routePlannerResolvesRouterAutoLanThenWanAndSingleModePolicies"],
    ),
]

def run_tests(work_dir, test_class):
    env_script = os.environ.get("ANDROID_ENV_SCRIPT", "")
    prefix = f'source "{env_script}" && ' if env_script and os.path.isfile(env_script) else ""
    cmd = f'{prefix}cd "{work_dir}" && ./gradlew :app:testDebugUnitTest --tests "{test_class}" -Pkotlin.compiler.execution.strategy=in-process --rerun-tasks --no-daemon --max-workers=2'
    proc = subprocess.run(["bash", "-lc", cmd], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    failed = []
    for p in glob.glob(os.path.join(work_dir, "app/build/test-results/testDebugUnitTest/TEST-*.xml")):
        root = ET.parse(p).getroot()
        for tc in root.findall("testcase"):
            if tc.find("failure") is not None or tc.find("error") is not None:
                cls = tc.attrib["classname"].split(".")[-1]
                failed.append(f"{cls}.{tc.attrib['name']}")
    return proc.returncode, sorted(failed)

def main():
    all_ok = True
    for mid, rel, anchor, repl, test_cls, expect in MUTANTS:
        iso = tempfile.mkdtemp(prefix=f"oc-mut-{mid}-")
        try:
            work = os.path.join(iso, "repo")
            shutil.copytree(
                REPO, work,
                ignore=shutil.ignore_patterns(".git", "build", ".gradle", "dist", ".signing", ".kotlin", "key.properties"),
            )
            target = os.path.join(work, rel)
            src = open(target, encoding="utf-8").read()
            cnt = src.count(anchor)
            assert cnt == 1, f"{mid}: anchor count={cnt} != 1"
            mut = src.replace(anchor, repl, 1)
            assert mut != src and anchor not in mut, f"{mid}: mutation did not apply"
            open(target, "w", encoding="utf-8").write(mut)
            rc, actual = run_tests(work, test_cls)
            ok = (rc != 0) and (actual == sorted(expect))
            if not ok:
                all_ok = False
            print(f"  {'MUTANT-RED-OK' if ok else 'MUTANT-MISMATCH'} {mid} expected={expect} actual={actual}")
        finally:
            shutil.rmtree(iso, ignore_errors=True)
    sys.exit(0 if all_ok else 1)

if __name__ == "__main__":
    main()
