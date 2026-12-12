# Router companion deployment

The companion consists of:

- `/usr/sbin/leakguard` — periodic IP/DNS check, state machine, nftables block.
- `/etc/init.d/leakguard` — procd service (not started by the installer).
- `/etc/leakguard.conf` — interface/timing configuration.
- `/etc/leakguard.token` — random LAN control token (600).
- `<uhttpd-home>/cgi-bin/oc` — LAN-only control endpoint used by the app;
  the installer detects `/www` or `/www-control`.

## Install (writes files only)

From a checkout of this repository, copy the `router/` directory to the
router and run:

```sh
sh router/install.sh
```

This does **not** start the daemon and does **not** touch nftables.

Read the token on the router (do not paste it into a public issue):

```sh
cat /etc/leakguard.token
```

Enter the same token in the Android app under "LeakGuard Token".

## Dry run first

Set `DRY_RUN=1` in `/etc/leakguard.conf`, then start manually:

```sh
/usr/sbin/leakguard check
cat /tmp/leakguard/status.json
```

Expected: state JSON with egress IP, DNS observation, and `blocked:false`;
no `inet leakguard` nft table. Do not run this without the user's confirmation.

## Live mode (separate approval required)

After reviewing the dry-run evidence and with explicit approval:

1. Set `DRY_RUN=0`.
2. `/etc/init.d/leakguard start`.
3. Verify `/tmp/leakguard/status.json` and the nft table state.
4. Force a mismatch in a controlled test; verify the grace timer and block.

## Rollback

```sh
/etc/init.d/leakguard stop
nft delete table inet leakguard 2>/dev/null || true
```

The app's "继续使用" calls `/usr/sbin/leakguard allow`, which removes the
nft table for the configured grace window and records the reason in the
status JSON.

## Safety notes

- Blocking is `forward` only; router input/SSH/control remains reachable.
- `LAN_IF=br-lan`, `WAN_IF=eth1` by default; verify before live mode.
- The daemon's DNS check is a heuristic (resolver egress + EDNS); it is not
  a guarantee of leak-free operation.
- Never expose `/www-control` or the controller API to the WAN.
