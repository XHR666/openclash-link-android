# OpenClash Link Router Control API (v2)

LAN-only HTTP/JSON control API exposed by the router companion at
`http://<router-lan-ip>:8081/cgi-bin/oc`.

- **Network boundary**: `uhttpd.oclink` binds ONLY to `<lan_ip>:8081` and
  `127.0.0.1:8081` (never `0.0.0.0` or WAN).
- **Authentication**:
  - Preferred: `Authorization: Bearer <token>` header (forwarded natively by OpenWrt `uhttpd`; never leaks into URL query logs). `X-OC-Token` is also accepted on proxies that pass custom headers.
  - Legacy fallback: `?t=<token>` query parameter (deprecated; avoid logging).
- **Unified error model**:
  ```json
  {
    "ok": false,
    "error": "Human-readable error",
    "code": "MACHINE_CODE",
    "stage": "auth|preflight|backup|applying|verify|rollback",
    "retryable": true,
    "rolled_back": false
  }
  ```

---

## 1. Status & Mode Switching

| Action | Method | Params / Body | Description |
|---|---|---|---|
| `status` | GET | — | Unified status (`api_version: 2`, active `mode`, `awg_up`, `openclash_up`, OpenClash settings, LeakGuard health fields). Works in all modes including Kernel AWG. |
| `mode_get` | GET | — | Authoritative real-time state from `oc-mode-manager`: `companion_version`, `mode` (`awg` / `hy2` / `airport` / `direct`), AWG handshake age, endpoint & transport (`awg_transport`, `awg_fec_running`, `awg_udp2raw_running`), OpenClash `Main-Select`/`VPS-Select`/`Airport-Select`, `dns_hijack_active`, `can_rollback`, embedded `leakguard` status (including `dns_probe_ok`). |
| `mode_set` | GET/POST | `mode=awg\|hy2\|airport\|direct`, optional `run_mode=enhanced\|tun\|mixed`, optional `node=<name>` | Acquires lock, snapshots configs, spawns background switch worker with real read-back verification. On verification failure, engages fail-closed disconnect (`leakguard switch_block`) and sets task state to `blocked_awaiting_rollback` awaiting user rollback confirmation. Returns `task_id`. |
| `mode_task` | GET | — | Polls current/last mode-switch task: `task_id`, `from`, `to`, `state` (`idle` / `running` / `succeeded` / `blocked_awaiting_rollback` / `rolling_back` / `rolled_back` / `failed`), `stage`, `progress` (0–100), `message`, `error`, `rolled_back`. |
| `mode_rollback` | GET/POST | — | Explicitly restores the pre-switch mode snapshot, clears temporary `switch_block` (preserving any pre-existing manual block), and verifies. |
| `dns_hijack_on` | POST | `confirm=1` **(required)** | Installs `OCLink-LAN-DNS-Redirect` fw4 redirect rule for LAN TCP/UDP port 53 and reloads firewall. Rejected with `CONFIRM_REQUIRED` if `confirm=1` is absent. |

---

## 2. LeakGuard (Read-only by default, Manual Block Only)

| Action | Method | Params | Description |
|---|---|---|---|
| `check` | GET | — | Runs one live health check (egress IP/country + DNS resolver + `dns_probe_ok` + AWG handshake if in AWG mode) and returns fresh status. |
| `lg_config_get` | GET | — | Reads `check_interval` (5–3600 s), `auto_check`, `auto_block` (default `false`), `dry_run`, `grace_seconds` (0–3600 s), `allow_seconds` (30–86400 s). |
| `lg_config_set` | GET/POST | `check_interval=<5..3600>`, `auto_check=0\|1`, `auto_block=0\|1`, `grace_seconds=<0..3600>`, `allow_seconds=<30..86400>` | Updates `/etc/leakguard.conf` and restarts the running `leakguard` daemon when interval/toggle changes so shortened intervals apply immediately. |
| `block` | GET/POST | `confirm=1` **(required)** | Explicitly activates manual LAN forward drop (`nft` table `inet leakguard`). Rejected with `CONFIRM_REQUIRED` if `confirm=1` is absent. |
| `allow` | GET/POST | — | Clears manual block and removes `inet leakguard` forward drop. |
| `lg_get` / `lg_set` | GET | `allow_ips=...&block_ips=...` | Per-device allow/block IP lists + DHCP leases. |

