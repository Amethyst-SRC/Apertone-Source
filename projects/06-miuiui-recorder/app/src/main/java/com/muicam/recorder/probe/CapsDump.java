package com.miuicam.recorder.probe;

import android.app.Activity;
import android.content.Context;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.util.Range;
import android.util.Size;
import android.view.Surface;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * M2 能力探测：把每台机器"能不能录什么"的结论固化成一份 JSON。
 *
 * <p>全部来自公开 API，不做机型判断：
 * <ul>
 *   <li>{@code CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL} → Camera2 level</li>
 *   <li>{@code CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES} → HAL 接受哪些帧率请求</li>
 *   <li>{@code SCALER_STREAM_CONFIGURATION_MAP} 的 minFrameDuration → 硬件出帧能力</li>
 *   <li>{@code MediaCodecList} 的 VideoCapabilities → 编码器能否跟上</li>
 * </ul>
 *
 * <p>输出路径：{@code /sdcard/Android/data/com.miuicam.recorder/files/caps.json}
 * （adb pull 即可，无需 root）。同时写一份人类可读的 {@code caps.txt}。
 *
 * <p>触发起见 {@link CapsDumpActivity} 的 adb 命令注释。
 */
public final class CapsDump {

    private static final String TAG = "MCAM_CAPDUMP";

    private CapsDump() {
    }

    public static final String JSON_NAME = "caps.json";
    public static final String TEXT_NAME = "caps.txt";

    /** 生成并落盘，返回 JSON 文本（失败返回带 error 字段的 JSON）。 */
    public static String dump(Context ctx) {
        Context app = ctx.getApplicationContext();
        StringBuilder json = new StringBuilder(4096);
        StringBuilder txt = new StringBuilder(4096);
        try {
            json.append("{\n");
            appendHeader(app, json, txt);
            appendCodecs(json, txt);
            appendCameras(app, json, txt);
            json.append("  \"generatedAt\": ").append(System.currentTimeMillis()).append('\n');
            json.append("}\n");
            txt.append("\nEND\n");
        } catch (Throwable t) {
            Log.e(TAG, "dump failed", t);
            json.setLength(0);
            json.append("{\"error\":\"").append(esc(String.valueOf(t))).append("\"}\n");
        }
        write(app, JSON_NAME, json.toString());
        write(app, TEXT_NAME, txt.toString());
        Log.i(TAG, "caps dumped:\n" + txt);
        return json.toString();
    }

    private static void appendHeader(Context app, StringBuilder j, StringBuilder t) {
        j.append("  \"device\": {\n");
        j.append("    \"model\": \"").append(esc(Build.MODEL)).append("\",\n");
        j.append("    \"manufacturer\": \"").append(esc(Build.MANUFACTURER)).append("\",\n");
        j.append("    \"device\": \"").append(esc(Build.DEVICE)).append("\",\n");
        j.append("    \"sdkInt\": ").append(Build.VERSION.SDK_INT).append(",\n");
        j.append("    \"release\": \"").append(esc(Build.VERSION.RELEASE)).append("\",\n");
        j.append("    \"abi\": \"").append(esc(Build.SUPPORTED_ABIS[0])).append("\"\n");
        j.append("  },\n");

        t.append("device=").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append("  android=").append(Build.VERSION.RELEASE)
                .append("  api=").append(Build.VERSION.SDK_INT)
                .append("  abi=").append(Build.SUPPORTED_ABIS[0]).append('\n');
    }

