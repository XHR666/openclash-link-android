# OpenClash Link 1.3.0

Android 16 controller for OpenClash/Mihomo with a router-side LeakGuard.

## Highlights

- Live down/up speed from the Clash `/traffic` WebSocket; notification
  updates without waiting for a 2-second poll.
- Proxy groups open a half-screen node selector with latency and current node.
- Settings screen: version, GitHub update check, crash log, repository link.
- Three-line notification: down/up, IP, DNS.
- One notification channel/id; duplicate activity/notification fixes.
- True direct mode (stops OpenClash, restores saved mode). CN DNS while direct,
  proxy DNS after exit.
- LeakGuard router companion: egress/DNS consistency, China-egress proxy
  failure detection, whole-LAN nftables fail-closed, watchdog rollback.

## Verified

- Signed APK; unit tests and lint pass.
- Android test device device tests: add-device validation, selectors, global/rule,
  direct on/off, one notification, repeated back, pull-to-refresh.
- Live fail-closed test: nft table created, WAN timed out, allow restored WAN;
  watchdog auto-recovery. Current router state was restored to OK.

## Notes

- The Android app is an independent native app inspired by public MIT projects;
  it does not include Proxly source.
- LeakGuard is our own shell/nftables/AdGuard integration, not a third-party
  plugin.
- Install the router companion from `router/`; keep the control endpoint on the
  LAN only.
