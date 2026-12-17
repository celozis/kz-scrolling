package io.github.celozis.kzscrolling;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.KeyguardManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Path;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;
import androidx.annotation.RequiresApi;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Objects;

public final class FeedAccessibilityService extends AccessibilityService {
    private static final String TAG = "ShortsControl";
    private static FeedAccessibilityService connected;
    private final FeedProfile[] profiles = {new ShortsProfile(), new ReelsProfile()};
    private FeedProfile profile;
    private final PresentationGate presentation = new PresentationGate();
    private final ButtonTemplateMatcher matcher = new ButtonTemplateMatcher(this);
    private final EnumMap<ControlSession.Action, FoundButton> buttons =
            new EnumMap<>(ControlSession.Action.class);
    private final ArrayDeque<ButtonSearch> queuedSearches = new ArrayDeque<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private ControlSession session;
    private FeedProfile.Layout layout;
    private ButtonSearch pending;
    private long nextCommentStep;

    private record ButtonSearch(ControlSession.Action action, FeedProfile.Layout layout, List<Rect> regions, long diagnostic) {}
    private record FoundButton(List<Rect> regions, ButtonTemplateMatcher.Match match) {}

    static FeedAccessibilityService connected() {
        return connected;
    }

    @Override
    protected void onServiceConnected() {
        connected = this;
    }

    void beginSession(ControlSession started) {
        session = started;
        presentation.invalidate();
        resetButtons(null);
    }

    void endSession(ControlSession stopped) {
        if (session == stopped) {
            session = null;
            presentation.invalidate();
            resetButtons(null);
        }
    }

    FeedProfile.Screen activeScreen() {
        FeedProfile.Screen screen = readScreen();
        FeedProfile.Layout observed = screen.layout();
        PresentationGate.Key key = observed == null ? PresentationGate.Key.OTHER
                : new PresentationGate.Key(screen.kind(), observed.packageName(), observed.windowId());
        presentation.update(key, session);
        if (!Objects.equals(layout, screen.layout())) {
            resetButtons(screen.layout());
        }
        return screen;
    }

    PresentationGate.Ticket presentation() { return presentation.snapshot(); }
    boolean stillShowing(PresentationGate.Ticket observed) { return presentation.isCurrent(observed); }

    private void resetButtons(FeedProfile.Layout nextLayout) {
        layout = nextLayout;
        buttons.clear();
        cancelSearches();
    }

    private void cancelSearches() {
        if (pending != null) LiveDiagnostics.finish(pending.diagnostic(), LiveDiagnostics.Dispatch.REJECTED);
        for (ButtonSearch search : queuedSearches)
            LiveDiagnostics.finish(search.diagnostic(), LiveDiagnostics.Dispatch.REJECTED);
        pending = null;
        queuedSearches.clear();
    }

