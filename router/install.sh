#!/bin/sh
# Installer for the router-side LeakGuard components.
# Does NOT run the daemon or alter nftables by itself.
set -eu
BASE=$(cd "$(dirname "$0")" && pwd)

cp "$BASE/leakguard" /usr/sbin/leakguard
chmod 0755 /usr/sbin/leakguard
if [ ! -f /etc/leakguard.token ]; then
    head -c 32 /dev/urandom | md5sum | cut -d" " -f1 > /etc/leakguard.token
    chmod 600 /etc/leakguard.token
fi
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

mkdir -p /www-control/cgi-bin
cp "$BASE/oc-control.cgi" /www-control/cgi-bin/oc
chmod 0755 /www-control/cgi-bin/oc

echo "installed. daemon not started; nftables unchanged."
echo "control token: /etc/leakguard.token (600)"
echo "next (after explicit approval): /etc/init.d/leakguard start"
