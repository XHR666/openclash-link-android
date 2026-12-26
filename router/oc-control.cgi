#!/bin/sh
# OpenClash Link Unified Control Endpoint v2 (LAN-only, Header/Bearer/legacy-query Token).
# Works across ALL modes: Kernel AWG, Pure Hysteria2, Airport, Direct.
# Also serves Style B OpenWrt Mobile Management APIs.

umask 077

TOKEN_FILE=${LEAKGUARD_TOKEN_FILE:-/etc/leakguard.token}
LEAK_CONF=${LEAKGUARD_CONF:-/etc/leakguard.conf}
OC_CFG_FALLBACK=${LEAKGUARD_OC_CFG_FILE:-/etc/openclash/config/config.yaml}
LEAK_STATUS=${LEAKGUARD_STATUS_FILE:-/tmp/leakguard/status.json}
LEAKGUARD_BIN=${LEAKGUARD_BIN:-/usr/sbin/leakguard}
MODE_MGR=${OC_MODE_MANAGER:-/usr/sbin/oc-mode-manager}
AWG_MGR=${OC_AWG_MANAGER:-/usr/sbin/oc-awg-manager}
AIRPORT_MGR=${OC_AIRPORT_MANAGER:-/usr/sbin/oc-airport-manager}
OC_RESTART=${OC_RESTART:-/etc/init.d/openclash}
VPS_CANON_FILE=${VPS_PROVIDER_CANON_FILE:-/etc/openclash/vps-nodes.yaml}
VPS_RUNTIME_FILE=${VPS_PROVIDER_RUNTIME_FILE:-/etc/openclash/proxy_provider/vps-nodes.yaml}
VPS_BACKUP_FILE=${VPS_PROVIDER_BACKUP_FILE:-/etc/openclash/vps-nodes.yaml.bak}
VPS_CORE=${CLASH_CORE:-/etc/openclash/core/clash_meta}
VPS_MAX_BODY=262144
API=${CLASH_API:-http://127.0.0.1:9090}

LIB_DIR=${OCLINK_LIB_DIR:-/usr/lib/oclink}
[ -f "$LIB_DIR/oc-json.sh" ] && . "$LIB_DIR/oc-json.sh"
[ -f "$(dirname "$0")/oc-json.sh" ] && . "$(dirname "$0")/oc-json.sh"

echo 'Content-Type: application/json; charset=utf-8'
echo 'Cache-Control: no-store'
echo

if [ "${REQUEST_METHOD:-GET}" = "OPTIONS" ]; then
  exit 0
fi

TOKEN=$(cat "$TOKEN_FILE" 2>/dev/null | tr -d '\r\n ' || true)
[ -n "$TOKEN" ] || { json_err "路由器控制 Token 未初始化" "NO_TOKEN"; exit 0; }

urldecode() {
  # Full RFC 3986 percent-decoding (handles UTF-8 Chinese/emoji node names and all punctuation)
  printf '%s' "$1" | awk '
    BEGIN {
      for (i = 0; i < 256; i++) hex[sprintf("%02X", i)] = sprintf("%c", i)
    }
    {
      s = $0
      gsub(/\+/, " ", s)
      out = ""
      while (match(s, /%[0-9A-Fa-f][0-9A-Fa-f]/)) {
        hx = toupper(substr(s, RSTART + 1, 2))
        if (hx == "00" || hx == "0A" || hx == "0D") ch = ""
        else ch = hex[hx]
        out = out substr(s, 1, RSTART - 1) ch
        s = substr(s, RSTART + 3)
      }
      printf "%s%s", out, s
    }
  '
}
q() {
  local raw="" pair oldifs="$IFS"
  IFS='&'
  for pair in ${QUERY_STRING:-}; do
    case "$pair" in
      "$1"=*) raw=${pair#*=}; break ;;
    esac
  done
  IFS="$oldifs"
  case "$raw" in
    *%*|*+*) urldecode "$raw" ;;
    *) printf '%s' "$raw" ;;
  esac
}

# Prefer header auth (X-OC-Token or Authorization: Bearer ...); fall back to legacy ?t=
req_token=""
if [ -n "${HTTP_X_OC_TOKEN:-}" ]; then
  req_token=${HTTP_X_OC_TOKEN%%[[:space:]]*}
elif [ -n "${HTTP_AUTHORIZATION:-}" ]; then
  case "$HTTP_AUTHORIZATION" in
    [Bb]earer\ *) req_token=${HTTP_AUTHORIZATION#* }; req_token=${req_token%%[[:space:]]*} ;;
    *) req_token=$(printf '%s' "$HTTP_AUTHORIZATION" | sed -n 's/^[Bb]earer[[:space:]]\{1,\}//p' | tr -d '\r\n ') ;;
  esac
fi
[ -n "$req_token" ] || req_token=$(q t)

if [ "$req_token" != "$TOKEN" ]; then
  json_err "bad token" "BAD_TOKEN" "auth" false false
  exit 0
fi

action=$(q action)

# Ultra-low-CPU single-process ucode fast-path for frequent read-only actions on OpenWrt 23.05+/25.12+.
# Automatically falls back to POSIX shell below if ucode is absent or OC_DISABLE_UCODE=1.
if [ "${OC_DISABLE_UCODE:-0}" != "1" ] && command -v ucode >/dev/null 2>&1; then
  FAST_UC=""
  [ -f "$LIB_DIR/oc-fast.uc" ] && FAST_UC="$LIB_DIR/oc-fast.uc"
  [ -z "$FAST_UC" ] && [ -f "$(dirname "$0")/oc-fast.uc" ] && FAST_UC="$(dirname "$0")/oc-fast.uc"
  if [ -n "$FAST_UC" ]; then
    case "$action" in
      mode_get|router_overview|router_interfaces|router_clients|router_wifi|router_dns|router_routing|router_firewall|router_services|router_backups|router_kernel_get|lg_get|config_list)
        if ucode "$FAST_UC" "$action" 2>/dev/null; then
          exit 0
        fi
        ;;
    esac
  fi
