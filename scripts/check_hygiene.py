#!/usr/bin/env python3
"""
Repository security, R14 release-hygiene, shell-syntax, and API contract gate.
Designed to be completely generic (no personal literals embedded in this script).
"""
import ipaddress
import os
import re
import subprocess
import sys

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

SKIP_EXT = {
    ".png", ".jpg", ".jpeg", ".webp", ".gif", ".ico", ".apk", ".jar",
    ".jks", ".keystore", ".zip", ".tgz", ".gz", ".pdf", ".ttf", ".otf",
}

ALLOWED_PUBLIC_IPS = {
    "1.1.1.1", "1.0.0.1",
    "8.8.8.8", "8.8.4.4",
    "9.9.9.9", "149.112.112.112",
    "223.5.5.5", "223.6.6.6",
    "114.114.114.114", "119.29.29.29",
    "180.76.76.76",
    "208.67.222.222", "208.67.220.220",
}

TEST_FIXTURE_IPS = {"1.2.3.4", "5.6.7.8"}

IPV4_RE = re.compile(r"(?<![0-9.])((?:25[0-5]|2[0-4]\d|1?\d?\d)(?:\.(?:25[0-5]|2[0-4]\d|1?\d?\d)){3})(?![0-9.])")
IPV6_RE = re.compile(r"(?<![0-9A-Fa-f:])([0-9A-Fa-f]{1,4}(?::[0-9A-Fa-f]{0,4}){2,7})(?![0-9A-Fa-f:])")
MAC_RE = re.compile(r"(?<![0-9A-Fa-f:])((?:[0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2})(?![0-9A-Fa-f:])")
VERSION_CTX_RE = re.compile(r"(?:^|[^a-z])(?:version|ver|v|kernel|kmod|release|sdk|api)\s*[:=._-]?\s*$")

SECRET_PATTERNS = [
    ("PEM private key", re.compile(r"-----BEGIN (?:RSA |EC |DSA |OPENSSH )?PRIVATE KEY-----")),
    ("GitHub token", re.compile(r"\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{20,}\b|github_pat_[A-Za-z0-9_]{20,}")),
    ("Cloud/API key", re.compile(r"\bAIzaSy[A-Za-z0-9_-]{20,}\b|\bsk-[A-Za-z0-9]{24,}\b")),
    ("Real AGE secret key", re.compile(r"AGE-SECRET-KEY-1[A-Z0-9]{40,}")),
    ("WireGuard/AWG 44-char PrivateKey", re.compile(r"(?:PrivateKey|private-key)\s*[:=]\s*['\"]?[A-Za-z0-9+/]{42,43}=['\"]?")),
    ("Personal tunnel subnet 10.9.9.x", re.compile(r"(?<![0-9.])10\.9\.9\.\d{1,3}(?![0-9.])")),
    ("Local workstation path", re.compile("/" + "root/" + "Desktop|" + "/" + "home/[a-zA-Z0-9_-]+/|/Users/[a-zA-Z0-9_-]+/|C:\\\\Users\\\\")),
    ("Hardcoded local env path", re.compile("/" + "opt/" + r"android-env\.sh|" + "/" + "opt/toolwrap/")),
    ("Personal email or config leak", re.compile(r"\b[0-9]{5,}@qq\.com\b|\bnmb(?:\.merged)?\.yaml\b|\bNMB_(?:FILE|DEFAULT)\b", re.IGNORECASE)),
    ("R14 user-quote, OEM name, or draft meta", re.compile(
        "\u7528\u6237\u8bf4|\u7528\u6237\u5b9e\u6d4b|\u7528\u6237\u8981\u6c42|\u7528\u6237\u53cd\u9988|"
        "\u7528\u6237\u539f\u8bdd|\u7528\u6237\u660e\u786e|\u53d1\u5e03\u524d\u9700|\u5f85\u6279\u51c6|\u5185\u90e8\u8bf4\u660e|"
        r"per user requirement|user requested|user said|user explicitly|user's explicit|"
        r"physical android tablet|pending explicit user approval|\bColorOS\b",
        re.IGNORECASE,
    )),
]

DOC_FORBIDDEN_PATTERNS = [
    ("R14 forbidden term in docs", re.compile(r"\bWebView\b")),
]


