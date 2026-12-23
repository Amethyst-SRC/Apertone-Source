package com.miuicam.recorder.engine;

import android.content.Context;
import android.hardware.usb.UsbDevice;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import java.io.File;
import java.util.List;
import java.util.Locale;

import io.uac.core.UacManager;
import io.uac.core.UacNative;
import io.uac.core.UacWavWriter;

/**
 * UAC 直采封装：录像期间从 USB 麦克风直接取 PCM，落无损 WAV。
 *
 * <p>链路（全部公开 API + libusb usbfs，不经 AudioFlinger / USB Audio HAL）：
 * <pre>
 * UsbManager.openDevice → getFileDescriptor
 *   → libusb_wrap_sys_device → 自解析 UAC1/UAC2 描述符
 *   → SET_CUR 采样率 → iso IN URB 环 → 环形缓冲
 *   → 16-bit signed LE 交错 PCM → native WAV 直写
 * </pre>
 *
 * <p>设计纪律：
 * <ul>
 *   <li>不写 VID/PID 表、不做机型判断 —— 能不能用只看 {@code listAudioInputDevices()} 的
 *       描述符解析结果；</li>
 *   <li>任何失败都只是"这一段没有直采音轨"，绝不阻断录像；</li>
 *   <li>线程模型：{@link #start} / {@link #stop} 在相机线程调用（&lt;100ms），
 *       读循环跑在自建 HandlerThread。</li>
 * </ul>
 */
public final class UacCapture {

    private static final String TAG = "MCAM_UAC";

    /** 一次直采的结果。 */
    public static final class Result {
        public final File wav;
        public final int sampleRate;
        public final int channels;
        public final long frames;
        public final long droppedBytes;
        public final long startedAtNanos;
        public final String nativeStats;

        Result(File wav, int rate, int ch, long frames, long dropped, long startedAt,
               String stats) {
            this.wav = wav;
            this.sampleRate = rate;
            this.channels = ch;
            this.frames = frames;
            this.droppedBytes = dropped;
            this.startedAtNanos = startedAt;
            this.nativeStats = stats;
        }

        public long durationUs() {
            return sampleRate > 0 ? frames * 1_000_000L / sampleRate : 0L;
        }

        @Override
        public String toString() {
            return String.format(Locale.US, "wav=%s %dHz/%dch frames=%d dur=%dus dropped=%d",
                    wav != null ? wav.getName() : "(null)", sampleRate, channels, frames,
                    durationUs(), droppedBytes);
        }
    }

    private final Context app;
    private HandlerThread worker;
    private volatile boolean running;
    private volatile boolean stopping;

    private File wavFile;
    private int captureRate;
    private int captureChannels;
    private long framesRead;
    private long bytesRead;
    private long droppedAtStart;
    private long startedAtNanos;

    public UacCapture(Context ctx) {
        this.app = ctx.getApplicationContext();
    }

    /** 是否存在可直采的 USB 音频输入设备（只看描述符，不看厂商）。 */
    public boolean hasDevice() {
        try {
            return !UacManager.get(app).listAudioInputDevices().isEmpty();
        } catch (Throwable t) {
            Log.w(TAG, "hasDevice failed: " + t);
            return false;
        }
    }

    public boolean isRunning() {
        return running;
    }