fi

key=$(q key)
value=$(q value)
uci_get() { uci -q get "$1" 2>/dev/null || true; }

vps_cfg() {
  local c
  c=$(uci_get openclash.config.config_path)
  if [ -n "$c" ] && [ -f "$c" ]; then printf '%s' "$c"; return; fi
  if [ -f "$OC_CFG_FALLBACK" ]; then printf '%s' "$OC_CFG_FALLBACK"; return; fi
  c=$(ls /etc/openclash/config/*.yaml 2>/dev/null | head -1 || true)
  [ -n "$c" ] && { printf '%s' "$c"; return; }
  printf '%s' "$OC_CFG_FALLBACK"
}
SECRET=""
case "$action" in
  status|vps_get|vps_status|vps_save|vps_rollback|run_mode|set)
    SECRET=$(uci_get openclash.config.dashboard_password)
    [ -n "$SECRET" ] || SECRET=$(sed -n 's/^secret:[[:space:]]*//p' "$(vps_cfg)" 2>/dev/null | head -1 | tr -d "\"'\r ")
    ;;
esac

core_mode() {
  curl -s -m 3 ${SECRET:+-H "Authorization: Bearer $SECRET"} "$API/configs" 2>/dev/null |
    sed -n 's/.*"mode":"\([^"]*\)".*/\1/p' | head -1
}
jget() {
  [ -f "$LEAK_STATUS" ] || { echo ""; return; }
  jsonfilter -i "$LEAK_STATUS" -e "$1" 2>/dev/null | head -1
}

read_body_to_file() {
  local max_bytes="${1:-$VPS_MAX_BODY}" len tmp actual
  len=${CONTENT_LENGTH:-0}
  case "$len" in ''|*[!0-9]*) len=0;; esac
  [ "$len" -gt 0 ] && [ "$len" -le "$max_bytes" ] || return 1
  tmp=$(mktemp /tmp/oc-body.XXXXXX) || return 1
  head -c "$len" > "$tmp" 2>/dev/null || true
  actual=$(wc -c < "$tmp" | tr -d ' ')
  if [ "$actual" -le 0 ]; then rm -f "$tmp"; return 1; fi
  printf '%s' "$tmp"
}

# ---- Legacy + Enhanced VPS provider helpers ----
vps_b64() { b64_encode_str "$1"; }
vps_logs() { cat /tmp/oc-vps-validate.log /tmp/oc-vps-restart.log 2>/dev/null | tail -40 | redact_secrets; }
vps_fail() {
  printf '{"ok":false,"error":%s,"code":"VPS_ERROR","log_b64":%s}\n' \
    "$(json_str "$1")" "$(json_str "$(vps_b64 "$(vps_logs)")")"
}
vps_write_placeholder() {
  cat <<'VPS_PLACEHOLDER_EOF'
# OpenClash Link user-supplied VPS nodes provider.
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
  return 0
}
vps_normalize() {
  local in="$1" out="$2"
  tr -d '\r' < "$in" > "$in.crlf" || return 1
  if grep -qE '^proxies:[[:space:]]*$' "$in.crlf"; then
    awk 'BEGIN{inside=0} /^proxies:[[:space:]]*$/ {inside=1; print; next} inside { if ($0 ~ /^[^[:space:]#-]/) {exit} print }' "$in.crlf" > "$out" || return 1
  elif grep -qE '^[[:space:]]*-[[:space:]]+name:[[:space:]]*' "$in.crlf"; then
    { echo 'proxies:'; sed 's/^/  /' "$in.crlf"; } > "$out" || return 1
  else
    rm -f "$in.crlf"
    return 1
  fi
  rm -f "$in.crlf"
  grep -qE '^[[:space:]]*-[[:space:]]+name:[[:space:]]*' "$out" || return 1
  return 0
}
vps_validate_provider() {
  local provider="$1" tmpcfg rc
  : > /tmp/oc-vps-validate.log
  [ -x "$VPS_CORE" ] || return 0
  tmpcfg=$(mktemp /tmp/oc-vps-cfg.XXXXXX) || return 1
  {
    echo 'mode: rule'
    echo 'log-level: warning'
    cat "$provider"
    echo 'rules:'
    echo '  - MATCH,DIRECT'
  } > "$tmpcfg" || return 1
  "$VPS_CORE" -t -f "$tmpcfg" -d /etc/openclash > /tmp/oc-vps-validate.log 2>&1
  rc=$?
  rm -f "$tmpcfg"
  return $rc
}
vps_list_yaml_names() {
  awk '/^[[:space:]]*-[[:space:]]+name:/ {
    sub(/^[[:space:]]*-[[:space:]]+name:[[:space:]]*/, "")
    gsub(/^["'"'"']|["'"'"'\r]+$/, "")
    if (n++) printf ","
    gsub(/\\/, "\\\\"); gsub(/"/, "\\\"")
    printf "\"%s\"", $0
  }' "$VPS_RUNTIME_FILE" 2>/dev/null
}
vps_api() { curl -s -m 4 ${SECRET:+-H "Authorization: Bearer $SECRET"} "$API$1" 2>/dev/null; }
vps_read_state() {
  local raw all now
  VPS_OC_RUNNING=false
  if pidof clash >/dev/null 2>&1 || pidof clash_meta >/dev/null 2>&1; then
    VPS_OC_RUNNING=true
    raw=$(vps_api /proxies/VPS-Select)
    all=$(printf '%s' "$raw" | jsonfilter -e '@.all' 2>/dev/null)
    now=$(printf '%s' "$raw" | jsonfilter -e '@.now' 2>/dev/null)
    case "$all" in \[*\]) ;; *) all="[]" ;; esac
    VPS_ALL="$all"
    VPS_NOW="$now"
    [ -n "$now" ] && [ "$all" != "[]" ] && return 0
  fi
  # Graceful fallback when in Kernel AWG mode: return parsed node names from YAML
  VPS_ALL="[$(vps_list_yaml_names)]"
  VPS_NOW=""
  return 0
}
vps_placeholder_flag() {
  grep -q 'VPS-待填写' "$VPS_RUNTIME_FILE" 2>/dev/null && printf 'true' || printf 'false'
}

