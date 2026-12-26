# Changelog

## 3.1.0 — Low-CPU `ucode` OpenWrt telemetry engine, biometric-protected SSH terminal (Router LAN/WAN + VPS) & compact button layout

- **OpenWrt Full Manager CPU & Latency Optimization (`router/oc-fast.uc`, `router/oc-control.cgi`, `router/oc-json.sh`, `router/oc-openwrt.sh`, `AppStateHolder.kt`)**:
  - Added single-process OpenWrt `ucode` fast-path engine (`router/oc-fast.uc`) for 13 read-only
    endpoints (`mode_get`, `router_overview`, `router_interfaces`, `router_services`,
    `router_clients`, `router_wifi`, `router_dns`, `router_routing`, `router_backups`,
    `router_kernel_get`, `lg_get`, `config_list`, `acl_get`), replacing dozens of shell `fork+exec`
    calls with native `uci` / `ubus` / `fs` calls and mtime+size caching of `clash -v`, with
    automatic transparent fallback to POSIX `/bin/sh` when `ucode` is absent.
  - Added pure-shell query parser and zero-fork `json_str()` / `json_int()` fast-paths in
    `oc-control.cgi` and `oc-json.sh` (BusyBox `ash` safe), skipped `SECRET` lookup on non-Clash
    actions, and replaced per-service `/etc/init.d/$svc enabled` forks with `/etc/rc.d/S[0-9][0-9]*`
    checks.
  - Deferred Style A channel CGIs during Style B cold starts, relaxed live telemetry polling from
    4s to 6s (paused while SSH/Profiles screens are open), and deduplicated `mode_get` calls within
    2.5s on Style B tab refreshes.
  - End-to-end live OpenWrt HTTP `:8081` measurements showed ~3×–12.5× lower CPU jiffies and
    ~2.6×–13.6× lower wall-clock latency across Style B views (`router_interfaces` 1010ms → 74ms,
    `router_services` 679ms → 76ms, `router_kernel_get` 987ms → 84ms, `mode_get` 458ms → 106ms).
- **Biometric-Protected SSH Remote Terminal (`ssh/SshModels.kt`, `SshVault.kt`, `BiometricAuthHelper.kt`, `SshClientManager.kt`, `ui/screens/SshScreen.kt`)**:
  - Added direct TCP SSH client powered by `mwiede/jsch` + `bcprov-jdk18on` (full Ed25519, X25519,
    ECDSA, RSA-SHA2, and ChaCha20-Poly1305 support on Android) supporting both **OpenWrt Routers**
    (with dual LAN primary + optional WAN remote address and `AUTO_LAN_FIRST` 3.5s LAN→WAN failover,
    `LAN_ONLY`, or `WAN_ONLY`) and **VPS servers**.
  - Supports both **Password** and **SSH Private Key** (with optional passphrase), encrypted at rest
    via Android Keystore AES-256-GCM (`SshVault`, never included in ordinary profile backups), plus
    strict SHA-256 TOFU host-key verification with loud mismatch warnings.
  - **Mandatory two-stage biometric protection (`SshExecutionGate` + `BiometricPrompt`)**:
    1. **One-tap login** requires Android Biometric (`BIOMETRIC_STRONG`) or Device Credential
       authentication before decrypting credentials and establishing the SSH session.
    2. **Command execution** first opens an on-screen preview confirmation sheet displaying exact
       target host, route, high-risk command warnings, and full command text, then requires a fresh
       single-use biometric verification bound to the exact command before execution.
  - Accessible from 3 entry points: workspace top bar terminal icon, device profiles screen (works
    even off-LAN without an active router profile), and quick cards inside OpenWrt System &
    OpenClash Tools tabs.
- **Compact Labels & FEC Tuning Controls (`StyleAScreens.kt`, `StyleBScreens.kt`, `SettingsScreen.kt`, `KernelConfigScreen.kt`, `ProfilesScreen.kt`)**:
  - Shortened verbose filter chips and action buttons (including `白名单 (N)` / `阻断名单 (N)` in
    `GuardListEditorDialog` and `直连黑名单` / `代理白名单` in `AclEditorDialog`) into single-row
    equal-weight layouts so labels no longer stack or clip on narrow screens.
  - Exposed advanced UDPspeeder FEC parameters (`fec_interval`, `fec_mtu`, `fec_sock_buf`) in
    `AwgTransportEditorDialog` and transport summary card, and bumped companion version to `3.1.0`.
