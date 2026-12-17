package io.github.xhr666.openclashlink;

import java.util.Map;

/**
 * Builds Mihomo proxy-provider YAML for user-supplied VPS nodes.
 * Pure Java so the protocol mapping can be unit tested without Android.
 */
public final class VpsYaml {
    public static final String AMNEZIAWG = "AmneziaWG";
    public static final String WIREGUARD = "WireGuard";
    public static final String HYSTERIA2 = "Hysteria2";
    public static final String VLESS_REALITY = "VLESS-Reality";
    public static final String TROJAN = "Trojan";
    public static final String[] PROTOCOLS = {AMNEZIAWG, WIREGUARD, HYSTERIA2, VLESS_REALITY, TROJAN};
    public static final String SUPPORTED = "支持 AmneziaWG（表单 2.0；3.x 用 YAML）、WireGuard、Hysteria2、VLESS-Reality、Trojan。";

    private VpsYaml() {}

    /** YAML double-quoted scalar. JSON-style quoting is valid YAML. */
    public static String quote(String value) {
        String s = value == null ? "" : value;
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\': b.append("\\\\"); break;
                case '"': b.append("\\\""); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
            }
        }
        return b.append('"').toString();
    }

    private static String req(Map<String, String> f, String key, String label) {
        String v = f == null ? null : f.get(key);
        if (v == null || v.trim().isEmpty()) throw new IllegalArgumentException("请填写" + label);
        return v.trim();
    }

    private static String opt(Map<String, String> f, String key) {
        String v = f == null ? null : f.get(key);
        return v == null ? "" : v.trim();
    }

    private static int port(Map<String, String> f) {
        String raw = req(f, "port", "端口");
        int p;
        try {
            p = Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("端口必须是 1-65535 的整数");
        }
        if (p < 1 || p > 65535) throw new IllegalArgumentException("端口必须是 1-65535 的整数");
        return p;
    }

    private static boolean bool(Map<String, String> f, String key, boolean def) {
        String v = opt(f, key);
        if (v.isEmpty()) return def;
        return "true".equalsIgnoreCase(v) || "1".equals(v) || "yes".equalsIgnoreCase(v);
    }

    private static int intRange(Map<String, String> f, String key, String label, int min, int max, int def) {
        String v = opt(f, key);
        if (v.isEmpty()) return def;
        int n;
        try {
            n = Integer.parseInt(v);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(label + " 必须是整数");
        }
        if (n < min || n > max) throw new IllegalArgumentException(label + " 超出范围 " + min + "-" + max);
        return n;
    }

    /** Build a provider YAML containing exactly one node of the chosen protocol. */
    public static String build(String protocol, Map<String, String> f) {
        if (protocol == null) throw new IllegalArgumentException("请选择协议");
        String name = req(f, "name", "节点名称");
        String server = req(f, "server", "服务器地址");
        StringBuilder y = new StringBuilder();
        y.append("proxies:\n");
        y.append("  - name: ").append(quote(name)).append('\n');
        y.append("    server: ").append(quote(server)).append('\n');
        y.append("    port: ").append(port(f)).append('\n');

        if (AMNEZIAWG.equals(protocol) || WIREGUARD.equals(protocol)) {
            y.append("    type: wireguard\n");
            y.append("    ip: ").append(quote(req(f, "ip", "WireGuard 本地 IP"))).append('\n');
            y.append("    private-key: ").append(quote(req(f, "private_key", "私钥"))).append('\n');
            y.append("    public-key: ").append(quote(req(f, "public_key", "对端公钥"))).append('\n');
            String psk = opt(f, "pre_shared_key");
            if (!psk.isEmpty()) y.append("    pre-shared-key: ").append(quote(psk)).append('\n');
            y.append("    allowed-ips:\n");
            String allowed = opt(f, "allowed_ips");
            if (allowed.isEmpty()) allowed = "0.0.0.0/0";
            for (String cidr : allowed.split(",")) {
                String c = cidr.trim();
                if (!c.isEmpty()) y.append("      - ").append(quote(c)).append('\n');
            }
            y.append("    udp: true\n");
            int mtu = intRange(f, "mtu", "MTU", 576, 9000, 1280);
            y.append("    mtu: ").append(mtu).append('\n');
            if (AMNEZIAWG.equals(protocol)) {
                y.append("    amnezia-wg-option:\n");
                y.append("      version: 2\n");
                y.append("      jc: ").append(intRange(f, "jc", "jc", 0, 128, 4)).append('\n');
                y.append("      jmin: ").append(intRange(f, "jmin", "jmin", 1, 1280, 40)).append('\n');
                y.append("      jmax: ").append(intRange(f, "jmax", "jmax", 1, 1280, 70)).append('\n');
                int s1 = intRange(f, "s1", "s1", 0, 1280, 0);
                int s2 = intRange(f, "s2", "s2", 0, 1280, 0);
                int s3 = intRange(f, "s3", "s3", 0, 1280, 0);
                int s4 = intRange(f, "s4", "s4", 0, 1280, 0);
                if (s1 + s2 > 1280) throw new IllegalArgumentException("s1 + s2 不能超过 1280");
                if (s3 + s4 > 1280) throw new IllegalArgumentException("s3 + s4 不能超过 1280");
                y.append("      s1: ").append(s1).append('\n');
                y.append("      s2: ").append(s2).append('\n');
                y.append("      s3: ").append(s3).append('\n');
                y.append("      s4: ").append(s4).append('\n');
                y.append("      h1: ").append(intRange(f, "h1", "h1", 1, Integer.MAX_VALUE, 1)).append('\n');
                y.append("      h2: ").append(intRange(f, "h2", "h2", 1, Integer.MAX_VALUE, 2)).append('\n');
                y.append("      h3: ").append(intRange(f, "h3", "h3", 1, Integer.MAX_VALUE, 3)).append('\n');
                y.append("      h4: ").append(intRange(f, "h4", "h4", 1, Integer.MAX_VALUE, 4)).append('\n');
                String i1 = opt(f, "i1");
                if (!i1.isEmpty()) y.append("      i1: ").append(quote(i1)).append('\n');
            }
            return y.toString();
        }

        if (HYSTERIA2.equals(protocol)) {
            y.append("    type: hysteria2\n");
            y.append("    password: ").append(quote(req(f, "password", "Hysteria2 密码"))).append('\n');
            String sni = opt(f, "sni");
            if (!sni.isEmpty()) y.append("    sni: ").append(quote(sni)).append('\n');
            y.append("    skip-cert-verify: ").append(bool(f, "skip_cert_verify", false)).append('\n');
            y.append("    udp: ").append(bool(f, "udp", true)).append('\n');
            return y.toString();
        }

        if (VLESS_REALITY.equals(protocol)) {
            y.append("    type: vless\n");
            y.append("    uuid: ").append(quote(req(f, "uuid", "UUID"))).append('\n');
            y.append("    network: tcp\n");
            y.append("    tls: true\n");
            y.append("    udp: true\n");
            y.append("    servername: ").append(quote(req(f, "servername", "Reality SNI"))).append('\n');
            String flow = opt(f, "flow");
            if (!flow.isEmpty()) y.append("    flow: ").append(quote(flow)).append('\n');
            String fp = opt(f, "fingerprint");
            if (fp.isEmpty()) fp = "chrome";
            y.append("    client-fingerprint: ").append(quote(fp)).append('\n');
            y.append("    reality-opts:\n");
            y.append("      public-key: ").append(quote(req(f, "reality_public_key", "Reality 公钥"))).append('\n');
            String sid = opt(f, "short_id");
            if (!sid.isEmpty()) y.append("      short-id: ").append(quote(sid)).append('\n');
            return y.toString();
        }

        if (TROJAN.equals(protocol)) {
            y.append("    type: trojan\n");
            y.append("    password: ").append(quote(req(f, "password", "Trojan 密码"))).append('\n');
            String sni = opt(f, "sni");
            if (!sni.isEmpty()) y.append("    sni: ").append(quote(sni)).append('\n');
            y.append("    skip-cert-verify: ").append(bool(f, "skip_cert_verify", false)).append('\n');
            y.append("    udp: ").append(bool(f, "udp", true)).append('\n');
            return y.toString();
        }
        throw new IllegalArgumentException("不支持的协议: " + protocol);
    }
}
