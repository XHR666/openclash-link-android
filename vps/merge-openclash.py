#!/usr/bin/env python3
"""Merge VPS proxies + a manual AI group into a Mihomo/OpenClash YAML.

The generated node file from install-singbox.sh contains secrets. This script
never prints or uploads it; it only reads/writes local files.

Example:
  python3 merge-openclash.py --config config.yaml --nodes clash-nodes.yaml \
      --output config.merged.yaml

Requires PyYAML (`python3 -m pip install pyyaml`).
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

try:
    import yaml
except ImportError:
    sys.exit("PyYAML is required: python3 -m pip install pyyaml")

AI_DOMAINS = (
    "openai.com", "chatgpt.com", "oaistatic.com", "oaiusercontent.com",
    "openai.org", "sora.com", "chat.com", "claude.ai", "anthropic.com",
    "claudeusercontent.com", "perplexity.ai", "perplexity.com",
)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--config", required=True, type=Path)
    ap.add_argument("--nodes", required=True, type=Path)
    ap.add_argument("--output", required=True, type=Path)
    ap.add_argument("--group", default="AI-VPS")
    ap.add_argument("--prefix", default=None,
                    help="only use node names starting with this prefix")
    args = ap.parse_args()

    cfg = yaml.safe_load(args.config.read_text(encoding="utf-8"))
    nodes_doc = yaml.safe_load(args.nodes.read_text(encoding="utf-8"))
    if not isinstance(cfg, dict) or not isinstance(nodes_doc, dict):
        sys.exit("expected YAML mappings")
    nodes = nodes_doc.get("proxies") or []
    if not isinstance(nodes, list):
        sys.exit("nodes file must contain a proxies list")
    if args.prefix:
        nodes = [n for n in nodes if str(n.get("name", "")).startswith(args.prefix)]
    if not nodes:
        sys.exit("no nodes selected")

    cfg.setdefault("proxies", [])
    known = {p.get("name") for p in cfg["proxies"]}
    for node in nodes:
        if not isinstance(node, dict) or not node.get("name"):
            continue
        if node["name"] not in known:
            cfg["proxies"].append(node)
            known.add(node["name"])

    names = [n["name"] for n in nodes]
    cfg.setdefault("proxy-groups", [])
    group = next((g for g in cfg["proxy-groups"] if g.get("name") == args.group), None)
    if group is None:
        group = {"name": args.group, "type": "select", "proxies": names}
        cfg["proxy-groups"].insert(0, group)
    else:
        group["type"] = "select"
        group["proxies"] = names
        group.pop("url", None)
        group.pop("interval", None)

    rules = cfg.setdefault("rules", [])
    prefix_rules = [f"DOMAIN-SUFFIX,{d},{args.group}" for d in AI_DOMAINS]
    existing = set(rules)
    cfg["rules"] = [r for r in prefix_rules if r not in existing] + rules

    args.output.write_text(
        yaml.safe_dump(cfg, allow_unicode=True, sort_keys=False, width=120),
        encoding="utf-8",
    )
    args.output.chmod(0o600)
    print(f"merged {len(names)} node(s), group={args.group}, output={args.output} (0600)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
