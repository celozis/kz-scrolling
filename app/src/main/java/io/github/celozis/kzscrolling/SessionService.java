package io.github.celozis.kzscrolling;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.media.Image;
import android.os.SystemClock;
import android.util.Log;
import android.widget.Toast;
import androidx.annotation.OptIn;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ExperimentalGetImage;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LifecycleService;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;

public final class SessionService extends LifecycleService {
    private static final String TAG = "ShortsControl";
    private static final String CHANNEL = "control_session";
    private static final String STOP = "io.github.celozis.kzscrolling.STOP";
    private static final int NOTIFICATION_ID = 1;
    private static final long SAMPLE_INTERVAL_MS = 75;
    private static final long MAX_RESULT_AGE_MS = 350;

    private ControlSession session;
    private FeedAccessibilityService accessibility;
    private FaceDetector detector;
    private ProcessCameraProvider provider;
    private ImageAnalysis analysis;
    private long lastSample;
    private int notificationText;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        super.onStartCommand(intent, flags, startId);
        if (intent != null && STOP.equals(intent.getAction())) {
            Log.i(TAG, "Stop requested from notification");
            stopSelf();
        } else if (intent == null) {
            stopSelf();
        } else if (session == null) {
            startSession();
        }
        return START_NOT_STICKY;
    }

    private void startSession() {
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
            Toast.makeText(this, R.string.notifications_required, Toast.LENGTH_LONG).show();
            stopSelf();
            return;
        }
        accessibility = FeedAccessibilityService.connected();
        if (accessibility == null) {
            stopSelf();
            return;
        }

        session = new ControlSession();
        accessibility.beginSession(session);
        detector = FaceDetection.getClient(new FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .build());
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
            analysis = new ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build();
            analysis.setAnalyzer(main, this::analyze);
            provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis);
            Log.i(TAG, "Front camera bound");
        } catch (ExecutionException | RuntimeException error) {
            cameraUnavailable(error);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            cameraUnavailable(error);
        }
    }

    @OptIn(markerClass = ExperimentalGetImage.class)
    private void analyze(ImageProxy frame) {
        long capturedAt = SystemClock.elapsedRealtime();
        if (session == null || capturedAt - lastSample < SAMPLE_INTERVAL_MS) {
            frame.close();
            return;
        }
        lastSample = capturedAt;
        FeedProfile.Screen screen = accessibility.activeScreen();
        if (screen.kind() == ControlSession.Screen.OTHER) {
            frame.close();
            observe(capturedAt, screen, null);
            return;
        }

        Image image = frame.getImage();
        if (image == null) {
            frame.close();
            observe(capturedAt, screen, null);
            return;
        }
        try {
            InputImage input = InputImage.fromMediaImage(image, frame.getImageInfo().getRotationDegrees());
            detector.process(input).addOnCompleteListener(result -> {
                frame.close();
                if (session == null) {
                    return;
                }
                if (!result.isSuccessful()) {
                    cameraUnavailable(result.getException());
                    return;
                }
                boolean fresh = SystemClock.elapsedRealtime() - capturedAt <= MAX_RESULT_AGE_MS;
                FeedProfile.Screen current = accessibility.activeScreen();
                observe(capturedAt, current,
                        fresh && screen.equals(current) ? poseOf(result.getResult()) : null);
            });
        } catch (RuntimeException error) {
            frame.close();
            cameraUnavailable(error);
        }
    }

    private static ControlSession.Pose poseOf(List<Face> faces) {
        if (faces.size() != 1) {
            return null;
        }
        Face face = faces.get(0);
        // ML Kit reports yaw from the camera's point of view, opposite the user's turn.
        return Math.abs(face.getHeadEulerAngleY()) <= 50f && Math.abs(face.getHeadEulerAngleZ()) <= 25f
                ? new ControlSession.Pose(face.getHeadEulerAngleX(), -face.getHeadEulerAngleY()) : null;
    }

    private void observe(long capturedAt, FeedProfile.Screen screen, ControlSession.Pose pose) {
        if (session == null) {
            return;
        }
        ControlSession.Action action = session.observe(capturedAt, screen.kind(), pose);
        if (action != null) {
            accessibility.execute(session, action, screen);
        }
        int text = screen.kind() == ControlSession.Screen.OTHER ? R.string.notification_waiting
                : session.isCalibrated() ? R.string.notification_ready : R.string.notification_calibrating;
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
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_control)
                .setContentTitle(getText(R.string.app_name))
                .setContentText(getText(notificationText))
                .setContentIntent(open)
                .setOngoing(true)
                .setShowWhen(false)
                .addAction(new Notification.Action.Builder(null, getText(R.string.stop), stop).build())
                .build();
    }

    private void cameraUnavailable(Exception error) {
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
        if (analysis != null) {
            analysis.clearAnalyzer();
            provider.unbind(analysis);
        }
        if (detector != null) {
            detector.close();
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        Log.i(TAG, "Session stopped");
        super.onDestroy();
    }
}
