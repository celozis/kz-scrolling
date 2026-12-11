package io.github.celozis.kzscrolling;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;

interface FeedProfile {
    record Layout(int windowId, Rect viewport) {}

    record Screen(ControlSession.Screen kind, Layout layout) {
        static final Screen OTHER = new Screen(ControlSession.Screen.OTHER, null);
    }

    String packageName();

    Screen screen(AccessibilityNodeInfo root);

    Rect buttonBounds(AccessibilityNodeInfo root, Rect viewport, ControlSession.Action action);

    int[] buttonTemplates(ControlSession.Action action);
}
