package io.github.celozis.kzscrolling;

import android.graphics.Bitmap;
import android.graphics.PointF;
import android.graphics.Rect;
import android.media.Image;
import androidx.annotation.OptIn;
import androidx.camera.core.ExperimentalGetImage;
import androidx.camera.core.ImageProxy;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;
import com.google.mlkit.vision.face.FaceLandmark;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** Only local ML Kit inference. The preview optionally receives the same analyzed frame. */
final class FacePipeline implements AutoCloseable {
    enum Tracking { ONE_FACE, NO_FACE, MULTIPLE_FACES, ANGLE, NO_IMAGE }
    record Sample(ControlSession.Pose pose, Tracking tracking, Rect face,
                  List<PointF> points, Bitmap preview, int rotation) {}

    private final FaceDetector detector = FaceDetection.getClient(new FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .build());
    private volatile boolean closed;

    @OptIn(markerClass = ExperimentalGetImage.class)
    void analyze(ImageProxy frame, boolean render, Executor delivery,
                 Consumer<Sample> done, Consumer<Exception> failed) {
        if (closed) {
            frame.close();
            return;
        }
        Image image = frame.getImage();
        if (image == null) {
            frame.close();
            delivery.execute(() -> { if (!closed) done.accept(new Sample(null, Tracking.NO_IMAGE, null, java.util.Collections.emptyList(), null, 0)); });
            return;
        }
        try {
            int rotation = frame.getImageInfo().getRotationDegrees();
            detector.process(InputImage.fromMediaImage(image, rotation)).addOnCompleteListener(Runnable::run, result -> {
                Sample sample = null;
                Exception failure = null;
                try {
                    if (!closed) {
                        if (result.isSuccessful()) {
                            List<Face> faces = result.getResult();
                            Bitmap preview = render ? frame.toBitmap() : null;
                            sample = extract(faces, preview, rotation, render);
                        } else {
                            failure = result.getException() == null
                                    ? new IllegalStateException("Face detection canceled") : result.getException();
                        }
                    }
                } catch (RuntimeException error) {
                    failure = error;
                } finally {
                    frame.close();
                }
                Sample delivered = sample;
                Exception problem = failure;
                if (delivered != null || problem != null) delivery.execute(() -> {
                    if (closed) {
                        if (delivered != null && delivered.preview() != null) delivered.preview().recycle();
                    } else if (problem != null) {
                        failed.accept(problem);
                    } else {
                        done.accept(delivered);
                    }
                });
            });
        } catch (RuntimeException error) {
            frame.close();
            delivery.execute(() -> { if (!closed) failed.accept(error); });
        }
    }

    private static Sample extract(List<Face> faces, Bitmap preview, int rotation, boolean render) {
        if (faces.size() != 1) {
            return new Sample(null, faces.isEmpty() ? Tracking.NO_FACE : Tracking.MULTIPLE_FACES,
                    null, java.util.Collections.emptyList(), preview, rotation);
        }
        Face face = faces.get(0);
        // Yaw is measured from the camera's point of view. The mirror affects display only.
        ControlSession.Pose pose = Math.abs(face.getHeadEulerAngleY()) <= 50f && Math.abs(face.getHeadEulerAngleZ()) <= 25f
                ? new ControlSession.Pose(face.getHeadEulerAngleX(), -face.getHeadEulerAngleY(),
                        probability(face.getLeftEyeOpenProbability()), probability(face.getRightEyeOpenProbability()))
                : null;
        List<PointF> points = new ArrayList<>();
        if (render) {
            for (FaceLandmark landmark : face.getAllLandmarks()) {
                PointF p = landmark.getPosition();
                points.add(new PointF(p.x, p.y));
            }
        }
        return new Sample(pose, pose == null ? Tracking.ANGLE : Tracking.ONE_FACE,
                render ? new Rect(face.getBoundingBox()) : null, points, preview, rotation);
    }

    private static float probability(Float probability) { return probability == null ? Float.NaN : probability; }

    @Override public void close() {
        closed = true;
        detector.close();
    }
}
