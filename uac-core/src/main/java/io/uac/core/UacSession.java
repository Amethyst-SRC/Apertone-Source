package io.uac.core;

import android.content.Context;
import android.hardware.usb.UsbDevice;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;


import java.io.File;
import java.util.List;
import java.util.Locale;

/**
 * 把 USB 直读 PCM 接进 Open Camera 的录像生命周期。
 *
 * <h3>为什么要这样接</h3>
 * Open Camera 的录像音频完全由 {@code MediaRecorder.setAudioSource()} 决定，最终走
 * AudioFlinger → USB Audio HAL → snd-usb-audio，采样率/位深/声道由 HAL 协商，
 * 中间可能插入 AudioResampler。要拿到"设备时钟域原始 PCM"，必须让 MediaRecorder
 * 完全不碰音频，由本模块自己驱动 UAC isochronous IN 端点。
 *
 * <p>因此录像会话被拆成两段：
 * <pre>
 *   ┌ MediaRecorder（VideoProfile.record_audio=false）──→ 纯视频 MP4（临时文件）
 *   └ usbaudio（libusb iso → 16-bit PCM → MediaCodec AAC）──→ 纯音频 MP4（临时文件）
 *                                   ↓ stop 时
 *                    MediaExtractor ×2 + MediaMuxer → 最终 MP4（视频轨 + AAC 音轨）
 * </pre>
 *
 * <h3>线程模型</h3>
 * <ul>
 *   <li>{@link #start} / {@link #stop}: 调用方线程（Open Camera 主线程）。会做 USB 选流、
 *       SET_CUR、起 iso 环，单次 &lt; 100 ms。</li>
 *   <li>采集+编码：本类自建的 {@link HandlerThread}（{@code UsbAudioWorker}），循环
 *       {@code nativeReadBlocking → encoder.queuePcm → encoder.drain}。不阻塞 UI。</li>
 *   <li>remux：另起一次性线程，避免停止录像时卡住 UI；完成后回调 UI 线程提示。</li>
 * </ul>
 *
 * <h3>失败策略</h3>
 * USB 侧任何环节失败都<b>不阻断录像</b>：MediaRecorder 已经只录视频，最坏结果是得到一个
 * 没有音轨的 MP4（和用户在设置里关掉录音等价）。失败原因通过 {@link Listener#onUsbAudioError}
 * 反馈给 UI（Toast），并在 logcat 里留 {@code UacSession} 标记。
 */
public final class UacSession {

    private static final String TAG = "UacSession";

    /**
     * 本机（Xiaomi HyperOS / Android 13, thyme）的 Java 媒体栈不可用：
     * MediaCodec.createEncoderByType() / MediaCodec.createByCodecName() 以及
     * MediaMuxer.addTrack() 都会在 android::MediaCodec 构造里 SEGV
     * （fault addr 0x2c71defeaa3599，系统语音助手 com.xiaomi.mibrain.speech 也崩在同一处），
     * 属于 ROM/插件层的确定性崩溃，Java 无法捕获。
     *
     * 因此这里默认走"native 环形缓冲 → 原生 WAV"的出口：
     * 完全不创建 MediaCodec / MediaMuxer，链路可验证、文件可被 ffprobe 检查。
     * 若在媒体栈正常的机器上要恢复 AAC+MP4，把下面开关改成 false 即可
     * （AacAudioEncoder/AacMp4Writer/Mp4TrackMerger 代码保留）。
     */
    private static final boolean USE_WAV_OUTPUT = true;

    /** 录像期间 USB 音频的失败/结束通知（都在主线程触发） */
    public interface Listener {
        /** 采集中途遇到不可恢复错误（设备拔出、iso 全失败等） */
        void onUsbAudioError(String message);

        /** 录像结束且 remux 完成（success=false 时 message 说明原因） */
        void onUsbAudioFinished(boolean success, String message);
    }

    /** callbacks fired once after remux finishes (deferred publish path) */
    public interface FinishCallback {
        void onFinish();
    }

