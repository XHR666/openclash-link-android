#!/bin/sh
# Style B: OpenWrt Mobile Management & Kernel Config API module for OpenClash Link.
# Read-only endpoints + guarded write operations (require confirm=1, strict allowlists).
# Discovers LAN/WAN/AWG/WiFi interfaces dynamically so it works on any OpenWrt router.

umask 077
[ -f /etc/leakguard.conf ] && . /etc/leakguard.conf 2>/dev/null || true

oc_lan_if() {
  local dev
  dev=$(uci -q get network.lan.device 2>/dev/null || true)
  [ -n "$dev" ] && [ -d "/sys/class/net/$dev" ] && { printf '%s' "$dev"; return; }
  printf 'br-lan'
}

oc_wan_if() {
  local dev
  dev=$(uci -q get network.wan.device 2>/dev/null || true)
  [ -n "$dev" ] && [ -d "/sys/class/net/$dev" ] && { printf '%s' "$dev"; return; }
  dev=$(ip route show default 2>/dev/null | awk '{for(i=1;i<=NF;i++) if($i=="dev") {print $(i+1); exit}}')
  [ -n "$dev" ] && { printf '%s' "$dev"; return; }
  printf 'wan'
}

oc_awg_if() {
  printf '%s' "${AWG_IF:-awgtest}"
}

oc_wifi_ifaces() {
  iw dev 2>/dev/null | awk '/Interface /{print $2}'
}

oc_wifi_sections() {
  uci show wireless 2>/dev/null | sed -n 's/^wireless\.\([^.=]*\)=wifi-iface$/\1/p'
}

oc_dns_hijack_active() {
  if nft list chain inet fw4 dstnat_lan 2>/dev/null | grep -q 'OCLink-LAN-DNS-Redirect\|dport 53.*redirect'; then
    return 0
  fi
  if nft list chain inet fw4 dstnat 2>/dev/null | grep -q 'OCLink-LAN-DNS-Redirect\|dport 53.*redirect'; then
    return 0
  fi
  if nft list table inet dnsmasq 2>/dev/null | grep -q 'DNSMASQ HIJACK\|dport 53.*redirect'; then
    return 0
  fi
  return 1
}

openwrt_overview() {
  local hostname model version kernel uptime_s load1 load5 load15
  local mem_total mem_free mem_avail mem_buf mem_cache temp_mc cpu_cores
  local lan_if wan_if lan_ip wan_ip client_cnt
  hostname=$(cat /proc/sys/kernel/hostname 2>/dev/null || echo OpenWrt)
  local board_json
  board_json=$(ubus call system board 2>/dev/null || true)
  model=$(printf '%s' "$board_json" | jsonfilter -e '@.model' 2>/dev/null | head -1)
  [ -n "$model" ] || model=$(cat /tmp/sysinfo/model 2>/dev/null || echo "OpenWrt Router")
  version=$(printf '%s' "$board_json" | jsonfilter -e '@.release.description' 2>/dev/null | head -1)
  [ -n "$version" ] || version=$(sed -n "s/^DISTRIB_DESCRIPTION='\(.*\)'/\1/p" /etc/openwrt_release 2>/dev/null | head -1)
  kernel=$(uname -r 2>/dev/null || echo unknown)
  uptime_s=$(awk '{print int($1)}' /proc/uptime 2>/dev/null || echo 0)
  set -- $(cat /proc/loadavg 2>/dev/null || echo "0 0 0")
  load1=${1:-0}; load5=${2:-0}; load15=${3:-0}

  mem_total=$(awk '/^MemTotal:/{print $2}' /proc/meminfo 2>/dev/null || echo 0)
  mem_free=$(awk '/^MemFree:/{print $2}' /proc/meminfo 2>/dev/null || echo 0)
  mem_avail=$(awk '/^MemAvailable:/{print $2}' /proc/meminfo 2>/dev/null || echo 0)
  mem_buf=$(awk '/^Buffers:/{print $2}' /proc/meminfo 2>/dev/null || echo 0)
  mem_cache=$(awk '/^Cached:/{print $2}' /proc/meminfo 2>/dev/null || echo 0)
  temp_mc=$(cat /sys/class/thermal/thermal_zone0/temp 2>/dev/null || echo 0)
  cpu_cores=$(grep -c '^processor' /proc/cpuinfo 2>/dev/null || echo 1)

  lan_if=$(oc_lan_if)
  wan_if=$(oc_wan_if)
  lan_ip=$(ip -4 addr show "$lan_if" 2>/dev/null | awk '/inet /{print $2; exit}')
  wan_ip=$(ip -4 addr show "$wan_if" 2>/dev/null | awk '/inet /{print $2; exit}')
  client_cnt=0
  [ -f /tmp/dhcp.leases ] && client_cnt=$(wc -l < /tmp/dhcp.leases | tr -d ' ')

  local mounts_json
  mounts_json=$(df -P -k 2>/dev/null | awk '
    NR > 1 && ($6 == "/" || $6 == "/overlay" || $6 ~ /^\/mnt\//) {
      if (n++) printf ","
      gsub(/%/, "", $5)
      printf "{\"mount\":\"%s\",\"fs\":\"%s\",\"total_kb\":%s,\"used_kb\":%s,\"avail_kb\":%s,\"use_pct\":%s}", $6, $1, $2, $3, $4, $5
    }
  ')

  local cur_cpu prev_cpu cpu_pct2 dt_val
  cur_cpu=$(awk 'NR==1 { print ($2+$3+$4+$7+$8), ($2+$3+$4+$5+$6+$7+$8) }' /proc/stat 2>/dev/null || echo "0 0")
  prev_cpu=$(cat /tmp/oc-cpu.prev 2>/dev/null || echo "$cur_cpu")
  dt_val=$(awk -v c="$cur_cpu" -v p="$prev_cpu" 'BEGIN { split(c, nc, " "); split(p, np, " "); print (nc[2] - np[2]) }')
  # Require >= 600 total jiffies (~3s on dual-core) to prevent CGI fork bursts spiking to 70-99%
  if [ "${dt_val:-0}" -ge 600 ] || [ ! -f /tmp/oc-cpu.last ]; then
    printf '%s\n' "$cur_cpu" > /tmp/oc-cpu.prev 2>/dev/null || true
    cpu_pct2=$(awk -v c="$cur_cpu" -v p="$prev_cpu" '
      BEGIN {
        split(c, nc, " "); split(p, np, " ")
        dt = nc[2] - np[2]; du = nc[1] - np[1]
        if (dt > 0 && du >= 0) printf "%d", (du * 100) / dt
        else printf "0"
      }
    ')
    printf '%s\n' "$cpu_pct2" > /tmp/oc-cpu.last 2>/dev/null || true
  else
    cpu_pct2=$(cat /tmp/oc-cpu.last 2>/dev/null || echo 0)
  fi

  printf '{"ok":true,"hostname":%s,"model":%s,"version":%s,"kernel":%s,"uptime_sec":%s,"load":[%s,%s,%s],"cpu_cores":%s,"cpu_pct":%s,"temp_c":%s,"mem_total_kb":%s,"mem_free_kb":%s,"mem_avail_kb":%s,"mem_buffers_kb":%s,"mem_cached_kb":%s,"lan_ip":%s,"wan_ip":%s,"client_count":%s,"mounts":[%s]}\n' \
    "$(json_str "$hostname")" "$(json_str "$model")" "$(json_str "$version")" "$(json_str "$kernel")" \
    "$(json_int "$uptime_s" 0)" "$(json_str "$load1")" "$(json_str "$load5")" "$(json_str "$load15")" \
    "$(json_int "$cpu_cores" 1)" "$(json_int "$cpu_pct2" 0)" "$(awk -v t="$(json_int "$temp_mc" 0)" 'BEGIN{printf "%.1f", t/1000}')" \
    "$(json_int "$mem_total" 0)" "$(json_int "$mem_free" 0)" "$(json_int "$mem_avail" 0)" \
    "$(json_int "$mem_buf" 0)" "$(json_int "$mem_cache" 0)" \
    "$(json_str "$lan_ip")" "$(json_str "$wan_ip")" "$(json_int "$client_cnt" 0)" "$mounts_json"
}

openwrt_interfaces() {
  local first dev state mtu mac ipv4 ipv6 rx tx rxp txp
  printf '{"ok":true,"interfaces":['
  first=1
  for path in /sys/class/net/*; do
    [ -e "$path" ] || continue
    dev=${path##*/}
    case "$dev" in sit0|ip6tnl0|gre0|gretap0|erspan0) continue ;; esac
    state=$(cat "$path/operstate" 2>/dev/null || echo unknown)
    mtu=$(cat "$path/mtu" 2>/dev/null || echo 0)
    mac=$(cat "$path/address" 2>/dev/null || echo "")
    rx=$(cat "$path/statistics/rx_bytes" 2>/dev/null || echo 0)
    tx=$(cat "$path/statistics/tx_bytes" 2>/dev/null || echo 0)
    rxp=$(cat "$path/statistics/rx_packets" 2>/dev/null || echo 0)
    txp=$(cat "$path/statistics/tx_packets" 2>/dev/null || echo 0)
    ipv4=$(ip -4 addr show "$dev" 2>/dev/null | awk '/inet /{print $2; exit}')
    ipv6=$(ip -6 addr show "$dev" scope global 2>/dev/null | awk '/inet6 /{print $2; exit}')
    [ "$first" -eq 1 ] || printf ','
    first=0
    printf '{"name":%s,"state":%s,"mtu":%s,"mac":%s,"ipv4":%s,"ipv6":%s,"rx_bytes":%s,"tx_bytes":%s,"rx_packets":%s,"tx_packets":%s}' \
      "$(json_str "$dev")" "$(json_str "$state")" "$(json_int "$mtu" 0)" "$(json_str "$mac")" \
      "$(json_str "$ipv4")" "$(json_str "$ipv6")" "$(json_int "$rx" 0)" "$(json_int "$tx" 0)" \
      "$(json_int "$rxp" 0)" "$(json_int "$txp" 0)"
  done
  printf ']}\n'
}

