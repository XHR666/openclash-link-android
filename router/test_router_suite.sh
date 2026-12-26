#!/bin/sh
# Comprehensive offline verification + R1/R2 mutation self-verification suite
# for OpenClash Link Router Companion v2 (CGI auth, mode manager + fail-closed rollback,
# AWG multi-profile manager, Airport manager + curl -K URL privacy, vps-provider-init,
# secret redaction, awg-router.init, and LeakGuard config).
set -eu
BASE=$(cd "$(dirname "$0")" && pwd)

python3 - "$BASE" <<'PY'
import json, os, shutil, subprocess, tempfile, sys

base = sys.argv[1]

def make_mock_env(root):
    bdir = os.path.join(root, 'bin')
    os.makedirs(bdir, exist_ok=True)
    os.makedirs(os.path.join(root, 'etc/config'), exist_ok=True)
    os.makedirs(os.path.join(root, 'etc/awg/profiles'), exist_ok=True)
    os.makedirs(os.path.join(root, 'etc/openclash/airports'), exist_ok=True)
    os.makedirs(os.path.join(root, 'etc/openclash/proxy_provider'), exist_ok=True)
    os.makedirs(os.path.join(root, 'etc/openclash/config'), exist_ok=True)
    os.makedirs(os.path.join(root, 'tmp/oc-mode'), exist_ok=True)
    os.makedirs(os.path.join(root, 'tmp/leakguard'), exist_ok=True)

    # Seed mock configs
    for name in ('dhcp', 'firewall', 'openclash'):
        with open(os.path.join(root, 'etc/config', name), 'w') as f:
            f.write(f"# mock {name}\n")
    with open(os.path.join(root, 'etc/awg/awgtest.conf'), 'w') as f:
        f.write("[Interface]\nPrivateKey = SUPER_SECRET_PRIVKEY_12345\nJc = 6\n[Peer]\nPublicKey = PUBKEY_DEMO\nEndpoint = 203.0.113.10:51820\n")
    with open(os.path.join(root, 'etc/leakguard.token'), 'w') as f:
        f.write("TOK_SECRET_999\n")
    with open(os.path.join(root, 'etc/leakguard.conf'), 'w') as f:
        f.write("CHECK_INTERVAL=30\nAUTO_CHECK=1\nAUTO_BLOCK=0\nDRY_RUN=0\n")
    cfg_yaml = os.path.join(root, 'etc/openclash/config/config.yaml')
    with open(cfg_yaml, 'w') as f:
        f.write(
            "mode: rule\nsecret: CLASH_SEC\nproxy-providers:\n  vps-provider:\n    type: file\n    path: /etc/openclash/vps-nodes.yaml\n"
            "proxies:\n  - name: Builtin-JP\n    type: ss\n    server: 1.2.3.4\n    port: 443\n"
            "proxy-groups:\n- name: Airport-Select\n  type: select\n  proxies:\n  - Builtin-JP\n"
            "- name: VPS-Select\n  type: select\n  use:\n  - vps-provider\n"
            "- name: Main-Select\n  type: select\n  proxies:\n  - Airport-Select\n  - VPS-Select\nrules:\n- MATCH,Main-Select\n"
        )
    state_file = os.path.join(root, 'state.json')
    uci_file = os.path.join(root, 'uci.json')
    lg_log = os.path.join(root, 'lg_calls.log')
    curl_argv_log = os.path.join(root, 'curl_argv.log')
    open(lg_log, 'w').close()
    open(curl_argv_log, 'w').close()
    with open(state_file, 'w') as f:
        json.dump({"mode": "awg", "main_select": "VPS-Select"}, f)
    with open(uci_file, 'w') as f:
        json.dump({
            "network.lan.ipaddr": "192.168.1.1/24",
            "network.lan.device": "br-lan",
            "openclash.config.config_path": cfg_yaml,
            "openclash.config.china_ip_route": "0",
            "dhcp.@dnsmasq[0].min_cache_ttl": "0",
        }, f)

    def write_exe(path, content):
        with open(path, 'w') as f: f.write(content)
        os.chmod(path, 0o755)

    # Mock jsonfilter
    write_exe(os.path.join(bdir, 'jsonfilter'), """#!/usr/bin/env python3
import json, sys
data = ""; expr = ""; i = 1
while i < len(sys.argv):
    if sys.argv[i] == "-i": data = open(sys.argv[i+1]).read(); i += 2
    elif sys.argv[i] == "-e": expr = sys.argv[i+1]; i += 2
    else: i += 1
if not data: data = sys.stdin.read()
try: obj = json.loads(data)
except Exception: sys.exit(1)
cur = obj
for p in expr.lstrip("@.").split("."):
    if not p: continue
    if isinstance(cur, dict) and p in cur: cur = cur[p]
    else: sys.exit(1)
if isinstance(cur, bool): print("true" if cur else "false")
elif isinstance(cur, (dict, list)): print(json.dumps(cur))
else: print(cur)
""")
    # Stateful uci mock
    write_exe(os.path.join(bdir, 'uci'), f"""#!/usr/bin/env python3
import json, sys
f = {uci_file!r}
d = json.load(open(f))
args = [a for a in sys.argv[1:] if a != '-q']
if not args: sys.exit(0)
cmd = args[0]
if cmd == 'get' and len(args) > 1:
    k = args[1]
    if k in d and d[k] != "":
        print(d[k])
        sys.exit(0)
    sys.exit(1)
elif cmd == 'set' and len(args) > 1 and '=' in args[1]:
    k, v = args[1].split('=', 1)
    d[k] = v
    json.dump(d, open(f, 'w'))
elif cmd == 'add_list' and len(args) > 1 and '=' in args[1]:
    k, v = args[1].split('=', 1)
    d[k] = (d.get(k, '') + ' ' + v).strip()
    json.dump(d, open(f, 'w'))
elif cmd == 'delete' and len(args) > 1:
    k = args[1]
    d.pop(k, None)
    for key in list(d.keys()):
        if key.startswith(k + '.'):
            d.pop(key, None)
    json.dump(d, open(f, 'w'))
sys.exit(0)
""")
    write_exe(os.path.join(bdir, 'ip'), f"""#!/usr/bin/env python3
import json, sys
st = json.load(open({state_file!r}))
args = sys.argv[1:]
if args[:3] == ["link", "show", "awgtest"]:
    sys.exit(0 if st["mode"] == "awg" else 1)
if args[:1] == ["rule"]:
    print("1000: from 192.168.1.0/24 lookup 200" if st["mode"] == "awg" else "0: from all lookup local")
    sys.exit(0)
if args[:4] == ["route", "show", "table", "200"]:
    print("default dev awgtest" if st["mode"] == "awg" else "")
    sys.exit(0)
if args[:2] == ["-4", "route"]:
    print("192.168.1.0/24 proto kernel scope link src 192.168.1.1")
    sys.exit(0)
sys.exit(0)
""")
    write_exe(os.path.join(bdir, 'awg'), """#!/bin/sh
now=$(date +%s)
case "$*" in
  *latest-handshakes*) echo "peer1 $((now - 5))" ;;
  *endpoints*) echo "peer1 203.0.113.10:51820" ;;
esac
""")
    write_exe(os.path.join(bdir, 'pidof'), f"""#!/usr/bin/env python3
import json, sys
st = json.load(open({state_file!r}))
if sys.argv[1] == "clash_meta" and st["mode"] in ("hy2", "airport"):
    print("4321"); sys.exit(0)
sys.exit(1)
""")
    write_exe(os.path.join(bdir, 'ping'), "#!/bin/sh\nexit 0\n")
    # Stateful nft mock driven by uci.json firewall.oclink_dns_redirect
    write_exe(os.path.join(bdir, 'nft'), f"""#!/usr/bin/env python3
import json, sys
d = json.load(open({uci_file!r}))
cmdline = ' '.join(sys.argv[1:])
has_redir = d.get('firewall.oclink_dns_redirect') == 'redirect'
if 'chain inet fw4 dstnat_lan' in cmdline:
    if has_redir:
        print('ip daddr != 192.168.1.1 udp dport 53 redirect to :53 comment "!fw4: OCLink-LAN-DNS-Redirect"')
elif 'chain inet fw4 dstnat' in cmdline:
    print('iifname "br-lan" jump dstnat_lan comment "!fw4: Handle lan IPv4/IPv6 dstnat traffic"')
elif 'table inet fw4' in cmdline:
    if has_redir:
        print('chain dstnat_lan {{ ip daddr != 192.168.1.1 udp dport 53 redirect to :53 comment "!fw4: OCLink-LAN-DNS-Redirect" }}')
sys.exit(0)
""")
    # Curl mock supporting BOTH direct URL and `-K <config_file>` (verifying URLs never hit argv)
    write_exe(os.path.join(bdir, 'curl'), f"""#!/usr/bin/env python3
import json, re, sys
args = sys.argv[1:]
open({curl_argv_log!r}, "a").write(" ".join(args) + "\\n")
st = json.load(open({state_file!r}))
url = ""
if "-K" in args:
    cfg_path = args[args.index("-K") + 1]
    txt = open(cfg_path).read()
    m = re.search(r'^url\\s*=\\s*"(.*)"$', txt, re.M)
    if m:
        url = m.group(1).replace('\\\\"', '"').replace('\\\\\\\\', '\\\\')
if not url and args:
    url = args[-1]
if "sub.example.invalid/bad" in url:
    if "-o" in args:
        open(args[args.index("-o")+1], "w").write("<html><body>Login Required</body></html>")
    if "-w" in args: print("200")
    sys.exit(0)
if "sub.example.invalid/ok" in url or "sub.example.invalid/aes" in url:
    if "-o" in args:
        if "/aes" in url:
            import subprocess as sp
            plain = b"proxies:\\n  - name: AES-Node-1\\n    type: ss\\n    server: 1.1.1.1\\n    port: 443\\n"
            enc = sp.check_output(["openssl", "enc", "-base64", "-A", "-aes-256-cbc", "-pbkdf2", "-pass", "pass:MY_AES_PASS_77"], input=plain)
            open(args[args.index("-o")+1], "wb").write(enc)
        else:
            open(args[args.index("-o")+1], "w").write("proxies:\\n  - name: AP-Tokyo-1\\n    type: ss\\n    server: 1.1.1.1\\n    port: 443\\n  - name: AP-SG-2\\n    type: ss\\n    server: 198.51.100.2\\n    port: 443\\n")
    if "-D" in args:
        open(args[args.index("-D")+1], "w").write("HTTP/1.1 200 OK\\r\\nsubscription-userinfo: upload=100; download=200; total=1000; expire=1900000000\\r\\n")
    if "-w" in args: print("200")
    sys.exit(0)
if "/configs" in url:
    print('{{"mode":"rule"}}')
elif "/proxies/Main-Select" in url:
    if "PUT" in args:
        d = json.loads(args[args.index("--data")+1])
        st["main_select"] = d["name"]
        json.dump(st, open({state_file!r}, "w"))
        if "-w" in args: print("204")
    else:
        print(json.dumps({{"now": st["main_select"]}}))
elif "cdn-cgi/trace" in url:
    print("ip=203.0.113.10\\nloc=JP")
else:
    print("{{}}")
""")
    # Stateful mock-lg recording every leakguard action
    write_exe(os.path.join(root, 'mock-lg'), f'#!/bin/sh\necho "$1" >> {lg_log!r}\nexit 0\n')
    write_exe(os.path.join(root, 'awg-init'), f"""#!/usr/bin/env python3
import json, sys
st = json.load(open({state_file!r}))
if sys.argv[1] in ("start", "restart"): st["mode"] = "awg"
elif sys.argv[1] == "stop" and st["mode"] == "awg": st["mode"] = "stopped"
json.dump(st, open({state_file!r}, "w"))
""")
    write_exe(os.path.join(root, 'oc-init'), f"""#!/usr/bin/env python3
import json, sys
st = json.load(open({state_file!r}))
if sys.argv[1] in ("start", "restart"): st["mode"] = "hy2"
elif sys.argv[1] == "stop" and st["mode"] in ("hy2", "airport"): st["mode"] = "stopped"
elif sys.argv[1] == "status":
    print("running" if st["mode"] in ("hy2", "airport") else "inactive")
json.dump(st, open({state_file!r}, "w"))
""")
    write_exe(os.path.join(root, 'noop-init'), "#!/bin/sh\nexit 0\n")
    write_exe(os.path.join(root, 'mock-clash'), """#!/bin/sh
if grep -q 'INVALID_SYNTAX' "$3" 2>/dev/null; then
  echo "invalid yaml" >&2; exit 1
fi
exit 0
""")

    env = os.environ.copy()
    env.update({
        'PATH': bdir + ':' + env['PATH'],
        'OC_DISABLE_UCODE': '1',
        'OCLINK_LIB_DIR': base,
        'OC_MODE_STATE_DIR': os.path.join(root, 'tmp/oc-mode'),
        'UCI_CONFIG_DIR': os.path.join(root, 'etc/config'),
        'AWG_DIR': os.path.join(root, 'etc/awg'),
        'AWG_CONF': os.path.join(root, 'etc/awg/awgtest.conf'),
        'AWG_META': os.path.join(root, 'etc/awg/active.meta'),
        'AWG_INIT': os.path.join(root, 'awg-init'),
        'AWG_HANDSHAKE_WAIT_SEC': '1',
        'OC_INIT': os.path.join(root, 'oc-init'),
        'LG_INIT': os.path.join(root, 'noop-init'),
        'LG_BIN': os.path.join(root, 'mock-lg'),
        'FW_INIT': os.path.join(root, 'noop-init'),
        'DNS_INIT': os.path.join(root, 'noop-init'),
        'CLASH_CORE': os.path.join(root, 'mock-clash'),
        'OC_CFG_DEFAULT': cfg_yaml,
        'AIRPORT_DIR': os.path.join(root, 'etc/openclash/airports'),
        'PROVIDER_DIR': os.path.join(root, 'etc/openclash/proxy_provider'),
        'LEAKGUARD_TOKEN_FILE': os.path.join(root, 'etc/leakguard.token'),
        'LEAKGUARD_CONF': os.path.join(root, 'etc/leakguard.conf'),
        'LEAKGUARD_STATUS_FILE': os.path.join(root, 'tmp/leakguard/status.json'),
        'LEAKGUARD_BIN': os.path.join(root, 'mock-lg'),
        'OC_MODE_MANAGER': os.path.join(base, 'oc-mode-manager'),
        'OC_AWG_MANAGER': os.path.join(base, 'oc-awg-manager'),
        'OC_AIRPORT_MANAGER': os.path.join(base, 'oc-airport-manager'),
    })
    return env

