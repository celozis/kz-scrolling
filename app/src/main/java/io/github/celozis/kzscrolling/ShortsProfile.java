package io.github.celozis.kzscrolling;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.List;
import java.util.regex.Pattern;

final class ShortsProfile implements FeedProfile {
    private static final String PACKAGE = "com.google.android.youtube";
    private static final Pattern LIKE_LABEL = Pattern.compile(
            "(?:like(?: button| this video)?|unlike(?: this video)?|undo like(?: button)?"
            + "|нравится|кнопка[ «„]нравится[»“]?|(?:убрать|снять|отменить) отметку[ «„]нравится[»“]?)"
            + "(?:$|[.,:!\\s].*)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern COMMENTS_LABEL = Pattern.compile(
            "(?:comments?|open comments?|show comments?|комментарии|комментарий"
            + "|открыть комментарии|показать комментарии)(?:$|[.,:!\\s].*)"
            + "|[\\d\\s.,]+(?: comments?| комментари(?:й|я|ев))",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    @Override
    public String packageName() {
        return PACKAGE;
    }

    @Override
    public Screen screen(AccessibilityNodeInfo root) {
        Rect feed = visibleBounds(root, "reel_watch_fragment_root");
        if (feed == null) {
            return Screen.OTHER;
        }
        if (visibleBounds(root, "reel_comments_panel") != null) {
            return new Screen(ControlSession.Screen.COMMENTS, null);
        }
        ControlSession.Screen panel = panelScreen(root);
        if (panel != null) {
            return new Screen(panel, null);
        }
        Rect player = visibleBounds(root, "reel_recycler");
        if (player == null || !feed.intersect(player) || feed.height() <= feed.width()) {
            return Screen.OTHER;
        }
        return new Screen(ControlSession.Screen.FEED, new Layout(root.getWindowId(), feed));
    }

    @Override
    public Rect buttonBounds(AccessibilityNodeInfo root, Rect viewport, ControlSession.Action action) {
        Rect bounds;
        if (action == ControlSession.Action.TOGGLE_LIKE) {
            bounds = visibleBounds(root, "reel_dyn_like", "reel_like_button");
            if (bounds == null) {
                bounds = labelledButton(root, viewport, LIKE_LABEL, "like", "нравится");
            }
        } else {
            bounds = visibleBounds(root, "reel_dyn_comment", "reel_comment_button");
            if (bounds == null) {
                bounds = labelledButton(root, viewport, COMMENTS_LABEL, "comment", "комментари");
            }
        }
        if (bounds == null) {
            // Some versions expose just the whole rail. Keep the visual search inside that rail.
            bounds = visibleBounds(root, "reel_video_interactions");
            if (bounds == null || bounds.width() > viewport.width() * 0.25f
                    || bounds.centerX() <= viewport.left + viewport.width() * 0.75f) {
                return null;
            }
        }
        return bounds.intersect(viewport) ? bounds : null;
    }

    @SuppressWarnings("deprecation") // recycle() is still used on Android versions before API 33.
    private static ControlSession.Screen panelScreen(AccessibilityNodeInfo root) {
        ControlSession.Screen screen = null;
        for (String id : new String[] {"engagement_panel_wrapper", "app_engagement_panel_wrapper",
                "bottom_sheet", "design_bottom_sheet"}) {
            for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByViewId(PACKAGE + ":id/" + id)) {
                if (node.isVisibleToUser()) {
                    if (hasCommentsHeader(node)) {
                        screen = ControlSession.Screen.COMMENTS;
                    } else if (screen == null) {
                        screen = ControlSession.Screen.OTHER;
                    }
                }
                node.recycle();
            }
        }
        return screen;
    }

    @SuppressWarnings("deprecation") // recycle() is still used on Android versions before API 33.
    private static Rect labelledButton(AccessibilityNodeInfo root, Rect feed, Pattern label, String... queries) {
        for (String query : queries) {
            Rect match = null;
            boolean ambiguous = false;
            for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText(query)) {
                CharSequence description = node.getContentDescription();
                if (description == null) {
                    description = node.getText();
                }
                if (node.isVisibleToUser() && node.isClickable()
                        && description != null && label.matcher(description.toString().trim()).matches()) {
                    Rect bounds = new Rect();
                    node.getBoundsInScreen(bounds);
                    if (bounds.intersect(feed) && bounds.left >= feed.left + feed.width() * 0.72f) {
                        ambiguous |= match != null && !match.equals(bounds);
                        match = bounds;
                    }
                }
                node.recycle();
            }
            if (ambiguous || match != null) {
                return ambiguous ? null : match;
            }
        }
        return null;
    }

    @Override
    public int[] buttonTemplates(ControlSession.Action action) {
        return switch (action) {
            case TOGGLE_LIKE -> new int[] {R.drawable.shorts_like_outline, R.drawable.shorts_like_filled};
            case OPEN_COMMENTS -> new int[] {R.drawable.shorts_comments};
            default -> throw new IllegalArgumentException("Action has no button template: " + action);
        };
    }

    @SuppressWarnings("deprecation") // recycle() is still used on Android versions before API 33.
    private static boolean hasCommentsHeader(AccessibilityNodeInfo panel) {
        for (String title : new String[] {"Comments", "Комментарии"}) {
            List<AccessibilityNodeInfo> nodes = panel.findAccessibilityNodeInfosByText(title);
            boolean found = false;
            for (AccessibilityNodeInfo node : nodes) {
                found |= node.isVisibleToUser() && title.contentEquals(
                        node.getText() == null ? "" : node.getText());
                node.recycle();
            }
            if (found) {
                return true;
            }
        }
        return false;
    }

    private static Rect visibleBounds(AccessibilityNodeInfo root, String first, String second) {
        Rect bounds = visibleBounds(root, first);
        return bounds != null ? bounds : visibleBounds(root, second);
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
