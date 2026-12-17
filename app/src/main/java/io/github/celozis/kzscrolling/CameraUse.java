package io.github.celozis.kzscrolling;

/** Both camera consumers live in the same process. A stale owner can never release a later lease. */
final class CameraUse {
    static final CameraUse SHARED = new CameraUse();
    enum Mode { LIVE, PREVIEW }
    record Lease(Mode mode) {}
    private Lease active;
    synchronized Lease acquire(Mode mode) {
        if (active != null) return null;
        active = new Lease(mode);
        return active;
    }
    synchronized void release(Lease lease) {
        if (active == lease) active = null;
    }
}