    private static void appendCodecs(StringBuilder j, StringBuilder t) {
        j.append("  \"codecs\": {\n");
        t.append("\n[codecs]\n");
        String[] mimes = {"video/avc", "video/hevc", "video/av01", "video/x-vnd.on2.vp9",
                "audio/mp4a-latm"};
        for (int i = 0; i < mimes.length; i++) {
            String mime = mimes[i];
            List<String> names = new ArrayList<>();
            int maxFps1080 = 0;
            boolean hwOnly = false;
            try {
                MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
                for (MediaCodecInfo info : list.getCodecInfos()) {
                    if (!info.isEncoder()) {
                        continue;
                    }
                    for (String type : info.getSupportedTypes()) {
                        if (!type.equalsIgnoreCase(mime)) {
                            continue;
                        }
                        names.add(info.getName());
                        if (!mime.startsWith("audio/")) {
                            MediaCodecInfo.VideoCapabilities vc =
                                    info.getCapabilitiesForType(type).getVideoCapabilities();
                            if (vc != null && vc.isSizeSupported(1920, 1080)) {
                                int f = vc.getSupportedFrameRatesFor(1920, 1080)
                                        .getUpper().intValue();
                                if (f > maxFps1080) {
                                    maxFps1080 = f;
                                }
                            }
                        }
                    }
                }
            } catch (Throwable e) {
                Log.w(TAG, "codec scan failed for " + mime + ": " + e);
            }
            j.append("    \"").append(mime).append("\": {")
                    .append("\"available\": ").append(!names.isEmpty())
                    .append(", \"encoders\": ").append(names.size())
                    .append(", \"maxFps1080p\": ").append(maxFps1080)
                    .append("}");
            j.append(i < mimes.length - 1 ? ",\n" : "\n");
            t.append(String.format(Locale.US, "  %-22s available=%-5s encoders=%d 1080pMaxFps=%d%n",
                    mime, !names.isEmpty(), names.size(), maxFps1080));
        }
        j.append("  },\n");
    }

