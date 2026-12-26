# Test plan and verification status

Status: implementation complete for the MVP; **device/router tests require
manual confirmation** before running against a live router.

## Unit / build checks (run)

```sh
# Ensure ANDROID_HOME and JDK 17 are on PATH
gradle :app:testDebugUnitTest
gradle :app:assembleDebug
gradle :app:assembleRelease
```

Current result: unit tests 3/3 pass; debug and signed release APKs build.
The release APK signature is verified with `apksigner verify --print-certs`.

Router state machine is tested offline with mocked `curl`/`dig`/`jsonfilter`/`nft`:

```sh
sh router/test_leakguard.sh
```

Result: 15/15 assertions pass (first mismatch is not yet LEAK; second
blocks; allow removes the block; match clears mismatch; manual block stays;
recoverable after 3 matched checks; dry-run is non-blocking and leaves nft untouched). This does **not** touch the router or
nftables.

## Manual tests (NOT RUN, require user confirmation)

1. Install the signed APK on the Android 16 phone; launch must show the
   paired-device list with skeleton placeholders, not the control screen.
2. Add a device: all fields required; an unreachable controller or LeakGuard
   endpoint must be rejected with an error and must not create a card.
3. Verify status-bar / camera-cutout / navigation-bar insets on the phone:
   no title or button is covered.
3b. Pull to refresh both screens; verify the skeleton disappears only after
   probes/status complete and no empty control values are shown.
3c. Verify the three-dot menu is a dark custom sheet, not a native popup.
4. Open the saved card; enter controller URL/secret and the LeakGuard token;
   connect.
5. Launch scan: every unique selectable node must receive a latency; the
   selected node must not change. Verify by reading the current node before
   and after.
4. Switch a node; verify the group `now` equals the chosen node.
5. Change Rule/Global/Direct; verify UCI and core mode agree.
6. Toggle each quick setting; verify the UCI value and that OpenClash comes
   back.
7. Start the notification; verify up/down speed and status update.
8. Router dry-run (`DRY_RUN=1`): verify state JSON, no nft table is created.
9. With explicit approval, live test: force a mismatch, verify the grace
   countdown, automatic nft block, notification action, allow/restore, and
   rollback.

## Failure / mutation cases to verify during step 9

- Mismatch oracle forced → state must become LEAK after 2 samples.
- Proxy enabled but egress is CN → must not be treated as OK.
- Global direct switch → mode becomes direct, state DIRECT, no proxy.
- Notification truth: exactly one notification; tapping it must reuse the existing control screen.
- Rapid card open/back cycles must not exit the app or stack duplicate control screens.
- No user action → BLOCKED after grace; LAN client loses WAN.
- Allow action → nft table removed; traffic resumes.
- Manual block → nft table present even in OK state.
- Controller down → app shows connection error, does not claim "safe".
- Router daemon stopped → app must not claim LeakGuard is active.


## Executed on 2026-12-05 (Android device, wireless ADB)

Passed:
- Installed signed 1.2.7; launch screen and status-bar/cutout padding visible.
- Added test OpenWrt router with controller + LeakGuard token; validation succeeded and
  the device card appeared.
- Status values are visible (Fake-IP / 关闭), not empty; status refresh no
  longer posts a setting write.
- Mode switch App <-> router matched for global and rule.
- Direct ON/OFF from the App worked; direct list card showed
  "直连模式 可达"; router was restored to rule/fake-ip.
- Exactly one app notification (id 1001) with down/up speed and IP/DNS.
- Repeated open/back cycles stayed in the app; list returned without skeleton.
- Pull-to-refresh shows only the refresh spinner; no transparent skeleton
  overlay. First-load skeleton is opaque and temporary.

Live fail-closed test (2026-12-05, with watchdog):
- PASS: force mismatch -> nft table `inet leakguard` with
  `iifname br-lan oifname eth1 drop`; WAN curl timed out.