    /** 一次录像会话的统计，供 UI / 日志 / 验收脚本使用 */
    public static final class Stats {
        public long framesCaptured;
        public long bytesCaptured;
        public long droppedBytes;
        public long encodedSamples;
        public long audioDurationUs;
        public long wallClockUs;
        public long videoFirstPtsUs;
        public long audioStartOffsetUs;
        public String deviceInfo;
        public int captureRate;
        public String nativeStats;
        public String muxResult;
        public String audioPath;
        public String videoPath;
        public String finalPath;
        public boolean remuxed;
        public long wavBytes;

        @Override
        public String toString() {
            return String.format(Locale.US,
                    "USB-AUDIO-STATS frames=%d bytes=%d dropped=%d enc=%d audioUs=%d wallUs=%d "
                            + "vPts0=%d aOffset=%d remuxed=%s",
                    framesCaptured, bytesCaptured, droppedBytes, encodedSamples,
                    audioDurationUs, wallClockUs, videoFirstPtsUs, audioStartOffsetUs,
                    remuxed);
        }
    }

    private final Context context;

    private HandlerThread worker;
    private Handler workerHandler;
    private volatile boolean running;
    private volatile boolean stopping;

    /** 会话配置（与 Preference 字符串解耦；configure() 只是它的一个赋值入口）。 */
    private final UacConfig config = new UacConfig();
    /** 采集链路状态（行为探测结果，策略层据此决定降级）。 */
    private volatile UacStatus status = UacStatus.IDLE;
    /** 可选的独立状态监听（不破坏已实现 {@link Listener} 的旧调用方）。 */
    private volatile StatusListener statusListener;
    /** 连续零读计数（判定 ZERO_PACKETS 用） */
    private int zeroReadStreak;
    /** ZERO_PACKETS 只上报一次 */
    private boolean zeroReported;

    private int captureRate;
    private int captureChannels;

    private File audioTmp;
    private File videoTmp;
    private File finalFile;

    private AacAudioEncoder encoder;
    private boolean wavMode;
    private long wavBytesWritten;
    private File wavFile;
    private AacMp4Writer writer;
    private PcmSource source;
    private volatile Throwable workerError;

    private long startNanoTime;
    private long framesRead;
    private long bytesRead;

    private final Stats stats = new Stats();
    /** remux 线程完成后置位；awaitRemux() 用它做同步等待 */
    private final java.util.concurrent.CountDownLatch remuxDone =
            new java.util.concurrent.CountDownLatch(1);
    private volatile String remuxMessage;
    private volatile FinishCallback finishCallback;
    private volatile boolean remuxSuccess;

    public UacSession(Context context) {
        this.context = context.getApplicationContext();
    }

    /** 从 Preference 字符串配置（UI 侧直接传 getSharedPreferences 取到的值） */
    public void configure(String sampleRatePref, String channelsPref, String bitDepthPref,
                          String bitratePref, int ringMs, boolean remuxEnabled) {
        UacConfig c = UacConfig.fromPrefs(sampleRatePref, channelsPref, bitDepthPref,
                bitratePref, ringMs, remuxEnabled);
        configure(c);
    }

    /** 结构化配置（hook 模块 / 旁挂编排 / 测试的入口）。 */
    public void configure(UacConfig c) {
        if (c == null) {
            return;
        }
        UacConfig src = c.copy();
        config.sampleRatePref = src.sampleRatePref;
        config.channelsPref = src.channelsPref;
        config.bitDepthPref = src.bitDepthPref;
        config.bitratePref = src.bitratePref;
        config.ringMs = src.ringMs;
        config.packetsPerUrb = src.packetsPerUrb;
        config.remuxEnabled = src.remuxEnabled;
        config.outputMode = src.outputMode;
        config.outputDir = src.outputDir;
        config.zeroPacketReads = src.zeroPacketReads;
        config.readTimeoutMs = src.readTimeoutMs;
        // referenceVideo 由 start() 参数决定，这里只在显式给值时采纳
        if (src.referenceVideo != null) {
            config.referenceVideo = src.referenceVideo;
        }
    }

    public UacConfig getConfig() {
        return config;
    }

    public UacStatus getStatus() {
        return status;
    }

    /** 状态变化监听（可空）。{@link Listener} 的旧语义保持不变。 */
    public interface StatusListener {
        void onStatus(UacStatus status, String detail);
    }

    public void setStatusListener(StatusListener l) {
        this.statusListener = l;
    }

