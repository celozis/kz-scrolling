package io.github.celozis.kzscrolling;

/** Snapshot of the same persisted bindings used to create either kind of session. */
record ControlPreset(GestureMap gestures, GestureThresholds thresholds) {
    static ControlPreset decode(String gestures, String thresholds) {
        return new ControlPreset(GestureMap.decode(gestures), GestureThresholds.decode(thresholds));
    }

    ControlSession newSession() { return new ControlSession(gestures, thresholds); }
}