---

## 3. Multi-VPS Management (Kernel AWG + OpenClash Provider)

| Action | Method | Params / Body | Description |
|---|---|---|---|
| `awg_profile_list` | GET | — | Lists Kernel AWG VPS profiles (`id`, `label`, `endpoint`, `public_key`, `address`, `dns`, `mtu`, `active`). **PrivateKey is never returned.** |
| `awg_profile_save` | POST | JSON `{id, label, endpoint, public_key, private_key, address, dns, mtu, jc, jmin, jmax, s1..s4, h1..h4, keepalive}` | Creates/updates a Kernel AWG profile (`chmod 600`). |
| `awg_profile_select` | GET/POST | `id=<id>` | Switches active Kernel AWG profile, restarts `awg-router`, verifies fresh handshake, rolls back automatically if handshake fails. |
| `awg_profile_delete` | GET/POST | `id=<id>` | Deletes a non-active Kernel AWG profile. |
| `awg_transport_get` | GET | — | Returns active AWG transport (`direct` / `fec` / `fec_faketcp`), binary availability (`fec_available`, `faketcp_available`), helper liveness (`fec_running`, `udp2raw_running`), configured endpoints/FEC params, and `has_key` (never returns shared key). |
| `awg_transport_set` | POST | `mode=direct\|fec\|fec_faketcp`, optional JSON `{fec_server, raw_server, fec_mode, fec_param, fec_timeout, key}` | Persists `/etc/awg/transport.conf` & `/etc/awg/transport.key` (`0600`), restarts `awg-router`, verifies fresh handshake & helper liveness, and rolls back on failure. |
| `oc-awg-watchdog` *(cron)* | CLI | `check\|status\|log` | Lightweight 1-minute cron watchdog for Kernel AWG mode: verifies upstream WAN is alive before intervening, requires 3 consecutive stale/unreachable failures, records pre-recovery conntrack/transfer packet-delta evidence to `/tmp/awg-watchdog/watchdog.log`, tries Stage 1 (`awg set <if> listen-port 0`), and falls back to Stage 2 (`/etc/init.d/awg-router restart`) with cooldown & backoff. |
| `vps_get` / `vps_status` | GET | — | Reads OpenClash `vps-nodes.yaml` + `VPS-Select` state (gracefully parses YAML when in AWG mode). |
| `vps_validate` | POST | YAML body | Validates provider YAML via `clash_meta -t` without touching router state. |
| `vps_save` | POST | YAML body | Backs up, validates with `clash_meta -t`, writes provider (`chmod 600`), restarts & verifies if OpenClash is running (auto-rolls back on failure). |
| `vps_rollback` | POST | — | Restores previous `vps-nodes.yaml.bak`. |

---

## 4. Multi-Source Airport / Subscription Management