    private void setStatus(UacStatus s, String detail) {
        this.status = s;
        Log.i(TAG, "status=" + s + (detail != null ? " " + detail : ""));
        StatusListener l = statusListener;
        if (l != null) {
            try {
                l.onStatus(s, detail);
            } catch (Throwable t) {
                Log.w(TAG, "status listener threw: " + t);
            }
        }
    }

    public boolean isRunning() {
        return running;
    }

    public Stats getStats() {
        return stats;
    }

    /** 采集采样率（usb 设备实际档位）；未启动时为 0 */
    public int getCaptureSampleRate() {
        return captureRate;
    }

    public int getCaptureChannels() {
        return captureChannels;
    }

    // ==================================================================
    // 启动
    // ==================================================================

    /**
     * 开始 USB 音频采集 + AAC 编码。
     *
     * @param videoFile MediaRecorder 正在写的**纯视频** MP4（用于 remux 时取视频轨；
     *                  为 null 时仍然录音，只是不合并）
     * @return true 表示已经成功起流
     */
    public boolean start(File videoFile, Listener listener) {
        if (running) {
            Log.w(TAG, "start() ignored: already running");
            return false;
        }
        workerError = null;
        this.videoTmp = videoFile;
        this.finalFile = videoFile;

        UacManager mgr = UacManager.get(context);
        if (!mgr.hasUsbHostSupport()) {
            setStatus(UacStatus.NO_HOST, null);
            reportError(listener, "本机没有 USB host/OTG 能力");
            return false;
        }
        List<UacManager.DeviceInfo> devices = mgr.listAudioInputDevices();
        if (devices.isEmpty()) {
            setStatus(UacStatus.NO_DEVICE, null);
            reportError(listener, "没有找到带录音端点的 USB 音频设备（检查 OTG 接线）");
            return false;
        }
        UsbDevice device = devices.get(0).device;
        if (!mgr.hasPermission(device)) {
            // 权限是异步的：不能在这里阻塞录像；
            // 主动发起一次系统授权弹窗，用户点“允许”后下一次录像即可生效。
            mgr.requestPermissionRobust(device, new UacManager.PermissionCallback() {
                @Override
                public void onPermissionResult(UsbDevice d, boolean granted) {
                    Log.i(TAG, "usb permission result: " + granted + " (" + d + ")");
                }
            }, 1500);
            setStatus(UacStatus.NEED_PERMISSION, device.getDeviceName());
            reportError(listener, "USB 麦克风尚未授权：已弹出系统授权框，允许后重新开始录像即可启用直读");
            return false;
        }
        int rc = mgr.open(device);
        if (rc != 0) {
            setStatus(UacStatus.OPEN_FAILED, "rc=" + rc);
            reportError(listener, "打开 USB 设备失败 rc=" + rc);
            return false;
        }

        String info0 = mgr.deviceInfo();
        Log.i(TAG, "device after open: " + info0);
        Log.i(TAG, "descriptor dump:" + mgr.dump());

        // ---- 选流 + 采样率（能力回读，不猜机型）----
        int wantRate = config.wantedSampleRate();
        if (wantRate <= 0) {
            // "auto"：UAC1 没有"别改速率"的控制请求，必须给一个具体值；
            // 48 kHz 只是"请求值"，真值以设备 GET_CUR 回读（下面 info 里的 rate=）为准。
            wantRate = 48000;
        }
        int preferCh = config.wantedChannels();
        int preferSf = config.wantedSubframeBytes();

        int sel = mgr.configure(wantRate, preferCh, preferSf);
        String info = mgr.deviceInfo();
        int actualRate = UacManager.intField(info, "rate", wantRate);
        int actualCh = UacManager.intField(info, "out_ch", 1);
        Log.i(TAG, "configure rc=" + sel + " info=" + info);

        // nativeSetStream 成功时返回控制传输的字节数（UAC1=3, UAC2=4），失败返回负值。
        // -9 = LIBUSB_ERROR_PIPE：设备 STALL 了控制请求（常见于固定采样率的测量麦，
        // 例如 miniDSP UMIK-1）。native 侧已把 SET_CUR 的 STALL 视为"保持设备原生速率"，
        // 这里再兜一层，避免旧版本 native 库导致误判。
        // 这是"行为探测 + 兜底"，不是按 VID 特判。
        if (sel < 0 && sel != -9) {
            setStatus(UacStatus.STREAM_FAILED, "rc=" + sel + " " + info);
            reportError(listener, "USB 选流失败 rc=" + sel + "（" + info + "）");
            mgr.close();
            return false;
        }
        if (sel == -9) {
            Log.w(TAG, "USB: device stalled the rate control request; using its native rate");
            setStatus(UacStatus.RATE_STALL, "device keeps its native rate");
        }
        if (actualRate <= 0) {
            actualRate = wantRate > 0 ? wantRate : 48000;
        }
        captureRate = actualRate;
        captureChannels = actualCh > 0 ? actualCh : 1;

        boolean started = mgr.start(config.ringMs, config.packetsPerUrb);
        if (!started) {
            setStatus(UacStatus.RING_FAILED, "ring=" + config.ringMs + "ms");
            reportError(listener, "USB iso 环启动失败");
            mgr.close();
            return false;
        }

        // ---- 输出层：编码采样率 = 编码器能力 ∩ 设备回读 ----
        AacCaps.Pick pick = AacCaps.pick(captureRate);
        Log.i(TAG, "aac caps pick: " + pick);
        boolean usableAac = pick.usable();
        boolean wavByCaps = !usableAac;
        // 三种输出模式，语义互斥：
        //   WAV     = 强制 WAV（媒体栈坏掉的 ROM 上唯一可靠出口）
        //   AAC_MP4 = 强制 AAC（能力不足时自动降级 WAV，而不是硬失败）
        //   AUTO    = USE_WAV_OUTPUT 的保守默认（本工程默认 WAV，见常量注释）+ 能力兜底
        switch (config.outputMode) {
            case WAV:
                wavMode = true;
                break;
            case AAC_MP4:
                wavMode = wavByCaps;
                break;
            case AUTO:
            default:
                wavMode = USE_WAV_OUTPUT || wavByCaps;
                break;
        }
        if (wavMode && wavByCaps && config.outputMode != UacConfig.OutputMode.WAV) {
            setStatus(UacStatus.ENCODE_RATE_UNAVAILABLE,
                    "device=" + captureRate + "Hz, encoders=" + java.util.Arrays.toString(pick.encoderRates));
        }
        // WAV 是裸 PCM：不做任何重采样，头里写设备真实速率（无损、可校验）。
        int encRate = wavMode ? captureRate : pick.encodeRate;
        int bitRate = config.wantedBitrateBps(captureChannels == 1
                ? AacAudioEncoder.DEFAULT_BITRATE_MONO : AacAudioEncoder.DEFAULT_BITRATE_STEREO);
        if (captureChannels == 1 && bitRate > 128000) bitRate = 128000;

        File outDir = config.outputDir != null ? config.outputDir
                : (videoTmp != null ? videoTmp.getParentFile() : context.getExternalFilesDir(null));
        String outBase = videoTmp != null ? baseName(videoTmp) : ("usbaudio_" + System.currentTimeMillis());

        if (wavMode) {
            wavFile = new File(outDir, outBase + ".usbaudio.wav");
            int rcw = UacWavWriter.nativeOpen(wavFile.getAbsolutePath(), encRate, captureChannels);
            if (rcw != 0) {
                setStatus(UacStatus.IO_FAILED, "wav open rc=" + rcw + " " + wavFile);
                reportError(listener, "无法创建 WAV 输出: " + wavFile + " rc=" + rcw);
                mgr.stop();
                mgr.close();
                return false;
            }
            audioTmp = wavFile;
            Log.i(TAG, "WAV output mode: " + wavFile + " (" + encRate + "Hz/" + captureChannels + "ch)");
        } else {
            audioTmp = new File(outDir, outBase + ".usbaudio.m4a");
            writer = new AacMp4Writer();
            final AacMp4Writer fwriter = writer;
            if (!writer.start(audioTmp)) {
                setStatus(UacStatus.IO_FAILED, "aac mp4 open " + audioTmp);
                reportError(listener, "无法创建音频中间文件: " + audioTmp);
                mgr.stop();
                mgr.close();
                return false;
            }
            encoder = new AacAudioEncoder(encRate, captureChannels, bitRate, fwriter);
            if (!encoder.configure() || !encoder.start()) {
                setStatus(UacStatus.ENCODER_FAILED, "aac configure/start");
                reportError(listener, "AAC 编码器初始化失败");
                fwriter.stop();
                mgr.stop();
                mgr.close();
                return false;
            }
        }

        source = new UacPcmSource(mgr, captureRate, captureChannels, encRate);
        if (source instanceof UacPcmSource) {
            ((UacPcmSource) source).setReadTimeoutMs(config.readTimeoutMs);
        }
        startNanoTime = System.nanoTime();
        running = true;
        stopping = false;
        zeroReadStreak = 0;
        zeroReported = false;

        worker = new HandlerThread("UsbAudioWorker");
        worker.start();
        workerHandler = new Handler(worker.getLooper());
        workerHandler.post(this::readLoop);

        // 第一次数据到达后记录真实起点（用于 remux 对齐）
        stats.deviceInfo = info;
        stats.captureRate = captureRate;
        setStatus(UacStatus.RUNNING, String.format(Locale.US,
                "capture %dHz/%dch → %s %dHz, ring %dms",
                captureRate, captureChannels, wavMode ? "wav" : "aac", encRate, config.ringMs));
        Log.i(TAG, String.format(Locale.US,
                "started: capture %d Hz/%dch → encode %d Hz, bitrate %d, ring %d ms, audioTmp=%s",
                captureRate, captureChannels, encRate, bitRate, config.ringMs, audioTmp));
        return true;
    }

