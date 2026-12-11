package io.github.celozis.kzscrolling;

final class ControlSession {
    private static final long CALIBRATION_MS = 1000;
    private static final long MAX_SAMPLE_GAP_MS = 350;
    private static final float CALIBRATION_RANGE = 6f;
    private static final float NEUTRAL_RANGE = 6f;
    private static final float CHIN_RAISE = 17f;

    private long calibrationStart = -1;
    private long previousObservation = -1;
    private float minimumPitch;
    private float maximumPitch;
    private Float neutralPitch;
    private boolean armed;

    boolean observe(long timestampMs, boolean inFeed, Float pitch) {
        if (previousObservation >= 0 && timestampMs - previousObservation > MAX_SAMPLE_GAP_MS) {
            interruptGesture();
        }
        previousObservation = timestampMs;
        if (!inFeed || pitch == null || !Float.isFinite(pitch)) {
            interruptGesture();
            return false;
        }
        if (neutralPitch == null) {
            calibrate(timestampMs, pitch);
            return false;
        }

        float offset = pitch - neutralPitch;
        if (Math.abs(offset) <= NEUTRAL_RANGE) {
            armed = true;
        } else if (armed && offset >= CHIN_RAISE) {
            armed = false;
            return true;
        }
        return false;
    }

    boolean isCalibrated() {
        return neutralPitch != null;
    }

    private void interruptGesture() {
        calibrationStart = -1;
        armed = false;
    }

    private void calibrate(long timestampMs, float pitch) {
        minimumPitch = Math.min(minimumPitch, pitch);
        maximumPitch = Math.max(maximumPitch, pitch);
        if (calibrationStart < 0 || maximumPitch - minimumPitch > CALIBRATION_RANGE) {
            calibrationStart = timestampMs;
            minimumPitch = pitch;
            maximumPitch = pitch;
        }
        if (timestampMs - calibrationStart >= CALIBRATION_MS) {
            neutralPitch = (minimumPitch + maximumPitch) / 2f;
            armed = true;
        }
    }
}
