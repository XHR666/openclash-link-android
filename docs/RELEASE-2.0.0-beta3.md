# OpenClash Link 2.0.0 Beta 3

## Verified in this round

- Real subscription read in the app: 36 KB YAML, usage 8.22 GB / 200 GB,
  expiry 2026-12-25, update button changes to “更新订阅”.
- TUN from the app: live 55-second countdown, `utun` created, `tun_up=true`.
- Full diagnostics: HK exit, WebRTC/STUN CN leak detected, 11 IP reputation
  sources.
- Settings: clear all logs and clear cache work.
- Profiles/Settings/Subscription fixed safe-area headers; SVG back/more icons;
  light menu contrast; standardized corners.

## Still beta because

- Notification action repeated tapping and background overlay were not fully
  manually exercised.
- Subscription save from the app was not clicked end-to-end (router upload was
  verified independently with the real subscription).
