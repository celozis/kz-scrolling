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
    private final FeedProfile profile = new ShortsProfile();
    private final ButtonTemplateMatcher matcher = new ButtonTemplateMatcher(this);
    private final EnumMap<ControlSession.Action, FoundButton> buttons =
            new EnumMap<>(ControlSession.Action.class);
    private final ArrayDeque<ButtonSearch> queuedSearches = new ArrayDeque<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private ControlSession session;
    private FeedProfile.Layout layout;
    private ButtonSearch pending;

    private record ButtonSearch(ControlSession.Action action, FeedProfile.Layout layout, List<Rect> regions) {}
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
        resetButtons(null);
    }

    void endSession(ControlSession stopped) {
        if (session == stopped) {
            session = null;
            resetButtons(null);
        }
    }

    FeedProfile.Screen activeScreen() {
        FeedProfile.Screen screen = readScreen();
        if (!Objects.equals(layout, screen.layout())) {
            resetButtons(screen.layout());
        }
        return screen;
    }

    private void resetButtons(FeedProfile.Layout nextLayout) {
        layout = nextLayout;
        buttons.clear();
        cancelSearches();
    }

    private void cancelSearches() {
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
            return FeedProfile.Screen.OTHER;
        }
        try {
            CharSequence packageName = root.getPackageName();
            return packageName != null && profile.packageName().contentEquals(packageName)
                    ? profile.screen(root) : FeedProfile.Screen.OTHER;
        } finally {
            root.recycle();
        }
    }

    void execute(ControlSession source, ControlSession.Action action, FeedProfile.Screen observed) {
        if (session != source || !observed.equals(activeScreen())) {
            return;
        }
        if (observed.kind() == ControlSession.Screen.COMMENTS) {
            if (action == ControlSession.Action.CLOSE_COMMENTS && closeComments()) {
                Log.i(TAG, "Close comments dispatched");
            }
        } else if (observed.kind() == ControlSession.Screen.FEED) {
            switch (action) {
                case NEXT_SHORT -> {
                    cancelSearches();
                    advance(observed.layout().viewport());
                }
                case OPEN_COMMENTS, TOGGLE_LIKE -> findAndTap(action, observed.layout());
                default -> { }
            }
        }
    }

    @SuppressWarnings("deprecation") // recycle() is still used on Android versions before API 33.
    private boolean closeComments() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return false;
        }
        try {
            if (!profile.packageName().contentEquals(root.getPackageName())) {
                return false;
            }
            return profile.closeComments(root)
                    || (profile.screen(root).kind() == ControlSession.Screen.COMMENTS
                            && performGlobalAction(GLOBAL_ACTION_BACK));
        } finally {
            root.recycle();
        }
    }

    private void findAndTap(ControlSession.Action action, FeedProfile.Layout target) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            buttonMissing(action);
            return;
        }
        List<Rect> regions = buttonRegions(action, target);
        if (regions.isEmpty()) {
            buttonMissing(action);
            return;
        }
        queuedSearches.addLast(new ButtonSearch(action, target, regions));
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
            return root.getWindowId() == target.windowId()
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
                    buttonMissing(search.action());
                    startNextSearch();
                }
            }
        });
    }

    private boolean isCurrent(ButtonSearch search) {
        if (pending != search || session == null) {
            return false;
        }
        return search.layout().equals(activeScreen().layout()) && pending == search;
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private void matchAndTap(ButtonSearch search, HardwareBuffer buffer, ScreenshotResult result) {
        ControlSession.Action action = search.action();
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
                        match = matcher.find(image, search.regions(), profile.buttonTemplates(action), previous);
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
            buttons.remove(action);
            startNextSearch();
            return;
        }
        if (match == null) {
            buttons.remove(action);
            buttonMissing(action);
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
                        tapFinished();
                    }

                    @Override
                    public void onCancelled(GestureDescription gesture) {
                        tapFinished();
                    }

                    private void tapFinished() {
                        if (isCurrent(search)) {
                            startNextSearch();
                        }
                    }
                }, null)) {
            Log.i(TAG, "Button tap dispatched: " + action);
        } else {
            startNextSearch();
        }
    }

    private void buttonMissing(ControlSession.Action action) {
        Toast.makeText(this, action == ControlSession.Action.TOGGLE_LIKE
                ? R.string.like_button_missing : R.string.comments_button_missing, Toast.LENGTH_SHORT).show();
        Log.i(TAG, "Button template not found: " + action);
    }

    private void advance(Rect viewport) {
        float x = viewport.exactCenterX();
        Path swipe = new Path();
        swipe.moveTo(x, viewport.top + viewport.height() * 0.73f);
        swipe.lineTo(x, viewport.top + viewport.height() * 0.25f);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(swipe, 0, 140))
                .build();
        dispatchGesture(gesture, new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription completed) {
                Log.i(TAG, "Next Short swipe completed");
            }

            @Override
            public void onCancelled(GestureDescription cancelled) {
                Log.d(TAG, "Next Short swipe cancelled");
            }
        }, null);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (session == null) {
            return;
        }
        if (event.getEventType() == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            if (event.getPackageName() != null && profile.packageName().contentEquals(event.getPackageName())) {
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
        resetButtons(null);
        stopSession();
        return super.onUnbind(intent);
    }

    private void stopSession() {
        stopService(new Intent(this, SessionService.class));
    }
}