openwrt_clients() {
  local tmp_sta tmp_neigh first exp mac ip host rest band sig rxbr txbr neigh dev freq iface_band
  tmp_sta=$(mktemp /tmp/oc-sta.XXXXXX)
  tmp_neigh=$(mktemp /tmp/oc-neigh.XXXXXX)
  ip neigh show 2>/dev/null > "$tmp_neigh" || true
  for dev in $(oc_wifi_ifaces); do
    freq=$(iw dev "$dev" info 2>/dev/null | awk '/channel /{gsub(/[()]/,"",$3); print $3; exit}')
    if [ -n "$freq" ] && [ "$freq" -ge 5000 ] 2>/dev/null; then
      iface_band="5G"
    elif [ -n "$freq" ] && [ "$freq" -ge 2400 ] 2>/dev/null; then
      iface_band="2.4G"
    else
      iface_band="$dev"
    fi
    iw dev "$dev" station dump 2>/dev/null | awk -v b="$iface_band" '
      /^Station / { if (mac != "") print mac "|" b "|" sig "|" rx "|" tx; mac=tolower($2); sig=""; rx=""; tx="" }
      /signal avg:/ { sig=$3 }
      /rx bitrate:/ { rx=$3 " " $4 }
      /tx bitrate:/ { tx=$3 " " $4 }
      END { if (mac != "") print mac "|" b "|" sig "|" rx "|" tx }
    ' >> "$tmp_sta" 2>/dev/null || true
  done

  printf '{"ok":true,"clients":['
  first=1
  if [ -f /tmp/dhcp.leases ]; then
    while read -r exp mac ip host rest; do
      [ -n "$ip" ] || continue
      local lmac line
      lmac=$(printf '%s' "$mac" | tr 'A-Z' 'a-z')
      line=$(grep -F "${lmac}|" "$tmp_sta" 2>/dev/null | head -1 || true)
      band=""; sig=""; rxbr=""; txbr=""
      if [ -n "$line" ]; then
        local oldifs="$IFS"
        IFS='|'
        set -- $line
        IFS="$oldifs"
        band=${2:-}; sig=${3:-}; rxbr=${4:-}; txbr=${5:-}
      fi
      neigh=$(awk -v target="$ip" '$1 == target {print $NF; exit}' "$tmp_neigh" 2>/dev/null || true)
      [ "$first" -eq 1 ] || printf ','
      first=0
      printf '{"ip":%s,"mac":%s,"host":%s,"expires":%s,"state":%s,"wifi_band":%s,"signal_dbm":%s,"rx_rate":%s,"tx_rate":%s}' \
        "$(json_str "$ip")" "$(json_str "$mac")" "$(json_str "$host")" "$(json_int "$exp" 0)" \
        "$(json_str "$neigh")" "$(json_str "$band")" "$(json_int "$sig" 0)" \
        "$(json_str "$rxbr")" "$(json_str "$txbr")"
    done < /tmp/dhcp.leases
  fi
  rm -f "$tmp_sta" "$tmp_neigh"
  printf ']}\n'
}

