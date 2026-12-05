# Changelog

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
