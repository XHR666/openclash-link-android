package io.github.xhr666.openclashlink;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Pure operation-feedback state machine shared by activities.
 *
 * <p>One operation id may only run once at a time (duplicate taps are
 * rejected). Results are tied to the operation id: a late or unknown
 * completion cannot overwrite the current state, which prevents a stale
 * background task from showing a false success. Kept free of Android APIs so
 * the transitions are unit-tested.</p>
 */
public final class ActionFeedback {
    public enum Phase { IDLE, RUNNING, SUCCESS, FAILURE }

    public static final class Snapshot {
        public final Phase phase;
        public final String operationId;
        public final String message;
        public final long sequence;

        Snapshot(Phase phase, String operationId, String message, long sequence) {
            this.phase = phase;
            this.operationId = operationId == null ? "" : operationId;
            this.message = message == null ? "" : message;
            this.sequence = sequence;
        }

        public boolean isRunning() {
            return phase == Phase.RUNNING;
        }

        public boolean isFinal() {
            return phase == Phase.SUCCESS || phase == Phase.FAILURE;
        }
    }

    private static final class Active {
        final String id;
        final String message;
        final long sequence;

        Active(String id, String message, long sequence) {
            this.id = id;
            this.message = message;
            this.sequence = sequence;
        }
    }

    private final LinkedHashMap<String, Active> active = new LinkedHashMap<>();
    private Snapshot last = new Snapshot(Phase.IDLE, "", "", 0);
    private long sequence = 0;

    /** Start an operation. Returns false for missing input or a duplicate id. */
    public synchronized boolean begin(String operationId, String message) {
        if (operationId == null || operationId.isEmpty()) return false;
        if (message == null || message.isEmpty()) return false;
        if (active.containsKey(operationId)) return false;
        active.put(operationId, new Active(operationId, message, ++sequence));
        return true;
    }

    /** Update the displayed message of a still-running operation. */
    public synchronized boolean update(String operationId, String message) {
        if (operationId == null || operationId.isEmpty()) return false;
        if (message == null || message.isEmpty()) return false;
        if (!active.containsKey(operationId)) return false;
        active.remove(operationId);
        active.put(operationId, new Active(operationId, message, ++sequence));
        return true;
    }

    /**
     * Finish an operation. Returns false when the id is not running (never
     * started, already finished, or forgotten), so stale completions cannot
     * replace a newer state.
     */
    public synchronized boolean finish(String operationId, boolean success, String message) {
        if (operationId == null || operationId.isEmpty()) return false;
        if (message == null || message.isEmpty()) return false;
        Active op = active.remove(operationId);
        if (op == null) return false;
        last = new Snapshot(success ? Phase.SUCCESS : Phase.FAILURE, operationId, message, ++sequence);
        return true;
    }

    public synchronized Snapshot snapshot() {
        if (!active.isEmpty()) {
            Active latest = null;
            for (Active op : active.values()) latest = op;
            return new Snapshot(Phase.RUNNING, latest.id, latest.message, latest.sequence);
        }
        return last;
    }

    public synchronized boolean isRunning(String operationId) {
        return operationId != null && active.containsKey(operationId);
    }

    public synchronized boolean isAnyRunning() {
        return !active.isEmpty();
    }

    public synchronized List<String> runningOperations() {
        return new ArrayList<>(active.keySet());
    }

    public synchronized void reset() {
        active.clear();
        last = new Snapshot(Phase.IDLE, "", "", ++sequence);
    }
}