- **Verification & R1/R2 Gates**:
  - Expanded Android unit tests to 60/60 (`SshEngineTest` + `RouterApiV2Test`) and isolated R1/R2
    Android mutants to 8/8 (`M7_SSH_BYPASS_CMD_BIOMETRIC`, `M8_SSH_DROP_WAN_FAILOVER`), plus fixed
    `app:tint` lint compliance across legacy XML layouts.

## 3.0.0 — Official v3 release: dual-style Compose UI, 4-way mode manager, Kernel AWG FEC transport, in-app GitHub updater & hardened gates

- **Kernel AWG Transport Acceleration & Stability (`router/awg-router.init`, `router/oc-awg-manager`)**:
  - Added selectable Kernel AWG outer transport layer (`direct` / `fec` via UDPspeeder v2 /
    `fec_faketcp` via UDPspeeder + udp2raw with automatic `nft` RST suppression) with handshake
    verification and automatic rollback on failure.
  - Added configurable anti-burst FEC tuning (`FEC_INTERVAL`, `FEC_MTU`, `FEC_SOCK_BUF`) preserved
    across transport switches and applied to `speederv2` (`--sock-buf`, `-i`, `--mtu` for UDP-FEC),
    plus receive packet steering (`rps_cpus=3`) on the `awgtest` interface.
  - Hardened `setup_u2r_nft` to fail closed on unresolvable hostnames and validate IPv4/IPv6 endpoints.
- **Fail-Closed Mode Switching & DNS 53 Hijack Consistency (`router/oc-mode-manager`, `router/oc-control.cgi`)**:
  - Mode switches that fail verification now immediately block non-exempt LAN WAN traffic
    (`blocked_awaiting_rollback`) to prevent silent IP/DNS leaks while prompting for explicit
    rollback confirmation in the Android app.
  - Unified fw4 LAN port-53 redirect detection across `mode_get`, `router_dns`, and
    `router_kernel_get`, added one-tap confirmed `dns_hijack_on`, and added `dnsmasq.min_cache_ttl`
    as well as LeakGuard `grace_seconds` / `allow_seconds` / `allow_ips` management.
  - Improved `vps-provider-init.sh` to preserve trailing `rules:` when `VPS-Select` is the final
    proxy group, and hardened secret/URL redaction across process/log endpoints.
- **In-App GitHub Releases Updater (`AppUpdater.kt`) & UX Polish**:
  - Added built-in GitHub Releases update checker with selectable **Stable** / **Pre-release**
    channels, strict official-host HTTPS redirect checks, SHA-256 verification, and FileProvider
    APK installation.
  - Replaced plain black cold-launch screens with themed adaptive splash drawables (light/dark +
    Android 12+ `windowSplashScreen*`).
  - Added ipleak.net result reset & copy actions, reverse-chronological ANR log blocks with
    idle-looper false-positive filtering, smoother sheet expansion animations, and direct file URLs
    for documentation links.
  - Upgraded companion API version to `3.0.0` (`LATEST_COMPANION_MIN = "3.0.0"`), removed
    hardcoded local SDK paths from `scripts/check.sh`, and expanded offline gates to 13 Router +
    6 Android isolated R1/R2 mutation checks plus GitHub Actions CI.

## 3.0.0-alpha3 — Continuous AWG timer, FlowRow protocol wizard, encrypted Airport subscriptions, LeakGuard status bar & security hardening

- **Continuous AWG Handshake Ticker**:
  - Replaced polling-jumpy handshake age display with an isolated 1-second local ticker
    (`AwgHandshakeTickerRow`) anchored to `SystemClock.elapsedRealtime()` on every router sync,
    so seconds advance smoothly (`12s -> 13s -> 14s...`) between 4-second router polls.
