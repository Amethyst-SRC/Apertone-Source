package io.uac.core;

import android.os.Process;
import android.util.Log;

import java.io.File;

/**
 * UacRecorder —— 把 {@link PcmSource} + {@link AacAudioEncoder} + {@link AacMp4Writer}
 * 串成一条流水线的编排类：USB 直读 PCM → AAC → 独立 MP4（单 aac 轨）。
 *
 * <p>用途：Open Camera 录像时替换系统录音。视频轨仍由 MediaRecorder 写进主 MP4，
 * 本类产出一个只有 aac 轨的旁路文件，录像结束后由
 * {@link Mp4TrackMerger} 把音轨 remux 进主 MP4。
 *
 * <p>线程模型：<b>单后台线程</b>（名字 "UsbAudioEncode"，THREAD_PRIORITY_AUDIO）。
 * 读 + 编码 + 写文件全部在这个线程里同步完成：
 * <pre>
 *   loop: source.read()  [native 阻塞读，最多 readTimeoutMs]
 *       → (可选) 声道归一 / 重采样
 *       → encoder.queuePcm()   [内部顺带 drain，回调 writer.onSampleData]
 *   teardown: encoder.finish()（冲暂存 + EOS + drain 到 EOS）→ writer.stop() → release → source.close()
 * </pre>
 * 不使用 MediaCodec 异步模式，也不用任何额外的编码线程，因此回调顺序天然正确、
 * 无需加锁保护编码器状态；{@link #stop()} 只是"置标志 + 关数据源打断阻塞读 + join"。
 *
 * <p>时间戳策略：AAC 的 pts 完全由累计样本数推导（见 {@link AacAudioEncoder}），
 * 与墙钟无关，所以 USB 侧抖动/丢包不会让音轨越拉越长或越缩越短。
 * System.nanoTime() 只用于统计：wallClockUs（本次录制真实耗时）与 driftPpm
 * （内容时长相对墙钟的偏差，正数 = 音频比真实时间跑得快，说明 USB 丢包/欠载）。
 */
public final class UacRecorder {

    private static final String TAG = "UsbAudio";

    /** 一次 read 期望的帧数（2048 帧 @48k ≈ 42.7ms）。 */
    private static final int READ_FRAMES = 2048;
    /** 设备采样率不被 AAC 支持时，统一降到 48000。 */
    public static final int FALLBACK_ENCODER_RATE = 48000;
    /** 环形缓冲深度（ms）与每 URB 包数，传给 nativeStart。 */
    public static final int DEFAULT_RING_MS = 200;
    public static final int DEFAULT_PKTS_PER_URB = 4;
    /** stop() 等待后台线程收尾的上限。 */
    private static final long STOP_JOIN_MS = 5000L;

    /** 录制统计。全部字段为快照值，可在任意线程读。 */
    public static final class Stats {
        /** 是否正常收尾（有数据 + muxer.stop 成功 + 编码器无错）。 */
        public final boolean ok;
        /** 失败/提示信息，成功时为空串。 */
        public final String message;
        /** 采集（设备）采样率。 */
        public final int captureRate;
        /** 编码器实际使用的采样率（可能被重采样到 48000）。 */
        public final int encoderRate;
        /** 编码声道数。 */
        public final int channels;
        /** 喂给编码器的 PCM 帧数（重采样之后的帧）。 */
        public final long fedFrames;
        /** 编码出的 AAC 帧数。 */
        public final long aacSamples;
        /** 写进 MP4 的音频净字节数。 */
        public final long writtenBytes;
        /** 音频内容时长（us，由样本数推导）。 */
        public final long audioDurationUs;
        /** 真实耗时（us，System.nanoTime 测）。 */
        public final long wallClockUs;
        /** 内容时长相对墙钟的偏差（ppm）。 */
        public final long driftPpm;
        /** 输出文件路径。 */
        public final String outputPath;
        /** native 统计串（原生丢包/错误计数）。 */
        public final String nativeStats;
        /** 是否做了重采样，以及比率（1 表示没做）。 */
        public final int resampleRatio;