    private static void appendCameras(Context app, StringBuilder j, StringBuilder t) {
        CameraManager cm = (CameraManager) app.getSystemService(Context.CAMERA_SERVICE);
        j.append("  \"cameras\": [\n");
        t.append("\n[cameras]\n");
        try {
            String[] ids = cm.getCameraIdList();
            for (int ci = 0; ci < ids.length; ci++) {
                String id = ids[ci];
                CameraCharacteristics ch = cm.getCameraCharacteristics(id);
                Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
                Integer level = ch.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL);

                // AE 帧率区间
                List<Range<Integer>> fpsRanges = new ArrayList<>();
                Range<Integer>[] arr =
                        ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
                if (arr != null) {
                    for (Range<Integer> r : arr) {
                        if (r != null) {
                            fpsRanges.add(r);
                        }
                    }
                }
                // 去重（有的 HAL 会重复给同一区间）
                List<String> fpsUniq = new ArrayList<>();
                int maxAeFps = 0;
                for (Range<Integer> r : fpsRanges) {
                    String s = "[" + r.getLower() + "," + r.getUpper() + "]";
                    if (!fpsUniq.contains(s)) {
                        fpsUniq.add(s);
                    }
                    if (r.getUpper() != null && r.getUpper() > maxAeFps) {
                        maxAeFps = r.getUpper();
                    }
                }

                j.append("    {\n");
                j.append("      \"id\": \"").append(esc(id)).append("\",\n");
                j.append("      \"facing\": ").append(facing).append(",\n");
                j.append("      \"hwLevel\": ").append(level).append(",\n");
                j.append("      \"hwLevelName\": \"").append(hwLevelName(level)).append("\",\n");
                j.append("      \"aeFpsRanges\": [");
                for (int i = 0; i < fpsUniq.size(); i++) {
                    j.append(i > 0 ? "," : "").append('"').append(fpsUniq.get(i)).append('"');
                }
                j.append("],\n");
                j.append("      \"maxAeFps\": ").append(maxAeFps).append(",\n");

                t.append("  camera ").append(id)
                        .append(" facing=").append(facing)
                        .append(" level=").append(hwLevelName(level))
                        .append(" aeFps=").append(fpsUniq)
                        .append(" maxAeFps=").append(maxAeFps).append('\n');

                // 分辨率 × minFrameDuration
                j.append("      \"sizes\": [\n");
                StreamConfigurationMap map = ch.get(
                        CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                List<Size> sizes = new ArrayList<>();
                if (map != null) {
                    Size[] rec = map.getOutputSizes(android.media.MediaRecorder.class);
                    if (rec == null) {
                        rec = map.getOutputSizes(Surface.class);
                    }
                    if (rec != null) {
                        for (Size s : rec) {
                            sizes.add(s);
                        }
                    }
                }
                // 按像素降序
                java.util.Collections.sort(sizes, (a, b) -> Long.compare(
                        (long) b.getWidth() * b.getHeight(),
                        (long) a.getWidth() * a.getHeight()));

                boolean firstJson = true;
                Long minDur1080 = null;
                Long minDur4k = null;
                for (Size s : sizes) {
                    long dur = 0;
                    try {
                        dur = map.getOutputMinFrameDuration(
                                android.media.MediaRecorder.class, s);
                        if (dur <= 0) {
                            dur = map.getOutputMinFrameDuration(Surface.class, s);
                        }
                    } catch (Throwable ignored) {
                    }
                    if (s.getWidth() == 1920 && s.getHeight() == 1080) {
                        minDur1080 = dur;
                    }
                    if (s.getWidth() == 3840 && s.getHeight() == 2160) {
                        minDur4k = dur;
                    }
                    double maxFps = dur > 0 ? 1_000_000_000.0 / dur : 0;
                    j.append(firstJson ? "" : ",\n");
                    firstJson = false;
                    j.append(String.format(Locale.US,
                            "        {\"w\":%d,\"h\":%d,\"minFrameDurNs\":%d,\"maxFps\":%.2f}",
                            s.getWidth(), s.getHeight(), dur, maxFps));
                }
                j.append("\n      ],\n");

                // 1080p60 结论：AE 允许 60 且 1080p 的 minFrameDuration <= 16.667ms
                boolean ae60 = maxAeFps >= 60;
                boolean dur60 = minDur1080 != null && minDur1080 > 0
                        && minDur1080 <= 16_667_000L;
                boolean rec1080p60 = ae60 && dur60;
                j.append("      \"fps60\": {\"aeAllows\": ").append(ae60)
                        .append(", \"hardwareAllows\": ").append(dur60)
                        .append(", \"available\": ").append(rec1080p60).append("},\n");

                // 4K60
                boolean dur4k60 = minDur4k != null && minDur4k > 0 && minDur4k <= 16_667_000L;
                j.append("      \"fps60_4k\": {\"aeAllows\": ").append(ae60)
                        .append(", \"hardwareAllows\": ").append(dur4k60)
                        .append(", \"available\": ").append(ae60 && dur4k60).append("},\n");

                float[] ap = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES);
                j.append("      \"apertures\": [");
                if (ap != null) {
                    for (int i = 0; i < ap.length; i++) {
                        j.append(i > 0 ? "," : "").append(ap[i]);
                    }
                }
                j.append("],\n");

                Size best = pick1080p(ch);
                j.append("      \"pickedSize\": \"").append(best.getWidth()).append('x')
                        .append(best.getHeight()).append("\"\n");

                t.append(String.format(Locale.US,
                        "    1080p minFrameDur=%s ns (hardwareAllows60=%s)  "
                                + "4K minFrameDur=%s ns  -> 1080p60 available=%s%n",
                        minDur1080, dur60, minDur4k, rec1080p60));
                t.append("    sizes(top6)=");
                for (int i = 0; i < Math.min(6, sizes.size()); i++) {
                    if (i > 0) {
                        t.append(", ");
                    }
                    t.append(sizes.get(i).getWidth()).append('x')
                            .append(sizes.get(i).getHeight());
                }
                t.append('\n');

                j.append("    }").append(ci < ids.length - 1 ? "," : "").append('\n');
            }
        } catch (Throwable e) {
            Log.e(TAG, "camera scan failed", e);
            j.append("    {\"error\": \"").append(esc(String.valueOf(e))).append("\"}\n");
        }
        j.append("  ],\n");
    }

    private static Size pick1080p(CameraCharacteristics ch) {
        StreamConfigurationMap map = ch.get(
                CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        if (map == null) {
            return new Size(1920, 1080);
        }
        Size[] sizes = map.getOutputSizes(android.media.MediaRecorder.class);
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

    private static String hwLevelName(Integer level) {
        if (level == null) {
            return "UNKNOWN";
        }
        switch (level) {
            case CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY:
                return "LEGACY";
            case CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED:
                return "LIMITED";
            case CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL:
                return "FULL";
            case CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3:
                return "LEVEL_3";
            case CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL:
                return "EXTERNAL";
            default:
                return String.valueOf(level);
        }
    }

    private static void write(Context app, String name, String content) {
        try {
            File dir = app.getExternalFilesDir(null);
            if (dir == null) {
                dir = app.getFilesDir();
            }
            if (!dir.exists() && !dir.mkdirs()) {
                Log.w(TAG, "mkdirs failed: " + dir);
            }
            File f = new File(dir, name);
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write(content.getBytes("UTF-8"));
                fos.getFD().sync();
            }
            Log.i(TAG, "wrote " + f + " (" + f.length() + " B)");
        } catch (Throwable t) {
            Log.e(TAG, "write " + name + " failed", t);
        }
    }

    private static String esc(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