openwrt_wifi() {
  local first sec dev band chan ssid enc disabled ap_if sta_cnt tmp_iw
  tmp_iw=$(mktemp /tmp/oc-wifi-iw.XXXXXX)
  iw dev 2>/dev/null | awk '
    /Interface / { iface=$2 }
    /ssid / { s=$0; sub(/^[[:space:]]*ssid /, "", s); if (iface != "") print iface "|" s }
  ' > "$tmp_iw" 2>/dev/null || true
  printf '{"ok":true,"radios":['
  first=1
  for sec in $(oc_wifi_sections); do
    dev=$(uci -q get "wireless.$sec.device" 2>/dev/null || true)
    [ -n "$dev" ] || continue
    band=$(uci -q get "wireless.$dev.band" 2>/dev/null || true)
    chan=$(uci -q get "wireless.$dev.channel" 2>/dev/null || true)
    ssid=$(uci -q get "wireless.$sec.ssid" 2>/dev/null || true)
    enc=$(uci -q get "wireless.$sec.encryption" 2>/dev/null || true)
    disabled=$(uci -q get "wireless.$sec.disabled" 2>/dev/null || echo 0)
    ap_if=$(uci -q get "wireless.$sec.ifname" 2>/dev/null || true)
    if [ -z "$ap_if" ] && [ -n "$ssid" ]; then
      ap_if=$(awk -F'|' -v t="$ssid" '$2 == t { print $1; exit }' "$tmp_iw" 2>/dev/null || true)
    fi
    if [ -z "$ap_if" ]; then
      local idx
      idx=${dev#radio}
      ap_if="phy${idx}-ap0"
    fi
    sta_cnt=$(iw dev "$ap_if" station dump 2>/dev/null | awk '/^Station / {c++} END {print c+0}')
    [ "$first" -eq 1 ] || printf ','
    first=0
    printf '{"section":%s,"device":%s,"band":%s,"channel":%s,"ssid":%s,"encryption":%s,"enabled":%s,"clients":%s,"password_masked":"********"}' \
      "$(json_str "$sec")" "$(json_str "$dev")" "$(json_str "$band")" "$(json_str "$chan")" \
      "$(json_str "$ssid")" "$(json_str "$enc")" "$([ "$disabled" = "1" ] && echo false || echo true)" \
      "$(json_int "$sta_cnt" 0)"
  done
  rm -f "$tmp_iw"
  printf ']}\n'
}

openwrt_routing() {
  local rules main_r t200_r
  rules=$(ip rule 2>/dev/null)
  main_r=$(ip route show table main 2>/dev/null)
  t200_r=$(ip route show table 200 2>/dev/null)
  printf '{"ok":true,"rules":%s,"main":%s,"table200":%s}\n' \
    "$(json_str "$rules")" "$(json_str "$main_r")" "$(json_str "$t200_r")"
}

openwrt_firewall() {
  local all_fw defaults zones rules nft_tables
  all_fw=$(uci show firewall 2>/dev/null || true)
  defaults=$(printf '%s\n' "$all_fw" | grep '^firewall\.@defaults\[0\]')
  zones=$(printf '%s\n' "$all_fw" | grep -E 'firewall\.(@zone|awg)[^=]*\.(name|network|device|input|output|forward|masq|mtu_fix)=')
  rules=$(printf '%s\n' "$all_fw" | grep -E 'firewall\.(@rule|@redirect|oclink)[^=]*\.(name|src|dest|proto|dest_port|src_dport|target)=')
  nft_tables=$(nft list tables 2>/dev/null || true)
  printf '{"ok":true,"defaults":%s,"zones":%s,"rules":%s,"nft_tables":%s}\n' \
    "$(json_str "$defaults")" "$(json_str "$zones")" "$(json_str "$rules")" "$(json_str "$nft_tables")"
}

openwrt_dns() {
  local servers noresolv redirect_opt fw_hijack filter_aaaa cachesize
  servers=$(uci -q get dhcp.@dnsmasq[0].server 2>/dev/null || true)
  noresolv=$(uci -q get dhcp.@dnsmasq[0].noresolv 2>/dev/null || echo 0)
  redirect_opt=$(uci -q get dhcp.@dnsmasq[0].dns_redirect 2>/dev/null || echo 0)
  filter_aaaa=$(uci -q get dhcp.@dnsmasq[0].filter_aaaa 2>/dev/null || echo 0)
  cachesize=$(uci -q get dhcp.@dnsmasq[0].cachesize 2>/dev/null || echo 0)
  fw_hijack=false
  oc_dns_hijack_active && fw_hijack=true
  printf '{"ok":true,"servers":%s,"noresolv":%s,"uci_dns_redirect":%s,"fw_dns_hijack":%s,"filter_aaaa":%s,"cachesize":%s}\n' \
    "$(json_str "$servers")" "$(json_bool "$noresolv")" "$(json_bool "$redirect_opt")" \
    "$fw_hijack" "$(json_bool "$filter_aaaa")" "$(json_int "$cachesize" 0)"
}

# ---- Kernel, Firewall Offloading, AWG Kernel Module & OpenClash Core Configs ----

openwrt_kernel_get() {
  local awg_if lan_if
  awg_if=$(oc_awg_if)
  lan_if=$(oc_lan_if)

  # 1. Firewall & Offloading
  local fo fo_hw fc syn_fl dns_hijack
  fo=$(uci -q get firewall.@defaults[0].flow_offloading 2>/dev/null || echo 0)
  fo_hw=$(uci -q get firewall.@defaults[0].flow_offloading_hw 2>/dev/null || echo 0)
  fc=$(uci -q get firewall.@defaults[0].fullcone 2>/dev/null || echo 0)
  syn_fl=$(uci -q get firewall.@defaults[0].syn_flood 2>/dev/null || echo 1)
  dns_hijack=false
  oc_dns_hijack_active && dns_hijack=true

  # 2. Linux Sysctl / Network Stack
  local tcp_cc tcp_avail qdisc ct_max ct_cnt ip_fwd
  tcp_cc=$(cat /proc/sys/net/ipv4/tcp_congestion_control 2>/dev/null || echo cubic)
  tcp_avail=$(cat /proc/sys/net/ipv4/tcp_available_congestion_control 2>/dev/null || echo "$tcp_cc")
  qdisc=$(cat /proc/sys/net/core/default_qdisc 2>/dev/null || echo fq_codel)
  ct_max=$(cat /proc/sys/net/netfilter/nf_conntrack_max 2>/dev/null || echo 0)
  ct_cnt=$(cat /proc/sys/net/netfilter/nf_conntrack_count 2>/dev/null || echo 0)
  ip_fwd=$(cat /proc/sys/net/ipv4/ip_forward 2>/dev/null || echo 1)

  # 3. Kernel AmneziaWG Module & Live Parameters (never leaks PrivateKey)
  local awg_mod=false awg_up=false awg_mtu=0 awg_port=0 awg_hs_age=-1
  local jc=0 jmin=0 jmax=0 s1=0 s2=0 s3=0 s4=0 h1="" h2="" h3="" h4="" ka=0
  local awg_conf="/etc/awg/${awg_if}.conf"
  lsmod 2>/dev/null | grep -q '^amneziawg ' && awg_mod=true
  if ip link show "$awg_if" >/dev/null 2>&1; then
    awg_up=true
    awg_mtu=$(cat "/sys/class/net/$awg_if/mtu" 2>/dev/null || echo 1280)
    awg_port=$(awg show "$awg_if" listen-port 2>/dev/null | head -1)
    local hs now
    hs=$(awg show "$awg_if" latest-handshakes 2>/dev/null | awk 'NF>=2 {print $2; exit}')
    now=$(date +%s)
    case "${hs:-0}" in
      ''|0|*[!0-9]*) awg_hs_age=-1 ;;
      *) awg_hs_age=$((now - hs)) ;;
    esac
  fi
  if [ -f "$awg_conf" ]; then
    _af() { awk -F'=' -v k="$1" '$0 ~ "^[[:space:]]*" k "[[:space:]]*=" {v=substr($0,index($0,"=")+1); gsub(/^[[:space:]]+|[[:space:]]+$/,"",v); print v; exit}' "$awg_conf" 2>/dev/null; }
    jc=$(_af Jc); jmin=$(_af Jmin); jmax=$(_af Jmax)
    s1=$(_af S1); s2=$(_af S2); s3=$(_af S3); s4=$(_af S4)
    h1=$(_af H1); h2=$(_af H2); h3=$(_af H3); h4=$(_af H4)
    ka=$(_af PersistentKeepalive)
  fi
  if [ "$awg_mtu" -eq 0 ] && [ -f /etc/awg/active.meta ]; then
    awg_mtu=$(sed -n 's/^MTU=//p' /etc/awg/active.meta 2>/dev/null | head -1)
  fi

  # 4. OpenClash / Mihomo Core & UCI Settings
  local oc_bin="" oc_ver="" oc_arch oc_cfg oc_en oc_stack oc_cn oc_udp oc_v6 oc_v6dns oc_rdns oc_faaaa oc_cports
  local p_cn p_http p_socks p_mixed p_dns p_tproxy
  for b in /etc/openclash/clash /etc/openclash/core/clash_meta; do
    [ -x "$b" ] && { oc_bin="$b"; break; }
  done
  [ -n "$oc_bin" ] && oc_ver=$("$oc_bin" -v 2>/dev/null | head -1)
  oc_arch=$(uci -q get openclash.config.core_version 2>/dev/null || uname -m)
  oc_cfg=$(uci -q get openclash.config.config_path 2>/dev/null || true)
  oc_en=$(uci -q get openclash.config.en_mode 2>/dev/null || echo fake-ip)
  oc_stack=$(uci -q get openclash.config.stack_type 2>/dev/null || echo gvisor)
  oc_cn=$(uci -q get openclash.config.china_ip_route 2>/dev/null || echo 0)
  oc_udp=$(uci -q get openclash.config.enable_udp_proxy 2>/dev/null || echo 1)
  oc_v6=$(uci -q get openclash.config.ipv6_enable 2>/dev/null || echo 0)
  oc_v6dns=$(uci -q get openclash.config.ipv6_dns 2>/dev/null || echo 0)
  oc_rdns=$(uci -q get openclash.config.enable_redirect_dns 2>/dev/null || echo 1)
  oc_faaaa=$(uci -q get openclash.config.filter_aaaa_dns 2>/dev/null || echo 0)
  oc_cports=$(uci -q get openclash.config.common_ports 2>/dev/null || echo 0)
  p_cn=$(uci -q get openclash.config.cn_port 2>/dev/null || echo 9090)
  p_http=$(uci -q get openclash.config.http_port 2>/dev/null || echo 7890)
  p_socks=$(uci -q get openclash.config.socks_port 2>/dev/null || echo 7891)
  p_mixed=$(uci -q get openclash.config.mixed_port 2>/dev/null || echo 7893)
  p_dns=$(uci -q get openclash.config.dns_port 2>/dev/null || echo 7874)
  p_tproxy=$(uci -q get openclash.config.tproxy_port 2>/dev/null || echo 7895)

  local geo_json="" first_g=1 gf gname gsize gmtime
  for gf in /etc/openclash/Country.mmdb /etc/openclash/GeoSite.dat /etc/openclash/GeoIP.dat /etc/openclash/ASN.mmdb; do
    [ -f "$gf" ] || continue
    gname=${gf##*/}
    gsize=$(wc -c < "$gf" 2>/dev/null | tr -d ' ')
    gmtime=$(date -r "$gf" '+%Y-%m-%d %H:%M' 2>/dev/null || echo "")
    [ "$first_g" -eq 1 ] || geo_json="$geo_json,"
    first_g=0
    geo_json="${geo_json}{\"name\":$(json_str "$gname"),\"size\":$(json_int "$gsize" 0),\"mtime\":$(json_str "$gmtime")}"
  done

  # 5. Dnsmasq settings
  local dm_faaaa dm_rebind dm_nores dm_redir dm_cache dm_ttl dm_edns dm_srv
  dm_faaaa=$(uci -q get dhcp.@dnsmasq[0].filter_aaaa 2>/dev/null || echo 0)
  dm_rebind=$(uci -q get dhcp.@dnsmasq[0].rebind_protection 2>/dev/null || echo 1)
  dm_nores=$(uci -q get dhcp.@dnsmasq[0].noresolv 2>/dev/null || echo 0)
  dm_redir=$(uci -q get dhcp.@dnsmasq[0].dns_redirect 2>/dev/null || echo 0)
  dm_cache=$(uci -q get dhcp.@dnsmasq[0].cachesize 2>/dev/null || echo 0)
  dm_ttl=$(uci -q get dhcp.@dnsmasq[0].min_cache_ttl 2>/dev/null || echo 0)
  dm_edns=$(uci -q get dhcp.@dnsmasq[0].ednspacket_max 2>/dev/null || echo 1232)
  dm_srv=$(uci -q get dhcp.@dnsmasq[0].server 2>/dev/null || true)

  # Build tcp_cc_available JSON array
  local cc_arr="" cc_first=1 c
  for c in $tcp_avail; do
    [ "$cc_first" -eq 1 ] || cc_arr="$cc_arr,"
    cc_first=0
    cc_arr="${cc_arr}$(json_str "$c")"
  done

  printf '{"ok":true,"firewall":{"flow_offloading":%s,"flow_offloading_hw":%s,"fullcone":%s,"syn_flood":%s,"dns_hijack":%s},"sysctl":{"tcp_cc":%s,"tcp_cc_available":[%s],"default_qdisc":%s,"conntrack_max":%s,"conntrack_count":%s,"ip_forward":%s},"kernel_awg":{"module_loaded":%s,"iface":%s,"active":%s,"mtu":%s,"listen_port":%s,"handshake_age":%s,"jc":%s,"jmin":%s,"jmax":%s,"s1":%s,"s2":%s,"s3":%s,"s4":%s,"h1":%s,"h2":%s,"h3":%s,"h4":%s,"keepalive":%s},"openclash_core":{"core_version_str":%s,"core_arch":%s,"config_path":%s,"en_mode":%s,"stack_type":%s,"china_ip_route":%s,"enable_udp_proxy":%s,"ipv6_enable":%s,"ipv6_dns":%s,"enable_redirect_dns":%s,"filter_aaaa_dns":%s,"common_ports":%s,"ports":{"cn":%s,"http":%s,"socks":%s,"mixed":%s,"dns":%s,"tproxy":%s},"geo_files":[%s]},"dnsmasq":{"filter_aaaa":%s,"rebind_protection":%s,"noresolv":%s,"dns_redirect":%s,"cachesize":%s,"min_cache_ttl":%s,"ednspacket_max":%s,"servers":%s}}\n' \
    "$(json_bool "$fo")" "$(json_bool "$fo_hw")" "$(json_bool "$fc")" "$(json_bool "$syn_fl")" "$dns_hijack" \
    "$(json_str "$tcp_cc")" "$cc_arr" "$(json_str "$qdisc")" "$(json_int "$ct_max" 0)" "$(json_int "$ct_cnt" 0)" "$(json_bool "$ip_fwd")" \
    "$awg_mod" "$(json_str "$awg_if")" "$awg_up" "$(json_int "$awg_mtu" 1280)" "$(json_int "$awg_port" 0)" "$(json_int "$awg_hs_age" -1)" \
    "$(json_int "$jc" 0)" "$(json_int "$jmin" 0)" "$(json_int "$jmax" 0)" \
    "$(json_int "$s1" 0)" "$(json_int "$s2" 0)" "$(json_int "$s3" 0)" "$(json_int "$s4" 0)" \
    "$(json_str "$h1")" "$(json_str "$h2")" "$(json_str "$h3")" "$(json_str "$h4")" "$(json_int "$ka" 0)" \
    "$(json_str "$oc_ver")" "$(json_str "$oc_arch")" "$(json_str "$oc_cfg")" "$(json_str "$oc_en")" "$(json_str "$oc_stack")" \
    "$(json_bool "$oc_cn")" "$(json_bool "$oc_udp")" "$(json_bool "$oc_v6")" "$(json_bool "$oc_v6dns")" \
    "$(json_bool "$oc_rdns")" "$(json_bool "$oc_faaaa")" "$(json_bool "$oc_cports")" \
    "$(json_int "$p_cn" 9090)" "$(json_int "$p_http" 7890)" "$(json_int "$p_socks" 7891)" \
    "$(json_int "$p_mixed" 7893)" "$(json_int "$p_dns" 7874)" "$(json_int "$p_tproxy" 7895)" "$geo_json" \
    "$(json_bool "$dm_faaaa")" "$(json_bool "$dm_rebind")" "$(json_bool "$dm_nores")" "$(json_bool "$dm_redir")" \
    "$(json_int "$dm_cache" 0)" "$(json_int "$dm_ttl" 0)" "$(json_int "$dm_edns" 1232)" "$(json_str "$dm_srv")"
}

