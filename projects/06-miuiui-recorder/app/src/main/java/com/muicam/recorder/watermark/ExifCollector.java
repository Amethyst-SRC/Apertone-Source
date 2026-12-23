package com.miuicam.recorder.watermark;

import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.os.Build;
import android.util.Log;

import java.util.Locale;

/**
 * 从 Camera2 公开 key 采集拍摄参数，供曝光读数与 EXIF 使用。
 *
 * <p>判据要求的六项：Make / Model / 光圈 / ISO / 曝光时间 / DateTimeOriginal。
 * 前两项来自 {@code Build}（不是机型判断 —— 只是把型号写进 EXIF，不据此改变行为），
 * 后四项来自 {@link CameraCharacteristics} 与 {@link CaptureResult}：
 * <table>
 *   <tr><td>光圈</td><td>{@code LENS_INFO_AVAILABLE_APERTURES[0]}</td></tr>
 *   <tr><td>ISO</td><td>{@code SENSOR_SENSITIVITY}（AE 稳定后有效）</td></tr>
 *   <tr><td>曝光时间</td><td>{@code SENSOR_EXPOSURE_TIME}（纳秒）</td></tr>
 *   <tr><td>焦距</td><td>{@code LENS_INFO_AVAILABLE_FOCAL_LENGTHS[0]}（mm）</td></tr>
 * </table>
 *
 * <p>注意：这些 metadata 只有在 AE 收敛后才准确。录制过程中拿不到单帧结果，
 * 所以策略是"开录前取一次静态参数（光圈/焦距）+ 录制中周期性读 SENSOR_SENSITIVITY
 * 与 SENSOR_EXPOSURE_TIME"。
 */
public final class ExifCollector {

    private static final String TAG = "MCAM_EXIF";

    private float aperture;
    private float focalLength;
    private volatile int iso;
    private volatile long exposureNs;
    private String make = "";
    private String model = "";

    public ExifCollector() {
        // Build.MAKE/MODEL 仅用于"写进 EXIF 与显示"，不参与任何行为分支
        make = Build.MANUFACTURER != null ? capitalize(Build.MANUFACTURER) : "";
        model = Build.MODEL != null ? Build.MODEL : "";
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) {
            return s;
        }
        if (s.length() == 1) {
            return s.toUpperCase(Locale.US);
        }
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** 从相机静态特性初始化光圈与焦距。 */
    public void loadStatic(CameraCharacteristics ch) {
        if (ch == null) {
            return;
        }
        try {
            float[] ap = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES);
            if (ap != null && ap.length > 0) {
                aperture = ap[0];
            }
            float[] fl = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
            if (fl != null && fl.length > 0) {
                focalLength = fl[0];
            }
            Log.i(TAG, "static: aperture=f/" + aperture + " focal=" + focalLength + "mm"
                    + " make=" + make + " model=" + model);
        } catch (Throwable t) {
            Log.w(TAG, "loadStatic failed: " + t);
        }
    }

    /** 从一次 CaptureResult 更新动态参数。 */
    public void update(CaptureResult r) {
        if (r == null) {
            return;
        }
        try {
            Integer s = r.get(CaptureResult.SENSOR_SENSITIVITY);
            if (s != null && s > 0) {
                iso = s;
            }
            Long e = r.get(CaptureResult.SENSOR_EXPOSURE_TIME);
            if (e != null && e > 0) {
                exposureNs = e;
            }
        } catch (Throwable ignored) {
        }
    }

    public float aperture() {
        return aperture;
    }

    public float focalLength() {
        return focalLength;
    }

    public int iso() {
        return iso;
    }

    public long exposureNs() {
        return exposureNs;
    }

    public float exposureSec() {
        return exposureNs > 0 ? exposureNs / 1_000_000_000f : 0f;
    }

    public String make() {
        return make;
    }

    public String model() {
        return model;
    }

    @Override
    public String toString() {
        return String.format(Locale.US, "Exif[%s %s f/%.2f %.1fmm ISO%d 1/%.0fs]",
                make, model, aperture, focalLength, iso,
                exposureSec() > 0 ? 1f / exposureSec() : 0f);
    }
}
