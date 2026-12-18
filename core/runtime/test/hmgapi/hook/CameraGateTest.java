package hmgapi.hook;

/** JVM-only coverage of host event ordering, without a camera or Android runtime. */
public final class CameraGateTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void evidence(CameraGate gate, long ticket) {
        gate.handover(ticket);
        gate.presented(ticket);
        gate.warnings(ticket, true);
    }

    public static void main(String[] args) {
        CameraGate gate = new CameraGate();
        evidence(gate, 0);
        check(!gate.allows(0, 0) && !gate.allows(0, 2), "initial state");

        long rear = gate.begin(2);
        gate.presented(rear);
        gate.warnings(rear, true);
        check(!gate.allows(rear, 2), "EarlyCam");
        gate.handover(rear);
        gate.warnings(rear, true);
        check(!gate.allows(rear, 2), "frame before handover ignored");
        gate.presented(rear);
        check(gate.allows(rear, 2), "clear then frame");
        check(!gate.allows(rear, 3), "wrong mode");
        gate.handover(rear);
        check(!gate.allows(rear, 2), "second handover resets evidence");
        gate.presented(rear);
        check(!gate.allows(rear, 2), "second handover needs explicit clear");
        gate.warnings(rear, true);
        check(gate.allows(rear, 2), "frame then clear");
        gate.warnings(rear, false);
        evidence(gate, rear);
        check(!gate.allows(rear, 2), "warning closes generation permanently");

        long retry = gate.begin(2);
        check(retry != rear, "same-mode reopening gets a new generation");
        evidence(gate, rear);
        check(!gate.allows(retry, 2), "stale evidence");
        gate.warnings(retry, false);
        evidence(gate, retry);
        check(!gate.allows(retry, 2), "warning before handover");

        long front = gate.begin(3);
        gate.warnings(front, true);
        gate.handover(front);
        gate.presented(front);
        check(!gate.allows(front, 3), "early warning clearance ignored");
        gate.warnings(front, true);
        gate.warnings(rear, false);
        gate.handover(retry);
        check(gate.allows(front, 3), "front remains valid despite stale events");
        check(!gate.allows(retry, 3), "stale ticket cannot draw");
        gate.invalidate();
        evidence(gate, front);
        check(!gate.allows(front, 3), "error or surface loss");

        long active = gate.begin(2);
        evidence(gate, active);
        long switched = gate.begin(3);
        check(!gate.allows(active, 2) && !gate.allows(switched, 3), "mode switch");
        for (int mode : new int[]{-1, 0, 1, 4, 16, 17, 19, 20, 21, 22, 23, 255}) {
            long ticket = gate.begin(mode);
            evidence(gate, ticket);
            check(!gate.allows(ticket, mode) && !gate.allows(ticket, 2), "unsupported mode " + mode);
        }
        System.out.println("PASS camera gate ordering, warnings, stale events, error and mode transitions");
    }
}