openwrt_kernel_set() {
  local confirm="$1" tmp
  [ "$confirm" = "1" ] || { json_err "修改内核与底层配置需要确认 (confirm=1)" "CONFIRM_REQUIRED"; return 1; }
  tmp=$(mktemp /tmp/oc-kernel-set.XXXXXX)
  cat > "$tmp"
  jg() { jsonfilter -i "$tmp" -e "$1" 2>/dev/null | head -1; }
  b01() {
    case "$1" in true|1) echo 1 ;; false|0) echo 0 ;; *) echo "" ;; esac
  }

  local fw_changed=0 oc_changed=0 dm_changed=0 sys_changed=0
  local v

  # Firewall & Offloading
  v=$(b01 "$(jg '@.firewall.flow_offloading')")
  if [ -n "$v" ]; then
    uci set "firewall.@defaults[0].flow_offloading=$v"
    [ "$v" = "0" ] && uci set "firewall.@defaults[0].flow_offloading_hw=0"
    fw_changed=1
  fi
  v=$(b01 "$(jg '@.firewall.flow_offloading_hw')")
  if [ -n "$v" ]; then
    uci set "firewall.@defaults[0].flow_offloading_hw=$v"
    [ "$v" = "1" ] && uci set "firewall.@defaults[0].flow_offloading=1"
    fw_changed=1
  fi
  v=$(b01 "$(jg '@.firewall.fullcone')")
  [ -n "$v" ] && { uci set "firewall.@defaults[0].fullcone=$v"; fw_changed=1; }
  v=$(b01 "$(jg '@.firewall.syn_flood')")
  [ -n "$v" ] && { uci set "firewall.@defaults[0].syn_flood=$v"; fw_changed=1; }
  v=$(b01 "$(jg '@.firewall.dns_hijack')")
  if [ -n "$v" ]; then
    local lip
    lip=$(uci -q get network.lan.ipaddr 2>/dev/null | cut -d/ -f1)
    [ -n "$lip" ] || lip="192.168.1.1"
    uci -q delete firewall.oclink_dns_redirect 2>/dev/null || true
    if [ "$v" = "1" ]; then
      uci set firewall.oclink_dns_redirect=redirect
      uci set firewall.oclink_dns_redirect.name='OCLink-LAN-DNS-Redirect'
      uci set firewall.oclink_dns_redirect.src='lan'
      uci set firewall.oclink_dns_redirect.proto='tcp udp'
      uci set firewall.oclink_dns_redirect.src_dip="!$lip"
      uci set firewall.oclink_dns_redirect.src_dport='53'
      uci set firewall.oclink_dns_redirect.dest_port='53'
      uci set firewall.oclink_dns_redirect.target='DNAT'
    fi
    fw_changed=1
  fi

  # Sysctl (TCP CC & conntrack_max)
  v=$(jg '@.sysctl.tcp_cc')
  if [ -n "$v" ]; then
    case "$v" in ''|-*|*[!A-Za-z0-9_-]*) rm -f "$tmp"; json_err "无效拥塞控制算法: $v" "BAD_TCP_CC"; return 1 ;; esac
    if grep -qwF -- "$v" /proc/sys/net/ipv4/tcp_available_congestion_control 2>/dev/null; then
      sysctl -w "net.ipv4.tcp_congestion_control=$v" >/dev/null 2>&1 || true
      sys_changed=1
    else
      rm -f "$tmp"
      json_err "内核不支持拥塞控制算法: $v" "BAD_TCP_CC"
      return 1
    fi
  fi
  v=$(jg '@.sysctl.conntrack_max')
  if [ -n "$v" ]; then
    case "$v" in ''|*[!0-9]*) rm -f "$tmp"; json_err "conntrack_max 必须为整数" "BAD_CONNTRACK"; return 1 ;; esac
    if [ "$v" -lt 8192 ] || [ "$v" -gt 262144 ]; then
      rm -f "$tmp"; json_err "conntrack_max 必须在 8192-262144 之间" "BAD_CONNTRACK"; return 1
    fi
    sysctl -w "net.netfilter.nf_conntrack_max=$v" >/dev/null 2>&1 || true
    sys_changed=1
  fi
  if [ "$sys_changed" = "1" ]; then
    mkdir -p /etc/sysctl.d
    cat > /etc/sysctl.d/99-oclink.conf <<EOF
