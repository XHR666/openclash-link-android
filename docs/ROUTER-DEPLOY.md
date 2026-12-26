# Router Companion Deployment (v2)

The OpenWrt companion consists of:

- `/usr/lib/oclink/oc-json.sh` — JSON helpers, error schema, secret/URL masking.
- `/usr/lib/oclink/oc-openwrt.sh` — Style B OpenWrt monitoring & guarded writes.
- `/usr/sbin/oc-mode-manager` — 4-way mode switcher (`awg` / `hy2` / `airport` / `direct`)
  with `flock`, atomic config snapshot, read-back verification, and fail-closed disconnect
  (`blocked_awaiting_rollback`) awaiting explicit rollback confirmation on failure.
- `/usr/sbin/oc-awg-manager` — Multi-profile Kernel AmneziaWG VPS manager (`/etc/awg/profiles/`).
- `/usr/sbin/oc-airport-manager` — Multi-source Airport subscription manager (`/etc/openclash/airports/`).
- `/usr/sbin/leakguard` & `/etc/init.d/leakguard` — All-mode read-only health check & alert daemon
  (`AUTO_BLOCK=0` by default; configurable `CHECK_INTERVAL` & `AUTO_CHECK`).
- `/www-oclink/cgi-bin/oc` — Dedicated LAN-only `uhttpd.oclink` CGI endpoint on `<lan-ip>:8081`
  (leaves `:80` LuCI completely untouched).
- `/etc/leakguard.conf` — Interface, timing, and safety configuration.
- `/etc/leakguard.token` — Random LAN Bearer token (`chmod 600`).

## Prerequisites

| Dependency | Required? | Purpose | Install on OpenWrt (`opkg` / `apk`) |
|---|---|---|---|
| `uhttpd`, `curl`, `jsonfilter`, `nftables`, `flock` | **Required** | LAN-only `:8081` API, JSON parsing, firewall/guard rules, atomic switch locks | `opkg install uhttpd curl jsonfilter nftables flock` (or `apk add ...`) |
| `bind-dig` | Recommended | Accurate DNS resolver TXT leak probe (`nslookup` used as fallback) | `opkg install bind-dig` / `apk add bind-dig` |
| `amneziawg-tools` + `kmod-amneziawg` | Optional (for Kernel AWG) | Pure L3 Kernel AmneziaWG tunnel (`awgtest`) | Install from OpenWrt / `awg-openwrt` feed matching your kernel |
| `luci-app-openclash` + Mihomo core | Optional (for Hy2 / Airport) | OpenClash external controller (`:9090`), VPS & airport node switching | Install OpenClash + Mihomo core |
| `openssl-util` | Optional | AES-CBC encrypted airport subscriptions | `opkg install openssl-util` / `apk add openssl-util` |
| `/usr/local/bin/speederv2`, `/usr/local/bin/udp2raw` | Optional | AWG anti-loss FEC / FakeTCP transport layer | Place matching arch binaries in `/usr/local/bin` (`chmod +x`) |

## Install

### Option A: Online install (directly on OpenWrt SSH)

```sh
rm -rf /tmp/oclink && mkdir -p /tmp/oclink && \
  wget -qO- https://codeload.github.com/XHR666/openclash-link-android/tar.gz/refs/heads/master | \
  tar -xz -C /tmp/oclink && sh /tmp/oclink/*/router/install.sh
```

### Option B: Offline install from a computer (no GitHub needed on router)

Stream `router/` to the router (works even on OpenWrt dropbear without SFTP) and run `install.sh`:

```sh
tar -C router -czf - . | ssh root@<router-lan-ip> 'mkdir -p /tmp/oclink && tar -C /tmp/oclink -xzf - && sh /tmp/oclink/install.sh'
```

`install.sh` verifies required commands, creates `/etc/leakguard.token`, enables & starts `leakguard` in read-only mode (`AUTO_BLOCK=0`), and binds `uhttpd.oclink` strictly to `<lan-ip>:8081` and `127.0.0.1:8081`.

Verify the LAN-only listener and read the Bearer token (never commit or share it):

```sh
cat /etc/leakguard.token
ss -tlnp | grep 8081
```

## OpenClash Configuration Contract (Required for Hy2 / Airport Modes)

If you use **Pure Hy2** or **Airport** modes via OpenClash:

1. **Allow LAN access to the Mihomo external controller** in LuCI → Services → OpenClash → Global Settings → External Control (or in your YAML):
   ```yaml
   external-controller: 0.0.0.0:9090
   secret: "<your-openclash-secret>"
   ```
2. **Required proxy-group names**: `oc-mode-manager`, `oc-airport-manager`, and `vps-provider-init` coordinate around three selector groups: `Main-Select`, `VPS-Select`, and `Airport-Select`. Minimal starter YAML (`/etc/openclash/config/config.yaml`):
   ```yaml
   port: 7890
   socks-port: 7891
   mixed-port: 7893
   allow-lan: true
   mode: rule
   external-controller: 0.0.0.0:9090
   secret: "change-me"
   proxy-providers:
     vps-provider:
       type: file
       path: /etc/openclash/vps-nodes.yaml
   proxies:
     - name: Placeholder-Airport
       type: socks5
       server: 127.0.0.1
       port: 1080
   proxy-groups:
     - name: Main-Select
       type: select
       proxies: [VPS-Select, Airport-Select, DIRECT]
     - name: VPS-Select
       type: select
       use: [vps-provider]
     - name: Airport-Select
       type: select
       proxies: [Placeholder-Airport]
   rules:
     - MATCH,Main-Select
   ```
