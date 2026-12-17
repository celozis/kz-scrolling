package io.github.celozis.kzscrolling;

/** Recognizes an intentional, completed unilateral closure; never fires from a held pose. */
final class WinkGate {
    private boolean ready;
    private int side;
    private long began, lastClosed;
    private float minimumClosed, resultClosed;
    float completedClosed() { return resultClosed; }
    void reset() { ready = false; side = 0; resultClosed = Float.NaN; }
    ControlSession.Action observe(long time, float left, float right, float leftClosed, float rightClosed) {
        resultClosed = Float.NaN;
        if (!Float.isFinite(left) || !Float.isFinite(right) || left < 0 || right < 0
                || left > 1 || right > 1) { reset(); return null; }
        boolean leftOpen = left >= .78f, rightOpen = right >= .78f;
        if (leftOpen && rightOpen) {
            int completed = side;
            boolean intentional = ready && completed != 0 && lastClosed - began >= 100 && time - began <= 650;
            ready = true;
            side = 0;
            if (intentional) resultClosed = minimumClosed;
            return !intentional ? null : completed < 0 ? ControlSession.Action.OPEN_SHARE : ControlSession.Action.REPOST;
        }
        if (!ready) return null;
        // Ambiguous/bilateral closure invalidates the whole episode until both eyes reopen.
        if (!leftOpen && !rightOpen) { reset(); return null; }
        int current = left <= leftClosed && rightOpen ? -1 : right <= rightClosed && leftOpen ? 1 : 0;
        if (current == 0) return null;
        if (side != 0 && current != side) { reset(); return null; }
        float closed = current < 0 ? left : right;
        if (side == 0) { side = current; began = time; minimumClosed = closed; }
        else minimumClosed = Math.min(minimumClosed, closed);
        lastClosed = time;
        if (time - began > 650) reset();
        return null;
    }
}
