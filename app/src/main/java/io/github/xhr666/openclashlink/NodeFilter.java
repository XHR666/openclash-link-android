package io.github.xhr666.openclashlink;

/**
 * Pure node-name predicate, kept free of Android APIs so it can be unit tested.
 */
public final class NodeFilter {
    private static final String INFO_PATTERN =
            "剩余流量|距离下次|套餐到期|到期|流量|套餐|官网|订阅|重置|redacted-airport";

    private NodeFilter() {
    }

    public static boolean isRealNode(String name) {
        if (name == null || name.isEmpty()) return false;
        if ("DIRECT".equals(name) || "REJECT".equals(name) || "COMPATIBLE".equals(name)) return false;
        return !name.matches("(?i).*(" + INFO_PATTERN + ").*");
    }
}