- **UI Layout, Protocol Wizard & Mandatory Switch Confirmations**:
  - Added compact button padding (`CompactButtonPadding` / `TightButtonPadding`) and single-line
    labels (`SingleLineLabel`) across Style A, Style B, Settings, Profiles, and Kernel Config
    screens so short Chinese button labels never wrap awkwardly onto two lines.
  - Replaced the cramped 5-chip `Row` in the OpenClash VPS Protocol Wizard with a responsive
    `FlowRow` showing all 5 protocols in full (`Hysteria2`, `VLESS-Reality`, `Trojan`,
    `WireGuard`, `AmneziaWG`), and split AWG `S1–S4` fields into clean 2-column rows.
  - Added mandatory two-step confirmation dialogs (`TwoStepConfirmDialog`) for all mode switches
    (AWG / Hy2 / Airport / Direct), rollback, AWG profile switching & deletion, VPS rollback,
    Airport deletion, router config switching, and MTU writes.
- **Airport Subscription Upgrades (Full UA, AES/AGE Decryption & Auto-Update Interval)**:
  - Upgraded Add & Edit Airport dialog (`AirportEditorDialog`) and router `oc-airport-manager`
    to default to full User-Agent `ClashMeta/1.19.33; mihomo/1.19.33` (with quick presets),
    configurable auto-update interval defaulting to `1d` (`86400s`, synced to router crontab),
    optional **AGE decryption secret key** (decrypted natively via Mihomo `clash age decrypt` +
    automatic `X-Age-Public-Key` header), and optional **AES decryption password** (`openssl`).
  - Decryption keys and subscription URLs are stored `chmod 600` on router and are **never**
    returned in `airport_list` responses (`has_aes_key` / `has_age_key` booleans only).
- **LeakGuard Persistent Status-Bar Notification & Android 13–16 Permission Flow**:
  - Turning on status-bar persistent monitoring now automatically requests runtime
    `POST_NOTIFICATIONS` permission on Android 13–16 and shows an explicit in-app cancellation
    notice plus Settings shortcut if denied.
  - Rewrote `LinkService` with dual channels (`openclash_link_status_v3` low-priority persistent
    + `openclash_link_alert_v3` high-priority alerts), `specialUse|dataSync` FGS compatibility,
    immediate foreground promotion in `onCreate`/`onStartCommand`, direct `PendingIntent.getActivity`
    for "手动断网" (Android 12–16 trampoline compliance), zero `:9090` polling stalls in pure AWG
    mode, and proper alert precedence for `AWG_DOWN` / `LEAK` / `MISMATCH`.
- **Independent Security & Reliability Audit Fixes**:
  - **Router**: Removed `/www/cgi-bin/oc` symlink (keeps control API strictly on LAN-only `:8081`);
    added 2-stage Kernel AWG self-healing & evidence watchdog (`router/oc-awg-watchdog`, cron-driven:
    WAN reachability guard → 3-failure threshold → conntrack/transfer packet-delta capture → Stage 1
    local UDP port rebind `awg set <if> listen-port 0` → Stage 2 `awg-router restart` fallback with
    cooldown & backoff); fixed `leakguard` to classify stale `> 300s` AWG handshakes as `AWG_DOWN`;
    added portable Base64 encoder fallback (`base64` → `ucode` → `openssl` → POSIX `od + awk`) so
    `vps_get` / `vps_validate` work without `coreutils-base64`; applied `umask 077` and `mktemp`
    across all companion scripts; moved WiFi backup from `/tmp` to `0600` `/etc/config/.wireless.bak.oclink`;
    fixed `awk -v` header injection via `ENVIRON`, BusyBox `dd` POST truncation via `head -c`,
    BusyBox `grep -c` `"0\n0"` via `awk`, full RFC 3986 UTF-8 URL decoding, UCI `dashboard_password`
    lookup, `--proto =http,https` curl lock, and DNS hijack reload on `direct -> hy2/airport`.
  - **CI & Mutation Gates**: Added GitHub Actions CI (`.github/workflows/ci.yml`), generic R14
    secret/hygiene/contract gate (`scripts/check_hygiene.py`), 17 LeakGuard + 12 Router Suite +
    8 Router R1/R2 Mutants, and 41 Android unit tests + 4 Android R1/R2 Mutants.
  - **Android**: Retained `AppStateHolder` via `AndroidViewModel` across configuration changes;
    fixed two-way `HorizontalPager` tab sync; fixed `ModeSwitchProgressDialog` deadlock on
    transient poll errors/timeouts; disabled Save in ACL/GuardList dialogs while loading to prevent
    accidental list wipes; moved log I/O off the main thread; fixed `NodeScanner` timeout hangs
    and `ControlClient` query parameters/connection leaks.

