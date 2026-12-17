package io.github.xhr666.openclashlink;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

public class VpsYamlTest {
    private static Map<String, String> base() {
        Map<String, String> f = new HashMap<>();
        f.put("name", "我的 VPS");
        f.put("server", "vps.example.com");
        f.put("port", "443");
        return f;
    }

    @Test public void wireGuardHasNoAwgBlock() {
        Map<String, String> f = base();
        f.put("port", "51820");
        f.put("ip", "10.0.0.2/32");
        f.put("private_key", "priv\"key");
        f.put("public_key", "pubkey");
        String y = VpsYaml.build(VpsYaml.WIREGUARD, f);
        assertTrue(y.contains("type: wireguard"));
        assertTrue(y.contains("private-key: \"priv\\\"key\""));
        assertFalse(y.contains("amnezia-wg-option"));
        assertTrue(y.contains("allowed-ips:"));
    }

    @Test public void amneziaWgIncludesObfuscationParams() {
        Map<String, String> f = base();
        f.put("port", "51820");
        f.put("ip", "10.0.0.2/32");
        f.put("private_key", "priv");
        f.put("public_key", "pub");
        f.put("jc", "4"); f.put("jmin", "40"); f.put("jmax", "70");
        f.put("s1", "10"); f.put("s2", "20"); f.put("s3", "30"); f.put("s4", "40");
        f.put("h1", "100"); f.put("h2", "200"); f.put("h3", "300"); f.put("h4", "400");
        f.put("i1", "<b 0x0102>");
        String y = VpsYaml.build(VpsYaml.AMNEZIAWG, f);
        assertTrue(y.contains("amnezia-wg-option:"));
        assertTrue(y.contains("jc: 4"));
        assertTrue(y.contains("i1: \"<b 0x0102>\""));
    }

    @Test public void hysteria2AndTrojanCarryPasswordAndSni() {
        Map<String, String> f = base();
        f.put("password", "p@ss: word");
        f.put("sni", "example.com");
        f.put("skip_cert_verify", "true");
        f.put("udp", "false");
        String h = VpsYaml.build(VpsYaml.HYSTERIA2, f);
        assertTrue(h.contains("type: hysteria2"));
        assertTrue(h.contains("password: \"p@ss: word\""));
        assertTrue(h.contains("skip-cert-verify: true"));
        assertTrue(h.contains("udp: false"));
        String t = VpsYaml.build(VpsYaml.TROJAN, f);
        assertTrue(t.contains("type: trojan"));
        assertTrue(t.contains("udp: false"));
    }

    @Test public void vlessRealityHasRequiredFields() {
        Map<String, String> f = base();
        f.put("uuid", "11111111-2222-3333-4444-555555555555");
        f.put("flow", "xtls-rprx-vision");
        f.put("servername", "www.example.com");
        f.put("reality_public_key", "abc=def");
        f.put("short_id", "1234");
        f.put("fingerprint", "chrome");
        String y = VpsYaml.build(VpsYaml.VLESS_REALITY, f);
        assertTrue(y.contains("type: vless"));
        assertTrue(y.contains("reality-opts:"));
        assertTrue(y.contains("public-key: \"abc=def\""));
        assertTrue(y.contains("client-fingerprint: \"chrome\""));
    }

    @Test public void missingOrBadFieldsFailClosed() {
        try {
            VpsYaml.build(VpsYaml.HYSTERIA2, base());
            fail("missing password must fail");
        } catch (IllegalArgumentException expected) {
        }
        Map<String, String> f = base();
        f.put("port", "70000");
        f.put("password", "x");
        try {
            VpsYaml.build(VpsYaml.HYSTERIA2, f);
            fail("bad port must fail");
        } catch (IllegalArgumentException expected) {
        }
    }
}
