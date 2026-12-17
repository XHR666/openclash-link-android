#!/bin/sh
# OpenClash Link control endpoint. LAN-only; token protected.
TOKEN_FILE=${LEAKGUARD_TOKEN_FILE:-/etc/leakguard.token}
OC_CFG_FALLBACK=${LEAKGUARD_OC_CFG_FILE:-/etc/openclash/config.yaml}
LEAK_STATUS=${LEAKGUARD_STATUS_FILE:-/tmp/leakguard/status.json}
ADGUARD_YAML=${ADGUARD_YAML:-/etc/adguardhome/adguardhome.yaml}
DIRECT_DIR=/tmp/oc-direct
ADGUARD_INIT=${ADGUARD_INIT:-/etc/init.d/adguardhome}
LEAKGUARD_BIN=${LEAKGUARD_BIN:-/usr/sbin/leakguard}
OC_RESTART=${OC_RESTART:-/etc/init.d/openclash}
VPS_CANON_FILE=${VPS_PROVIDER_CANON_FILE:-/etc/openclash/vps-nodes.yaml}
VPS_RUNTIME_FILE=${VPS_PROVIDER_RUNTIME_FILE:-/etc/openclash/proxy_provider/vps-nodes.yaml}
VPS_BACKUP_FILE=${VPS_PROVIDER_BACKUP_FILE:-/etc/openclash/vps-nodes.yaml.bak}
VPS_CORE=${CLASH_CORE:-/etc/openclash/core/clash_meta}
VPS_MAX_BODY=262144
TOKEN=$(cat "$TOKEN_FILE" 2>/dev/null || true)
SECRET=$(sed -n 's/^secret:[[:space:]]*//p' "$OC_CFG_FALLBACK" 2>/dev/null | head -1)
API=${CLASH_API:-http://127.0.0.1:9090}
[ -n "$TOKEN" ] || { printf '{"ok":false,"error":"no token"}\n'; exit 0; }

echo 'Content-Type: application/json'
echo 'Cache-Control: no-store'
echo 'Access-Control-Allow-Origin: *'
echo

urldecode() {
  printf '%s' "$1" | sed 's/+/ /g; s/%2C/,/g; s/%2c/,/g; s/%3A/:/g; s/%3a/:/g; s/%2F/\//g; s/%2f/\//g; s/%2E/./g; s/%2e/./g; s/%2D/-/g; s/%2d/-/g; s/%5F/_/g; s/%5f/_/g; s/%20/ /g; s/%25/%/g'
}
q() { urldecode "$(printf '%s\n' "$QUERY_STRING" | tr '&' '\n' | sed -n "s/^$1=//p" | head -1)"; }
t=$(q t)
if [ "$t" != "$TOKEN" ]; then
  printf '{"ok":false,"error":"bad token"}\n'
  exit 0
fi

action=$(q action)
key=$(q key)
value=$(q value)
uci_get() { uci -q get "$1" 2>/dev/null || true; }
core_mode() {
  curl -s -m 4 -H "Authorization: Bearer $SECRET" "$API/configs" 2>/dev/null |
    sed -n 's/.*"mode":"\([^"]*\)".*/\1/p' | head -1
}
jget() {
  [ -f "$LEAK_STATUS" ] || { echo ""; return; }
  jsonfilter -i "$LEAK_STATUS" -e "$1" 2>/dev/null | head -1
}
leak_status_json() {
  local state blocked recoverable ip loc dns_ip dns_geo rx tx
  state=$(jget '@.leak_state'); blocked=$(jget '@.blocked'); recoverable=$(jget '@.recoverable')
  ip=$(jget '@.egress_ip'); loc=$(jget '@.egress_loc'); dns_ip=$(jget '@.dns_ip'); dns_geo=$(jget '@.dns_geo')
  rx=$(jget '@.rx_bps'); tx=$(jget '@.tx_bps')
  [ -n "$state" ] || state="UNKNOWN"
  [ -n "$blocked" ] || blocked=false
  [ -n "$recoverable" ] || recoverable=false
  [ -n "$rx" ] || rx=0
  [ -n "$tx" ] || tx=0
  printf '"leak_state":"%s","blocked":%s,"recoverable":%s,"egress_ip":"%s","egress_loc":"%s","dns_ip":"%s","dns_geo":"%s","rx_bps":%s,"tx_bps":%s' \
    "$state" "$blocked" "$recoverable" "$ip" "$loc" "$dns_ip" "$dns_geo" "$rx" "$tx"
}

direct_dns_on() {
    mkdir -p "$DIRECT_DIR"
    [ -f "$DIRECT_DIR/adguardhome.yaml.bak" ] || cp "$ADGUARD_YAML" "$DIRECT_DIR/adguardhome.yaml.bak"
    # Use the WAN/DHCP resolvers, not a public CN resolver: some public CN
    # resolvers return poisoned/incorrect whoer.net addresses. The upstream WAN/WAN
    # path resolves whoer correctly.
    wan_dns=$(awk '$1 == "nameserver" && $2 !~ /^127\./ && $2 !~ /^::1$/ && $2 !~ /^f[de]/ {print $2}' /tmp/resolv.conf.d/resolv.conf.auto 2>/dev/null | head -4)
    [ -n "$wan_dns" ] || wan_dns="192.168.1.1"
    awk -v dns="$wan_dns" '
      BEGIN { up=0 }
      /^  upstream_dns:/ {
        print
        n=split(dns,a," ")
        for(i=1;i<=n;i++) print "    - " a[i]
        up=1
        next
      }
      up && /^  [^ ]/ { up=0; print; next }
      up { next }
      { print }
    ' "$DIRECT_DIR/adguardhome.yaml.bak" > "$ADGUARD_YAML.tmp"
    mv "$ADGUARD_YAML.tmp" "$ADGUARD_YAML"
    "$ADGUARD_INIT" restart >/dev/null 2>&1 || true
}

direct_dns_off() {
    if [ -f "$DIRECT_DIR/adguardhome.yaml.bak" ]; then
        cp "$DIRECT_DIR/adguardhome.yaml.bak" "$ADGUARD_YAML"
        rm -f "$DIRECT_DIR/adguardhome.yaml.bak"
        "$ADGUARD_INIT" restart >/dev/null 2>&1 || true
    fi
}


# ---- User-supplied VPS provider helpers ----
vps_cfg() {
  local c
  c=$(uci_get openclash.config.config_path)
  if [ -n "$c" ] && [ -f "$c" ]; then printf '%s' "$c"; else printf '%s' "/etc/openclash/config/config.yaml"; fi
}
vps_b64() { printf '%s' "$1" | base64 | tr -d '\n'; }
vps_logs() {
  cat /tmp/oc-vps-validate.log /tmp/oc-vps-restart.log 2>/dev/null | tail -40
}
vps_fail() {
  printf '{"ok":false,"error":"%s","log_b64":"%s"}\n' "$1" "$(vps_b64 "$(vps_logs)")"
}
vps_write_placeholder() {
  cat <<'VPS_PLACEHOLDER_EOF'
# OpenClash Link user-supplied VPS nodes provider.
# No real credentials are bundled. Replace this placeholder with your own nodes.
proxies:
  - name: VPS-待填写
    type: socks5
    server: 127.0.0.1
    port: 1080
    udp: false
VPS_PLACEHOLDER_EOF
}
vps_ensure() {
  mkdir -p "$(dirname "$VPS_RUNTIME_FILE")" 2>/dev/null || true
  if [ ! -f "$VPS_CANON_FILE" ] && [ ! -f "$VPS_RUNTIME_FILE" ]; then vps_write_placeholder > "$VPS_CANON_FILE"; fi
  if [ ! -f "$VPS_CANON_FILE" ] && [ -f "$VPS_RUNTIME_FILE" ]; then cp "$VPS_RUNTIME_FILE" "$VPS_CANON_FILE"; fi
  if [ ! -f "$VPS_RUNTIME_FILE" ] && [ -f "$VPS_CANON_FILE" ]; then cp "$VPS_CANON_FILE" "$VPS_RUNTIME_FILE"; fi
  chmod 600 "$VPS_CANON_FILE" "$VPS_RUNTIME_FILE" 2>/dev/null || true
}
vps_config_migrated() {
  local cfg
  cfg=$(vps_cfg)
  [ -f "$cfg" ] || return 1
  grep -q '^proxy-providers:' "$cfg" || return 1
  grep -q '^  vps-provider:' "$cfg" || return 1
  grep -A8 'name: VPS-Select' "$cfg" | grep -q 'vps-provider' || return 1
  return 0
}
vps_read_body() {
  local len tmp actual
  len=${CONTENT_LENGTH:-0}
  case "$len" in ''|*[!0-9]*) len=0;; esac
  [ "$len" -gt 0 ] && [ "$len" -le "$VPS_MAX_BODY" ] || return 1
  tmp=$(mktemp /tmp/oc-vps-body.XXXXXX) || return 1
  dd if=/dev/stdin of="$tmp" bs=4096 count=$(( (len + 4095) / 4096 )) 2>/dev/null || true
  actual=$(wc -c < "$tmp" | tr -d ' ')
  if [ "$actual" -le 0 ]; then rm -f "$tmp"; return 1; fi
  printf '%s' "$tmp"
}
vps_normalize() {
  local in out
  in=$1; out=$2
  tr -d '\r' < "$in" > "$in.crlf" || return 1
  if grep -qE '^proxies:[[:space:]]*$' "$in.crlf"; then
    awk 'BEGIN{inside=0} /^proxies:[[:space:]]*$/ {inside=1; print; next} inside { if ($0 ~ /^[^[:space:]#-]/) {exit} print }' "$in.crlf" > "$out" || return 1
  elif grep -qE '^[[:space:]]*-[[:space:]]+name:[[:space:]]*' "$in.crlf"; then
    { echo 'proxies:'; sed 's/^/  /' "$in.crlf"; } > "$out" || return 1
  else
    return 1
  fi
  grep -qE '^[[:space:]]*-[[:space:]]+name:[[:space:]]*' "$out" || return 1
  return 0
}
vps_validate_provider() {
  local provider cfg tmpprov tmpcfg rc
  : > /tmp/oc-vps-validate.log
  provider=$1
  cfg=$(vps_cfg)
  [ -f "$cfg" ] || return 1
  tmpprov=/etc/openclash/.vps-validate.$$.yaml
  tmpcfg=/tmp/oc-vps-cfg.$$.yaml
  cp "$provider" "$tmpprov" || return 1
  # Validate proxy definitions directly. Mihomo -t does not fully validate
  # proxy-provider node types, so wrap the provider's proxies in a minimal config.
  {
    echo 'mode: rule'
    echo 'log-level: warning'
    cat "$provider"
    echo 'rules:'
    echo '  - MATCH,DIRECT'
  } > "$tmpcfg" || { rm -f "$tmpcfg" "$tmpprov"; return 1; }
  "$VPS_CORE" -t -f "$tmpcfg" -d /etc/openclash > /tmp/oc-vps-validate.log 2>&1
  rc=$?
  rm -f "$tmpcfg" "$tmpprov"
  return $rc
}
vps_api() { curl -s -m 5 -H "Authorization: Bearer $SECRET" "$API$1" 2>/dev/null; }
vps_read_state() {
  local raw all now
  raw=$(vps_api /proxies/VPS-Select)
  all=$(printf '%s' "$raw" | jsonfilter -e '@.all' 2>/dev/null)
  now=$(printf '%s' "$raw" | jsonfilter -e '@.now' 2>/dev/null)
  case "$all" in \[*\]) ;; *) all="[]";; esac
  VPS_ALL="$all"
  VPS_NOW="$now"
  [ -n "$now" ] || return 1
  [ "$all" != "[]" ] || return 1
  return 0
}
vps_verify() {
  local expected i
  expected=$1
  i=0
  while [ "$i" -lt 45 ]; do
    if vps_read_state; then
      if [ "$expected" = "1" ]; then
        printf '%s' "$VPS_ALL" | grep -q 'VPS-待填写' && return 0
      else
        printf '%s' "$VPS_ALL" | grep -q 'VPS-待填写' || return 0
      fi
    fi
    sleep 1
    i=$((i+1))
  done
  return 1
}
vps_placeholder_flag() {
  if grep -q 'VPS-待填写' "$VPS_RUNTIME_FILE" 2>/dev/null; then printf 'true'; else printf 'false'; fi
}
vps_ok_json() {
  local log
  log=$(vps_logs)
  printf '{"ok":true,"all":%s,"now_b64":"%s","placeholder":%s,"log_b64":"%s"}\n' \
    "${VPS_ALL:-[]}" "$(vps_b64 "${VPS_NOW:-}")" "$(vps_placeholder_flag)" "$(vps_b64 "$log")"
}
vps_restart() {
  : > /tmp/oc-vps-validate.log
  "$OC_RESTART" restart >/tmp/oc-vps-restart.log 2>&1
}