## 3.0.0-alpha2 — Release signing, 120Hz predictive back, zero hardcoded markers & integrated kernel config

- **Release Signing & Smoothness**:
  - Built release-signed APK (`versionCode=33`) using the project's existing release keystore so
    users can upgrade in-place over previous releases without uninstalling.
  - Enabled `android:enableOnBackInvokedCallback="true"` and implemented GPU-accelerated
    finger-tracking predictive swipe-back (`PredictiveBackOverlay` via `PredictiveBackHandler` +
    `graphicsLayer`) across Settings, Profiles, Kernel Config, and non-home tabs.
  - Replaced tab `AnimatedContent` teardown with `HorizontalPager(beyondViewportPageCount = 1)`
    for finger-tracking tab swipes, removed per-card `animateContentSize()` scroll jank, added
    `@Immutable` / `@Stable` annotations, isolated live speed telemetry recompositions, and added
    a smooth spring sliding capsule for Style A ↔ Style B switching.
- **Zero Hardcoded Device Markers & Guided Pairing**:
  - Scrubbed all device/environment-specific literals (router model names, personal LAN/tunnel IPs,
    storage sizes, AWG obfuscation presets) across Android and router companion scripts; router
    APIs now dynamically discover LAN/WAN/WiFi/network interfaces on any OpenWrt device.
  - Added one-tap LAN WiFi gateway auto-detection (`ConnectivityManager`) and an expandable
    in-app Setup Guide with copyable OpenWrt SSH commands inside Add/Edit Router and AWG forms.
- **Integrated Kernel & Core Configuration Center (`router_kernel_get` / `router_kernel_set`)**:
  - Added unified mobile management for Firewall Flow Offloading (SW/HW), FullCone NAT,
    SYN Flood, LAN DNS Hijack, Kernel AmneziaWG module status / live MTU / full AWG 2.0
    obfuscation parameters (`S1–S4`, `H1–H4`, `Keepalive`), OpenClash / Mihomo core version &
    UCI switches (`en_mode`, `stack_type`, `china_ip_route`, `enable_udp_proxy`, IPv6, Geo files,
    ports), Linux sysctl (`tcp_congestion_control`, `nf_conntrack_max`), and Dnsmasq settings.

## 3.0.0-alpha1 — Jetpack Compose dual-style UI, v2 control API, 4-way mode manager & read-only LeakGuard

- **Android UI/UX Rewrite (Kotlin + Jetpack Compose + Material 3)**:
  - Unified dual-style app with instant toggle between **Style A (OpenClash Concise)**
    and **Style B (OpenWrt Full Mobile Manager)**.
  - Responsive Phone BottomBar / Tablet NavigationRail, SignalCard visual hierarchy,
    live throughput sparkline, circular system gauges, light/dark/system themes,
    5 accent palettes, comfortable/compact density, large font & reduce motion toggles.
  - Migrated all control API authentication to `Authorization: Bearer <token>` header.
  - Fixed profile pairing in pure Kernel AWG mode (no longer blocks when OpenClash `:9090`
    is stopped) and registered `VpsConfigActivity` in `AndroidManifest.xml`.
  - Notification "Block" action now opens the app's 2-step confirmation dialog instead of
    blindly dropping traffic on a single tap.
  - Added Settings controls for LeakGuard auto-check interval (`5–3600s`) and auto-check toggle.
- **Router Companion v2 (`router/`)**:
  - Added modular `oc-mode-manager` (`awg` / `hy2` / `airport` / `direct` + optional
    `tun`/`mixed` compatibility), `flock` locking, atomic config snapshot, async task
    polling, read-back verification, auto-rollback, and fw4 LAN port-53 DNS redirect.
  - Added `oc-awg-manager` (multi-profile Kernel AWG VPS manager; never exposes PrivateKey),
    `oc-airport-manager` (multi-source Airport subscriptions with masked URLs and Mihomo
    validation), and `oc-openwrt.sh` (13 read-only + 4 guarded write Style B endpoints).
  - Upgraded `leakguard` to default read-only health check & alerting (`AUTO_BLOCK=0`)
    across all 4 modes; manual block strictly requires `confirm=1`.
  - Updated `install.sh` to configure a dedicated LAN-only `uhttpd.oclink` (`:8081`)
    without disturbing `:80` LuCI.
