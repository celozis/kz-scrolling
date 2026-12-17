package io.github.celozis.kzscrolling;

final class ControlSession {
    private static final long CALIBRATION_MS = 1000;
    private static final long MAX_SAMPLE_GAP_MS = 350;
    private static final float CALIBRATION_RANGE = 6f;
    private static final float NEUTRAL_RANGE = 6f;
    private static final float GESTURE_THRESHOLD = 17f;
    private static final long SEED_ADJUST_MS = 1400;
    private static final float SEED_STABILITY = 2f;
    private static final float SEED_SAFETY_MARGIN = .75f;
    private static final float SOFT_LIKE_PITCH_LEAD = 3f;
    private static final long SOFT_LIKE_CONFIRM_MS = 60;
    private static final long SOFT_LIKE_MAX_MS = 220;

    private static final float COMMENT_STOP_DEGREES = 3f;
    private static final float COMMENT_FULL_SPEED_DEGREES = 19f;

    enum Screen { FEED, COMMENTS, SHARE, OTHER }
    enum Stage { NO_SCREEN, NO_POSE, CALIBRATING, READY, RECENTER, HOLD, WRONG_DIRECTION, WRONG_SCREEN, SCROLL, TRIGGER }
    record Candidate(Action action, float angle, float threshold) {}
    enum NeutralSource { AUTOMATIC, PREVIEW_PENDING, PREVIEW, ADJUSTED }
    enum Action { NEXT_SHORT, TOGGLE_LIKE, OPEN_COMMENTS, CLOSE_COMMENTS, OPEN_SHARE, REPOST }

    // Both angles follow the user: positive pitch raises the chin, positive yaw turns right.
    record Pose(float pitch, float yaw, float leftOpen, float rightOpen) {
        Pose(float pitch, float yaw) { this(pitch, yaw, Float.NaN, Float.NaN); }
        boolean isValid() {
            return Float.isFinite(pitch) && Float.isFinite(yaw);
        }
    }

    private final GestureMap gestures;
    private final WinkGate wink = new WinkGate();
    ControlSession() { this(GestureMap.defaults()); }
    ControlSession(GestureMap gestures) { this(gestures, GestureThresholds.defaults()); }
    ControlSession(GestureMap gestures, GestureThresholds thresholds) {
        this.gestures = gestures;
        this.thresholds = thresholds;
    }

    private GestureThresholds thresholds;
    private Stage stage = Stage.NO_POSE;
    private Candidate candidate;
    private int calibrationPercent;
    private NeutralSource neutralSource = NeutralSource.AUTOMATIC;
    private Pose seedDriftAnchor;
    private long seedDriftAt;

    Pose neutralPose() { return neutral; }
    NeutralSource neutralSource() { return neutralSource; }
    Stage stage() { return stage; }
    Candidate candidate() { return candidate; }
    int calibrationPercent() { return calibrationPercent; }
    float winkClosureAtTrigger() { return wink.completedClosed(); }

    float effectiveAngle(Action action) {
        GestureMap.Move bound = gestures.move(action);
        if (action == Action.TOGGLE_LIKE && (bound == GestureMap.Move.LEFT || bound == GestureMap.Move.RIGHT))
            return Math.max(GESTURE_THRESHOLD, thresholds.like());
        return thresholds.angle(action);
    }

    void useThresholds(GestureThresholds updated) {
        if (!thresholds.equals(updated)) {
            thresholds = updated;
            changeSource();
        }
    }

    void resetNeutral() {
        neutral = null;
        neutralSource = NeutralSource.AUTOMATIC;
        changeSource();
    }

