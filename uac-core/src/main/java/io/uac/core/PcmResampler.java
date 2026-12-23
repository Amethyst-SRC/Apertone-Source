package io.uac.core;

/**
 * PcmResampler —— 16-bit LE 交错 PCM 的简单重采样器（整数比盒式 / Q16 线性插值）。
 *
 * <p>用途：USB 设备可能给出 AAC 编码器不接受的采样率（如 384000、192000、88200 之外的怪值），
 * 需要先降到 {@link AacAudioEncoder#SUPPORTED_SAMPLE_RATES} 里的档位（通常是 48000）。
 * {@link AacAudioEncoder} 只接受那些档位，这里是唯一的转换点。
 *
 * <p>两种模式，按输入/输出关系自动选择：
 * <ul>
 *   <li><b>整数比盒式抽取</b>（srcRate &gt; dstRate 且 srcRate % dstRate == 0，例如
 *       384000→48000，factor=8）：每 factor 个输入帧求平均输出 1 帧。相当于
 *       "矩形窗低通 + 抽取"，对 USB 麦克风这种宽带噪声信号够用，且完全无浮点、无相位误差。</li>
 *   <li><b>Q16 定点线性插值</b>（其它比率）：相位用 32 位定点表示，不累加浮点误差。</li>
 * </ul>
 *
 * <p>线程模型：<b>非线程安全</b>，只在单一编码线程里使用（{@link UacRecorder} 的
 * 读线程，或 {@link UacPcmSource} 的 read() 调用线程）。内部状态（盒式累加器 / 上一帧 /
 * 相位）跨调用保留，所以调用边界不会产生接缝或丢帧。
 *
 * <p>时间戳策略：不涉及时戳。重采样是"每 N 帧进、每 M 帧出"的确定性映射，
 * AAC 的 pts 依旧由累计输出帧数推导（见 {@link AacAudioEncoder}）；只要这里不丢帧，
 * 音轨时长就正确。
 *
 * <p>minSdk 23：纯 Java 运算，无 API 依赖。
 */
public final class PcmResampler {

    private final int srcRate;
    private final int dstRate;
    private final int channels;
    private final int frameBytes;
    private final boolean box;
    private final int boxFactor;
    private final long stepQ16;

    private byte[] out = new byte[8192];
    private int outLen;

    // 盒式累加状态
    private final int[] acc;
    private int accFrames;

    // 线性插值状态
    private final short[] prev;
    private boolean hasPrev;
    private long phaseQ16;

    /**
     * @param srcRate  输入采样率
     * @param dstRate  输出采样率
     * @param channels 声道数（1 或 2）
     */
    public PcmResampler(int srcRate, int dstRate, int channels) {
        this.srcRate = Math.max(1, srcRate);
        this.dstRate = Math.max(1, dstRate);
        this.channels = Math.max(1, channels);
        this.frameBytes = this.channels * 2;
        boolean isBox = this.srcRate > this.dstRate && this.srcRate % this.dstRate == 0;
        this.box = isBox;
        this.boxFactor = isBox ? this.srcRate / this.dstRate : 0;
        this.stepQ16 = isBox ? 0L : (((long) this.srcRate) << 16) / this.dstRate;
        this.acc = new int[this.channels];
        this.prev = new short[this.channels];
    }

    /** 整数抽取比（盒式模式下为 factor，否则 0）。 */
    public int getRatio() {
        return box ? boxFactor : 0;
    }

    public int getSrcRate() {
        return srcRate;
    }

    public int getDstRate() {
        return dstRate;
    }

    /** 人类可读的模式描述，用于日志。 */
    public String describe() {
        return box ? ("box " + srcRate + "→" + dstRate + " /" + boxFactor)
                : ("linear " + srcRate + "→" + dstRate + " stepQ16=" + stepQ16);
    }

    public byte[] getBuffer() {
        return out;
    }

    public int getLength() {
        return outLen;
    }

    /**
     * 处理一段输入（len 必须是整帧的整数倍，多余零头会被忽略）。
     * 结果在 {@link #getBuffer()} 的 [0, {@link #getLength()}) 区间内，
     * 下次调用会覆盖，必须在本线程内立即消费。
     */
    public void process(byte[] in, int off, int len) {
        int frames = len / frameBytes;
        outLen = 0;
        if (frames <= 0) {
            return;
        }
        if (box) {
            ensureCapacity((frames / Math.max(1, boxFactor) + 2) * frameBytes);
            processBox(in, off, frames);
        } else {
            int expect = (int) (((long) frames * dstRate) / srcRate) + 4;
            ensureCapacity(expect * frameBytes);
            processLinear(in, off, frames);
        }
    }

    private void processBox(byte[] in, int off, int frames) {
        int p = 0;
        int base = off;
        for (int f = 0; f < frames; f++) {
            for (int c = 0; c < channels; c++) {
                acc[c] += s16(in, base + c * 2);
            }
            accFrames++;
            if (accFrames == boxFactor) {
                for (int c = 0; c < channels; c++) {
                    int v = acc[c] / boxFactor;
                    v = clamp(v);
                    out[p++] = (byte) v;
                    out[p++] = (byte) (v >> 8);
                    acc[c] = 0;
                }
                accFrames = 0;
            }
            base += frameBytes;
        }
        outLen = p;
    }

    private void processLinear(byte[] in, int off, int frames) {
        int p = 0;
        int base = off;
        for (int f = 0; f < frames; f++) {
            if (!hasPrev) {
                for (int c = 0; c < channels; c++) {
                    prev[c] = (short) s16(in, base + c * 2);
                }
                hasPrev = true;
                phaseQ16 = 0L;
                base += frameBytes;
                continue;
            }
            while (phaseQ16 < 65536L) {
                if (p + frameBytes > out.length) {
                    grow(p + frameBytes * 2);
                }
                int frac = (int) (phaseQ16 & 0xFFFFL);
                for (int c = 0; c < channels; c++) {
                    int cur = s16(in, base + c * 2);
                    int pv = prev[c];
                    int v = clamp(pv + (int) (((long) (cur - pv) * frac) >> 16));
                    out[p++] = (byte) v;
                    out[p++] = (byte) (v >> 8);
                }
                phaseQ16 += stepQ16;
            }
            phaseQ16 -= 65536L;
            for (int c = 0; c < channels; c++) {
                prev[c] = (short) s16(in, base + c * 2);
            }
            base += frameBytes;
        }
        outLen = p;
    }

    private static int clamp(int v) {
        if (v > 32767) {
            return 32767;
        }
        if (v < -32768) {
            return -32768;
        }
        return v;
    }

    private static int s16(byte[] b, int i) {
        return (short) ((b[i] & 0xFF) | ((b[i + 1] & 0xFF) << 8));
    }

    private void ensureCapacity(int bytes) {
        if (out.length < bytes) {
            grow(bytes);
        }
    }

    private void grow(int bytes) {
        int cap = out.length;
        while (cap < bytes) {
            cap *= 2;
        }
        byte[] n = new byte[cap];
        System.arraycopy(out, 0, n, 0, outLen);
        out = n;
    }
}
