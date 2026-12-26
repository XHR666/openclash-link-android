# OpenClash Link 2.0.1 Beta 2

- Added “切换当前配置” in the router config list (validated by switching a test
  copy and restoring the original config).
- Added a real “直连网络诊断” action. Verified on Android device:
  domestic target HTTP 200; overseas target timed out as expected.
- Fixed the bottom save button being clipped by the navigation area.
- Theme is now applied per Activity (not OEM UiModeManager) and system
  force-dark is disabled.
- Light status chip, button shadow removal, repeated-check cache, ACL and
  LeakGuard device lists remain.

Standalone LeakGuard: https://github.com/XHR666/leakguard-openwrt
