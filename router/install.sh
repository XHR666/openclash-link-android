#!/bin/sh
# Installer for the router-side LeakGuard components.
# Does NOT run the daemon or alter nftables by itself.
set -eu
BASE=$(cd "$(dirname "$0")" && pwd)

# Optional but needed for direct-mode DNS switching.
if ! command -v nft >/dev/null 2>&1 || ! command -v curl >/dev/null 2>&1; then
  echo "warning: nft/curl missing; LeakGuard needs both" >&2
fi
cp "$BASE/leakguard" /usr/sbin/leakguard
cp "$BASE/vps-provider-init.sh" /usr/sbin/vps-provider-init
chmod 0755 /usr/sbin/leakguard
chmod 0755 /usr/sbin/vps-provider-init
if [ ! -f /etc/leakguard.token ]; then
    head -c 32 /dev/urandom | md5sum | cut -d" " -f1 > /etc/leakguard.token
    chmod 600 /etc/leakguard.token
fi
mkdir -p /etc/leakguard
[ -f /etc/leakguard/allow_ips ] || : > /etc/leakguard/allow_ips
[ -f /etc/leakguard/block_ips ] || : > /etc/leakguard/block_ips
if [ ! -f /etc/leakguard.conf ]; then
    cat > /etc/leakguard.conf <<'EOF'
WAN_IF=eth1
LAN_IF=br-lan
DNS_PORT=5353
CHECK_INTERVAL=10
GRACE_SECONDS=30
ALLOW_SECONDS=600
DRY_RUN=1
REQUIRE_PROXY=1
EOF
    chmod 600 /etc/leakguard.conf
fi

cp "$BASE/leakguard.init" /etc/init.d/leakguard
chmod 0755 /etc/init.d/leakguard
/etc/init.d/leakguard enable

# uhttpd document root differs between builds (/www or /www-control).
UHTTPD_HOME=$(uci -q get uhttpd.main.home 2>/dev/null || true)
[ -n "$UHTTPD_HOME" ] || UHTTPD_HOME=/www
[ -d "$UHTTPD_HOME" ] || UHTTPD_HOME=/www
mkdir -p "$UHTTPD_HOME/cgi-bin"
cp "$BASE/oc-control.cgi" "$UHTTPD_HOME/cgi-bin/oc"
chmod 0755 "$UHTTPD_HOME/cgi-bin/oc"

echo "installed. daemon not started; nftables unchanged."
echo "control file: $UHTTPD_HOME/cgi-bin/oc"
echo "control URL:  http://<router>:8081/cgi-bin/oc"
echo "control token: /etc/leakguard.token (600)"
echo "next (after explicit approval): /etc/init.d/leakguard start"
echo "next (VPS channel): run /usr/sbin/vps-provider-init once if not already migrated"
echo "uhttpd must serve $UHTTPD_HOME and expose CGI on the port used by the app."