def run_suite(script_dir):
    tmp = tempfile.mkdtemp(prefix='oc-suite-')
    results = {}
    def check(cid, ok, detail=""):
        results[cid] = (bool(ok), detail)
    try:
        env = make_mock_env(tmp)
        env['OCLINK_LIB_DIR'] = script_dir
        env['OC_MODE_MANAGER'] = os.path.join(script_dir, 'oc-mode-manager')
        env['OC_AWG_MANAGER'] = os.path.join(script_dir, 'oc-awg-manager')
        env['OC_AIRPORT_MANAGER'] = os.path.join(script_dir, 'oc-airport-manager')
        lg_log = os.path.join(tmp, 'lg_calls.log')
        curl_argv_log = os.path.join(tmp, 'curl_argv.log')

        def call_cgi(qs, headers=None, body=None):
            e = env.copy()
            e['QUERY_STRING'] = qs
            e['REQUEST_METHOD'] = 'POST' if body is not None else 'GET'
            if body is not None: e['CONTENT_LENGTH'] = str(len(body.encode()))
            if headers: e.update(headers)
            p = subprocess.run(['/bin/sh', os.path.join(script_dir, 'oc-control.cgi')],
                               input=body, text=True, capture_output=True, env=e)
            parts = p.stdout.split('\n\n', 1)
            payload = parts[1] if len(parts) > 1 else p.stdout
            return json.loads(payload)

        # C1: Bad token rejected
        r = call_cgi('action=status', {'HTTP_X_OC_TOKEN': 'WRONG'})
        check('C1_AUTH_REJECT', r.get('ok') is False and r.get('code') == 'BAD_TOKEN', str(r))

        # C2: Header token accepted
        r = call_cgi('action=status', {'HTTP_X_OC_TOKEN': 'TOK_SECRET_999'})
        check('C2_AUTH_HEADER', r.get('ok') is True and r.get('api_version') == 2, str(r))

        # C3: Block without confirm=1 MUST be rejected and NEVER invoke leakguard block
        open(lg_log, 'w').close()
        r = call_cgi('action=block', {'HTTP_X_OC_TOKEN': 'TOK_SECRET_999'})
        lg_c3 = open(lg_log).read().splitlines()
        check('C3_BLOCK_CONFIRM', r.get('ok') is False and r.get('code') == 'CONFIRM_REQUIRED' and 'block' not in lg_c3, str((r, lg_c3)))

        # C4: Block with confirm=1 MUST actually invoke leakguard block
        open(lg_log, 'w').close()
        r = call_cgi('action=block&confirm=1', {'HTTP_X_OC_TOKEN': 'TOK_SECRET_999'})
        lg_c4 = open(lg_log).read().splitlines()
        check('C4_BLOCK_CONFIRMED', r.get('ok') is True and r.get('blocked') is True and 'block' in lg_c4, str((r, lg_c4)))

        # C5: Interval validation rejects out-of-range, accepts valid 60s
        r_bad = call_cgi('action=lg_config_set&check_interval=2', {'HTTP_X_OC_TOKEN': 'TOK_SECRET_999'})
        r_ok = call_cgi('action=lg_config_set&check_interval=60', {'HTTP_X_OC_TOKEN': 'TOK_SECRET_999'})
        r_get = call_cgi('action=lg_config_get', {'HTTP_X_OC_TOKEN': 'TOK_SECRET_999'})
        check('C5_INTERVAL_CFG', r_bad.get('ok') is False and r_ok.get('ok') is True and r_get.get('check_interval') == 60, str((r_bad, r_get)))

        # C6: AWG profile list NEVER leaks PrivateKey
        r = call_cgi('action=awg_profile_list', {'HTTP_X_OC_TOKEN': 'TOK_SECRET_999'})
        raw_s = json.dumps(r)
        check('C6_AWG_NO_PRIVKEY', r.get('ok') is True and 'SUPER_SECRET_PRIVKEY_12345' not in raw_s and len(r.get('profiles', [])) == 1, raw_s)

        # C7: Mode manager awg -> hy2 succeeds with real read-back
        p = subprocess.run(['/bin/sh', os.path.join(script_dir, 'oc-mode-manager'), 'switch', 'hy2', 'enhanced', '', 'sync'],
                           capture_output=True, text=True, env=env)
        task = json.load(open(os.path.join(tmp, 'tmp/oc-mode/task.json')))
        check('C7_MODE_AWG_TO_HY2', p.returncode == 0 and task['state'] == 'succeeded' and task['to'] == 'hy2', str(task))

        # C8: Mode manager failure disconnects (fail-closed block honoring allow_ips) FIRST, then awaits explicit rollback
        open(lg_log, 'w').close()
        e_fail = env.copy()
        e_fail['OC_MODE_SIMULATE_FAIL_STAGE'] = 'verify_awg'
        p = subprocess.run(['/bin/sh', os.path.join(script_dir, 'oc-mode-manager'), 'switch', 'awg', 'enhanced', '', 'sync'],
                           capture_output=True, text=True, env=e_fail)
        task = json.load(open(os.path.join(tmp, 'tmp/oc-mode/task.json')))
        lg_after_fail = open(lg_log).read().splitlines()
        p_rb = subprocess.run(['/bin/sh', os.path.join(script_dir, 'oc-mode-manager'), 'rollback'],
                              capture_output=True, text=True, env=env)
        st_after = json.load(open(os.path.join(tmp, 'state.json')))
        lg_after_rb = open(lg_log).read().splitlines()
        check('C8_MODE_FAIL_BLOCK_AND_ROLLBACK',
              p.returncode != 0
              and task['state'] == 'blocked_awaiting_rollback'
              and task['rolled_back'] is False
              and 'switch_block' in lg_after_fail
              and p_rb.returncode == 0
              and 'switch_allow' in lg_after_rb
              and st_after['mode'] == 'hy2',
              str((task, lg_after_fail, lg_after_rb, st_after)))

        # C9: Airport manager masks subscription URL, passes URL via curl -K (never argv), & validates HTML failure vs valid YAML
        open(curl_argv_log, 'w').close()
        sub_body = json.dumps({"id": "demo", "name": "DemoAP", "url": "https://sub.example.invalid/ok?token=MY_SECRET_SUB_TOK"})
        r_save = call_cgi('action=airport_save', {'HTTP_X_OC_TOKEN': 'TOK_SECRET_999'}, body=sub_body)
        r_list = call_cgi('action=airport_list', {'HTTP_X_OC_TOKEN': 'TOK_SECRET_999'})
        r_upd = call_cgi('action=airport_update&id=demo', {'HTTP_X_OC_TOKEN': 'TOK_SECRET_999'})
        bad_body = json.dumps({"id": "badap", "name": "BadAP", "url": "https://sub.example.invalid/bad?token=BAD_TOK"})
        call_cgi('action=airport_save', {'HTTP_X_OC_TOKEN': 'TOK_SECRET_999'}, body=bad_body)
        r_bad_upd = call_cgi('action=airport_update&id=badap', {'HTTP_X_OC_TOKEN': 'TOK_SECRET_999'})
        curl_argv_c9 = open(curl_argv_log).read()
        check('C9_AIRPORT_MASK_AND_VALIDATE',
              r_save.get('ok') is True and 'MY_SECRET_SUB_TOK' not in json.dumps(r_list)
              and 'MY_SECRET_SUB_TOK' not in curl_argv_c9 and '-K ' in curl_argv_c9
              and r_upd.get('ok') is True and r_upd.get('node_count') == 2
              and r_bad_upd.get('ok') is False,
              str((r_list, r_upd, r_bad_upd, curl_argv_c9)))

        # C10: Kernel config read works & write strictly requires confirm=1
        r_kg = call_cgi('action=router_kernel_get', {'HTTP_AUTHORIZATION': 'Bearer TOK_SECRET_999'})
        r_ks_no = call_cgi('action=router_kernel_set', {'HTTP_AUTHORIZATION': 'Bearer TOK_SECRET_999'}, body='{"firewall":{"flow_offloading":false}}')
        check('C10_KERNEL_CONFIG_CONFIRM',
              r_kg.get('ok') is True and 'firewall' in r_kg and 'openclash_core' in r_kg
              and r_ks_no.get('ok') is False and r_ks_no.get('code') == 'CONFIRM_REQUIRED',
              str((r_kg.get('ok'), r_ks_no)))

        # C11: Airport default full UA, interval, AES decryption, and ZERO key leakage in airport_list
        aes_body = json.dumps({
            "id": "encap", "name": "EncAP", "url": "https://sub.example.invalid/aes?t=SECRET_Q",
            "update_interval": 86400, "aes_key": "MY_AES_PASS_77", "age_key": "AGE-SECRET-KEY-1DUMMYTESTKEY"
        })
        r_es = call_cgi('action=airport_save', {'HTTP_AUTHORIZATION': 'Bearer TOK_SECRET_999'}, body=aes_body)
        r_el = call_cgi('action=airport_list', {'HTTP_AUTHORIZATION': 'Bearer TOK_SECRET_999'})
        r_eu = call_cgi('action=airport_update&id=encap', {'HTTP_AUTHORIZATION': 'Bearer TOK_SECRET_999'})
        el_raw = json.dumps(r_el)
        enc_item = next((x for x in r_el.get('sources', []) if x['id'] == 'encap'), {})
        check('C11_AIRPORT_UA_AES_AGE_INTERVAL',
              r_es.get('ok') is True
              and 'ClashMeta/1.19.33' in enc_item.get('ua', '')
              and enc_item.get('update_interval') == 86400
              and enc_item.get('has_aes_key') is True and enc_item.get('has_age_key') is True
              and 'MY_AES_PASS_77' not in el_raw and 'AGE-SECRET-KEY-1DUMMYTESTKEY' not in el_raw
              and r_eu.get('ok') is True and r_eu.get('node_count') == 1,
              str((r_es, enc_item, r_eu)))

        # C12: Portable b64 fallback (no base64 binary) + 2-stage AWG watchdog
        b64_out = subprocess.run(
            ['/bin/sh', '-c', f'. "{os.path.join(script_dir, "oc-json.sh")}"; b64_encode_str "hello-awg"'],
            capture_output=True, text=True, env=env
        )
        b64_min_bin = os.path.join(tmp, 'minbin')
        os.makedirs(b64_min_bin, exist_ok=True)
        for cmd in ('sh', 'od', 'awk', 'tr'):
            p_cmd = shutil.which(cmd)
            if p_cmd:
                dst = os.path.join(b64_min_bin, cmd)
                if not os.path.exists(dst):
                    os.symlink(p_cmd, dst)
        b64_posix = subprocess.run(
            ['/bin/sh', '-c', f'. "{os.path.join(script_dir, "oc-json.sh")}"; b64_encode_str "hello-awg"'],
            capture_output=True, text=True, env={'PATH': b64_min_bin}
        )
        b64_utf8 = subprocess.run(
            ['/bin/sh', '-c', f'. "{os.path.join(script_dir, "oc-json.sh")}"; b64_encode_str "VPS-待填写"'],
            capture_output=True, text=True, env={'PATH': b64_min_bin}
        )
        b64_ok = (
            b64_out.stdout.strip() == 'aGVsbG8tYXdn'
            and b64_posix.stdout.strip() == 'aGVsbG8tYXdn'
            and b64_utf8.stdout.strip() == 'VlBTLeW+heWhq+WGmQ=='
        )

        # Watchdog isolated harness
        wd_dir = os.path.join(tmp, 'wd')
        wd_bin = os.path.join(wd_dir, 'bin')
        wd_state = os.path.join(wd_dir, 'state')
        os.makedirs(wd_bin, exist_ok=True)
        os.makedirs(wd_state, exist_ok=True)
        wd_actions = os.path.join(wd_dir, 'actions.log')
        wd_ct = os.path.join(wd_dir, 'nf_conntrack')
        wd_mode = os.path.join(wd_dir, 'mock_mode.json')
        open(wd_actions, 'w').close()
        open(os.path.join(wd_dir, 'active.meta'), 'w').write('DNS=10.0.0.1\n')
        open(wd_ct, 'w').write('ipv4 2 udp 17 170 src=192.0.2.2 dst=203.0.113.10 sport=41000 dport=51820 packets=100 bytes=1000 src=203.0.113.10 dst=192.0.2.2 sport=51820 dport=41000 packets=50 bytes=500 [ASSURED]\n')

        open(os.path.join(wd_bin, 'ip'), 'w').write("""#!/bin/sh
case "$*" in
  "link show awgtest") echo "awgtest: UP"; exit 0 ;;
  "route show default") echo "default via 192.0.2.1 dev eth1"; exit 0 ;;
esac
exit 0
""")
        open(os.path.join(wd_bin, 'pidof'), 'w').write("#!/bin/sh\nexit 1\n")
        open(os.path.join(wd_bin, 'nslookup'), 'w').write("#!/bin/sh\nexit 1\n")
        open(os.path.join(wd_bin, 'ping'), 'w').write(f"""#!/usr/bin/env python3
import json, re, sys
m = json.load(open({wd_mode!r}))
target = sys.argv[-1]
if target == '10.0.0.1':
    if m.get('bump_ct'):
        ct = open({wd_ct!r}).read()
        ct = re.sub(r'packets=(\\d+)', lambda mm: f'packets={{int(mm.group(1))+2}}', ct, count=1)
        open({wd_ct!r}, 'w').write(ct)
    sys.exit(0 if m.get('dns_ok') else 1)
sys.exit(0 if m.get('wan_ok') else 1)
""")
        open(os.path.join(wd_bin, 'awg'), 'w').write(f"""#!/usr/bin/env python3
import json, sys, time
m = json.load(open({wd_mode!r}))
args = ' '.join(sys.argv[1:])
if 'set awgtest listen-port 0' in args:
    open({wd_actions!r}, 'a').write('STAGE1_REBIND\\n')
    if m.get('stage1_fixes'):
        m['hs_age'] = 2; m['dns_ok'] = True; m['sport'] = 42999
        json.dump(m, open({wd_mode!r}, 'w'))
elif 'latest-handshakes' in args:
    ts = int(time.time()) - int(m.get('hs_age', 10))
    print(f"peer1 {{ts}}")
elif 'listen-port' in args:
    print(m.get('sport', 41000))
elif 'endpoints' in args:
    print('peer1 203.0.113.10:51820')
elif 'transfer' in args:
    print('peer1 1000 2000')
""")
        wd_init = os.path.join(wd_dir, 'awg-router')
        open(wd_init, 'w').write(f"""#!/usr/bin/env python3
import json, sys
open({wd_actions!r}, 'a').write('STAGE2_RESTART\\n')
m = json.load(open({wd_mode!r}))
if m.get('stage2_fixes'):
    m['hs_age'] = 3; m['dns_ok'] = True; m['sport'] = 43888
    json.dump(m, open({wd_mode!r}, 'w'))
""")
        for fn in ('ip', 'pidof', 'nslookup', 'ping', 'awg'):
            os.chmod(os.path.join(wd_bin, fn), 0o755)
        os.chmod(wd_init, 0o755)

        wd_env = os.environ.copy()
        wd_env.update({
            'PATH': wd_bin + ':' + os.environ['PATH'],
            'AWG_WATCHDOG_STATE_DIR': wd_state,
            'AWG_META': os.path.join(wd_dir, 'active.meta'),
            'AWG_INIT': wd_init,
            'AWG_TRANS_CONF': os.path.join(wd_dir, 'no-trans.conf'),
            'AWG_CONNTRACK_FILE': wd_ct,
            'OC_MODE_LOCK': os.path.join(wd_dir, 'no.lock'),
            'RECOVER_WAIT_SEC': '0',
            'EVIDENCE_SAMPLE_SEC': '0',
            'COOLDOWN_SEC': '300',
            'FAIL_THRESHOLD': '3',
        })
        wd_script = os.path.join(script_dir, 'oc-awg-watchdog')

        json.dump({'wan_ok': False, 'dns_ok': False, 'hs_age': 5000, 'stage1_fixes': True, 'stage2_fixes': True, 'bump_ct': True}, open(wd_mode, 'w'))
        for _ in range(4):
            subprocess.run(['/bin/sh', wd_script, 'check'], check=True, env=wd_env)
        wan_down_actions = open(wd_actions).read()
        wan_down_st = json.load(open(os.path.join(wd_state, 'status.json')))

        json.dump({'wan_ok': True, 'dns_ok': False, 'hs_age': 5000, 'stage1_fixes': True, 'stage2_fixes': True, 'bump_ct': True}, open(wd_mode, 'w'))
        subprocess.run(['/bin/sh', wd_script, 'check'], check=True, env=wd_env)
        subprocess.run(['/bin/sh', wd_script, 'check'], check=True, env=wd_env)
        acts_before_3 = open(wd_actions).read()
        subprocess.run(['/bin/sh', wd_script, 'check'], check=True, env=wd_env)
        acts_after_s1 = open(wd_actions).read()
        wd_log_s1 = open(os.path.join(wd_state, 'watchdog.log')).read()

        os.remove(os.path.join(wd_state, 'last_recover'))
        open(wd_actions, 'w').close()
        json.dump({'wan_ok': True, 'dns_ok': False, 'hs_age': 5000, 'stage1_fixes': False, 'stage2_fixes': True, 'bump_ct': False}, open(wd_mode, 'w'))
        for _ in range(3):
            subprocess.run(['/bin/sh', wd_script, 'check'], check=True, env=wd_env)
        acts_after_s2 = open(wd_actions).read()

        open(wd_actions, 'w').close()
        json.dump({'wan_ok': True, 'dns_ok': False, 'hs_age': 5000, 'stage1_fixes': True, 'stage2_fixes': True, 'bump_ct': False}, open(wd_mode, 'w'))
        for _ in range(3):
            subprocess.run(['/bin/sh', wd_script, 'check'], check=True, env=wd_env)
        acts_cooldown = open(wd_actions).read()
        cd_st = json.load(open(os.path.join(wd_state, 'status.json')))

        check('C12_AWG_WATCHDOG_AND_B64',
              b64_ok
              and wan_down_actions == '' and wan_down_st.get('state') == 'wan_down'
              and acts_before_3 == ''
              and 'STAGE1_REBIND' in acts_after_s1 and 'STAGE2_RESTART' not in acts_after_s1
              and 'verdict=path_or_nat_drop' in wd_log_s1
              and 'STAGE1_REBIND' in acts_after_s2 and 'STAGE2_RESTART' in acts_after_s2
              and acts_cooldown == '' and cd_st.get('state') == 'cooldown',
              str((b64_ok, wan_down_actions, wan_down_st, acts_before_3, acts_after_s1, acts_after_s2, acts_cooldown, cd_st)))

        # C13: AWG transport switcher (direct / fec / fec_faketcp), key redaction & auto-rollback
        def _wexe(path, content):
            with open(path, 'w') as _f: _f.write(content)
            os.chmod(path, 0o755)
        sp_bin = os.path.join(tmp, 'mock-speederv2')
        u2r_bin = os.path.join(tmp, 'mock-udp2raw')
        _wexe(sp_bin, '#!/bin/sh\nexit 0\n')
        _wexe(u2r_bin, '#!/bin/sh\nexit 0\n')
        tr_env = env.copy()
        tr_env['SPEEDER_BIN'] = sp_bin
        tr_env['UDP2RAW_BIN'] = u2r_bin
        tr_env['AWG_TRANS_CONF'] = os.path.join(tmp, 'etc/awg/transport.conf')
        tr_env['AWG_TRANS_KEY_FILE'] = os.path.join(tmp, 'etc/awg/transport.key')
        tr_env['FEC_PID_FILE'] = os.path.join(tmp, 'fec.pid')
        tr_env['UDP2RAW_PID_FILE'] = os.path.join(tmp, 'u2r.pid')
        tr_payload = json.dumps({
            "transport": "fec",
            "fec_server": "198.51.100.10:4098",
            "raw_server": "198.51.100.10:4099",
            "fec_mode": 0,
            "fec_param": "1:3,2:4,4:5,8:8,14:12,20:16",
            "fec_timeout": 8,
            "fec_interval": "5",
            "fec_mtu": 1410,
            "fec_sock_buf": 2048,
            "key": "SUPER_SECRET_TRANS_KEY_777"
        })
        p_t1 = subprocess.run(['/bin/sh', os.path.join(script_dir, 'oc-awg-manager'), 'transport_set', 'fec'],
                              input=tr_payload, capture_output=True, text=True, env=tr_env)
        r_t1 = json.loads(p_t1.stdout.strip()) if p_t1.stdout.strip() else {}
        # Second transport_set omitting FEC_INTERVAL/FEC_MTU/FEC_SOCK_BUF must preserve them
        p_t2 = subprocess.run(['/bin/sh', os.path.join(script_dir, 'oc-awg-manager'), 'transport_set', 'fec'],
                              input='{}', capture_output=True, text=True, env=tr_env)
        tconf_txt = open(tr_env['AWG_TRANS_CONF']).read() if os.path.exists(tr_env['AWG_TRANS_CONF']) else ''
        fec_tuning_preserved = (
            p_t2.returncode == 0
            and 'FEC_INTERVAL=5' in tconf_txt
            and 'FEC_MTU=1410' in tconf_txt
            and 'FEC_SOCK_BUF=2048' in tconf_txt
        )
        # Verify awg-router.init passes --sock-buf 2048 -i 5 --mtu 1410 for fec, and omits --mtu for fec_faketcp
        sp_argv_log = os.path.join(tmp, 'sp_argv.log')
        sp_rec = os.path.join(tmp, 'rec-speederv2')
        u2r_rec = os.path.join(tmp, 'rec-udp2raw')
        real_sleep = shutil.which('sleep') or '/bin/sleep'
        _wexe(sp_rec, f'#!/bin/sh\necho "$*" >> {sp_argv_log!r}\nexec {real_sleep} 30\n')
        _wexe(u2r_rec, f'#!/bin/sh\nexec {real_sleep} 30\n')
        tr_init_bin = os.path.join(tmp, 'tr-init-bin')
        os.makedirs(tr_init_bin, exist_ok=True)
        _wexe(os.path.join(tr_init_bin, 'awg'), '#!/bin/sh\nif [ "$3" = "peers" ]; then echo "PEER_PUB_DEMO"; fi\nexit 0\n')
        _wexe(os.path.join(tr_init_bin, 'sleep'), '#!/bin/sh\nexit 0\n')
        _wexe(os.path.join(tr_init_bin, 'logger'), '#!/bin/sh\nexit 0\n')
        _wexe(os.path.join(tr_init_bin, 'nft'), '#!/bin/sh\nexit 0\n')
        init_src_c13 = '\n'.join(open(os.path.join(script_dir, 'awg-router.init')).read().splitlines()[1:])
        init_funcs_c13 = os.path.join(tmp, 'awg-router-c13.sh')
        open(init_funcs_c13, 'w').write(init_src_c13 + '\n')
        tr_init_env = tr_env.copy()
        tr_init_env.update({
            'PATH': tr_init_bin + ':' + tr_env['PATH'],
            'SPEEDER_BIN': sp_rec,
            'UDP2RAW_BIN': u2r_rec,
            'AWG_TRANS_FAILED_FILE': os.path.join(tmp, 'tr-failed'),
            'AWG_SPEEDER_LOG': os.path.join(tmp, 'sp.log'),
            'AWG_UDP2RAW_LOG': os.path.join(tmp, 'u2r.log'),
        })
        open(sp_argv_log, 'w').close()
        subprocess.run(['/bin/sh', '-c', f'. "{init_funcs_c13}"; start_transport_if_needed; stop_transports'],
                       capture_output=True, text=True, env=tr_init_env, check=True)
        fec_cmd_line = open(sp_argv_log).read().strip()
        fec_flags_ok = ('--sock-buf 2048' in fec_cmd_line and '-i 5' in fec_cmd_line and '--mtu 1410' in fec_cmd_line)
        # Switch temporary copy to fec_faketcp and confirm --mtu is omitted
        ft_conf = os.path.join(tmp, 'etc/awg/transport-ft.conf')
        open(ft_conf, 'w').write(tconf_txt.replace('TRANSPORT=fec', 'TRANSPORT=fec_faketcp', 1))
        tr_ft_env = tr_init_env.copy()
        tr_ft_env['AWG_TRANS_CONF'] = ft_conf
        open(sp_argv_log, 'w').close()
        subprocess.run(['/bin/sh', '-c', f'. "{init_funcs_c13}"; start_transport_if_needed; stop_transports'],
                       capture_output=True, text=True, env=tr_ft_env, check=True)
        ft_cmd_line = open(sp_argv_log).read().strip()
        ft_flags_ok = ('--sock-buf 2048' in ft_cmd_line and '-i 5' in ft_cmd_line and '--mtu' not in ft_cmd_line)

        p_tg = subprocess.run(['/bin/sh', os.path.join(script_dir, 'oc-awg-manager'), 'transport_get'],
                              capture_output=True, text=True, env=tr_env)
        r_tg = json.loads(p_tg.stdout.strip()) if p_tg.stdout.strip() else {}
        p_tbad = subprocess.run(['/bin/sh', os.path.join(script_dir, 'oc-awg-manager'), 'transport_set', 'bogus'],
                                input='', capture_output=True, text=True, env=tr_env)
        r_tbad = json.loads(p_tbad.stdout.strip()) if p_tbad.stdout.strip() else {}
        # Verify FakeTCP rejects non-IP hostname
        p_thost = subprocess.run(['/bin/sh', os.path.join(script_dir, 'oc-awg-manager'), 'transport_set', 'fec_faketcp'],
                                 input=json.dumps({"raw_server": "vpn.example.invalid:4099"}), capture_output=True, text=True, env=tr_env)
        r_thost = json.loads(p_thost.stdout.strip()) if p_thost.stdout.strip() else {}
        # Simulate handshake failure while awgtest is UP -> must rollback back to fec!
        st_tr = json.load(open(os.path.join(tmp, 'state.json')))
        st_tr['mode'] = 'awg'
        json.dump(st_tr, open(os.path.join(tmp, 'state.json'), 'w'))
        fail_awg_bin = os.path.join(tmp, 'fail-bin')
        os.makedirs(fail_awg_bin, exist_ok=True)
        _wexe(os.path.join(fail_awg_bin, 'awg'), '#!/bin/sh\nif [ "$2" = "awgtest" ] && [ "$3" = "latest-handshakes" ]; then echo "pub 0"; fi\nexit 0\n')
        _wexe(os.path.join(fail_awg_bin, 'nft'), '#!/bin/sh\nexit 0\n')
        tr_fail_env = tr_env.copy()
        tr_fail_env['PATH'] = fail_awg_bin + ':' + tr_env['PATH']
        p_trb = subprocess.run(['/bin/sh', os.path.join(script_dir, 'oc-awg-manager'), 'transport_set', 'fec_faketcp'],
                               input='', capture_output=True, text=True, env=tr_fail_env)
        r_trb = json.loads(p_trb.stdout.strip()) if p_trb.stdout.strip() else {}
        p_tafter = subprocess.run(['/bin/sh', os.path.join(script_dir, 'oc-awg-manager'), 'transport_get'],
                                  capture_output=True, text=True, env=tr_env)
        r_tafter = json.loads(p_tafter.stdout.strip()) if p_tafter.stdout.strip() else {}
        r_tcgi = call_cgi('action=awg_transport_get', {'HTTP_X_OC_TOKEN': 'TOK_SECRET_999'})
        check('C13_AWG_TRANSPORT_SWITCH_AND_ROLLBACK',
              p_t1.returncode == 0 and r_t1.get('ok') is True and r_t1.get('transport') == 'fec'
              and fec_tuning_preserved and fec_flags_ok and ft_flags_ok
              and r_tg.get('has_key') is True and 'SUPER_SECRET_TRANS_KEY_777' not in json.dumps(r_tg)
              and r_tg.get('fec_interval') == '5' and r_tg.get('fec_mtu') == 1410 and r_tg.get('fec_sock_buf') == 2048
              and r_tbad.get('ok') is False and r_tbad.get('code') == 'BAD_TRANSPORT'
              and r_thost.get('ok') is False and r_thost.get('code') == 'BAD_RAW_SERVER'
              and r_trb.get('ok') is False and r_trb.get('rolled_back') is True
              and r_tafter.get('transport') == 'fec'
              and r_tcgi.get('ok') is True and r_tcgi.get('transport') == 'fec',
              str((r_t1, fec_tuning_preserved, fec_cmd_line, ft_cmd_line, r_tg, r_tbad, r_thost, r_trb, r_tafter, r_tcgi)))

        # C14: Stateful DNS hijack transition (false -> dns_hijack_on -> true across all 3 endpoints)
        # + real min_cache_ttl persistence & read-back + lg_config_set grace/allow_seconds.
        # Reset firewall.oclink_dns_redirect so we prove a real false -> true transition!
        u = json.load(open(os.path.join(tmp, 'uci.json')))
        u.pop('firewall.oclink_dns_redirect', None)
        json.dump(u, open(os.path.join(tmp, 'uci.json'), 'w'))

        r_mg0 = call_cgi('action=mode_get', {'HTTP_AUTHORIZATION': 'Bearer TOK_SECRET_999'})
        r_rdns0 = call_cgi('action=router_dns', {'HTTP_AUTHORIZATION': 'Bearer TOK_SECRET_999'})
        r_rk0 = call_cgi('action=router_kernel_get', {'HTTP_AUTHORIZATION': 'Bearer TOK_SECRET_999'})
        r_dh_no = call_cgi('action=dns_hijack_on', {'HTTP_AUTHORIZATION': 'Bearer TOK_SECRET_999'})
        r_dh_ok = call_cgi('action=dns_hijack_on&confirm=1', {'HTTP_AUTHORIZATION': 'Bearer TOK_SECRET_999'})
        r_mg1 = call_cgi('action=mode_get', {'HTTP_AUTHORIZATION': 'Bearer TOK_SECRET_999'})
        r_rdns1 = call_cgi('action=router_dns', {'HTTP_AUTHORIZATION': 'Bearer TOK_SECRET_999'})
        r_rk1 = call_cgi('action=router_kernel_get', {'HTTP_AUTHORIZATION': 'Bearer TOK_SECRET_999'})
        r_ttl_bad = call_cgi('action=router_kernel_set&confirm=1', {'HTTP_AUTHORIZATION': 'Bearer TOK_SECRET_999'}, body='{"dnsmasq":{"min_cache_ttl":9999}}')
        r_ttl_ok = call_cgi('action=router_kernel_set&confirm=1', {'HTTP_AUTHORIZATION': 'Bearer TOK_SECRET_999'}, body='{"dnsmasq":{"min_cache_ttl":60}}')
        r_lg_ga = call_cgi('action=lg_config_set&grace_seconds=45&allow_seconds=900', {'HTTP_AUTHORIZATION': 'Bearer TOK_SECRET_999'})
        check('C14_DNS_HIJACK_CONSISTENCY_AND_TUNING',
              r_mg0.get('dns_hijack_active') is False and r_rdns0.get('fw_dns_hijack') is False and r_rk0.get('firewall', {}).get('dns_hijack') is False
              and r_dh_no.get('ok') is False and r_dh_no.get('code') == 'CONFIRM_REQUIRED'
              and r_dh_ok.get('ok') is True and r_dh_ok.get('dns_hijack') is True
              and r_mg1.get('dns_hijack_active') is True and r_rdns1.get('fw_dns_hijack') is True and r_rk1.get('firewall', {}).get('dns_hijack') is True
              and r_ttl_bad.get('ok') is False and r_ttl_bad.get('code') == 'BAD_MIN_TTL'
              and r_ttl_ok.get('ok') is True and r_ttl_ok.get('dnsmasq', {}).get('min_cache_ttl') == 60
              and r_lg_ga.get('ok') is True and r_lg_ga.get('grace_seconds') == 45 and r_lg_ga.get('allow_seconds') == 900,
              str((r_mg0.get('dns_hijack_active'), r_mg1.get('dns_hijack_active'), r_dh_no, r_dh_ok, r_ttl_ok.get('dnsmasq'), r_lg_ga)))

        # C15: vps-provider-init preserves trailing `rules:` when VPS-Select is last group,
        # redact_secrets/redact_process_urls masks all secret flags & URL paths,
        # and awg-router.init setup_u2r_nft fails closed on unresolvable hostnames.
        vps_yaml = os.path.join(tmp, 'vps-last-group.yaml')
        open(vps_yaml, 'w').write(
            "mode: rule\n"
            "proxies:\n"
            "  - name: VPS-待填写\n"
            "    type: socks5\n"
            "    server: 127.0.0.1\n"
            "    port: 1080\n"
            "proxy-groups:\n"
            "- name: Main-Select\n"
            "  type: select\n"
            "  proxies:\n"
            "  - VPS-Select\n"
            "- name: VPS-Select\n"
            "  type: select\n"
            "  proxies:\n"
            "  - VPS-待填写\n"
            "rules:\n"
            "- DOMAIN-SUFFIX,example.com,Main-Select\n"
            "- MATCH,Main-Select\n"
        )
        vps_env = env.copy()
        vps_env.update({
            'VPS_CFG': vps_yaml,
            'VPS_PROVIDER_CANON_FILE': os.path.join(tmp, 'etc/openclash/vps-nodes.yaml'),
            'VPS_PROVIDER_RUNTIME_FILE': os.path.join(tmp, 'etc/openclash/proxy_provider/vps-nodes.yaml'),
            'VPS_NO_RESTART': '1',
        })
        p_vi = subprocess.run(['/bin/sh', os.path.join(script_dir, 'vps-provider-init.sh')],
                              capture_output=True, text=True, env=vps_env)
        migrated_txt = open(vps_yaml).read()
        vps_init_ok = (
            p_vi.returncode == 0
            and 'vps-provider:' in migrated_txt
            and 'rules:' in migrated_txt
            and '- MATCH,Main-Select' in migrated_txt
            and '- DOMAIN-SUFFIX,example.com,Main-Select' in migrated_txt
        )

        # Redaction test (no-space -k, --key=, pass:, -u, and URL path token)
        sample_ps = "speederv2 -c -kTOPSEC99 --key=TOPSEC88\nopenssl enc -pass pass:PASS77\ncurl -u admin:PW66 https://sub.example.invalid/secret-path/clash.yaml\n"
        p_red = subprocess.run(
            ['/bin/sh', '-c', f'. "{os.path.join(script_dir, "oc-json.sh")}"; redact_secrets | redact_process_urls'],
            input=sample_ps, capture_output=True, text=True, env=env
        )
        red_out = p_red.stdout
        redact_ok = all(s not in red_out for s in ('TOPSEC99', 'TOPSEC88', 'PASS77', 'admin:PW66', 'secret-path'))

        # awg-router.init setup_u2r_nft rejects unresolvable hostname & accepts IPv4
        u2r_bin_dir = os.path.join(tmp, 'u2r-bin')
        os.makedirs(u2r_bin_dir, exist_ok=True)
        _wexe(os.path.join(u2r_bin_dir, 'nft'), '#!/bin/sh\nexit 0\n')
        _wexe(os.path.join(u2r_bin_dir, 'nslookup'), '#!/bin/sh\nexit 1\n')
        u2r_env = os.environ.copy()
        u2r_env['PATH'] = u2r_bin_dir + ':' + os.environ['PATH']
        # Strip shebang `/etc/rc.common` so plain /bin/sh can source the functions offline
        init_src = '\n'.join(open(os.path.join(script_dir, 'awg-router.init')).read().splitlines()[1:])
        init_funcs = os.path.join(tmp, 'awg-router-funcs.sh')
        open(init_funcs, 'w').write(init_src + '\n')
        p_u2r_bad = subprocess.run(['/bin/sh', '-c', f'. "{init_funcs}"; setup_u2r_nft "bad.invalid:4099"'],
                                   capture_output=True, text=True, env=u2r_env)
        p_u2r_ok = subprocess.run(['/bin/sh', '-c', f'. "{init_funcs}"; setup_u2r_nft "198.51.100.10:4099"'],
                                  capture_output=True, text=True, env=u2r_env)
        u2r_ok = (p_u2r_bad.returncode != 0 and p_u2r_ok.returncode == 0)

        p_ji = subprocess.run(
            ['/bin/sh', '-c', f'. "{os.path.join(script_dir, "oc-json.sh")}"; printf "%s,%s,%s,%s,%s,%s" "$(json_int 0)" "$(json_int 000)" "$(json_int 08)" "$(json_int -05)" "$(json_int -00)" "$(json_int bad 7)"'],
            capture_output=True, text=True, env=env
        )
        ji_ok = (p_ji.stdout == '0,0,8,-5,0,7')

        check('C15_VPS_INIT_REDACT_AND_AWG_INIT',
              vps_init_ok and redact_ok and u2r_ok and ji_ok,
              str((vps_init_ok, p_vi.stderr, redact_ok, red_out, u2r_ok, p_ji.stdout)))
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
    return results

