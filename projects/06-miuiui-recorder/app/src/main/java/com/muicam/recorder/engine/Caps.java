package com.miuicam.recorder.engine;

import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaRecorder;
import android.os.Build;
import android.util.Log;
import android.util.Range;
import android.util.Size;
import android.view.Surface;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
/**
 * 能力探测：全部走公开 API（CameraCharacteristics / StreamConfigurationMap / MediaCodecList）。
 *
 * <p>纪律：任何"这台机器能不能 X"都必须由这里读出来的数值回答，
 * 不做机型判断、不读 vendor tag、不碰 hidden API。M2 的三机对照表就是本类输出的汇总。
 */
public final class Caps {

    private static final String TAG = "MCAM_CAPS";

    /** 一个候选录制尺寸 + 它的最小时长（决定上限帧率）。 */
    public static final class VideoSize {
        public final int width;
        public final int height;
        public final long minFrameDurationNs;

        VideoSize(int w, int h, long d) {
            width = w;
            height = h;
            minFrameDurationNs = d;
        }

        /** 由 minFrameDuration 反推该尺寸在硬件上可达到的最大帧率（上限）。 */
        public float maxFps() {
            return minFrameDurationNs > 0 ? 1_000_000_000f / minFrameDurationNs : 0f;
        }

        public String label() {
            return width + "x" + height;
        }

        @Override
        public String toString() {
            return String.format(Locale.US, "%s@<=%.1f", label(), maxFps());
        }
    }

    private Caps() {
    }

    // ------------------------------------------------------------ 相机基础

    /** Public recording endpoints, widest first. */
    public static java.util.List<String> backCamerasByFov(CameraManager cm) {
        java.util.List<String> ids = new java.util.ArrayList<>();
        java.util.List<double[]> scored = new java.util.ArrayList<>();
        try {
            java.util.LinkedHashSet<String> candidates = new java.util.LinkedHashSet<>();
            for (String id : cm.getCameraIdList()) {
                candidates.add(id);
            }

            for (String id : candidates) {
                CameraCharacteristics ch;
                try {
                    ch = cm.getCameraCharacteristics(id);
                } catch (Exception e) {
                    continue;
                }
                Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
                if (facing == null || facing != CameraCharacteristics.LENS_FACING_BACK) {
                    continue;
                }
                StreamConfigurationMap map =
                        ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                if (map == null || map.getOutputSizes(MediaRecorder.class) == null) {
                    continue;
                }
                float[] focals =
                        ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
                android.util.SizeF phys =
                        ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
                if (focals == null || focals.length == 0 || phys == null) {
                    continue;
                }
                double w = phys.getWidth();
                double f = focals[0];
                if (w <= 0 || f <= 0) {
                    continue;
                }
                double hfov = Math.toDegrees(2.0 * Math.atan(w / (2.0 * f)));
                scored.add(new double[]{hfov, f, ids.size()});
                ids.add(id);
                Log.i(TAG, "back camera id=" + id + " hfov=" + String.format(java.util.Locale.US,
                        "%.2f", hfov) + " focal=" + f + " eq35=" + String.format(
                        java.util.Locale.US, "%.2f", f * 36.0 / w));
            }
        } catch (Exception e) {
            Log.w(TAG, "backCamerasByFov failed", e);
        }
        // Sort by hfov descending without needing a comparator on parallel lists.
        java.util.List<String> out = new java.util.ArrayList<>();
        java.util.Collections.sort(scored, (a, b) -> Double.compare(b[0], a[0]));
        for (double[] s : scored) {
            out.add(ids.get((int) s[2]));
        }
        return out;
    }