leak_status_fields() {
  local state blocked recoverable ip loc dns_ip dns_geo dns_ok rx tx mode auto_blk auto_chk chk_int manual_blk hs_age mismatch dry_run
  state=$(jget '@.leak_state'); blocked=$(jget '@.blocked'); recoverable=$(jget '@.recoverable')
  ip=$(jget '@.egress_ip'); loc=$(jget '@.egress_loc'); dns_ip=$(jget '@.dns_ip'); dns_geo=$(jget '@.dns_geo')
  dns_ok=$(jget '@.dns_probe_ok')
  rx=$(jget '@.rx_bps'); tx=$(jget '@.tx_bps'); mode=$(jget '@.mode')
  auto_blk=$(jget '@.auto_block'); auto_chk=$(jget '@.auto_check'); chk_int=$(jget '@.check_interval')
  manual_blk=$(jget '@.manual_block'); hs_age=$(jget '@.awg_handshake_age')
  mismatch=$(jget '@.mismatch'); dry_run=$(jget '@.dry_run')
  [ -n "$state" ] || state="UNKNOWN"
  printf '"leak_state":%s,"blocked":%s,"manual_block":%s,"recoverable":%s,"auto_block":%s,"auto_check":%s,"check_interval":%s,"dry_run":%s,"mismatch":%s,"egress_ip":%s,"egress_loc":%s,"dns_ip":%s,"dns_geo":%s,"dns_probe_ok":%s,"rx_bps":%s,"tx_bps":%s,"awg_handshake_age":%s,"lg_mode":%s' \
    "$(json_str "$state")" "$(json_bool "$blocked")" "$(json_bool "$manual_blk")" "$(json_bool "$recoverable")" \
    "$(json_bool "$auto_blk")" "$(json_bool "${auto_chk:-1}")" "$(json_int "$chk_int" 30)" \
    "$(json_bool "$dry_run")" "$(json_bool "$mismatch")" \
    "$(json_str "$ip")" "$(json_str "$loc")" "$(json_str "$dns_ip")" "$(json_str "$dns_geo")" "$(json_bool "$dns_ok")" \
    "$(json_int "$rx" 0)" "$(json_int "$tx" 0)" "$(json_int "$hs_age" -1)" "$(json_str "$mode")"
}

# Lazy-load 700-line Style B OpenWrt module ONLY for router_* actions (keeps 4s mode_get/status polls ultra-light)
case "$action" in
  router_*)
    [ -f "$LIB_DIR/oc-openwrt.sh" ] && . "$LIB_DIR/oc-openwrt.sh"
    [ -f "$(dirname "$0")/oc-openwrt.sh" ] && . "$(dirname "$0")/oc-openwrt.sh"
    ;;
esac

