package io.github.xhr666.openclashlink;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

public class IpLeakClientTest {
    // Sample JSON shape matching https://ipleak.net/json/ (RFC 3849 / RFC 5737 doc IPs only).
    private static final String CURRENT_JSON = "{"
            + "\"as_number\":64512,\"isp_name\":\"Example Transit ISP\","
            + "\"as_network\":\"2001:db8:80::/44\",\"country_code\":\"JP\","
            + "\"country_name\":\"Japan\",\"country_eu\":false,"
            + "\"registered_country_code\":\"HK\",\"registered_country_name\":\"Hong Kong\","
            + "\"region_code\":\"13\",\"region_name\":\"Tokyo\",\"continent_code\":\"AS\","
            + "\"continent_name\":\"Asia\",\"city_name\":\"Tokyo\",\"postal_code\":null,"
            + "\"latitude\":35.6893,\"longitude\":139.6899,\"time_zone\":\"Asia/Tokyo\","
            + "\"level\":\"min\",\"ip\":\"2001:db8:89::1\","
            + "\"query_text\":\"2001:db8:89::1\","
            + "\"query_type\":\"myip\",\"query_date\":1797611805}";

    // Sample JSON shape matching https://ipleak.net/json/example.com.
    private static final String DOMAIN_JSON = "{\"ips\":{"
            + "\"198.51.100.10\":{\"as_number\":64513,\"isp_name\":\"Example CDN, Inc.\","
            + "\"as_network\":\"198.51.100.0/24\",\"country_code\":null,\"country_name\":null,"
            + "\"registered_country_code\":\"US\",\"registered_country_name\":\"United States\","
            + "\"city_name\":null,\"time_zone\":null,\"ip\":\"198.51.100.10\"},"
            + "\"2001:db8:10::1\":{\"as_number\":64513,"
            + "\"isp_name\":\"Example CDN, Inc.\",\"country_code\":\"US\","
            + "\"country_name\":\"United States\",\"ip\":\"2001:db8:10::1\"}},"
            + "\"query_text\":\"example.com\",\"query_type\":\"domain\",\"query_date\":1797611820}";

    // Sample JSON shape matching https://<session>-<label>.ipleak.net/dnsdetection/.
    private static final String DNS_JSON = "{\"session\":\"b60477cdaa34445ef3d5c5acf2b09df203d18f4d\","
            + "\"ip\":{\"203.0.113.43\":2,\"203.0.113.54\":1,\"203.0.113.58\":1}}";

    @Test
    public void parsesCurrentEgressResponse() throws Exception {
        IpLeakClient.Summary summary = IpLeakClient.parseSummary(CURRENT_JSON);
        assertTrue(summary.recognized);
        assertEquals("myip", summary.queryType);
        assertEquals("2001:db8:89::1", summary.queryText);
        assertEquals(1, summary.addresses.size());
        IpLeakClient.IpInfo info = summary.addresses.get(0);
        assertEquals("2001:db8:89::1", info.ip);
        assertEquals("AS64512", info.asn);
        assertEquals("Example Transit ISP", info.isp);
        assertEquals("JP", info.countryCode);
        assertEquals("Japan", info.countryName);
        assertEquals("Hong Kong (HK)", info.registeredCountry);
        assertEquals("Tokyo", info.city);
        assertEquals("Asia/Tokyo", info.timeZone);

        String text = IpLeakClient.formatSummary(summary);
        assertTrue(text.contains("2001:db8:89::1"));
        assertTrue(text.contains("AS64512"));
        assertTrue(text.contains("Example Transit ISP"));
        assertTrue(text.contains("Japan"));
        assertTrue(text.contains("Tokyo"));
        assertTrue(text.contains("Asia/Tokyo"));
    }

