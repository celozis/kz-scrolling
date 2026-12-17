package io.github.celozis.kzscrolling;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.Rect;
import android.view.View;

final class FacePreview extends View {
    private final Paint framePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint marks = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix = new Matrix();
    private final float[] corners = new float[6];
    private final float[] mapped = new float[6];
    private FacePipeline.Sample current;

    FacePreview(Context context) {
        super(context);
        setBackgroundColor(Color.rgb(18, 28, 34));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void show(FacePipeline.Sample sample) {
        current = sample;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (current == null || current.preview() == null || getWidth() == 0 || getHeight() == 0) return;
        Bitmap frame = current.preview();
        int w = frame.getWidth(), h = frame.getHeight(), rotation = current.rotation();
        corners[2] = w;
        corners[5] = h;
        for (int i = 0; i < corners.length; i += 2) {
            var p = PreviewCoordinates.map(corners[i], corners[i + 1], w, h, rotation, getWidth(), getHeight());
            mapped[i] = p.x();
            mapped[i + 1] = p.y();
        }
        matrix.reset();
        matrix.setPolyToPoly(corners, 0, mapped, 0, 3);
        canvas.drawBitmap(frame, matrix, framePaint);

        boolean swapped = rotation == 90 || rotation == 270;
        int uw = swapped ? h : w, uh = swapped ? w : h;
        Rect box = current.face();
        float dp = getResources().getDisplayMetrics().density;
        if (box != null) {
            var tl = PreviewCoordinates.upright(box.left, box.top, uw, uh, getWidth(), getHeight());
            var br = PreviewCoordinates.upright(box.right, box.bottom, uw, uh, getWidth(), getHeight());
            marks.setColor(Color.rgb(77, 238, 188));
            marks.setStyle(Paint.Style.STROKE);
            marks.setStrokeWidth(2.4f * dp);
            canvas.drawRoundRect(Math.min(tl.x(), br.x()), tl.y(), Math.max(tl.x(), br.x()), br.y(), 10 * dp, 10 * dp, marks);
        }
        for (PointF spot : current.points()) {
            var p = PreviewCoordinates.upright(spot.x, spot.y, uw, uh, getWidth(), getHeight());
            marks.setStyle(Paint.Style.FILL);
            marks.setColor(Color.rgb(8, 35, 31));
            canvas.drawCircle(p.x(), p.y(), 4.4f * dp, marks);
            marks.setColor(Color.rgb(77, 238, 188));
            canvas.drawCircle(p.x(), p.y(), 2.9f * dp, marks);
        }
    }
}
