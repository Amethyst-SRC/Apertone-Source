package com.miuicam.recorder.camprobe;

import android.app.Activity;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Bundle;
import android.util.Log;
import android.util.SizeF;
import android.view.WindowManager;

import java.io.FileWriter;
import java.io.IOException;

/**
 * Dumps every camera's geometry so an ultra-wide can be identified by field of
 * view rather than by guessing a camera id.
 *
 * <p>Why this exists: {@code dumpsys media.camera} nests per-device blocks and
 * only exposes focal length in text form for one of them, so it cannot be
 * parsed reliably. {@link CameraCharacteristics} is the authoritative source.
 *
 * <p>Output goes to logcat (tag {@code MCAM_PROBE}) and to
 * {@code /sdcard/camprobe.txt}, one line per camera so it can be diffed between
 * devices:
 *
 * <pre>
 * id=0 facing=BACK focal=6.720 sensor=5.760x4.290 hfov=46.40 eq35=36.00 aperture=1.80
 * </pre>
 *
 * <p>The ultra-wide is the BACK camera with the LARGEST hfov (equivalently the
 * shortest equivalent focal length). A zoom ratio below 1.0 can only be
 * honoured by switching to such a camera; there is no digital way to widen a
 * lens beyond its own field of view.
 */
public class CamProbe extends Activity {
    private static final String TAG = "MCAM_PROBE";
    private static final String OUT_PATH = "/sdcard/camprobe.txt";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        StringBuilder sb = new StringBuilder();
        try {
            CameraManager cm = (CameraManager) getSystemService(CAMERA_SERVICE);
            String[] ids = cm.getCameraIdList();
            sb.append("getCameraIdList() count = ").append(ids.length).append('\n');
            sb.append("getCameraIdList() = ")
                    .append(java.util.Arrays.toString(ids)).append('\n');

            sb.append("probing ").append(ids.length).append(" id(s)\n");

            for (String id : ids) {
                CameraCharacteristics c = cm.getCameraCharacteristics(id);
                Integer facing = c.get(CameraCharacteristics.LENS_FACING);
                float[] focals =
                        c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
                SizeF phys = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
                float[] apertures =
                        c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES);

                String facingName = "?";
                if (facing != null) {
                    if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                        facingName = "BACK";
                    } else if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
                        facingName = "FRONT";
                    } else {
                        facingName = "EXTERNAL";
                    }
                }

                float f = (focals != null && focals.length > 0) ? focals[0] : 0f;
                float w = phys == null ? 0f : phys.getWidth();
                float h = phys == null ? 0f : phys.getHeight();
                double hfov = (w > 0 && f > 0)
                        ? Math.toDegrees(2.0 * Math.atan(w / (2.0 * f))) : 0.0;
                // 35mm-equivalent focal length against a 36mm full-frame width.
                double eq35 = (w > 0) ? f * 36.0 / w : 0.0;
                float ap = (apertures != null && apertures.length > 0) ? apertures[0] : 0f;

                String line = String.format(java.util.Locale.US,
                        "id=%s facing=%s focal=%.3f sensor=%.3fx%.3f "
                                + "hfov=%.2f eq35=%.2f aperture=%.2f",
                        id, facingName, f, w, h, hfov, eq35, ap);
                Log.i(TAG, line);
                sb.append(line).append('\n');
            }
        } catch (Exception e) {
            sb.append("ERROR ").append(e).append('\n');
            Log.e(TAG, "probe failed", e);
        }

        try (FileWriter fw = new FileWriter(OUT_PATH, false)) {
            fw.write(sb.toString());
        } catch (IOException e) {
            Log.e(TAG, "write failed", e);
        }
    }
}
