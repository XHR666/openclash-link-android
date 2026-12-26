#!/bin/sh
# Offline state-machine + R1/R2 mutation test for router/leakguard v2.
# No router, no nft, no network required.
set -eu
BASE=$(cd "$(dirname "$0")" && pwd)
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
BIN="$TMP/bin"
mkdir -p "$BIN"
export PATH="$BIN:$PATH"
export NFT_LOG="$TMP/nft.log"
export CURL_MODE="mismatch"
export MOCK_MODE="hy2"
export MOCK_HS_OFFSET="10"
export DNS_GEO_CACHE_TTL="0"
: > "$NFT_LOG"

cat > "$BIN/curl" <<'EOF'
#!/bin/sh
case "$*" in
  *ipinfo.io/json*) echo '{"ip":"1.2.3.4","country":"SG","city":"Singapore"}' ;;
  *ipinfo.io/*/country*)
    if [ "${CURL_MODE:-mismatch}" = "match" ]; then echo SG; else echo TW; fi ;;
  *cdn-cgi/trace*) printf 'ip=1.2.3.4\nloc=SG\n' ;;
  *ip-api.com/json/*)
    if [ "${CURL_MODE:-mismatch}" = "match" ]; then echo '{"countryCode":"SG"}'; else echo '{"countryCode":"TW"}'; fi ;;
  *proxies/Main-Select*) echo '{"now":"VPS-Select"}' ;;
  *proxies/VPS-Select*) echo '{"now":"VPS-Hy2"}' ;;
  *proxies/Airport-Select*) echo '{"now":"JP-1"}' ;;
  *) echo "" ;;
esac
EOF
cat > "$BIN/dig" <<'EOF'
#!/bin/sh
echo '"5.6.7.8"'
EOF
cat > "$BIN/jsonfilter" <<'EOF'
#!/usr/bin/env python3
import json, sys
data = ""
expr = ""
i = 1
while i < len(sys.argv):
    if sys.argv[i] == "-i" and i + 1 < len(sys.argv):
        with open(sys.argv[i+1]) as f: data = f.read()
        i += 2
    elif sys.argv[i] == "-e" and i + 1 < len(sys.argv):
        expr = sys.argv[i+1]
        i += 2
    else:
        i += 1
if not data:
    data = sys.stdin.read()
try:
    obj = json.loads(data)
except Exception:
    sys.exit(1)
path = expr.lstrip("@.")
cur = obj
for part in path.split("."):
    if not part: continue
    if isinstance(cur, dict) and part in cur:
        cur = cur[part]
    else:
        sys.exit(1)
if isinstance(cur, bool):
    print("true" if cur else "false")
elif isinstance(cur, (dict, list)):
    print(json.dumps(cur))
else:
    print(cur)
EOF
cat > "$BIN/nft" <<'EOF'
#!/bin/sh
echo "$*" >> "$NFT_LOG"
exit 0
EOF
cat > "$BIN/ip" <<'EOF'
#!/bin/sh
if [ "$1" = "link" ] && [ "$2" = "show" ] && [ "$3" = "awgtest" ]; then
  [ "${MOCK_MODE:-hy2}" = "awg" ] && exit 0 || exit 1
fi
if [ "$1" = "rule" ]; then
  [ "${MOCK_MODE:-hy2}" = "awg" ] && echo "1000: from 192.168.1.0/24 lookup 200" || echo "0: from all lookup local"
  exit 0
fi
exit 0
EOF
cat > "$BIN/pidof" <<'EOF'
#!/bin/sh
if [ "$1" = "clash_meta" ]; then
  [ "${MOCK_MODE:-hy2}" = "hy2" ] && echo 1234 && exit 0
  exit 1
fi
exit 1
EOF
cat > "$BIN/uci" <<'EOF'
#!/bin/sh
case "$*" in
  *openclash.config.proxy_mode*) echo "${MOCK_PROXY_MODE:-rule}" ;;
  *) echo "" ;;
esac
EOF
cat > "$BIN/awg" <<'EOF'
#!/bin/sh
now=$(date +%s)
case "$*" in
  *latest-handshakes*)
    if [ "${MOCK_HS_OFFSET:-10}" = "stale" ]; then
      echo "peer1 0"
    else
      echo "peer1 $((now - ${MOCK_HS_OFFSET:-10}))"
    fi ;;
  *endpoints*) echo "peer1 ${MOCK_AWG_ENDPOINT:-203.0.113.10:51820}" ;;
esac
EOF
chmod 0755 "$BIN"/*

python3 - "$BASE/leakguard" "$TMP" <<'PY'
import json, subprocess, sys, os, shutil, tempfile

script_orig, tmp_root = sys.argv[1], sys.argv[2]

def run_all_cases(script, tmp):
    nft_log = os.path.join(tmp, 'nft.log')
    results = {}

    def run_lg(conf, state, *args, list_dir=None, env_extra=None):
        env = os.environ.copy()
        env['NFT_LOG'] = nft_log
        env['LEAKGUARD_CONF'] = conf
        env['LEAKGUARD_STATE_DIR'] = state
        env['LEAKGUARD_LIST_DIR'] = list_dir or os.path.join(tmp, 'list')
        if env_extra: env.update(env_extra)
        subprocess.run(['/bin/sh', script, *args], check=True, stdout=subprocess.DEVNULL, env=env)

    def read_status(state):
        with open(os.path.join(state, 'status.json')) as f:
            return json.load(f)

    def rec(cid, cond, detail=""):
        results[cid] = (bool(cond), detail)

    # 1. Default read-only mode (AUTO_BLOCK=0)
    conf_ro = os.path.join(tmp, 'ro.conf')
    state_ro = os.path.join(tmp, 'state-ro')
    os.makedirs(state_ro, exist_ok=True)
    with open(conf_ro, 'w') as f:
        f.write("WAN_IF=eth0\nLAN_IF=br-lan\nDNS_PORT=7874\nCHECK_INTERVAL=30\nGRACE_SECONDS=0\nALLOW_SECONDS=30\nDRY_RUN=0\nAUTO_BLOCK=0\n")

    open(nft_log, 'w').close()
    run_lg(conf_ro, state_ro, 'check', env_extra={'CURL_MODE': 'mismatch', 'MOCK_MODE': 'hy2'})
    s1 = read_status(state_ro)
    run_lg(conf_ro, state_ro, 'check', env_extra={'CURL_MODE': 'mismatch', 'MOCK_MODE': 'hy2'})
    s2 = read_status(state_ro)
    nft_ro = open(nft_log).read()
    rec('L1_READ_ONLY_DEFAULT',
        s1['leak_state'] == 'MISMATCH' and s2['leak_state'] == 'LEAK'
        and s2['blocked'] is False and s2['read_only'] is True and s2['dns_probe_ok'] is True
        and 'add table inet leakguard' not in nft_ro,
        str((s1, s2, nft_ro)))

    # 2. Manual block preserves last telemetry, stays until allow, recoverable after 3 matches
    run_lg(conf_ro, state_ro, 'block', env_extra={'MOCK_MODE': 'hy2'})
    sb = read_status(state_ro)
    nft_blk = open(nft_log).read()
    for _ in range(3):
        run_lg(conf_ro, state_ro, 'check', env_extra={'CURL_MODE': 'match', 'MOCK_MODE': 'hy2'})
    sr = read_status(state_ro)
    run_lg(conf_ro, state_ro, 'allow', env_extra={'CURL_MODE': 'match', 'MOCK_MODE': 'hy2'})
    sa = read_status(state_ro)
    nft_alw = open(nft_log).read()
    rec('L2_MANUAL_BLOCK_AND_ALLOW',
        sb['blocked'] is True and sb['manual_block'] is True and sb['leak_state'] == 'BLOCKED'
        and sb['egress_ip'] == '1.2.3.4' and sb['dns_ip'] == '5.6.7.8'
        and 'add table inet leakguard' in nft_blk
        and sr['blocked'] is True and sr['recoverable'] is True
        and sa['blocked'] is False and sa['manual_block'] is False and sa['leak_state'] == 'ALLOWED'
        and 'delete table inet leakguard' in nft_alw,
        str((sb, sr, sa)))

    # 3. Opt-in AUTO_BLOCK=1 in OpenClash mode
    conf_ab = os.path.join(tmp, 'ab.conf')
    state_ab = os.path.join(tmp, 'state-ab')
    os.makedirs(state_ab, exist_ok=True)
    with open(conf_ab, 'w') as f:
        f.write("WAN_IF=eth0\nLAN_IF=br-lan\nDNS_PORT=7874\nCHECK_INTERVAL=15\nGRACE_SECONDS=0\nALLOW_SECONDS=30\nDRY_RUN=0\nAUTO_BLOCK=1\n")
    open(nft_log, 'w').close()
    run_lg(conf_ab, state_ab, 'check', env_extra={'CURL_MODE': 'mismatch', 'MOCK_MODE': 'hy2'})
    run_lg(conf_ab, state_ab, 'check', env_extra={'CURL_MODE': 'mismatch', 'MOCK_MODE': 'hy2'})
    s_ab = read_status(state_ab)
    rec('L3_OPT_IN_AUTO_BLOCK',
        s_ab['blocked'] is True and s_ab['leak_state'] == 'BLOCKED' and 'add table inet leakguard' in open(nft_log).read(),
        str(s_ab))

    # 4. AWG mode health check + >300s stale + loopback FEC endpoint resolution (never auto-blocks)
    state_awg = os.path.join(tmp, 'state-awg')
    state_awg_old = os.path.join(tmp, 'state-awg-old')
    state_awg_fec = os.path.join(tmp, 'state-awg-fec')
    for d in (state_awg, state_awg_old, state_awg_fec): os.makedirs(d, exist_ok=True)
    open(nft_log, 'w').close()
    run_lg(conf_ab, state_awg, 'check', env_extra={'CURL_MODE': 'match', 'MOCK_MODE': 'awg', 'MOCK_HS_OFFSET': '12'})
    sa_ok = read_status(state_awg)
    run_lg(conf_ab, state_awg, 'check', env_extra={'CURL_MODE': 'mismatch', 'MOCK_MODE': 'awg', 'MOCK_HS_OFFSET': 'stale'})
    run_lg(conf_ab, state_awg, 'check', env_extra={'CURL_MODE': 'mismatch', 'MOCK_MODE': 'awg', 'MOCK_HS_OFFSET': 'stale'})
    sa_down = read_status(state_awg)
    run_lg(conf_ab, state_awg_old, 'check', env_extra={'CURL_MODE': 'mismatch', 'MOCK_MODE': 'awg', 'MOCK_HS_OFFSET': '65000'})
    run_lg(conf_ab, state_awg_old, 'check', env_extra={'CURL_MODE': 'mismatch', 'MOCK_MODE': 'awg', 'MOCK_HS_OFFSET': '65000'})
    sa_old = read_status(state_awg_old)
    awg_conf_file = os.path.join(tmp, 'awgtest.conf')
    with open(awg_conf_file, 'w') as f:
        f.write("[Peer]\nEndpoint = 198.51.100.42:51820\n")
    run_lg(conf_ab, state_awg_fec, 'check', env_extra={'CURL_MODE': 'match', 'MOCK_MODE': 'awg', 'MOCK_HS_OFFSET': '8', 'MOCK_AWG_ENDPOINT': '127.0.0.1:4097', 'AWG_CONF': awg_conf_file})
    sa_fec = read_status(state_awg_fec)
    rec('L4_AWG_MODES_AND_ENDPOINT',
        sa_ok['mode'] == 'awg' and sa_ok['leak_state'] == 'OK' and sa_ok['awg_handshake_age'] >= 0
        and sa_down['leak_state'] == 'AWG_DOWN' and sa_down['blocked'] is False
        and sa_old['leak_state'] == 'AWG_DOWN' and sa_old['awg_handshake_age'] > 300 and sa_old['blocked'] is False
        and 'add table inet leakguard' not in open(nft_log).read()
        and sa_fec['proxy_node'] == '198.51.100.42:51820',
        str((sa_ok, sa_down, sa_old, sa_fec)))

    # 5. allow_ips / block_ips (IPv4 + IPv6) work across PPPoE/any non-LAN interface via oifname != { "lo", "br-lan" }
    ldir = os.path.join(tmp, 'lists-pppoe')
    os.makedirs(ldir, exist_ok=True)
    open(os.path.join(ldir, 'allow_ips'), 'w').write("192.168.1.50\nfd00::50\n")
    open(os.path.join(ldir, 'block_ips'), 'w').write("192.168.1.60\nfd00::60\n")
    state_pp = os.path.join(tmp, 'state-pppoe')
    os.makedirs(state_pp, exist_ok=True)
    open(nft_log, 'w').close()
    run_lg(conf_ro, state_pp, 'block', list_dir=ldir, env_extra={'MOCK_MODE': 'hy2'})
    nft_pp = open(nft_log).read()
    rec('L5_ALLOW_BLOCK_PPPOE_AND_IPV6',
        'oifname != { "lo", "br-lan" } ip saddr @allow_ips accept' in nft_pp
        and 'oifname != { "lo", "br-lan" } ip6 saddr @allow_ips6 accept' in nft_pp
        and 'oifname != { "lo", "br-lan" } ip saddr @block_ips drop' in nft_pp
        and 'oifname != { "lo", "br-lan" } ip6 saddr @block_ips6 drop' in nft_pp
        and 'oifname != { "lo", "br-lan" } drop' in nft_pp,
        nft_pp)

    # 6. switch_block & switch_allow preserve pre-existing manual_block AND preserve telemetry
    state_sw = os.path.join(tmp, 'state-sw')
    os.makedirs(state_sw, exist_ok=True)
    run_lg(conf_ro, state_sw, 'check', env_extra={'CURL_MODE': 'match', 'MOCK_MODE': 'hy2'})
    run_lg(conf_ro, state_sw, 'block', env_extra={'MOCK_MODE': 'hy2'})
    run_lg(conf_ro, state_sw, 'switch_block', env_extra={'MOCK_MODE': 'hy2'})
    s_swb = read_status(state_sw)
    run_lg(conf_ro, state_sw, 'switch_allow', env_extra={'MOCK_MODE': 'hy2'})
    s_swa = read_status(state_sw)
    rec('L6_SWITCH_BLOCK_PRESERVES_MANUAL_BLOCK',
        s_swb['blocked'] is True and s_swb['manual_block'] is True and s_swb['egress_ip'] == '1.2.3.4'
        and s_swa['blocked'] is True and s_swa['manual_block'] is True,
        str((s_swb, s_swa)))

    # 7. DIRECT mode + missing dig reports dns_probe_ok=false (never fake green)
    state_dir = os.path.join(tmp, 'state-direct')
    os.makedirs(state_dir, exist_ok=True)
    run_lg(conf_ro, state_dir, 'check', env_extra={'MOCK_MODE': 'direct', 'MOCK_PROXY_MODE': 'direct'})
    s_dir = read_status(state_dir)

    no_dig_bin = os.path.join(tmp, 'nodig-bin')
    os.makedirs(no_dig_bin, exist_ok=True)
    for fn in ('curl', 'jsonfilter', 'nft', 'ip', 'pidof', 'uci', 'awg'):
        shutil.copy2(os.path.join(tmp_root, 'bin', fn), os.path.join(no_dig_bin, fn))
    for sys_cmd in ('sh', 'awk', 'sed', 'tr', 'cat', 'date', 'mktemp', 'mv', 'rm', 'mkdir', 'wc', 'head', 'tail', 'grep', 'chmod'):
        p_cmd = shutil.which(sys_cmd)
        if p_cmd and not os.path.exists(os.path.join(no_dig_bin, sys_cmd)):
            os.symlink(p_cmd, os.path.join(no_dig_bin, sys_cmd))
    state_nd = os.path.join(tmp, 'state-nodig')
    os.makedirs(state_nd, exist_ok=True)
    run_lg(conf_ro, state_nd, 'check', env_extra={'PATH': no_dig_bin, 'CURL_MODE': 'match', 'MOCK_MODE': 'hy2'})
    s_nd = read_status(state_nd)
    rec('L7_DIRECT_AND_MISSING_DIG_HONEST',
        s_dir['leak_state'] == 'DIRECT' and s_dir['blocked'] is False
        and s_nd['dns_probe_ok'] is False and s_nd['dns_ip'] == '',
        str((s_dir, s_nd)))

    # 8. Dry-run never touches nft
    conf_dry = os.path.join(tmp, 'dry.conf')
    state_dry = os.path.join(tmp, 'state-dry')
    os.makedirs(state_dry, exist_ok=True)
    with open(conf_dry, 'w') as f:
        f.write("WAN_IF=eth0\nLAN_IF=br-lan\nDNS_PORT=7874\nCHECK_INTERVAL=10\nGRACE_SECONDS=0\nALLOW_SECONDS=30\nDRY_RUN=1\nAUTO_BLOCK=1\n")
    open(nft_log, 'w').close()
    run_lg(conf_dry, state_dry, 'check', env_extra={'CURL_MODE': 'mismatch', 'MOCK_MODE': 'hy2'})
    run_lg(conf_dry, state_dry, 'check', env_extra={'CURL_MODE': 'mismatch', 'MOCK_MODE': 'hy2'})
    s_dry = read_status(state_dry)
    rec('L8_DRY_RUN_NO_NFT',
        s_dry['dry_run'] is True and s_dry['leak_state'] == 'BLOCKED' and s_dry['blocked'] is True
        and 'add table inet leakguard' not in open(nft_log).read(),
        str(s_dry))

    return results

base_tmp = os.path.join(tmp_root, 'base')
os.makedirs(base_tmp, exist_ok=True)
res = run_all_cases(script_orig, base_tmp)
for k, (ok, d) in res.items():
    print(f"  [{'PASS' if ok else 'FAIL'}] {k}" + ("" if ok else f" -> {d}"))
if any(not ok for ok, _ in res.values()):
    sys.exit(1)

# Inline R1/R2 Mutation self-verification for LeakGuard
LG_MUTANTS = [
    (
        "LM1_AUTO_BLOCK_WHEN_RO",
        'if [ "$AUTO_BLOCK" = "1" ] && [ "$ACTIVE_MODE" != "awg" ] && [ $((ts - leak_since)) -ge "$GRACE_SECONDS" ]; then',
        'if [ "$ACTIVE_MODE" != "awg" ] && [ $((ts - leak_since)) -ge "$GRACE_SECONDS" ]; then',
        ['L1_READ_ONLY_DEFAULT'],
    ),
    (
        "LM2_ALLOW_IPS_SKIP_PPPOE",
        'nft "add rule inet leakguard forward iifname \\"$LAN_IF\\" oifname != { \\"lo\\", \\"$LAN_IF\\" } ip saddr @allow_ips accept" 2>/dev/null || true',
        'nft add rule inet leakguard forward iifname "$LAN_IF" oifname "$WAN_IF" ip saddr @allow_ips accept 2>/dev/null || true',
        ['L5_ALLOW_BLOCK_PPPOE_AND_IPV6'],
    ),
]
print("--- LEAKGUARD R1/R2 MUTATION SELF-VERIFICATION ---")
all_ok = True
for mid, anchor, repl, expect_red in LG_MUTANTS:
    iso = tempfile.mkdtemp(prefix=f'lg-mut-{mid}-')
    try:
        mut_script = os.path.join(iso, 'leakguard')
        src = open(script_orig).read()
        assert src.count(anchor) == 1, f"{mid}: anchor count={src.count(anchor)}"
        mut = src.replace(anchor, repl, 1)
        assert mut != src and anchor not in mut
        open(mut_script, 'w').write(mut)
        os.chmod(mut_script, 0o755)
        mres = run_all_cases(mut_script, iso)
        actual_red = sorted([k for k, (ok, _) in mres.items() if not ok])
        ok = actual_red == sorted(expect_red)
        if not ok: all_ok = False
        print(f"  {'MUTANT-RED-OK' if ok else 'MUTANT-MISMATCH'} {mid} expected={expect_red} actual={actual_red}")
    finally:
        shutil.rmtree(iso, ignore_errors=True)

if not all_ok:
    sys.exit(1)
print('ALL LEAKGUARD V2 STATE TESTS & MUTATIONS PASSED')
PY
