# OpenClash Link 2.0.1 Beta 1

## Fixes

- Theme selection no longer depends on OEM UiModeManager; Activity-level
  configuration + forceDarkAllowed=false fixes OEM dark-mode inversion.
- Light theme status chip gets a light background and readable text.
- Rounded Button shadows/insets no longer clip the left/right/bottom edges.
- Repeated checks keep the last known IP/DNS instead of replacing them with
  dashes when LeakGuard is temporarily unavailable.
- Subscription screen now lists every YAML config on the router, not only the
  single URL saved in the current profile.
- Added OpenClash device ACL (blacklist/whitelist) and LeakGuard device
  allow/block lists, both selectable from DHCP leases.
- Direct mode explains that overseas targets are not proxied; whoer/QUIC
  failures are network-side, while domestic sites remain reachable.

## Standalone LeakGuard

https://github.com/XHR666/leakguard-openwrt

No AdGuard Home, no Android app; OpenClash-only dependency, DRY_RUN=1 default.

## Verification

- Android device: theme light/dark/system, status chip, subscription list, ACL and
  LeakGuard list screens.
- ACL set verified via API without clearing existing lists.
- LeakGuard allow list save verified through the app.
- Direct-mode whoer timeout vs Baidu 200 tested on the router.