- PASS: control API `allow` removed the table; WAN curl returned 200.
- PASS: exactly one app notification while blocked, with two actions.
- PASS: watchdog auto-allow fallback; test hook removed afterwards.
- Current state after test: DRY_RUN=0 (live), state OK, nft tables only
  fw4/dnsmasq. The app/URL path stays local; SSH and control endpoint are
  input traffic and are not blocked.

Remaining UI coverage: notification action tap was observed as two actions
but not tapped; full action integration is covered by the same allow API.

Three-line notification was visually verified on 2026-12-05:
`下行 ... 上行 ...` / `IP ...` / `DNS ...`, exactly one app notification.

## 2026-12-19 — operation feedback and keyless ipleak diagnostics

Commands (Android SDK/JDK 17 environment):

```sh
# Ensure ANDROID_HOME and JDK 17 are on PATH
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

Results:

- Unit tests: 34 tests, 0 failures, 0 errors (baseline before this change:
  8 tests). New: `ActionFeedbackTest` (9), `IpLeakClientTest` (13),
  `NodeSwitchVerifierTest` (4).
- Debug APK: `app/build/outputs/apk/debug/app-debug.apk` built; manifest
  contains `IpLeakActivity`; debug APK is not release-signed.
- ipleak endpoint shapes were checked from the development environment with
  `curl`: `/json/` (single egress object), `/json/8.8.8.8` and
  `/json/example.com` (`ips` map), and
  `https://<session>-<label>.ipleak.net/dnsdetection/` (`session` + `ip` map
  of resolver IP to hit count). No credentials are used.
- Mutation checks on isolated copies (expected red sets equal actual red sets):
  - `NodeSwitchVerifier.confirmed` always true ⇒ only
    `NodeSwitchVerifierTest.onlyExactReadBackConfirmsSwitch` fails.
  - `ActionFeedback.finish` accepts unknown ids ⇒ only
    `ActionFeedbackTest.successRequiresMatchingOperationId` fails.
  - ipleak error payload ignored ⇒ only
    `IpLeakClientTest.invalidJsonAndErrorPayloadsFail` fails.

Not verified:

- App installation and UI interaction on a physical device (no ADB device was
  attached during this change); feedback bar layout and live node switching
  were not exercised on-device.
- ipleak requests from inside the Android app over a real phone network; unit
  tests cover parsing/URL/session logic and the HTTP error/success reader
  against a local loopback server.

## 2026-12-19 — v3.0.0-alpha1 (Compose Dual-Style UI + Router Companion v2)

### Automated Unit & Mutation Verification (Executed)

Commands:

```sh
sh router/test_leakguard.sh
sh router/test_router_suite.sh
# Ensure ANDROID_HOME and JDK 17 are on PATH
./gradlew :app:testDebugUnitTest :app:assembleDebug --no-daemon --max-workers=2
python3 scripts/test_android_mutations.py
```

Results:

- Router LeakGuard v2 offline suite (`router/test_leakguard.sh`): **16/16 PASS**
  (read-only default `AUTO_BLOCK=0`, explicit manual block + allow, opt-in `AUTO_BLOCK=1`,
  AWG healthy & stale handshake alerting without blocking, dry-run safety).
- Router Control/Mode/Security suite (`router/test_router_suite.sh`): **9/9 PASS** +
  **4/4 isolated R1/R2 mutation checks** (`M1_BYPASS_TOKEN`, `M2_SKIP_BLOCK_CONFIRM`,
  `M3_SKIP_AUTO_ROLLBACK`, `M4_LEAK_AIRPORT_URL` — all `MUTANT-RED-OK`, `expected == actual`).
- Android unit tests (`:app:testDebugUnitTest`): **40/40 PASS** (`0 failures`, `0 errors`),
  covering `ActionFeedbackTest` (9), `IpLeakClientTest` (13), `NodeFilterTest` (3),
  `NodeSwitchVerifierTest` (4), `RouterApiV2Test` (6), `VpsYamlTest` (5).