    void useNeutral(Pose calibration) {
        if (calibration == null || !calibration.isValid()) return;
        neutral = new Pose(calibration.pitch(), calibration.yaw());
        neutralSource = NeutralSource.PREVIEW_PENDING;
        changeSource();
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
    private boolean tiltArmed;
    private float velocity;
    private int scrollDirection;
    private long softLikeSince = -1;

    // Positive speed moves farther down the list.
    float commentVelocity() { return velocity; }

    Action observe(long timestampMs, Screen screen, Pose pose) {
        velocity = 0f;
        candidate = null;
        if (screen != previousScreen
                || (previousObservation >= 0 && timestampMs - previousObservation > MAX_SAMPLE_GAP_MS)) {
            interruptGesture();
        }
        previousScreen = screen;
        previousObservation = timestampMs;
        if (screen == Screen.OTHER || pose == null || !pose.isValid()) {
            interruptGesture();
            stage = screen == Screen.OTHER ? Stage.NO_SCREEN : Stage.NO_POSE;
            return null;
        }
        if (neutral == null) {
            calibrate(timestampMs, pose);
            stage = neutral == null ? Stage.CALIBRATING : Stage.READY;
            return null;
        }

        float pitch = pose.pitch() - neutral.pitch();
        float yaw = pose.yaw() - neutral.yaw();
        float movement = Math.max(Math.abs(pitch), Math.abs(yaw));
        if (neutralSource == NeutralSource.PREVIEW_PENDING) {
            if (movement <= NEUTRAL_RANGE) {
                neutralSource = NeutralSource.PREVIEW;
                seedDriftAnchor = null;
            } else {
                considerStableOffset(timestampMs, screen, pose, movement);
                return null;
            }
        }
        if (movement <= NEUTRAL_RANGE) armed = true;
        if (screen == Screen.COMMENTS && Math.abs(pitch) <= COMMENT_STOP_DEGREES
                && Math.abs(yaw) <= NEUTRAL_RANGE) tiltArmed = true;
        if (screen == Screen.FEED && movement <= NEUTRAL_RANGE) {
            Action eye = wink.observe(timestampMs, pose.leftOpen(), pose.rightOpen(), thresholds.leftEye() / 100f, thresholds.rightEye() / 100f);
            if (eye != null) {
                armed = false;
                softLikeSince = -1;
                stage = Stage.TRIGGER;
                return eye;
            }
        } else {
            wink.reset();
        }
        float vertical = Math.abs(pitch);
        float lateral = Math.abs(yaw);
        if (screen == Screen.COMMENTS && updateCommentSpeed(pitch, vertical, lateral)) {
            stage = Stage.SCROLL;
            return null;
        }

        boolean verticalDominant = vertical >= lateral;
        GestureMap.Move move = verticalDominant
                ? (pitch > 0 ? GestureMap.Move.UP : GestureMap.Move.DOWN)
                : (yaw > 0 ? GestureMap.Move.RIGHT : GestureMap.Move.LEFT);
        Action action = gestures.action(move);
        boolean verticalLike = screen == Screen.FEED && action == Action.TOGGLE_LIKE && verticalDominant;
        float threshold = effectiveAngle(action);
        if (movement > NEUTRAL_RANGE) candidate = new Candidate(action, movement, threshold);
        boolean modestLike = verticalLike && movement >= threshold && movement < GESTURE_THRESHOLD;
        boolean softLike = armed && modestLike && vertical - lateral >= SOFT_LIKE_PITCH_LEAD;
        boolean confirmed = softLike && confirmSoftLike(timestampMs);
        if (!softLike) softLikeSince = -1;
        if (!armed) {
            stage = Stage.RECENTER;
            return null;
        }
        if ((action == Action.CLOSE_COMMENTS) != (screen == Screen.COMMENTS || screen == Screen.SHARE)) {
            stage = movement >= threshold ? Stage.WRONG_SCREEN : waitingStage(screen, pitch);
            if (movement >= threshold && !modestLike) armed = false;
            return null;
        }
        if (movement < threshold || (modestLike && !confirmed)) {
            stage = modestLike ? (softLike ? Stage.HOLD : Stage.WRONG_DIRECTION) : waitingStage(screen, pitch);
            return null;
        }
        armed = false;
        softLikeSince = -1;
        if (action == Action.CLOSE_COMMENTS) {
            tiltArmed = false;
            scrollDirection = 0;
        }
        stage = Stage.TRIGGER;
        return action;
    }

    private void considerStableOffset(long time, Screen screen, Pose pose, float movement) {
        stage = Stage.RECENTER;
        // Rebaseline only inside a band smaller than every discrete trigger:
        // neither a held command nor returning to the old neutral can become an action.
        float safetyLimit = Math.min(Math.min(thresholds.next(), thresholds.like()),
                Math.min(thresholds.open(), thresholds.close())) - SEED_SAFETY_MARGIN;
        if (screen != Screen.FEED || movement > safetyLimit) {
            seedDriftAnchor = null;
            return;
        }
        if (seedDriftAnchor == null || Math.abs(pose.pitch() - seedDriftAnchor.pitch()) > SEED_STABILITY
                || Math.abs(pose.yaw() - seedDriftAnchor.yaw()) > SEED_STABILITY) {
            seedDriftAt = time;
            seedDriftAnchor = pose;
        } else if (time - seedDriftAt >= SEED_ADJUST_MS) {
            neutral = new Pose((pose.pitch() + seedDriftAnchor.pitch()) / 2f,
                    (pose.yaw() + seedDriftAnchor.yaw()) / 2f);
            neutralSource = NeutralSource.ADJUSTED;
            interruptGesture();
        }
    }

    private Stage waitingStage(Screen screen, float pitch) {
        return screen == Screen.COMMENTS && !tiltArmed && Math.abs(pitch) > COMMENT_STOP_DEGREES
                ? Stage.RECENTER : Stage.READY;
    }

    private boolean confirmSoftLike(long time) {
        if (softLikeSince < 0 || time - softLikeSince > SOFT_LIKE_MAX_MS) softLikeSince = time;
        return time - softLikeSince >= SOFT_LIKE_CONFIRM_MS;
    }

    private boolean updateCommentSpeed(float pitch, float vertical, float lateral) {
        int direction = pitch < 0 ? 1 : -1;
        // Separate start/stop thresholds prevent low-speed on/off flutter.
        boolean continuing = scrollDirection == direction;
        if (!tiltArmed || lateral >= vertical || lateral >= GESTURE_THRESHOLD
                || vertical <= COMMENT_STOP_DEGREES
                || (!continuing && vertical < thresholds.commentStart())) {
            scrollDirection = 0;
            return false;
        }
        scrollDirection = direction;
        velocity = direction * Math.min(1f, (vertical - COMMENT_STOP_DEGREES)
                / (COMMENT_FULL_SPEED_DEGREES - COMMENT_STOP_DEGREES));
        return true;
    }

    void changeSource() {
        interruptGesture();
        velocity = 0;
        previousScreen = Screen.OTHER;
        candidate = null;
        stage = Stage.NO_POSE;
    }

    boolean isCalibrated() {
        return neutral != null;
    }

    private void interruptGesture() {
        calibrationStart = -1;
        calibrationPercent = 0;
        seedDriftAnchor = null;
        armed = false;
        tiltArmed = false;
        scrollDirection = 0;
        softLikeSince = -1;
        wink.reset();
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
        calibrationPercent = (int) Math.min(100, 100 * (timestampMs - calibrationStart) / CALIBRATION_MS);
        if (timestampMs - calibrationStart >= CALIBRATION_MS) {
            neutral = new Pose((minimumPitch + maximumPitch) / 2f, (minimumYaw + maximumYaw) / 2f);
            armed = true;
        }
    }
}
