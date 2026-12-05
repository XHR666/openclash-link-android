# OpenClash Link 2.0.0

## Highlights

- Three-page swipe control: Overview / Nodes / Advanced.
- OpenClash-style run modes with two-line labels (Enhanced, TUN, Mixed) and a
  55-second live rollback countdown; TUN uses gVisor and automatically rebuilds
  the config.
- Subscription read/update with usage, expiry and source display; YAML
  validation and upload to OpenClash with a rollback copy.
- IP/DNS consistency, WebRTC/STUN leak checks, keyless IP reputation sources,
  and GitHub/Google/YouTube/HuggingFace probes.
- Single notification with live speed, coalesced checks, checking label and
  direct-mode labels; foreground dialog and system overlay over other apps.
- ANR/runtime/crash logs with copy and Download export; clear logs/cache.
- Light/dark/system themes, fixed safe-area headers, SVG icons and standardized
  corners.
- No first-frame skeleton.

## Verified

- Signed APK; unit tests and build pass.
- TUN from the app: utun created, tun_up=true.
- App subscription write: real 36 KB YAML, loaded config switched, service
  recovered to the original config after the test.
- Real WebRTC/STUN leak detected against a HK proxy egress.
- Alert overlay rendered above the Android launcher.
- Notification is one instance; direct mode no longer shows bare IP/DNS dashes.
- Light theme menu, settings, log clearing and sticky headers checked on Android test device.

## Notes

- TUN/mixed restarts OpenClash and may briefly interrupt the LAN. The app shows
  a 55-second rollback countdown.
- WebRTC detection reports a leak but cannot stop a phone's cellular/dual-channel
  traffic; disable mobile data or dual-channel acceleration to prevent it.
- The app is an independent native implementation, not a Proxly fork.