    @Test
    public void parsesDomainResponseWithMultipleAddresses() throws Exception {
        IpLeakClient.Summary summary = IpLeakClient.parseSummary(DOMAIN_JSON);
        assertTrue(summary.recognized);
        assertEquals("domain", summary.queryType);
        assertEquals("example.com", summary.queryText);
        assertEquals(2, summary.addresses.size());
        assertEquals("198.51.100.10", summary.addresses.get(0).ip);
        assertEquals("AS64513", summary.addresses.get(0).asn);
        assertEquals("Example CDN, Inc.", summary.addresses.get(0).isp);
        assertEquals("US", summary.addresses.get(1).countryCode);
        String text = IpLeakClient.formatSummary(summary);
        assertTrue(text.contains("example.com"));
        assertTrue(text.contains("198.51.100.10"));
        assertTrue(text.contains("2001:db8:10::1"));
        assertTrue(text.contains("Example CDN"));
    }

    @Test
    public void toleratesRenamedAndMissingFields() throws Exception {
        IpLeakClient.Summary renamed = IpLeakClient.parseSummary(
                "{\"ip\":\"1.2.3.4\",\"country\":\"Germany\",\"isp\":\"ACME\",\"asn\":\"64512\"}");
        assertTrue(renamed.recognized);
        IpLeakClient.IpInfo info = renamed.addresses.get(0);
        assertEquals("1.2.3.4", info.ip);
        assertEquals("Germany", info.countryName);
        assertEquals("ACME", info.isp);
        assertEquals("AS64512", info.asn);

        IpLeakClient.Summary partial = IpLeakClient.parseSummary(
                "{\"ip\":\"5.6.7.8\",\"country_name\":null,\"city_name\":null}");
        assertTrue(partial.recognized);
        assertEquals("5.6.7.8", partial.addresses.get(0).ip);
        assertEquals("", partial.addresses.get(0).countryName);
        String text = IpLeakClient.formatSummary(partial);
        assertTrue(text.contains("5.6.7.8"));
        assertTrue(text.contains("未解析到 IP 记录") == false);
    }

    @Test
    public void unknownShapeKeepsRawJson() throws Exception {
        String body = "{\"weird\":{\"nested\":123}}";
        IpLeakClient.Summary summary = IpLeakClient.parseSummary(body);
        assertFalse(summary.recognized);
        assertTrue(summary.addresses.isEmpty());
        String text = IpLeakClient.formatSummary(summary);
        assertTrue(text.contains("未解析到 IP 记录"));
        assertTrue(text.contains("weird"));
        assertTrue(text.contains("nested"));
    }

    @Test
    public void invalidJsonAndErrorPayloadsFail() {
        assertThrows(() -> IpLeakClient.parseSummary("not json"), "JSON");
        assertThrows(() -> IpLeakClient.parseSummary("{\"error\":\"Not found\"}"), "Not found");
        assertThrows(() -> IpLeakClient.parseSummary(""), "为空");
        assertThrows(() -> IpLeakClient.parseSummary(null), "为空");
        assertThrows(() -> IpLeakClient.parseDnsResponse("{\"error\":\"bad session\"}"), "bad session");
        assertThrows(() -> IpLeakClient.parseDnsResponse("[]"), "JSON");
    }

    @Test
    public void buildsJsonUrlsForCurrentAndSpecificTargets() {
        assertEquals("https://ipleak.net/json/", IpLeakClient.buildJsonUrl(null, null));
        assertEquals("https://ipleak.net/json/", IpLeakClient.buildJsonUrl("ipleak.net", "  "));
        assertEquals("https://ipleak.net/json/8.8.8.8",
                IpLeakClient.buildJsonUrl("ipleak.net", "8.8.8.8"));
        assertEquals("https://ipleak.net/json/example.com",
                IpLeakClient.buildJsonUrl("ipleak.net", "example.com"));
        assertEquals("https://ipv4.ipleak.net/json/",
                IpLeakClient.buildJsonUrl(IpLeakClient.HOST_V4, ""));
        assertEquals("https://ipv6.ipleak.net/json/2001:4860:4860::8888",
                IpLeakClient.buildJsonUrl(IpLeakClient.HOST_V6, "2001:4860:4860::8888"));
        assertEquals("ipleak.net", IpLeakClient.hostForFamily("auto"));
        assertEquals("ipv4.ipleak.net", IpLeakClient.hostForFamily("ipv4"));
        assertEquals("ipv6.ipleak.net", IpLeakClient.hostForFamily("IPv6"));
    }

