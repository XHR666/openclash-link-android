# OpenClash Link 2.0.0 Beta 1

This is a public beta for the router/UI overhaul. Keep a direct-mode or SSH
recovery path available when trying TUN.

## New

- Three-page swipe control: overview, nodes, advanced.
- First-frame skeleton removed.
- OpenClash-style run mode cards with two-line labels.
- Run mode backend forces config generation, uses gVisor for TUN, and rolls
  back automatically if utun is not created within 55 seconds.
- Subscription fetch, YAML validation, usage/expiry display, and upload to the
  router's OpenClash config with a rollback copy.
- WebRTC ICE, STUN, keyless IP reputation and multi-site probes in the Android
  app.
- Log split into ANR / runtime-request / crash, with half-sheet view, copy and
  Download export.
- Light / dark / follow-system theme; foreground alert and system overlay
  support; progress notice bar.
- Mismatch now shows MISMATCH immediately instead of OK; notification checks
  are coalesced and show a checking state.

## Verified

- Signed APK; build and unit tests pass.
- TUN backend: `utun` created, `tun.enable=true`, gVisor stack, then restored.
- Real subscription: 41 KB YAML, usage headers, upload/recovery verified.
- Three-page UI and swipe on Android test device; direct page and theme checked.

## Known limitations

- WebRTC/IP purity checks have not been validated on the exact phone/leak
  network where the leak was reported.
- TUN/混合 mode is experimental; the first switch restarts OpenClash and may
  briefly interrupt the LAN.
- The subscription form's on-device end-to-end save was not exercised with the
  real URL in this build.
