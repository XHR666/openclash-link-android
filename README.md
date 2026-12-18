# OpenClash Link

[English](#english) · [简体中文](#简体中文)

An independent Android controller and leak guard for a self-hosted
**OpenClash / Mihomo** router. It is not affiliated with OpenClash, Mihomo,
Proxly, AdGuard, or any proxy provider.

---

## English

### What it is

OpenClash Link is a native Android app (Java, no WebView UI) plus a small
router-side control companion. The APK is a controller and diagnostics client;
it is **not** a VPN client and does not bypass the router.

Main features:

- Paired-router list and editable profiles.
- Three-page control console: Overview, Nodes, Advanced.
- Rule / Global / Direct mode and OpenClash run modes:
  Enhanced, TUN, Mixed.
- Live node/group selection and latency scan (scan never changes the node).
- TUN switch with a real 55-second rollback countdown and watchdog.
- Egress/DNS, WebRTC, STUN, keyless IP reputation, and multi-site probes.
- Keyless ipleak.net egress / IP / domain / DNS resolver diagnostics with a
  persistent 40-character session and a fresh label per DNS request.
- Immediately visible running/success/failure feedback for control, settings,
  subscription, VPS, ACL and LeakGuard actions, including node switching from
  any control page.
- Subscription read/update/write with usage and expiry, plus router config
  listing/switching.
- Foreground notification with speed, IP/DNS, single-instance check and
  alerts; system overlay over other apps.
- Light / dark / follow-system theme, ANR/runtime/crash logs, export/copy,
  clear logs/cache.
- OpenClash device ACL (black/white list) and LeakGuard device allow/block
  lists.

### What is required

| Component | Requirement |
|---|---|
| Phone/tablet | Android 8.0+ (`minSdk 26`); built against API 35 |
| Router | OpenWrt with OpenClash / Mihomo installed |
| OpenClash API | External controller reachable on the LAN, normally `:9090` |
| Router companion | `router/` installed on the router and served by uhttpd CGI |
| Control endpoint | Normally `http://<router>:8081/cgi-bin/oc` |
| Optional | AdGuard Home on the router for the app's Direct-mode DNS switch |

The app alone cannot pair successfully: profile validation checks both the
OpenClash controller and the router control endpoint in `router/`.


### VPS channel is user-supplied

No VPS node, private key, UUID, or server credential is bundled with this
project. Open **高级 → VPS 配置（用户自填）** in the app to add your own nodes:

- Paste/import node YAML (a `proxies:` list, a bare list, or a full config whose
  `proxies` section is extracted; multiple nodes are supported);
- Or use the protocol form: **AmneziaWG** (2.0 form; 3.x via YAML), **WireGuard**,
  **Hysteria2**, **VLESS-Reality**, and **Trojan**;
- **校验** validates with Mihomo without changing the router; **保存** backs up,
  validates, restarts OpenClash, and verifies `VPS-Select` via the API; a failed
  restart/API check automatically rolls the provider back; **回滚** restores the
  previous provider backup. Logs come from the router response.

The router stores user nodes in the proxy-provider file
`/etc/openclash/vps-nodes.yaml`; OpenClash rewrites the runtime path to
`/etc/openclash/proxy_provider/vps-nodes.yaml`, and the backend mirrors both.
`VPS-Select` uses the `vps-provider`; the initial file contains only the
placeholder `VPS-待填写`. `Main-Select` remains `Airport-Select` /
`VPS-Select`; `Airport-Select` and all rules/DNS are untouched. Use rule mode;
`GLOBAL` is not needed. Existing routers must be migrated once with
`router/vps-provider-init.sh` (the source `config.yaml` must contain
`proxy-providers.vps-provider` and `VPS-Select` must `use` it). The `vps/`
scripts are generic deployment helpers, not a hosted service or a bundled node.

### Install the signed APK (end users)

1. Open the [Releases](https://github.com/XHR666/openclash-link-android/releases)
   page and download the APK from the latest release.
   - Stable history starts at `v2.0.0`; newer 2.0.1 builds are currently beta.
2. Allow installation from the browser/file manager if Android asks.
3. Install the APK. The release APK is signed; do not install a re-signed
   APK from an unknown mirror.
4. Install the router companion first, then open the app and add the router.

### Install the router companion (required)

On a machine that can SSH to the router:

```sh
scp -r router root@192.168.1.1:/tmp/openclash-link-router
ssh root@192.168.1.1 'sh /tmp/openclash-link-router/install.sh'
```

The installer:

- writes `/usr/sbin/leakguard` and `/etc/init.d/leakguard`;
- creates `/etc/leakguard.conf`, token and device-list files if missing;
- installs `oc-control.cgi` into the detected uhttpd document root
  (`/www` or `/www-control`);
- **does not start the daemon and does not alter nftables**.

Read the token on the router (never commit or post it):

```sh
cat /etc/leakguard.token
```

Make sure uhttpd serves CGI on the port used by the app (`8081` in the
reference setup). If your uhttpd uses another port, enter that port in the
profile.

Start with dry-run first:

```sh
grep DRY_RUN /etc/leakguard.conf     # should be 1
/usr/sbin/leakguard check
cat /tmp/leakguard/status.json
```

Live fail-closed mode is a separate, explicit decision:

```sh
sed -i 's/^DRY_RUN=.*/DRY_RUN=0/' /etc/leakguard.conf
/etc/init.d/leakguard start
```

Rollback:

```sh
/etc/init.d/leakguard stop
nft delete table inet leakguard 2>/dev/null || true
```

See [`docs/ROUTER-DEPLOY.md`](docs/ROUTER-DEPLOY.md) for details.

### Pair the app

In the app, add a router with:

- **Controller URL**: `http://<router>:9090`
- **Control URL**: `http://<router>:8081/cgi-bin/oc`
- **LeakGuard token**: contents of `/etc/leakguard.token`

The profile is only saved after both endpoints validate.

### Build from source

Requirements:

- JDK 17
- Android SDK Platform 35 and Build Tools
- Network access for Gradle/AndroidX/OkHttp dependencies

Create an untracked `local.properties`:

```properties
sdk.dir=/path/to/Android/Sdk
```

Build and test:

```sh
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Release build/signing:

```sh
cp key.properties.example key.properties
# edit key.properties and create your own keystore
./gradlew :app:assembleRelease
```

`key.properties`, `.signing/`, `local.properties`, `dist/` and build outputs
are intentionally not tracked. The project's production signing key is not in
the repository. Do not use someone else's release keystore.

Full local check (tests, APK, signature, router state machine):

```sh
sh scripts/check.sh
```

### Self-hosted sing-box VPS (optional)

[`vps/install-singbox.sh`](vps/install-singbox.sh) deploys Hysteria2 +
VLESS-Reality on a fresh Debian/Ubuntu VPS, creates UFW rules and prints a
Clash/Mihomo node file. It contains no host-specific credentials. See
[`vps/README.md`](vps/README.md) and [`vps/clash-ai-rules.yaml`](vps/clash-ai-rules.yaml)
for the manual AI group.

### Standalone LeakGuard

The router-side guard is also published separately, without AdGuard or the
Android app:

https://github.com/XHR666/leakguard-openwrt

The standalone endpoint is `/cgi-bin/leakguard` and exposes only guard
actions (`status`, `check`, `allow`, `block`, `lg_get`, `lg_set`). Version 1.1.1
also installs a LuCI **Services → LeakGuard** page (status, token, DHCP leases,
log and actions). It is **not** a drop-in replacement for this app's full
`/cgi-bin/oc` endpoint. Use this repo's `router/` installer when you want the
full app experience; the full installer does not add the LuCI page.

### Security and limits

- The controller and control endpoint are HTTP on a **private LAN**. Do not
  expose them to the internet.
- WebRTC/STUN findings can detect a cellular/dual-channel leak but the app
  cannot stop traffic that bypasses the router.
- DNS consistency is heuristic; verify the evidence instead of treating one
  oracle as absolute truth.
- TUN/mixed modes restart OpenClash and can briefly interrupt the LAN. Keep
  the 55-second rollback window.
- The Direct-mode DNS switch uses AdGuard Home; without AdGuard that specific
  switch is not available.

### Troubleshooting

| Symptom | Check |
|---|---|
| Profile will not save | `:9090` controller and `:8081/cgi-bin/oc` both reachable, token correct |
| `unknown action` | You installed the standalone LeakGuard API instead of this repo's full control endpoint |
| No CGI response | uhttpd `home` and CGI config; test `curl 'http://router:8081/cgi-bin/oc?t=...&action=status'` |
| Direct mode fails | AdGuard Home exists/configured; or use Enhanced/TUN |
| whoer/QUIC fails in Direct | Direct has no proxy; use the app's Direct Network Diagnosis and compare Baidu |
| Theme looks wrong on OEM | Install the latest APK; Settings shows `System / App / Choice` for support |

### License

MIT. See [`LICENSE`](LICENSE).

---

## 简体中文

### 项目是什么

OpenClash Link 是一个独立的 Android 控制器 + 路由器端 LeakGuard 工具，
面向自建的 **OpenClash / Mihomo** 路由器。它不是 VPN 客户端，不会替代
路由器上的代理。项目与 OpenClash、Mihomo、Proxly、AdGuard 及任何机场无关。

主要功能：

- 已配对路由器列表、可编辑配置。
- 三页控制台：概览、节点、高级。
- 规则 / 全局 / 直连模式，以及增强 / TUN / 混合运行模式。
- 节点/分组实时切换与延迟扫描（扫描不会自动切换节点）。
- TUN 切换、真实 55 秒回滚倒计时与 watchdog。
- 出口 IP/DNS、WebRTC、STUN、免密钥 IP 纯净度、多站点探测。
- 免密钥 ipleak.net 出口 / IP / 域名 / DNS 解析器诊断（固定 40 位 Session，每次 DNS 请求使用新 label）。
- 控制、设置、订阅、VPS、ACL、LeakGuard 等操作即时显示进行中/成功/失败反馈；节点切换在任意控制页可见。
- 订阅读取/更新/写入、用量/到期，以及路由器配置列表和切换。
- 前台通知（速度、IP/DNS、单例检测、告警）、其他应用上层悬浮提醒。
- 亮色/暗色/跟随系统、ANR/运行/崩溃日志、复制/导出、清空日志/缓存。
- OpenClash 设备黑/白名单，以及 LeakGuard 设备允许/阻断名单。

### 运行前提

| 组件 | 要求 |
|---|---|
| 手机/平板 | Android 8.0+（`minSdk 26`），按 API 35 编译 |
| 路由器 | 已安装 OpenClash / Mihomo 的 OpenWrt |
| OpenClash 控制器 | 局域网可达，通常 `:9090` |
| 路由器端组件 | 必须安装本仓库的 `router/`，并由 uhttpd CGI 提供 |
| 控制地址 | 通常 `http://<路由器>:8081/cgi-bin/oc` |
| 可选 | 路由器上的 AdGuard Home，用于 App 的直连 DNS 切换 |

只安装 APK 不能完成配对：添加配置时会同时验证 OpenClash 控制器和
`router/` 提供的控制端点。

### 安装签名 APK（普通用户）

1. 打开 [Releases](https://github.com/XHR666/openclash-link-android/releases)，
   从最新 Release 下载 APK。
   - 稳定版从 `v2.0.0` 开始；2.0.1 目前是 beta。
2. Android 提示时允许浏览器/文件管理器安装。
3. 安装。Release APK 已有签名；不要从来路不明的镜像安装重新签名的包。
4. 先装路由器端组件，再打开 App 添加路由器。

### 安装路由器端（必需）

在能 SSH 到路由器的电脑上：

```sh
scp -r router root@192.168.1.1:/tmp/openclash-link-router
ssh root@192.168.1.1 'sh /tmp/openclash-link-router/install.sh'
```

安装脚本会：

- 写入 `/usr/sbin/leakguard` 和 `/etc/init.d/leakguard`；
- 创建 `/etc/leakguard.conf`、token 和设备名单文件（不存在时）；
- 自动识别 uhttpd 根目录（`/www` 或 `/www-control`），把
  `oc-control.cgi` 安装到对应 `cgi-bin/oc`；
- **不会启动守护进程，也不会修改 nftables**。

在路由器读取 token（不要提交或发到公开 issue）：

```sh
cat /etc/leakguard.token
```

确认 uhttpd 在 App 使用的端口提供 CGI（参考配置是 `8081`）。如果你的
uhttpd 用其他端口，在 App 配置里填实际端口。

先 dry-run：

```sh
grep DRY_RUN /etc/leakguard.conf     # 应为 1
/usr/sbin/leakguard check
cat /tmp/leakguard/status.json
```

真正启用 fail-closed 是单独决定：

```sh
sed -i 's/^DRY_RUN=.*/DRY_RUN=0/' /etc/leakguard.conf
/etc/init.d/leakguard start
```

回滚：

```sh
/etc/init.d/leakguard stop
nft delete table inet leakguard 2>/dev/null || true
```

详细说明见 [`docs/ROUTER-DEPLOY.md`](docs/ROUTER-DEPLOY.md)。

### 配对 App

在 App 中添加路由器：

- **控制器地址**：`http://<路由器>:9090`
- **控制地址**：`http://<路由器>:8081/cgi-bin/oc`
- **LeakGuard Token**：`/etc/leakguard.token` 的内容

两个端点都验证通过后才会保存配置。

### 从源码构建

需要：

- JDK 17
- Android SDK Platform 35 与 Build Tools
- 能访问 Gradle / AndroidX / OkHttp 依赖的网络

创建不提交的 `local.properties`：

```properties
sdk.dir=/path/to/Android/Sdk
```

构建和测试：

```sh
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Release 签名：

```sh
cp key.properties.example key.properties
# 编辑 key.properties 并创建你自己的 keystore
./gradlew :app:assembleRelease
```

`key.properties`、`.signing/`、`local.properties`、`dist/` 和构建产物都不
入库；仓库里没有生产签名私钥。不要使用别人的 release keystore。

完整检查：

```sh
sh scripts/check.sh
```

### 自建 sing-box VPS（可选）

[`vps/install-singbox.sh`](vps/install-singbox.sh) 可在全新 Debian/Ubuntu VPS
上部署 Hysteria2 + VLESS-Reality，生成 UFW 规则和 Clash/Mihomo 节点文件；
不含任何具体 VPS 凭据。接入 AI 固定组见
[`vps/README.md`](vps/README.md) 和 [`vps/clash-ai-rules.yaml`](vps/clash-ai-rules.yaml)。

### 独立 LeakGuard

路由器端 LeakGuard 也可独立安装，不包含 AdGuard 或 Android App：

https://github.com/XHR666/leakguard-openwrt

独立 API 是 `/cgi-bin/leakguard`，只提供 guard 动作
（`status`、`check`、`allow`、`block`、`lg_get`、`lg_set`）。v1.1.1 还会
安装 LuCI 的 **服务 → LeakGuard** 页面（状态、token、DHCP 租约、日志、
检查/放行/阻断）。它**不是**本 App 完整 `/cgi-bin/oc` 后端的替代品。
要使用完整 App，请安装本仓库的 `router/`；完整安装脚本不会添加 LuCI 页面。

### 安全边界

- 控制器和控制端点都是**局域网 HTTP**，不要暴露到公网。
- WebRTC/STUN 只能发现蜂窝/双通道绕过路由器的泄漏，不能阻止该类流量。
- DNS 一致性是启发式检查，必须展示证据，不能宣称绝对无泄漏。
- TUN/混合模式会重启 OpenClash，可能短暂中断局域网；保留 55 秒回滚窗口。
- 直连 DNS 切换依赖 AdGuard Home；没有 AdGuard 时该切换不可用。

### 常见问题

| 现象 | 检查 |
|---|---|
| 配置保存不了 | `:9090` 控制器和 `:8081/cgi-bin/oc` 都可达，token 正确 |
| `unknown action` | 装成了独立 LeakGuard API，而不是本仓库完整的 control endpoint |
| CGI 无响应 | uhttpd 的 `home`/CGI 配置；`curl 'http://router:8081/cgi-bin/oc?t=...&action=status'` |
| 直连切换失败 | AdGuard Home 是否存在且已配置；或改用增强/TUN |
| 直连 whoer/QUIC 失败 | 直连不走代理，先看 App 的“直连网络诊断”并对比百度 |
| OEM 主题异常 | 安装最新 APK；设置页会显示 `系统 / App / 选择` 供排查 |

### 许可证

MIT，见 [`LICENSE`](LICENSE)。

### VPS 通道由用户自己填写

本项目不内置任何 VPS 节点、私钥、UUID 或服务器凭据。在 App 的
**高级 → VPS 配置（用户自填）** 中可以：

- 粘贴/导入节点 YAML（`proxies:` 列表、裸列表，或完整配置中提取 `proxies`；支持多节点）；
- 或用协议表单：**AmneziaWG**（表单 2.0；3.x 用 YAML）、**WireGuard**、**Hysteria2**、**VLESS-Reality**、**Trojan**；
- **校验** 用 Mihomo 校验，不改路由器；**保存** 会备份、校验、重启 OpenClash，并通过 API 核对 `VPS-Select`；重启/API 校验失败自动回滚；**回滚** 恢复上一个 provider 备份；日志来自路由器真实响应。

用户节点存放在 provider 文件 `/etc/openclash/vps-nodes.yaml`；OpenClash 运行时会把路径改写成
`/etc/openclash/proxy_provider/vps-nodes.yaml`，后端会同时同步两份。
`VPS-Select` 使用 `vps-provider`；初始 provider 只有 `VPS-待填写` 占位。
`Main-Select` 仍是 `Airport-Select` / `VPS-Select`；`Airport-Select`、规则和 DNS 不动。
使用规则模式，不需要操作 `GLOBAL`。已有路由器需先运行一次
`router/vps-provider-init.sh` 完成迁移（源 `config.yaml` 要有 `proxy-providers.vps-provider`，
且 `VPS-Select` 使用它）。`vps/` 下只是通用部署脚本，不是托管服务，也不包含任何人的现成节点。
