package io.github.xhr666.openclashlink;

/**
 * Honest node-switch feedback. Success is only reported when the router's
 * read-back group value equals the requested node. Pure Java for unit tests.
 */
public final class NodeSwitchVerifier {
    private NodeSwitchVerifier() {
    }

    /** The switch is confirmed only by an actual read-back of the target name. */
    public static boolean confirmed(String target, String observedNow) {
        return target != null && !target.isEmpty() && target.equals(observedNow);
    }

    public static String runningMessage(String group, String target) {
        return "正在切换节点：" + safe(target) + "（" + safe(group) + "）…";
    }

    public static String successMessage(String group, String target) {
        return "节点已切换：" + safe(target) + "（" + safe(group) + "），已读回确认";
    }

    public static String failureMessage(String group, String target, String reason) {
        String r = reason == null || reason.trim().isEmpty() ? "未知错误" : reason.trim();
        return "节点切换失败：" + safe(target) + "（" + safe(group) + "）· " + r;
    }

    private static String safe(String value) {
        return value == null || value.isEmpty() ? "—" : value;
    }
}
