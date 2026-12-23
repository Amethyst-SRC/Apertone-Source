package com.miuicam.recorder.engine;

import android.content.Context;
import android.hardware.camera2.*;
import android.hardware.camera2.params.TonemapCurve;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import com.miuicam.recorder.BuildConfig;
import org.json.JSONObject;
import java.io.File;
import java.util.Arrays;

/** Debug-only opt-in via run-as. No images, addresses, audio or vendor metadata logged. */
final class CameraBench {
    private static final String TAG = "CamBench";
    final boolean testGl;
    private long last, firstNs, firstFrame;
    private boolean wasRecording;
    private CameraCaptureSession previous;

    static CameraBench open(Context app) {
        if (!BuildConfig.DEBUG) return null;
        File flag = new File(app.getFilesDir(), "camera-benchmark");
        if (!flag.isFile()) return null;
        try (java.io.BufferedReader in = new java.io.BufferedReader(new java.io.FileReader(flag))) {
            String mode = in.readLine();
            if ("observe".equals(mode) || "gl".equals(mode)) return new CameraBench("gl".equals(mode));
        } catch (Exception e) { Log.w(TAG, "diagnostics disabled"); }
        return null;
    }

    private CameraBench(boolean gl) { testGl = gl; }

    void capabilities(CameraManager cm) {
        try {
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics c = cm.getCameraCharacteristics(id);
                JSONObject j = new JSONObject().put("id", id)
                    .put("facing", c.get(CameraCharacteristics.LENS_FACING))
                    .put("focal", Arrays.toString(c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)))
                    .put("apertures", Arrays.toString(c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)))
                    .put("shading", Arrays.toString(c.get(CameraCharacteristics.SHADING_AVAILABLE_MODES)))
                    .put("nr", Arrays.toString(c.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)))
                    .put("edge", Arrays.toString(c.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES)))
                    .put("tone", Arrays.toString(c.get(CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES)))
                    .put("capabilities", Arrays.toString(c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)));
                if (Build.VERSION.SDK_INT >= 28) j.put("physicalIds", c.getPhysicalCameraIds().toString());
                if (Build.VERSION.SDK_INT >= 33) {
                    android.hardware.camera2.params.DynamicRangeProfiles profiles =
                        c.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES);
                    if (profiles != null) j.put("dynamicProfiles", profiles.getSupportedProfiles().toString());
                }
                Log.i(TAG, "caps " + j);
            }
        } catch (Exception e) { Log.w(TAG, "incomplete characteristics"); }
    }

    private static Object format(Object value) {
        if (value == null) return JSONObject.NULL;
        if (value instanceof TonemapCurve) {
            TonemapCurve t = (TonemapCurve)value;
            StringBuilder b = new StringBuilder();
            for (int channel = 0; channel < 3; channel++) {
                int count = t.getPointCount(channel);
                b.append(count).append(':');
                for (int i = 0; i < count; i += Math.max(1, (count + 6) / 7)) b.append(t.getPoint(channel, i));
            }
            return b.toString();
        }
        return value.toString();
    }

    private static <T> void pair(JSONObject j, CaptureRequest q, CaptureResult r,
            CaptureRequest.Key<T> k, CaptureResult.Key<T> v) throws Exception {
        Object a = null, b = null;
        try { a = q.get(k); } catch (RuntimeException ignored) {}
        try { b = r.get(v); } catch (RuntimeException ignored) {}
        j.put(k.getName(), new org.json.JSONArray().put(format(a)).put(format(b)));
    }

    void frame(CameraCaptureSession session, CaptureRequest q, TotalCaptureResult r,
               String id, boolean recording, android.util.Size preview, android.util.Size video,
               boolean jpeg, boolean gl, int fps, int dataSpace) {
        long now = SystemClock.uptimeMillis();
        boolean reset = session != previous || recording != wasRecording;
        if (!reset && now - last < 1100) return;
        previous = session; wasRecording = recording; last = now;
        try {
            Long ns = r.get(CaptureResult.SENSOR_TIMESTAMP);
            long number = r.getFrameNumber();
            JSONObject j = new JSONObject().put("id", id).put("recording", recording)
                .put("previewDataSpace", Integer.toHexString(dataSpace))
                .put("frame", number).put("sensorNs", ns).put("targetFps", fps)
                .put("previewOES", preview.toString()).put("jpegSurface", jpeg)
                .put("dynamicRangeRequest", "default SDR")
                .put("video", recording ? video + (gl ? " GL" : " direct") : "off");
            if (ns != null && !reset && firstNs > 0 && ns > firstNs)
                j.put("sensorFps", (number-firstFrame)*1e9/(ns-firstNs));
            firstNs = ns == null ? 0 : ns; firstFrame = number;
            j.put("ae", format(r.get(CaptureResult.CONTROL_AE_STATE)));
            j.put("awb", format(r.get(CaptureResult.CONTROL_AWB_STATE)));
            j.put("af", format(r.get(CaptureResult.CONTROL_AF_STATE)));
            if (Build.VERSION.SDK_INT >= 29)
                j.put("activePhysical", format(r.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID)));
            pair(j,q,r,CaptureRequest.SENSOR_EXPOSURE_TIME,CaptureResult.SENSOR_EXPOSURE_TIME);
            pair(j,q,r,CaptureRequest.SENSOR_SENSITIVITY,CaptureResult.SENSOR_SENSITIVITY);
            pair(j,q,r,CaptureRequest.SENSOR_FRAME_DURATION,CaptureResult.SENSOR_FRAME_DURATION);
            pair(j,q,r,CaptureRequest.LENS_APERTURE,CaptureResult.LENS_APERTURE);
            pair(j,q,r,CaptureRequest.LENS_FOCAL_LENGTH,CaptureResult.LENS_FOCAL_LENGTH);
            pair(j,q,r,CaptureRequest.LENS_FOCUS_DISTANCE,CaptureResult.LENS_FOCUS_DISTANCE);
            pair(j,q,r,CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,CaptureResult.CONTROL_AE_TARGET_FPS_RANGE);
            pair(j,q,r,CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION);
            pair(j,q,r,CaptureRequest.CONTROL_AE_MODE,CaptureResult.CONTROL_AE_MODE);
            pair(j,q,r,CaptureRequest.CONTROL_AF_MODE,CaptureResult.CONTROL_AF_MODE);
            pair(j,q,r,CaptureRequest.CONTROL_AWB_MODE,CaptureResult.CONTROL_AWB_MODE);
            pair(j,q,r,CaptureRequest.CONTROL_AWB_LOCK,CaptureResult.CONTROL_AWB_LOCK);
            pair(j,q,r,CaptureRequest.CONTROL_MODE,CaptureResult.CONTROL_MODE);
            pair(j,q,r,CaptureRequest.CONTROL_CAPTURE_INTENT,CaptureResult.CONTROL_CAPTURE_INTENT);
            pair(j,q,r,CaptureRequest.COLOR_CORRECTION_MODE,CaptureResult.COLOR_CORRECTION_MODE);
            pair(j,q,r,CaptureRequest.COLOR_CORRECTION_GAINS,CaptureResult.COLOR_CORRECTION_GAINS);
            pair(j,q,r,CaptureRequest.COLOR_CORRECTION_TRANSFORM,CaptureResult.COLOR_CORRECTION_TRANSFORM);
            pair(j,q,r,CaptureRequest.TONEMAP_MODE,CaptureResult.TONEMAP_MODE);
            pair(j,q,r,CaptureRequest.NOISE_REDUCTION_MODE,CaptureResult.NOISE_REDUCTION_MODE);
            pair(j,q,r,CaptureRequest.EDGE_MODE,CaptureResult.EDGE_MODE);
            pair(j,q,r,CaptureRequest.SHADING_MODE,CaptureResult.SHADING_MODE);
            pair(j,q,r,CaptureRequest.HOT_PIXEL_MODE,CaptureResult.HOT_PIXEL_MODE);
            pair(j,q,r,CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE);
            pair(j,q,r,CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,CaptureResult.LENS_OPTICAL_STABILIZATION_MODE);
            if (Build.VERSION.SDK_INT >= 24)
                pair(j,q,r,CaptureRequest.CONTROL_POST_RAW_SENSITIVITY_BOOST,CaptureResult.CONTROL_POST_RAW_SENSITIVITY_BOOST);
            Log.i(TAG, "frame " + j);
            if (reset) {
                JSONObject curve = new JSONObject();
                pair(curve,q,r,CaptureRequest.TONEMAP_CURVE,CaptureResult.TONEMAP_CURVE);
                Log.i(TAG,"curve " + curve);
            }
        } catch (Exception e) { Log.w(TAG, "metadata unavailable: " + e.getClass().getSimpleName()); }
    }
}