- **Testing & Mutation Verification**:
  - Expanded Android unit tests to 40 tests (including `RouterApiV2Test`) plus isolated
    R1/R2 mutation verification (`scripts/test_android_mutations.py`).
  - Expanded router offline tests to 16 LeakGuard assertions + 9 control/mode/security
    assertions + 4 isolated R1/R2 mutation checks (`router/test_router_suite.sh`).

## 2.0.1-beta15 — operation feedback and keyless ipleak diagnostics

- Added a shared in-layout feedback bar (`FeedbackBar`) backed by a pure
  `ActionFeedback` state machine. Every actionable control in the control,
  settings, profile edit, subscription, VPS config, ACL and LeakGuard screens
  shows running/success/failure immediately, and duplicate taps are rejected
  while an operation is in flight.
- Node switching now shows the target node and group on every control page and
  inline on the Nodes page. Success is reported only after `GET
  /proxies/<group>` read-back equals the requested node; read-back mismatch,
  API errors and timeouts are explicit failures.
- Wired the previously inert 域名嗅探 / 流媒体解锁 checkboxes to `sniffer` /
  `stream` writes with read-back confirmation and rollback of the checkbox on
  failure. Selector options show `（应用中…）` until the router state is read
  back.
- Added keyless ipleak.net diagnostics (高级 → 网络诊断 → ipleak IP / DNS
  泄漏检测): current egress JSON, specific IP/domain lookup, auto/IPv4/IPv6
  host selection, persistent 40-character session (copy/reset), a fresh label
  for every DNS detection request, tolerant JSON parsing with raw-response
  fallback, and explicit HTTP/timeout errors.
- Node scan now runs on its own executor so a running latency scan does not
  block node switching.
- Added unit tests for the feedback state machine, node-switch read-back
  verification, and ipleak URL/session/label/JSON/DNS parsing (including
  invalid, empty, error-payload and HTTP error branches).

## 2.0.1-beta14 — user-supplied VPS configuration

- Native **VPS 配置（用户自填）** page (高级 menu) with protocol form and YAML
  import/edit modes.
- Protocol form: AmneziaWG 2.0, WireGuard, Hysteria2, VLESS-Reality, Trojan;
  dynamic fields and client-side required-field validation.
- YAML: paste or import a `proxies:` list, bare node list, or full config whose
  `proxies` section is extracted; multi-node support.
- Router backend actions `vps_get` / `vps_status` / `vps_validate` / `vps_save` /
  `vps_rollback`: provider backup, Mihomo validation, OpenClash restart,
  `VPS-Select` API verification, automatic rollback on restart/API failure.
- `VPS-Select` now uses Mihomo `proxy-providers.vps-provider` at
  `/etc/openclash/vps-nodes.yaml` (runtime mirrored to
  `/etc/openclash/proxy_provider/vps-nodes.yaml`); initial placeholder
  `VPS-待填写` retained. `Main-Select`, `Airport-Select`, rules and DNS unchanged.
- `router/vps-provider-init.sh` one-time migration; `router/install.sh` installs it.
- Unit tests for the protocol-to-YAML mapping.
## 2.0.0 — safety, diagnostics and three-page control

- Three-page swipe control: overview, nodes, advanced.
- WebRTC/STUN, keyless IP reputation, and site probes.
- Subscription fetch/validation, usage display, router config upload.
- First-frame skeleton removed; card spacing and light/dark fixes.
- Notification check coalescing; mismatch is no longer shown as OK.
- Run mode cards with two-line labels.

## 1.4.0 — logs, theme and foreground alerts

- Logs split into ANR / request-runtime / crash; open a half-sheet with
  export-to-Download and copy.
- Runtime request logging and a main-thread ANR watchdog.
- Light / dark / follow-system theme, applied across screens.
- IP/DNS leak or mismatch now opens a foreground dialog with
  continue/block actions; high-priority notification remains for background.

## 1.3.0 — WebSocket speed, group sheets, settings and release

- Live speed from the Clash `/traffic` WebSocket, not 2s polling.
- Proxy groups open a half-screen node selector.
- Settings screen with version, update check, GitHub link and crash log.
- Repository public and first GitHub release.

