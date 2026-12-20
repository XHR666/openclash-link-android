# OpenClash Link 2.0.1 Beta 4

- Fixed direct-mode DNS: AdGuard uses upstream WAN DHCP resolvers instead of
  `223.5.5.5`, which returned a poisoned whoer address. Verified resolution to
  the expected Cloudflare edge IP.
- Light theme: “直连网络诊断” added to themed action backgrounds; no dark block
  in the light direct card.
- Subscription screen redesigned as rounded router-config cards with usage,
  expiry, active state, and a `+ 添加订阅` action.
- Control detail pages now support pull-to-refresh; verified refresh circle.
- LeakGuard/ACL bottom save buttons keep navigation-bar clearance.
