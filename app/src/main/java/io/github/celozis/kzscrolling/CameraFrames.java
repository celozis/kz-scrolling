package io.github.celozis.kzscrolling;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.view.Display;
import android.view.Surface;
import androidx.camera.core.ImageAnalysis;

final class CameraFrames {
    static int rotation(Context context) {
        DisplayManager displays = context.getSystemService(DisplayManager.class);
        Display screen = displays == null ? null : displays.getDisplay(Display.DEFAULT_DISPLAY);
        return screen == null ? Surface.ROTATION_0 : screen.getRotation();
    }

    static ImageAnalysis analysis(int rotation) {
        return new ImageAnalysis.Builder().setTargetRotation(rotation)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build();
    }
}