## 1.2.8 — three-line notification

- Notification body is exactly three lines: down/up speed, IP, DNS.
- Collapsed form shows the speed line; expand for all three.

## 1.2.7 — skeleton only for first load

- Skeleton is opaque and only used before the first device-list load.
- Pull-to-refresh uses the refresh spinner, not a skeleton overlay.
- Returning to the list remains silent.

## 1.2.6 — authoritative mode display

- Control-screen status and highlight now use the control endpoint's
  `proxy_mode` (the persisted authority), not the Clash API's lagging mode.

## 1.2.5 — longer controller startup window

- Wait up to ~18s for the OpenClash controller after leaving direct mode;
  core ready and API ready are not the same instant.

## 1.2.4 — controller startup retry

- After leaving direct mode, the control screen waits/retries for the
  OpenClash controller instead of immediately reporting a connection error.
- Custom selectors and status-write guards from 1.2.3 are retained.

## 1.2.3 — custom selectors

- Replaced all native Spinners with custom TextView selectors and a dark
  bottom selection sheet; selected values are always visible.
- No programmatic status refresh triggers a setting write.

## 1.2.2 — status writes are read-only

- Programmatic status updates can no longer trigger `en_mode`, `china`,
  `dns_proxy`, sniffer or stream POSTs. This fixes the observed
  "DNS 代理 应用中…" immediately after opening a device.
- Each setting is compared against the last known status value before a
  user-originated write is allowed.

## 1.2.1 — skeleton and direct-mode test fixes

- Skeleton only on the device list's first load and explicit pull-to-refresh;
  returning from a device no longer flashes it.
- No skeleton in the control screen or direct mode.
- Direct off now falls back to `rule` if the saved proxy mode was itself
  `direct`; verified live: direct on in 1s, direct off in 5s.
- Direct mode uses CN DNS; normal restores the proxy DNS upstream.
- EDNS country names are compared with egress country.

## 1.2.0 — list refresh, skeletons and direct-mode fixes

- Pull-to-refresh on device list and control screen.
- Skeleton loading placeholders; controls remain hidden/disabled until data
  is actually loaded.
- Replaced the native overflow menu with a custom dark action sheet.
- Direct-mode probe recognizes the control endpoint even when OpenClash is
  stopped, so a direct device no longer shows "unreachable".
- Direct mode switches AdGuard upstream to CN DNS; normal mode restores the
  saved upstream.
- LAN device IP/MAC added to OpenClash access-control blacklist.
- Typography and hairline cleanup; removed midpoint separators.

## 1.1.2 — true direct mode

- Direct mode now stops OpenClash instead of only changing UCI proxy_mode,
  so the core cannot keep proxying. Exiting direct restores the saved mode.
- Direct mode removes any LeakGuard block before stopping the proxy.

## 1.1.1 — stability fixes

- Single-top control activity and notification intents prevent duplicate screens.
- One notification channel/id; removed the second silent/alert notification pair.
- Faster notification speed updates, preferring live controller counters.
- Device reachability retries; status is advisory and never blocks opening.
- Loading state hides unloaded mode/settings/LeakGuard values.
- Global direct-mode switch; direct mode is shown explicitly.
- LeakGuard marks China egress while a proxy is enabled as a proxy failure.
- Mode refresh no longer posts settings back to the router.

## 1.1.0 — device-list UI and safe add flow

- New launch screen: paired devices, status probe, last-connected time.
- Add/edit device requires a live controller + LeakGuard validation before save.
- Control screen is now entered from a device card; includes back navigation.
- Status bar / display-cutout / navigation-bar insets handled explicitly.
- Dark card UI with segmented mode controls and consistent design tokens.

## 1.0.0 — initial implementation

- Android controller for OpenClash / Mihomo external controller.
- Proxy group/node switching with explicit confirmation.
- Rule / Global / Direct mode and OpenClash quick settings.
- One-shot “test every selectable node” on app launch; display only, no
  automatic node switching.
- Optional foreground notification with up/down speed, state, and actions.
- LeakGuard router companion: periodic egress IP / DNS observation, LAN-wide
  nftables fail-closed, allow/block control, dry-run mode.
- Signed release build; unit tests for node filtering.

Not verified yet: device installation, router deployment, live nftables
blocking. These require manual verification against a live router.
