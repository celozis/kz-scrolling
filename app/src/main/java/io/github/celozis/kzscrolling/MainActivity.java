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
        findViewById(R.id.gesture_settings).setOnClickListener(view -> gestureSettings());
        findViewById(R.id.calibration).setOnClickListener(view -> startActivity(new Intent(this, CalibrationActivity.class)));
        findViewById(R.id.start).setOnClickListener(view -> startSession());
        findViewById(R.id.stop).setOnClickListener(view -> {
            startWhenFocused = false;
            stopService(new Intent(this, SessionService.class));
        });
    }

    private void gestureSettings() {
        GestureMap map = GestureMap.decode(getSharedPreferences("control", MODE_PRIVATE).getString("gestures", null));
        String[] names = getResources().getStringArray(R.array.action_names);
        String[] moves = getResources().getStringArray(R.array.move_names);
        String[] rows = new String[names.length];
        for (int i = 0; i < rows.length; i++) rows[i] = names[i] + ": " + moves[map.move(GestureMap.EDITABLE.get(i)).ordinal()];
        new android.app.AlertDialog.Builder(this).setTitle(R.string.gesture_settings)
                .setItems(rows, (d,i) -> chooseMove(map, i, names, moves))
                .setNeutralButton(R.string.gesture_reset, (d,b) -> new android.app.AlertDialog.Builder(this)
                        .setMessage(R.string.gesture_reset_confirm)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.gesture_reset, (q,k) -> saveMap(GestureMap.defaults())).show())
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void chooseMove(GestureMap map, int index, String[] names, String[] moves) {
        ControlSession.Action action = GestureMap.EDITABLE.get(index);
        java.util.List<GestureMap.Move> options = new java.util.ArrayList<>();
        java.util.List<String> labels = new java.util.ArrayList<>();
        for (GestureMap.Move move : GestureMap.Move.values()) {
            if (move != map.move(action) && map.allowed(action, move)) {
                options.add(move);
                labels.add(moves[move.ordinal()]);
            }
        }
        new android.app.AlertDialog.Builder(this).setTitle(names[index])
                .setItems(labels.toArray(new String[0]), (d,i) -> {
                    GestureMap.Move move = options.get(i);
                    String summary = getString(R.string.gesture_swap_confirm, names[index], moves[move.ordinal()],
                            names[GestureMap.EDITABLE.indexOf(map.action(move))], moves[map.move(action).ordinal()]);
                    new android.app.AlertDialog.Builder(this).setMessage(summary)
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(R.string.gesture_swap, (q,k) -> saveMap(map.swap(action, move))).show();
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void saveMap(GestureMap map) {
        getSharedPreferences("control", MODE_PRIVATE).edit().putString("gestures", map.encode()).apply();
        showMessage(R.string.gesture_applies);
        gestureSettings();
    }

    private void startSession() {
        if (FeedAccessibilityService.connected() == null) {
            LiveDiagnostics.camera = LiveDiagnostics.Camera.NO_ACCESSIBILITY;
            showMessage(R.string.accessibility_required);
        } else if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQUEST_CAMERA);
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
        } else if (!getSystemService(NotificationManager.class).areNotificationsEnabled()) {
            LiveDiagnostics.camera = LiveDiagnostics.Camera.NO_NOTIFICATIONS;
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
            LiveDiagnostics.camera = requestCode == REQUEST_CAMERA
                    ? LiveDiagnostics.Camera.NO_PERMISSION : LiveDiagnostics.Camera.NO_NOTIFICATIONS;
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
