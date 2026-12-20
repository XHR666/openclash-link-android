#!/bin/sh
# Offline state-machine test for router/leakguard v2. No router, no nft, no network.
#
# R19 Assertion Evolution Note (2026-12-19):
# - Original assertion: with DRY_RUN=0 and no AUTO_BLOCK config, 2nd mismatch auto-blocked.
# - New assertions:
#   (1) Default (AUTO_BLOCK=0, by default): 2nd mismatch reports leak_state=LEAK,
#       blocked=false, read_only=true, and NEVER calls nft add table.
#   (2) Explicit manual `block` activates BLOCKED + nft table even in read-only default;
#       `allow` clears it; 3 matched checks set recoverable=true.
#   (3) Opt-in AUTO_BLOCK=1 in non-AWG mode still auto-blocks on 2nd mismatch with GRACE=0
#       (preserves legacy fail-closed verification semantics).
#   (4) AWG mode reports real awg handshake/egress/DNS health and NEVER auto-blocks even if AUTO_BLOCK=1.
#   (5) DRY_RUN=1 never calls nft add table.
set -eu
BASE=$(cd "$(dirname "$0")" && pwd)
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
BIN="$TMP/bin"
mkdir -p "$BIN" "$TMP/state-ro" "$TMP/state-ab" "$TMP/state-awg" "$TMP/state-dry"
export PATH="$BIN:$PATH"
export NFT_LOG="$TMP/nft.log"
export CURL_MODE="mismatch"
export MOCK_MODE="hy2"
export MOCK_HS_OFFSET="10"
: > "$NFT_LOG"

cat > "$BIN/curl" <<'EOF'
#!/bin/sh
case "$*" in
  *ipinfo.io/json*)
    if [ "${CURL_MODE:-mismatch}" = "match" ]; then
      echo '{"ip":"1.2.3.4","country":"SG","city":"Singapore"}'
    else
      echo '{"ip":"1.2.3.4","country":"SG","city":"Singapore"}'
    fi ;;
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
  *openclash.config.proxy_mode*) echo "rule" ;;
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
  *endpoints*) echo "peer1 203.0.113.10:51820" ;;
