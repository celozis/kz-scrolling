package io.github.celozis.kzscrolling;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.List;

interface FeedProfile {
    record Layout(int windowId, Rect viewport) {}

    record Screen(ControlSession.Screen kind, Layout layout) {
        static final Screen OTHER = new Screen(ControlSession.Screen.OTHER, null);
    }

    String packageName();

    Screen screen(AccessibilityNodeInfo root);

    List<Rect> buttonRegions(AccessibilityNodeInfo root, Rect viewport, ControlSession.Action action);

    boolean closeComments(AccessibilityNodeInfo root);

    int[] buttonTemplates(ControlSession.Action action);
}
