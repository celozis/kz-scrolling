package io.github.celozis.kzscrolling;

final class ControlSession {
    private static final long CALIBRATION_MS = 1000;
    private static final long MAX_SAMPLE_GAP_MS = 350;
    private static final float CALIBRATION_RANGE = 6f;
    private static final float NEUTRAL_RANGE = 6f;
    private static final float GESTURE_THRESHOLD = 17f;

    enum Screen { FEED, COMMENTS, OTHER }
    enum Action { NEXT_SHORT, TOGGLE_LIKE, OPEN_COMMENTS, CLOSE_COMMENTS }

    // Both angles follow the user: positive pitch raises the chin, positive yaw turns right.
    record Pose(float pitch, float yaw) {
        boolean isValid() {
            return Float.isFinite(pitch) && Float.isFinite(yaw);
        }
    }

    private long calibrationStart = -1;
    private long previousObservation = -1;
    private float minimumPitch;
    private float maximumPitch;
    private float minimumYaw;
    private float maximumYaw;
    private Pose neutral;
    private Screen previousScreen = Screen.OTHER;
    private boolean armed;

    Action observe(long timestampMs, Screen screen, Pose pose) {
        if (screen != previousScreen
                || (previousObservation >= 0 && timestampMs - previousObservation > MAX_SAMPLE_GAP_MS)) {
            interruptGesture();
        }
        previousScreen = screen;
        previousObservation = timestampMs;
        if (screen == Screen.OTHER || pose == null || !pose.isValid()) {
            interruptGesture();
            return null;
        }
        if (neutral == null) {
            calibrate(timestampMs, pose);
            return null;
        }

        float pitch = pose.pitch() - neutral.pitch();
        float yaw = pose.yaw() - neutral.yaw();
        float movement = Math.max(Math.abs(pitch), Math.abs(yaw));
        if (movement <= NEUTRAL_RANGE) {
            armed = true;
        }
        if (!armed || movement < GESTURE_THRESHOLD) {
            return null;
        }
        armed = false;
        if (Math.abs(yaw) > Math.abs(pitch)) {
            if (screen == Screen.COMMENTS && yaw < 0) {
                return Action.CLOSE_COMMENTS;
            }
            return screen == Screen.FEED && yaw > 0 ? Action.OPEN_COMMENTS : null;
        }
        return screen == Screen.FEED ? (pitch > 0 ? Action.NEXT_SHORT : Action.TOGGLE_LIKE) : null;
    }

    boolean isCalibrated() {
        return neutral != null;
    }

    private void interruptGesture() {
        calibrationStart = -1;
        armed = false;
    }

    private void calibrate(long timestampMs, Pose pose) {
        minimumPitch = Math.min(minimumPitch, pose.pitch());
        maximumPitch = Math.max(maximumPitch, pose.pitch());
        minimumYaw = Math.min(minimumYaw, pose.yaw());
        maximumYaw = Math.max(maximumYaw, pose.yaw());
        if (calibrationStart < 0 || maximumPitch - minimumPitch > CALIBRATION_RANGE
                || maximumYaw - minimumYaw > CALIBRATION_RANGE) {
            calibrationStart = timestampMs;
            minimumPitch = maximumPitch = pose.pitch();
            minimumYaw = maximumYaw = pose.yaw();
        }
        if (timestampMs - calibrationStart >= CALIBRATION_MS) {
            neutral = new Pose((minimumPitch + maximumPitch) / 2f, (minimumYaw + maximumYaw) / 2f);
            armed = true;
        }
    }
}
