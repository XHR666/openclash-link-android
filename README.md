# OpenClash Link

[English](#english) · [简体中文](#简体中文)

An independent Android controller, OpenWrt mobile manager, and read-only leak
guard for a self-hosted **OpenWrt + Kernel AmneziaWG + OpenClash / Mihomo**
router. It is not affiliated with OpenWrt, OpenClash, Mihomo, AmneziaWG, or any
proxy provider.

---

## English

### What it is

OpenClash Link v3 is a native Android app (**Kotlin + Jetpack Compose + Material 3**,
fully native UI) paired with a modular, LAN-only OpenWrt control companion
(`router/`). The APK is a controller, OpenWrt manager, and diagnostics client;
it is **not** a VPN client and never bypasses the router.

Key capabilities:

- **Dual-style UI in one app (instant toggle)**:
  - **Style A (OpenClash Concise)**: Overview (4-way mode switcher + live sparkline
    throughput + read-only LeakGuard card), Nodes (group/node selector + non-intrusive
    latency scan + read-back verification), Channels (Multi-profile Kernel AWG VPS,
    OpenClash VPS Provider, Multi-source Airport subscriptions, Configs), and Tools
    (keyless ipleak.net, WebRTC/STUN, IP purity, multi-site probes, Router Ping,
    ACL & Guard lists).
  - **Style B (OpenWrt Mobile Manager)**: Dashboard (CPU/memory/temperature gauges,
    storage mounts, backup snapshots, guarded reboot), Network (interfaces, DHCP/WiFi
    clients, guarded WiFi editor), Routing/Firewall/DNS read-only audits, and
    Services/Logs/Processes/Packages.
  - Responsive layout: Bottom navigation bar on phones, NavigationRail on tablets/landscape.
  - Theme engine: Light / Dark / Follow System, 5 accent palettes, Comfortable / Compact
    density, Large Font toggle, Reduce Motion toggle, and Default Style preference.
- **4-way Router Mode Manager (`oc-mode-manager`)**:
  - Cleanly switches between **Kernel AWG**, **Pure Hysteria2** (OpenClash `VPS-Select`),
    **Airport** (OpenClash `Airport-Select`), and **Direct** with `flock` serialization,
    atomic UCI/config snapshot, asynchronous task progress polling, real read-back
    verification, and fail-closed disconnect (`blocked_awaiting_rollback`) awaiting
    explicit rollback confirmation on failure.
  - Optional TUN (`fake-ip-tun`, gVisor stack) / Mixed compatibility modes for Hy2/Airport
    (note: TUN adds router CPU overhead compared to Enhanced Redirect mode and is offered
    strictly for compatibility, not speed).
- **Read-Only LeakGuard by Default (`AUTO_BLOCK=0`)**:
  - Works across **all four modes** (Kernel AWG handshake/egress/DNS, OpenClash Hy2/Airport,
    Direct).
  - Performs read-only health monitoring and alerting by default; **never** auto-blocks LAN
    traffic unless explicitly enabled.
  - Manual blocking requires an explicit user trigger **plus 2-step confirmation** (`confirm=1`
    enforced both in the Android UI and in `oc-control.cgi`).
  - Auto-check interval (`5–3600s`) and auto-check toggle are configurable in App Settings
    and persisted to `/etc/leakguard.conf`.
- **AWG-Compatible Pairing & Header Auth**:
  - Uses `Authorization: Bearer <token>` (never appends tokens to query strings).
  - Profile validation succeeds even when the router is running pure Kernel AWG and
    OpenClash `:9090` is stopped.

### What is required

| Component | Requirement |
|---|---|
| Phone / Tablet | Android 8.0+ (`minSdk 26`), compiled against API 35 |
| Router | OpenWrt / ImmortalWrt with `uhttpd`, `nftables`, optional `amneziawg` and/or OpenClash (Mihomo) |
| Control Companion | `router/` installed on the router (`http://<router-lan-ip>:8081/cgi-bin/oc`) |
| OpenClash API | External controller reachable on LAN (typically `:9090`, required only when OpenClash is running) |

### User-Supplied VPS & Airport Channels

No VPS node, private key, UUID, airport subscription URL, or server credential
is bundled with this project:

- **Kernel AWG VPS profiles** (`/etc/awg/profiles/`): manage multiple VPS profiles,
  mask/omit private keys on read-back, verify handshake on activation, and auto-rollback
  on failure.
- **OpenClash VPS Provider** (`/etc/openclash/vps-nodes.yaml`): protocol form
  (AmneziaWG, WireGuard, Hysteria2, VLESS-Reality, Trojan) or raw YAML with Mihomo
  validation (`clash -t`) and rollback.
- **Airport subscriptions** (`/etc/openclash/airports/`): manage multiple subscription
  URLs (always masked on read-back), download/parse/validate before merging into
  `Airport-Select` without overwriting `VPS-Select` or DNS rules.

### Install the router companion

Online install (directly on the OpenWrt router):

```sh
rm -rf /tmp/oclink && mkdir -p /tmp/oclink && wget -qO- https://codeload.github.com/XHR666/openclash-link-android/tar.gz/refs/heads/master | tar -xz -C /tmp/oclink && sh /tmp/oclink/*/router/install.sh
```

Offline install (stream `router/` from your computer over SSH — works even before the router can reach GitHub):

```sh
tar -C router -czf - . | ssh root@<router-lan-ip> 'mkdir -p /tmp/oclink && tar -C /tmp/oclink -xzf - && sh /tmp/oclink/install.sh'
```

The installer checks required OpenWrt dependencies (`uhttpd`, `curl`, `jsonfilter`, `nftables`, `flock`), deploys `/usr/lib/oclink/`, `/usr/sbin/oc-mode-manager`,
`/usr/sbin/oc-awg-manager`, `/usr/sbin/oc-airport-manager`, `/usr/sbin/leakguard`,
enables LeakGuard in read-only monitoring mode (`AUTO_BLOCK=0`),
and configures a dedicated LAN-only `uhttpd.oclink` instance on `<lan-ip>:8081`
(leaving LuCI on `:80` untouched). Read the generated token on the router
(never commit or share it):

```sh
cat /etc/leakguard.token
```

See [`docs/ROUTER-DEPLOY.md`](docs/ROUTER-DEPLOY.md) and
[`docs/CONTROL-API.md`](docs/CONTROL-API.md) for full details.

### Build & Test from Source

Requirements: JDK 17, Android SDK Platform 35 + Build Tools, network access for
first-time Gradle dependencies.

```sh
# Create untracked local.properties with sdk.dir=/path/to/Android/Sdk
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
# Full local verification (router tests + mutations + Android unit tests + debug APK)
sh scripts/check.sh
```

`key.properties`, `.signing/`, `local.properties`, `dist/`, and build outputs
are gitignored. Never commit release signing keys.

### Security Boundaries

- Control API (`:8081`) and Clash controller (`:9090`) are **LAN-only HTTP**.
  Never expose them to WAN.
- DNS consistency checks are observational heuristics, not cryptographic proof.
- No VPN service is created on Android.

### License

MIT. See [`LICENSE`](LICENSE).

---

## 简体中文

### 项目是什么

OpenClash Link v3 是一款原生 Android 客户端（**Kotlin + Jetpack Compose + Material 3**，
纯原生界面），搭配模块化的 OpenWrt 局域网控制端（`router/`）。APK 仅作为控制器、
OpenWrt 移动管理端与网络诊断客户端，**不是** VPN 客户端，不会绕过路由器。

核心能力：

- **单 App 双风格（随时一键切换）**：
  - **风格 A（OpenClash 简洁模式）**：概览（四态模式切换器 + 实时折线速率图 + LeakGuard 只读状态卡）、
    节点（分组/节点切换 + 无感延迟测速 + 真实回读校验）、通道（多配置内核 AWG VPS、OpenClash VPS Provider、
    多源机场订阅、配置管理）、工具（免密钥 ipleak.net、WebRTC/STUN、IP 纯净度、多站点探测、路由器 Ping、ACL 与 Guard 名单）。
  - **风格 B（OpenWrt 全功能移动管理）**：仪表盘（CPU/内存/温度仪表盘、挂载点容量、备份快照、二次确认重启）、
    网络（接口统计、DHCP/WiFi 客户端、带保护的 WiFi 编辑）、路由/防火墙/DNS 只读审计、服务/日志/进程/软件包管理。
  - 响应式自适应：手机底部导航栏、平板/横屏左侧 NavigationRail。
  - 视觉设置：亮色/暗色/跟随系统、5 套强调色、舒适/紧凑密度、大字模式、减少动画、默认启动风格。
- **四态路由器模式管理器（`oc-mode-manager`）**：
  - 支持在 **内核 AWG**、**纯 Hy2**（OpenClash `VPS-Select`）、**机场模式**（OpenClash `Airport-Select`）与 **直连**
    之间安全切换；具备 `flock` 互斥锁、原子状态快照、异步任务进度轮询、真实出口/接口回读校验；切换失败时自动断开非白名单外网防泄漏并弹窗询问是否回滚。
  - Hy2/机场模式可选增强模式（默认）或 TUN（`fake-ip-tun` / `gvisor`）兼容模式（TUN 仅用于特殊应用兼容，并非提速手段）。
- **LeakGuard 默认只读巡检与告警（`AUTO_BLOCK=0`）**：
  - 全模式适配（内核 AWG 握手/出口/DNS、OpenClash Hy2/机场、直连）。
  - 默认仅做只读健康检查与告警，绝不自动阻断局域网流量。
  - 手动阻断必须由用户主动触发并完成 **二次确认**（Android UI 与路由器 CGI 均强制校验 `confirm=1`）。
  - 自动检测间隔（`5–3600` 秒）与自动巡检开关可在设置页调整并持久化到 `/etc/leakguard.conf`。
- **兼容纯 AWG 配对与 Bearer Header 鉴权**：
  - 统一使用 `Authorization: Bearer <token>` 请求头（不再通过 URL 查询参数传递 token）。
  - 路由器运行纯内核 AWG 且 OpenClash `:9090` 关闭时，同样可正常添加和验证设备配置。

### 路由器端部署

在线一键部署（在 OpenWrt SSH 中执行）：

```sh
rm -rf /tmp/oclink && mkdir -p /tmp/oclink && wget -qO- https://codeload.github.com/XHR666/openclash-link-android/tar.gz/refs/heads/master | tar -xz -C /tmp/oclink && sh /tmp/oclink/*/router/install.sh
cat /etc/leakguard.token
```

离线推送部署（路由器暂无法访问 GitHub 时从电脑推送）：

```sh
tar -C router -czf - . | ssh root@<路由器内网IP> 'mkdir -p /tmp/oclink && tar -C /tmp/oclink -xzf - && sh /tmp/oclink/install.sh'
cat /etc/leakguard.token
```

安装脚本会自动检查依赖，创建仅监听 LAN 地址的独立 `uhttpd.oclink` 实例（`:8081`），不干扰 `:80` LuCI，
并默认以只读模式启动 LeakGuard（不默认启用任何阻断规则）。详细前置条件、OpenClash 策略组模板与内核 AWG 配置见
[`docs/ROUTER-DEPLOY.md`](docs/ROUTER-DEPLOY.md) 与 [`docs/CONTROL-API.md`](docs/CONTROL-API.md)。

### 从源码构建与验证

```sh
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
sh scripts/check.sh
```

`key.properties`、`.signing/`、`local.properties`、`dist/` 及构建产物均不入库。

### 许可证

MIT，见 [`LICENSE`](LICENSE)。
