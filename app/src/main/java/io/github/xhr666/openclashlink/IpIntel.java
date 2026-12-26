package io.github.xhr666.openclashlink;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Keyless IP reputation probes. API-key sources are intentionally optional later. */
public final class IpIntel {
    public static final class Source {
        public final String name;
        public final String status;
        public final String detail;
        public final long ms;
        public final boolean bad;

        Source(String name, String status, String detail, long ms, boolean bad) {
            this.name = name;
            this.status = status;
            this.detail = detail;
            this.ms = ms;
            this.bad = bad;
        }
    }

    private static final String[][] DNSBL = {
            {"Spamhaus ZEN", "zen.spamhaus.org"},
            {"SpamCop", "bl.spamcop.net"},
            {"PSBL", "psbl.surriel.com"},
            {"UCEPROTECT L1", "dnsbl-1.uceprotect.net"},
            {"s5h.net", "all.s5h.net"},
            {"DroneBL", "dnsbl.dronebl.org"}
    };

    private IpIntel() {
    }

    public static List<Source> run(ExecutorService executor, String ip) {
        List<Future<Source>> tasks = new ArrayList<>();
        tasks.add(executor.submit((Callable<Source>) () -> ipWho(ip)));
        tasks.add(executor.submit((Callable<Source>) () -> ipApi(ip)));
        tasks.add(executor.submit((Callable<Source>) () -> shodan(ip)));
        tasks.add(executor.submit((Callable<Source>) () -> tor(ip)));
        tasks.add(executor.submit((Callable<Source>) () -> rdns(ip)));
        for (String[] d : DNSBL) {
            tasks.add(executor.submit((Callable<Source>) () -> dnsbl(d[0], d[1], ip)));
        }
        List<Source> out = new ArrayList<>();
        for (Future<Source> f : tasks) {
            try {
                Source s = f.get(12, TimeUnit.SECONDS);
                if (s != null) out.add(s);
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    private static Source ipWho(String ip) {
        long t = System.currentTimeMillis();
        try {
            JSONObject o = getJson("https://ipwho.is/" + ip);
            boolean success = o.optBoolean("success", true);
            if (!success) return new Source("ipwho.is", "查询失败", o.optString("message", ""),
                    System.currentTimeMillis() - t, false);
            JSONObject conn = o.optJSONObject("connection");
            JSONObject sec = o.optJSONObject("security");
            String isp = conn == null ? "" : conn.optString("isp", conn.optString("org", ""));
            boolean proxy = sec != null && (sec.optBoolean("proxy") || sec.optBoolean("tor")
                    || sec.optBoolean("hosting"));
            return new Source("ipwho.is", proxy ? "代理/VPN 段" : "未检出",
                    (o.optString("country", "") + " " + o.optString("city", "") + " " + isp).trim(),
                    System.currentTimeMillis() - t, proxy);
        } catch (Exception e) {
            return new Source("ipwho.is", "不可用", shortError(e), System.currentTimeMillis() - t, false);
        }
    }

    private static Source ipApi(String ip) {
        long t = System.currentTimeMillis();
        try {
            JSONObject o = getJson("https://ipapi.co/" + ip + "/json/");
            String org = o.optString("org", "");
            return new Source("ipapi.co", "已查询",
                    (o.optString("country_name", "") + " " + org).trim(),
                    System.currentTimeMillis() - t, false);
        } catch (Exception e) {
            return new Source("ipapi.co", "不可用", shortError(e), System.currentTimeMillis() - t, false);
        }
    }

    private static Source shodan(String ip) {
        long t = System.currentTimeMillis();
        try {
            JSONObject o = getJson("https://internetdb.shodan.io/" + ip);
            JSONArray ports = o.optJSONArray("ports");
            JSONArray tags = o.optJSONArray("tags");
            JSONArray vulns = o.optJSONArray("vulns");
            int p = ports == null ? 0 : ports.length();
            int v = vulns == null ? 0 : vulns.length();
            String detail = p + " 个开放端口";
            if (v > 0) detail += "  " + v + " 个漏洞";
            if (tags != null && tags.length() > 0) detail += "  " + tags.optString(0);
            return new Source("Shodan InternetDB", p > 0 || v > 0 ? "有暴露面" : "未检出",
                    detail, System.currentTimeMillis() - t, v > 0);
        } catch (Exception e) {
            return new Source("Shodan InternetDB", "不可用", shortError(e),
                    System.currentTimeMillis() - t, false);
        }
    }

    public static boolean isTorExit(String listText, String ip) {
        if (listText == null || ip == null || ip.trim().isEmpty()) return false;
        String target = ip.trim();
        for (String line : listText.split("\\r?\\n")) {
            if (target.equals(line.trim())) return true;
        }
        return false;
    }

    public static String buildDnsblQuery(String zone, String ip) {
        if (zone == null || ip == null) return null;
        String trimmed = ip.trim();
        if (trimmed.contains(":")) return null;
        String[] p = trimmed.split("\\.");
        if (p.length != 4) return null;
        for (String octet : p) {
            if (octet.isEmpty() || octet.length() > 3) return null;
            for (int i = 0; i < octet.length(); i++) {
                char ch = octet.charAt(i);
                if (ch < '0' || ch > '9') return null;
            }
            int v = Integer.parseInt(octet);
            if (v < 0 || v > 255) return null;
        }
        return p[3] + "." + p[2] + "." + p[1] + "." + p[0] + "." + zone;
    }

    private static Source tor(String ip) {
        long t = System.currentTimeMillis();
        try {
            String list = getText("https://check.torproject.org/torbulkexitlist");
            boolean hit = isTorExit(list, ip);
            return new Source("Tor exits", hit ? "Tor 出口" : "未检出",
                    hit ? "当前 IP 在 Tor 出口列表" : "不在 Tor 批量出口列表",
                    System.currentTimeMillis() - t, hit);
        } catch (Exception e) {
            return new Source("Tor exits", "不可用", shortError(e),
                    System.currentTimeMillis() - t, false);
        }
    }

    private static Source rdns(String ip) {
        long t = System.currentTimeMillis();
        try {
            String host = InetAddress.getByName(ip).getCanonicalHostName();
            if (host == null || host.equals(ip)) {
                return new Source("rDNS", "无 PTR", "没有反向解析记录",
                        System.currentTimeMillis() - t, false);
            }
            return new Source("rDNS", "已解析", host, System.currentTimeMillis() - t, false);
        } catch (Exception e) {
            return new Source("rDNS", "不可用", shortError(e),
                    System.currentTimeMillis() - t, false);
        }
    }

    private static Source dnsbl(String name, String zone, String ip) {
        long t = System.currentTimeMillis();
        try {
            String query = buildDnsblQuery(zone, ip);
            if (query == null) {
                return new Source(name, "跳过", "仅支持 IPv4", System.currentTimeMillis() - t, false);
            }
            JSONObject o = getJson("https://dns.google/resolve?name=" + URLEncoder.encode(query, "UTF-8") + "&type=A");
            int status = o.optInt("Status", -1);
            JSONArray ans = o.optJSONArray("Answer");
            if (status == 3) {
                return new Source(name, "未检出", "NXDOMAIN", System.currentTimeMillis() - t, false);
            }
            if (ans == null || ans.length() == 0) {
                return new Source(name, "未检出", "无应答", System.currentTimeMillis() - t, false);
            }
            String data = ans.optJSONObject(0).optString("data", "");
            boolean testBlocked = data.startsWith("127.255.255.");
            return new Source(name, testBlocked ? "查询被拒绝" : "命中",
                    testBlocked ? "公共 DNS 被 DNSBL 拒绝测试" : data,
                    System.currentTimeMillis() - t, !testBlocked);
        } catch (Exception e) {
            return new Source(name, "不可用", shortError(e), System.currentTimeMillis() - t, false);
        }
    }

    private static JSONObject getJson(String url) throws Exception {
        return new JSONObject(getText(url));
    }

    private static String getText(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(6000);
        c.setReadTimeout(8000);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("User-Agent", "OpenClash-Link/1.4");
        int code = c.getResponseCode();
        if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code);
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(line);
            }
        }
        return sb.toString();
    }

    private static String shortError(Exception e) {
        String m = e.getMessage();
        if (m == null) return e.getClass().getSimpleName();
        return m.length() > 40 ? m.substring(0, 40) : m;
    }
}