res = run_suite(base)
passed = sum(1 for ok, _ in res.values() if ok)
failed = [k for k, (ok, _) in res.items() if not ok]
for k, (ok, d) in res.items():
    print(f"  [{'PASS' if ok else 'FAIL'}] {k}" + ("" if ok else f" -> {d}"))
print(f"===== ROUTER SUITE: {passed} passed / {len(failed)} failed =====")
if failed:
    sys.exit(1)

# R1/R2 Mutation self-verification on isolated copies
MUTANTS = [
    ("M1_BYPASS_TOKEN", "oc-control.cgi", 'if [ "$req_token" != "$TOKEN" ]; then', 'if false; then', ['C1_AUTH_REJECT']),
    ("M2_SKIP_BLOCK_CONFIRM", "oc-control.cgi", 'if [ "$confirm" != "1" ] && [ "$confirm" != "true" ]; then', 'if false; then', ['C3_BLOCK_CONFIRM']),
    ("M3_SKIP_FAIL_BLOCK", "oc-mode-manager", '    "$LG_BIN" switch_block >/dev/null 2>&1 && blocked_ok=1 || blocked_ok=0', '    blocked_ok=0 # skipped fail-closed block', ['C8_MODE_FAIL_BLOCK_AND_ROLLBACK']),
    ("M4_LEAK_AIRPORT_URL", "oc-airport-manager", 'masked=$(mask_url "$url")', 'masked="$url"', ['C9_AIRPORT_MASK_AND_VALIDATE']),
    ("M5_SKIP_KERNEL_CONFIRM", "oc-openwrt.sh", '[ "$confirm" = "1" ] || { json_err "修改内核与底层配置需要确认 (confirm=1)" "CONFIRM_REQUIRED"; return 1; }', 'true', ['C10_KERNEL_CONFIG_CONFIRM']),
    ("M6_LEAK_AIRPORT_KEYS", "oc-airport-manager", 'has_aes=false; [ -n "$aes_k" ] && has_aes=true', 'has_aes=true; err="$aes_k"', ['C11_AIRPORT_UA_AES_AGE_INTERVAL']),
    ("M7_WATCHDOG_SKIP_WAN_GUARD", "oc-awg-watchdog", '  if ! wan_is_up; then', '  if false; then', ['C12_AWG_WATCHDOG_AND_B64']),
    ("M8_WATCHDOG_SKIP_STAGE1", "oc-awg-watchdog", '    awg set "$AWG_IF" listen-port 0 >/dev/null 2>&1 || true', '    true # skipped stage1', ['C12_AWG_WATCHDOG_AND_B64']),
    ("M9_TRANSPORT_SKIP_ROLLBACK", "oc-awg-manager", '        if [ -s "$bak_conf" ]; then cp "$bak_conf" "$TRANS_CONF" && chmod 600 "$TRANS_CONF"; else rm -f "$TRANS_CONF"; fi', '        true # skipped transport rollback', ['C13_AWG_TRANSPORT_SWITCH_AND_ROLLBACK']),
    ("M10_MISS_DSTNAT_LAN_DNS_HIJACK", "oc-mode-manager", '  if nft list chain inet fw4 dstnat_lan 2>/dev/null | grep -q \'OCLink-LAN-DNS-Redirect\\|dport 53.*redirect\'; then', '  if false; then', ['C14_DNS_HIJACK_CONSISTENCY_AND_TUNING']),
    ("M11_VPS_INIT_EATS_RULES", "vps-provider-init.sh", 'invps { if (/^[[:space:]]*-[[:space:]]+name:/ || /^[^[:space:]]/) { invps=0; print } ; next }', 'invps { if (/^[[:space:]]*-[[:space:]]+name:/) { invps=0; print } ; next }', ['C15_VPS_INIT_REDACT_AND_AWG_INIT']),
    ("M12_REDACT_LEAKS_KEY", "oc-json.sh", '-e \'s/(^|[[:space:]])(-k[[:space:]]*)[^[:space:]]+/\\1\\2***REDACTED***/g\'', '-e \'s/^NEVER_MATCH_KEY_REDACT$/x/\'', ['C15_VPS_INIT_REDACT_AND_AWG_INIT']),
    ("M13_DROP_FEC_TUNING_PRESERVE", "oc-awg-manager", 'j_fec_iv=$(jg \'@.fec_interval\'); [ -n "$j_fec_iv" ] && fec_iv="$j_fec_iv" || fec_iv=$(trans_get FEC_INTERVAL)', 'fec_iv="" # dropped FEC_INTERVAL preservation', ['C13_AWG_TRANSPORT_SWITCH_AND_ROLLBACK']),
]

print("--- R1/R2 MUTATION SELF-VERIFICATION ---")
all_mut_ok = True
for mid, fname, anchor, repl, expect_red in MUTANTS:
    iso = tempfile.mkdtemp(prefix='oc-mut-')
    try:
        shutil.copytree(base, os.path.join(iso, 'router'))
        tfile = os.path.join(iso, 'router', fname)
        src = open(tfile).read()
        assert src.count(anchor) == 1, f"{mid}: anchor count != 1 ({src.count(anchor)})"
        mut = src.replace(anchor, repl, 1)
        assert mut != src and anchor not in mut, f"{mid}: mutation did not apply!"
        open(tfile, 'w').write(mut)
        mres = run_suite(os.path.join(iso, 'router'))
        actual_red = sorted([k for k, (ok, _) in mres.items() if not ok])
        ok = actual_red == sorted(expect_red)
        if not ok: all_mut_ok = False
        print(f"  {'MUTANT-RED-OK' if ok else 'MUTANT-MISMATCH'} {mid} expected={expect_red} actual={actual_red}")
    finally:
        shutil.rmtree(iso, ignore_errors=True)

if not all_mut_ok:
    sys.exit(1)
print("ALL ROUTER TESTS & MUTATIONS PASSED")
PY
