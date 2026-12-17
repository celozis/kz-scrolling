package io.github.celozis.kzscrolling;

/** One use, in-process only. No images, landmarks or eye data are kept. */
final class NeutralHandoff {
    static final NeutralHandoff SHARED = new NeutralHandoff();
    static final long MAX_AGE_MS = 120_000;
    private record Seed(ControlSession.Pose angles, int rotation, long capturedAt) {}
    private Seed offered;

    synchronized void remember(ControlSession.Pose neutral, int rotation, long now) {
        offered = neutral == null || !neutral.isValid() ? null
                : new Seed(new ControlSession.Pose(neutral.pitch(), neutral.yaw()), rotation, now);
    }

    synchronized ControlSession.Pose take(int rotation, long now) {
        Seed seed = offered;
        offered = null;
        if (seed == null || seed.rotation() != rotation || now < seed.capturedAt()
                || now - seed.capturedAt() > MAX_AGE_MS) return null;
        return seed.angles();
    }

    synchronized void clear() { offered = null; }
}