esac
EOF
chmod 0755 "$BIN"/*

python3 - "$BASE/leakguard" "$TMP" <<'PY'
import json, subprocess, sys, os

script, tmp = sys.argv[1], sys.argv[2]
nft_log = os.path.join(tmp, 'nft.log')

def run_lg(conf, state, *args, env_extra=None):
    env = os.environ.copy()
    env['LEAKGUARD_CONF'] = conf
    env['LEAKGUARD_STATE_DIR'] = state
    env['LEAKGUARD_LIST_DIR'] = os.path.join(tmp, 'list')
    if env_extra: env.update(env_extra)
    subprocess.run(['/bin/sh', script, *args], check=True, stdout=subprocess.DEVNULL, env=env)

def read_status(state):
    with open(os.path.join(state, 'status.json')) as f:
        return json.load(f)

def expect(cond, msg):
    if not cond: raise SystemExit('FAIL: ' + msg)
    print('ok:', msg)

# 1. Default read-only mode (AUTO_BLOCK=0)
conf_ro = os.path.join(tmp, 'ro.conf')
state_ro = os.path.join(tmp, 'state-ro')
with open(conf_ro, 'w') as f:
    f.write("WAN_IF=eth0\nLAN_IF=br-lan\nDNS_PORT=7874\nCHECK_INTERVAL=30\nGRACE_SECONDS=0\nALLOW_SECONDS=30\nDRY_RUN=0\nAUTO_BLOCK=0\n")

open(nft_log, 'w').close()
run_lg(conf_ro, state_ro, 'check', env_extra={'CURL_MODE': 'mismatch', 'MOCK_MODE': 'hy2'})
expect(read_status(state_ro)['leak_state'] == 'MISMATCH', 'RO: first mismatch is MISMATCH')
run_lg(conf_ro, state_ro, 'check', env_extra={'CURL_MODE': 'mismatch', 'MOCK_MODE': 'hy2'})
s = read_status(state_ro)
expect(s['leak_state'] == 'LEAK', 'RO: second mismatch alerts LEAK')
expect(s['blocked'] is False and s['read_only'] is True, 'RO: does NOT auto-block when AUTO_BLOCK=0')
expect('add table inet leakguard' not in open(nft_log).read(), 'RO: nft untouched on auto mismatch')

# Manual block works even when AUTO_BLOCK=0
run_lg(conf_ro, state_ro, 'block', env_extra={'MOCK_MODE': 'hy2'})
s = read_status(state_ro)
expect(s['blocked'] is True and s['manual_block'] is True and s['leak_state'] == 'BLOCKED', 'RO: explicit manual block activates BLOCKED')
expect('add table inet leakguard' in open(nft_log).read(), 'RO: manual block creates nft table')

for _ in range(3):
    run_lg(conf_ro, state_ro, 'check', env_extra={'CURL_MODE': 'match', 'MOCK_MODE': 'hy2'})
s = read_status(state_ro)
expect(s['blocked'] is True and s['recoverable'] is True, 'RO: manual block stays until allow, recoverable after 3 matches')

run_lg(conf_ro, state_ro, 'allow', env_extra={'CURL_MODE': 'match', 'MOCK_MODE': 'hy2'})
s = read_status(state_ro)
expect(s['blocked'] is False and s['manual_block'] is False and s['leak_state'] == 'ALLOWED', 'RO: allow clears manual block')
expect('delete table inet leakguard' in open(nft_log).read(), 'RO: allow deletes nft table')

# 2. Opt-in AUTO_BLOCK=1 in OpenClash mode
conf_ab = os.path.join(tmp, 'ab.conf')
state_ab = os.path.join(tmp, 'state-ab')
with open(conf_ab, 'w') as f:
    f.write("WAN_IF=eth0\nLAN_IF=br-lan\nDNS_PORT=7874\nCHECK_INTERVAL=15\nGRACE_SECONDS=0\nALLOW_SECONDS=30\nDRY_RUN=0\nAUTO_BLOCK=1\n")
open(nft_log, 'w').close()
run_lg(conf_ab, state_ab, 'check', env_extra={'CURL_MODE': 'mismatch', 'MOCK_MODE': 'hy2'})
run_lg(conf_ab, state_ab, 'check', env_extra={'CURL_MODE': 'mismatch', 'MOCK_MODE': 'hy2'})
s = read_status(state_ab)
expect(s['blocked'] is True and s['leak_state'] == 'BLOCKED', 'AUTO_BLOCK=1: second mismatch blocks')
expect('add table inet leakguard' in open(nft_log).read(), 'AUTO_BLOCK=1: nft table added')

# 3. AWG mode health check (NEVER auto-blocks even if AUTO_BLOCK=1)
state_awg = os.path.join(tmp, 'state-awg')
open(nft_log, 'w').close()
run_lg(conf_ab, state_awg, 'check', env_extra={'CURL_MODE': 'match', 'MOCK_MODE': 'awg', 'MOCK_HS_OFFSET': '12'})
s = read_status(state_awg)
expect(s['mode'] == 'awg' and s['leak_state'] == 'OK' and s['awg_handshake_age'] >= 0, 'AWG: healthy handshake reports mode=awg OK')
run_lg(conf_ab, state_awg, 'check', env_extra={'CURL_MODE': 'mismatch', 'MOCK_MODE': 'awg', 'MOCK_HS_OFFSET': 'stale'})
run_lg(conf_ab, state_awg, 'check', env_extra={'CURL_MODE': 'mismatch', 'MOCK_MODE': 'awg', 'MOCK_HS_OFFSET': 'stale'})
s = read_status(state_awg)
expect(s['leak_state'] == 'AWG_DOWN' and s['blocked'] is False, 'AWG: missing handshake alerts AWG_DOWN without auto-block')
expect('add table inet leakguard' not in open(nft_log).read(), 'AWG: nft untouched on missing handshake')

# Stale positive handshake age (>300s, e.g. 18 hours old) must ALSO report AWG_DOWN (not LEAK)
state_awg_old = os.path.join(tmp, 'state-awg-old')
run_lg(conf_ab, state_awg_old, 'check', env_extra={'CURL_MODE': 'mismatch', 'MOCK_MODE': 'awg', 'MOCK_HS_OFFSET': '65000'})
run_lg(conf_ab, state_awg_old, 'check', env_extra={'CURL_MODE': 'mismatch', 'MOCK_MODE': 'awg', 'MOCK_HS_OFFSET': '65000'})
s = read_status(state_awg_old)
expect(s['leak_state'] == 'AWG_DOWN' and s['awg_handshake_age'] > 300 and s['blocked'] is False, 'AWG: >300s stale handshake alerts AWG_DOWN without auto-block')

# 4. Dry-run never touches nft
conf_dry = os.path.join(tmp, 'dry.conf')
state_dry = os.path.join(tmp, 'state-dry')
with open(conf_dry, 'w') as f:
    f.write("WAN_IF=eth0\nLAN_IF=br-lan\nDNS_PORT=7874\nCHECK_INTERVAL=10\nGRACE_SECONDS=0\nALLOW_SECONDS=30\nDRY_RUN=1\nAUTO_BLOCK=1\n")
open(nft_log, 'w').close()
run_lg(conf_dry, state_dry, 'check', env_extra={'CURL_MODE': 'mismatch', 'MOCK_MODE': 'hy2'})
run_lg(conf_dry, state_dry, 'check', env_extra={'CURL_MODE': 'mismatch', 'MOCK_MODE': 'hy2'})
s = read_status(state_dry)
expect(s['dry_run'] is True and s['leak_state'] == 'BLOCKED' and s['blocked'] is True, 'dry-run tracks logical BLOCKED state')
expect('add table inet leakguard' not in open(nft_log).read(), 'dry-run left nft untouched')

print('ALL LEAKGUARD V2 STATE TESTS PASSED')
PY
