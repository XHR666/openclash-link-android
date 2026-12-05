# OpenClash Link 2.0.0 Beta 6

- Overlay add/remove now runs on the main thread.
- Added “测试悬浮提醒” in Settings; verified the overlay renders above the launcher.
- Preview overlay only has Close, not allow/block.
- Direct-mode notification uses “直连（未代理）” labels.
- Subscription app write verified and original config restored.
- TUN 55s countdown, utun, full WebRTC/STUN/IP checks verified.

Known: the real alert overlay trigger in the background still needs one clean
manual regression; the overlay rendering itself is verified.
