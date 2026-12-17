package io.github.celozis.kzscrolling;

import java.util.Arrays;
import static io.github.celozis.kzscrolling.ControlSession.Action.*;

final class GestureMap {
    enum Move { UP, DOWN, RIGHT, LEFT }
    // Storage order remains stable even if new actions are added.
    static final java.util.List<ControlSession.Action> EDITABLE = java.util.Collections.unmodifiableList(
        Arrays.asList(NEXT_SHORT, TOGGLE_LIKE, OPEN_COMMENTS, CLOSE_COMMENTS));
    private final Move[] moves;
    private GestureMap(Move[] moves) { this.moves = moves; }
    static GestureMap defaults() { return new GestureMap(Move.values()); }
    Move move(ControlSession.Action action) { return moves[EDITABLE.indexOf(action)]; }
    ControlSession.Action action(Move move) {
        return EDITABLE.get(Arrays.asList(moves).indexOf(move));
    }
    private static boolean accepts(ControlSession.Action action, Move move) {
        return action != CLOSE_COMMENTS || move == Move.LEFT || move == Move.RIGHT;
    }
    boolean allowed(ControlSession.Action action, Move candidate) {
        return accepts(action, candidate) && accepts(action(candidate), move(action));
    }
    GestureMap swap(ControlSession.Action action, Move candidate) {
        if (!allowed(action, candidate)) throw new IllegalArgumentException("Invalid gesture exchange");
        Move[] copy = moves.clone();
        copy[EDITABLE.indexOf(action(candidate))] = move(action);
        copy[EDITABLE.indexOf(action)] = candidate;
        return new GestureMap(copy);
    }
    String encode() {
        return moves[0]+","+moves[1]+","+moves[2]+","+moves[3];
    }
    static GestureMap decode(String saved) {
        if (saved == null) return defaults();
        try {
            String[] fields = saved.split(",", -1);
            if (fields.length != EDITABLE.size()) return defaults();
            Move[] parsed = new Move[fields.length];
            java.util.EnumSet<Move> used = java.util.EnumSet.noneOf(Move.class);
            for (int i = 0; i < fields.length; i++) {
                parsed[i] = Move.valueOf(fields[i]);
                if (!used.add(parsed[i]) || !accepts(EDITABLE.get(i), parsed[i])) return defaults();
            }
            return new GestureMap(parsed);
        } catch (IllegalArgumentException invalid) { return defaults(); }
    }
}
