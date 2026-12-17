package io.github.celozis.kzscrolling;

/** A classified package, window and panel kind, independent of transient layout geometry. */
final class PresentationGate {
    record Key(ControlSession.Screen kind, String packageName, int windowId) {
        static final Key OTHER = new Key(ControlSession.Screen.OTHER, "", -1);
    }
    record Ticket(Key key, long version) {}
    private Key current = Key.OTHER;
    private long version;

    boolean update(Key observed) {
        if (current.equals(observed)) return false;
        current = observed;
        version++;
        return true;
    }

    void update(Key observed, ControlSession session) {
        if (update(observed) && session != null) session.changeSource();
    }

    void invalidate() {
        current = Key.OTHER;
        version++;
    }

    Ticket snapshot() { return new Ticket(current, version); }

    boolean isCurrent(Ticket ticket) {
        return ticket != null && ticket.version() == version && current.equals(ticket.key())
                && current.kind() != ControlSession.Screen.OTHER;
    }
}
