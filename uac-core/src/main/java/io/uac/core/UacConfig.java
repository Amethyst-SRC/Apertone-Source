package io.uac.core;

import java.io.File;

/**
 * 一次 UAC 采集会话的配置（与 Preference 字符串解耦）。
 *
 * <p>原来 {@link UacSession#configure(String, String, String, String, int, boolean)} 直接吃
 * SharedPreferences 里的字符串，导致 uac-core 认识"Open Camera 的配置格式"。抽成对象后：
 * <ul>
 *   <li>Open Camera：{@link #fromPrefs} 一行转换；</li>
 *   <li>hook 模块 / 旁挂：直接 new + 设字段，不需要造 Preference 字符串。</li>
 * </ul>
 *
 * <p>所有字段都是"能力探测的输入"，没有一个是机型判断：{@code auto} 表示"让探测结果决定"。
 */
public final class UacConfig {

    /** 输出封装格式。 */
    public enum OutputMode {
        /** 默认：能拿到可用 AAC 速率就写 AAC/MP4，否则自动落 WAV（无损兜底）。 */
        AUTO,
        /** 强制 WAV（44 字节头 + 16-bit PCM）。媒体栈坏掉的 ROM 上唯一可靠出口。 */
        WAV,
        /** 强制 AAC-LC + MP4（本机 MediaCodec/MediaMuxer 可用时）。 */
        AAC_MP4
    }

    /** "auto" = 交给设备回读；数字字符串 = 期望值，设备不支持时仍以设备为准。 */
    public String sampleRatePref = "auto";
    /** "auto" / "1" / "2"。 */
    public String channelsPref = "auto";
    /** "auto" / "16" / "24" / "32"（subframe 字节数 2/3/4 的来源）。 */
    public String bitDepthPref = "auto";
    /** 千比特/秒，单声道上限 128。 */
    public String bitratePref = "128";

    /** iso 环形缓冲时长（毫秒）。越长越抗抖动，代价是停止延迟。 */
    public int ringMs = 2000;
    /** 每个 URB 携带的包数（1..8）。 */
    public int packetsPerUrb = 8;

    /** 收尾时是否把音轨合并回参考视频。 */
    public boolean remuxEnabled = true;

    /** 输出封装。 */
    public OutputMode outputMode = OutputMode.AUTO;

    /** 参考视频（MediaRecorder 正在写的纯视频）；null = 只产音轨，不合并。 */
    public File referenceVideo;

    /** 输出目录；null = 参考视频所在目录，再退到调用方给的目录。 */
    public File outputDir;

    /**
     * 连续零读达到该次数且期间没有收到任何字节时，判定 {@link UacStatus#ZERO_PACKETS}。
     * 单位是"read 次数"，按 readTimeoutMs 换算成时间：默认 200ms × 15 ≈ 3s。
     */
    public int zeroPacketReads = 15;

    /** 单次阻塞读超时（毫秒）。 */
    public int readTimeoutMs = UacPcmSource.DEFAULT_READ_TIMEOUT_MS;

    public UacConfig() {
    }

    // ---------------------------------------------------------------- builder 风格

    public UacConfig sampleRate(String pref) {
        this.sampleRatePref = pref != null ? pref : "auto";
        return this;
    }

    public UacConfig channels(String pref) {
        this.channelsPref = pref != null ? pref : "auto";
        return this;
    }

    public UacConfig bitDepth(String pref) {
        this.bitDepthPref = pref != null ? pref : "auto";
        return this;
    }

    public UacConfig bitrate(String pref) {
        this.bitratePref = pref != null ? pref : "128";
        return this;
    }

    public UacConfig ring(int ms) {
        this.ringMs = ms > 0 ? ms : 2000;
        return this;
    }

    public UacConfig remux(boolean enabled) {
        this.remuxEnabled = enabled;
        return this;
    }

    public UacConfig output(OutputMode mode) {
        this.outputMode = mode != null ? mode : OutputMode.AUTO;
        return this;
    }

    public UacConfig referenceVideo(File f) {
        this.referenceVideo = f;
        return this;
    }

    public UacConfig outputDir(File dir) {
        this.outputDir = dir;
        return this;
    }

    public UacConfig zeroPacketReads(int n) {
        this.zeroPacketReads = n > 0 ? n : 15;
        return this;
    }

    // ---------------------------------------------------------------- 解析

    /**
     * 从 Preference 字符串构造（Open Camera 等宿主的唯一入口）。
     *
     * @param remuxEnabled 收尾是否合并音轨
     */
    public static UacConfig fromPrefs(String sampleRatePref, String channelsPref,
                                      String bitDepthPref, String bitratePref,
                                      int ringMs, boolean remuxEnabled) {
        UacConfig c = new UacConfig();
        c.sampleRatePref = sampleRatePref != null ? sampleRatePref : "auto";
        c.channelsPref = channelsPref != null ? channelsPref : "auto";
        c.bitDepthPref = bitDepthPref != null ? bitDepthPref : "auto";
        c.bitratePref = bitratePref != null ? bitratePref : "128";
        c.ringMs = ringMs > 0 ? ringMs : 2000;
        c.remuxEnabled = remuxEnabled;
        return c;
    }

    public UacConfig copy() {
        UacConfig c = new UacConfig();
        c.sampleRatePref = sampleRatePref;
        c.channelsPref = channelsPref;
        c.bitDepthPref = bitDepthPref;
        c.bitratePref = bitratePref;
        c.ringMs = ringMs;
        c.packetsPerUrb = packetsPerUrb;
        c.remuxEnabled = remuxEnabled;
        c.outputMode = outputMode;
        c.referenceVideo = referenceVideo;
        c.outputDir = outputDir;
        c.zeroPacketReads = zeroPacketReads;
        c.readTimeoutMs = readTimeoutMs;
        return c;
    }

    // ---------------------------------------------------------------- 取值

    /** 解析 sampleRatePref；0 = auto。 */
    public int wantedSampleRate() {
        try {
            return Integer.parseInt(sampleRatePref.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    /** 解析 channelsPref；0 = auto。 */
    public int wantedChannels() {
        if ("1".equals(channelsPref)) {
            return 1;
        }
        if ("2".equals(channelsPref)) {
            return 2;
        }
        return 0;
    }

    /** 解析 bitDepthPref → subframe 字节数；0 = auto。 */
    public int wantedSubframeBytes() {
        if ("16".equals(bitDepthPref)) {
            return 2;
        }
        if ("24".equals(bitDepthPref)) {
            return 3;
        }
        if ("32".equals(bitDepthPref)) {
            return 4;
        }
        return 0;
    }

    /** 解析 bitratePref（千比特/秒 → 比特/秒）。 */
    public int wantedBitrateBps(int fallbackBps) {
        try {
            int kb = Integer.parseInt(bitratePref.trim());
            return kb > 0 ? kb * 1000 : fallbackBps;
        } catch (Exception e) {
            return fallbackBps;
        }
    }

    @Override
    public String toString() {
        return "UacConfig{rate=" + sampleRatePref + " ch=" + channelsPref + " depth=" + bitDepthPref
                + " br=" + bitratePref + " ring=" + ringMs + " remux=" + remuxEnabled
                + " mode=" + outputMode + " ref=" + (referenceVideo != null ? referenceVideo.getName() : "-")
                + "}";
    }
}