    // ==================================================================
    // 采集循环（工作线程）
    // ==================================================================

    private void readLoop() {
        final byte[] buf = new byte[16384];
        while (!stopping) {
            int n;
            try {
                n = source.read(buf, 0, buf.length);
            } catch (Throwable t) {
                workerError = t;
                Log.e(TAG, "read failed", t);
                break;
            }
            if (n < 0) {
                break;                      // 数据流结束
            }
            if (n == 0) {
                // 欠载与"设备根本没出数据"必须区分：后者是行为探测结论（ZERO_PACKETS），
                // 策略层据此转 AD-3 旁挂或系统链路 —— 而不是把设备按 VID 拉黑。
                if (framesRead == 0 && !zeroReported) {
                    if (++zeroReadStreak >= config.zeroPacketReads) {
                        zeroReported = true;
                        setStatus(UacStatus.ZERO_PACKETS,
                                "no data after " + zeroReadStreak + " reads ("
                                        + (zeroReadStreak * config.readTimeoutMs) + "ms)");
                    }
                }
                continue;                   // 超时/欠载
            }
            zeroReadStreak = 0;
        zeroReported = false;
            framesRead += n / Math.max(1, captureChannels * 2);
            bytesRead += n;
            try {
                if (wavMode) {
                    // 原生 WAV：直接落盘，不经过 MediaCodec / MediaMuxer
                    int written = UacWavWriter.nativeWrite(buf, 0, n);
                    wavBytesWritten += written;
                } else {
                    int consumed = encoder.queuePcm(buf, 0, n);
                    if (consumed <= 0 && encoder.isFailed()) {
                        workerError = encoder.getError();
                        break;
                    }
                    encoder.drain();
                }
            } catch (Throwable t) {
                workerError = t;
                Log.e(TAG, "write/encode failed", t);
                break;
            }
        }
        Log.i(TAG, "read loop exit: frames=" + framesRead + " bytes=" + bytesRead
                + " err=" + workerError);
    }

