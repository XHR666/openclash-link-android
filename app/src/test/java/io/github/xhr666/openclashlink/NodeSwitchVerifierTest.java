package io.github.xhr666.openclashlink;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NodeSwitchVerifierTest {
    @Test
    public void onlyExactReadBackConfirmsSwitch() {
        assertTrue(NodeSwitchVerifier.confirmed("HK-01", "HK-01"));
        assertFalse(NodeSwitchVerifier.confirmed("HK-01", "HK-02"));
        assertFalse(NodeSwitchVerifier.confirmed("HK-01", ""));
        assertFalse(NodeSwitchVerifier.confirmed("HK-01", null));
        assertFalse(NodeSwitchVerifier.confirmed("", ""));
        assertFalse(NodeSwitchVerifier.confirmed(null, null));
        assertFalse(NodeSwitchVerifier.confirmed("HK-01", "HK-01 "));
    }

    @Test
    public void runningMessageNamesTargetAndGroup() {
        String msg = NodeSwitchVerifier.runningMessage("Main-Select", "HK-01");
        assertTrue(msg.contains("HK-01"));
        assertTrue(msg.contains("Main-Select"));
        assertTrue(msg.contains("正在切换"));
    }

    @Test
    public void successMessageNamesTargetAndGroup() {
        String msg = NodeSwitchVerifier.successMessage("Main-Select", "HK-01");
        assertTrue(msg.contains("HK-01"));
        assertTrue(msg.contains("Main-Select"));
        assertTrue(msg.contains("已切换"));
        assertTrue(msg.contains("确认"));
    }

    @Test
    public void failureMessageNamesTargetGroupAndReason() {
        String msg = NodeSwitchVerifier.failureMessage("Main-Select", "HK-01", "连接超时");
        assertTrue(msg.contains("HK-01"));
        assertTrue(msg.contains("Main-Select"));
        assertTrue(msg.contains("失败"));
        assertTrue(msg.contains("连接超时"));
        String unknown = NodeSwitchVerifier.failureMessage("G", "N", "  ");
        assertTrue(unknown.contains("未知错误"));
    }
}
