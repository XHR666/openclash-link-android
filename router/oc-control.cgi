#!/bin/sh
# OpenClash Link control endpoint. LAN-only; token protected.
TOKEN_FILE=${LEAKGUARD_TOKEN_FILE:-/etc/leakguard.token}
OC_CFG_FALLBACK=${LEAKGUARD_OC_CFG_FILE:-/etc/openclash/config.yaml}
LEAK_STATUS=${LEAKGUARD_STATUS_FILE:-/tmp/leakguard/status.json}
LEAKGUARD_BIN=${LEAKGUARD_BIN:-/usr/sbin/leakguard}
OC_RESTART=${OC_RESTART:-/etc/init.d/openclash}
TOKEN=$(cat "$TOKEN_FILE" 2>/dev/null || true)
SECRET=$(sed -n 's/^secret:[[:space:]]*//p' "$OC_CFG_FALLBACK" 2>/dev/null | head -1)
API=${CLASH_API:-http://127.0.0.1:9090}
[ -n "$TOKEN" ] || { printf '{"ok":false,"error":"no token"}\n'; exit 0; }

echo 'Content-Type: application/json'
echo 'Cache-Control: no-store'
echo 'Access-Control-Allow-Origin: *'
echo

q() { printf '%s\n' "$QUERY_STRING" | tr '&' '\n' | sed -n "s/^$1=//p" | head -1; }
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
    printf '{"ok":true,"proxy_mode":"%s","core_mode":"%s","en_mode":"%s","operation_mode":"%s","china_ip_route":"%s","sniffer":"%s","dns_proxy":"%s","stream":"%s",%s}\n' \
      "$pm" "$cm" "$em" "$om" "$cn" "$sn" "$dns" "$st" "$(leak_status_json)"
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
    setsid "$OC_RESTART" restart >/tmp/oc-control-restart.log 2>&1 &
    printf '{"ok":true,"restarting":true,"key":"%s","value":"%s"}\n' "$key" "$value"
    ;;
  *)
    printf '{"ok":false,"error":"unknown action"}\n'
    ;;
esac
