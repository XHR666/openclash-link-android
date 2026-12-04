package io.github.xhr666.openclashlink;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NodeFilterTest {
    @Test
    public void realNodesAreAccepted() {
        assertTrue(NodeFilter.isRealNode("🇸🇬 新加坡-1"));
        assertTrue(NodeFilter.isRealNode("香港-2"));
        assertTrue(NodeFilter.isRealNode("US Node A"));
    }

    @Test
    public void infoAndBuiltinsAreRejected() {
        assertFalse(NodeFilter.isRealNode("剩余流量：198.02 GB"));
        assertFalse(NodeFilter.isRealNode("套餐到期：2026-12-25"));
        assertFalse(NodeFilter.isRealNode("redacted-airport.com"));
        assertFalse(NodeFilter.isRealNode("DIRECT"));
        assertFalse(NodeFilter.isRealNode("REJECT"));
        assertFalse(NodeFilter.isRealNode(""));
        assertFalse(NodeFilter.isRealNode(null));
    }

    @Test
    public void normalNameContainingACommonWordIsNotAccidentallyRejected() {
        // Guard against an over-broad info filter swallowing real nodes.
        assertTrue(NodeFilter.isRealNode("Traffic-Test-01"));
    }
}