net.ipv4.tcp_congestion_control=$(cat /proc/sys/net/ipv4/tcp_congestion_control 2>/dev/null || echo cubic)
net.netfilter.nf_conntrack_max=$(cat /proc/sys/net/netfilter/nf_conntrack_max 2>/dev/null || echo 30720)
EOF
  fi

  # Kernel AWG live MTU
  v=$(jg '@.kernel_awg.mtu')
  if [ -n "$v" ]; then
    case "$v" in ''|*[!0-9]*) rm -f "$tmp"; json_err "MTU 必须为整数" "BAD_MTU"; return 1 ;; esac
    if [ "$v" -lt 1200 ] || [ "$v" -gt 1500 ]; then
      rm -f "$tmp"; json_err "AWG MTU 必须在 1200-1500 之间" "BAD_MTU"; return 1
    fi
    local awg_if active_name
    awg_if=$(oc_awg_if)
    ip link show "$awg_if" >/dev/null 2>&1 && ip link set dev "$awg_if" mtu "$v" 2>/dev/null || true
    if [ -f /etc/awg/active.meta ]; then
      if grep -q '^MTU=' /etc/awg/active.meta 2>/dev/null; then
        sed -i "s/^MTU=.*/MTU=$v/" /etc/awg/active.meta 2>/dev/null || true
      else
        printf 'MTU=%s\n' "$v" >> /etc/awg/active.meta 2>/dev/null || true
      fi
      active_name=$(sed -n 's/^NAME=//p' /etc/awg/active.meta 2>/dev/null | head -1)
      if [ -n "$active_name" ] && [ -f "/etc/awg/profiles/$active_name.meta" ]; then
        if grep -q '^MTU=' "/etc/awg/profiles/$active_name.meta" 2>/dev/null; then
          sed -i "s/^MTU=.*/MTU=$v/" "/etc/awg/profiles/$active_name.meta" 2>/dev/null || true
        else
          printf 'MTU=%s\n' "$v" >> "/etc/awg/profiles/$active_name.meta" 2>/dev/null || true
        fi
      fi
    fi
  fi

  # OpenClash core settings
  v=$(jg '@.openclash_core.stack_type')
  if [ -n "$v" ]; then
    case "$v" in gvisor|system|mixed) uci set "openclash.config.stack_type=$v"; oc_changed=1 ;; *) rm -f "$tmp"; json_err "无效 TUN stack_type: $v" "BAD_STACK"; return 1 ;; esac
  fi
  v=$(jg '@.openclash_core.en_mode')
  if [ -n "$v" ]; then
    case "$v" in fake-ip|fake-ip-tun|fake-ip-mix|redir-host|redir-host-tun|redir-host-mix)
      uci set "openclash.config.en_mode=$v"
      case "$v" in fake-ip*) uci set openclash.config.operation_mode='fake-ip' ;; *) uci set openclash.config.operation_mode='redir-host' ;; esac
      oc_changed=1 ;;
      *) rm -f "$tmp"; json_err "无效 en_mode: $v" "BAD_EN_MODE"; return 1 ;;
    esac
  fi
  for pair in "china_ip_route:china_ip_route" "enable_udp_proxy:enable_udp_proxy" "ipv6_enable:ipv6_enable" "ipv6_dns:ipv6_dns" "enable_redirect_dns:enable_redirect_dns" "filter_aaaa_dns:filter_aaaa_dns" "common_ports:common_ports"; do
    local jk=${pair%%:*} uk=${pair##*:}
    v=$(b01 "$(jg "@.openclash_core.$jk")")
    [ -n "$v" ] && { uci set "openclash.config.$uk=$v"; oc_changed=1; }
  done

  # Dnsmasq settings
  v=$(b01 "$(jg '@.dnsmasq.filter_aaaa')")
  [ -n "$v" ] && { uci set "dhcp.@dnsmasq[0].filter_aaaa=$v"; dm_changed=1; }
  v=$(b01 "$(jg '@.dnsmasq.rebind_protection')")
  [ -n "$v" ] && { uci set "dhcp.@dnsmasq[0].rebind_protection=$v"; dm_changed=1; }
  v=$(jg '@.dnsmasq.cachesize')
  if [ -n "$v" ]; then
    case "$v" in ''|*[!0-9]*) rm -f "$tmp"; json_err "cachesize 必须为整数" "BAD_CACHESIZE"; return 1 ;; esac
    [ "$v" -le 10000 ] || { rm -f "$tmp"; json_err "cachesize 不能超过 10000" "BAD_CACHESIZE"; return 1; }
    uci set "dhcp.@dnsmasq[0].cachesize=$v"; dm_changed=1
  fi
  v=$(jg '@.dnsmasq.min_cache_ttl')
  if [ -n "$v" ]; then
    case "$v" in ''|*[!0-9]*) rm -f "$tmp"; json_err "min_cache_ttl 必须为整数" "BAD_MIN_TTL"; return 1 ;; esac
    [ "$v" -le 3600 ] || { rm -f "$tmp"; json_err "min_cache_ttl 不能超过 3600 秒" "BAD_MIN_TTL"; return 1; }
    uci set "dhcp.@dnsmasq[0].min_cache_ttl=$v"; dm_changed=1
  fi

  local apply_oc
  apply_oc=$(b01 "$(jg '@.apply_openclash')")
  rm -f "$tmp"

  if [ "$fw_changed" = "1" ]; then
    uci commit firewall
    /etc/init.d/firewall reload >/tmp/oc-fw-reload.log 2>&1 || true
  fi
  if [ "$dm_changed" = "1" ]; then
    uci commit dhcp
    /etc/init.d/dnsmasq restart >/tmp/oc-dns-reload.log 2>&1 || true
  fi
  if [ "$oc_changed" = "1" ]; then
    uci commit openclash
    if [ "$apply_oc" = "1" ] && (pidof clash >/dev/null 2>&1 || pidof clash_meta >/dev/null 2>&1); then
      run_detached /tmp/oc-core-restart.log /etc/init.d/openclash restart
    fi
  fi

  openwrt_kernel_get
}