- Android Debug APK: `app/build/outputs/apk/debug/app-debug.apk` built cleanly
  (`applicationId=io.github.xhr666.openclashlink`, `versionCode=32`, `versionName=3.0.0-alpha1`,
  `targetSdk=35`, launchable activity `MainActivity`).
- Live router contract audit: all 49 Android client actions matched `oc-control.cgi` (0 missing),
  and all 18 live read-only JSON endpoints verified field-for-field against `RouterApiParsers.kt`.

### Live Router Verification (Executed on ImmortalWrt 25.12.0 LAN)

- Dedicated LAN-only `:8081` API deployed and verified via `Authorization: Bearer`; `:80` LuCI
  remained HTTP 200; no `inet leakguard` nft table present under read-only default.
- Mode switch roundtrip verified: `awg -> hy2 -> airport -> hy2(tun/gvisor) -> awg`, plus
  fault-injection rollback (`verify_openclash` failure -> `state=rolled_back`, restored `awg`).
- CRUD verified for `vps_validate`, `awg_profile_save/list/delete`, `airport_save/list/update/delete`,
  and `lg_config_set/get`.

### Remaining Unverified Items (Honest Boundary)

- Physical Android phone/tablet ADB install and touch/visual UI verification (no ADB device
  attached during this session).
- Release APK signing & GitHub publication (deferred to manual release workflow).
- Full router cold-reboot persistence test of `awg-router`, `uhttpd.oclink`, and `leakguard`.

## 2026-12-26 — v3.0.0 (Official Release Gate Verification)

### Automated Unit, Lint, Hygiene & R1/R2 Mutation Verification (Executed)

Commands:

```sh
python3 scripts/check_hygiene.py
sh router/test_leakguard.sh
sh router/test_router_suite.sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease --no-daemon --max-workers=2
python3 scripts/test_android_mutations.py
```

Results:

- Repository hygiene, shell syntax & API contract (`scripts/check_hygiene.py`): **155 files scanned, 0 violations**; **19 shell scripts `sh -n` PASS**; **API contract `CGI=58, RouterApiClient=54, Combined=55, Missing=[], ConfirmGaps=[]`**.
- Router LeakGuard v2 offline suite (`router/test_leakguard.sh`): **8/8 PASS** + **2/2 isolated R1/R2 mutations** (`LM1_AUTO_BLOCK_WHEN_RO`, `LM2_ALLOW_IPS_SKIP_PPPOE` — both `MUTANT-RED-OK`).
- Router Control/Mode/Transport/Security suite (`router/test_router_suite.sh`): **15/15 PASS** + **13/13 isolated R1/R2 mutations** (`M1`–`M13`, including `M13_DROP_FEC_TUNING_PRESERVE` — all `MUTANT-RED-OK`, `expected == actual`).
- Android unit tests (`:app:testDebugUnitTest`): **53/53 PASS** (`0 failures`, `0 errors`) across 9 test suites (`ActionFeedbackTest` 9, `AppUpdaterTest` 5, `IpIntelTest` 2, `IpLeakClientTest` 13, `LogAndWatchdogTest` 2, `NodeFilterTest` 3, `NodeSwitchVerifierTest` 4, `RouterApiV2Test` 10, `VpsYamlTest` 5).
- Android Lint & Build: `:app:lintDebug`, `:app:lintVitalRelease`, `:app:assembleDebug`, and signed `:app:assembleRelease` (`versionCode=40`, `versionName="3.0.0"`) all succeeded; APK certificate verified with `apksigner verify --print-certs`.
- Android R1/R2 mutations (`scripts/test_android_mutations.py`): **6/6 `MUTANT-RED-OK`** (`M1`–`M6`, asserting non-zero Gradle exit code and exact expected failure set).

### Remaining Unverified Items (Honest Boundary)

- Direct ADB install & on-device UI touch/animation verification of the `v3.0.0` release APK (no ADB device connected during release packaging).
- Full router cold-reboot persistence test across power cycle.