3. **One-time migration for existing OpenClash configs**: if your YAML already has a `VPS-Select` group without `vps-provider`, run:
   ```sh
   /usr/sbin/vps-provider-init
   ```
   This backs up your YAML, injects `proxy-providers.vps-provider`, validates with `clash_meta -t`, restarts OpenClash, and rolls back automatically on failure.

## Kernel AWG & Optional FEC / FakeTCP Setup

- **Quick add from Android app**: Open *Channels → Self-hosted VPS → Add AWG*, copy your VPS client `.conf` to the clipboard, and tap **Paste `.conf` Auto-Parse**. Save writes `/etc/awg/profiles/<id>.conf` (`chmod 600`).
- **Optional anti-loss transport (UDPspeeder FEC / udp2raw FakeTCP)**:
  1. Place matching-architecture `speederv2` (and optionally `udp2raw`) in `/usr/local/bin/` on OpenWrt and run matching server instances on your VPS.
  2. In the app (*Channels → AWG Anti-Loss Transport → Configure*), enter your FEC endpoint (`host:port`), FakeTCP endpoint (`IP:port` — IP literal required for nft RST-drop), and shared key (`chmod 600` in `/etc/awg/transport.key`).
  3. Recommended MTU: `1280` (conservative) or `1380` (for full QUIC/HTTP3 compatibility when underlying WAN MTU allows).

## Mode-Switch Failure Semantics (Fail-Closed + Rollback Prompt)

When switching between `awg`, `hy2`, `airport`, and `direct`, `oc-mode-manager` takes an atomic snapshot before mutating UCI/services. If verification (handshake, API, or egress probe) fails:

1. `oc-mode-manager` triggers `leakguard switch_block`, blocking non-`allow_ips` LAN forwarding and router port-53 output so traffic cannot leak over bare ISP WAN.
2. The task enters `blocked_awaiting_rollback`, and the Android app prompts you to either **Rollback to Previous Mode** (restores snapshot and clears the temporary block) or **Keep Disconnected**.
3. Router management ports (`:8081`, LuCI `:80`, SSH) and devices in `/etc/leakguard/allow_ips` remain reachable throughout.

## Health Check & Read-Only Default

By default `/etc/leakguard.conf` ships with:

```sh
DRY_RUN=0
AUTO_BLOCK=0
AUTO_CHECK=1
CHECK_INTERVAL=30
```

Run an immediate check:

```sh
/usr/sbin/leakguard check
cat /tmp/leakguard/status.json
```

Expected: `read_only: true`, `auto_block: false`, `blocked: false`, and **no** `inet leakguard`
nftables table. Blocking only happens if an operator confirms a manual block with
2-step confirmation (`action=block&confirm=1`), a mode-switch fails verification (fail-closed until rollback/allow), or `AUTO_BLOCK=1` is intentionally enabled.

## Rollback / Uninstall Safety

```sh
/etc/init.d/leakguard stop
nft delete table inet leakguard 2>/dev/null || true
```

To restore the previous proxy mode after any mode switch:

```sh
/usr/sbin/oc-mode-manager rollback
```

## Safety Notes

- All API calls should pass `Authorization: Bearer <token>` (avoid tokens in URLs/logs).
- Manual block rules and failed-switch fail-closed blocks apply only to `forward` traffic
  (`br-lan -> wan / awgtest / utun`, respecting `allow_ips`); router `input`
  (SSH, LuCI `:80`, control API `:8081`) always remains reachable so you can roll back or unblock.
- Never bind `uhttpd.oclink` to `0.0.0.0` or expose `:8081` / `:9090` to WAN.
- See [`docs/CONTROL-API.md`](CONTROL-API.md) for the complete endpoint specification.

## IPv6 & VPS Unbound DNS Tuning

- Router scripts accept bracketed IPv6 endpoints (`[2001:db8::1]:4099`) in `setup_u2r_nft()`
  (`ip6 daddr` RST drop) and `oc-awg-manager` validation, and the Android gateway detector
  handles both IPv4 and IPv6 default gateways.
- On the VPS side, if your VPS has **IPv6 disabled** on the egress NIC, set `do-ip6: no` in
  `/etc/unbound/unbound.conf.d/*.conf` (if your VPS **does** have working IPv6, keep `do-ip6: yes`).
- To avoid intermittent `10.0.0.1#53: timed out` errors, enable `prefetch: yes`,
  `serve-expired: yes`, `num-threads: 2`, `so-rcvbuf: 4m`, `msg-cache-size: 64m`,
  `rrset-cache-size: 128m`, and (optionally) DoT upstream forwarding to `1.1.1.1@853` / `8.8.8.8@853`.
- In Kernel AWG / Direct mode, `oc-mode-manager` sets `dnsmasq` `cachesize='1500'` for fast local
  DNS caching, and switches `cachesize='0'` automatically in OpenClash Fake-IP mode.