openwrt_services() {
  local first svc en running awg_if lan_if nft_tables rc_f
  awg_if=$(oc_awg_if)
  lan_if=$(oc_lan_if)
  nft_tables=$(nft list tables 2>/dev/null || true)
  printf '{"ok":true,"services":['
  first=1
  for svc in awg-router openclash leakguard dnsmasq firewall uhttpd dropbear network fstab; do
    [ -x "/etc/init.d/$svc" ] || continue
    en=false
    for rc_f in /etc/rc.d/S[0-9][0-9]"$svc"; do
      [ -e "$rc_f" ] && { en=true; break; }
    done
    running=false
    case "$svc" in
      awg-router) [ -d "/sys/class/net/$awg_if" ] && running=true ;;
      openclash) (pidof clash >/dev/null 2>&1 || pidof clash_meta >/dev/null 2>&1) && running=true ;;
      leakguard)
        if [ -f /tmp/leakguard/pid ] && kill -0 "$(cat /tmp/leakguard/pid 2>/dev/null)" 2>/dev/null; then
          running=true
        elif command -v pgrep >/dev/null 2>&1 && pgrep -f '/usr/sbin/leakguard run' >/dev/null 2>&1; then
          running=true
        fi
        ;;
      dnsmasq) pidof dnsmasq >/dev/null 2>&1 && running=true ;;
      uhttpd) pidof uhttpd >/dev/null 2>&1 && running=true ;;
      dropbear) pidof dropbear >/dev/null 2>&1 && running=true ;;
      firewall) case "$nft_tables" in *"inet fw4"*) running=true ;; esac ;;
      network) [ -d "/sys/class/net/$lan_if" ] && running=true ;;
      fstab) grep -q ' /mnt/' /proc/mounts 2>/dev/null && running=true ;;
    esac
    [ "$first" -eq 1 ] || printf ','
    first=0
    printf '{"name":%s,"enabled":%s,"running":%s,"controllable":%s}' \
      "$(json_str "$svc")" "$en" "$running" \
      "$(case "$svc" in awg-router|openclash|leakguard|dnsmasq|firewall) echo true ;; *) echo false ;; esac)"
  done
  printf ']}\n'
}

