# OpenClash Link 2.0.0 Beta 7

- Overlay add/remove moved to the main thread.
- Settings “测试悬浮提醒” verified rendering above the launcher.
- Preview overlay does not expose allow/block actions.
- Service scheduler now catches tick exceptions so one failure cannot stop all
  future leak checks.
- The real background alert trigger still needs a clean blocked-state
  regression; overlay rendering itself is verified.
