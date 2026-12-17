package io.github.celozis.kzscrolling;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.SystemClock;
import android.util.Log;
import android.widget.Toast;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LifecycleService;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;

public final class SessionService extends LifecycleService {
    private static final String TAG = "ShortsControl";
    private static final String CHANNEL = "control_session";
    private static final String RESET_NEUTRAL = "io.github.celozis.kzscrolling.RESET_NEUTRAL";
    private static final String STOP = "io.github.celozis.kzscrolling.STOP";
    private static final int NOTIFICATION_ID = 1;

    private ControlSession session;
    private FeedAccessibilityService accessibility;
    private FacePipeline pipeline;
    private CameraUse.Lease lease;
    private ProcessCameraProvider provider;
    private ImageAnalysis analysis;
    private final FrameCadence cadence = new FrameCadence();
    private int notificationText;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        super.onStartCommand(intent, flags, startId);
        if (intent != null && STOP.equals(intent.getAction())) {
            Log.i(TAG, "Stop requested from notification");
            stopSelf();
        } else if (intent != null && RESET_NEUTRAL.equals(intent.getAction())) {
            NeutralHandoff.SHARED.clear();
            if (session != null) {
                session.resetNeutral();
                notificationText = R.string.notification_calibrating;
                getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, notification());
            } else stopSelf();
        } else if (intent == null) {
            stopSelf();
        } else if (session == null) {
            startSession();
        }
        return START_NOT_STICKY;
    }

    private void startSession() {
        LiveDiagnostics.starting();
        NotificationManager notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(
                CHANNEL, getText(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW));

        try {
            notificationText = R.string.notification_waiting;
            startForeground(NOTIFICATION_ID, notification());
        } catch (IllegalStateException | SecurityException error) {
            cameraUnavailable(error);
            return;
        }
        NotificationChannel channel = notifications.getNotificationChannel(CHANNEL);
        if (!notifications.areNotificationsEnabled()
                || channel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
            LiveDiagnostics.camera = LiveDiagnostics.Camera.NO_NOTIFICATIONS;
            Toast.makeText(this, R.string.notifications_required, Toast.LENGTH_LONG).show();
            stopSelf();
            return;
        }
        accessibility = FeedAccessibilityService.connected();
        if (accessibility == null) {
            LiveDiagnostics.camera = LiveDiagnostics.Camera.NO_ACCESSIBILITY;
            stopSelf();
            return;
        }

        lease = CameraUse.SHARED.acquire(CameraUse.Mode.LIVE);
        if (lease == null) {
            LiveDiagnostics.camera = LiveDiagnostics.Camera.BUSY;
            stopSelf();
            return;
        }
        var prefs = getSharedPreferences("control", MODE_PRIVATE);
        session = ControlPreset.decode(prefs.getString("gestures", null), prefs.getString("thresholds", null))
                .newSession();
        accessibility.beginSession(session);
        pipeline = new FacePipeline();
        Executor main = ContextCompat.getMainExecutor(this);
        ListenableFuture<ProcessCameraProvider> ready = ProcessCameraProvider.getInstance(this);
        ready.addListener(() -> bindCamera(ready, main), main);
    }

    private void bindCamera(ListenableFuture<ProcessCameraProvider> ready, Executor main) {
        if (session == null) {
            return;
        }
        try {
            provider = ready.get();
            int rotation = CameraFrames.rotation(this);
            session.useNeutral(NeutralHandoff.SHARED.take(rotation, SystemClock.elapsedRealtime()));
            analysis = CameraFrames.analysis(rotation);
            analysis.setAnalyzer(main, this::analyze);
            provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis);
            LiveDiagnostics.camera = LiveDiagnostics.Camera.BOUND;
            Log.i(TAG, "Front camera bound");
        } catch (ExecutionException | RuntimeException error) {
            cameraUnavailable(error);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            cameraUnavailable(error);
        }
    }

    private void analyze(ImageProxy frame) {
        long capturedAt = SystemClock.elapsedRealtime();
        if (session == null || !cadence.accept(capturedAt)) {
            frame.close();
            return;
        }
        int rotation = CameraFrames.rotation(this);
        if (analysis.getTargetRotation() != rotation) {
            analysis.setTargetRotation(rotation);
            session.resetNeutral();
            cadence.reset();
            LiveDiagnostics.inputDrop = LiveDiagnostics.InputDrop.ROTATION;
            frame.close();
            return;
        }
        FeedProfile.Screen screen = accessibility.activeScreen();
        PresentationGate.Ticket capturedOn = accessibility.presentation();
        if (screen.kind() == ControlSession.Screen.OTHER) {
            frame.close();
            if (LiveDiagnostics.screen == null || LiveDiagnostics.screen == ControlSession.Screen.OTHER)
                LiveDiagnostics.inputDrop = LiveDiagnostics.InputDrop.UNSUPPORTED_SCREEN;
            observe(capturedAt, screen, null, capturedOn);
            return;
        }
        pipeline.analyze(frame, false, ContextCompat.getMainExecutor(this), sample -> {
            if (session == null) return;
            FeedProfile.Screen current = accessibility.activeScreen();
            PresentationGate.Ticket sampledOn = accessibility.presentation();
            long now = SystemClock.elapsedRealtime();
            long age = Math.max(0, now - capturedAt);
            LiveDiagnostics.InputDrop drop = rotation != CameraFrames.rotation(this) ? LiveDiagnostics.InputDrop.ROTATION
                    : !accessibility.stillShowing(capturedOn) ? LiveDiagnostics.InputDrop.SCREEN_CHANGED
                    : !FrameCadence.fresh(capturedAt, now) ? LiveDiagnostics.InputDrop.LATE : LiveDiagnostics.InputDrop.NONE;
            boolean accepted = drop == LiveDiagnostics.InputDrop.NONE;
            if (current.kind() != ControlSession.Screen.OTHER) {
                LiveDiagnostics.inputDrop = drop;
                LiveDiagnostics.frameAgeMs = age;
                LiveDiagnostics.tracking = accepted ? sample.tracking() : null;
            }
            observe(capturedAt, current, accepted ? sample.pose() : null, sampledOn);
        }, this::cameraUnavailable);
    }

    private void observe(long capturedAt, FeedProfile.Screen screen, ControlSession.Pose pose,
                         PresentationGate.Ticket sampledOn) {
        if (session == null) return;
        ControlSession.Action action = session.observe(capturedAt, screen.kind(), pose);
        if (screen.kind() != ControlSession.Screen.OTHER || LiveDiagnostics.screen == null
                || LiveDiagnostics.screen == ControlSession.Screen.OTHER) {
            LiveDiagnostics.screen = screen.kind();
            LiveDiagnostics.stage = session.stage();
            LiveDiagnostics.neutral = session.neutralSource();
            String pkg = sampledOn.key().packageName();
            LiveDiagnostics.profile = pkg.equals("com.instagram.android") ? "Instagram Reels"
                    : pkg.equals("com.google.android.youtube") ? "YouTube Shorts" : null;
        }
        if (action != null) {
            long diagnostic = LiveDiagnostics.recognized(action, session.candidate());
            accessibility.execute(session, action, screen, sampledOn, capturedAt, diagnostic);
        }
        if (action == null && session.commentVelocity() != 0f) {
            accessibility.scrollComments(session, screen, session.commentVelocity(), capturedAt);
        }
        int text = screen.kind() == ControlSession.Screen.OTHER ? R.string.notification_waiting
                : !session.isCalibrated() ? R.string.notification_calibrating
                : session.neutralSource() == ControlSession.NeutralSource.PREVIEW_PENDING
                    ? R.string.cal_notification_reference : R.string.notification_ready;
        if (text != notificationText) {
            notificationText = text;
            getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, notification());
            Log.i(TAG, getString(text));
        }
    }

    private Notification notification() {
        int pendingFlags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), pendingFlags);
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, SessionService.class).setAction(STOP), pendingFlags);
        PendingIntent reset = PendingIntent.getService(this, 1,
                new Intent(this, SessionService.class).setAction(RESET_NEUTRAL), pendingFlags);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_control)
                .setContentTitle(getText(R.string.app_name))
                .setContentText(getText(notificationText))
                .setContentIntent(open)
                .setOngoing(true)
                .setShowWhen(false)
                .addAction(new Notification.Action.Builder(null, getText(R.string.cal_neutral), reset).build())
                .addAction(new Notification.Action.Builder(null, getText(R.string.stop), stop).build())
                .build();
    }

    private void cameraUnavailable(Exception error) {
        LiveDiagnostics.camera = LiveDiagnostics.Camera.ERROR;
        Log.w(TAG, "Camera session could not continue", error);
        Toast.makeText(this, R.string.camera_error, Toast.LENGTH_LONG).show();
        stopSelf();
    }

    @Override
    public void onDestroy() {
        if (accessibility != null) {
            accessibility.endSession(session);
        }
        session = null;
        try {
            if (analysis != null) {
                analysis.clearAnalyzer();
                provider.unbind(analysis);
            }
        } catch (RuntimeException error) {
            Log.w(TAG, "Could not unbind camera", error);
        } finally {
            try {
                if (pipeline != null) pipeline.close();
            } finally {
                CameraUse.SHARED.release(lease);
            }
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        Log.i(TAG, "Session stopped");
        super.onDestroy();
    }
}
