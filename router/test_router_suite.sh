#!/bin/sh
# Comprehensive offline verification + R1/R2 mutation self-verification suite
# for OpenClash Link Router Companion v2 (CGI auth, mode manager + rollback,
# AWG multi-profile manager, Airport manager + URL masking, LeakGuard config).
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
    with open(os.path.join(root, 'etc/openclash/config/config.yaml'), 'w') as f:
        f.write(
            "mode: rule\nsecret: CLASH_SEC\nproxy-providers:\n  vps-provider:\n    type: file\n    path: /etc/openclash/vps-nodes.yaml\n"
            "proxies:\n  - name: Builtin-JP\n    type: ss\n    server: 1.2.3.4\n    port: 443\n"
            "proxy-groups:\n- name: Airport-Select\n  type: select\n  proxies:\n  - Builtin-JP\n"
            "- name: VPS-Select\n  type: select\n  use:\n  - vps-provider\n"
            "- name: Main-Select\n  type: select\n  proxies:\n  - Airport-Select\n  - VPS-Select\nrules:\n- MATCH,Main-Select\n"
        )
    with open(os.path.join(root, 'state.json'), 'w') as f:
        json.dump({"mode": "awg", "main_select": "VPS-Select"}, f)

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
    state_file = os.path.join(root, 'state.json')
    write_exe(os.path.join(bdir, 'uci'), f"""#!/bin/sh
case "$*" in
  *network.lan.ipaddr*) echo "192.168.1.1/24" ;;
  *openclash.config.config_path*) echo "{root}/etc/openclash/config/config.yaml" ;;
  *openclash.config.china_ip_route*) echo "0" ;;
  *) echo "" ;;
esac
""")
    write_exe(os.path.join(bdir, 'ip'), f"""#!/usr/bin/env python3
import json, sys
st = json.load(open("{state_file}"))
args = sys.argv[1:]
if args[:3] == ["link", "show", "awgtest"]:
    sys.exit(0 if st["mode"] == "awg" else 1)
if args[:1] == ["rule"]:
    print("1000: from 192.168.1.0/24 lookup 200" if st["mode"] == "awg" else "0: from all lookup local")
    sys.exit(0)
if args[:4] == ["route", "show", "table", "200"]:
    print("default dev awgtest" if st["mode"] == "awg" else "")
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
st = json.load(open("{state_file}"))
if sys.argv[1] == "clash_meta" and st["mode"] in ("hy2", "airport"):
    print("4321"); sys.exit(0)
sys.exit(1)
""")
    write_exe(os.path.join(bdir, 'ping'), "#!/bin/sh\nexit 0\n")
    write_exe(os.path.join(bdir, 'nft'), "#!/bin/sh\necho 'OCLink-LAN-DNS-Redirect'\n")
    write_exe(os.path.join(bdir, 'curl'), f"""#!/usr/bin/env python3
import json, sys
args = sys.argv[1:]
st = json.load(open("{state_file}"))
url = args[-1] if args else ""
if "sub.example.invalid/bad" in url:
    # Write HTML to -o file and return 200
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
            open(args[args.index("-o")+1], "w").write("proxies:\\n  - name: AP-Tokyo-1\\n    type: ss\\n    server: 1.1.1.1\\n    port: 443\\n  - name: AP-SG-2\\n    type: ss\\n    server: 2.2.2.2\\n    port: 443\\n")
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
        json.dump(st, open("{state_file}", "w"))
        if "-w" in args: print("204")
    else:
        print(json.dumps({{"now": st["main_select"]}}))
elif "cdn-cgi/trace" in url:
    print("ip=203.0.113.10\\nloc=JP")
else:
    print("{{}}")
""")
    # Mock init scripts
    write_exe(os.path.join(root, 'awg-init'), f"""#!/usr/bin/env python3
import json, sys
st = json.load(open("{state_file}"))
if sys.argv[1] in ("start", "restart"): st["mode"] = "awg"
elif sys.argv[1] == "stop" and st["mode"] == "awg": st["mode"] = "stopped"
json.dump(st, open("{state_file}", "w"))
""")
    write_exe(os.path.join(root, 'oc-init'), f"""#!/usr/bin/env python3
import json, sys
st = json.load(open("{state_file}"))
if sys.argv[1] in ("start", "restart"): st["mode"] = "hy2"
elif sys.argv[1] == "stop" and st["mode"] in ("hy2", "airport"): st["mode"] = "stopped"
elif sys.argv[1] == "status":
    print("running" if st["mode"] in ("hy2", "airport") else "inactive")
json.dump(st, open("{state_file}", "w"))
""")
    write_exe(os.path.join(root, 'noop-init'), "#!/bin/sh\nexit 0\n")
    write_exe(os.path.join(root, 'mock-clash'), """#!/bin/sh
# Reject YAML containing INVALID_SYNTAX
if grep -q 'INVALID_SYNTAX' "$3" 2>/dev/null; then
  echo "invalid yaml" >&2; exit 1
fi
exit 0
""")

    env = os.environ.copy()
    env.update({
        'PATH': bdir + ':' + env['PATH'],
        'OCLINK_LIB_DIR': base,
        'OC_MODE_STATE_DIR': os.path.join(root, 'tmp/oc-mode'),
        'UCI_CONFIG_DIR': os.path.join(root, 'etc/config'),
        'AWG_DIR': os.path.join(root, 'etc/awg'),
        'AWG_CONF': os.path.join(root, 'etc/awg/awgtest.conf'),
        'AWG_META': os.path.join(root, 'etc/awg/active.meta'),
        'AWG_INIT': os.path.join(root, 'awg-init'),
        'OC_INIT': os.path.join(root, 'oc-init'),
        'LG_INIT': os.path.join(root, 'noop-init'),
        'LG_BIN': os.path.join(root, 'noop-init'),
        'FW_INIT': os.path.join(root, 'noop-init'),
        'DNS_INIT': os.path.join(root, 'noop-init'),
        'CLASH_CORE': os.path.join(root, 'mock-clash'),
        'OC_CFG_DEFAULT': os.path.join(root, 'etc/openclash/config/config.yaml'),
        'AIRPORT_DIR': os.path.join(root, 'etc/openclash/airports'),
        'PROVIDER_DIR': os.path.join(root, 'etc/openclash/proxy_provider'),
        'LEAKGUARD_TOKEN_FILE': os.path.join(root, 'etc/leakguard.token'),
        'LEAKGUARD_CONF': os.path.join(root, 'etc/leakguard.conf'),
        'LEAKGUARD_STATUS_FILE': os.path.join(root, 'tmp/leakguard/status.json'),
        'LEAKGUARD_BIN': os.path.join(root, 'noop-init'),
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

        # C3: Block without confirm=1 MUST be rejected
        r = call_cgi('action=block', {'HTTP_X_OC_TOKEN': 'TOK_SECRET_999'})
        check('C3_BLOCK_CONFIRM', r.get('ok') is False and r.get('code') == 'CONFIRM_REQUIRED', str(r))

        # C4: Block with confirm=1 succeeds
        r = call_cgi('action=block&confirm=1', {'HTTP_X_OC_TOKEN': 'TOK_SECRET_999'})
        check('C4_BLOCK_CONFIRMED', r.get('ok') is True and r.get('blocked') is True, str(r))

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

        # C8: Mode manager failure triggers AUTOMATIC ROLLBACK back to hy2
        e_fail = env.copy()
        e_fail['OC_MODE_SIMULATE_FAIL_STAGE'] = 'verify_awg'
        p = subprocess.run(['/bin/sh', os.path.join(script_dir, 'oc-mode-manager'), 'switch', 'awg', 'enhanced', '', 'sync'],
                           capture_output=True, text=True, env=e_fail)
        task = json.load(open(os.path.join(tmp, 'tmp/oc-mode/task.json')))
        st_after = json.load(open(os.path.join(tmp, 'state.json')))
        check('C8_MODE_AUTO_ROLLBACK', p.returncode != 0 and task['state'] == 'rolled_back' and task['rolled_back'] is True and st_after['mode'] == 'hy2', str((task, st_after)))

        # C9: Airport manager masks subscription URL & validates HTML failure vs valid YAML
        sub_body = json.dumps({"id": "demo", "name": "DemoAP", "url": "https://sub.example.invalid/ok?token=MY_SECRET_SUB_TOK"})
        r_save = call_cgi('action=airport_save', {'HTTP_X_OC_TOKEN': 'TOK_SECRET_999'}, body=sub_body)
        r_list = call_cgi('action=airport_list', {'HTTP_X_OC_TOKEN': 'TOK_SECRET_999'})
        r_upd = call_cgi('action=airport_update&id=demo', {'HTTP_X_OC_TOKEN': 'TOK_SECRET_999'})
        bad_body = json.dumps({"id": "badap", "name": "BadAP", "url": "https://sub.example.invalid/bad?token=BAD_TOK"})
        call_cgi('action=airport_save', {'HTTP_X_OC_TOKEN': 'TOK_SECRET_999'}, body=bad_body)
        r_bad_upd = call_cgi('action=airport_update&id=badap', {'HTTP_X_OC_TOKEN': 'TOK_SECRET_999'})
        check('C9_AIRPORT_MASK_AND_VALIDATE',
              r_save.get('ok') is True and 'MY_SECRET_SUB_TOK' not in json.dumps(r_list)
              and r_upd.get('ok') is True and r_upd.get('node_count') == 2
              and r_bad_upd.get('ok') is False,
              str((r_list, r_upd, r_bad_upd)))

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

        # C12: Portable b64 fallback (no base64 binary) + 2-stage AWG watchdog (WAN guard, threshold, evidence, Stage 1 -> Stage 2, cooldown)
        b64_out = subprocess.run(
            ['/bin/sh', '-c', f'. "{os.path.join(script_dir, "oc-json.sh")}"; b64_encode_str "hello-awg"'],
            capture_output=True, text=True, env=env
        )
        # Verify pure POSIX od+awk fallback by hiding base64/ucode/openssl/python3 via isolated PATH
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

        open(os.path.join(wd_bin, 'ip'), 'w').write(f"""#!/bin/sh
case "$*" in
  "link show awgtest") echo "awgtest: UP"; exit 0 ;;
  "route show default") echo "default via 192.0.2.1 dev eth1"; exit 0 ;;
esac
exit 0
""")
        open(os.path.join(wd_bin, 'pgrep'), 'w').write("#!/bin/sh\nexit 1\n")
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
        for fn in ('ip', 'pgrep', 'nslookup', 'ping', 'awg'):
            os.chmod(os.path.join(wd_bin, fn), 0o755)
        os.chmod(wd_init, 0o755)

        wd_env = os.environ.copy()
        wd_env.update({
            'PATH': wd_bin + ':' + os.environ['PATH'],
            'AWG_WATCHDOG_STATE_DIR': wd_state,
            'AWG_META': os.path.join(wd_dir, 'active.meta'),
            'AWG_INIT': wd_init,
            'AWG_CONNTRACK_FILE': wd_ct,
            'OC_MODE_LOCK': os.path.join(wd_dir, 'no.lock'),
            'RECOVER_WAIT_SEC': '0',
            'EVIDENCE_SAMPLE_SEC': '0',
            'COOLDOWN_SEC': '300',
            'FAIL_THRESHOLD': '3',
        })
        wd_script = os.path.join(script_dir, 'oc-awg-watchdog')

        # (a) WAN down must NOT trigger recovery even after 4 checks
        json.dump({'wan_ok': False, 'dns_ok': False, 'hs_age': 5000, 'stage1_fixes': True, 'stage2_fixes': True, 'bump_ct': True}, open(wd_mode, 'w'))
        for _ in range(4):
            subprocess.run(['/bin/sh', wd_script, 'check'], check=True, env=wd_env)
        wan_down_actions = open(wd_actions).read()
        wan_down_st = json.load(open(os.path.join(wd_state, 'status.json')))

        # (b) WAN up, stale handshake -> first 2 checks wait, 3rd check captures evidence & recovers via Stage 1 ONLY
        json.dump({'wan_ok': True, 'dns_ok': False, 'hs_age': 5000, 'stage1_fixes': True, 'stage2_fixes': True, 'bump_ct': True}, open(wd_mode, 'w'))
        subprocess.run(['/bin/sh', wd_script, 'check'], check=True, env=wd_env)
        subprocess.run(['/bin/sh', wd_script, 'check'], check=True, env=wd_env)
        acts_before_3 = open(wd_actions).read()
        subprocess.run(['/bin/sh', wd_script, 'check'], check=True, env=wd_env)
        acts_after_s1 = open(wd_actions).read()
        wd_log_s1 = open(os.path.join(wd_state, 'watchdog.log')).read()

        # (c) Stage 1 fails -> escalates to Stage 2 restart (reset cooldown first)
        os.remove(os.path.join(wd_state, 'last_recover'))
        open(wd_actions, 'w').close()
        json.dump({'wan_ok': True, 'dns_ok': False, 'hs_age': 5000, 'stage1_fixes': False, 'stage2_fixes': True, 'bump_ct': False}, open(wd_mode, 'w'))
        for _ in range(3):
            subprocess.run(['/bin/sh', wd_script, 'check'], check=True, env=wd_env)
        acts_after_s2 = open(wd_actions).read()

        # (d) Cooldown prevents immediate re-trigger on next 3 stale checks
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
    ("M3_SKIP_AUTO_ROLLBACK", "oc-mode-manager", '  local saved_err="$LAST_ERR"\n  if do_rollback_internal; then', '  local saved_err="$LAST_ERR"\n  if false; then', ['C8_MODE_AUTO_ROLLBACK']),
    ("M4_LEAK_AIRPORT_URL", "oc-airport-manager", 'masked=$(mask_url "$url")', 'masked="$url"', ['C9_AIRPORT_MASK_AND_VALIDATE']),
    ("M5_SKIP_KERNEL_CONFIRM", "oc-openwrt.sh", '[ "$confirm" = "1" ] || { json_err "修改内核与底层配置需要确认 (confirm=1)" "CONFIRM_REQUIRED"; return 1; }', 'true', ['C10_KERNEL_CONFIG_CONFIRM']),
    ("M6_LEAK_AIRPORT_KEYS", "oc-airport-manager", 'has_aes=false; [ -n "$aes_k" ] && has_aes=true', 'has_aes=true; err="$aes_k"', ['C11_AIRPORT_UA_AES_AGE_INTERVAL']),
    ("M7_WATCHDOG_SKIP_WAN_GUARD", "oc-awg-watchdog", '  if ! wan_is_up; then', '  if false; then', ['C12_AWG_WATCHDOG_AND_B64']),
    ("M8_WATCHDOG_SKIP_STAGE1", "oc-awg-watchdog", '  awg set "$AWG_IF" listen-port 0 >/dev/null 2>&1 || true', '  true # skipped stage1', ['C12_AWG_WATCHDOG_AND_B64']),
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