## 2026-12-26 — v3.1.0 (Low-CPU `ucode` Engine, Biometric SSH Terminal & Compact UI)

### Automated Unit, Lint, Hygiene & R1/R2 Mutation Verification (Executed)

Commands:

```sh
python3 scripts/check_hygiene.py
sh router/test_leakguard.sh
sh router/test_router_suite.sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease --no-daemon --max-workers=2
python3 scripts/test_android_mutations.py
```

Results:

- Repository hygiene, shell syntax & API contract (`scripts/check_hygiene.py`): **0 violations**; **19 shell scripts `sh -n` PASS**; **API contract `CGI=58, RouterApiClient=54, Combined=55, Missing=[], ConfirmGaps=[]`**.
- Router LeakGuard v2 offline suite (`router/test_leakguard.sh`): **8/8 PASS** + **2/2 isolated R1/R2 mutations** (`LM1`, `LM2` — `MUTANT-RED-OK`).
- Router Control/Mode/Transport/Security suite (`router/test_router_suite.sh`): **15/15 PASS** + **13/13 isolated R1/R2 mutations** (`M1`–`M13`, including `fec_interval`/`fec_mtu`/`fec_sock_buf` and `json_int` edge cases — `MUTANT-RED-OK`).
- Android unit tests (`:app:testDebugUnitTest`): **60/60 PASS** (`0 failures`, `0 errors`) across 10 test suites (including 7 new tests in `SshEngineTest` covering LAN/WAN route planning, SHA-256 TOFU verification, high-risk command guard, single-use biometric proof enforcement, and BouncyCastle Ed25519/X25519 backend initialization).
- Android Lint & Build: `:app:lintDebug`, `:app:lintVitalRelease`, `:app:assembleDebug`, and signed `:app:assembleRelease` (`versionCode=41`, `versionName="3.1.0"`) all succeeded with 0 lint errors; APK certificate verified with `apksigner verify --print-certs`.
- Android R1/R2 mutations (`scripts/test_android_mutations.py`): **8/8 `MUTANT-RED-OK`** (`M1`–`M8`, including `M7_SSH_BYPASS_CMD_BIOMETRIC` and `M8_SSH_DROP_WAN_FAILOVER`).

### Live Router HTTP `:8081` Verification (Executed on OpenWrt ARM64 LAN)

- Deployed `oc-fast.uc` and updated companion scripts (`3.1.0`) without disrupting active AWG/FEC tunnel; verified BusyBox `ash` `json_int` edge cases (`0,0,8,-5,0,7`) and confirmed all 24 read-only HTTP `:8081` endpoints returned `ok=true` valid JSON with `companion_version="3.1.0"`.
- Measured end-to-end HTTP `:8081` CPU & wall-time before (`3.0.0` shell) vs after (`3.1.0` `ucode`):
  - Dashboard (`mode_get` + `router_overview` + `router_backups`): 130 → 30 busy jiffies (~4.3× less CPU), wall 914ms → 340ms (`mode_get` 458ms → 106ms).
  - Network (`router_wifi` + `router_clients` + `router_interfaces`): 258 → 72 busy jiffies (~3.6× less CPU), wall 1846ms → 697ms (`router_interfaces` 1010ms → 74ms).
  - System (`router_services` + `router_logs` + `router_processes`): 145 → 55 busy jiffies (~2.6× less CPU), `router_services` 679ms → 76ms.
  - Kernel Config (`router_kernel_get`): 137 → 11 busy jiffies (~12.5× less CPU), wall 988ms → 84ms.

### Remaining Unverified Items (Honest Boundary)

- On-device Android BiometricPrompt UI, Android Keystore AES-256-GCM hardware encryption, and live mobile 4G/5G WAN SSH session tests (no physical Android device attached via ADB during packaging).
- Visual layout inspection on physical narrow-width Android screens beyond Compose compile/lint verification.