case "$action" in
  status)
    pm=$(uci_get openclash.config.proxy_mode)
    em=$(uci_get openclash.config.en_mode)
    om=$(uci_get openclash.config.operation_mode)
    cn=$(uci_get openclash.config.china_ip_route)
    sn=$(uci_get openclash.config.enable_meta_sniffer)
    dns=$(uci_get openclash.config.enable_redirect_dns)
    st=$(uci_get openclash.config.stream_auto_select)
    cm=$(core_mode)
    tun_up=false
    ip link show utun >/dev/null 2>&1 && tun_up=true
    direct=false
    if [ -f /tmp/oc-direct.active ]; then
      direct=true
      pm=direct
      cm=stopped
    fi
    printf '{"ok":true,"proxy_mode":"%s","core_mode":"%s","en_mode":"%s","operation_mode":"%s","china_ip_route":"%s","sniffer":"%s","dns_proxy":"%s","stream":"%s","tun_up":%s,"direct":%s,%s}\n' \
      "$pm" "$cm" "$em" "$om" "$cn" "$sn" "$dns" "$st" "$tun_up" "$direct" "$(leak_status_json)"
    ;;
  lg_get)
    printf '{"ok":true,"allow_ips":['
    first=1
    [ -f /etc/leakguard/allow_ips ] && while read -r x; do
      [ -n "$x" ] || continue
      [ "$first" -eq 1 ] || printf ','; first=0
      printf '"%s"' "$x"
    done < /etc/leakguard/allow_ips
    printf '],"block_ips":['
    first=1
    [ -f /etc/leakguard/block_ips ] && while read -r x; do
      [ -n "$x" ] || continue
      [ "$first" -eq 1 ] || printf ','; first=0
      printf '"%s"' "$x"
    done < /etc/leakguard/block_ips
    printf '],"leases":['
    first=1
    [ -f /tmp/dhcp.leases ] && while read -r exp mac ip host rest; do
      [ -n "$ip" ] || continue
      host=$(printf '%s' "$host" | tr -d '"\\' | cut -c1-64)
      [ "$first" -eq 1 ] || printf ','; first=0
      printf '{"ip":"%s","mac":"%s","host":"%s"}' "$ip" "$mac" "$host"
    done < /tmp/dhcp.leases
    printf ']}\n'
    ;;
  lg_set)
    mkdir -p /etc/leakguard
    write_ips() {
      f=$1; csv=$2
      : > "$f"
      oldifs=$IFS; IFS=','
      for item in $csv; do
        item=$(printf '%s' "$item" | tr -d ' ')
        case "$item" in
          ''|*[!0-9A-Fa-f:.]*) continue;;
        esac
        printf '%s\n' "$item" >> "$f"
      done
      IFS=$oldifs
    }
    write_ips /etc/leakguard/allow_ips "$(q allow_ips)"
    write_ips /etc/leakguard/block_ips "$(q block_ips)"
    "$LEAKGUARD_BIN" apply >/dev/null 2>&1 || true
    printf '{"ok":true,"action":"lg_set"}\n'
    ;;
  acl_get)
    mode=$(uci_get openclash.config.lan_ac_mode); [ -n "$mode" ] || mode=0
    out_mode=black; [ "$mode" = "1" ] && out_mode=white
    printf '{"ok":true,"mode":"%s","black_ips":[' "$out_mode"
    first=1
    for x in $(uci -q get openclash.config.lan_ac_black_ips 2>/dev/null); do
      [ "$first" -eq 1 ] || printf ','; first=0
      printf '"%s"' "$x"
    done
    printf '],"black_macs":['
    first=1
    for x in $(uci -q get openclash.config.lan_ac_black_macs 2>/dev/null); do
      [ "$first" -eq 1 ] || printf ','; first=0
      printf '"%s"' "$x"
    done
    printf '],"white_ips":['
    first=1
    for x in $(uci -q get openclash.config.lan_ac_white_ips 2>/dev/null); do
      [ "$first" -eq 1 ] || printf ','; first=0
      printf '"%s"' "$x"
    done
    printf '],"white_macs":['
    first=1
    for x in $(uci -q get openclash.config.lan_ac_white_macs 2>/dev/null); do
      [ "$first" -eq 1 ] || printf ','; first=0
      printf '"%s"' "$x"
    done
    printf '],"leases":['
    first=1
    [ -f /tmp/dhcp.leases ] && while read -r exp mac ip host rest; do
      [ -n "$ip" ] || continue
      host=$(printf '%s' "$host" | tr -d '"\\' | cut -c1-64)
      [ "$first" -eq 1 ] || printf ','; first=0
      printf '{"ip":"%s","mac":"%s","host":"%s"}' "$ip" "$mac" "$host"
    done < /tmp/dhcp.leases
    printf ']}\n'
    ;;
  acl_set)
    mode=$(q mode); [ "$mode" = "white" ] && mode=1 || mode=0
    set_list() {
      key=$1; csv=$2
      uci -q delete "openclash.config.$key" 2>/dev/null || true
      oldifs=$IFS; IFS=','
      for item in $csv; do
        item=$(printf '%s' "$item" | tr -d ' ')
        case "$item" in
          ''|*[!0-9A-Fa-f:./]*) continue;;
        esac
        uci add_list "openclash.config.$key=$item" 2>/dev/null || true
      done
      IFS=$oldifs
    }
    set_list lan_ac_black_ips "$(q black_ips)"
    set_list lan_ac_black_macs "$(q black_macs)"
    set_list lan_ac_white_ips "$(q white_ips)"
    set_list lan_ac_white_macs "$(q white_macs)"
    uci set openclash.config.lan_ac_mode="$mode"
    uci commit openclash
    [ "$(uci_get openclash.config.enable)" = "1" ] && setsid /etc/init.d/openclash restart >/tmp/oc-acl-restart.log 2>&1 &
    printf '{"ok":true,"mode":"%s"}\n' "$([ "$mode" = "1" ] && echo white || echo black)"
    ;;
  config_use)
    name=$(q name)
    case "$name" in ''|*[!A-Za-z0-9._-]*) printf '{"ok":false,"error":"bad config name"}\n'; exit 0;; esac
    target=/etc/openclash/config/$name.yaml
    [ -f "$target" ] || { printf '{"ok":false,"error":"config not found"}\n'; exit 0; }
    uci set openclash.config.config_path="$target"
    uci commit openclash
    if [ "$(uci_get openclash.config.enable)" = "1" ]; then
      setsid /etc/init.d/openclash restart >/tmp/oc-config-use-restart.log 2>&1 &
    fi
    printf '{"ok":true,"name":"%s","restarting":%s}\n' "$name" "$([ "$(uci_get openclash.config.enable)" = "1" ] && echo true || echo false)"
    ;;
  config_list)
    active_path=$(uci_get openclash.config.config_path)
    cfg_dir=/etc/openclash/config
    printf '{"ok":true,"active":"%s","configs":[' "${active_path##*/}"
    first=1
    for f in "$cfg_dir"/*.yaml; do
      [ -f "$f" ] || continue
      name=${f##*/}; name=${name%.yaml}
      size=$(wc -c < "$f" 2>/dev/null | tr -d ' '); [ -n "$size" ] || size=0
      mtime=$(date -r "$f" '+%Y-%m-%d %H:%M' 2>/dev/null)
      active=false; [ "$f" = "$active_path" ] && active=true
      [ "$first" -eq 1 ] || printf ','
      first=0
      printf '{"name":"%s","size":%s,"mtime":"%s","active":%s}' "$name" "$size" "$mtime" "$active"
    done
    printf ']}\n'
    ;;
  check)
    "$LEAKGUARD_BIN" check >/dev/null 2>&1 || true
    ip=$(jget '@.egress_ip'); loc=$(jget '@.egress_loc')
    dns_txt=$(jget '@.dns_geo'); dns_ip=$(jget '@.dns_ip')
    printf '{"ok":true,"ip":"%s","loc":"%s","dns_txt":"%s","dns_google":"%s"}\n' \
      "$ip" "$loc" "$dns_txt" "$dns_ip"
    ;;
  allow)
    "$LEAKGUARD_BIN" allow >/dev/null 2>&1 || true
    printf '{"ok":true,"action":"allow"}\n'
    ;;
  block)
    "$LEAKGUARD_BIN" block >/dev/null 2>&1 || true
    printf '{"ok":true,"action":"block"}\n'
    ;;
  direct_on)
    mkdir -p /tmp/oc-direct
    current_mode=$(uci_get openclash.config.proxy_mode)
    if [ "$current_mode" = "direct" ]; then
      [ -f /tmp/oc-direct/proxy_mode ] || echo rule > /tmp/oc-direct/proxy_mode
    else
      echo "$current_mode" > /tmp/oc-direct/proxy_mode
    fi
    uci_get openclash.config.en_mode > /tmp/oc-direct/en_mode
    uci_get openclash.config.operation_mode > /tmp/oc-direct/operation_mode
    touch /tmp/oc-direct.active
    uci set openclash.config.proxy_mode=direct
    uci commit openclash
    /usr/sbin/leakguard direct 1 >/dev/null 2>&1 || true
    ( direct_dns_on; /etc/init.d/openclash stop ) >/tmp/oc-control-direct-on.log 2>&1 &
    printf '{"ok":true,"action":"direct_on","background":true}\n'
    ;;
  direct_off)
    if [ -f /tmp/oc-direct/proxy_mode ]; then
      restore_mode=$(cat /tmp/oc-direct/proxy_mode)
      [ "$restore_mode" = "direct" ] && restore_mode=rule
      uci set openclash.config.proxy_mode="$restore_mode"
    else
      uci set openclash.config.proxy_mode=rule
    fi
    if [ -f /tmp/oc-direct/en_mode ]; then
      uci set openclash.config.en_mode="$(cat /tmp/oc-direct/en_mode)"
    fi
    if [ -f /tmp/oc-direct/operation_mode ]; then
      uci set openclash.config.operation_mode="$(cat /tmp/oc-direct/operation_mode)"
    fi
    uci set openclash.config.enable=1
    uci commit openclash
    rm -f /tmp/oc-direct.active
    /usr/sbin/leakguard direct 0 >/dev/null 2>&1 || true
    ( direct_dns_off; /etc/init.d/openclash start ) >/tmp/oc-control-direct-off.log 2>&1 &
    printf '{"ok":true,"action":"direct_off","background":true}\n'
    ;;
  run_mode)
    mode=$(q value)
    case "$mode" in enhanced|tun|mixed) ;; *) printf '{"ok":false,"error":"bad run mode"}\n'; exit 0;; esac
    current_proxy=$(uci_get openclash.config.proxy_mode)
    if [ "$current_proxy" = "direct" ] || [ -f /tmp/oc-direct.active ]; then
      printf '{"ok":false,"error":"请先退出直连模式"}\n'; exit 0
    fi
    old_en=$(uci_get openclash.config.en_mode)
    old_stack=$(uci_get openclash.config.stack_type)
    old_enable=$(uci_get openclash.config.enable)
    base_en="$old_en"
    case "$base_en" in redir-host*) base_en=redir-host;; *) base_en=fake-ip;; esac
    case "$mode" in
      enhanced) target="$base_en";;
      tun) target="$base_en-tun";;
      mixed) target="$base_en-mix";;
    esac
    state=/tmp/oc-runmode.state
    printf '%s\n%s\n%s\n%s\n' "$old_en" "$old_stack" "$old_enable" "$mode" > "$state"
    uci set openclash.config.enable=1
    uci set openclash.config.en_mode="$target"
    uci set openclash.config.operation_mode="${base_en}"
    if [ "$mode" = "tun" ] || [ "$mode" = "mixed" ]; then
      uci set openclash.config.stack_type=gvisor
    fi
    uci commit openclash
    rm -f /tmp/openclash.change
    touch "$(uci_get openclash.config.config_path)"
    setsid "$OC_RESTART" restart >/tmp/oc-control-run-mode.log 2>&1 &
    if [ "$mode" = "tun" ] || [ "$mode" = "mixed" ]; then
      (
        sleep 55
        if ! ip link show utun >/dev/null 2>&1; then
          uci set openclash.config.en_mode="$old_en"
          uci set openclash.config.enable="${old_enable:-0}"
          if [ -n "$old_stack" ]; then uci set openclash.config.stack_type="$old_stack"; else uci delete openclash.config.stack_type; fi
          uci commit openclash
          rm -f /tmp/openclash.change
          "$OC_RESTART" restart >/tmp/oc-control-run-mode-rollback.log 2>&1 &
          echo "TUN failed; rolled back" > /tmp/oc-runmode.rollback
        fi
      ) >/dev/null 2>&1 &
    fi
    printf '{"ok":true,"action":"run_mode","mode":"%s","en_mode":"%s","restarting":true}\n' "$mode" "$target"
    ;;
  config_save)
    name=$(q name)
    case "$name" in
      ''|*[!A-Za-z0-9._-]*) printf '{"ok":false,"error":"bad config name"}\n'; exit 0;;
    esac
    [ "${#name}" -le 48 ] || { printf '{"ok":false,"error":"name too long"}\n'; exit 0; }
    len=${CONTENT_LENGTH:-0}
    case "$len" in ''|*[!0-9]*) len=0;; esac
    [ "$len" -gt 0 ] && [ "$len" -le 2097152 ] || { printf '{"ok":false,"error":"bad body size"}\n'; exit 0; }
    tmp_body=$(mktemp /tmp/oc-config-body.XXXXXX) || { printf '{"ok":false,"error":"temp failed"}\n'; exit 0; }
    dd if=/dev/stdin of="$tmp_body" bs=4096 count=$(( (len + 4095) / 4096 )) 2>/dev/null || true
    actual=$(wc -c < "$tmp_body" | tr -d ' ')
    if [ "$actual" -lt 16 ] || ! grep -qE '^[[:space:]]*proxies:' "$tmp_body"; then
      rm -f "$tmp_body"; printf '{"ok":false,"error":"not a clash config"}\n'; exit 0
    fi
    cfg_dir=/etc/openclash/config
    mkdir -p "$cfg_dir"
    old_path=$(uci_get openclash.config.config_path)
    old_backup=/tmp/oc-config-old.$$
    [ -n "$old_path" ] && [ -f "$old_path" ] && cp "$old_path" "$old_backup" || true
    target="$cfg_dir/$name.yaml"
    cp "$tmp_body" "$target.tmp.$$" && mv "$target.tmp.$$" "$target" || {
      rm -f "$tmp_body"; printf '{"ok":false,"error":"write failed"}\n'; exit 0
    }
    rm -f "$tmp_body"
    uci set openclash.config.config_path="$target" || true
    uci commit openclash 2>/dev/null || true
    if [ -n "$old_path" ] && [ "$old_path" != "$target" ] && [ "$(uci_get openclash.config.enable)" = "1" ]; then
      setsid sh -c 'sleep 30; if ! curl -s -m 4 http://127.0.0.1:9090/configs >/dev/null 2>&1; then uci set openclash.config.config_path="'"$old_path"'"; uci commit openclash; /etc/init.d/openclash restart >/dev/null 2>&1; fi' >/tmp/oc-config-rollback.log 2>&1 &
    fi
    setsid "$OC_RESTART" restart >/tmp/oc-control-config-restart.log 2>&1 &
    printf '{"ok":true,"name":"%s","path":"%s","restarting":true}\n' "$name" "$target"
    ;;
  vps_get)
    vps_ensure
    vps_config_migrated || { vps_fail "VPS provider 未初始化（配置缺少 vps-provider）"; exit 0; }
    vps_read_state || { vps_fail "VPS-Select 不可用或没有节点"; exit 0; }
    yaml_b64=$(base64 "$VPS_RUNTIME_FILE" | tr -d '\n')
    log=$(vps_logs)
    printf '{"ok":true,"yaml_b64":"%s","all":%s,"now_b64":"%s","placeholder":%s,"log_b64":"%s"}\n' \
      "$yaml_b64" "$VPS_ALL" "$(vps_b64 "$VPS_NOW")" "$(vps_placeholder_flag)" "$(vps_b64 "$log")"
    ;;
  vps_status)
    vps_ensure
    vps_config_migrated || { vps_fail "VPS provider 未初始化（配置缺少 vps-provider）"; exit 0; }
    vps_read_state || { vps_fail "VPS-Select 不可用或没有节点"; exit 0; }
    log=$(vps_logs)
    printf '{"ok":true,"all":%s,"now_b64":"%s","placeholder":%s,"log_b64":"%s"}\n' \
      "$VPS_ALL" "$(vps_b64 "$VPS_NOW")" "$(vps_placeholder_flag)" "$(vps_b64 "$log")"
    ;;
  vps_validate)
    vps_ensure
    vps_config_migrated || { vps_fail "VPS provider 未初始化（配置缺少 vps-provider）"; exit 0; }
    body=$(vps_read_body) || { vps_fail "请求体为空或过大"; exit 0; }
    norm=/tmp/oc-vps-norm.$$.yaml
    if ! vps_normalize "$body" "$norm"; then rm -f "$body" "$norm"; vps_fail "YAML 无法解析为 proxies 列表"; exit 0; fi
    if vps_validate_provider "$norm"; then
      log=$(vps_logs); ph=0; grep -q 'VPS-待填写' "$norm" && ph=1
      rm -f "$body" "$norm"
      printf '{"ok":true,"placeholder":%s,"log_b64":"%s"}\n' "$([ "$ph" = 1 ] && echo true || echo false)" "$(vps_b64 "$log")"
    else
      rm -f "$body" "$norm"; vps_fail "Mihomo 校验失败"; exit 0
    fi
    ;;
  vps_save)
    vps_ensure
    vps_config_migrated || { vps_fail "VPS provider 未初始化（配置缺少 vps-provider）"; exit 0; }
    body=$(vps_read_body) || { vps_fail "请求体为空或过大"; exit 0; }
    norm=/tmp/oc-vps-norm.$$.yaml
    if ! vps_normalize "$body" "$norm"; then rm -f "$body" "$norm"; vps_fail "YAML 无法解析为 proxies 列表"; exit 0; fi
    if ! vps_validate_provider "$norm"; then rm -f "$body" "$norm"; vps_fail "Mihomo 校验失败"; exit 0; fi
    cp "$VPS_RUNTIME_FILE" "$VPS_BACKUP_FILE" || { rm -f "$body" "$norm"; vps_fail "备份 VPS provider 失败"; exit 0; }
    cp "$norm" "$VPS_RUNTIME_FILE" || { rm -f "$body" "$norm"; vps_fail "写入 VPS provider 失败"; exit 0; }
    cp "$norm" "$VPS_CANON_FILE" || true
    chmod 600 "$VPS_RUNTIME_FILE" "$VPS_CANON_FILE" 2>/dev/null || true
    expected=0; grep -q 'VPS-待填写' "$norm" && expected=1
    rm -f "$body" "$norm"
    vps_restart
    if vps_verify "$expected"; then
      vps_ok_json
    else
      cp "$VPS_BACKUP_FILE" "$VPS_RUNTIME_FILE" 2>/dev/null || true
      cp "$VPS_BACKUP_FILE" "$VPS_CANON_FILE" 2>/dev/null || true
      chmod 600 "$VPS_RUNTIME_FILE" "$VPS_CANON_FILE" 2>/dev/null || true
      old_expected=0; grep -q 'VPS-待填写' "$VPS_BACKUP_FILE" 2>/dev/null && old_expected=1
      vps_restart
      vps_verify "$old_expected" || true
      vps_fail "重启或 API 校验失败，已自动回滚"
    fi
    ;;
  vps_rollback)
    vps_ensure
    vps_config_migrated || { vps_fail "VPS provider 未初始化（配置缺少 vps-provider）"; exit 0; }
    [ -f "$VPS_BACKUP_FILE" ] || { vps_fail "没有可回滚的 VPS 备份"; exit 0; }
    cp "$VPS_BACKUP_FILE" "$VPS_RUNTIME_FILE" || { vps_fail "回滚写入失败"; exit 0; }
    cp "$VPS_BACKUP_FILE" "$VPS_CANON_FILE" || true
    chmod 600 "$VPS_RUNTIME_FILE" "$VPS_CANON_FILE" 2>/dev/null || true
    expected=0; grep -q 'VPS-待填写' "$VPS_BACKUP_FILE" && expected=1
    vps_restart
    if vps_verify "$expected"; then vps_ok_json; else vps_fail "回滚后重启/API 校验失败"; fi
    ;;
  set)
    case "$key" in
      proxy_mode)
        case "$value" in rule|global|direct) ;; *) printf '{"ok":false,"error":"bad proxy_mode"}\n'; exit 0;; esac
        uci set openclash.config.proxy_mode="$value" ;;
      en_mode)
        case "$value" in redir-host|redir-host-tun|redir-host-mix|fake-ip|fake-ip-tun|fake-ip-mix) ;; *) printf '{"ok":false,"error":"bad en_mode"}\n'; exit 0;; esac
        uci set openclash.config.en_mode="$value"
        case "$value" in fake-ip*) uci set openclash.config.operation_mode="fake-ip";; *) uci set openclash.config.operation_mode="redir-host";; esac ;;
      china_ip_route)
        case "$value" in 0|1|2) ;; *) printf '{"ok":false,"error":"bad china_ip_route"}\n'; exit 0;; esac
        uci set openclash.config.china_ip_route="$value" ;;
      sniffer)
        case "$value" in 0|1) ;; *) printf '{"ok":false,"error":"bad sniffer"}\n'; exit 0;; esac
        uci set openclash.config.enable_meta_sniffer="$value"
        uci set openclash.config.enable_meta_sniffer_pure_ip="$value" ;;
      dns_proxy)
        case "$value" in 0|1|2) ;; *) printf '{"ok":false,"error":"bad dns_proxy"}\n'; exit 0;; esac
        uci set openclash.config.enable_redirect_dns="$value"
        uci set openclash.config.redirect_dns="0" ;;
      stream)
        case "$value" in 0|1) ;; *) printf '{"ok":false,"error":"bad stream"}\n'; exit 0;; esac
        uci set openclash.config.stream_auto_select="$value" ;;
      *) printf '{"ok":false,"error":"unknown key"}\n'; exit 0 ;;
    esac
    uci commit openclash
    if [ "$key" = "proxy_mode" ] && [ "$value" = "global" ]; then
      # GLOBAL is Mihomo's built-in selector for global mode. A persisted
      # selection may still be an old airport node; prefer the VPS group.
      cat >/tmp/oc-select-global.sh <<GLOBALSH
#!/bin/sh
for i in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15; do
  if curl -s -m 3 -H "Authorization: Bearer $SECRET" "$API/configs" >/dev/null 2>&1; then break; fi
  sleep 1
done
for g in Main-Select VPS-Select Airport-Select; do
  code=\$(curl -s -m 5 -o /dev/null -w '%{http_code}' -X PUT \
    -H "Authorization: Bearer $SECRET" -H 'Content-Type: application/json' \
    --data "{\"name\":\"\$g\"}" "$API/proxies/GLOBAL")
  if [ "\$code" = "200" ] || [ "\$code" = "204" ]; then
    echo "\$g" >/tmp/oc-global-group
    break
  fi
done
GLOBALSH
      chmod 700 /tmp/oc-select-global.sh
      setsid /tmp/oc-select-global.sh >/tmp/oc-global-select.log 2>&1 &
    fi
    setsid "$OC_RESTART" restart >/tmp/oc-control-restart.log 2>&1 &
    printf '{"ok":true,"restarting":true,"key":"%s","value":"%s"}\n' "$key" "$value"
    ;;
  *)
    printf '{"ok":false,"error":"unknown action"}\n'
    ;;
esac
