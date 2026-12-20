# Router Companion Deployment (v2)

The OpenWrt companion consists of:

- `/usr/lib/oclink/oc-json.sh` — JSON helpers, error schema, secret/URL masking.
- `/usr/lib/oclink/oc-openwrt.sh` — Style B OpenWrt monitoring & guarded writes.
- `/usr/sbin/oc-mode-manager` — 4-way mode switcher (`awg` / `hy2` / `airport` / `direct`)
  with `flock`, atomic config snapshot, read-back verification, and auto-rollback.
- `/usr/sbin/oc-awg-manager` — Multi-profile Kernel AmneziaWG VPS manager (`/etc/awg/profiles/`).
- `/usr/sbin/oc-airport-manager` — Multi-source Airport subscription manager (`/etc/openclash/airports/`).
- `/usr/sbin/leakguard` & `/etc/init.d/leakguard` — All-mode read-only health check & alert daemon
  (`AUTO_BLOCK=0` by default; configurable `CHECK_INTERVAL` & `AUTO_CHECK`).
- `/www-oclink/cgi-bin/oc` — Dedicated LAN-only `uhttpd.oclink` CGI endpoint on `<lan-ip>:8081`
  (leaves `:80` LuCI completely untouched).
- `/etc/leakguard.conf` — Interface, timing, and safety configuration.
- `/etc/leakguard.token` — Random LAN Bearer token (`chmod 600`).

## Install

Stream `router/` to the router (works even on OpenWrt dropbear without SFTP) and run `install.sh`:

```sh
tar -C router -czf - . | ssh root@<router-lan-ip> 'mkdir -p /tmp/oclink && tar -C /tmp/oclink -xzf - && sh /tmp/oclink/install.sh'
```

Verify the LAN-only listener and read the Bearer token (never commit or share it):

```sh
cat /etc/leakguard.token
ss -tlnp | grep 8081
```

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
nftables table. Blocking only happens if the explicitly triggers a manual block with
2-step confirmation (`action=block&confirm=1`), or explicitly enables `AUTO_BLOCK=1`.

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
- Manual block rules apply only to `forward` traffic (`br-lan -> wan`); router `input`
  (SSH, LuCI `:80`, control API `:8081`) always remains reachable.
- Never bind `uhttpd.oclink` to `0.0.0.0` or expose `:8081` / `:9090` to WAN.
- See [`docs/CONTROL-API.md`](CONTROL-API.md) for the complete endpoint specification.