    /**
     * Camera id that honours a zoom ratio below 1.0, i.e. an ultra-wide.
     *
     * @param ratio requested zoom, 1.0 = the main camera
     * @return the widest back camera if {@code ratio < 1.0} and it is at least
     *         {@link #ULTRAWIDE_MIN_HFOV} wide, otherwise null (no switch).
     */
    public static String pickCameraForZoom(CameraManager cm, double ratio) {
        if (ratio >= 1.0) {
            return null;
        }
        java.util.List<String> byFov = backCamerasByFov(cm);
        if (byFov.isEmpty()) {
            return null;
        }
        // backCamerasByFov is widest-first; only switch if the widest lens is
        // actually wider than a normal main camera. 80deg is a conservative
        // cut-off: a 25mm-equivalent main camera sits at ~71deg, an ultra-wide
        // at ~96deg. Requiring a real margin stops us from switching to a
        // duplicate of the main sensor and calling it a zoom-out.
        String widest = byFov.get(0);
        try {
            CameraCharacteristics ch = cm.getCameraCharacteristics(widest);
            float[] focals =
                    ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
            android.util.SizeF phys =
                    ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
            if (focals == null || phys == null) {
                return null;
            }
            double hfov = Math.toDegrees(
                    2.0 * Math.atan(phys.getWidth() / (2.0 * (double) focals[0])));
            if (hfov < ULTRAWIDE_MIN_HFOV) {
                Log.i(TAG, "zoom " + ratio + ": widest back camera " + widest
                        + " is only " + String.format(java.util.Locale.US, "%.1f", hfov)
                        + "deg, not an ultra-wide -- no switch");
                return null;
            }
            Log.i(TAG, "zoom " + ratio + ": ultra-wide camera=" + widest
                    + " hfov=" + String.format(java.util.Locale.US, "%.1f", hfov));
            return widest;
        } catch (Exception e) {
            Log.w(TAG, "pickCameraForZoom failed", e);
            return null;
        }
    }

    /** Minimum horizontal FOV for a lens to count as ultra-wide. */
    public static final double ULTRAWIDE_MIN_HFOV = 80.0;

