package hmgapi.hook;

/**
 * Eligibility of passive control pixels only. The host supplies all facts and
 * retains the original drawing path. A preview request or a cover-hide event
 * is not proof of presentation. Capture the generation at event origin.
 */
final class CameraGate {
    private long generation;
    private int mode; // zero closes this generation permanently
    private boolean handedOver, frame, clear;

    /** Start a fresh decision even when reopening the same mode. */
    synchronized long begin(int currentMode) {
        invalidate();
        if (generation == Long.MAX_VALUE) return 0; // never recycle a ticket
        generation++;
        if (currentMode == 2 || currentMode == 3) mode = currentMode;
        return generation;
    }

    synchronized void handover(long ticket) {
        if (ticket != generation || mode == 0) return;
        handedOver = true;
        frame = clear = false; // require evidence after the most recent handover
    }

    synchronized void presented(long ticket) {
        if (ticket == generation && handedOver) frame = true;
    }

    synchronized void warnings(long ticket, boolean warningsClear) {
        if (ticket != generation || mode == 0) return;
        if (!warningsClear) invalidate();
        else if (handedOver) clear = true;
    }

    /** Called on any loss of surface, ownership, identity or signal, or an error. */
    synchronized void invalidate() {
        mode = 0;
        handedOver = frame = clear = false;
    }

    synchronized boolean allows(long ticket, int currentMode) {
        return ticket == generation && mode != 0 && mode == currentMode
                && handedOver && frame && clear;
    }
}
