# Architecture

```
Android App (Kotlin + Jetpack Compose + Material 3 + legacy Java diagnostics/service)
  MainActivity (Compose root, Phone BottomBar / Tablet NavigationRail)
    ├── Style A — OpenClash Concise
    │     ├── Overview (4-way mode switcher, sparkline, read-only LeakGuard card)
    │     ├── Nodes (Clash :9090 groups/nodes, non-intrusive latency scan, read-back verify)
    │     ├── Channels (Multi-AWG VPS, OpenClash VPS Provider, Multi-Airport subs, Configs)
    │     └── Tools (ipleak.net, WebRTC/STUN, IP purity, multi-site, Router Ping, ACL/Guard)
    ├── Style B — OpenWrt Mobile Manager
    │     ├── Dashboard (CPU/Mem/Temp gauges, mounts, backups, guarded reboot)
    │     ├── Network (interfaces, DHCP/WiFi clients, guarded WiFi editor)
    │     ├── Routing / Firewall / DNS (read-only audit views)
    │     └── System (services, syslog, processes, opkg packages)
    ├── ProfilesScreen (AWG-compatible pairing & editing)
    └── SettingsScreen (LeakGuard interval/toggle, appearance, overlay, ANR/runtime/crash logs)
  RouterApiClient (Kotlin, Authorization: Bearer <token> -> :8081/cgi-bin/oc, :9090 Clash API)
  LinkService (foreground monitor notification + overlay alerts)
  NotificationActionReceiver (allow / check / routes Block to MainActivity 2-step confirm dialog)

OpenWrt Companion v2 (LAN-only uhttpd.oclink on <lan-ip>:8081, LuCI :80 untouched)
  /www-oclink/cgi-bin/oc (oc-control.cgi)
    ├── /usr/lib/oclink/oc-json.sh       (JSON escaping, error envelope, URL/secret masking)
    ├── /usr/lib/oclink/oc-openwrt.sh    (Style B: 13 read-only + 4 guarded write actions)
    ├── /usr/sbin/oc-mode-manager        (awg/hy2/airport/direct + flock + snapshot + rollback)
    ├── /usr/sbin/oc-awg-manager         (multi-profile Kernel AWG VPS, no PrivateKey readback)
    ├── /usr/sbin/oc-airport-manager     (multi-source Airport subs, masked URLs, clash -t check)
    └── /usr/sbin/leakguard              (read-only default AUTO_BLOCK=0, all-mode health check,
                                          explicit 2-step manual nft forward drop)
```

## Boundaries

- No Android `VpnService` is created; all routing happens on the OpenWrt router.
- LeakGuard defaults to **read-only health checking and alerting** (`AUTO_BLOCK=0`).
  Blocking (`inet leakguard` forward drop) only activates when explicitly confirmed by the
  user (`confirm=1`) or when `AUTO_BLOCK=1` is manually configured.
- The DNS consistency check is observational (public oracles), not cryptographic proof.
- The control endpoint (`:8081`) and Clash controller (`:9090`) are **LAN-only HTTP**
  protected by a random Bearer token and must never be exposed to WAN.