        Stats(boolean ok, String message, int captureRate, int encoderRate, int channels,
              long fedFrames, long aacSamples, long writtenBytes, long audioDurationUs,
              long wallClockUs, long driftPpm, String outputPath, String nativeStats,
              int resampleRatio) {
            this.ok = ok;
            this.message = message == null ? "" : message;
            this.captureRate = captureRate;
            this.encoderRate = encoderRate;
            this.channels = channels;
            this.fedFrames = fedFrames;
            this.aacSamples = aacSamples;
            this.writtenBytes = writtenBytes;
            this.audioDurationUs = audioDurationUs;
            this.wallClockUs = wallClockUs;
            this.driftPpm = driftPpm;
            this.outputPath = outputPath;
            this.nativeStats = nativeStats;
            this.resampleRatio = resampleRatio;
        }

        @Override
        public String toString() {
            return "UacRecorder.Stats{ok=" + ok
                    + ", captureRate=" + captureRate + ", encoderRate=" + encoderRate
                    + ", channels=" + channels + ", fedFrames=" + fedFrames
                    + ", aacSamples=" + aacSamples + ", writtenBytes=" + writtenBytes
                    + ", audioDurationUs=" + audioDurationUs + ", wallClockUs=" + wallClockUs
                    + ", driftPpm=" + driftPpm + ", resample=" + resampleRatio
                    + ", path=" + outputPath + ", msg=" + message + "}";
        }
    }

    private final PcmSource source;
    private final Object lock = new Object();

    private volatile boolean running;
    private volatile Stats lastStats;

    private Thread worker;
    private AacAudioEncoder encoder;
    private AacMp4Writer writer;
    private PcmResampler resampler;

    private int captureRate;
    private int encoderRate;
    private int encChannels;
    private int srcChannels;
    private int resampleRatio = 1;
    private boolean foldToMono;
    private boolean dupToStereo;
    private File outputFile;
    private long baseNanoTime;
    private long fedFrames;
    private boolean started;

    public UacRecorder(PcmSource source) {
        this.source = source;
    }

    public static boolean isAacSampleRate(int rate) {
        return AacAudioEncoder.isSupportedSampleRate(rate);
    }

    /**
     * 开始录制。设备采样率/声道数以 {@link PcmSource} 为准；请求值仅作提示，
     * 不一致时按设备值走并打日志（音频内容的时间轴必须与真实设备时钟一致）。
     *
     * <p>设备采样率不在 AAC 白名单内（例如 384000）时，会自动降采样到 48000。
     *
     * @param sampleRate 期望采样率（&lt;=0 表示不指定）
     * @param channels   期望声道数（0 表示用设备值；1 = 折叠成单声道，2 = 立体声/复制）
     * @param file       输出 .m4a/.mp4（只有 aac 轨）
     * @return true 表示后台线程已经起来
     */
    public boolean start(int sampleRate, int channels, File file) {
        return start(source, sampleRate, channels, file);
    }