case "$action" in
  # ---- Unified Status & Mode Management ----
  status)
    # Refresh stale/missing status if AWG is up and status file is from old OpenClash or missing
    if [ ! -f "$LEAK_STATUS" ] && [ -x "$LEAKGUARD_BIN" ]; then
      "$LEAKGUARD_BIN" check >/dev/null 2>&1 || true
    fi
    active_mode="direct"
    if [ -x "$MODE_MGR" ]; then
      mjson=$("$MODE_MGR" status 2>/dev/null || echo "")
      active_mode=$(printf '%s' "$mjson" | jsonfilter -e '@.mode' 2>/dev/null | head -1)
    fi
    [ -n "$active_mode" ] || active_mode="direct"
    pm=$(uci_get openclash.config.proxy_mode)
    em=$(uci_get openclash.config.en_mode)
    om=$(uci_get openclash.config.operation_mode)
    cn=$(uci_get openclash.config.china_ip_route)
    sn=$(uci_get openclash.config.enable_meta_sniffer)
    dns=$(uci_get openclash.config.enable_redirect_dns)
    st=$(uci_get openclash.config.stream_auto_select)
    cm=$(core_mode)
    tun_up=false; ip link show utun >/dev/null 2>&1 && tun_up=true
    awg_if_cfg=${AWG_IF:-awgtest}
    awg_up=false; ip link show "$awg_if_cfg" >/dev/null 2>&1 && awg_up=true
    oc_up=false; (pidof clash >/dev/null 2>&1 || pidof clash_meta >/dev/null 2>&1) && oc_up=true
    direct=false
    if [ "$active_mode" = "direct" ] || [ -f /tmp/oc-direct.active ]; then
      direct=true; pm=direct; cm=stopped
    elif [ "$active_mode" = "awg" ]; then
      pm=awg; cm=awg
    fi
    printf '{"ok":true,"api_version":2,"companion_version":"3.1.0","mode":%s,"awg_up":%s,"openclash_up":%s,"proxy_mode":%s,"core_mode":%s,"en_mode":%s,"operation_mode":%s,"china_ip_route":%s,"sniffer":%s,"dns_proxy":%s,"stream":%s,"tun_up":%s,"direct":%s,%s}\n' \
      "$(json_str "$active_mode")" "$awg_up" "$oc_up" "$(json_str "$pm")" "$(json_str "$cm")" \
      "$(json_str "$em")" "$(json_str "$om")" "$(json_str "$cn")" "$(json_str "$sn")" \
      "$(json_str "$dns")" "$(json_str "$st")" "$tun_up" "$direct" "$(leak_status_fields)"
    ;;
  mode_get)
    "$MODE_MGR" status
    ;;
  mode_task)
    "$MODE_MGR" task
    ;;
  mode_set)
    target=$(q mode); [ -n "$target" ] || target=$(q value)
    rmode=$(q run_mode); [ -n "$rmode" ] || rmode="enhanced"
    node=$(q node)
    "$MODE_MGR" switch "$target" "$rmode" "$node" async
    ;;
  mode_rollback)
    "$MODE_MGR" rollback
    ;;
  dns_hijack_on)
    confirm=$(q confirm)
    case "$confirm" in
      1|true) ;;
      *) json_err "开启 DNS 53 强制劫持需要确认 (confirm=1)" "CONFIRM_REQUIRED" "dns_hijack" false false; exit 0 ;;
    esac
    "$MODE_MGR" dns_hijack_on
    ;;

  # ---- LeakGuard Read-only Health, Settings, Manual Block ----
  check)
    "$LEAKGUARD_BIN" check >/dev/null 2>&1 || true
    ip=$(jget '@.egress_ip'); loc=$(jget '@.egress_loc')
    dns_txt=$(jget '@.dns_geo'); dns_ip=$(jget '@.dns_ip')
    printf '{"ok":true,"ip":%s,"loc":%s,"dns_txt":%s,"dns_google":%s,%s}\n' \
      "$(json_str "$ip")" "$(json_str "$loc")" "$(json_str "$dns_txt")" "$(json_str "$dns_ip")" "$(leak_status_fields)"
    ;;
  allow)
    "$LEAKGUARD_BIN" allow >/dev/null 2>&1 || true
    printf '{"ok":true,"action":"allow","blocked":false}\n'
    ;;
  block)
    # Blocking always requires explicit 2-step confirmation (confirm=1)
    confirm=$(q confirm)
    if [ "$confirm" != "1" ] && [ "$confirm" != "true" ]; then
      json_err "手动阻断需要二次确认 (confirm=1)" "CONFIRM_REQUIRED" "block" false false
      exit 0
    fi
    "$LEAKGUARD_BIN" block >/dev/null 2>&1 || true
    printf '{"ok":true,"action":"block","blocked":true,"manual_block":true}\n'
    ;;
  lg_config_get)
    [ -f "$LEAK_CONF" ] && . "$LEAK_CONF"
    printf '{"ok":true,"check_interval":%s,"auto_check":%s,"auto_block":%s,"dry_run":%s,"grace_seconds":%s,"allow_seconds":%s}\n' \
      "$(json_int "${CHECK_INTERVAL:-30}" 30)" "$(json_bool "${AUTO_CHECK:-1}")" \
      "$(json_bool "${AUTO_BLOCK:-0}")" "$(json_bool "${DRY_RUN:-0}")" \
      "$(json_int "${GRACE_SECONDS:-30}" 30)" "$(json_int "${ALLOW_SECONDS:-600}" 600)"
    ;;
  lg_config_set)
    ci=$(q check_interval)
    ac=$(q auto_check)
    ab=$(q auto_block)
    gs=$(q grace_seconds)
    as=$(q allow_seconds)
    if [ -n "$ci" ]; then
      case "$ci" in ''|*[!0-9]*) json_err "检测间隔必须为 5-3600 秒的整数" "BAD_INTERVAL"; exit 0;; esac
      if [ "$ci" -lt 5 ] || [ "$ci" -gt 3600 ]; then
        json_err "检测间隔必须在 5-3600 秒之间" "BAD_INTERVAL"; exit 0
      fi
    fi
    if [ -n "$gs" ]; then
      case "$gs" in ''|*[!0-9]*) json_err "宽限时间必须为 0-3600 秒的整数" "BAD_GRACE"; exit 0;; esac
      if [ "$gs" -gt 3600 ]; then
        json_err "宽限时间必须在 0-3600 秒之间" "BAD_GRACE"; exit 0
      fi
    fi
    if [ -n "$as" ]; then
      case "$as" in ''|*[!0-9]*) json_err "解除阻断放行时长必须为 30-86400 秒的整数" "BAD_ALLOW"; exit 0;; esac
      if [ "$as" -lt 30 ] || [ "$as" -gt 86400 ]; then
        json_err "解除阻断放行时长必须在 30-86400 秒之间" "BAD_ALLOW"; exit 0
      fi
    fi
    [ -f "$LEAK_CONF" ] || : > "$LEAK_CONF"
    set_kv() {
      awk -F'=' -v k="$1" -v v="$2" '
        BEGIN{f=0} $1==k {print k "=" v; f=1; next} {print} END{if(!f) print k "=" v}
      ' "$LEAK_CONF" > "$LEAK_CONF.tmp" && mv "$LEAK_CONF.tmp" "$LEAK_CONF" && chmod 600 "$LEAK_CONF"
    }
    [ -n "$ci" ] && set_kv CHECK_INTERVAL "$ci"
    [ -n "$gs" ] && set_kv GRACE_SECONDS "$gs"
    [ -n "$as" ] && set_kv ALLOW_SECONDS "$as"
    if [ -n "$ac" ]; then
      case "$ac" in 1|true) set_kv AUTO_CHECK 1 ;; 0|false) set_kv AUTO_CHECK 0 ;; esac
    fi
    if [ -n "$ab" ]; then
      case "$ab" in 1|true) set_kv AUTO_BLOCK 1 ;; 0|false) set_kv AUTO_BLOCK 0 ;; esac
    fi
    . "$LEAK_CONF"
    # Restart LeakGuard daemon if running so a shortened CHECK_INTERVAL takes effect immediately
    if [ -n "$ci" ] || [ -n "$ac" ]; then
      if [ -f /tmp/leakguard/pid ] && kill -0 "$(cat /tmp/leakguard/pid 2>/dev/null)" 2>/dev/null; then
        "$LEAKGUARD_BIN" stop >/dev/null 2>&1 || true
        "$LEAKGUARD_BIN" start >/dev/null 2>&1 || true
      fi
    fi
    printf '{"ok":true,"check_interval":%s,"auto_check":%s,"auto_block":%s,"grace_seconds":%s,"allow_seconds":%s}\n' \
      "$(json_int "${CHECK_INTERVAL:-30}" 30)" "$(json_bool "${AUTO_CHECK:-1}")" "$(json_bool "${AUTO_BLOCK:-0}")" \
      "$(json_int "${GRACE_SECONDS:-30}" 30)" "$(json_int "${ALLOW_SECONDS:-600}" 600)"
    ;;
  lg_get)
    printf '{"ok":true,"allow_ips":['
    first=1
    [ -f /etc/leakguard/allow_ips ] && while read -r x; do
      [ -n "$x" ] || continue
      [ "$first" -eq 1 ] || printf ','; first=0
      printf '%s' "$(json_str "$x")"
    done < /etc/leakguard/allow_ips
    printf '],"block_ips":['
    first=1
    [ -f /etc/leakguard/block_ips ] && while read -r x; do
      [ -n "$x" ] || continue
      [ "$first" -eq 1 ] || printf ','; first=0
      printf '%s' "$(json_str "$x")"
    done < /etc/leakguard/block_ips
    printf '],"leases":['
    first=1
    [ -f /tmp/dhcp.leases ] && while read -r exp mac ip host rest; do
      [ -n "$ip" ] || continue
      [ "$first" -eq 1 ] || printf ','; first=0
      printf '{"ip":%s,"mac":%s,"host":%s}' "$(json_str "$ip")" "$(json_str "$mac")" "$(json_str "$host")"
    done < /tmp/dhcp.leases
    printf ']}\n'
    ;;
  lg_set)
    mkdir -p /etc/leakguard
    write_ips() {
      f=$1; csv=$2; : > "$f"
      oldifs=$IFS; IFS=','
      for item in $csv; do
        item=$(printf '%s' "$item" | tr -d ' ')
        case "$item" in ''|*[!0-9A-Fa-f:./]*) continue;; esac
        printf '%s\n' "$item" >> "$f"
      done
      IFS=$oldifs
    }
    write_ips /etc/leakguard/allow_ips "$(q allow_ips)"
    write_ips /etc/leakguard/block_ips "$(q block_ips)"
    "$LEAKGUARD_BIN" apply >/dev/null 2>&1 || true
    printf '{"ok":true,"action":"lg_set"}\n'
    ;;

  # ---- Multi-Profile Kernel AWG VPS Management ----
  awg_profile_list)
    "$AWG_MGR" list
    ;;
  awg_profile_save)
    body=$(read_body_to_file "$VPS_MAX_BODY") || { json_err "请求体为空或过大" "BAD_BODY"; exit 0; }
    "$AWG_MGR" save < "$body"
    rm -f "$body"
    ;;
  awg_profile_delete)
    "$AWG_MGR" delete "$(q id)"
    ;;
  awg_profile_select)
    "$AWG_MGR" select "$(q id)"
    ;;
  awg_transport_get)
    "$AWG_MGR" transport_get
    ;;
  awg_transport_set)
    body=""
    if [ "${CONTENT_LENGTH:-0}" -gt 0 ] 2>/dev/null; then
      body=$(read_body_to_file 16384) || { json_err "请求体过大" "BAD_BODY"; exit 0; }
    fi
    if [ -n "$body" ]; then
      "$AWG_MGR" transport_set "$(q mode)" < "$body"
      rm -f "$body"
    else
      "$AWG_MGR" transport_set "$(q mode)" </dev/null
    fi
    ;;

  # ---- Multi-Source Airport Subscription Management ----
  airport_list)
    "$AIRPORT_MGR" list
    ;;
  airport_save)
    body=$(read_body_to_file "$VPS_MAX_BODY") || { json_err "请求体为空或过大" "BAD_BODY"; exit 0; }
    "$AIRPORT_MGR" save < "$body"
    rm -f "$body"
    ;;
  airport_update)
    "$AIRPORT_MGR" update "$(q id)"
    ;;
  airport_toggle)
    "$AIRPORT_MGR" toggle "$(q id)" "$(q enabled)"
    ;;
  airport_delete)
    "$AIRPORT_MGR" delete "$(q id)"
    ;;
  airport_select)
    "$AIRPORT_MGR" select "$(q node)"
    ;;

  # ---- OpenClash VPS Provider (Works in both AWG & OpenClash modes) ----
  vps_get)
    vps_ensure
    vps_config_migrated || { vps_fail "VPS provider 未初始化（配置缺少 vps-provider）"; exit 0; }
    vps_read_state
    yaml_b64=$(b64_encode_file "$VPS_RUNTIME_FILE")
    printf '{"ok":true,"openclash_running":%s,"yaml_b64":%s,"all":%s,"now_b64":%s,"placeholder":%s,"log_b64":%s}\n' \
      "$VPS_OC_RUNNING" "$(json_str "$yaml_b64")" "$VPS_ALL" \
      "$(json_str "$(vps_b64 "$VPS_NOW")")" "$(vps_placeholder_flag)" "$(json_str "$(vps_b64 "$(vps_logs)")")"
    ;;
  vps_status)
    vps_ensure
    vps_config_migrated || { vps_fail "VPS provider 未初始化（配置缺少 vps-provider）"; exit 0; }
    vps_read_state
    printf '{"ok":true,"openclash_running":%s,"all":%s,"now_b64":%s,"placeholder":%s,"log_b64":%s}\n' \
      "$VPS_OC_RUNNING" "$VPS_ALL" "$(json_str "$(vps_b64 "$VPS_NOW")")" \
      "$(vps_placeholder_flag)" "$(json_str "$(vps_b64 "$(vps_logs)")")"
    ;;
  vps_validate)
    vps_ensure
    body=$(read_body_to_file "$VPS_MAX_BODY") || { vps_fail "请求体为空或过大"; exit 0; }
    norm=$(mktemp /tmp/oc-vps-norm.XXXXXX) || { rm -f "$body"; vps_fail "创建临时文件失败"; exit 0; }
    if ! vps_normalize "$body" "$norm"; then rm -f "$body" "$norm"; vps_fail "YAML 无法解析为 proxies 列表"; exit 0; fi
    if vps_validate_provider "$norm"; then
      ph=false; grep -q 'VPS-待填写' "$norm" && ph=true
      rm -f "$body" "$norm"
      printf '{"ok":true,"placeholder":%s,"log_b64":%s}\n' "$ph" "$(json_str "$(vps_b64 "$(vps_logs)")")"
    else
      rm -f "$body" "$norm"; vps_fail "Mihomo 校验失败"; exit 0
    fi
    ;;
  vps_save)
    vps_ensure
    vps_config_migrated || { vps_fail "VPS provider 未初始化（配置缺少 vps-provider）"; exit 0; }
    body=$(read_body_to_file "$VPS_MAX_BODY") || { vps_fail "请求体为空或过大"; exit 0; }
    norm=$(mktemp /tmp/oc-vps-norm.XXXXXX) || { rm -f "$body"; vps_fail "创建临时文件失败"; exit 0; }
    if ! vps_normalize "$body" "$norm"; then rm -f "$body" "$norm"; vps_fail "YAML 无法解析为 proxies 列表"; exit 0; fi
    if ! vps_validate_provider "$norm"; then rm -f "$body" "$norm"; vps_fail "Mihomo 校验失败"; exit 0; fi
    cp "$VPS_RUNTIME_FILE" "$VPS_BACKUP_FILE" || { rm -f "$body" "$norm"; vps_fail "备份 VPS provider 失败"; exit 0; }
    cp "$norm" "$VPS_RUNTIME_FILE" && cp "$norm" "$VPS_CANON_FILE" || { rm -f "$body" "$norm"; vps_fail "写入 VPS provider 失败"; exit 0; }
    chmod 600 "$VPS_RUNTIME_FILE" "$VPS_CANON_FILE" "$VPS_BACKUP_FILE" 2>/dev/null || true
    rm -f "$body" "$norm"
    if pidof clash >/dev/null 2>&1 || pidof clash_meta >/dev/null 2>&1; then
      "$OC_RESTART" restart >/tmp/oc-vps-restart.log 2>&1 || true
      i=0; ok_api=0
      while [ "$i" -lt 35 ]; do
        if vps_api /proxies/VPS-Select | grep -q '"all"'; then ok_api=1; break; fi
        sleep 1; i=$((i + 1))
      done
      if [ "$ok_api" -ne 1 ]; then
        cp "$VPS_BACKUP_FILE" "$VPS_RUNTIME_FILE" 2>/dev/null || true
        cp "$VPS_BACKUP_FILE" "$VPS_CANON_FILE" 2>/dev/null || true
        chmod 600 "$VPS_RUNTIME_FILE" "$VPS_CANON_FILE" 2>/dev/null || true
        "$OC_RESTART" restart >/tmp/oc-vps-restart.log 2>&1 || true
        vps_fail "重启或 API 校验失败，已自动回滚"; exit 0
      fi
    fi
    vps_read_state
    printf '{"ok":true,"openclash_running":%s,"all":%s,"now_b64":%s,"placeholder":%s,"log_b64":%s}\n' \
      "$VPS_OC_RUNNING" "$VPS_ALL" "$(json_str "$(vps_b64 "$VPS_NOW")")" \
      "$(vps_placeholder_flag)" "$(json_str "$(vps_b64 "$(vps_logs)")")"
    ;;
  vps_rollback)
    vps_ensure
    [ -f "$VPS_BACKUP_FILE" ] || { vps_fail "没有可回滚的 VPS 备份"; exit 0; }
    cp "$VPS_BACKUP_FILE" "$VPS_RUNTIME_FILE" && cp "$VPS_BACKUP_FILE" "$VPS_CANON_FILE" || { vps_fail "回滚写入失败"; exit 0; }
    chmod 600 "$VPS_RUNTIME_FILE" "$VPS_CANON_FILE" 2>/dev/null || true
    if pidof clash >/dev/null 2>&1 || pidof clash_meta >/dev/null 2>&1; then
      "$OC_RESTART" restart >/tmp/oc-vps-restart.log 2>&1 || true
    fi
    vps_read_state
    printf '{"ok":true,"openclash_running":%s,"all":%s,"now_b64":%s,"placeholder":%s,"log_b64":%s}\n' \
      "$VPS_OC_RUNNING" "$VPS_ALL" "$(json_str "$(vps_b64 "$VPS_NOW")")" \
      "$(vps_placeholder_flag)" "$(json_str "$(vps_b64 "$(vps_logs)")")"
    ;;

  # ---- Legacy OpenClash ACL, Config, Run Mode, Direct, Settings ----
  acl_get)
    mode=$(uci_get openclash.config.lan_ac_mode); [ -n "$mode" ] || mode=0
    out_mode=black; [ "$mode" = "1" ] && out_mode=white
    printf '{"ok":true,"mode":%s,"black_ips":[' "$(json_str "$out_mode")"
    first=1; for x in $(uci -q get openclash.config.lan_ac_black_ips 2>/dev/null); do [ "$first" -eq 1 ] || printf ','; first=0; printf '%s' "$(json_str "$x")"; done
    printf '],"black_macs":['
    first=1; for x in $(uci -q get openclash.config.lan_ac_black_macs 2>/dev/null); do [ "$first" -eq 1 ] || printf ','; first=0; printf '%s' "$(json_str "$x")"; done
    printf '],"white_ips":['
    first=1; for x in $(uci -q get openclash.config.lan_ac_white_ips 2>/dev/null); do [ "$first" -eq 1 ] || printf ','; first=0; printf '%s' "$(json_str "$x")"; done
    printf '],"white_macs":['
    first=1; for x in $(uci -q get openclash.config.lan_ac_white_macs 2>/dev/null); do [ "$first" -eq 1 ] || printf ','; first=0; printf '%s' "$(json_str "$x")"; done
    printf '],"leases":['
    first=1; [ -f /tmp/dhcp.leases ] && while read -r exp mac ip host rest; do [ -n "$ip" ] || continue; [ "$first" -eq 1 ] || printf ','; first=0; printf '{"ip":%s,"mac":%s,"host":%s}' "$(json_str "$ip")" "$(json_str "$mac")" "$(json_str "$host")"; done < /tmp/dhcp.leases
    printf ']}\n'
    ;;
  acl_set)
    mode=$(q mode); [ "$mode" = "white" ] && mode=1 || mode=0
    set_list() {
      k=$1; csv=$2; uci -q delete "openclash.config.$k" 2>/dev/null || true
      oldifs=$IFS; IFS=','
      for item in $csv; do
        item=$(printf '%s' "$item" | tr -d ' ')
        case "$item" in ''|*[!0-9A-Fa-f:./]*) continue;; esac
        uci add_list "openclash.config.$k=$item" 2>/dev/null || true
      done
      IFS=$oldifs
    }
    set_list lan_ac_black_ips "$(q black_ips)"
    set_list lan_ac_black_macs "$(q black_macs)"
    set_list lan_ac_white_ips "$(q white_ips)"
    set_list lan_ac_white_macs "$(q white_macs)"
    uci set openclash.config.lan_ac_mode="$mode"
    uci commit openclash
    (pidof clash >/dev/null 2>&1 || pidof clash_meta >/dev/null 2>&1) && run_detached /tmp/oc-acl-restart.log "$OC_RESTART" restart
    printf '{"ok":true,"mode":%s}\n' "$(json_str "$([ "$mode" = "1" ] && echo white || echo black)")"
    ;;
  config_list)
    active_path=$(uci_get openclash.config.config_path)
    cfg_dir=/etc/openclash/config
    printf '{"ok":true,"active":%s,"configs":[' "$(json_str "${active_path##*/}")"
    first=1
    for f in "$cfg_dir"/*.yaml; do
      [ -f "$f" ] || continue
      name=${f##*/}; name=${name%.yaml}
      size=$(wc -c < "$f" 2>/dev/null | tr -d ' '); [ -n "$size" ] || size=0
      mtime=$(date -r "$f" '+%Y-%m-%d %H:%M' 2>/dev/null || echo "")
      active=false; [ "$f" = "$active_path" ] && active=true
      [ "$first" -eq 1 ] || printf ','; first=0
      printf '{"name":%s,"size":%s,"mtime":%s,"active":%s}' "$(json_str "$name")" "$size" "$(json_str "$mtime")" "$active"
    done
    printf ']}\n'
    ;;
  config_use)
    name=$(q name)
    case "$name" in ''|*[!A-Za-z0-9._-]*) json_err "bad config name" "BAD_NAME"; exit 0;; esac
    target="/etc/openclash/config/$name.yaml"
    [ -f "$target" ] || { json_err "config not found" "NOT_FOUND"; exit 0; }
    uci set openclash.config.config_path="$target"
    uci commit openclash
    restarting=false
    if pidof clash >/dev/null 2>&1 || pidof clash_meta >/dev/null 2>&1; then
      run_detached /tmp/oc-config-use-restart.log "$OC_RESTART" restart
      restarting=true
    fi
    printf '{"ok":true,"name":%s,"restarting":%s}\n' "$(json_str "$name")" "$restarting"
    ;;
  config_save)
    name=$(q name)
    case "$name" in ''|*[!A-Za-z0-9._-]*) json_err "bad config name" "BAD_NAME"; exit 0;; esac
    [ "${#name}" -le 48 ] || { json_err "name too long" "BAD_NAME"; exit 0; }
    tmp_body=$(read_body_to_file 2097152) || { json_err "bad body size" "BAD_BODY"; exit 0; }
    if ! grep -qE '^[[:space:]]*proxies:' "$tmp_body"; then
      rm -f "$tmp_body"; json_err "not a clash config" "BAD_YAML"; exit 0
    fi
    if [ -x "$VPS_CORE" ]; then
      if ! "$VPS_CORE" -t -f "$tmp_body" -d /etc/openclash >/tmp/oc-cfg-save-val.log 2>&1; then
        rm -f "$tmp_body"; json_err "Mihomo 配置校验失败" "VALIDATE_FAILED"; exit 0
      fi
    fi
    mkdir -p /etc/openclash/config
    target="/etc/openclash/config/$name.yaml"
    [ -f "$target" ] && cp "$target" "$target.bak" && chmod 600 "$target.bak"
    cp "$tmp_body" "$target.tmp.$$" && mv "$target.tmp.$$" "$target" && chmod 600 "$target"
    rm -f "$tmp_body"
    uci set openclash.config.config_path="$target"
    uci commit openclash
    restarting=false
    if pidof clash >/dev/null 2>&1 || pidof clash_meta >/dev/null 2>&1; then
      run_detached /tmp/oc-control-config-restart.log "$OC_RESTART" restart
      restarting=true
    fi
    printf '{"ok":true,"name":%s,"path":%s,"restarting":%s}\n' "$(json_str "$name")" "$(json_str "$target")" "$restarting"
    ;;
  direct_on)
    "$MODE_MGR" switch direct enhanced "" async
    ;;
  direct_off)
    "$MODE_MGR" rollback
    ;;
  run_mode)
    rmode=$(q value)
    case "$rmode" in enhanced|tun|mixed) ;; *) json_err "bad run mode" "BAD_RUN_MODE"; exit 0;; esac
    if ! pidof clash >/dev/null 2>&1 && ! pidof clash_meta >/dev/null 2>&1; then
      json_err "TUN/混合模式仅适用于 Hy2 或 Airport（OpenClash）模式；当前内核 AWG 已在内核层转发 TCP/UDP" "NOT_IN_OPENCLASH" "run_mode" false false
      exit 0
    fi
    cur=$("$MODE_MGR" status | jsonfilter -e '@.mode' 2>/dev/null | head -1)
    [ "$cur" = "airport" ] || cur="hy2"
    "$MODE_MGR" switch "$cur" "$rmode" "" async
    ;;
  set)
    case "$key" in
      proxy_mode)
        case "$value" in rule|global|direct) ;; *) json_err "bad proxy_mode" "BAD_VALUE"; exit 0;; esac
        uci set openclash.config.proxy_mode="$value" ;;
      en_mode)
        case "$value" in redir-host|redir-host-tun|redir-host-mix|fake-ip|fake-ip-tun|fake-ip-mix) ;; *) json_err "bad en_mode" "BAD_VALUE"; exit 0;; esac
        uci set openclash.config.en_mode="$value"
        case "$value" in fake-ip*) uci set openclash.config.operation_mode="fake-ip";; *) uci set openclash.config.operation_mode="redir-host";; esac ;;
      china_ip_route)
        case "$value" in 0|1|2) ;; *) json_err "bad china_ip_route" "BAD_VALUE"; exit 0;; esac
        uci set openclash.config.china_ip_route="$value" ;;
      sniffer)
        case "$value" in 0|1) ;; *) json_err "bad sniffer" "BAD_VALUE"; exit 0;; esac
        uci set openclash.config.enable_meta_sniffer="$value"
        uci set openclash.config.enable_meta_sniffer_pure_ip="$value" ;;
      dns_proxy)
        case "$value" in 0|1|2) ;; *) json_err "bad dns_proxy" "BAD_VALUE"; exit 0;; esac
        uci set openclash.config.enable_redirect_dns="$value"
        uci set openclash.config.redirect_dns="0" ;;
      stream)
        case "$value" in 0|1) ;; *) json_err "bad stream" "BAD_VALUE"; exit 0;; esac
        uci set openclash.config.stream_auto_select="$value" ;;
      *) json_err "unknown key: $key" "UNKNOWN_KEY"; exit 0 ;;
    esac
    uci commit openclash
    restarting=false
    if pidof clash >/dev/null 2>&1 || pidof clash_meta >/dev/null 2>&1; then
      run_detached /tmp/oc-control-restart.log "$OC_RESTART" restart
      restarting=true
    fi
    printf '{"ok":true,"restarting":%s,"key":%s,"value":%s}\n' "$restarting" "$(json_str "$key")" "$(json_str "$value")"
    ;;

  # ---- Style B: OpenWrt Mobile Management APIs ----
  router_overview) openwrt_overview ;;
  router_interfaces) openwrt_interfaces ;;
  router_clients) openwrt_clients ;;
  router_wifi) openwrt_wifi ;;
  router_routing) openwrt_routing ;;
  router_firewall) openwrt_firewall ;;
  router_dns) openwrt_dns ;;
  router_services) openwrt_services ;;
  router_logs) openwrt_logs "$(q lines)" "$(q filter)" ;;
  router_processes) openwrt_processes ;;
  router_packages) openwrt_packages "$(q filter)" ;;
  router_backups) openwrt_backups ;;
  router_backup_create) openwrt_backup_create ;;
  router_service_action) openwrt_service_action "$(q service)" "$(q op)" "$(q confirm)" ;;
  router_wifi_set)
    body=$(read_body_to_file 16384) || { json_err "请求体为空或过大" "BAD_BODY"; exit 0; }
    openwrt_wifi_set "$(q confirm)" < "$body"
    rm -f "$body"
    ;;
  router_reboot) openwrt_reboot "$(q confirm)" ;;
  router_speedtest) openwrt_speedtest "$(q target)" ;;
  router_kernel_get) openwrt_kernel_get ;;
  router_kernel_set)
    body=$(read_body_to_file 32768) || { json_err "请求体为空或过大" "BAD_BODY"; exit 0; }
    openwrt_kernel_set "$(q confirm)" < "$body"
    rm -f "$body"
    ;;

  *)
    json_err "unknown action: $action" "UNKNOWN_ACTION"
    ;;
esac
