package io.github.xhr666.openclashlink;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Keyless ipleak.net client.
 *
 * <p>Endpoints (public, no API key):
 * <ul>
 *   <li>{@code https://ipleak.net/json/} — current egress</li>
 *   <li>{@code https://ipleak.net/json/<ip-or-domain>} — specific lookup</li>
 *   <li>{@code https://ipv4.ipleak.net/json/} / ipv6 — force one family</li>
 *   <li>{@code https://<40-char-session>-<new-label>.ipleak.net/dnsdetection/}
 *       — DNS resolver detection; the same session is kept and every request
 *       uses a fresh label</li>
 * </ul>
 * Parsing is tolerant about missing/renamed fields and keeps the original JSON
 * so unknown shapes can still be shown. Pure Java for unit tests.</p>
 */
public final class IpLeakClient {
    public static final String HOST_AUTO = "ipleak.net";
    public static final String HOST_V4 = "ipv4.ipleak.net";
    public static final String HOST_V6 = "ipv6.ipleak.net";
    public static final int SESSION_LENGTH = 40;
    public static final int DEFAULT_CONNECT_TIMEOUT_MS = 8000;
    public static final int DEFAULT_READ_TIMEOUT_MS = 12000;
    private static final int MAX_BODY_BYTES = 512 * 1024;
    private static final String USER_AGENT = "OpenClash-Link/2.0";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    public static final class IpLeakException extends Exception {
        public IpLeakException(String message) {
            super(message);
        }

        public IpLeakException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public static final class IpInfo {
        public String ip = "";
        public String asn = "";
        public String isp = "";
        public String asNetwork = "";
        public String countryCode = "";
        public String countryName = "";
        public String registeredCountry = "";
        public String city = "";
        public String region = "";
        public String continent = "";
        public String timeZone = "";

        boolean hasAnyField() {
            return !ip.isEmpty() || !asn.isEmpty() || !isp.isEmpty() || !countryCode.isEmpty()
                    || !countryName.isEmpty() || !city.isEmpty() || !region.isEmpty()
                    || !asNetwork.isEmpty();
        }
    }

    public static final class Summary {
        public String queryText = "";
        public String queryType = "";
        public final List<IpInfo> addresses = new ArrayList<>();
        public String rawJson = "";
        public boolean recognized = false;
    }

    public static final class DnsEntry {
        public final String ip;
        public final int count;

        DnsEntry(String ip, int count) {
            this.ip = ip;
            this.count = count;
        }
    }

    public static final class DnsResult {
        public String session = "";
        public final List<DnsEntry> resolvers = new ArrayList<>();
        public String rawJson = "";
    }

    private IpLeakClient() {
    }

    // ---------------------------------------------------------------- URLs

    public static String hostForFamily(String family) {
        String f = family == null ? "" : family.trim().toLowerCase(Locale.US);
        if (f.isEmpty() || "auto".equals(f)) return HOST_AUTO;
        if ("ipv4".equals(f) || "v4".equals(f)) return HOST_V4;
        if ("ipv6".equals(f) || "v6".equals(f)) return HOST_V6;
        throw new IllegalArgumentException("不支持的地址族：" + family);
    }

    public static String buildJsonUrl(String host, String query) {
        String h = host == null ? HOST_AUTO : host.trim().toLowerCase(Locale.US);
        if (h.isEmpty()) h = HOST_AUTO;
        if (!HOST_AUTO.equals(h) && !HOST_V4.equals(h) && !HOST_V6.equals(h)) {
            throw new IllegalArgumentException("不支持的 ipleak 主机：" + host);
        }
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) return "https://" + h + "/json/";
        validateQuery(q);
        return "https://" + h + "/json/" + encode(q);
    }

    private static void validateQuery(String q) {
        if (q.length() > 253) throw new IllegalArgumentException("IP 或域名过长");
        for (int i = 0; i < q.length(); i++) {
            char c = q.charAt(i);
            if (c <= 0x20 || c >= 0x7f || c == '/' || c == '\\' || c == '?' || c == '#'
                    || c == '@' || c == '%' || c == '&' || c == '=') {
                throw new IllegalArgumentException("请输入单个 IP 或域名（不要包含空格、路径或参数）");
            }
        }
    }

    private static String encode(String value) {
        StringBuilder sb = new StringBuilder();
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        for (byte b : bytes) {
            int c = b & 0xff;
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '.' || c == '_' || c == ':' || c == '~') {
                sb.append((char) c);
            } else {
                sb.append('%');
                sb.append(Character.toUpperCase(Character.forDigit((c >> 4) & 0x0f, 16)));
                sb.append(Character.toUpperCase(Character.forDigit(c & 0x0f, 16)));
            }
        }
        return sb.toString();
    }

    // ------------------------------------------------------- session/label

    public static boolean isValidSession(String session) {
        if (session == null || session.length() != SESSION_LENGTH) return false;
        for (int i = 0; i < session.length(); i++) {
            char c = session.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!hex) return false;
        }
        return true;
    }

    /** 40-character lowercase hex session. */
    public static String newSession() {
        byte[] bytes = new byte[SESSION_LENGTH / 2];
        RANDOM.nextBytes(bytes);
        return hex(bytes);
    }

    /** Fresh DNS-safe label for one request; short enough for a hostname label. */
    public static String newLabel() {
        byte[] bytes = new byte[5];
        RANDOM.nextBytes(bytes);
        String stamp = Long.toString(System.currentTimeMillis(), 36);
        // Hostname label is "<session>-<label>" (40 + 1 + label <= 63 chars).
        String label = "l" + stamp + hex(bytes);
        return label.length() > 20 ? label.substring(label.length() - 20) : label;
    }

    public static String buildDnsUrl(String session, String label) {
        if (!isValidSession(session)) {
            throw new IllegalArgumentException("session 必须是 40 位十六进制字符");
        }
        String l = label == null ? "" : label.trim().toLowerCase(Locale.US);
        if (!l.matches("[a-z0-9]{1,22}")) {
            throw new IllegalArgumentException("label 必须是 1-22 位小写字母或数字");
        }
        return "https://" + session.trim().toLowerCase(Locale.US) + "-" + l
                + ".ipleak.net/dnsdetection/";
    }

    private static String hex(byte[] bytes) {
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xff;
            out[i * 2] = HEX[v >>> 4];
            out[i * 2 + 1] = HEX[v & 0x0f];
        }
        return new String(out);
    }

    // -------------------------------------------------------------- fetch

    public static String fetch(String urlText, int connectTimeoutMs, int readTimeoutMs)
            throws IpLeakException {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlText).openConnection();
            conn.setConnectTimeout(connectTimeoutMs > 0 ? connectTimeoutMs : DEFAULT_CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(readTimeoutMs > 0 ? readTimeoutMs : DEFAULT_READ_TIMEOUT_MS);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("User-Agent", USER_AGENT);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                String body = readLimited(code >= 400 ? conn.getErrorStream() : conn.getInputStream(), 64 * 1024);
                String detail = extractError(body);
                throw new IpLeakException("HTTP " + code + (detail.isEmpty() ? "" : "：" + detail));
            }
            return readLimited(conn.getInputStream(), MAX_BODY_BYTES);
        } catch (SocketTimeoutException e) {
            throw new IpLeakException("请求超时，请检查网络或代理设置");
        } catch (IpLeakException e) {
            throw e;
        } catch (IOException e) {
            String msg = e.getMessage();
            throw new IpLeakException("请求失败：" + (msg == null ? e.getClass().getSimpleName() : msg), e);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readLimited(InputStream input, int limit) throws IOException {
        if (input == null) return "";
        try (InputStream in = input) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (out.size() + n > limit) throw new IOException("响应超过 " + limit + " 字节上限");
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String extractError(String body) {
        if (body == null || body.trim().isEmpty()) return "";
        try {
            JSONObject o = new JSONObject(body);
            return clean(first(o, "error", "message", "detail"));
        } catch (Exception ignored) {
            String trimmed = body.trim();
            return trimmed.length() > 160 ? trimmed.substring(0, 160) : trimmed;
        }
    }

    // ----------------------------------------------------------- ipleak JSON

    public static Summary query(String host, String queryText, int connectTimeoutMs, int readTimeoutMs)
            throws IpLeakException {
        String url;
        try {
            url = buildJsonUrl(host, queryText);
        } catch (IllegalArgumentException e) {
            throw new IpLeakException(e.getMessage());
        }
        return parseSummary(fetch(url, connectTimeoutMs, readTimeoutMs));
    }

    public static Summary parseSummary(String body) throws IpLeakException {
        if (body == null || body.trim().isEmpty()) {
            throw new IpLeakException("ipleak 返回为空");
        }
        JSONObject root = parseObject(body);
        String error = clean(first(root, "error", "message"));
        if (!error.isEmpty()) throw new IpLeakException(error);

        Summary summary = new Summary();
        summary.rawJson = body;
        summary.queryText = clean(first(root, "query_text", "query", "host", "domain"));
        summary.queryType = clean(first(root, "query_type", "type"));

        JSONObject ips = root.optJSONObject("ips");
        if (ips != null) {
            JSONArray names = ips.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String key = names.optString(i, "");
                    JSONObject item = ips.optJSONObject(key);
                    if (item != null) {
                        IpInfo info = parseInfo(item, key);
                        if (info.hasAnyField()) {
                            summary.addresses.add(info);
                            summary.recognized = true;
                        }
                    } else {
                        String maybeIp = clean(ips.optString(key, ""));
                        if (!maybeIp.isEmpty()) {
                            IpInfo info = new IpInfo();
                            info.ip = key;
                            summary.addresses.add(info);
                            summary.recognized = true;
                        }
                    }
                }
            }
            if (summary.queryType.isEmpty()) summary.queryType = "domain";
            sortAddresses(summary.addresses);
            return summary;
        }

        IpInfo info = parseInfo(root, "");
        if (info.hasAnyField()) {
            summary.addresses.add(info);
            summary.recognized = true;
            if (summary.queryType.isEmpty()) summary.queryType = "ip";
        }
        return summary;
    }

    private static void sortAddresses(List<IpInfo> addresses) {
        Collections.sort(addresses, new Comparator<IpInfo>() {
            @Override
            public int compare(IpInfo a, IpInfo b) {
                return a.ip.compareTo(b.ip);
            }
        });
    }

    private static IpInfo parseInfo(JSONObject o, String fallbackIp) {
        IpInfo info = new IpInfo();
        info.ip = clean(first(o, "ip", "query_text", "address", "ip_address"));
        if (info.ip.isEmpty()) info.ip = fallbackIp == null ? "" : fallbackIp;
        String asn = clean(first(o, "as_number", "asn", "as"));
        if (!asn.isEmpty()) {
            String upper = asn.toUpperCase(Locale.US);
            info.asn = upper.startsWith("AS") ? upper : "AS" + upper;
        }
        info.isp = clean(first(o, "isp_name", "isp", "org", "organization", "as_name"));
        info.asNetwork = clean(first(o, "as_network", "network", "cidr"));
        info.countryCode = clean(first(o, "country_code", "countryCode", "country_iso"));
        info.countryName = clean(first(o, "country_name", "countryName", "country"));
        String regName = clean(first(o, "registered_country_name", "registered_country"));
        String regCode = clean(first(o, "registered_country_code"));
        if (!regName.isEmpty() && !regCode.isEmpty()) {
            info.registeredCountry = regName + " (" + regCode + ")";
        } else {
            info.registeredCountry = !regName.isEmpty() ? regName : regCode;
        }
        info.city = clean(first(o, "city_name", "city"));
        info.region = clean(first(o, "region_name", "region"));
        info.continent = clean(first(o, "continent_name", "continent"));
        info.timeZone = clean(first(o, "time_zone", "timezone", "time_zone_name"));
        return info;
    }

    public static String formatSummary(Summary summary) {
        if (summary == null) return "暂无结果";
        StringBuilder sb = new StringBuilder();
        if (!summary.queryText.isEmpty()) {
            sb.append("查询：").append(summary.queryText);
            if (!summary.queryType.isEmpty()) sb.append("（").append(summary.queryType).append("）");
            sb.append('\n');
        }
        if (summary.addresses.isEmpty()) {
            sb.append("未解析到 IP 记录。");
            if (summary.rawJson != null && !summary.rawJson.trim().isEmpty()) {
                sb.append("\n原始响应：\n").append(truncate(summary.rawJson.trim(), 4000));
            }
            return sb.toString();
        }
        for (int i = 0; i < summary.addresses.size(); i++) {
            if (i > 0) sb.append("\n—\n");
            appendInfo(sb, summary.addresses.get(i));
        }
        if (!summary.recognized && summary.rawJson != null && !summary.rawJson.trim().isEmpty()) {
            sb.append("\n原始响应：\n").append(truncate(summary.rawJson.trim(), 4000));
        }
        return sb.toString();
    }

    private static void appendInfo(StringBuilder sb, IpInfo info) {
        if (!info.ip.isEmpty()) sb.append("IP：").append(info.ip).append('\n');
        if (!info.asn.isEmpty() || !info.isp.isEmpty()) {
            sb.append("ASN：").append(info.asn.isEmpty() ? "—" : info.asn);
            sb.append("  ISP：").append(info.isp.isEmpty() ? "—" : info.isp).append('\n');
        }
        if (!info.asNetwork.isEmpty()) sb.append("网络：").append(info.asNetwork).append('\n');
        if (!info.countryCode.isEmpty() || !info.countryName.isEmpty()) {
            sb.append("国家/地区：").append(info.countryName.isEmpty() ? "—" : info.countryName);
            if (!info.countryCode.isEmpty()) sb.append("（").append(info.countryCode).append("）");
            sb.append('\n');
        }
        if (!info.registeredCountry.isEmpty()) {
            sb.append("注册地：").append(info.registeredCountry).append('\n');
        }
        List<String> places = new ArrayList<>();
        if (!info.city.isEmpty()) places.add(info.city);
        if (!info.region.isEmpty() && !info.region.equals(info.city)) places.add(info.region);
        if (!info.continent.isEmpty() && !info.continent.equals(info.region)) places.add(info.continent);
        if (!places.isEmpty()) {
            sb.append("位置：");
            for (int i = 0; i < places.size(); i++) {
                if (i > 0) sb.append(" · ");
                sb.append(places.get(i));
            }
            sb.append('\n');
        }
        if (!info.timeZone.isEmpty()) sb.append("时区：").append(info.timeZone).append('\n');
    }

    // ------------------------------------------------------------ DNS check

    public static DnsResult detectDns(String session, String label,
                                      int connectTimeoutMs, int readTimeoutMs)
            throws IpLeakException {
        String url;
        try {
            url = buildDnsUrl(session, label);
        } catch (IllegalArgumentException e) {
            throw new IpLeakException(e.getMessage());
        }
        return parseDnsResponse(fetch(url, connectTimeoutMs, readTimeoutMs));
    }

    public static DnsResult parseDnsResponse(String body) throws IpLeakException {
        if (body == null || body.trim().isEmpty()) {
            throw new IpLeakException("DNS 检测返回为空");
        }
        JSONObject root = parseObject(body);
        String error = clean(first(root, "error", "message"));
        if (!error.isEmpty()) throw new IpLeakException(error);

        DnsResult result = new DnsResult();
        result.rawJson = body;
        result.session = clean(first(root, "session", "session_id"));
        Map<String, Integer> merged = new LinkedHashMap<>();
        String[] containers = {"ip", "ips", "dns", "dns_servers", "servers", "resolvers", "answers"};
        boolean foundContainer = false;
        for (String key : containers) {
            if (!root.has(key) || root.isNull(key)) continue;
            Object value = root.opt(key);
            if (value instanceof JSONObject) {
                foundContainer = true;
                JSONObject map = (JSONObject) value;
                JSONArray names = map.names();
                if (names != null) {
                    for (int i = 0; i < names.length(); i++) {
                        String name = names.optString(i, "");
                        addResolver(merged, name, map.opt(name));
                    }
                }
            } else if (value instanceof JSONArray) {
                foundContainer = true;
                JSONArray arr = (JSONArray) value;
                for (int i = 0; i < arr.length(); i++) addResolver(merged, null, arr.opt(i));
            } else if (value instanceof String) {
                foundContainer = true;
                String s = clean((String) value);
                if (!s.isEmpty() && looksLikeIp(s)) addResolver(merged, s, 1);
            }
        }
        if (!foundContainer) {
            JSONArray names = root.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String name = names.optString(i, "");
                    if (looksLikeIp(name)) addResolver(merged, name, root.opt(name));
                }
            }
        }
        List<DnsEntry> list = new ArrayList<>();
        for (Map.Entry<String, Integer> e : merged.entrySet()) {
            list.add(new DnsEntry(e.getKey(), e.getValue()));
        }
        Collections.sort(list, new Comparator<DnsEntry>() {
            @Override
            public int compare(DnsEntry a, DnsEntry b) {
                if (a.count != b.count) return b.count - a.count;
                return a.ip.compareTo(b.ip);
            }
        });
        result.resolvers.addAll(list);
        return result;
    }

    private static void addResolver(Map<String, Integer> merged, String name, Object value) {
        String ip = name == null ? "" : name.trim();
        int count = 1;
        if (value instanceof JSONObject) {
            JSONObject o = (JSONObject) value;
            String innerIp = clean(first(o, "ip", "address", "resolver", "server"));
            if (!innerIp.isEmpty()) ip = innerIp;
            count = intField(o, "count", "queries", "hits", "value");
        } else if (value instanceof JSONArray) {
            JSONArray arr = (JSONArray) value;
            for (int i = 0; i < arr.length(); i++) addResolver(merged, name, arr.opt(i));
            return;
        } else if (value instanceof Number) {
            count = ((Number) value).intValue();
        } else if (value instanceof String) {
            count = parseInt((String) value);
            if (count <= 0) {
                // A plain string value is usually an IP; use it when no key exists.
                String s = clean((String) value);
                if (ip.isEmpty() && looksLikeIp(s)) ip = s;
                count = 1;
            }
        }
        if (ip.isEmpty()) return;
        if (count <= 0) count = 1;
        Integer old = merged.get(ip);
        merged.put(ip, old == null ? count : old + count);
    }

    private static int intField(JSONObject o, String... keys) {
        for (String key : keys) {
            if (!o.has(key) || o.isNull(key)) continue;
            Object v = o.opt(key);
            if (v instanceof Number) return ((Number) v).intValue();
            if (v instanceof String) {
                int n = parseInt((String) v);
                if (n > 0) return n;
            }
        }
        return 1;
    }

    private static boolean looksLikeIp(String value) {
        if (value == null || value.isEmpty()) return false;
        boolean hasSeparator = value.indexOf('.') >= 0 || value.indexOf(':') >= 0;
        boolean onlyIpChars = true;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F')
                    || c == '.' || c == ':')) {
                onlyIpChars = false;
                break;
            }
        }
        return hasSeparator && onlyIpChars;
    }

    public static String formatDns(DnsResult result) {
        if (result == null) return "暂无结果";
        StringBuilder sb = new StringBuilder();
        if (!result.session.isEmpty()) {
            sb.append("Session：").append(result.session).append('\n');
        }
        if (result.resolvers.isEmpty()) {
            sb.append("未发现 DNS 解析记录：本次新标签可能尚未被解析器查询，稍后可再次检测。");
            if (result.rawJson != null && !result.rawJson.trim().isEmpty()) {
                sb.append("\n原始响应：\n").append(truncate(result.rawJson.trim(), 2000));
            }
            return sb.toString();
        }
        sb.append("检测到 ").append(result.resolvers.size()).append(" 个 DNS 解析器（同 Session 累计）：\n");
        for (DnsEntry entry : result.resolvers) {
            sb.append("  ").append(entry.ip).append("   出现 ").append(entry.count).append(" 次\n");
        }
        return sb.toString();
    }

    // ------------------------------------------------------------- helpers

    private static JSONObject parseObject(String body) throws IpLeakException {
        try {
            return new JSONObject(body);
        } catch (JSONException e) {
            throw new IpLeakException("响应不是有效 JSON：" + shortMessage(e));
        }
    }

    private static String first(JSONObject o, String... keys) {
        for (String key : keys) {
            if (!o.has(key) || o.isNull(key)) continue;
            Object v = o.opt(key);
            if (v == null || v == JSONObject.NULL) continue;
            String s = String.valueOf(v).trim();
            if (!s.isEmpty() && !"null".equalsIgnoreCase(s)) return s;
        }
        return "";
    }

    private static String clean(String value) {
        if (value == null) return "";
        String s = value.trim();
        if ("null".equalsIgnoreCase(s)) return "";
        return s;
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, max) + "\n…（已截断）";
    }

    private static String shortMessage(Exception e) {
        String m = e.getMessage();
        if (m == null) return e.getClass().getSimpleName();
        return m.length() > 120 ? m.substring(0, 120) : m;
    }
}