openwrt_logs() {
  local lines kw raw
  lines=$(json_int "${1:-80}" 80)
  [ "$lines" -gt 300 ] && lines=300
  [ "$lines" -lt 10 ] && lines=10
  kw=$(printf '%s' "${2:-}" | tr -cd 'A-Za-z0-9._ -' | cut -c1-40)
  if [ -n "$kw" ]; then
    raw=$(logread -l "$lines" 2>/dev/null | grep -iF -- "$kw" | redact_secrets)
  else
    raw=$(logread -l "$lines" 2>/dev/null | redact_secrets)
  fi
  printf '{"ok":true,"lines":%s,"content":%s}\n' "$lines" "$(json_str "$raw")"
}

openwrt_processes() {
  local raw
  raw=$(ps w 2>/dev/null | head -45 | redact_secrets | redact_process_urls)
  printf '{"ok":true,"processes":%s}\n' "$(json_str "$raw")"
}

openwrt_packages() {
  local kw raw cnt tmp_pkg
  kw=$(printf '%s' "${1:-}" | tr -cd 'A-Za-z0-9._-' | cut -c1-32)
  tmp_pkg=$(mktemp /tmp/oc-pkgs.XXXXXX)
  if command -v apk >/dev/null 2>&1; then
    apk info 2>/dev/null > "$tmp_pkg" || true
  else
    opkg list-installed 2>/dev/null > "$tmp_pkg" || true
  fi
  cnt=$(wc -l < "$tmp_pkg" 2>/dev/null | tr -d ' ')
  if [ -n "$kw" ]; then
    raw=$(grep -iF -- "$kw" "$tmp_pkg" 2>/dev/null | head -80)
  else
    raw=$(head -80 "$tmp_pkg" 2>/dev/null)
  fi
  rm -f "$tmp_pkg"
  printf '{"ok":true,"total":%s,"packages":%s}\n' "$(json_int "$cnt" 0)" "$(json_str "$raw")"
}

oc_resolve_backup_dir() {
  if [ -n "${OC_BACKUP_DIR:-}" ]; then
    printf '%s' "$OC_BACKUP_DIR"
  elif [ -d /mnt/data ]; then
    printf '/mnt/data/backups'
  else
    printf '/etc/oclink-backups'
  fi
}

openwrt_backups() {
  local bdir first f name size mtime
  bdir=$(oc_resolve_backup_dir)
  printf '{"ok":true,"dir":%s,"backups":[' "$(json_str "$bdir")"
  first=1
  if [ -d "$bdir" ]; then
    for f in "$bdir"/*.tgz; do
      [ -f "$f" ] || continue
      name=${f##*/}
      size=$(wc -c < "$f" 2>/dev/null | tr -d ' ')
      mtime=$(date -r "$f" '+%Y-%m-%d %H:%M' 2>/dev/null || echo "")
      [ "$first" -eq 1 ] || printf ','
      first=0
      printf '{"name":%s,"size":%s,"mtime":%s}' "$(json_str "$name")" "$(json_int "$size" 0)" "$(json_str "$mtime")"
    done
  fi
  printf ']}\n'
}

