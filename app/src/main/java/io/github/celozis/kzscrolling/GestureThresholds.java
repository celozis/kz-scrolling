package io.github.celozis.kzscrolling;

record GestureThresholds(float next, float like, float open, float close,
                         float commentStart, float leftEye, float rightEye) {
    private static final float[] MIN = {10, 8, 10, 10, 3.5f, 10, 10};
    private static final float[] MAX = {35, 28, 35, 35, 14, 45, 45};
    static final int COUNT = MIN.length;

    static GestureThresholds defaults() { return new GestureThresholds(17, 11, 17, 17, 4.5f, 24, 24); }

    float angle(ControlSession.Action action) {
        return switch (action) {
            case NEXT_SHORT -> next;
            case TOGGLE_LIKE -> like;
            case OPEN_COMMENTS -> open;
            case CLOSE_COMMENTS -> close;
            default -> throw new IllegalArgumentException("Not a head angle");
        };
    }

    float[] values() { return new float[]{next, like, open, close, commentStart, leftEye, rightEye}; }

    static float min(int slot) { return MIN[slot]; }
    static float max(int slot) { return MAX[slot]; }

    GestureThresholds with(int slot, float value) {
        float[] v = values();
        if (Float.isFinite(value)) v[slot] = Math.max(MIN[slot], Math.min(MAX[slot], value));
        return new GestureThresholds(v[0], v[1], v[2], v[3], v[4], v[5], v[6]);
    }

    String encode() {
        String[] fields = new String[COUNT];
        float[] v = values();
        for (int i = 0; i < COUNT; i++) fields[i] = Float.toString(v[i]);
        return String.join(":", fields);
    }

    static GestureThresholds decode(String saved) {
        GestureThresholds result = defaults();
        String[] fields = saved == null ? new String[0] : saved.split(":", -1);
        if (fields.length != COUNT) return result;
        try {
            for (int i = 0; i < COUNT; i++) {
                float v = Float.parseFloat(fields[i]);
                if (!Float.isFinite(v)) return defaults();
                result = result.with(i, v);
            }
            return result;
        } catch (NumberFormatException invalid) { return defaults(); }
    }
}
