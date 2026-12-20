# OpenClash Link 2.0.1 Beta 6

- Direct DNS now uses upstream WAN DHCP resolvers instead of `223.5.5.5`.
  Verified whoer resolves to the expected Cloudflare edge IP and the HTTP path is
  reachable (the site may return 403 to HEAD probes).
- Light theme: all dynamic card/status colors use the theme mapper; group
  headers, empty rows, latency and leak status no longer stay dark.
- Subscription layout: rounded router-config cards with usage/expiry and a
  `+ 添加订阅` action.
- Control detail pages support pull-to-refresh.
- Beta 5 and earlier remain available for comparison.
