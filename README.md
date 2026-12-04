# OpenClash Link

Android controller and leak guard for a self-hosted OpenClash / Mihomo router.

OpenClash Link is an independent MIT-licensed project. It is not affiliated
with OpenClash, Mihomo, Proxly, or any proxy provider.

## What it does

- Launch screen lists paired routers; tap a card to open its control screen.
- Adding a device validates both controller and LeakGuard endpoints before
  saving; incomplete or unreachable profiles are rejected.

- Connects to the OpenClash / Mihomo external controller over LAN.
- Switches proxy groups and nodes; shows the selected node.
- Rule / Global / Direct mode, plus OpenClash quick settings:
  run mode, China bypass, sniffer, DNS proxy, streaming unlock.
- On app launch, tests every selectable node once and displays latency.
  **The scanner never changes the selected node.**
- Optional foreground notification with up/down speed, state, and actions.
- A persistent **global direct mode** switch for configuring the router
  without any proxy.
- LeakGuard: the router-side companion checks egress IP vs DNS resolver,
  and can block **all LAN-to-WAN forwarding** until the user allows traffic
  again. While a proxy mode is enabled, a China egress is treated as a
  proxy failure rather than a healthy match.

## Requirements

- Android 16 (API 36) phone/tablet; the app targets API 35 and works on
  Android 8+ in principle, but only Android 16 is the tested target.
- OpenClash / Mihomo controller reachable on the LAN, usually
  `http://192.168.1.1:9090`.
- For quick settings and fail-closed: the router-side companion in
  `router/` installed on OpenWrt, plus its token.

## Build

```sh
# Ensure ANDROID_HOME and JDK 17 are on PATH
gradle :app:testDebugUnitTest
gradle :app:assembleDebug
gradle :app:assembleRelease
```

Release signing reads an untracked `key.properties`; the keystore is never
committed. The generated APK is under `app/build/outputs/apk/`.

## Router companion

See `docs/ROUTER-DEPLOY.md`. The installer only writes files and enables the
service; it does **not** start the daemon or change nftables. Live blocking
is a separate, explicitly approved step.

## Security / boundaries

- Controller and LeakGuard tokens are never stored in this repository.
- The app allows cleartext HTTP because it is intended for a private LAN.
- Do not expose the controller or control endpoint to the public Internet.
- The DNS consistency check is a heuristic. A single oracle can disagree
  with another oracle; the app must show the evidence rather than claim
  absolute leak-free operation.

## License

MIT. See `LICENSE`.