    /** 同上，支持临时替换数据源。 */
    public boolean start(PcmSource src, int sampleRate, int channels, File file) {
        synchronized (lock) {
            if (running) {
                Log.w(TAG, "UacRecorder.start: already running");
                return false;
            }
            if (src == null) {
                Log.e(TAG, "UacRecorder.start: null PcmSource");
                return false;
            }
            if (file == null) {
                Log.e(TAG, "UacRecorder.start: null output file");
                return false;
            }
            if (!src.isRunning()) {
                Log.e(TAG, "UacRecorder.start: PcmSource is not running "
                        + "(forgot UacPcmSource.start()?)");
                return false;
            }

            this.captureRate = src.getSampleRate();
            this.srcChannels = src.getChannels();
            if (captureRate <= 0) {
                Log.e(TAG, "UacRecorder.start: bad source sample rate " + captureRate);
                return false;
            }
            if (srcChannels <= 0) {
                srcChannels = 1;
            }
            if (sampleRate > 0 && sampleRate != captureRate) {
                Log.w(TAG, "UacRecorder: requested rate " + sampleRate
                        + " differs from device rate " + captureRate + ", using device rate");
            }

            if (AacAudioEncoder.isSupportedSampleRate(captureRate)) {
                encoderRate = captureRate;
                resampleRatio = 1;
                resampler = null;
            } else {
                encoderRate = pickEncoderRate(captureRate);
                resampler = new PcmResampler(captureRate, encoderRate, srcChannels);
                resampleRatio = resampler.getRatio();
                Log.w(TAG, "UacRecorder: device rate " + captureRate
                        + " not AAC-capable, resampling to " + encoderRate
                        + " (" + resampler.describe() + ")");
            }

            // 声道：以设备为准，允许折成单声道 / 复制成立体声
            int wantCh = channels;
            if (wantCh != 1 && wantCh != 2) {
                wantCh = srcChannels <= 2 ? srcChannels : 2;
            }
            foldToMono = (wantCh == 1 && srcChannels >= 2);
            dupToStereo = (wantCh == 2 && srcChannels == 1);
            encChannels = wantCh;

            writer = new AacMp4Writer();
            if (!writer.start(file)) {
                Log.e(TAG, "UacRecorder: cannot open output " + file);
                writer = null;
                return false;
            }
            int bitRate = encChannels == 1
                    ? AacAudioEncoder.DEFAULT_BITRATE_MONO
                    : AacAudioEncoder.DEFAULT_BITRATE_STEREO;
            encoder = new AacAudioEncoder(encoderRate, encChannels, bitRate, writer);
            if (!encoder.start()) {
                Log.e(TAG, "UacRecorder: encoder start failed: " + encoder.getError());
                writer.stop();
                encoder.release();
                writer = null;
                encoder = null;
                return false;
            }

            this.outputFile = file;
            this.fedFrames = 0L;
            this.baseNanoTime = System.nanoTime();
            this.lastStats = null;
            this.started = true;
            this.running = true;

            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    runLoop();
                }
            }, "UsbAudioEncode");
            t.setDaemon(true);
            worker = t;
            t.start();
            Log.i(TAG, "UacRecorder started: capture=" + captureRate + "Hz/" + srcChannels
                    + "ch → encoder=" + encoderRate + "Hz/" + encChannels + "ch@" + bitRate
                    + "bps → " + file);
            return true;
        }
    }

    /**
     * 停止录制并返回统计。顺序：置停止标志 → 关闭数据源（打断阻塞读）→ join 后台线程
     * （线程内部：encoder.finish() 冲尾 → writer.stop() → release → source.close()）。
     * 超时未收尾时返回 ok=false 的统计，并尽量把已编码的数据落盘（writer.stop 由线程做，
     * 这里不再重复调用，避免抢锁）。
     */
    public Stats stop() {
        Thread t;
        synchronized (lock) {
            t = worker;
            running = false;
        }
        // 先关源：nativeReadBlocking 会立刻返回 -1，把读线程从阻塞里放出来
        if (source != null) {
            try {
                source.close();
            } catch (Throwable e) {
                Log.w(TAG, "UacRecorder.stop: source.close: " + e);
            }
        }
        if (t != null) {
            try {
                t.join(STOP_JOIN_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (t.isAlive()) {
                Log.e(TAG, "UacRecorder.stop: worker still alive after "
                        + STOP_JOIN_MS + "ms");
                synchronized (lock) {
                    if (lastStats == null) {
                        lastStats = buildStats(false, "worker thread did not finish");
                    }
                    worker = null;
                }
            }
        }
        synchronized (lock) {
            if (lastStats == null) {
                lastStats = buildStats(false, "no stats (stop before start?)");
            }
            return lastStats;
        }
    }

    public boolean isRunning() {
        return running;
    }

    public Stats getLastStats() {
        synchronized (lock) {
            return lastStats;
        }
    }

    public int getEncoderSampleRate() {
        synchronized (lock) {
            return encoderRate;
        }
    }

    public int getEncoderChannels() {
        synchronized (lock) {
            return encChannels;
        }
    }

    // ------------------------------------------------------------------ worker

    private void runLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
        final int srcFrameBytes = Math.max(1, srcChannels * 2);
        final int readBytes = READ_FRAMES * srcFrameBytes;
        byte[] readBuf = new byte[readBytes];
        byte[] chanBuf = foldToMono || dupToStereo
                ? new byte[readBytes * 2 + 64]
                : readBuf;
        String failure = "";
        long lastDriftCheck = 0L;

        try {
            while (running) {
                int n = source.read(readBuf, 0, readBytes);
                if (n < 0) {
                    Log.i(TAG, "UacRecorder: source ended after " + fedFrames + " frames");
                    break;
                }
                if (n == 0) {
                    if (!source.isRunning()) {
                        Log.i(TAG, "UacRecorder: source stopped (no data)");
                        break;
                    }
                    continue;   // 阻塞读超时/欠载，直接下一轮，不 sleep（native 已经阻塞过）
                }

                byte[] data = readBuf;
                int len = n;
                if (foldToMono || dupToStereo) {
                    len = transformChannels(readBuf, n, chanBuf);
                    data = chanBuf;
                }
                if (resampler != null) {
                    resampler.process(data, 0, len);
                    data = resampler.getBuffer();
                    len = resampler.getLength();
                }
                if (len <= 0) {
                    continue;
                }
                if (!feedEncoder(data, len)) {
                    failure = "encoder rejected data";
                    break;
                }

                long now = System.nanoTime();
                if (now - lastDriftCheck > 1000000000L) {   // 每 1s 打一次漂移
                    lastDriftCheck = now;
                    Log.d(TAG, "UacRecorder: fed=" + fedFrames + " frames, drift="
                            + computeDriftPpm(now) + "ppm, native=" + quietNativeStats());
                }
            }
        } catch (Throwable t) {
            failure = String.valueOf(t);
            Log.e(TAG, "UacRecorder: worker failed: " + t, t);
        } finally {
            teardown(failure);
        }
    }

    /** 把一次 read 的数据全部喂给编码器；返回 false 表示编码器已经失败。 */
    private boolean feedEncoder(byte[] data, int len) {
        AacAudioEncoder enc = encoder;
        if (enc == null) {
            return false;
        }
        int off = 0;
        int stalls = 0;
        while (off < len) {
            if (!running) {
                return true;    // 正在收尾，丢掉尾巴上的这一小段
            }
            int accepted = enc.queuePcm(data, off, len - off);
            if (accepted > 0) {
                // 编码器只有接受完整帧才会计入 pts，这里按接受字节数累计帧
                int frameBytes = encChannels * 2;
                fedFrames += accepted / frameBytes;
                off += accepted;
                stalls = 0;
            } else {
                if (enc.isFailed() || !enc.isStarted()) {
                    Log.e(TAG, "UacRecorder: encoder unusable: " + enc.getError());
                    return false;
                }
                enc.drain();
                stalls++;
                if (stalls > 200) {
                    Log.e(TAG, "UacRecorder: encoder stalled, dropping "
                            + (len - off) + " bytes");
                    return false;
                }
                try {
                    Thread.sleep(1L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return true;
                }
            }
        }
        return true;
    }

    /** 收尾：冲编码器 → 写 EOS → muxer.stop → release → close source。 */
    private void teardown(String failure) {
        running = false;
        boolean encOk = false;
        boolean muxOk = false;
        try {
            AacAudioEncoder enc = encoder;
            if (enc != null) {
                encOk = enc.finish();
                if (!encOk && enc.isFailed()) {
                    failure = "encoder failed: " + enc.getError();
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "UacRecorder: encoder finish failed: " + t, t);
            failure = String.valueOf(t);
        }
        try {
            AacMp4Writer w = writer;
            if (w != null) {
                muxOk = w.stop();
            }
        } catch (Throwable t) {
            Log.e(TAG, "UacRecorder: muxer stop failed: " + t, t);
            if (failure.isEmpty()) {
                failure = String.valueOf(t);
            }
        }
        try {
            if (encoder != null) {
                encoder.release();
            }
        } catch (Throwable t) {
            Log.w(TAG, "UacRecorder: encoder release: " + t);
        }
        try {
            if (source != null) {
                source.close();
            }
        } catch (Throwable t) {
            Log.w(TAG, "UacRecorder: source close: " + t);
        }

        synchronized (lock) {
            boolean ok = muxOk && (encoder == null || !encoder.isFailed());
            if (!ok && failure.isEmpty()) {
                failure = "muxer/writer failed";
            }
            lastStats = buildStats(ok, failure);
            Log.i(TAG, "UacRecorder stopped: " + lastStats);
            encoder = null;
            writer = null;
            resampler = null;
            worker = null;
            started = false;
        }
    }

    private Stats buildStats(boolean ok, String message) {
        long wallUs = baseNanoTime == 0L ? 0L : (System.nanoTime() - baseNanoTime) / 1000L;
        long aac = encoder != null ? encoder.getEncodedSampleCount() : 0L;
        long bytes = writer != null ? writer.getTotalBytes() : 0L;
        long durUs = encoder != null ? encoder.getAudioDurationUs() : 0L;
        if (durUs == 0L && writer != null) {
            durUs = writer.getDurationUs();
        }
        return new Stats(ok, message, captureRate, encoderRate, encChannels, fedFrames,
                aac, bytes, durUs, wallUs, computeDriftPpm(System.nanoTime()),
                outputFile == null ? "" : outputFile.getAbsolutePath(),
                quietNativeStats(), resampleRatio);
    }

    /** 内容时长 vs 墙钟，ppm。0 表示样本还不够。 */
    private long computeDriftPpm(long nowNano) {
        if (baseNanoTime == 0L || fedFrames <= 0 || encoderRate <= 0) {
            return 0L;
        }
        long wallUs = (nowNano - baseNanoTime) / 1000L;
        if (wallUs <= 0L) {
            return 0L;
        }
        long contentUs = AacAudioEncoder.framesToUs(fedFrames, encoderRate);
        return (contentUs - wallUs) * 1000000L / wallUs;
    }

    private String quietNativeStats() {
        if (source instanceof UacPcmSource) {
            try {
                return ((UacPcmSource) source).getNativeStats();
            } catch (Throwable t) {
                return "n/a";
            }
        }
        return "n/a";
    }

    /** 声道归一：立体声 → 单声道（平均），单声道 → 立体声（复制）。 */
    private int transformChannels(byte[] in, int len, byte[] out) {
        int frames = len / (srcChannels * 2);
        if (foldToMono && srcChannels >= 2) {
            int p = 0;
            for (int f = 0; f < frames; f++) {
                int acc = 0;
                int base = f * srcChannels * 2;
                for (int c = 0; c < srcChannels; c++) {
                    int lo = in[base + c * 2] & 0xFF;
                    int hi = in[base + c * 2 + 1];
                    acc += (short) (lo | (hi << 8));
                }
                int v = acc / srcChannels;
                out[p++] = (byte) v;
                out[p++] = (byte) (v >> 8);
            }
            return p;
        }
        if (dupToStereo) {
            int p = 0;
            for (int f = 0; f < frames; f++) {
                byte lo = in[f * 2];
                byte hi = in[f * 2 + 1];
                out[p++] = lo;
                out[p++] = hi;
                out[p++] = lo;
                out[p++] = hi;
            }
            return p;
        }
        return len;
    }

    /**
     * 设备采样率 → 编码器采样率。优先降到 48000；若 48000 不是整数比，
     * 退而求最近的一个可整除（≤48000）的支持采样率，最后兜底 48000（用线性插值）。
     */
    private static int pickEncoderRate(int captureRate) {
        if (captureRate % FALLBACK_ENCODER_RATE == 0) {
            return FALLBACK_ENCODER_RATE;
        }
        int best = -1;
        int bestScore = Integer.MAX_VALUE;
        for (int r : AacAudioEncoder.SUPPORTED_SAMPLE_RATES) {
            if (r > captureRate) {
                continue;
            }
            int rem = captureRate % r;
            int score = (rem == 0) ? 0 : rem;
            if (score < bestScore) {
                bestScore = score;
                best = r;
            }
        }
        return best > 0 ? best : FALLBACK_ENCODER_RATE;
    }
}
