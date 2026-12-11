package io.github.celozis.kzscrolling;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;

public final class MainActivity extends Activity {
    private static final int REQUEST_CAMERA = 1;
    private static final int REQUEST_NOTIFICATIONS = 2;

    private boolean startWhenFocused;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        findViewById(R.id.accessibility_settings).setOnClickListener(view ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        findViewById(R.id.start).setOnClickListener(view -> startSession());
        findViewById(R.id.stop).setOnClickListener(view -> {
            startWhenFocused = false;
            stopService(new Intent(this, SessionService.class));
        });
    }

    private void startSession() {
        if (FeedAccessibilityService.connected() == null) {
            showMessage(R.string.accessibility_required);
        } else if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQUEST_CAMERA);
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
        } else if (!getSystemService(NotificationManager.class).areNotificationsEnabled()) {
            showMessage(R.string.notifications_required);
        } else {
            startForegroundService(new Intent(this, SessionService.class));
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (results.length == 0) {
            return;
        }
        if (results[0] == PackageManager.PERMISSION_GRANTED) {
            startWhenFocused = true;
            continueStartWhenFocused();
        } else {
            showMessage(requestCode == REQUEST_CAMERA ? R.string.camera_required : R.string.notifications_required);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        continueStartWhenFocused();
    }

    private void continueStartWhenFocused() {
        if (startWhenFocused && hasWindowFocus()) {
            startWhenFocused = false;
            startSession();
        }
    }

    private void showMessage(int message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }
}
