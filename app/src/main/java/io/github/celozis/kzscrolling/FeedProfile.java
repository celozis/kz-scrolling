package io.github.celozis.kzscrolling;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.List;

interface FeedProfile {
    record Layout(String packageName, int windowId, Rect viewport) {}

    record Screen(ControlSession.Screen kind, Layout layout) {
        static final Screen OTHER = new Screen(ControlSession.Screen.OTHER, null);
    }

    String packageName();

    Screen screen(AccessibilityNodeInfo root);

    List<Rect> buttonRegions(AccessibilityNodeInfo root, Rect viewport, ControlSession.Action action);

    boolean closeComments(AccessibilityNodeInfo root);

    // No fallback coordinate and no global intent: only opt in on a verified app-specific control.
    default boolean activateFeedControl(AccessibilityNodeInfo root, ControlSession.Action action) { return false; }

    default boolean usesRedInk(ControlSession.Action action) { return false; }

    int[] buttonTemplates(ControlSession.Action action);
}
