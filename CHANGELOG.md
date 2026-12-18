# Changelog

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
blocking. These require the user's explicit test approval.
