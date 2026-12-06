# OpenClash Link 2.0.1 Beta 2

- Added “切换当前配置” in the router config list (validated by switching a test
  copy and restoring `nmb.yaml`).
- Added a real “直连网络诊断” action. Verified on the tablet:
  Baidu HTTP 200 / 155 ms; whoer failed after 5101 ms.
- Fixed the bottom save button being clipped by the navigation area.
- ColorOS theme is now applied per Activity (not OEM UiModeManager) and system
  force-dark is disabled.
- Light status chip, button shadow removal, repeated-check cache, ACL and
  LeakGuard device lists remain.

Standalone LeakGuard: https://github.com/XHR666/leakguard-openwrt