    @Test
    public void rejectsBadQueryHostAndFamily() {
        assertThrows(() -> IpLeakClient.buildJsonUrl("ipleak.net", "8.8.8.8/extra"),
                "单个 IP 或域名");
        assertThrows(() -> IpLeakClient.buildJsonUrl("ipleak.net", "a b"), "单个 IP 或域名");
        assertThrows(() -> IpLeakClient.buildJsonUrl("ipleak.net", "https://example.com"),
                "单个 IP 或域名");
        assertThrows(() -> IpLeakClient.buildJsonUrl("evil.example", "8.8.8.8"), "不支持");
        assertThrows(() -> IpLeakClient.hostForFamily("ipv5"), "不支持");
    }

    @Test
    public void sessionIsFortyHexCharactersAndLabelsAreFresh() {
        for (int i = 0; i < 50; i++) {
            String session = IpLeakClient.newSession();
            assertEquals(40, session.length());
            assertTrue(IpLeakClient.isValidSession(session));
            assertTrue(session.matches("[0-9a-f]{40}"));
        }
        assertFalse(IpLeakClient.isValidSession(""));
        assertFalse(IpLeakClient.isValidSession("abc"));
        assertFalse(IpLeakClient.isValidSession("z".repeat(40)));
        assertFalse(IpLeakClient.isValidSession("0".repeat(39)));
        assertFalse(IpLeakClient.isValidSession("0".repeat(41)));
        assertFalse(IpLeakClient.isValidSession(null));

        Set<String> labels = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            String label = IpLeakClient.newLabel();
            assertTrue(label.matches("[a-z0-9]{1,22}"));
            assertTrue(labels.add(label));
        }
    }

    @Test
    public void buildsDnsUrlWithSameSessionAndNewLabel() {
        String session = "b60477cdaa34445ef3d5c5acf2b09df203d18f4d";
        String label = IpLeakClient.newLabel();
        String url = IpLeakClient.buildDnsUrl(session, label);
        assertTrue(url.startsWith("https://" + session + "-" + label + ".ipleak.net/dnsdetection/"));
        String[] host = url.substring("https://".length()).split("/")[0].split("\\.");
        assertTrue(host[0].length() <= 63);
        assertThrows(() -> IpLeakClient.buildDnsUrl("abc", label), "40");
        assertThrows(() -> IpLeakClient.buildDnsUrl(session, "Bad-Label"), "label");
        assertThrows(() -> IpLeakClient.buildDnsUrl(session, ""), "label");
        assertThrows(() -> IpLeakClient.buildDnsUrl(session, "a".repeat(23)), "label");
    }

    @Test
    public void parsesDnsDetectionResponse() throws Exception {
        IpLeakClient.DnsResult result = IpLeakClient.parseDnsResponse(DNS_JSON);
        assertEquals("b60477cdaa34445ef3d5c5acf2b09df203d18f4d", result.session);
        assertEquals(3, result.resolvers.size());
        assertEquals("203.0.113.43", result.resolvers.get(0).ip);
        assertEquals(2, result.resolvers.get(0).count);
        String text = IpLeakClient.formatDns(result);
        assertTrue(text.contains("203.0.113.43"));
        assertTrue(text.contains("出现 2 次"));
        assertTrue(text.contains("b60477cdaa34445ef3d5c5acf2b09df203d18f4d"));
    }

    @Test
    public void parsesAlternativeDnsShapesAndEmptyResult() throws Exception {
        IpLeakClient.DnsResult array = IpLeakClient.parseDnsResponse(
                "{\"session\":\"s\",\"servers\":[\"9.9.9.9\",{\"ip\":\"1.1.1.1\",\"count\":3}]}");
        assertEquals(2, array.resolvers.size());
        assertEquals("1.1.1.1", array.resolvers.get(0).ip);
        assertEquals(3, array.resolvers.get(0).count);
        // The real response key is "ip" (a map). Empty map is valid, not an error.
        IpLeakClient.DnsResult empty = IpLeakClient.parseDnsResponse(
                "{\"session\":\"abc\",\"ip\":{}}");
        assertEquals("abc", empty.session);
        assertTrue(empty.resolvers.isEmpty());
        assertTrue(IpLeakClient.formatDns(empty).contains("未发现 DNS 解析记录"));
        // Tolerant fallback: root IP-keyed map without a container.
        IpLeakClient.DnsResult direct = IpLeakClient.parseDnsResponse(
                "{\"8.8.8.8\":4,\"1.0.0.1\":1}");
        assertEquals(2, direct.resolvers.size());
        assertEquals("8.8.8.8", direct.resolvers.get(0).ip);
        assertEquals(4, direct.resolvers.get(0).count);
    }

    @Test
    public void queryWrapsInvalidHostAsIpLeakException() {
        try {
            IpLeakClient.query("evil.example", "8.8.8.8",
                    IpLeakClient.DEFAULT_CONNECT_TIMEOUT_MS, IpLeakClient.DEFAULT_READ_TIMEOUT_MS);
            fail("expected IpLeakException");
        } catch (IpLeakClient.IpLeakException e) {
            assertTrue(e.getMessage().contains("不支持"));
        }
    }

    @Test
    public void fetchSuccessAndHttpErrorBranchesWithLocalServer() throws Exception {
        ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        try {
            Thread okThread = new Thread(() -> {
                try (Socket s = server.accept()) {
                    consumeRequest(s);
                    String body = "{\"ok\":true}";
                    String resp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
                            + "Content-Length: " + body.getBytes(StandardCharsets.UTF_8).length
                            + "\r\nConnection: close\r\n\r\n" + body;
                    OutputStream os = s.getOutputStream();
                    os.write(resp.getBytes(StandardCharsets.UTF_8));
                    os.flush();
                } catch (Exception ignored) {
                }
            });
            okThread.start();
            String base = "http://" + InetAddress.getLoopbackAddress().getHostAddress()
                    + ":" + server.getLocalPort();
            assertEquals("{\"ok\":true}", IpLeakClient.fetch(base + "/json/", 3000, 3000));
            okThread.join(3000);

            Thread errorThread = new Thread(() -> {
                try (Socket s = server.accept()) {
                    consumeRequest(s);
                    String body = "{\"error\":\"Not found\"}";
                    String resp = "HTTP/1.1 404 Not Found\r\nContent-Type: application/json\r\n"
                            + "Content-Length: " + body.getBytes(StandardCharsets.UTF_8).length
                            + "\r\nConnection: close\r\n\r\n" + body;
                    OutputStream os = s.getOutputStream();
                    os.write(resp.getBytes(StandardCharsets.UTF_8));
                    os.flush();
                } catch (Exception ignored) {
                }
            });
            errorThread.start();
            try {
                IpLeakClient.fetch(base + "/json/not_a_real_host.invalid", 3000, 3000);
                fail("expected IpLeakException");
            } catch (IpLeakClient.IpLeakException e) {
                assertTrue(e.getMessage().contains("HTTP 404"));
                assertTrue(e.getMessage().contains("Not found"));
            }
            errorThread.join(3000);
        } finally {
            server.close();
        }
    }

    private static void consumeRequest(Socket socket) throws Exception {
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        String line;
        while ((line = reader.readLine()) != null && !line.isEmpty()) {
            // drain request headers
        }
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static void assertThrows(ThrowingRunnable action, String expectedFragment) {
        try {
            action.run();
            fail("expected exception containing: " + expectedFragment);
        } catch (IpLeakClient.IpLeakException e) {
            assertNotNull(e.getMessage());
            assertTrue("unexpected message: " + e.getMessage(),
                    e.getMessage().contains(expectedFragment));
        } catch (IllegalArgumentException e) {
            assertNotNull(e.getMessage());
            assertTrue("unexpected message: " + e.getMessage(),
                    e.getMessage().contains(expectedFragment));
        } catch (Exception e) {
            fail("unexpected exception type: " + e);
        }
    }
}