    // ==================================================================
    // 停止 + remux
    // ==================================================================

    /**
     * 停止采集、收尾编码器、把音轨合并回视频。必须在主线程调用。
     *
     * @param listener 结果回调（主线程）；可为 null
     */
    public void stop(Listener listener) {
        if (!running) {
            return;
        }
        stopping = true;
        long wallUs = (System.nanoTime() - startNanoTime) / 1000L;

        UacManager mgr = UacManager.get(context);
        mgr.stop();                 // 先停 iso 环（会唤醒阻塞读）
        if (source != null) source.close();
        if (worker != null) {
            worker.quitSafely();
            try {
                worker.join(500);
            } catch (InterruptedException ignored) {
            }
            worker = null;
        }
        workerHandler = null;

        // 收尾编码器（EOS → drain → muxer.stop）
        boolean encOk = true;
        long audioUs = 0;
        long encSamples = 0;
        if (wavMode) {
            try {
                UacWavWriter.nativeClose();
            } catch (Throwable t) {
                Log.e(TAG, "UacWavWriter.close failed", t);
                encOk = false;
            }
            long frames = (long) (wavBytesWritten / Math.max(1, captureChannels * 2));
            audioUs = captureRate > 0 ? frames * 1000000L / captureRate : 0;
            encSamples = frames;
            stats.wavBytes = wavBytesWritten;
        } else {
            try {
                if (encoder != null) encOk = encoder.finish();
            } catch (Throwable t) {
                Log.e(TAG, "encoder.finish failed", t);
                encOk = false;
            }
            audioUs = encoder != null ? encoder.getAudioDurationUs() : 0;
            encSamples = encoder != null ? encoder.getEncodedSampleCount() : 0;
            try {
                if (writer != null) writer.stop();
            } catch (Throwable t) {
                Log.e(TAG, "writer.stop failed", t);
            }
            try {
                if (encoder != null) encoder.release();
            } catch (Throwable ignored) {
            }
        }

        stats.framesCaptured = framesRead;
        stats.bytesCaptured = bytesRead;
        stats.droppedBytes = UacNative.nativeDropped();
        stats.encodedSamples = encSamples;
        stats.audioDurationUs = audioUs;
        stats.wallClockUs = wallUs;
        stats.nativeStats = mgr.stats();
        stats.audioPath = audioTmp != null ? audioTmp.getAbsolutePath() : null;
        stats.videoPath = videoTmp != null ? videoTmp.getAbsolutePath() : null;
        Log.i(TAG, String.valueOf(stats));
        Log.i(TAG, "native: " + stats.nativeStats);

        mgr.closeNativeOnly();
        running = false;
        // 结束状态：收到过数据才是 ENDED，否则 EMPTY（上层据此决定是否降级/重试）
        setStatus(audioUs > 0 ? UacStatus.ENDED : UacStatus.EMPTY,
                "frames=" + framesRead + " audioUs=" + audioUs);

        if (wavMode) {
            remuxSuccess = audioUs > 0;
            remuxMessage = audioUs > 0
                    ? "USB 音轨已保存: " + (audioTmp != null ? audioTmp.getName() : "(null)")
                    : "USB 音轨为空（未收到数据）";
            stats.remuxed = false;
            stats.finalPath = audioTmp != null ? audioTmp.getAbsolutePath() : null;
            remuxDone.countDown();
            FinishCallback fcbw = finishCallback;
            if (fcbw != null) fcbw.onFinish();
            if (listener != null) listener.onUsbAudioFinished(audioUs > 0, remuxMessage);
            return;
        }

        // ---- remux（异步，不阻塞停止录像）----
        final File fVideo = videoTmp;
        final File fAudio = audioTmp;
        final Listener fl = listener;
        final boolean ok = encOk && audioUs > 0 && fAudio != null && fAudio.length() > 0;
        if (!ok) {
            remuxMessage = "音频文件为空或编码失败（" + (workerError != null
                    ? workerError.getMessage() : "unknown") + "）";
            remuxDone.countDown();
            FinishCallback fcb0 = finishCallback;
            if (fcb0 != null) fcb0.onFinish();
            if (fl != null) {
                fl.onUsbAudioFinished(false, remuxMessage);
            }
            return;
        }
        if (!config.remuxEnabled || fVideo == null) {
            stats.remuxed = false;
            remuxSuccess = true;
            remuxMessage = "已保存独立音轨: " + fAudio.getName();
            remuxDone.countDown();
            FinishCallback fcb1 = finishCallback;
            if (fcb1 != null) fcb1.onFinish();
            if (fl != null) {
                fl.onUsbAudioFinished(true, remuxMessage);
            }
            return;
        }

        new Thread(() -> {
            boolean success = false;
            String msg;
            try {
                long vPts0 = Mp4Probe.firstVideoPtsUs(fVideo);
                stats.videoFirstPtsUs = vPts0;
                // 音频相对视频的起始偏移：两者都在 start() 附近起录，
                // 用"音频首帧 PTS - 视频首帧 PTS"的符号交给 muxer 做钳位。
                long aPts0 = Mp4Probe.firstVideoPtsUs(fAudio);
                long offset = aPts0 - vPts0;
                stats.audioStartOffsetUs = offset;

                File out = new File(fVideo.getParentFile(), baseName(fVideo) + ".muxing.mp4");
                Mp4TrackMerger.Result r = Mp4TrackMerger.merge(fVideo, fAudio, out, offset);
                stats.muxResult = r.toString();
                Log.i(TAG, "merge: " + r);
                if (r.success) {
                    File backup = new File(fVideo.getParentFile(), baseName(fVideo) + ".videoonly.mp4");
                    boolean renamed = false;
                    if (fVideo.exists()) {
                        renamed = fVideo.renameTo(backup);
                        if (!renamed) {
                            // rename 失败（不同分区/被占用）→ 退化为保留两份文件
                            Log.w(TAG, "rename video-only file failed, keeping both");
                        }
                    }
                    boolean moved = out.renameTo(fVideo);
                    if (!moved) {
                        moved = out.renameTo(new File(fVideo.getParentFile(),
                                baseName(fVideo) + ".usbaudio.mp4"));
                    }
                    if (moved) {
                        stats.finalPath = fVideo.getAbsolutePath();
                        stats.remuxed = true;
                        if (fAudio.exists()) fAudio.delete();
                        success = true;
                        msg = "已合并音轨: " + fVideo.getName();
                    } else {
                        msg = "合并完成但无法替换原文件: " + out.getName();
                    }
                } else {
                    msg = "合并失败: " + r.error;
                }
            } catch (Throwable t) {
                Log.e(TAG, "remux failed", t);
                msg = "合并异常: " + t;
            }
            final boolean fs = success;
            final String fm = msg;
            remuxSuccess = fs;
            remuxMessage = fm;
            remuxDone.countDown();
            FinishCallback fcb = finishCallback;
            if (fcb != null) {
                fcb.onFinish();
            }
            if (fl != null) {
                new Handler(context.getMainLooper()).post(() -> fl.onUsbAudioFinished(fs, fm));
            }
        }, "UsbAudioRemux").start();
    }

