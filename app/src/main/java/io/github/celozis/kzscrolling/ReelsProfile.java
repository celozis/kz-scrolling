package io.github.celozis.kzscrolling;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.Collections;
import java.util.List;

final class ReelsProfile implements FeedProfile {
    private static final String PACKAGE = "com.instagram.android";
    @Override public String packageName() { return PACKAGE; }

    // Unlike text queries, these resource IDs do not inspect captions, accounts or comments.
    // Reject duplicate non-identical targets instead of guessing between cards.
    @SuppressWarnings("deprecation")
    private static Rect bounds(AccessibilityNodeInfo root, String id) {
        Rect result = null;
        boolean ambiguous = false;
        for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByViewId(PACKAGE + ":id/" + id)) {
            try {
                Rect b = new Rect();
                node.getBoundsInScreen(b);
                if (node.isVisibleToUser() && !b.isEmpty()) {
                    ambiguous |= result != null && !result.equals(b);
                    result = b;
                }
            } finally { node.recycle(); }
        }
        return ambiguous ? null : result;
    }

    @SuppressWarnings("deprecation")
    private static boolean visible(AccessibilityNodeInfo root, String id) {
        boolean any = false;
        for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByViewId(PACKAGE + ":id/" + id)) {
            try { any |= node.isVisibleToUser(); } finally { node.recycle(); }
        }
        return any;
    }

    @Override public Screen screen(AccessibilityNodeInfo root) {
        Rect viewer = bounds(root, "clips_viewer_view_pager");
        Rect container = bounds(root, "clips_viewer_container");
        if (viewer == null || container == null || !viewer.intersect(container) || viewer.height() <= viewer.width()) {
            return Screen.OTHER;
        }
        Rect share = bounds(root, "direct_private_share_container_view");
        if (share != null && visible(root, "direct_external_share_container_view")) {
            return new Screen(ControlSession.Screen.SHARE, new Layout(PACKAGE, root.getWindowId(), share));
        }
        // Instagram leaves the feed nodes visible behind a bottom sheet.
        if (visible(root, "bottom_sheet_content_container") || visible(root, "layout_container_bottom_sheet")
                || visible(root, "bottom_sheet_container") || visible(root, "direct_private_share_container_view")
                || visible(root, "direct_external_share_container_view")) {
            Rect list = bounds(root, "comment_overswipe_dismiss_container");
            Rect sheet = bounds(root, "bottom_sheet_container_view");
            if (list != null && sheet != null && list.intersect(sheet)) {
                return new Screen(ControlSession.Screen.COMMENTS, new Layout(PACKAGE, root.getWindowId(), list));
            }
            return Screen.OTHER;
        }
        if (bounds(root, "clips_ufi_component") == null || bounds(root, "clips_video_container") == null) return Screen.OTHER;
        return new Screen(ControlSession.Screen.FEED, new Layout(PACKAGE, root.getWindowId(), viewer));
    }

    @Override public List<Rect> buttonRegions(AccessibilityNodeInfo root, Rect viewport, ControlSession.Action action) {
        String id = switch (action) {
            case TOGGLE_LIKE -> "like_button";
            case OPEN_COMMENTS -> "comment_button";
            default -> null;
        };
        Rect rail = bounds(root, "clips_ufi_component");
        Rect button = id == null ? null : bounds(root, id);
        if (rail == null || button == null || !rail.contains(button) || !viewport.contains(button)) {
            return Collections.emptyList();
        }
        return Collections.singletonList(button);
    }

    @Override public boolean closeComments(AccessibilityNodeInfo root) {
        // Service performs a fresh screen check before its narrowly scoped Back fallback.
        return false;
    }

    @Override @SuppressWarnings("deprecation")
    public boolean activateFeedControl(AccessibilityNodeInfo root, ControlSession.Action action) {
        // A repost count with an anonymous neighbour is not a verified repost target.
        Screen observed = screen(root);
        if (action != ControlSession.Action.OPEN_SHARE || observed.kind() != ControlSession.Screen.FEED) return false;
        Rect rail = bounds(root, "clips_ufi_component");
        if (rail == null) return false;
        List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(PACKAGE + ":id/direct_share_button");
        try {
            AccessibilityNodeInfo target = null;
            for (AccessibilityNodeInfo node : nodes) {
                Rect b = new Rect();
                node.getBoundsInScreen(b);
                if (!node.isVisibleToUser() || !node.isEnabled() || !node.isClickable() || b.isEmpty() || !rail.contains(b)
                        || !observed.layout().viewport().contains(b)) continue;
                if (target != null) return false;
                target = node;
            }
            return target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        } finally { for (AccessibilityNodeInfo node : nodes) node.recycle(); }
    }

    @Override public boolean usesRedInk(ControlSession.Action action) {
        return action == ControlSession.Action.TOGGLE_LIKE;
    }

    @Override public int[] buttonTemplates(ControlSession.Action action) {
        return switch (action) {
            case TOGGLE_LIKE -> new int[]{R.drawable.reels_heart_outline, R.drawable.reels_heart_filled};
            case OPEN_COMMENTS -> new int[]{R.drawable.reels_comment};
            default -> throw new IllegalArgumentException("No visual target: " + action);
        };
    }
}