    /** 当前直采设备名（无设备返回空串），供 UI 显示。 */
    public String deviceName() {
        try {
            List<UacManager.DeviceInfo> ds = UacManager.get(app).listAudioInputDevices();
            return ds.isEmpty() ? "" : ds.get(0).name;
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * 起流。失败返回 null（调用方应回退到系统麦克风或"无音轨"）。
     *
     * @param outDir  WAV 落盘目录（app 私有，remux 后删除）
     */
    public Result start(File outDir) {
        return start(outDir, 0, 0);
    }

    public Result start(File outDir, int requestedRate, int requestedChannels) {
        if (running) {
            Log.w(TAG, "start: already running");
            return null;
        }
        final UacManager mgr = UacManager.get(app);
        if (!mgr.hasUsbHostSupport()) {
            Log.w(TAG, "start: no USB host support");
            return null;
        }
        List<UacManager.DeviceInfo> devices = mgr.listAudioInputDevices();
        if (devices.isEmpty()) {
            Log.w(TAG, "start: no UAC input device attached");
            return null;
        }
        UsbDevice device = devices.get(0).device;
        if (!mgr.hasPermission(device)) {
            Log.w(TAG, "start: no permission for " + device.getDeviceName());
            // 走 uac-core 的授权兜底链路（广播 + 权限入口 Activity + 静默 re-check）
            mgr.requestPermissionRobust(device, null, 1200);
            return null;
        }
        int rc = mgr.open(device);
        if (rc != 0) {
            Log.e(TAG, "start: open failed rc=" + rc);
            return null;
        }
        int sel = mgr.configure(requestedRate, requestedChannels, 0);
        String info = mgr.deviceInfo();
        int actualRate = UacManager.intField(info, "rate", 48000);
        int actualCh = UacManager.intField(info, "out_ch", 1);
        // -9 = LIBUSB_ERROR_PIPE：固定采样率设备对 SET_CUR 回 STALL，保持原生速率即可
        if (sel < 0 && sel != -9) {
            Log.e(TAG, "configure failed rc=" + sel + " info=" + info);
            mgr.close();
            return null;
        }
        if (actualRate <= 0) {
            actualRate = 48000;
        }
        if (actualCh <= 0) {
            actualCh = 1;
        }
        if (!mgr.start(2000, 8)) {
            Log.e(TAG, "iso ring start failed");
            mgr.close();
            return null;
        }

        wavFile = new File(outDir, "uac_" + System.currentTimeMillis() + ".wav");
        int rcw = UacWavWriter.nativeOpen(wavFile.getAbsolutePath(), actualRate, actualCh);
        if (rcw != 0) {
            Log.e(TAG, "wav open failed rc=" + rcw + " path=" + wavFile);
            mgr.stop();
            mgr.close();
            return null;
        }

        captureRate = actualRate;
        captureChannels = actualCh;
        framesRead = 0;
        bytesRead = 0;
        droppedAtStart = UacNative.nativeDropped();
        stopping = false;
        running = true;
        startedAtNanos = System.nanoTime();

        worker = new HandlerThread("MCAM_UacRead");
        worker.start();
        new Handler(worker.getLooper()).post(this::readLoop);

        Log.i(TAG, String.format(Locale.US, "capture started: %d Hz / %d ch -> %s  info=%s",
                captureRate, captureChannels, wavFile.getName(), info));
        return new Result(wavFile, captureRate, captureChannels, 0, 0,
                startedAtNanos, info);
    }

    private void readLoop() {
        final byte[] buf = new byte[16384];
        while (!stopping) {
            int n;
            try {
                n = UacNative.nativeReadBlocking(buf, 0, buf.length, 500);
            } catch (Throwable t) {
                Log.e(TAG, "nativeReadBlocking failed", t);
                break;
            }
            if (n < 0) {
                // 设备被拔掉或驱动层错误：退出读循环，由上层切段
                Log.w(TAG, "read returned " + n + " (device gone?)");
                break;
            }
            if (n == 0) {
                continue;
            }
            int written = UacWavWriter.nativeWrite(buf, 0, n);
            if (written > 0) {
                bytesRead += written;
                framesRead += written / Math.max(1, captureChannels * 2);
            }
        }
    }

    /** 收流。必须先于 MediaRecorder.stop() 调用（否则合轨时视频 moov 可能未完成）。 */
    public Result stop() {
        if (!running) {
            return null;
        }
        stopping = true;
        running = false;

        UacManager mgr = UacManager.get(app);
        try {
            mgr.stop();
        } catch (Throwable t) {
            Log.w(TAG, "mgr.stop failed: " + t);
        }
        if (worker != null) {
            worker.quitSafely();
            try {
                worker.join(500);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            worker = null;
        }
        try {
            UacWavWriter.nativeClose();
        } catch (Throwable t) {
            Log.w(TAG, "wav close failed: " + t);
        }
        long dropped = 0;
        try {
            dropped = UacNative.nativeDropped() - droppedAtStart;
        } catch (Throwable ignored) {
        }
        String stats = null;
        try {
            stats = mgr.stats();
        } catch (Throwable ignored) {
        }
        try {
            mgr.closeNativeOnly();
        } catch (Throwable t) {
            Log.w(TAG, "closeNativeOnly failed: " + t);
        }

        Result r = new Result(wavFile, captureRate, captureChannels, framesRead, dropped,
                startedAtNanos, stats);
        Log.i(TAG, "USB-DIRECT-STATS " + r);
        Log.i(TAG, "native: " + stats);
        if (wavFile == null || wavFile.length() <= 44) {
            return null;
        }
        return r;
    }

    /** 异常路径：立即丢弃当前采集，不做统计。 */
    public void abort() {
        stopping = true;
        running = false;
        try {
            UacManager.get(app).stop();
        } catch (Throwable ignored) {
        }
        if (worker != null) {
            worker.quitSafely();
            worker = null;
        }
        try {
            UacWavWriter.nativeClose();
        } catch (Throwable ignored) {
        }
        try {
            UacManager.get(app).closeNativeOnly();
        } catch (Throwable ignored) {
        }
    }
}
