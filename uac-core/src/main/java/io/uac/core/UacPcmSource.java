package io.uac.core;

import android.util.Log;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * UacPcmSource —— USB Audio Class 直读 PCM 的 {@link PcmSource} 实现（native 环形缓冲的 Java 门面）。
 *
 * <p>用途：把 {@link UacNative} 的原始 PCM 统一成
 * "16-bit signed little-endian、交错、1/2 声道、帧对齐、采样率可用" 的字节流，
 * 交给 {@link AacAudioEncoder}。做四件事：
 * <ol>
 *   <li><b>位深归一</b>：native 通常已输出 16-bit（见 {@link UacNative} 注释），
 *       此时零拷贝透传；若 {@code nativeDeviceInfo()=... out=24/32} 或设备是
 *       subframe=3/4 且 native 未转换，则按 USB Audio 约定（24-bit 数据 MSB 对齐）取高 16 位。</li>
 *   <li><b>声道归一</b>：&gt;2 声道 → "偶数声道平均=L，奇数声道平均=R" 降混成 2ch；1 声道时按需复制成 2ch 由上层决定。</li>
 *   <li><b>帧对齐</b>：{@code nativeReadBlocking} 可能返回非整帧字节数，本类用 carry 缓冲把零头留到下次，
 *       对外返回的字节数永远是 (outChannels*2) 的整数倍（或 0 / -1）。</li>
 *   <li><b>采样率归一</b>：捕获采样率与目标（编码器）采样率不同时，用
 *       {@link PcmResampler} 转换（整数比盒式优先），输出溢出部分留到下次 read。</li>
 * </ol>
 *
 * <p>线程模型：{@link #read(byte[], int, int)} 由单一采集线程独占调用（native <b>阻塞读</b>，
 * 最多 {@link #DEFAULT_READ_TIMEOUT_MS}，Java 侧不忙轮询）。{@link #close()} 可从任意线程调用：
 * 它先 {@code nativeStop()}/{@code manager.stop()} 把阻塞读打断，再关句柄。
 *
 * <p>时间戳策略：不产生时戳。音轨时间轴完全由 {@link AacAudioEncoder} 按"累计帧数 / sampleRate"
 * 推导，所以本类只要保证顺序正确、不重复、不丢整帧即可。
 *
 * <p>两种构造方式：
 * <ul>
 *   <li>{@link #UacPcmSource(UacManager, int, int, int)} —— 由
 *       {@link UacSession} 使用：设备/选流/起流都已由 UacManager 完成。</li>
 *   <li>{@link #open(int, byte[], int, int, int)} + {@link #start(int, int)} —— 由
 *       {@link UacRecorder} 使用：本类自己驱动 native 的 open/setStream/start。</li>
 * </ul>
 *
 * <p>minSdk 23：只用 JNI 与 java.io/集合，无版本风险。
 */
public final class UacPcmSource implements PcmSource {

    private static final String TAG = "UsbAudio";

    /** 单次阻塞读的最长等待；太小会空转，太大会让 stop() 变慢。 */
    public static final int DEFAULT_READ_TIMEOUT_MS = 200;

    /** native 侧中转缓冲（native 字节）。 */
    private static final int NATIVE_TMP_BYTES = 64 * 1024;
    /** 单次最多处理的帧数，防止一次 read 拉太多。 */
    private static final int MAX_FRAMES_PER_READ = 8192;

    private final UacManager manager;      // null = 本类自己驱动 native
    private final int captureRate;              // 设备采样率
    private final int nativeChannels;           // native 输出的声道数（原始）
    private final int outChannels;              // 归一化后的声道数（1 或 2）
    private final int outRate;                  // 对外报告的采样率（= 编码器采样率）
    private final int bytesPerSample;           // native 每样本容器字节数（2/3/4）
    private final int nativeFrameBytes;
    private final int outFrameBytes;
    private final String deviceInfo;
    private final Map<String, String> infoMap;
    private final PcmResampler resampler;

    private final byte[] nativeTmp = new byte[NATIVE_TMP_BYTES];
    private final byte[] carry = new byte[8];
    private int carryLen;
    private byte[] pcmBuf = new byte[16384];
    private byte[] pendBuf = new byte[16384];
    private int pendOff;
    private int pendLen;

    private volatile boolean running;
    private volatile boolean closed;
    private boolean startedRing;
    private int readTimeoutMs = DEFAULT_READ_TIMEOUT_MS;

    private long framesDelivered;
    private long readCalls;
    private long zeroReads;

    /**
     * @param manager          已经 {@code open()+configure()+start()} 过的门面（非 null）
     * @param captureRate      设备实际采样率（native 报告的 {@code rate}）
     * @param captureChannels  native 输出的声道数
     * @param outRate          对外（编码器）采样率；与 captureRate 不同时自动重采样
     */
    public UacPcmSource(UacManager manager, int captureRate, int captureChannels, int outRate) {
        this(manager, captureRate, captureChannels, outRate, 2,
                manager != null ? manager.deviceInfo() : null, true);
    }

    private UacPcmSource(UacManager manager, int captureRate, int nativeChannels, int outRate,
                         int bytesPerSample, String deviceInfo, boolean preStarted) {
        this.manager = manager;
        this.captureRate = captureRate > 0 ? captureRate : 48000;
        this.nativeChannels = nativeChannels <= 0 ? 1 : nativeChannels;
        this.outChannels = Math.min(2, Math.max(1, this.nativeChannels));
        this.outRate = outRate > 0 ? outRate : this.captureRate;
        this.bytesPerSample = (bytesPerSample >= 2 && bytesPerSample <= 4) ? bytesPerSample : 2;
        this.nativeFrameBytes = this.nativeChannels * this.bytesPerSample;
        this.outFrameBytes = this.outChannels * 2;
        this.deviceInfo = deviceInfo;
        this.infoMap = parseInfo(deviceInfo);
        this.resampler = (this.outRate == this.captureRate)
                ? null : new PcmResampler(this.captureRate, this.outRate, this.outChannels);
        this.running = preStarted;
        if (this.resampler != null) {
            Log.i(TAG, "UacPcmSource: resampling " + this.resampler.describe());
        }
    }

    /**
     * 打开 USB 音频设备（fd 来自 {@code UsbDeviceConnection.getFileDescriptor()}），
     * 解析 {@code nativeDeviceInfo()}，按 (rate, channels, subframe) 选流。此时 iso 环还没起，
     * 要再调 {@link #start(int, int)}。
     *
     * @throws IOException nativeOpen / nativeSetStream 失败，或 native 库未链接
     */
    public static UacPcmSource open(int fd, byte[] rawDescriptors,
                                    int preferRate, int preferChannels, int preferSubframe)
            throws IOException {
        int rc;
        try {
            rc = UacNative.nativeOpen(fd, rawDescriptors);
        } catch (UnsatisfiedLinkError e) {
            throw new IOException("UacNative not linked: " + e.getMessage(), e);
        } catch (RuntimeException e) {
            throw new IOException("nativeOpen threw: " + e, e);
        }
        if (rc != 0) {
            throw new IOException("nativeOpen failed rc=" + rc + " fd=" + fd);
        }

        String info;
        try {
            info = UacNative.nativeDeviceInfo();
        } catch (Throwable t) {
            info = null;
        }
        Map<String, String> map = parseInfo(info);

        int rate = intOf(map, "rate", 0);
        if (rate <= 0) {
            rate = preferRate > 0 ? preferRate : 48000;
        }
        if (preferRate > 0 && rate != preferRate) {
            Log.w(TAG, "UacPcmSource: device rate " + rate + " != requested " + preferRate
                    + ", using device rate");
        }
        int ch = intOf(map, "out_ch", intOf(map, "ch", 2));
        if (ch <= 0) {
            ch = 2;
        }
        int bps = resolveBytesPerSample(map);

        UacPcmSource src = new UacPcmSource(null, rate, ch, rate, bps, info, false);

        int streamRc;
        try {
            streamRc = UacNative.nativeSetStream(rate, Math.min(2, ch), preferSubframe);
        } catch (Throwable t) {
            Log.w(TAG, "UacPcmSource: nativeSetStream threw: " + t);
            streamRc = -1;
        }
        if (streamRc != 0) {
            try {
                UacNative.nativeClose();
            } catch (Throwable ignored) {
            }
            throw new IOException("nativeSetStream(rate=" + rate + ", ch=" + ch
                    + ", subframe=" + preferSubframe + ") failed rc=" + streamRc);
        }
        Log.i(TAG, "UacPcmSource opened: info=" + info + " → native " + ch + "ch/"
                + (bps * 8) + "bit frame=" + src.nativeFrameBytes + "B, out="
                + src.outChannels + "ch@" + src.outRate + "Hz");
        return src;
    }

    /** 起 iso 环（仅 {@link #open} 模式需要；manager 模式返回 true）。 */
    public boolean start(int ringMs, int pktsPerUrb) {
        if (closed) {
            return false;
        }
        if (manager != null) {
            startedRing = true;
            running = true;
            return true;
        }
        int rc;
        try {
            rc = UacNative.nativeStart(ringMs, pktsPerUrb);
        } catch (Throwable t) {
            Log.e(TAG, "UacPcmSource.start: nativeStart threw: " + t, t);
            return false;
        }
        // 契约：nativeStart 返回已提交 URB 数，>0 才算成功
        if (rc <= 0) {
            Log.e(TAG, "UacPcmSource.start: nativeStart rc=" + rc
                    + " (ringMs=" + ringMs + ", pktsPerUrb=" + pktsPerUrb + ")");
            return false;
        }
        running = true;
        startedRing = true;
        Log.i(TAG, "UacPcmSource started: urbs=" + rc + " ringMs=" + ringMs
                + " pktsPerUrb=" + pktsPerUrb + " stats=" + quietStats());
        return true;
    }

    // ------------------------------------------------------------------ PcmSource

    @Override
    public int read(byte[] buf, int off, int len) {
        if (buf == null || len <= 0 || off < 0 || off + len > buf.length) {
            return 0;
        }
        if (closed) {
            return -1;
        }
        // 上次重采样溢出、还没交付完的数据优先
        if (pendLen > 0) {
            int n = Math.min(pendLen, len);
            n = (n / outFrameBytes) * outFrameBytes;
            if (n <= 0) {
                n = Math.min(pendLen, len);
            }
            System.arraycopy(pendBuf, pendOff, buf, off, n);
            pendOff += n;
            pendLen -= n;
            if (pendLen == 0) {
                pendOff = 0;
            }
            return n;
        }
        if (!running) {
            return -1;
        }

        final int maxOutFrames = len / outFrameBytes;
        if (maxOutFrames <= 0) {
            return 0;
        }

        // 需要从 native 拉多少帧才能产出 maxOutFrames 个输出帧
        long wantFrames = maxOutFrames;
        if (resampler != null) {
            wantFrames = (maxOutFrames * (long) captureRate) / Math.max(1, outRate) + 8L;
        }
        if (wantFrames > MAX_FRAMES_PER_READ) {
            wantFrames = MAX_FRAMES_PER_READ;
        }
        if (wantFrames < 1) {
            wantFrames = 1;
        }
        int wantBytes = (int) (wantFrames * nativeFrameBytes) - carryLen;
        wantBytes = (wantBytes / nativeFrameBytes) * nativeFrameBytes;
        if (wantBytes <= 0) {
            wantBytes = nativeFrameBytes;
        }
        if (carryLen + wantBytes > nativeTmp.length) {
            wantBytes = ((nativeTmp.length - carryLen) / nativeFrameBytes) * nativeFrameBytes;
        }
        if (wantBytes <= 0) {
            return 0;
        }
        if (carryLen > 0) {
            System.arraycopy(carry, 0, nativeTmp, 0, carryLen);
        }

        int got;
        try {
            got = UacNative.nativeReadBlocking(nativeTmp, carryLen, wantBytes, readTimeoutMs);
        } catch (Throwable t) {
            Log.e(TAG, "UacPcmSource.read: nativeReadBlocking threw: " + t, t);
            running = false;
            return -1;
        }
        readCalls++;
        if (got < 0) {
            Log.i(TAG, "UacPcmSource.read: native reports end of stream (" + got + ")");
            running = false;
            return -1;
        }
        if (got == 0) {
            zeroReads++;
            return 0;   // 超时/欠载
        }

        final int total = carryLen + got;
        final int frames = total / nativeFrameBytes;
        final int leftover = total - frames * nativeFrameBytes;
        if (leftover > 0) {
            System.arraycopy(nativeTmp, frames * nativeFrameBytes, carry, 0, leftover);
        }
        carryLen = leftover;
        if (frames <= 0) {
            return 0;
        }

        int pcmBytes = frames * outFrameBytes;
        if (pcmBuf.length < pcmBytes) {
            pcmBuf = new byte[pcmBytes + outFrameBytes * 8];
        }
        convert(nativeTmp, 0, frames, pcmBuf, 0);

        byte[] src = pcmBuf;
        int srcLen = pcmBytes;
        if (resampler != null) {
            resampler.process(pcmBuf, 0, pcmBytes);
            src = resampler.getBuffer();
            srcLen = resampler.getLength();
        }
        if (srcLen <= 0) {
            return 0;
        }

        int serve = Math.min(srcLen, len);
        serve = (serve / outFrameBytes) * outFrameBytes;
        if (serve <= 0) {
            serve = Math.min(srcLen, len);
        }
        System.arraycopy(src, 0, buf, off, serve);
        int rest = srcLen - serve;
        if (rest > 0) {
            if (pendBuf.length < rest) {
                pendBuf = new byte[rest + outFrameBytes * 8];
            }
            System.arraycopy(src, serve, pendBuf, 0, rest);
            pendOff = 0;
            pendLen = rest;
        }
        framesDelivered += serve / outFrameBytes;
        return serve;
    }

    @Override
    public int getSampleRate() {
        return outRate;
    }

    @Override
    public int getChannels() {
        return outChannels;
    }

    @Override
    public boolean isRunning() {
        return running && !closed;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        running = false;
        if (manager != null) {
            try {
                manager.stop();     // nativeStop：把阻塞读唤醒
            } catch (Throwable t) {
                Log.w(TAG, "UacPcmSource.close: manager.stop: " + t);
            }
        } else {
            try {
                UacNative.nativeStop();
            } catch (Throwable t) {
                Log.w(TAG, "UacPcmSource.close: nativeStop: " + t);
            }
            try {
                UacNative.nativeClose();
            } catch (Throwable t) {
                Log.w(TAG, "UacPcmSource.close: nativeClose: " + t);
            }
        }
        Log.i(TAG, "UacPcmSource closed: frames=" + framesDelivered + " calls=" + readCalls
                + " zeroReads=" + zeroReads + " stats=" + quietStats());
    }

    // ------------------------------------------------------------------ extras

    /** 采集（设备）采样率，可能 != {@link #getSampleRate()}。 */
    public int getCaptureSampleRate() {
        return captureRate;
    }

    public int getNativeChannels() {
        return nativeChannels;
    }

    /** native 每样本容器字节数（2 = 已经是 16-bit）。 */
    public int getBytesPerSample() {
        return bytesPerSample;
    }

    public boolean isStarted() {
        return startedRing;
    }

    public void setReadTimeoutMs(int ms) {
        if (ms > 0) {
            readTimeoutMs = ms;
        }
    }

    public String getDeviceInfo() {
        return deviceInfo;
    }

    public String getInfoField(String key) {
        return infoMap.get(key);
    }

    public long getFramesDelivered() {
        return framesDelivered;
    }

    public long getZeroReads() {
        return zeroReads;
    }

    public String getNativeStats() {
        return quietStats();
    }

    public long getNativeDropped() {
        try {
            return UacNative.nativeDropped();
        } catch (Throwable t) {
            return -1L;
        }
    }

    public long getNativeFrames() {
        try {
            return UacNative.nativeFrames();
        } catch (Throwable t) {
            return -1L;
        }
    }

    // ------------------------------------------------------------------ internals

    private String quietStats() {
        try {
            return UacNative.nativeStats();
        } catch (Throwable t) {
            return "n/a";
        }
    }

    /** "uac=2 rate=48000 ch=1 out_ch=1 bits=24 subframe=3 ..." → map */
    public static Map<String, String> parseInfo(String info) {
        Map<String, String> map = new LinkedHashMap<>();
        if (info == null) {
            return map;
        }
        for (String p : info.trim().split("\\s+")) {
            if (p.isEmpty()) {
                continue;
            }
            int eq = p.indexOf('=');
            if (eq > 0) {
                map.put(p.substring(0, eq), eq + 1 < p.length() ? p.substring(eq + 1) : "");
            }
        }
        return map;
    }

    /**
     * native 输出每样本占几个字节。
     * 优先 out / out_bits / out_bytes；都缺省时按 "native 已转成 16-bit" 处理
     * （{@link UacNative} 的环形缓冲就是 16-bit signed LE）。
     */
    private static int resolveBytesPerSample(Map<String, String> map) {
        int outBits = intOf(map, "out", intOf(map, "out_bits", 0));
        if (outBits == 16 || outBits == 24 || outBits == 32) {
            return outBits / 8;
        }
        int outBytes = intOf(map, "out_bytes", 0);
        if (outBytes >= 2 && outBytes <= 4) {
            return outBytes;
        }
        int subframe = intOf(map, "subframe", 0);
        if (subframe >= 3 && map.get("out_ch") == null) {
            Log.w(TAG, "UacPcmSource: device subframe=" + subframe
                    + " 且 nativeDeviceInfo 无 out= 字段，按 16-bit 输出处理");
        }
        return 2;
    }

    private static int intOf(Map<String, String> map, String key, int def) {
        String v = map.get(key);
        if (v == null || v.isEmpty()) {
            return def;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            try {
                if (v.startsWith("0x") || v.startsWith("0X")) {
                    return (int) Long.parseLong(v.substring(2), 16);
                }
            } catch (NumberFormatException ignored) {
                // fall through
            }
            return def;
        }
    }

    /** native 字节 → 16-bit LE 交错（outChannels 声道）。 */
    private void convert(byte[] src, int srcOff, int frames, byte[] dst, int dstOff) {
        final int ch = nativeChannels;
        final int bps = bytesPerSample;
        final int frameSrc = ch * bps;

        if (bps == 2 && ch == outChannels) {
            System.arraycopy(src, srcOff, dst, dstOff, frames * ch * 2);
            return;
        }

        int p = dstOff;
        int s = srcOff;
        if (outChannels == 1) {
            for (int f = 0; f < frames; f++) {
                int acc = 0;
                for (int c = 0; c < ch; c++) {
                    acc += sample16(src, s + c * bps, bps);
                }
                int v = acc / ch;
                dst[p++] = (byte) v;
                dst[p++] = (byte) (v >> 8);
                s += frameSrc;
            }
            return;
        }
        for (int f = 0; f < frames; f++) {
            int l;
            int r;
            if (ch == 1) {
                l = sample16(src, s, bps);
                r = l;
            } else if (ch == 2) {
                l = sample16(src, s, bps);
                r = sample16(src, s + bps, bps);
            } else {
                int sumL = 0;
                int sumR = 0;
                int cntL = 0;
                int cntR = 0;
                for (int c = 0; c < ch; c++) {
                    int v = sample16(src, s + c * bps, bps);
                    if ((c & 1) == 0) {
                        sumL += v;
                        cntL++;
                    } else {
                        sumR += v;
                        cntR++;
                    }
                }
                l = cntL > 0 ? sumL / cntL : 0;
                r = cntR > 0 ? sumR / cntR : l;
            }
            dst[p++] = (byte) l;
            dst[p++] = (byte) (l >> 8);
            dst[p++] = (byte) r;
            dst[p++] = (byte) (r >> 8);
            s += frameSrc;
        }
    }

    /**
     * 取一个 16-bit 样本（有符号）。
     * 2 字节：原生 16-bit；3 字节：24-bit（取高 16 位）；4 字节：24-in-32（MSB 对齐，取高 16 位）。
     */
    private static int sample16(byte[] b, int i, int bps) {
        switch (bps) {
            case 2:
                return (short) ((b[i] & 0xFF) | ((b[i + 1] & 0xFF) << 8));
            case 3: {
                int v = (b[i] & 0xFF) | ((b[i + 1] & 0xFF) << 8) | ((b[i + 2] & 0xFF) << 16);
                v = (v << 8) >> 8;   // 符号扩展 24 → 32
                return v >> 8;
            }
            case 4: {
                int v = (b[i] & 0xFF) | ((b[i + 1] & 0xFF) << 8)
                        | ((b[i + 2] & 0xFF) << 16) | ((b[i + 3] & 0xFF) << 24);
                return v >> 16;
            }
            default:
                return 0;
        }
    }
}
