package io.github.celozis.kzscrolling;

/** ML Kit reports landmarks in upright image coordinates, before any mirror. */
final class PreviewCoordinates {
    record Point(float x, float y) {}
    record Fit(float left, float top, float scale) {}
    static Fit fit(int uprightWidth, int uprightHeight, int viewWidth, int viewHeight) {
        float scale = Math.min((float) viewWidth / uprightWidth, (float) viewHeight / uprightHeight);
        return new Fit((viewWidth - uprightWidth * scale) / 2f, (viewHeight - uprightHeight * scale) / 2f, scale);
    }
    static Point upright(float x, float y, int width, int height, int viewWidth, int viewHeight) {
        Fit f = fit(width, height, viewWidth, viewHeight);
        return new Point(f.left() + (width - x) * f.scale(), f.top() + y * f.scale());
    }
    static Point map(float x, float y, int width, int height, int rotation, int viewWidth, int viewHeight) {
        return switch (rotation) {
            case 90 -> upright(height - y, x, height, width, viewWidth, viewHeight);
            case 180 -> upright(width - x, height - y, width, height, viewWidth, viewHeight);
            case 270 -> upright(y, width - x, height, width, viewWidth, viewHeight);
            default -> upright(x, y, width, height, viewWidth, viewHeight);
        };
    }
}
