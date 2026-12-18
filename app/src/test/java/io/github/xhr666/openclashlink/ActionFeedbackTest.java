package io.github.xhr666.openclashlink;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ActionFeedbackTest {
    @Test
    public void idleStartsEmpty() {
        ActionFeedback feedback = new ActionFeedback();
        ActionFeedback.Snapshot snapshot = feedback.snapshot();
        assertEquals(ActionFeedback.Phase.IDLE, snapshot.phase);
        assertFalse(snapshot.isRunning());
        assertFalse(snapshot.isFinal());
        assertFalse(feedback.isAnyRunning());
    }

    @Test
    public void beginShowsRunningWithMessage() {
        ActionFeedback feedback = new ActionFeedback();
        assertTrue(feedback.begin("node_switch", "正在切换节点：HK-01（Main-Select）…"));
        ActionFeedback.Snapshot snapshot = feedback.snapshot();
        assertEquals(ActionFeedback.Phase.RUNNING, snapshot.phase);
        assertTrue(snapshot.isRunning());
        assertEquals("node_switch", snapshot.operationId);
        assertTrue(snapshot.message.contains("HK-01"));
        assertTrue(feedback.isRunning("node_switch"));
        assertTrue(feedback.isAnyRunning());
    }

    @Test
    public void duplicateTapIsRejectedAndKeepsFirstMessage() {
        ActionFeedback feedback = new ActionFeedback();
        assertTrue(feedback.begin("node_switch", "正在切换节点：A…"));
        assertFalse(feedback.begin("node_switch", "正在切换节点：B…"));
        ActionFeedback.Snapshot snapshot = feedback.snapshot();
        assertEquals(ActionFeedback.Phase.RUNNING, snapshot.phase);
        assertTrue(snapshot.message.contains("A"));
        assertFalse(snapshot.message.contains("B"));
        assertEquals(1, feedback.runningOperations().size());
    }

    @Test
    public void invalidBeginArgumentsAreRejected() {
        ActionFeedback feedback = new ActionFeedback();
        assertFalse(feedback.begin("", "message"));
        assertFalse(feedback.begin(null, "message"));
        assertFalse(feedback.begin("op", ""));
        assertFalse(feedback.begin("op", null));
        assertEquals(ActionFeedback.Phase.IDLE, feedback.snapshot().phase);
    }

    @Test
    public void successRequiresMatchingOperationId() {
        ActionFeedback feedback = new ActionFeedback();
        assertTrue(feedback.begin("node_switch", "running"));
        // A stale callback from an older operation must not finish this one.
        assertFalse(feedback.finish("old_operation", true, "stale success"));
        ActionFeedback.Snapshot stillRunning = feedback.snapshot();
        assertEquals(ActionFeedback.Phase.RUNNING, stillRunning.phase);

        assertTrue(feedback.finish("node_switch", true, "节点已切换：A"));
        ActionFeedback.Snapshot success = feedback.snapshot();
        assertEquals(ActionFeedback.Phase.SUCCESS, success.phase);
        assertEquals("node_switch", success.operationId);
        assertEquals("节点已切换：A", success.message);
        assertTrue(success.isFinal());
        assertFalse(feedback.isAnyRunning());
        // Completing the same operation twice is stale too.
        assertFalse(feedback.finish("node_switch", false, "late failure"));
        assertEquals(ActionFeedback.Phase.SUCCESS, feedback.snapshot().phase);
    }

    @Test
    public void failureIsExplicit() {
        ActionFeedback feedback = new ActionFeedback();
        assertTrue(feedback.begin("node_switch", "running"));
        assertTrue(feedback.finish("node_switch", false, "节点切换失败：A · 超时"));
        ActionFeedback.Snapshot snapshot = feedback.snapshot();
        assertEquals(ActionFeedback.Phase.FAILURE, snapshot.phase);
        assertTrue(snapshot.message.contains("失败"));
        assertTrue(snapshot.message.contains("超时"));
        // A new operation can start after a failure.
        assertTrue(feedback.begin("node_switch", "正在切换节点：B…"));
        assertEquals(ActionFeedback.Phase.RUNNING, feedback.snapshot().phase);
    }

    @Test
    public void updateOnlyAppliesToRunningOperation() {
        ActionFeedback feedback = new ActionFeedback();
        assertFalse(feedback.update("missing", "x"));
        assertTrue(feedback.begin("connect", "正在获取状态…"));
        assertTrue(feedback.update("connect", "正在等待控制器…"));
        assertEquals("正在等待控制器…", feedback.snapshot().message);
        assertFalse(feedback.update("connect", ""));
        assertTrue(feedback.finish("connect", true, "已连接"));
        assertFalse(feedback.update("connect", "late"));
        assertEquals(ActionFeedback.Phase.SUCCESS, feedback.snapshot().phase);
    }

    @Test
    public void concurrentOperationsShowLatestActiveThenLastResult() {
        ActionFeedback feedback = new ActionFeedback();
        assertTrue(feedback.begin("scan", "测速中"));
        assertTrue(feedback.begin("node_switch", "正在切换节点：A"));
        assertEquals("node_switch", feedback.snapshot().operationId);
        assertEquals(ActionFeedback.Phase.RUNNING, feedback.snapshot().phase);

        // Finishing the newer operation while scan is still active keeps an
        // active operation in the foreground.
        assertTrue(feedback.finish("node_switch", true, "节点已切换：A"));
        ActionFeedback.Snapshot active = feedback.snapshot();
        assertEquals(ActionFeedback.Phase.RUNNING, active.phase);
        assertEquals("scan", active.operationId);

        assertTrue(feedback.finish("scan", true, "测速完成"));
        ActionFeedback.Snapshot last = feedback.snapshot();
        assertEquals(ActionFeedback.Phase.SUCCESS, last.phase);
        assertEquals("scan", last.operationId);
        assertTrue(feedback.runningOperations().isEmpty());
    }

    @Test
    public void resetReturnsToIdle() {
        ActionFeedback feedback = new ActionFeedback();
        assertTrue(feedback.begin("op", "running"));
        feedback.reset();
        assertEquals(ActionFeedback.Phase.IDLE, feedback.snapshot().phase);
        assertFalse(feedback.isAnyRunning());
        assertFalse(feedback.isRunning("op"));
    }
}