openwrt_backup_create() {
  local bdir ts file md5 size paths p
  bdir=$(oc_resolve_backup_dir)
  mkdir -p "$bdir"
  chmod 700 "$bdir" 2>/dev/null || true
  ts=$(date +%Y%m%d-%H%M%S)
  file="$bdir/manual-$ts.tgz"
  paths=""
  for p in /etc/config /etc/openclash/config /etc/openclash/vps-nodes.yaml /etc/openclash/proxy_provider \
    /etc/openclash/airports /etc/leakguard.conf /etc/leakguard.token /etc/leakguard /etc/awg; do
    [ -e "$p" ] && paths="$paths $p"
  done
  if [ -z "$paths" ]; then
    json_err "没有找到可备份的配置路径" "BACKUP_FAILED"
    return 1
  fi
  # shellcheck disable=SC2086
  if ! tar czf "$file" $paths 2>/dev/null; then
    rm -f "$file"
    json_err "创建备份失败（请检查磁盘空间）" "BACKUP_FAILED"
    return 1
  fi
  chmod 600 "$file"
  [ -s "$file" ] || { rm -f "$file"; json_err "创建备份失败" "BACKUP_FAILED"; return 1; }
  md5=$(md5sum "$file" | awk '{print $1}')
  size=$(wc -c < "$file" | tr -d ' ')
  printf '{"ok":true,"name":%s,"dir":%s,"size":%s,"md5":%s}\n' \
    "$(json_str "manual-$ts.tgz")" "$(json_str "$bdir")" "$(json_int "$size" 0)" "$(json_str "$md5")"
}

openwrt_service_action() {
  local svc="$1" op="$2" confirm="$3"
  [ "$confirm" = "1" ] || { json_err "此操作需要二次确认 (confirm=1)" "CONFIRM_REQUIRED"; return 1; }
  case "$svc" in
    awg-router|openclash|leakguard|dnsmasq|firewall) ;;
    *) json_err "不允许通过手机端直接操作服务: $svc" "SERVICE_FORBIDDEN"; return 1 ;;
  esac
  case "$op" in
    start|stop|restart|reload|enable|disable) ;;
    *) json_err "不支持的服务动作: $op" "BAD_OP"; return 1 ;;
  esac
  [ -x "/etc/init.d/$svc" ] || { json_err "服务不存在: $svc" "NOT_FOUND"; return 1; }
  run_detached /tmp/oc-svc-action.log "/etc/init.d/$svc" "$op"
  printf '{"ok":true,"service":%s,"op":%s,"scheduled":true}\n' "$(json_str "$svc")" "$(json_str "$op")"
}

openwrt_wifi_set() {
  local confirm="$1" tmp sec enabled ssid key allowed
  [ "$confirm" = "1" ] || { json_err "修改 WiFi 配置需要二次确认 (confirm=1)" "CONFIRM_REQUIRED"; return 1; }
  tmp=$(mktemp /tmp/oc-wifi-set.XXXXXX)
  cat > "$tmp"
  jg() { jsonfilter -i "$tmp" -e "$1" 2>/dev/null | head -1; }
  sec=$(jg '@.section')
  enabled=$(jg '@.enabled')
  ssid=$(jg '@.ssid')
  key=$(jg '@.password')
  rm -f "$tmp"

  allowed=0
  for s in $(oc_wifi_sections); do
    [ "$s" = "$sec" ] && allowed=1
  done
  if [ "$allowed" -ne 1 ]; then
    json_err "无效的 WiFi 接口: $sec" "BAD_SECTION"; return 1
  fi
  if [ -n "$key" ] && [ "${#key}" -lt 8 ]; then
    json_err "WiFi 密码长度不能少于 8 位" "BAD_PASSWORD"; return 1
  fi
  if [ -n "$ssid" ] && [ "${#ssid}" -gt 32 ]; then
    json_err "WiFi 名称长度不能超过 32 字符" "BAD_SSID"; return 1
  fi

  cp /etc/config/wireless /etc/config/.wireless.bak.oclink 2>/dev/null && chmod 600 /etc/config/.wireless.bak.oclink || true
  if [ -n "$enabled" ]; then
    case "$enabled" in
      true|1) uci set "wireless.$sec.disabled=0" ;;
      false|0) uci set "wireless.$sec.disabled=1" ;;
    esac
  fi
  [ -n "$ssid" ] && uci set "wireless.$sec.ssid=$ssid"
  [ -n "$key" ] && uci set "wireless.$sec.key=$key"
  uci commit wireless
  # Per safety rule: ALWAYS use wifi reload, NEVER network restart!
  run_detached /tmp/oc-wifi-reload.log sh -c 'sleep 1; wifi reload'
  printf '{"ok":true,"section":%s,"reloading":true}\n' "$(json_str "$sec")"
}

openwrt_reboot() {
  local confirm="$1"
  [ "$confirm" = "REBOOT" ] || { json_err "重启路由器必须确认 confirm=REBOOT" "CONFIRM_REQUIRED"; return 1; }
  run_detached /dev/null sh -c 'sleep 2; reboot'
  printf '{"ok":true,"rebooting":true,"delay_sec":2}\n'
}

openwrt_speedtest() {
  # Real bounded latency & loss diagnostic probe from router (never fakes 0 or success).
  local target="${1:-1.1.1.1}" out loss avg_ms
  case "$target" in
    ''|-*|*[!A-Za-z0-9._:-]*) target="1.1.1.1" ;;
  esac
  out=$(ping -c 5 -W 2 -- "$target" 2>&1 || true)
  loss=$(printf '%s\n' "$out" | sed -n 's/.*, \([0-9]*\)% packet loss.*/\1/p' | head -1)
  avg_ms=$(printf '%s\n' "$out" | sed -n 's/.*= [0-9.]*\/\([0-9.]*\)\/.*/\1/p' | head -1)
  if [ -z "$loss" ]; then
    json_err "探测超时或目标不可达 ($target)" "PROBE_TIMEOUT" "ping" true false
    return 1
  fi
  printf '{"ok":true,"target":%s,"loss_pct":%s,"avg_ms":%s,"raw":%s}\n' \
    "$(json_str "$target")" "$(json_int "$loss" 100)" "$(json_str "${avg_ms:-}")" "$(json_str "$out")"
}
