package io.github.celozis.kzscrolling;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.Collections;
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
        Rect comments = visibleBounds(root, "reel_comments_panel");
        if (comments != null) return new Screen(ControlSession.Screen.COMMENTS, new Layout(PACKAGE, root.getWindowId(), comments));
        Screen panel = panelScreen(root);
        if (panel != null) return panel;
        Rect player = visibleBounds(root, "reel_recycler");
        if (player == null || !feed.intersect(player) || feed.height() <= feed.width()) {
            return Screen.OTHER;
        }
        return new Screen(ControlSession.Screen.FEED, new Layout(PACKAGE, root.getWindowId(), feed));
    }

    @Override
    public List<Rect> buttonRegions(AccessibilityNodeInfo root, Rect viewport, ControlSession.Action action) {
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
        if (bounds != null && bounds.intersect(viewport)) {
            return Collections.singletonList(bounds);
        }
        List<Rect> regions = footerButtonRegions(root, viewport);
        if (!regions.isEmpty()) {
            return regions;
        }
        // The player can draw its action rail without exposing any of its nodes to the service.
        // Search the lower right of the already verified Shorts viewport and require a unique icon.
        return Collections.singletonList(new Rect(
                viewport.right - viewport.width() / 5,
                viewport.top + viewport.height() * 2 / 5,
                viewport.right,
                viewport.bottom));
    }

    @SuppressWarnings("deprecation") // recycle() is still used on Android versions before API 33.
    private static List<Rect> footerButtonRegions(AccessibilityNodeInfo root, Rect viewport) {
        List<Rect> regions = new ArrayList<>();
        Rect rail = new Rect();
        for (AccessibilityNodeInfo footer : root.findAccessibilityNodeInfosByViewId(
                PACKAGE + ":id/reel_player_footer_container")) {
            if (footer.isVisibleToUser()) {
                collectFooterButtons(footer, viewport, regions, rail);
            }
            footer.recycle();
        }
        if (regions.isEmpty() && !rail.isEmpty()) {
            regions.add(rail);
        }
        return regions;
    }

    @SuppressWarnings("deprecation") // recycle() is still used on Android versions before API 33.
    private static void collectFooterButtons(
            AccessibilityNodeInfo node, Rect viewport, List<Rect> regions, Rect rail) {
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        if (!node.isVisibleToUser() || !bounds.intersect(viewport)) {
            return;
        }
        if (bounds.left >= viewport.left + viewport.width() * 0.75f) {
            if (node.isClickable() && bounds.height() >= bounds.width() / 2
                    && bounds.height() <= bounds.width() * 2) {
                // The icon occupies the top of each slot. The count or label sits below it.
                bounds.bottom = bounds.top + bounds.height() * 2 / 3;
                if (!regions.contains(bounds)) {
                    regions.add(bounds);
                }
                return;
            }
            // Some Shorts expose one anonymous node for the visible action rail.
            if (bounds.height() > bounds.width() * 2 && bounds.height() > rail.height()) {
                rail.set(bounds);
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                collectFooterButtons(child, viewport, regions, rail);
                child.recycle();
            }
        }
    }

    @SuppressWarnings("deprecation") // recycle() is still used on Android versions before API 33.
    private static Screen panelScreen(AccessibilityNodeInfo root) {
        Screen screen = null;
        for (String id : new String[] {"engagement_panel_wrapper", "app_engagement_panel_wrapper",
                "bottom_sheet", "design_bottom_sheet"}) {
            for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByViewId(PACKAGE + ":id/" + id)) {
                if (node.isVisibleToUser()) {
                    if (hasCommentsHeader(node)) {
                        Rect panel = new Rect();
                        node.getBoundsInScreen(panel);
                        if (!panel.isEmpty()) screen = new Screen(ControlSession.Screen.COMMENTS,
                                new Layout(PACKAGE, root.getWindowId(), panel));
                    } else if (screen == null) {
                        screen = Screen.OTHER;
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
            case TOGGLE_LIKE -> new int[] {R.drawable.shorts_heart_outline, R.drawable.shorts_heart_filled,
                    R.drawable.shorts_like_outline, R.drawable.shorts_like_filled};
            case OPEN_COMMENTS -> new int[] {R.drawable.shorts_comments};
            default -> throw new IllegalArgumentException("Action has no button template: " + action);
        };
    }

    @SuppressWarnings("deprecation") // recycle() is still used on Android versions before API 33.
    private static boolean hasCommentsHeader(AccessibilityNodeInfo panel) {
        if (visibleBounds(panel, "sort_menu_anchor") != null) {
            return true;
        }
        for (String title : new String[] {"Comments", "Комментарии"}) {
            List<AccessibilityNodeInfo> nodes = panel.findAccessibilityNodeInfosByText(title);
            boolean found = false;
            for (AccessibilityNodeInfo node : nodes) {
                CharSequence description = node.getContentDescription();
                found |= node.isVisibleToUser() && (title.contentEquals(
                        node.getText() == null ? "" : node.getText())
                        || (description != null && description.toString().startsWith(title + ". ")));
                node.recycle();
            }
            if (found) {
                return true;
            }
        }
        return false;
    }

    @Override
    @SuppressWarnings("deprecation") // recycle() is still used on Android versions before API 33.
    public boolean closeComments(AccessibilityNodeInfo root) {
        if (screen(root).kind() != ControlSession.Screen.COMMENTS) {
            return false;
        }
        boolean clicked = false;
        for (AccessibilityNodeInfo header : root.findAccessibilityNodeInfosByViewId(PACKAGE + ":id/header_container")) {
            for (AccessibilityNodeInfo button : header.findAccessibilityNodeInfosByViewId(PACKAGE + ":id/close_button")) {
                if (!clicked && button.isVisibleToUser() && button.isClickable()) {
                    clicked = button.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                }
                button.recycle();
            }
            header.recycle();
        }
        return clicked;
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
