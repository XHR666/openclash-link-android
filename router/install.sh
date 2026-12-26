#!/bin/sh
# Installer for OpenClash Link router companion v2.
# - Installs unified control endpoint at /www-oclink/cgi-bin/oc on LAN-only :8081
# - Installs mode manager, AWG multi-profile manager, Airport manager, OpenWrt module
# - Upgrades LeakGuard to read-only health check default (AUTO_BLOCK=0)
# - Does NOT alter current routing/mode or touch LuCI :80 or nftables.
set -eu
umask 077

BASE=$(cd "$(dirname "$0")" && pwd)

# Preflight dependency check so first-time installers immediately know what is missing
MISSING_REQ=""
for cmd in uhttpd curl jsonfilter nft flock uci; do
  command -v "$cmd" >/dev/null 2>&1 || MISSING_REQ="$MISSING_REQ $cmd"
done
if [ -n "$MISSING_REQ" ]; then
  echo "ERROR: missing required OpenWrt dependencies:$MISSING_REQ" >&2
  if command -v apk >/dev/null 2>&1; then
    echo "Install them with: apk add uhttpd curl jsonfilter nftables flock" >&2
  else
    echo "Install them with: opkg update && opkg install uhttpd curl jsonfilter nftables flock" >&2
  fi
  exit 1
fi

MISSING_OPT=""
for pair in "dig:bind-dig (DNS leak probe; nslookup used as fallback)" \
            "awg:amneziawg-tools (Kernel AWG mode)" \
            "openssl:openssl-util (AES-encrypted airport subscriptions)"; do
  c=${pair%%:*}; desc=${pair#*:}
  command -v "$c" >/dev/null 2>&1 || MISSING_OPT="$MISSING_OPT
  - $desc"
done
if [ -n "$MISSING_OPT" ]; then
  echo "note: optional tools not installed (core features still work):$MISSING_OPT"
fi

mkdir -p /usr/lib/oclink /www-oclink/cgi-bin /etc/leakguard /etc/awg/profiles /etc/openclash/airports

cp "$BASE/oc-json.sh" /usr/lib/oclink/oc-json.sh
cp "$BASE/oc-openwrt.sh" /usr/lib/oclink/oc-openwrt.sh
[ -f "$BASE/oc-fast.uc" ] && cp "$BASE/oc-fast.uc" /usr/lib/oclink/oc-fast.uc && chmod 0755 /usr/lib/oclink/oc-fast.uc
cp "$BASE/oc-mode-manager" /usr/sbin/oc-mode-manager
cp "$BASE/oc-awg-manager" /usr/sbin/oc-awg-manager
cp "$BASE/oc-awg-watchdog" /usr/sbin/oc-awg-watchdog
cp "$BASE/oc-airport-manager" /usr/sbin/oc-airport-manager
cp "$BASE/leakguard" /usr/sbin/leakguard
cp "$BASE/vps-provider-init.sh" /usr/sbin/vps-provider-init
cp "$BASE/oc-control.cgi" /www-oclink/cgi-bin/oc

chmod 0755 /usr/lib/oclink/oc-json.sh /usr/lib/oclink/oc-openwrt.sh \
  /usr/sbin/oc-mode-manager /usr/sbin/oc-awg-manager /usr/sbin/oc-awg-watchdog /usr/sbin/oc-airport-manager \
  /usr/sbin/leakguard /usr/sbin/vps-provider-init /www-oclink/cgi-bin/oc

# Remove legacy /www/cgi-bin/oc symlink so LuCI (:80) NEVER exposes the LAN-only :8081 API
if [ -L /www/cgi-bin/oc ]; then
  rm -f /www/cgi-bin/oc
fi

if [ ! -f /etc/leakguard.token ]; then
  head -c 32 /dev/urandom | md5sum | cut -d" " -f1 > /etc/leakguard.token
  chmod 600 /etc/leakguard.token
fi

[ -f /etc/leakguard/allow_ips ] || : > /etc/leakguard/allow_ips
[ -f /etc/leakguard/block_ips ] || : > /etc/leakguard/block_ips

# Dynamically detect LAN / WAN interfaces so installer works on any OpenWrt router
DET_WAN=$(uci -q get network.wan.device 2>/dev/null || ip route show default 2>/dev/null | awk '{for(i=1;i<=NF;i++) if($i=="dev") {print $(i+1); exit}}')
[ -n "$DET_WAN" ] || DET_WAN="wan"
DET_LAN=$(uci -q get network.lan.device 2>/dev/null || echo "br-lan")
[ -n "$DET_LAN" ] || DET_LAN="br-lan"
DET_AWG_DNS=""
RAW_DNS=$(uci -q get dhcp.@dnsmasq[0].server 2>/dev/null | awk '{print $1}' | cut -d'#' -f1)
case "$RAW_DNS" in
  10.*|172.1[6-9].*|172.2[0-9].*|172.3[0-1].*|100.6[4-9].*|100.[7-9][0-9].*|100.1[0-1][0-9].*|100.12[0-7].*)
    DET_AWG_DNS="$RAW_DNS"
    ;;
esac
[ -n "$DET_AWG_DNS" ] || DET_AWG_DNS="10.0.0.1"

if [ ! -f /etc/leakguard.conf ]; then
  cat > /etc/leakguard.conf <<EOF
