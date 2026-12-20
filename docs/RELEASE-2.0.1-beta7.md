# OpenClash Link 2.0.1 Beta 7

- Fixed direct-mode DNS: AdGuard now uses upstream WAN DHCP resolvers instead of
  `223.5.5.5`; whoer resolved to the expected Cloudflare edge IP and connected.
- Light theme: dynamic group headers, empty rows, latency/leak colors, direct
  diagnostic button and status chip all use the theme mapper.
- Subscription cards now include a per-card Update/Switch action and a
  `+ 添加订阅` action.
- Pull-to-refresh on the control detail page.
- LeakGuard device list nft rules tested; ACL list preservation verified.
