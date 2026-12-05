# OpenClash Link 2.0.0 Beta 2

## Fixes since Beta 1

- TUN switch endpoint restored and verified end-to-end from the app: `utun`
  appears, `tun_up=true`, gVisor stack.
- The TUN confirmation now shows a live 55-second rollback countdown.
- Direct on/off returns immediately; OpenClash work runs in the background.
- WebRTC and STUN probes verified to detect a real CN leak while the proxy
  egress is HK.
- Basic status no longer claims OK when WebRTC/STUN are untested.
- Fixed Android crash when tapping 检测 (TextView/Button cast).
- Profiles/Settings/Subscription use fixed safe-area top bars and SVG back icons.
- Light-theme profile menu text is readable.
- Added clear all logs and clear app cache.
- Standardized 16dp cards / 12dp controls, 0.5dp hairlines.
- Site probes have a 15-second UI fallback.

## Known limitations

- WebRTC/IP purity checks are validated on the Android test device, not every phone.
- TUN is experimental; first switch restarts OpenClash and briefly interrupts
  the LAN. Watch for the countdown and automatic rollback.

## Verification

- Signed APK; build and unit tests pass.
- TUN via App: utun + tun.enable true.
- Full detection: HK exit, WebRTC/STUN leak CN detected.
- Light settings/menu and sticky headers on Android test device.
