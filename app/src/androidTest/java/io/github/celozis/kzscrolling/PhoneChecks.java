package io.github.celozis.kzscrolling;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import org.junit.runner.JUnitCore;
import org.junit.runner.Result;
import org.junit.runner.notification.Failure;

/** Runs the same control observations on the target phone, without opening any social app. */
public final class PhoneChecks extends Instrumentation {
    private Bundle options;
    @Override public void onCreate(Bundle arguments) {
        options = arguments == null ? new Bundle() : arguments;
        super.onCreate(arguments);
        start();
    }
    @SuppressWarnings("deprecation")
    private void readOnlyProfileCheck(Bundle output) {
        FeedProfile profile = switch (options.getString("profile", "")) {
            case "shorts" -> new ShortsProfile();
            case "reels" -> new ReelsProfile();
            default -> throw new IllegalArgumentException("Expected shorts or reels");
        };
        android.app.UiAutomation ui = getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        android.accessibilityservice.AccessibilityServiceInfo info = ui.getServiceInfo();
        info.flags |= android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                | android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
        ui.setServiceInfo(info);
        android.view.accessibility.AccessibilityNodeInfo root = ui.getRootInActiveWindow();
        for (int i = 0; root == null && i < 12; i++) {
            android.os.SystemClock.sleep(150);
            root = ui.getRootInActiveWindow();
        }
        if (root == null) {
            // Some OEM builds do not populate getRootInActiveWindow immediately.
            // Never walk another app's nodes, read labels, or capture on this fallback.
            for (android.view.accessibility.AccessibilityWindowInfo window : ui.getWindows()) {
                try {
                    if (root == null && window.isActive()) {
                        android.view.accessibility.AccessibilityNodeInfo candidate = window.getRoot();
                        if (candidate != null && profile.packageName().equals(candidate.getPackageName())) root = candidate;
                        else if (candidate != null) candidate.recycle();
                    }
                } finally { window.recycle(); }
            }
        }
        if (root == null) throw new IllegalStateException("No accessible target window; nothing was captured");
        try {
            if (!profile.packageName().equals(root.getPackageName())) throw new IllegalStateException("Not target package");
            FeedProfile.Screen state = profile.screen(root);
            output.putString("screen", state.kind().name());
            if (!state.kind().name().equals(options.getString("screen"))) throw new IllegalStateException("Unexpected screen");
            if (state.kind() == ControlSession.Screen.FEED) {
                android.graphics.Bitmap screen = ui.takeScreenshot();
                if (screen == null) throw new IllegalStateException("No screenshot");
                try {
                    ButtonTemplateMatcher matcher = new ButtonTemplateMatcher(getTargetContext());
                    for (ControlSession.Action action : new ControlSession.Action[]{
                            ControlSession.Action.TOGGLE_LIKE, ControlSession.Action.OPEN_COMMENTS}) {
                        java.util.List<android.graphics.Rect> rois = profile.buttonRegions(root, state.layout().viewport(), action);
                        if (rois.isEmpty()) throw new IllegalStateException("No button region: " + action);
                        boolean matched = matcher.find(screen, rois, profile.buttonTemplates(action), null,
                                profile.usesRedInk(action)) != null;
                        output.putBoolean(action.name(), matched);
                        if (!matched) throw new IllegalStateException("No visual match: " + action);
                    }
                } finally { screen.recycle(); }
            }
        } finally { root.recycle(); }
    }

    @Override public void onStart() {
        Bundle output = new Bundle();
        try {
            if (options.containsKey("profile")) {
                readOnlyProfileCheck(output);
                finish(Activity.RESULT_OK, output);
                return;
            }
            Result result = JUnitCore.runClasses(ControlSessionTest.class, CommentTiltTest.class, GestureMapTest.class, CalibrationTest.class, LiveParityTest.class);
            output.putInt("tests", result.getRunCount());
            output.putInt("failures", result.getFailureCount());
            if (!result.wasSuccessful()) {
                StringBuilder errors = new StringBuilder();
                for (Failure failure : result.getFailures()) errors.append(failure).append('\n');
                output.putString("errors", errors.toString());
            }
            finish(result.wasSuccessful() ? Activity.RESULT_OK : Activity.RESULT_CANCELED, output);
        } catch (RuntimeException | LinkageError failure) {
            output.putString("errors", failure.toString());
            finish(Activity.RESULT_CANCELED, output);
        }
    }
}