| Action | Method | Params / Body | Description |
|---|---|---|---|
| `airport_list` | GET | — | Lists all airport subscription sources with masked URLs (`url_masked`), `ua` (default `ClashMeta/1.19.33; mihomo/1.19.33`), `update_interval` (default `86400` s / `1d`, `0` = manual), `node_count`, `last_updated`, `last_error`, `userinfo`, `enabled`, `has_aes_key`, `has_age_key` (**raw URLs and AES/AGE keys are never returned**), plus `builtin_node_count`. |
| `airport_save` | POST | JSON `{id?, name, url?, ua?, update_interval?, enabled?, aes_key?, age_key?, clear_aes_key?, clear_age_key?}` | Adds or updates an airport subscription source (`chmod 600`) and syncs root crontab for scheduled auto-updates. When editing an existing source, leaving `url`, `aes_key`, or `age_key` blank preserves the stored secret unless cleared explicitly. |
| `airport_update` | GET/POST | `id=<id>` | Fetches subscription (`--proto =http,https`), auto-decrypts AGE (via native Mihomo `clash age decrypt` + `X-Age-Public-Key` header) or AES-CBC (via `openssl` when installed), extracts `proxies:`, validates with `clash_meta -t`, saves provider, updates `Airport-Select` preserving `VPS-Select`/rules/DNS, rolls back on failure. |
| `airport_toggle` | GET/POST | `id=<id>&enabled=0\|1` | Enables or disables an airport source and rebuilds provider wiring. |
| `airport_delete` | GET/POST | `id=<id>` | Removes an airport source and its provider file. |
| `airport_select` | GET/POST | `node=<name>` | Selects node in `Airport-Select` and reads back to confirm. |

---

## 5. Style B: OpenWrt Mobile Management APIs

### Read-only
- `router_overview` — Hostname, model, ImmortalWrt/OpenWrt version, kernel, uptime, load avg, CPU %, temperature, RAM breakdown, `/`/`/overlay`/`/mnt/data` storage, LAN/WAN IP, client count.
- `router_interfaces` — All interfaces with operstate, MTU, MAC, IPv4/IPv6, RX/TX bytes & packets.
- `router_clients` — Merged DHCP leases + neighbor state + WiFi band/signal/bitrate.
- `router_wifi` — 2.4G / 5G radio status, SSID, channel, encryption, enabled, connected client count (password masked).
- `router_routing` — Policy rules (`ip rule`), `main` table, `table 200`.
- `router_firewall` — Defaults, zones, rules, active nftables tables.
- `router_dns` — Upstream DNS servers, `noresolv`, `fw_dns_hijack` real fw4 verification, `filter_aaaa`, cache size.
- `router_services` — Enabled & running states of key services.
- `router_logs` — `logread -l <lines>` with optional `filter` (auto-redacts tokens/keys/passwords).
- `router_processes` — Top processes (secrets and URL paths redacted).
- `router_packages` — Installed package count & filtered list.
- `router_backups` — Backups stored in `/mnt/data/backups/` (persistent fallback: `/etc/oclink-backups/`).
- `router_speedtest` — Bounded ICMP latency/loss probe (`target=<host>`).
- `router_kernel_get` — Live snapshot of firewall offloading/FullCone/DNS hijack, sysctl TCP CC & conntrack, kernel AWG module/MTU/obfuscation params (no PrivateKey), Mihomo core version/switches/ports/geo files, and dnsmasq config (`filter_aaaa`, `rebind_protection`, `cachesize`, `min_cache_ttl`, `ednspacket_max`).

### Guarded Write Operations (require explicit `confirm`)
- `router_kernel_set` (`confirm=1`, POST JSON) — Guarded updates for firewall offloading/FullCone/DNS hijack, sysctl TCP CC & `nf_conntrack_max` (persisted in `/etc/sysctl.d/99-oclink.conf`), live AWG MTU, OpenClash core switches, and dnsmasq (`filter_aaaa`, `rebind_protection`, `cachesize`, `min_cache_ttl`); returns fresh read-back.
- `router_service_action` (`service`, `op`, `confirm=1`) — Strict allowlist (`awg-router`, `openclash`, `leakguard`, `dnsmasq`, `firewall`).
- `router_wifi_set` (`confirm=1`, POST JSON `{section, enabled?, ssid?, password?}`) — Validates password ≥8 chars, uses `wifi reload` only (never `network restart`).
- `router_backup_create` — Creates timestamped `chmod 600` backup in `/mnt/data/backups/` (or `/etc/oclink-backups/`) including `/etc/openclash/airports` and returns MD5/size.
- `router_reboot` (`confirm=REBOOT`) — Schedules delayed reboot after returning confirmation JSON.