def is_unit_test_file(relpath: str) -> bool:
    base = os.path.basename(relpath)
    return relpath.startswith("app/src/test/") or base.startswith("test_")


def is_allowed_ipv4(ip_str: str, relpath: str) -> bool:
    if ip_str in ALLOWED_PUBLIC_IPS:
        return True
    if is_unit_test_file(relpath) and ip_str in TEST_FIXTURE_IPS:
        return True
    try:
        ip = ipaddress.IPv4Address(ip_str)
    except ValueError:
        return True
    if ip.is_private or ip.is_loopback or ip.is_link_local or ip.is_multicast or ip.is_unspecified or ip.is_reserved:
        return True
    for net in ("192.0.2.0/24", "198.51.100.0/24", "203.0.113.0/24", "100.64.0.0/10", "198.18.0.0/15"):
        if ip in ipaddress.IPv4Network(net):
            return True
    if ip_str.startswith("255."):
        return True
    return False


ALLOWED_PUBLIC_IPV6 = {
    "2001:4860:4860::8888", "2001:4860:4860::8844",
    "2606:4700:4700::1111", "2606:4700:4700::1001",
}

def is_allowed_ipv6(ip_str: str) -> bool:
    if "::" not in ip_str and ip_str.count(":") < 3:
        return True  # Not a full IPv6 literal (e.g. timestamps 12:34:56)
    try:
        ip = ipaddress.IPv6Address(ip_str)
    except ValueError:
        return True
    if str(ip) in ALLOWED_PUBLIC_IPV6:
        return True
    if ip.is_private or ip.is_loopback or ip.is_link_local or ip.is_multicast or ip.is_unspecified or ip.is_reserved:
        return True
    if ip in ipaddress.IPv6Network("2001:db8::/32"):
        return True
    return False


def is_allowed_mac(mac_str: str, relpath: str) -> bool:
    low = mac_str.lower()
    if low in ("00:00:00:00:00:00", "ff:ff:ff:ff:ff:ff"):
        return True
    # RFC 7042 documentation OUI or locally-administered unicast test MACs
    if low.startswith("00:00:5e:00:53:") or (is_unit_test_file(relpath) and (int(low[:2], 16) & 0x02)):
        return True
    return False


def check_files():
    files = subprocess.check_output(
        ["git", "-C", REPO, "ls-files", "--cached", "--others", "--exclude-standard"],
        text=True,
    ).splitlines()
    violations = []
    for rel in files:
        if rel == "scripts/check_hygiene.py":
            continue
        full = os.path.join(REPO, rel)
        if not os.path.isfile(full):
            continue
        _, ext = os.path.splitext(rel.lower())
        if ext in SKIP_EXT or rel.startswith("dist/") or rel.startswith(".signing/"):
            continue
        text = open(full, errors="ignore").read()

        for label, pat in SECRET_PATTERNS:
            if label == "Real AGE secret key" and is_unit_test_file(rel):
                continue
            for m in pat.finditer(text):
                ln = text[:m.start()].count("\n") + 1
                violations.append((rel, ln, label, m.group(0)))

        if rel.endswith(".md"):
            for label, pat in DOC_FORBIDDEN_PATTERNS:
                for m in pat.finditer(text):
                    ln = text[:m.start()].count("\n") + 1
                    violations.append((rel, ln, label, m.group(0)))

        # Public IPv4 leak check (only skip .gradle where Maven coordinates look like a.b.c.d)
        if not rel.endswith(".gradle"):
            for m in IPV4_RE.finditer(text):
                ip_s = m.group(1)
                ctx_before = text[max(0, m.start() - 24):m.start()].lower()
                ctx_after = text[m.end():min(len(text), m.end() + 8)].lower()
                if VERSION_CTX_RE.search(ctx_before):
                    continue
                if re.match(r"^[0-9a-z_-]*-r\d", ctx_after):
                    continue
                if not is_allowed_ipv4(ip_s, rel):
                    ln = text[:m.start()].count("\n") + 1
                    violations.append((rel, ln, "Unexpected public IPv4", ip_s))

        # Global-unicast IPv6 leak check
        for m in IPV6_RE.finditer(text):
            ip6 = m.group(1)
            if not is_allowed_ipv6(ip6):
                ln = text[:m.start()].count("\n") + 1
                violations.append((rel, ln, "Unexpected global IPv6", ip6))

        # Hardware MAC address leak check
        for m in MAC_RE.finditer(text):
            mac = m.group(1)
            if not is_allowed_mac(mac, rel):
                ln = text[:m.start()].count("\n") + 1
                violations.append((rel, ln, "Unexpected hardware MAC", mac))

    print(f"[hygiene] Scanned {len(files)} files, violations={len(violations)}")
    for v in violations:
        print(f"  FAIL: {v[0]}:{v[1]} ({v[2]}): {v[3]}")
    return len(violations) == 0


