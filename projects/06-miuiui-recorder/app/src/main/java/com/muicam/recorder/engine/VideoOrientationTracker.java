package com.miuicam.recorder.engine;

import android.app.Activity;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.util.Log;
import android.view.Display;

/** Samples the physical pose while the camera activity is in the foreground. */
public final class VideoOrientationTracker implements SensorEventListener {
    private static final String TAG = "MCAM_Orientation";
    private static final int[] SOURCES = {
            Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_ROTATION_VECTOR,
            Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER
    };

    private final SensorManager sensors;
    private final VideoOrientation orientation;
    private final Display display;
    private final Runnable onPoseChanged;
    private final float[] rotationMatrix = new float[9];
    private Sensor active;

    public VideoOrientationTracker(Activity activity, Runnable onPoseChanged) {
        sensors = activity.getSystemService(SensorManager.class);
        display = activity.getWindowManager().getDefaultDisplay();
        Display.Mode mode = display.getMode();
        orientation = new VideoOrientation(mode.getPhysicalWidth() > mode.getPhysicalHeight());
        this.onPoseChanged = onPoseChanged;
    }

    public void start() {
        if (sensors == null || active != null) return;
        for (int type : SOURCES) {
            Sensor sensor = sensors.getDefaultSensor(type);
            if (sensor != null && sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)) {
                active = sensor;
                Log.i(TAG, "Pose sensor: " + sensor.getStringType());
                return;
            }
        }
    }

    public void stop() {
        if (active != null) {
            sensors.unregisterListener(this);
            active = null;
        }
        orientation.clearCandidate();
    }

    /** Use the current stable pose for stills, never the last landscape from a video. */
    public int photoPoseDegrees() { return orientation.pose(); }

    public int lastLandscapeDegrees() { return orientation.lastLandscape(); }

    public int controlsRotationDegrees(Integer recordingPose) {
        int pose = recordingPose == null ? orientation.pose() : recordingPose;
        return VideoOrientation.controlsRotation(pose, display.getRotation() * 90);
    }

    @Override public void onSensorChanged(SensorEvent event) {
        if (event.sensor != active) return;
        int type = event.sensor.getType();
        int before = orientation.lastLandscape();
        int previousPose = orientation.pose();
        if (type == Sensor.TYPE_GAME_ROTATION_VECTOR || type == Sensor.TYPE_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values);
            // The last row expresses world up in the device's physical axes.
            orientation.update(rotationMatrix[6], rotationMatrix[7], rotationMatrix[8], event.timestamp);
        } else {
            float x = event.values[0], y = event.values[1], z = event.values[2];
            float magnitude = x * x + y * y + z * z;
            if (type == Sensor.TYPE_ACCELEROMETER && !(magnitude >= 56 && magnitude <= 144)) {
                orientation.clearCandidate();
                return;
            }
            orientation.update(x, y, z, event.timestamp);
        }
        if (before != orientation.lastLandscape())
            Log.i(TAG, "Landscape confirmed: " + orientation.lastLandscape());
        if (previousPose != orientation.pose()) onPoseChanged.run();
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
