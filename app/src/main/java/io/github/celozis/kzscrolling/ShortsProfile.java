package io.github.celozis.kzscrolling;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.List;

final class ShortsProfile implements FeedProfile {
    private static final String PACKAGE = "com.google.android.youtube";

    @Override
    public String packageName() {
        return PACKAGE;
    }

    @Override
    public Rect viewport(AccessibilityNodeInfo root) {
        Rect feed = visibleBounds(root, "reel_watch_fragment_root");
        Rect player = visibleBounds(root, "reel_recycler");
        if (feed == null || player == null || !feed.intersect(player)) {
            return null;
        }
        // Some sheets are drawn over the Shorts fragment in the same window.
        if (visibleBounds(root, "engagement_panel_wrapper") != null
                || visibleBounds(root, "reel_comments_panel") != null
                || visibleBounds(root, "bottom_sheet") != null) {
            return null;
        }
        return feed.height() > feed.width() ? feed : null;
    }

    @SuppressWarnings("deprecation") // recycle() is still used on Android versions before API 33.
    private static Rect visibleBounds(AccessibilityNodeInfo root, String id) {
        List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(PACKAGE + ":id/" + id);
        Rect result = null;
        for (AccessibilityNodeInfo node : nodes) {
            if (result == null && node.isVisibleToUser()) {
                Rect bounds = new Rect();
                node.getBoundsInScreen(bounds);
                if (!bounds.isEmpty()) {
                    result = bounds;
                }
            }
            node.recycle();
        }
        return result;
    }
}
