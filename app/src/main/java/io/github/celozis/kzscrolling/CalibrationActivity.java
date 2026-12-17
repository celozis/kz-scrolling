package io.github.celozis.kzscrolling;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.activity.ComponentActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.core.content.ContextCompat;
import java.util.ArrayDeque;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;

public final class CalibrationActivity extends ComponentActivity {
    private static final int CAMERA_REQUEST = 51;
    private static final long WATCHDOG_MS = 600;
    private static final int EVENT_LIMIT = 5;
    private static final ControlSession.Screen[] SCREENS = {ControlSession.Screen.FEED,
            ControlSession.Screen.COMMENTS, ControlSession.Screen.SHARE};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayDeque<String> events = new ArrayDeque<>();
    private final long entryAt = SystemClock.elapsedRealtime();
    private FacePreview preview;
    private TextView cameraStatus, liveReadout, history, thresholdReference;
    private Button cameraButton;
    private SharedPreferences prefs;
    private GestureThresholds thresholds;
    private GestureMap gestures;
    private ControlSession engine;
    private ControlSession.Screen simulated = ControlSession.Screen.FEED;
    private CameraUse.Lease lease;
    private ProcessCameraProvider provider;
    private ImageAnalysis analysis;
    private FacePipeline pipeline;
    private final FrameCadence cadence = new FrameCadence();
    private long lastDelivered;
    private boolean offeredNeutral;
    private int generation;
    private int lastScroll;
    private boolean resumed, desired = true, requestedPermission, waitingCamera;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) {
            desired = state.getBoolean("camera_requested", true);
            requestedPermission = state.getBoolean("asked_camera_permission", false);
            int mode = state.getInt("preview_mode", 0);
            if (mode >= 0 && mode < SCREENS.length) simulated = SCREENS[mode];
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if (state == null) NeutralHandoff.SHARED.clear();
        prefs = getSharedPreferences("control", MODE_PRIVATE);
        ControlPreset preset = ControlPreset.decode(prefs.getString("gestures", null), prefs.getString("thresholds", null));
        thresholds = preset.thresholds();
        gestures = preset.gestures();
        engine = preset.newSession();
        buildScreen();
    }

    private void buildScreen() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.setFillViewport(true);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(18), dp(16), dp(18), dp(24));
        scroll.addView(body);
        setContentView(scroll);

        addText(body, getText(R.string.calibration), 24, true, 4);
        addText(body, getText(R.string.calibration_hint), 14, false, 10);
        cameraStatus = addText(body, getText(R.string.cal_camera_opening), 15, true, 6);
        preview = new FacePreview(this);
        int heightDp = Math.min(330, Math.max(205, getResources().getConfiguration().screenHeightDp * 46 / 100));
        body.addView(preview, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp)));

        addText(body, getText(R.string.cal_screen), 14, true, 0);
        Spinner modes = new Spinner(this, Spinner.MODE_DROPDOWN);
        ArrayAdapter<CharSequence> choices = ArrayAdapter.createFromResource(this, R.array.cal_screens,
                android.R.layout.simple_spinner_item);
        choices.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        modes.setAdapter(choices);
        modes.setSelection(simulated == ControlSession.Screen.COMMENTS ? 1 : simulated == ControlSession.Screen.SHARE ? 2 : 0);
        modes.setContentDescription(getText(R.string.cal_screen));
        modes.setMinimumHeight(dp(48));
        modes.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View item, int position, long id) {
                if (simulated != SCREENS[position]) {
                    simulated = SCREENS[position];
                    engine.changeSource();
                    lastScroll = 0;
                    liveReadout.setText(CalibrationLabels.stage(engine.stage()));
                    refreshReference();
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        body.addView(modes);
        liveReadout = addText(body, "", 15, false, 6);
        liveReadout.setMinLines(4);
        thresholdReference = addText(body, "", 13, false, 6);
        refreshReference();
        addButton(body, R.string.cal_neutral, v -> {
            engine.resetNeutral();
            offeredNeutral = false;
            NeutralHandoff.SHARED.clear();
            refreshReference();
            events.clear();
            history.setText(R.string.cal_await_events);
            lastScroll = 0;
            liveReadout.setText(getString(R.string.cal_progress, 0));
        });
        addButton(body, R.string.cal_thresholds, v -> ThresholdDialog.show(this, thresholds, result -> {
            thresholds = result;
            engine.useThresholds(result);
            prefs.edit().putString("thresholds", result.encode()).apply();
            lastScroll = 0;
            refreshReference();
        }));
        cameraButton = addButton(body, R.string.cal_camera_stop, v -> {
            if (desired) {
                desired = false;
                releaseCamera();
                setCameraStatus(R.string.cal_camera_stopped);
            } else {
                desired = true;
                requestedPermission = false;
                startIfAllowed();
            }
        });

        addText(body, getText(R.string.cal_last_events), 16, true, 4);
        history = addText(body, getText(R.string.cal_await_events), 14, false, 10);
        addText(body, getText(R.string.cal_mapping), 13, false, 10);

        String live = getString(R.string.cal_live_line, CalibrationLabels.liveCamera(LiveDiagnostics.camera),
                CalibrationLabels.screen(LiveDiagnostics.screen), CalibrationLabels.stage(LiveDiagnostics.stage));
        if (LiveDiagnostics.profile != null) live += "\n" + LiveDiagnostics.profile;
        if (LiveDiagnostics.neutral != null) live += "\n" + CalibrationLabels.neutral(LiveDiagnostics.neutral);
        if (LiveDiagnostics.inputDrop != LiveDiagnostics.InputDrop.NONE)
            live += "\n" + CalibrationLabels.inputDrop(LiveDiagnostics.inputDrop);
        if (LiveDiagnostics.frameAgeMs >= 0) live += "\n" + getString(R.string.cal_live_age, LiveDiagnostics.frameAgeMs);
        if (LiveDiagnostics.tracking != null) live += "\n" + CalibrationLabels.tracking(LiveDiagnostics.tracking);
        if (LiveDiagnostics.action != null) live += "\n" + getString(R.string.cal_live_action,
                CalibrationLabels.action(LiveDiagnostics.action), CalibrationLabels.dispatch(LiveDiagnostics.dispatch));
        if (LiveDiagnostics.actionCandidate != null) live += "\n" + getString(R.string.cal_trace_angle,
                CalibrationLabels.number(LiveDiagnostics.actionCandidate.angle()),
                CalibrationLabels.number(LiveDiagnostics.actionCandidate.threshold()));
        if (LiveDiagnostics.stage == ControlSession.Stage.SCROLL && LiveDiagnostics.scroll != LiveDiagnostics.Dispatch.NONE)
            live += "\n" + getString(R.string.cal_live_action, "Прокрутка", CalibrationLabels.dispatch(LiveDiagnostics.scroll));
        if (!desired) {
            setCameraStatus(R.string.cal_camera_stopped);
            cameraButton.setText(R.string.cal_camera_start);
        }
        addText(body, getText(R.string.cal_live_title), 16, true, 4);
        addText(body, live, 14, false, 0);
    }

    private void refreshReference() {
        if (thresholdReference == null) return;
        String values;
        if (simulated == ControlSession.Screen.FEED) {
            values = getString(R.string.cal_reference_feed, limit(ControlSession.Action.NEXT_SHORT),
                    limit(ControlSession.Action.TOGGLE_LIKE), limit(ControlSession.Action.OPEN_COMMENTS),
                    Math.round(thresholds.leftEye()), Math.round(thresholds.rightEye()));
        } else if (simulated == ControlSession.Screen.COMMENTS) {
            values = getString(R.string.cal_reference_comments, CalibrationLabels.number(thresholds.commentStart()),
                    limit(ControlSession.Action.CLOSE_COMMENTS));
        } else {
            values = getString(R.string.cal_reference_share, limit(ControlSession.Action.CLOSE_COMMENTS));
        }
        thresholdReference.setText(offeredNeutral ? values + "\n" + getString(R.string.cal_reference_saved) : values);
    }

    private String limit(ControlSession.Action action) {
        return CalibrationLabels.move(gestures.move(action)) + " " + CalibrationLabels.number(engine.effectiveAngle(action)) + "°";
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private TextView addText(LinearLayout body, CharSequence text, int sp, boolean bold, int bottom) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(Color.rgb(24, 42, 46));
        view.setTextSize(sp);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(bottom);
        body.addView(view, lp);
        return view;
    }

    private Button addButton(LinearLayout body, int label, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setOnClickListener(listener);
        body.addView(button, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return button;
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("camera_requested", desired);
        state.putBoolean("asked_camera_permission", requestedPermission);
        state.putInt("preview_mode", simulated == ControlSession.Screen.COMMENTS ? 1 : simulated == ControlSession.Screen.SHARE ? 2 : 0);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        startIfAllowed();
    }

    @Override protected void onPause() {
        resumed = false;
        releaseCamera();
        super.onPause();
    }

    private void startIfAllowed() {
        if (!resumed || !desired || lease != null || waitingCamera) return;
        cameraButton.setText(R.string.cal_camera_stop);
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            setCameraStatus(R.string.cal_camera_permission);
            if (!requestedPermission) {
                requestedPermission = true;
                requestPermissions(new String[]{Manifest.permission.CAMERA}, CAMERA_REQUEST);
            } else {
                desired = false;
                cameraButton.setText(R.string.cal_camera_start);
            }
            return;
        }

        // Ordinary control never resumes automatically, even on Back.
        stopService(new Intent(this, SessionService.class));
        setCameraStatus(R.string.cal_camera_opening);
        waitingCamera = true;
        int token = ++generation;
        tryLease(token, SystemClock.elapsedRealtime() + 2400);
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] result) {
        super.onRequestPermissionsResult(code, permissions, result);
        if (code != CAMERA_REQUEST) return;
        desired = result.length > 0 && result[0] == PackageManager.PERMISSION_GRANTED;
        if (desired) startIfAllowed();
        else {
            setCameraStatus(R.string.cal_camera_permission);
            cameraButton.setText(R.string.cal_camera_start);
        }
    }

    private boolean active(int token) { return resumed && desired && generation == token; }

    private void tryLease(int token, long until) {
        if (!active(token)) return;
        lease = CameraUse.SHARED.acquire(CameraUse.Mode.PREVIEW);
        if (lease == null) {
            if (SystemClock.elapsedRealtime() < until) {
                handler.postDelayed(() -> tryLease(token, until), 75);
            } else {
                failure(token, R.string.cal_camera_busy);
            }
            return;
        }
        waitingCamera = false;
        Executor main = ContextCompat.getMainExecutor(this);
        com.google.common.util.concurrent.ListenableFuture<ProcessCameraProvider> future;
        try {
            future = ProcessCameraProvider.getInstance(this);
        } catch (RuntimeException error) {
            failure(token, R.string.cal_camera_error);
            return;
        }
        future.addListener(() -> {
            if (!active(token) || lease == null) return;
            try {
                provider = future.get();
                pipeline = new FacePipeline();
                analysis = CameraFrames.analysis(CameraFrames.rotation(this));
                analysis.setAnalyzer(main, frame -> analyze(token, main, frame));
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis);
                preview.setKeepScreenOn(true);
                setCameraStatus(R.string.cal_camera_ready);
                lastDelivered = SystemClock.elapsedRealtime();
                handler.postDelayed(() -> watchdog(token), WATCHDOG_MS);
            } catch (ExecutionException | RuntimeException error) {
                failure(token, R.string.cal_camera_error);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                failure(token, R.string.cal_camera_error);
            }
        }, main);
    }

    private void analyze(int token, Executor main, ImageProxy frame) {
        long at = SystemClock.elapsedRealtime();
        if (!active(token) || !cadence.accept(at)) {
            frame.close();
            return;
        }
        int rotation = CameraFrames.rotation(this);
        if (analysis.getTargetRotation() != rotation) {
            analysis.setTargetRotation(rotation);
            engine.resetNeutral();
            offeredNeutral = false;
            NeutralHandoff.SHARED.clear();
            refreshReference();
            cadence.reset();
            preview.show(null);
            frame.close();
            return;
        }
        pipeline.analyze(frame, true, main, sample -> {
            if (active(token) && rotation == CameraFrames.rotation(this)) onSample(at, sample, rotation);
            else if (sample.preview() != null) sample.preview().recycle();
        }, error -> failure(token, R.string.cal_camera_error));
    }

    private void watchdog(int token) {
        if (!active(token)) return;
        if (SystemClock.elapsedRealtime() - lastDelivered >= WATCHDOG_MS) {
            preview.show(null);
            setCameraStatus(R.string.cal_camera_empty);
            clearPose();
        }
        handler.postDelayed(() -> watchdog(token), WATCHDOG_MS);
    }

    private void clearPose() {
        long now = SystemClock.elapsedRealtime();
        engine.observe(now, simulated, null);
        if (lastScroll != 0) append(now, getString(R.string.cal_trace_scroll_stop));
        lastScroll = 0;
        liveReadout.setText(CalibrationLabels.stage(engine.stage()));
    }

    private void failure(int token, int reason) {
        if (!active(token)) return;
        desired = false;
        releaseCamera();
        setCameraStatus(reason);
    }

    private void releaseCamera() {
        generation++;
        waitingCamera = false;
        handler.removeCallbacksAndMessages(null);
        try {
            if (analysis != null) {
                analysis.clearAnalyzer();
                if (provider != null) provider.unbind(analysis);
            }
        } catch (RuntimeException error) {
            android.util.Log.w("Calibration", "Could not unbind preview", error);
        } finally {
            try {
                if (pipeline != null) pipeline.close();
            } finally {
                CameraUse.SHARED.release(lease);
            }
        }
        lease = null;
        provider = null;
        analysis = null;
        pipeline = null;
        cadence.reset();
        offeredNeutral = false;
        refreshReference();
        engine.resetNeutral();
        lastScroll = 0;
        if (preview != null) {
            preview.show(null);
            preview.setKeepScreenOn(false);
        }
        if (liveReadout != null) liveReadout.setText(CalibrationLabels.stage(engine.stage()));
        if (cameraButton != null) cameraButton.setText(desired ? R.string.cal_camera_stop : R.string.cal_camera_start);
    }

    private void setCameraStatus(int value) {
        if (cameraStatus.getTag() == null || !cameraStatus.getTag().equals(value)) {
            cameraStatus.setText(value);
            cameraStatus.setTag(value);
        }
    }

    private void onSample(long at, FacePipeline.Sample sample, int rotation) {
        long now = SystemClock.elapsedRealtime();
        if (!FrameCadence.fresh(at, now)) {
            if (sample.preview() != null) sample.preview().recycle();
            preview.show(null);
            setCameraStatus(R.string.cal_camera_empty);
            clearPose();
            return;
        }
        lastDelivered = now;
        setCameraStatus(R.string.cal_camera_tracking);
        preview.show(sample);
        ControlSession.Pose pose = sample.pose();
        ControlSession.Action result = engine.observe(at, simulated, pose);
        if (!offeredNeutral && engine.neutralPose() != null) {
            NeutralHandoff.SHARED.remember(engine.neutralPose(), rotation, at);
            offeredNeutral = true;
            refreshReference();
        }
        if (result != null) {
            String action = getString(R.string.cal_trace_action, CalibrationLabels.action(result));
            ControlSession.Candidate trace = engine.candidate();
            if (trace != null) action += " · " + getString(R.string.cal_trace_angle,
                    CalibrationLabels.number(trace.angle()), CalibrationLabels.number(trace.threshold()));
            else if (Float.isFinite(engine.winkClosureAtTrigger())) {
                action += " · " + getString(R.string.cal_trace_eye, CalibrationLabels.pct(engine.winkClosureAtTrigger()));
            }
            append(at, action);
        }
        int scroll = (int) Math.signum(engine.commentVelocity());
        if (scroll != lastScroll) {
            lastScroll = scroll;
            int label = scroll > 0 ? R.string.cal_trace_scroll_down
                    : scroll < 0 ? R.string.cal_trace_scroll_up : R.string.cal_trace_scroll_stop;
            append(at, getString(label));
        }

        StringBuilder lines = new StringBuilder(CalibrationLabels.tracking(sample.tracking()));
        if (engine.stage() == ControlSession.Stage.CALIBRATING)
            lines.append('\n').append(getString(R.string.cal_progress, engine.calibrationPercent()));
        else lines.append(" / ").append(CalibrationLabels.stage(engine.stage()));
        if (pose != null) {
            ControlSession.Pose neutral = engine.neutralPose();
            lines.append('\n').append(getString(neutral == null ? R.string.cal_raw_pose : R.string.cal_neutral_delta,
                    CalibrationLabels.signed(pose.pitch() - (neutral == null ? 0f : neutral.pitch())),
                    CalibrationLabels.signed(pose.yaw() - (neutral == null ? 0f : neutral.yaw()))));
            lines.append('\n').append(getString(R.string.cal_eyes,
                    CalibrationLabels.pct(pose.leftOpen()), CalibrationLabels.pct(pose.rightOpen())));
        }
        ControlSession.Candidate candidate = engine.candidate();
        if (candidate != null) lines.append('\n').append(getString(R.string.cal_candidate,
                CalibrationLabels.action(candidate.action()), CalibrationLabels.number(candidate.angle()),
                CalibrationLabels.number(candidate.threshold())));
        if (simulated == ControlSession.Screen.COMMENTS)
            lines.append('\n').append(getString(R.string.cal_scroll_velocity,
                    CalibrationLabels.pct(engine.commentVelocity())));
        liveReadout.setText(lines);
    }

    private void append(long at, String label) {
        if (events.size() >= EVENT_LIMIT) events.removeLast();
        events.addFirst(getString(R.string.cal_trace, CalibrationLabels.number((at - entryAt) / 1000f), label));
        history.setText(String.join("\n", events));
    }
}
