#!/bin/sh
# One-time OpenClash config migration for the user-supplied VPS provider.
# - Adds /etc/openclash/vps-nodes.yaml placeholder if missing
# - Adds proxy-providers.vps-provider to the active OpenClash config
# - Switches VPS-Select from the bare placeholder proxy to the provider
# - Backs up, validates with Mihomo, restarts, verifies VPS-Select; rolls back on failure
# Main-Select, Airport-Select and all rules (including DeepSeek/DNS) are untouched.
set -eu
CFG=${VPS_CFG:-$(uci -q get openclash.config.config_path 2>/dev/null || true)}
if [ -z "${CFG:-}" ]; then
  CFG=$(ls /etc/openclash/config/*.yaml 2>/dev/null | head -1 || true)
  [ -n "${CFG:-}" ] || CFG=/etc/openclash/config/config.yaml
fi
CANON=${VPS_PROVIDER_CANON_FILE:-/etc/openclash/vps-nodes.yaml}
RUNTIME=${VPS_PROVIDER_RUNTIME_FILE:-/etc/openclash/proxy_provider/vps-nodes.yaml}
CORE=${CLASH_CORE:-/etc/openclash/core/clash_meta}
NO_RESTART=${VPS_NO_RESTART:-0}
[ -f "$CFG" ] || { echo "config not found: $CFG" >&2; exit 1; }
[ -x "$CORE" ] || { echo "mihomo core not found: $CORE" >&2; exit 1; }

ensure_provider() {
  mkdir -p "$(dirname "$RUNTIME")"
  if [ ! -f "$CANON" ] && [ ! -f "$RUNTIME" ]; then
    cat > "$CANON" <<'EOF2'
# OpenClash Link user-supplied VPS nodes provider.
# No real credentials are bundled. Replace this placeholder with your own nodes.
proxies:
  - name: VPS-待填写
    type: socks5
    server: 127.0.0.1
    port: 1080
    udp: false
EOF2
  fi
  [ -f "$CANON" ] || cp "$RUNTIME" "$CANON"
  [ -f "$RUNTIME" ] || cp "$CANON" "$RUNTIME"
  chmod 600 "$CANON" "$RUNTIME" 2>/dev/null || true
}

is_migrated() {
  grep -q '^proxy-providers:' "$CFG" || return 1
  grep -q '^  vps-provider:' "$CFG" || return 1
  grep -A8 'name: VPS-Select' "$CFG" | grep -q 'vps-provider' || return 1
}

ensure_provider
if is_migrated; then
  echo "already migrated: $CFG"
  exit 0
fi

TS=$(date +%Y%m%d-%H%M%S)
BAK="$CFG.bak.vps-provider.$TS"
cp "$CFG" "$BAK"
TMP=$(mktemp /tmp/vps-provider-init.XXXXXX)
trap 'rm -f "$TMP"' EXIT INT TERM

HAS_PP=0
grep -q '^proxy-providers:[[:space:]]*$' "$CFG" && HAS_PP=1

awk -v has_pp="$HAS_PP" -v canon="$CANON" '
BEGIN { added=0; invps=0; skip=0; ind="" }
/^proxy-providers:[[:space:]]*$/ && has_pp == 1 && !added {
  print
  print "  vps-provider:"
  print "    type: file"
  print "    path: " canon
  added=1
  next
}
/^proxies:[[:space:]]*$/ && has_pp == 0 && !added {
  print "proxy-providers:"
  print "  vps-provider:"
  print "    type: file"
  print "    path: " canon
  print ""
  added=1
}
/^[[:space:]]*-[[:space:]]+name:[[:space:]]*["'"'"']?VPS-Select["'"'"']?[[:space:]]*$/ {
  match($0, /^[[:space:]]*/)
  ind = substr($0, 1, RLENGTH)
  print
  print ind "  type: select"
  print ind "  use:"
  print ind "  - vps-provider"
  invps=1
  next
}
invps { if (/^[[:space:]]*-[[:space:]]+name:/ || /^[^[:space:]]/) { invps=0; print } ; next }
/^[[:space:]]*-[[:space:]]+name:[[:space:]]*["'"'"']?VPS-待填写["'"'"']?[[:space:]]*$/ { skip=1; next }
skip { if (/^[[:space:]]*-[[:space:]]+name:/ || /^[^[:space:]]/) { skip=0; print } ; next }
{ print }
' "$CFG" > "$TMP"

if ! grep -q '^proxy-providers:' "$TMP" || ! grep -q '^  vps-provider:' "$TMP" || ! grep -A8 'name: VPS-Select' "$TMP" | grep -q 'vps-provider'; then
  echo "migration failed: expected provider/group not found (config unchanged)" >&2
  exit 1
fi
if ! "$CORE" -t -f "$TMP" -d /etc/openclash >/tmp/vps-provider-init-validate.log 2>&1; then
  echo "migration validation failed (config unchanged; backup: $BAK)" >&2
  cat /tmp/vps-provider-init-validate.log >&2
  exit 1
fi
cp "$TMP" "$CFG"
chmod 600 "$CFG" 2>/dev/null || true
echo "migrated: $CFG (backup: $BAK)"

if [ "$NO_RESTART" = "1" ]; then
  echo "VPS_NO_RESTART=1: validated but not restarted"
  exit 0
fi

SECRET=$(uci -q get openclash.config.dashboard_password 2>/dev/null || true)
[ -n "$SECRET" ] || SECRET=$(sed -n 's/^secret:[[:space:]]*//p' "$CFG" | head -1 | tr -d "\"'\r ")
API=${CLASH_API:-http://127.0.0.1:9090}
OC_RESTART=${OC_RESTART:-/etc/init.d/openclash}
"$OC_RESTART" restart >/tmp/vps-provider-init-restart.log 2>&1 || true
i=0
while [ "$i" -lt 45 ]; do
  if curl -sf -m 3 ${SECRET:+-H "Authorization: Bearer $SECRET"} "$API/configs" >/dev/null 2>&1; then break; fi
  sleep 1
  i=$((i+1))
done
ALL=$(curl -sf -m 5 ${SECRET:+-H "Authorization: Bearer $SECRET"} "$API/proxies/VPS-Select" 2>/dev/null | jsonfilter -e '@.all' 2>/dev/null || true)
if printf '%s' "$ALL" | grep -q '"'; then
  echo "VPS-Select verified: provider nodes visible ($ALL)"
else
  cp "$BAK" "$CFG"
  "$OC_RESTART" restart >/tmp/vps-provider-init-restart.log 2>&1 || true
  echo "VPS-Select verification failed; config rolled back to $BAK" >&2
  exit 1
fi