    /** 立刻放弃（例如 MediaRecorder 启动失败），不写文件头、不做 remux */
    public void abort() {
        stopping = true;
        if (source != null) source.close();
        UacManager mgr = UacManager.get(context);
        mgr.stop();
        if (worker != null) {
            worker.quitSafely();
            worker = null;
        }
        try {
            if (encoder != null) encoder.release();
        } catch (Throwable ignored) {
        }
        mgr.close();
        running = false;
        setStatus(UacStatus.ABORTED, null);
        remuxDone.countDown();
    }

    /**
     * 等待后台 remux 结束（最多 timeoutMs）。
     *
     * <p>Open Camera 的 {@code Preview.videoRecordingStopped()} 需要在
     * {@code stoppedVideo()}（触发媒体库登记）之前知道成品在哪，所以这里做一次有界同步等待：
     * 小文件通常几秒内完成；超大文件超时也不会丢数据——staging 文件已经是"纯视频 MP4"，
     * 调用方可以直接 publish 它，remux 结果仍然会落到同一个路径（后台线程 rename）。
     *
     * @return true 表示 remux 已完成，false 表示超时
     */
    public boolean awaitRemux(long timeoutMs) {
        try {
            return remuxDone.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** register a one-shot callback; fires immediately if remux already finished */
    public void setFinishCallback(FinishCallback cb) {
        finishCallback = cb;
        if (remuxDone.getCount() == 0 && cb != null) {
            cb.onFinish();
        }
    }

    public boolean isRemuxFinished() {
        return remuxDone.getCount() == 0;
    }

    public boolean isRemuxSuccess() {
        return remuxSuccess;
    }

    public String getRemuxMessage() {
        return remuxMessage;
    }

    // ==================================================================
    // 小工具
    // ==================================================================

    private void reportError(Listener listener, String message) {
        Log.e(TAG, message);
        if (listener != null) listener.onUsbAudioError(message);
    }

    private static String baseName(File f) {
        String n = f.getName();
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(0, dot) : n;
    }
}
