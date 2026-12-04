# Architecture

```
Android app (Java)
  MainActivity
    - ClashClient: controller API (/configs, /proxies, /connections, delay)
    - ControlClient: router control endpoint (mode + quick settings + LeakGuard)
    - NodeScanner: one-shot latency scan, display only
  LinkService (specialUse foreground service)
    - polls controller /connections for speed
    - polls LeakGuard status for IP/DNS/state
    - status notification + high-priority alert notification
  NotificationActionReceiver
    - allow / block / re-check actions

OpenWrt companion
  /usr/sbin/leakguard
    - periodic egress IP and DNS observation
    - state machine: OK / LEAK / ALLOWED / BLOCKED
    - nftables table inet leakguard (forward drop)
  /www-control/cgi-bin/oc
    - LAN-only token endpoint used by the app
```

The Android app is a controller/monitor. Fail-closed is enforced on the
router, so killing the app does not remove the block.

## Boundaries

- No VPN service is created by the app.
- The DNS check is observational and uses public oracles; it is not a
  cryptographic proof of leak-free operation.
- The control endpoint uses cleartext HTTP on the LAN with a random token.
  It must not be exposed to the WAN.
