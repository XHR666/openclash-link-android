package io.github.xhr666.openclashlink

import org.junit.Assert.*
import org.junit.Test

class IpIntelTest {

    @Test
    fun torExitListDetectsExactIpAcrossNewlines() {
        val list = "198.51.100.1\n203.0.113.42\r\n192.0.2.9\n"
        assertTrue(IpIntel.isTorExit(list, "203.0.113.42"))
        assertTrue(IpIntel.isTorExit(list, "198.51.100.1"))
        assertFalse(IpIntel.isTorExit(list, "203.0.113.4"))
        assertFalse(IpIntel.isTorExit(list, "198.51.100.12"))
        assertFalse(IpIntel.isTorExit("", "203.0.113.42"))
    }

    @Test
    fun buildDnsblQueryReversesIpv4AndSkipsIpv6OrMalformed() {
        assertEquals("10.113.0.203.zen.spamhaus.org", IpIntel.buildDnsblQuery("zen.spamhaus.org", "203.0.113.10"))
        assertNull(IpIntel.buildDnsblQuery("zen.spamhaus.org", "2001:db8::1"))
        assertNull(IpIntel.buildDnsblQuery("zen.spamhaus.org", "::1"))
        assertNull(IpIntel.buildDnsblQuery("zen.spamhaus.org", "999.0.0.1"))
        assertNull(IpIntel.buildDnsblQuery("zen.spamhaus.org", "not-an-ip"))
    }
}
