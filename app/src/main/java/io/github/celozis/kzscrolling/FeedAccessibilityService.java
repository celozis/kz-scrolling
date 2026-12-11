package io.github.celozis.kzscrolling;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.KeyguardManager;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.PowerManager;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

public final class FeedAccessibilityService extends AccessibilityService {
    private static FeedAccessibilityService connected;
    private final FeedProfile profile = new ShortsProfile();

    static FeedAccessibilityService connected() {
        return connected;
    }

    @Override
    protected void onServiceConnected() {
        connected = this;
    }

    @SuppressWarnings("deprecation") // recycle() is still used on Android versions before API 33.
    Rect activeViewport() {
        if (!getSystemService(PowerManager.class).isInteractive()
                || getSystemService(KeyguardManager.class).isKeyguardLocked()) {
            return null;
        }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return null;
        }
        try {
            CharSequence packageName = root.getPackageName();
            return packageName != null && profile.packageName().contentEquals(packageName)
                    ? profile.viewport(root) : null;
        } finally {
            root.recycle();
        }
    }

    boolean advance(Rect viewport) {
        float x = viewport.exactCenterX();
        Path swipe = new Path();
        swipe.moveTo(x, viewport.top + viewport.height() * 0.73f);
        swipe.lineTo(x, viewport.top + viewport.height() * 0.25f);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(swipe, 0, 140))
                .build();
        return dispatchGesture(gesture, new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription completed) {
                Log.i("ShortsControl", "Next Short swipe completed");
            }

            @Override
            public void onCancelled(GestureDescription cancelled) {
                Log.d("ShortsControl", "Next Short swipe cancelled");
            }
        }, null);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
        // This service has no accessibility feedback to interrupt.
    }

    @Override
    public boolean onUnbind(Intent intent) {
        connected = null;
        stopSession();
        return super.onUnbind(intent);
    }

    private void stopSession() {
        stopService(new Intent(this, SessionService.class));
    }
}