    /** 找到第一颗"支持 Surface 输出且朝后"的相机；没有则退回任意一颗。 */
    public static String pickBackCameraId(CameraManager cm) throws Exception {
        String fallback = null;
        for (String id : cm.getCameraIdList()) {
            CameraCharacteristics ch = cm.getCameraCharacteristics(id);
            Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
            StreamConfigurationMap map =
                    ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map == null || map.getOutputSizes(MediaRecorder.class) == null) {
                continue;
            }
            if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                return id;
            }
            if (fallback == null) {
                fallback = id;
            }
        }
        return fallback;
    }

    /**
     * 从 Surface 可用尺寸里挑最接近 1080p 的（优先 1920x1080 精确命中）。
     * 只在"能出 Surface 的尺寸"里挑，避免选到只能出 JPEG 的尺寸。
     */
    public static Size pick1080p(CameraCharacteristics ch) {
        StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        if (map == null) {
            return new Size(1920, 1080);
        }
        Size[] sizes = map.getOutputSizes(MediaRecorder.class);
        if (sizes == null || sizes.length == 0) {
            sizes = map.getOutputSizes(Surface.class);
        }
        if (sizes == null || sizes.length == 0) {
            return new Size(1920, 1080);
        }
        for (Size s : sizes) {
            if (s.getWidth() == 1920 && s.getHeight() == 1080) {
                return s;
            }
        }
        // 没精确 1080p：取宽高比 16:9 且像素数最接近 1080p 的
        Size best = null;
        long target = 1920L * 1080L;
        for (Size s : sizes) {
            double ar = (double) s.getWidth() / s.getHeight();
            if (Math.abs(ar - 16.0 / 9.0) > 0.02) {
                continue;
            }
            if (best == null || Math.abs(s.getWidth() * (long) s.getHeight() - target)
                    < Math.abs(best.getWidth() * (long) best.getHeight() - target)) {
                best = s;
            }
        }
        return best != null ? best : sizes[0];
    }

    /** 该尺寸的 minFrameDuration（ns）；不支持则 0。 */
    public static long minFrameDurationNs(CameraCharacteristics ch, Size size) {
        StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        if (map == null) {
            return 0L;
        }
        try {
            long d = map.getOutputMinFrameDuration(MediaRecorder.class, size);
            if (d <= 0) {
                d = map.getOutputMinFrameDuration(Surface.class, size);
            }
            return d;
        } catch (Throwable t) {
            return 0L;
        }
    }

    /** AE 目标帧率区间列表（[下限, 上限] 对）。 */
    public static List<Range<Integer>> fpsRanges(CameraCharacteristics ch) {
        Range<Integer>[] arr = ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
        List<Range<Integer>> out = new ArrayList<>();
        if (arr != null) {
            out.addAll(Arrays.asList(arr));
        }
        // 不用 Comparator.comparingInt(Range::getUpper)：Range 自身实现 Comparable，
        // D8 8.13 在这种方法引用上会抛 "Unexpected type adjustment from java.lang.Comparable
        // to int"（dex 阶段硬失败）。显式 lambda + 拆箱比较可以绕开。
        java.util.Collections.sort(out, new java.util.Comparator<Range<Integer>>() {
            @Override
            public int compare(Range<Integer> a, Range<Integer> b) {
                Integer ua = a != null ? a.getUpper() : null;
                Integer ub = b != null ? b.getUpper() : null;
                int ia = ua != null ? ua.intValue() : 0;
                int ib = ub != null ? ub.intValue() : 0;
                return Integer.compare(ia, ib);
            }
        });
        return out;
    }

    /**
     * 是否可以在 1080p 上用 60fps。判据用两条公开信息交叉验证：
     * <ol>
     *   <li>AE 区间里有 upper>=60 的项（否则 HAL 不接受 60fps 请求）</li>
     *   <li>该尺寸 minFrameDuration <= 16.67ms（否则硬件来不及出帧）</li>
     * </ol>
     * 两条都满足才算"对本应用开放"。
     */
    public static boolean supports1080p60(CameraCharacteristics ch, Size size1080p) {
        boolean aeOk = false;
        for (Range<Integer> r : fpsRanges(ch)) {
            if (r.getUpper() != null && r.getUpper() >= 60) {
                aeOk = true;
                break;
            }
        }
        long d = minFrameDurationNs(ch, size1080p);
        boolean durOk = d > 0 && d <= 16_667_000L;
        Log.i(TAG, "1080p60 probe: aeRangeOk=" + aeOk + " minFrameDur=" + d + "ns durOk=" + durOk);
        return aeOk && durOk;
    }

    // ------------------------------------------------------------ 编码器

    /** 是否存在能编码指定 MIME 的硬件/软件编码器。 */
    public static boolean hasEncoder(String mime) {
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            for (MediaCodecInfo info : list.getCodecInfos()) {
                if (!info.isEncoder()) {
                    continue;
                }
                for (String t : info.getSupportedTypes()) {
                    if (t.equalsIgnoreCase(mime)) {
                        return true;
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "hasEncoder(" + mime + ") failed: " + t);
        }
        return false;
    }

    /** 该 MIME 下 1920x1080 的最大可支持帧率（由 videoCapabilities 得出），无则 0。 */
    public static int maxEncoderFps(String mime, int w, int h) {
        int best = 0;
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            for (MediaCodecInfo info : list.getCodecInfos()) {
                if (!info.isEncoder()) {
                    continue;
                }
                for (String t : info.getSupportedTypes()) {
                    if (!t.equalsIgnoreCase(mime)) {
                        continue;
                    }
                    MediaCodecInfo.VideoCapabilities vc = info.getCapabilitiesForType(t)
                            .getVideoCapabilities();
                    if (vc == null || !vc.isSizeSupported(w, h)) {
                        continue;
                    }
                    int fps = (int) vc.getSupportedFrameRatesFor(w, h).getUpper().intValue();
                    if (fps > best) {
                        best = fps;
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "maxEncoderFps failed: " + t);
        }
        return best;
    }

    // ------------------------------------------------------------ 报告

    /**
     * 当前显示旋转（0/90/180/270 度）。
     * 用 {@code Display.getRotation()}，不猜机型。需要 Context 拿 WindowManager。
     */
    public static int displayRotationDegrees(android.content.Context ctx) {
        try {
            android.view.WindowManager wm = (android.view.WindowManager)
                    ctx.getSystemService(android.content.Context.WINDOW_SERVICE);
            if (wm == null) {
                return -1;
            }
            android.view.Display d = wm.getDefaultDisplay();
            if (d == null) {
                return -1;
            }
            switch (d.getRotation()) {
                case android.view.Surface.ROTATION_90:
                    return 90;
                case android.view.Surface.ROTATION_180:
                    return 180;
                case android.view.Surface.ROTATION_270:
                    return 270;
                default:
                    return 0;
            }
        } catch (Throwable t) {
            return -1;
        }
    }

    /** 生成一份可直接贴进 docs 的多行能力报告。 */
    public static String report(CameraManager cm) {
        return report(cm, null);
    }

    /** @param ctx 可为 null；非空时报告里会带上当前显示旋转 */
    public static String report(CameraManager cm, android.content.Context ctx) {
        StringBuilder sb = new StringBuilder();
        sb.append("== Caps report (").append(Build.VERSION.RELEASE)
                .append(" / API ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("H.264 encoder: ").append(hasEncoder("video/avc"))
                .append("  1080p maxFps=").append(maxEncoderFps("video/avc", 1920, 1080)).append('\n');
        sb.append("HEVC  encoder: ").append(hasEncoder("video/hevc"))
                .append("  1080p maxFps=").append(maxEncoderFps("video/hevc", 1920, 1080)).append('\n');
        try {
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics ch = cm.getCameraCharacteristics(id);
                Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
                Integer hw = ch.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL);
                sb.append("-- camera ").append(id)
                        .append(" facing=").append(facing)
                        .append(" hwLevel=").append(hw).append('\n');
                sb.append("   AE fps ranges: ").append(fpsRanges(ch)).append('\n');
                StreamConfigurationMap map =
                        ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                if (map != null) {
                    Size[] sizes = map.getOutputSizes(MediaRecorder.class);
                    if (sizes != null) {
                        List<VideoSize> vs = new ArrayList<>();
                        for (Size s : sizes) {
                            vs.add(new VideoSize(s.getWidth(), s.getHeight(),
                                    minFrameDurationNs(ch, s)));
                        }
                        java.util.Collections.sort(vs, (a, b) -> Long.compare(
                                (long) b.width * b.height, (long) a.width * a.height));
                        sb.append("   recorder sizes (top 8): ");
                        for (int i = 0; i < Math.min(8, vs.size()); i++) {
                            if (i > 0) {
                                sb.append(", ");
                            }
                            sb.append(vs.get(i));
                        }
                        sb.append('\n');
                    }
                }
                Size s1080 = pick1080p(ch);
                sb.append("   picked=").append(s1080)
                        .append(" minFrameDur=").append(minFrameDurationNs(ch, s1080)).append("ns")
                        .append("  supports1080p60=").append(supports1080p60(ch, s1080))
                        .append('\n');
                Integer so = ch.get(CameraCharacteristics.SENSOR_ORIENTATION);
                sb.append("   sensorOrientation=").append(so)
                        .append("  displayRotation=")
                        .append(ctx != null ? displayRotationDegrees(ctx) : -1).append('\n');
                float[] ap = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES);
                sb.append("   apertures=").append(ap != null ? Arrays.toString(ap) : "null")
                        .append('\n');
            }
        } catch (Throwable t) {
            sb.append("!! report failed: ").append(t).append('\n');
        }
        return sb.toString();
    }
}
