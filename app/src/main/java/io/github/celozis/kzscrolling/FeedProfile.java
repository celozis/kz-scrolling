package io.github.celozis.kzscrolling;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;

interface FeedProfile {
    String packageName();

    // A nonempty viewport is both a screen match and a safe area for the feed swipe.
    Rect viewport(AccessibilityNodeInfo root);
}
