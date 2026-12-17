package io.github.celozis.kzscrolling;

/** Brief in-process state, without frames, landmarks, clipboard or account data. */
final class LiveDiagnostics {
    enum Camera { IDLE, NO_PERMISSION, NO_NOTIFICATIONS, NO_ACCESSIBILITY, BUSY, OPENING, BOUND, ERROR }
    enum InputDrop { NONE, UNSUPPORTED_SCREEN, SCREEN_CHANGED, LATE, ROTATION }
    enum Dispatch { NONE, RECOGNIZED, SENT, NO_TARGET, REJECTED }
    static Camera camera = Camera.IDLE;
    static ControlSession.Stage stage;
    static ControlSession.Screen screen;
    static FacePipeline.Tracking tracking;
    static ControlSession.NeutralSource neutral;
    static InputDrop inputDrop = InputDrop.NONE;
    static long frameAgeMs = -1;
    static String profile;
    static ControlSession.Candidate actionCandidate;
    static ControlSession.Action action;
    static Dispatch dispatch = Dispatch.NONE;
    static Dispatch scroll = Dispatch.NONE;
    private static long actionSerial;

    static void starting() {
        camera = Camera.OPENING;
        stage = null;
        screen = null;
        tracking = null;
        neutral = null;
        inputDrop = InputDrop.NONE;
        frameAgeMs = -1;
        profile = null;
        action = null;
        actionCandidate = null;
        dispatch = Dispatch.NONE;
        scroll = Dispatch.NONE;
        actionSerial++;
    }

    static long recognized(ControlSession.Action sent, ControlSession.Candidate candidate) {
        action = sent;
        actionCandidate = candidate;
        dispatch = Dispatch.RECOGNIZED;
        return ++actionSerial;
    }

    static void canceled(long serial) {
        if (actionSerial == serial) dispatch = Dispatch.REJECTED;
    }

    static void finish(long serial, Dispatch result) {
        if (actionSerial == serial && dispatch == Dispatch.RECOGNIZED) dispatch = result;
    }
}