    @SuppressWarnings("deprecation") // recycle() is still used on Android versions before API 33.
    private FeedProfile.Screen readScreen() {
        if (!getSystemService(PowerManager.class).isInteractive()
                || getSystemService(KeyguardManager.class).isKeyguardLocked()) {
            return FeedProfile.Screen.OTHER;
        }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            selectProfile(null);
            return FeedProfile.Screen.OTHER;
        }
        try {
            CharSequence packageName = root.getPackageName();
            FeedProfile next = null;
            for (FeedProfile candidate : profiles) {
                if (packageName != null && candidate.packageName().contentEquals(packageName)) {
                    next = candidate;
                    break;
                }
            }
            selectProfile(next);
            return profile != null ? profile.screen(root) : FeedProfile.Screen.OTHER;
        } finally {
            root.recycle();
        }
    }

    private void selectProfile(FeedProfile next) {
        if (next != profile) {
            profile = next;
            resetButtons(null);
        }
    }

    void execute(ControlSession source, ControlSession.Action action, FeedProfile.Screen observed,
                 PresentationGate.Ticket recognizedOn, long capturedAt, long diagnostic) {
        if (session != source) {
            LiveDiagnostics.finish(diagnostic, LiveDiagnostics.Dispatch.REJECTED);
            return;
        }
        FeedProfile.Screen fresh = activeScreen();
        long now = SystemClock.elapsedRealtime();
        if (!FrameCadence.fresh(capturedAt, now)) {
            LiveDiagnostics.inputDrop = LiveDiagnostics.InputDrop.LATE;
            LiveDiagnostics.frameAgeMs = now - capturedAt;
            LiveDiagnostics.finish(diagnostic, LiveDiagnostics.Dispatch.REJECTED);
            return;
        }
        if (!stillShowing(recognizedOn) || (action != ControlSession.Action.NEXT_SHORT && !observed.equals(fresh))) {
            LiveDiagnostics.finish(diagnostic, LiveDiagnostics.Dispatch.REJECTED);
            return;
        }
        if (observed.kind() == ControlSession.Screen.COMMENTS || observed.kind() == ControlSession.Screen.SHARE) {
            if (action == ControlSession.Action.CLOSE_COMMENTS && closePanel(observed)) {
                LiveDiagnostics.finish(diagnostic, LiveDiagnostics.Dispatch.SENT);
                Log.i(TAG, "Close comments dispatched");
            } else LiveDiagnostics.finish(diagnostic, LiveDiagnostics.Dispatch.REJECTED);
        } else if (observed.kind() == ControlSession.Screen.FEED) {
            switch (action) {
                case NEXT_SHORT -> {
                    cancelSearches();
                    // Use fresh swipe bounds; button and panel coordinates remain exact-match guarded.
                    advance(fresh.layout().viewport(), diagnostic);
                }
                case OPEN_COMMENTS, TOGGLE_LIKE -> findAndTap(action, observed.layout(), diagnostic);
                case OPEN_SHARE, REPOST -> {
                    cancelSearches();
                    if (!activateFeedControl(action, observed)) {
                        LiveDiagnostics.finish(diagnostic, LiveDiagnostics.Dispatch.NO_TARGET);
                        Toast.makeText(this, R.string.control_unavailable, Toast.LENGTH_SHORT).show();
                    } else {
                        LiveDiagnostics.finish(diagnostic, LiveDiagnostics.Dispatch.SENT);
                    }
                }
                default -> LiveDiagnostics.finish(diagnostic, LiveDiagnostics.Dispatch.REJECTED);
            }
        } else LiveDiagnostics.finish(diagnostic, LiveDiagnostics.Dispatch.REJECTED);
    }

    @SuppressWarnings("deprecation") // recycle() is still used on Android versions before API 33.
    private boolean activateFeedControl(ControlSession.Action action, FeedProfile.Screen observed) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        try {
            return profile != null && profile.packageName().equals(root.getPackageName())
                    && observed.equals(profile.screen(root))
                    && profile.activateFeedControl(root, action);
        } finally { root.recycle(); }
    }

    @SuppressWarnings("deprecation")
    private boolean closePanel(FeedProfile.Screen observed) {
        ControlSession.Screen expected = observed.kind();
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return false;
        }
        try {
            if (profile == null || root.getPackageName() == null || !profile.packageName().contentEquals(root.getPackageName())) {
                return false;
            }
            if (!observed.equals(profile.screen(root))) return false;
            return (expected == ControlSession.Screen.COMMENTS && profile.closeComments(root))
                    || ((expected == ControlSession.Screen.COMMENTS || expected == ControlSession.Screen.SHARE)
                        && observed.equals(profile.screen(root)) && performGlobalAction(GLOBAL_ACTION_BACK));
        } finally {
            root.recycle();
        }
    }

    private void findAndTap(ControlSession.Action action, FeedProfile.Layout target, long diagnostic) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            buttonMissing(action, diagnostic);
            return;
        }
        List<Rect> regions = buttonRegions(action, target);
        if (regions.isEmpty()) {
            buttonMissing(action, diagnostic);
            return;
        }
        queuedSearches.addLast(new ButtonSearch(action, target, regions, diagnostic));
        if (pending == null) {
            startNextSearch();
        }
    }

    @SuppressWarnings("deprecation") // recycle() is still used on Android versions before API 33.
    private List<Rect> buttonRegions(ControlSession.Action action, FeedProfile.Layout target) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return Collections.emptyList();
        }
        try {
            return profile != null && root.getPackageName() != null
                    && target.packageName().contentEquals(root.getPackageName())
                    && target.packageName().equals(profile.packageName()) && root.getWindowId() == target.windowId()
                    ? profile.buttonRegions(root, target.viewport(), action) : Collections.emptyList();
        } finally {
            root.recycle();
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private void startNextSearch() {
        pending = queuedSearches.pollFirst();
        if (pending != null) {
            capture(pending, true);
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private void capture(ButtonSearch search, boolean mayRetry) {
        if (!isCurrent(search)) {
            return;
        }
        takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
            @Override
            public void onSuccess(ScreenshotResult result) {
                try (HardwareBuffer buffer = result.getHardwareBuffer()) {
                    if (isCurrent(search)) {
                        matchAndTap(search, buffer, result);
                    }
                }
            }

            @Override
            public void onFailure(int errorCode) {
                if (!isCurrent(search)) {
                    return;
                }
                if (mayRetry && errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                    main.postDelayed(() -> capture(search, false), 350);
                } else {
                    buttonMissing(search.action(), search.diagnostic());
                    startNextSearch();
                }
            }
        });
    }

    private boolean isCurrent(ButtonSearch search) {
        if (pending != search || session == null) {
            return false;
        }
        FeedProfile.Screen active = activeScreen();
        return active.kind() == ControlSession.Screen.FEED && search.layout().equals(active.layout()) && pending == search;
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private void matchAndTap(ButtonSearch search, HardwareBuffer buffer, ScreenshotResult result) {
        ControlSession.Action action = search.action();
        long diagnostic = search.diagnostic();
        ButtonTemplateMatcher.Match match = null;
        Bitmap hardware = Bitmap.wrapHardwareBuffer(buffer, result.getColorSpace());
        if (hardware != null) {
            try {
                Bitmap image = hardware.copy(Bitmap.Config.ARGB_8888, false);
                if (image != null) {
                    try {
                        FoundButton found = buttons.get(action);
                        ButtonTemplateMatcher.Match previous = found != null && found.regions().equals(search.regions())
                                ? found.match() : null;
                        match = matcher.find(image, search.regions(), profile.buttonTemplates(action), previous, profile.usesRedInk(action));
                    } finally {
                        image.recycle();
                    }
                }
            } finally {
                hardware.recycle();
            }
        }
        if (!isCurrent(search)) {
            return;
        }
        if (!search.regions().equals(buttonRegions(action, search.layout()))) {
            LiveDiagnostics.finish(diagnostic, LiveDiagnostics.Dispatch.REJECTED);
            buttons.remove(action);
            startNextSearch();
            return;
        }
        if (match == null) {
            buttons.remove(action);
            buttonMissing(action, diagnostic);
            startNextSearch();
            return;
        }
        buttons.put(action, new FoundButton(search.regions(), match));
        Path tap = new Path();
        tap.moveTo(match.x(), match.y());
        if (dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(tap, 0, 60)).build(),
                new GestureResultCallback() {
                    @Override
                    public void onCompleted(GestureDescription gesture) {
                        LiveDiagnostics.finish(diagnostic, LiveDiagnostics.Dispatch.SENT);
                        tapFinished();
                    }

                    @Override
                    public void onCancelled(GestureDescription gesture) {
                        LiveDiagnostics.canceled(diagnostic);
                        tapFinished();
                    }

                    private void tapFinished() {
                        if (isCurrent(search)) {
                            startNextSearch();
                        }
                    }
                }, null)) {
            LiveDiagnostics.finish(diagnostic, LiveDiagnostics.Dispatch.SENT);
            Log.i(TAG, "Button tap dispatched: " + action);
        } else {
            LiveDiagnostics.finish(diagnostic, LiveDiagnostics.Dispatch.REJECTED);
            startNextSearch();
        }
    }

    private void buttonMissing(ControlSession.Action action, long diagnostic) {
        LiveDiagnostics.finish(diagnostic, LiveDiagnostics.Dispatch.NO_TARGET);
        Toast.makeText(this, action == ControlSession.Action.TOGGLE_LIKE
                ? R.string.like_button_missing : R.string.comments_button_missing, Toast.LENGTH_SHORT).show();
        Log.i(TAG, "Button template not found: " + action);
    }

    // No timer drives motion: each bounded stroke requires a fresh camera sample.
    void scrollComments(ControlSession source, FeedProfile.Screen observed, float speed, long capturedAt) {
        if (speed == 0f || source != session || observed.kind() != ControlSession.Screen.COMMENTS
                || observed.layout() == null || SystemClock.elapsedRealtime() < nextCommentStep
                || !observed.equals(activeScreen())) return;
        long now = SystemClock.elapsedRealtime();
        if (!FrameCadence.fresh(capturedAt, now)) {
            LiveDiagnostics.inputDrop = LiveDiagnostics.InputDrop.LATE;
            LiveDiagnostics.frameAgeMs = now - capturedAt;
            LiveDiagnostics.scroll = LiveDiagnostics.Dispatch.REJECTED;
            return;
        }
        Rect panel = observed.layout().viewport();
        if (panel.width() < 64 || panel.height() < 140) return;
        float x = panel.exactCenterX(), y = panel.top + panel.height() * 0.55f;
        float distance = panel.height() * (0.045f + 0.145f * Math.abs(speed));
        Path path = new Path();
        path.moveTo(x, y);
        path.lineTo(x, y - Math.copySign(distance, speed));
        if (dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 150)).build(), null, null)) {
            nextCommentStep = now + 180;
            LiveDiagnostics.scroll = LiveDiagnostics.Dispatch.SENT;
        } else LiveDiagnostics.scroll = LiveDiagnostics.Dispatch.REJECTED;
    }

    private void advance(Rect viewport, long diagnostic) {
        float x = viewport.exactCenterX();
        Path swipe = new Path();
        swipe.moveTo(x, viewport.top + viewport.height() * 0.73f);
        swipe.lineTo(x, viewport.top + viewport.height() * 0.25f);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(swipe, 0, 140))
                .build();
        if (!dispatchGesture(gesture, new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription completed) {
                LiveDiagnostics.finish(diagnostic, LiveDiagnostics.Dispatch.SENT);
                Log.i(TAG, "Next Short swipe completed");
            }

            @Override
            public void onCancelled(GestureDescription cancelled) {
                LiveDiagnostics.finish(diagnostic, LiveDiagnostics.Dispatch.REJECTED);
                Log.d(TAG, "Next Short swipe cancelled");
            }
        }, null)) LiveDiagnostics.finish(diagnostic, LiveDiagnostics.Dispatch.REJECTED);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (session == null) {
            return;
        }
        if (event.getEventType() == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            if (profile != null && event.getPackageName() != null && profile.packageName().contentEquals(event.getPackageName())) {
                cancelSearches();
            }
        } else {
            activeScreen();
        }
    }

    @Override
    public void onInterrupt() {
        // This service has no accessibility feedback to interrupt.
    }

    @Override
    public boolean onUnbind(Intent intent) {
        connected = null;
        session = null;
        presentation.invalidate();
        resetButtons(null);
        stopSession();
        return super.onUnbind(intent);
    }

    private void stopSession() {
        stopService(new Intent(this, SessionService.class));
    }
}