WAN_IF=$DET_WAN
LAN_IF=$DET_LAN
AWG_IF=awgtest
AWG_DNS=$DET_AWG_DNS
DNS_PORT=7874
CHECK_INTERVAL=30
AUTO_CHECK=1
AUTO_BLOCK=0
GRACE_SECONDS=30
ALLOW_SECONDS=600
DRY_RUN=0
REQUIRE_PROXY=1
EOF
  chmod 600 /etc/leakguard.conf
else
  # Preserve existing settings, ensure AUTO_BLOCK=0 (read-only default) & AUTO_CHECK=1 exist
  grep -q '^AUTO_BLOCK=' /etc/leakguard.conf || echo 'AUTO_BLOCK=0' >> /etc/leakguard.conf
  grep -q '^AUTO_CHECK=' /etc/leakguard.conf || echo 'AUTO_CHECK=1' >> /etc/leakguard.conf
  grep -q '^AWG_IF=' /etc/leakguard.conf || echo 'AWG_IF=awgtest' >> /etc/leakguard.conf
  grep -q '^AWG_DNS=' /etc/leakguard.conf || echo "AWG_DNS=$DET_AWG_DNS" >> /etc/leakguard.conf
  chmod 600 /etc/leakguard.conf
fi

cp "$BASE/leakguard.init" /etc/init.d/leakguard
chmod 0755 /etc/init.d/leakguard
if [ -f "$BASE/awg-router.init" ]; then
  cp "$BASE/awg-router.init" /etc/init.d/awg-router
  chmod 0755 /etc/init.d/awg-router
fi

# Configure dedicated LAN-only uhttpd instance `oclink` on port 8081 (never 0.0.0.0)
LAN_IP=$(uci -q get network.lan.ipaddr 2>/dev/null | awk '{print $1}' | cut -d/ -f1)
[ -n "$LAN_IP" ] || LAN_IP="192.168.1.1"

uci -q delete uhttpd.oclink 2>/dev/null || true
uci set uhttpd.oclink=uhttpd
uci add_list "uhttpd.oclink.listen_http=$LAN_IP:8081"
uci add_list "uhttpd.oclink.listen_http=127.0.0.1:8081"
uci set uhttpd.oclink.home='/www-oclink'
uci set uhttpd.oclink.cgi_prefix='/cgi-bin'
uci set uhttpd.oclink.rfc1918_filter='1'
uci set uhttpd.oclink.max_requests='50'
uci set uhttpd.oclink.max_connections='50'
uci set uhttpd.oclink.script_timeout='180'
uci set uhttpd.oclink.network_timeout='30'
uci set uhttpd.oclink.http_keepalive='20'
uci set uhttpd.oclink.tcp_keepalive='1'
uci commit uhttpd
/etc/init.d/uhttpd reload >/dev/null 2>&1 || /etc/init.d/uhttpd restart

# Seed default kernel AWG profile if /etc/awg/awgtest.conf exists
/usr/sbin/oc-awg-manager list >/dev/null 2>&1 || true

# Preserve existing AWG transport config/key on upgrade; inform about optional FEC/FakeTCP binaries
[ -f /etc/awg/transport.conf ] && chmod 600 /etc/awg/transport.conf
[ -f /etc/awg/transport.key ] && chmod 600 /etc/awg/transport.key
if [ ! -x /usr/local/bin/speederv2 ] || [ ! -x /usr/local/bin/udp2raw ]; then
  echo "note: optional anti-loss binaries not found in /usr/local/bin (speederv2 / udp2raw); direct AWG mode works without them."
fi

# Register lightweight 2-stage AWG self-healing & evidence watchdog in root crontab (idempotent)
mkdir -p /etc/crontabs
touch /etc/crontabs/root
if ! grep -Fq '/usr/sbin/oc-awg-watchdog check' /etc/crontabs/root 2>/dev/null; then
  printf '*/1 * * * * /usr/sbin/oc-awg-watchdog check >/dev/null 2>&1\n' >> /etc/crontabs/root
  chmod 600 /etc/crontabs/root
  /etc/init.d/cron reload >/dev/null 2>&1 || /etc/init.d/cron restart >/dev/null 2>&1 || true
fi

# Enable & start LeakGuard in read-only monitoring mode (AUTO_BLOCK=0) so first-time users see live health immediately
/etc/init.d/leakguard enable >/dev/null 2>&1 || true
/etc/init.d/leakguard restart >/dev/null 2>&1 || /etc/init.d/leakguard start >/dev/null 2>&1 || true

echo ""
echo "============================================================"
echo "installed OpenClash Link companion v2."
echo "  Control endpoint (LAN-only): http://$LAN_IP:8081/cgi-bin/oc"
echo "  Read control token:          cat /etc/leakguard.token"
echo "  OpenClash API (optional):    http://$LAN_IP:9090"
echo "  LeakGuard daemon:            running in read-only mode (AUTO_BLOCK=0)"
echo "  Next steps:"
echo "    1. Open the OpenClash Link Android app -> Router Profiles -> Add Router."
echo "    2. Fill Router IP ($LAN_IP), Control Token (from /etc/leakguard.token), and OpenClash Secret (if using OpenClash)."
echo "    3. If managing VPS nodes via OpenClash, run: /usr/sbin/vps-provider-init"
echo "  LuCI :80 untouched; current routing/mode unchanged."
echo "============================================================"
