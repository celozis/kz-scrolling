package io.github.celozis.kzscrolling;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import androidx.core.content.res.ResourcesCompat;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class ButtonTemplateMatcher {
    private static final int GRID = 28;
    private static final int GLYPH = 24;
    private static final int BORDER = (GRID - GLYPH) / 2;
    private static final float MIN_INK = 0.60f;
    private static final float MIN_CONTRAST = 0.27f;
    private static final float MIN_SCORE_LEAD = 0.06f;
    private static final int[] ICON_SIZES_DP = {24, 28, 32, 22, 26, 30, 36};

    record Match(int x, int y, int size, float confidence) {}

    private record Template(int[] ink, int[] background, int[] innerBackground) {}

    private final Context context;
    private final Map<Integer, Template> templates = new HashMap<>();

    ButtonTemplateMatcher(Context context) {
        this.context = context;
    }

    Match find(Bitmap image, List<Rect> regions, int[] drawableIds, Match previous, boolean redInk) {
        Template[] masks = new Template[drawableIds.length];
        for (int i = 0; i < drawableIds.length; i++) {
            masks[i] = templates.computeIfAbsent(drawableIds[i], this::loadTemplate);
        }
        if (regions.size() == 1) {
            return findInRegion(image, regions.get(0), masks, previous, redInk);
        }
        Match best = null;
        float second = 0;
        for (Rect region : regions) {
            Match match = findInRegion(image, region, masks, null, redInk);
            if (match == null) {
                continue;
            }
            if (best == null || match.confidence() > best.confidence()) {
                second = best == null ? 0 : best.confidence();
                best = match;
            } else {
                second = Math.max(second, match.confidence());
            }
        }
        return best != null && best.confidence() - second >= MIN_SCORE_LEAD ? best : null;
    }

    private Match findInRegion(Bitmap image, Rect bounds, Template[] masks, Match previous, boolean redInk) {
        Rect crop = new Rect(bounds);
        if (!crop.intersect(0, 0, image.getWidth(), image.getHeight())) {
            return null;
        }
        float density = context.getResources().getDisplayMetrics().density;
        int width = crop.width();
        int[] pixels = new int[width * crop.height()];
        image.getPixels(pixels, 0, width, crop.left, crop.top, width, crop.height());
        float[] whiteness = new float[pixels.length];
        for (int i = 0; i < pixels.length; i++) {
            int pixel = pixels[i];
            int minimum = Math.min((pixel >> 16) & 255, Math.min((pixel >> 8) & 255, pixel & 255));
            float light = Math.max(0, minimum - 155) / 100f;
            // Some supported like controls use a red filled heart. Only their profile's
            // verified like-button region opts in; other icons keep neutral-white matching.
            int red = (pixel >> 16) & 255, green = (pixel >> 8) & 255, blue = pixel & 255;
            float saturatedRed = redInk && red >= 170 ? Math.max(0, (red - Math.max(green, blue) - 60) / 120f) : 0f;
            whiteness[i] = Math.max(light, Math.min(1f, saturatedRed));
        }
        if (previous != null && crop.height() <= 2 * crop.width()
                && score(whiteness, crop, masks, previous.x(), previous.y(), previous.size()) >= MIN_CONTRAST) {
            return previous;
        }

        Match best = null;
        float bestScore = MIN_CONTRAST;
        int step = Math.max(1, Math.round(density));
        int columns = (crop.width() + step - 1) / step;
        int rows = (crop.height() + step - 1) / step;
        float[] scores = new float[columns * rows];
        for (int sizeDp : ICON_SIZES_DP) {
            int size = Math.round(density * sizeDp * GRID / GLYPH);
            int half = size / 2;
            for (int y = crop.top + align(half, step); y <= crop.bottom - (size - half); y += step) {
                for (int x = crop.left + align(half, step); x <= crop.right - (size - half); x += step) {
                    float score = score(whiteness, crop, masks, x, y, size);
                    int index = (y - crop.top) / step * columns + (x - crop.left) / step;
                    scores[index] = Math.max(scores[index], score);
                    if (score > bestScore) {
                        bestScore = score;
                        best = new Match(x, y, size, score);
                    }
                }
            }
        }
        if (best == null) {
            return null;
        }
        // A second plausible icon elsewhere in the search area makes the coordinates unreliable.
        for (int i = 0; i < scores.length; i++) {
            if (scores[i] >= bestScore - MIN_SCORE_LEAD
                    && Math.max(Math.abs(crop.left + i % columns * step - best.x()),
                            Math.abs(crop.top + i / columns * step - best.y())) >= best.size() / 2) {
                return null;
            }
        }
        return best;
    }

    private static int align(int value, int step) {
        return ((value + step - 1) / step) * step;
    }

    private Template loadTemplate(int drawableId) {
        Bitmap mask = Bitmap.createBitmap(GRID, GRID, Bitmap.Config.ARGB_8888);
        Drawable drawable = ResourcesCompat.getDrawable(context.getResources(), drawableId, context.getTheme());
        drawable.setBounds(BORDER, BORDER, GRID - BORDER, GRID - BORDER);
        drawable.draw(new Canvas(mask));
        int[] pixels = new int[GRID * GRID];
        mask.getPixels(pixels, 0, GRID, 0, 0, GRID, GRID);
        mask.recycle();

        int[] ink = new int[pixels.length];
        int[] background = new int[pixels.length];
        int[] innerBackground = new int[pixels.length];
        int inkCount = 0;
        int backgroundCount = 0;
        int innerBackgroundCount = 0;
        int left = GRID;
        int top = GRID;
        int right = 0;
        int bottom = 0;
        for (int i = 0; i < pixels.length; i++) {
            int alpha = pixels[i] >>> 24;
            if (alpha >= 192) {
                ink[inkCount++] = i;
                left = Math.min(left, i % GRID);
                top = Math.min(top, i / GRID);
                right = Math.max(right, i % GRID);
                bottom = Math.max(bottom, i / GRID);
            } else if (alpha <= 16) {
                background[backgroundCount++] = i;
            }
        }
        for (int i = 0; i < backgroundCount; i++) {
            int sample = background[i];
            int x = sample % GRID;
            int y = sample / GRID;
            if (x >= left && x <= right && y >= top && y <= bottom) {
                innerBackground[innerBackgroundCount++] = sample;
            }
        }
        return new Template(Arrays.copyOf(ink, inkCount), Arrays.copyOf(background, backgroundCount),
                Arrays.copyOf(innerBackground, innerBackgroundCount));
    }

    private static float score(float[] image, Rect crop, Template[] templates, int x, int y, int size) {
        int left = x - size / 2 - crop.left;
        int top = y - size / 2 - crop.top;
        int width = crop.width();
        if (left < 0 || top < 0 || left + size > width || top + size > crop.height()) {
            return 0;
        }
        float best = 0;
        for (Template template : templates) {
            float ink = mean(image, width, left, top, size, template.ink());
            if (ink >= MIN_INK) {
                float background = mean(image, width, left, top, size, template.background());
                float innerBackground = mean(image, width, left, top, size, template.innerBackground());
                best = Math.max(best, Math.min(ink - background, ink - innerBackground));
            }
        }
        return best;
    }

    private static float mean(float[] image, int width, int left, int top, int size, int[] samples) {
        float sum = 0;
        for (int sample : samples) {
            int x = left + (2 * (sample % GRID) + 1) * size / (2 * GRID);
            int y = top + (2 * (sample / GRID) + 1) * size / (2 * GRID);
            sum += image[y * width + x];
        }
        return sum / samples.length;
    }
}