def check_shell_syntax():
    ok = True
    checked = 0
    for subdir in ("router", "scripts", "vps"):
        d = os.path.join(REPO, subdir)
        if not os.path.isdir(d):
            continue
        for name in sorted(os.listdir(d)):
            path = os.path.join(d, name)
            if not os.path.isfile(path):
                continue
            first = open(path, errors="ignore").readline()
            if first.startswith("#!/bin/sh") or first.startswith("#!/usr/bin/env sh") or name.endswith(".sh"):
                r = subprocess.run(["sh", "-n", path], capture_output=True, text=True)
                checked += 1
                if r.returncode != 0:
                    print(f"  FAIL: sh -n {path}: {r.stderr.strip()}")
                    ok = False
    print(f"[shell] Syntax-checked {checked} shell scripts: {'PASS' if ok else 'FAIL'}")
    return ok


def check_api_contract():
    cgi_path = os.path.join(REPO, "router/oc-control.cgi")
    client_path = os.path.join(REPO, "app/src/main/java/io/github/xhr666/openclashlink/data/RouterApiClient.kt")
    legacy_path = os.path.join(REPO, "app/src/main/java/io/github/xhr666/openclashlink/ControlClient.java")
    if not (os.path.isfile(cgi_path) and os.path.isfile(client_path)):
        return True
    cgi_lines = open(cgi_path).read().splitlines()
    # Parse ONLY top-level `case "$action" in ... esac` dispatch blocks (handles lazy-load + main dispatch)
    in_dispatch = False
    cgi_actions = set()
    for line in cgi_lines:
        if line == 'case "$action" in':
            in_dispatch = True
            continue
        if in_dispatch:
            if line == "esac":
                in_dispatch = False
                continue
            m = re.match(r"^  ([a-z0-9_|]+)\)", line)
            if m:
                for arm in m.group(1).split("|"):
                    cgi_actions.add(arm)

    client = open(client_path).read()
    client_actions = set(re.findall(r'request\(\s*"(?:GET|POST)"\s*,\s*"([a-z0-9_]+)"', client))
    legacy_actions = set()
    if os.path.isfile(legacy_path):
        legacy = open(legacy_path).read()
        legacy_actions = set(re.findall(r'(?:call\(|action=)"?([a-z0-9_]+)', legacy)) - {"get", "post"}
    combined = client_actions | legacy_actions
    missing = sorted(combined - cgi_actions)

    # Assert guarded write actions enforce confirm= in RouterApiClient.kt
    guarded_confirm = {
        "block": '"confirm" to "1"',
        "dns_hijack_on": '"confirm" to "1"',
        "router_kernel_set": '"confirm" to "1"',
        "router_service_action": '"confirm" to "1"',
        "router_wifi_set": '"confirm" to "1"',
        "router_reboot": '"confirm" to "REBOOT"',
    }
    confirm_gaps = []
    for act, marker in guarded_confirm.items():
        pat = re.compile(rf'"{act}"[^\n;]*{re.escape(marker)}')
        if not pat.search(client):
            confirm_gaps.append(act)

    ok = len(client_actions) >= 50 and not missing and not confirm_gaps
    print(f"[contract] CGI={len(cgi_actions)} RouterApiClient={len(client_actions)} Combined={len(combined)} Missing={missing} ConfirmGaps={confirm_gaps}")
    return ok


def main():
    ok = True
    ok = check_files() and ok
    ok = check_shell_syntax() and ok
    ok = check_api_contract() and ok
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
