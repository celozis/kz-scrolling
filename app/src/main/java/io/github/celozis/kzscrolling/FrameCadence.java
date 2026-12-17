package io.github.celozis.kzscrolling;

/** Monotonic admission and expiry rules shared by both consumers. */
final class FrameCadence {
    private static final long MIN_STEP_MS = 75;
    private static final long MAX_AGE_MS = 350;
    private long previous = -1;

    boolean accept(long capturedAt) {
        if (previous >= 0 && capturedAt - previous < MIN_STEP_MS) return false;
        previous = capturedAt;
        return true;
    }

    void reset() { previous = -1; }

    static boolean fresh(long capturedAt, long now) {
        return now >= capturedAt && now - capturedAt <= MAX_AGE_MS;
    }
}
