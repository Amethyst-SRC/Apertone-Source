package io.uac.core.align;

import java.util.Locale;

/**
 * 按 ppm 漂移把 UAC PCM 重采样到参考轨时间轴（单声道 16-bit，纯 Java，主机可测）。
 *
 * <h3>推导（符号必须和 {@link Alignment} 一致）</h3>
 * 设 g = 1 + ppm×1e-6。UAC 时钟偏快（ppm &gt; 0）意味着"同样的物理时长，我们多采了样本"，
 * 也就是 UAC 侧的时间戳跑得比真实时间快：capTime = realTime·g。
 * <pre>
 *   realTime   = capTime / g
 *   outIndex / outRate = (inIndex / inRate) / g
 *   inIndex            = outIndex × (inRate/outRate) × g
 * </pre>
 * 所以<b>每个输出样本消耗的输入样本数</b> step = (inRate/outRate)×g：
 * ppm &gt; 0 时 step &gt; 1（丢样本，输出变短）—— 正好抵消我们的时钟跑快。
 *
 * <h3>实现</h3>
 * 内部维护一块"未消费输入"窗口 {@code buf}，输入按 chunk 追加，输出按需消费。
 * 这样可以：
 * <ul>
 *   <li>跨 chunk 无接缝（相位 {@code pos} 与上一块的最后样本都保留）；</li>
 *   <li>同时支持升采样（step &lt; 1，需要回看上一样本）和降采样（step &gt; 1）；</li>
 *   <li>不要求调用方对齐块边界。</li>
 * </ul>
 * 插值是线性插值（16-bit 素材、ppm 级拉伸，线性插值引入的误差远小于 1 LSB 的量化噪声；
 * 更高阶插值对"补偿时钟"这个用途没有可听收益）。
 *
 * <p>内存：{@code buf} 只保留"当前未消费 + 一个回看样本"，与总长无关。
 * 线程模型：非线程安全，单线程使用。
 */
public final class DriftCorrector {

    private final int inRate;
    private final int outRate;
    private final double ppm;
    /** 每个输出样本消耗的输入样本数 = (inRate/outRate)·g。 */
    private final double step;

    private short[] buf = new short[1 << 16];
    private int bufLen;
    /** buf[0] 对应的全局输入样本下标。 */
    private long bufStart;
    /** 下一个输出样本对应的全局输入位置（double，单调递增）。 */
    private double pos;

    private short[] out = new short[1 << 12];
    private int outLen;
    private long produced;

    /**
     * @param inRate  UAC 轨采样率
     * @param outRate 目标（参考轨）采样率
     * @param ppm     漂移；正 = UAC 时钟偏快，与 {@link Alignment#driftPpm} 同号
     */
    public DriftCorrector(int inRate, int outRate, double ppm) {
        this.inRate = Math.max(1, inRate);
        this.outRate = Math.max(1, outRate);
        double p = Double.isFinite(ppm) ? ppm : 0.0;
        // 夹到 ±1e6 ppm（±100%），防止荒唐输入把 step 变成负数或天文数字
        if (p > 1.0e6) {
            p = 1.0e6;
        } else if (p < -1.0e6) {
            p = -1.0e6;
        }
        this.ppm = p;
        double g = 1.0 + p * 1e-6;
        this.step = ((double) this.inRate / this.outRate) * g;
        this.pos = 0.0;
    }

    /** 步进比：(inRate/outRate)·(1+ppm×1e-6)。可用来核对是不是反了。 */
    public double stepPerOutput() {
        return step;
    }

    public double ppm() {
        return ppm;
    }

    /** 已产出的输出样本总数（累计，不因 take() 归零）。 */
    public long outputSamples() {
        return produced;
    }

    /** 已喂入的输入样本总数。 */
    public long inputSamples() {
        return bufStart + bufLen;
    }

    /** 一次喂入（可以任意分块，块边界不影响结果）。 */
    public void process(short[] in, int off, int len) {
        if (in == null || len <= 0) {
            return;
        }
        if (off < 0 || off + len > in.length) {
            throw new IllegalArgumentException("off/len 越界: off=" + off + " len=" + len
                    + " cap=" + in.length);
        }
        compact();
        if (bufLen + len > buf.length) {
            grow(bufLen + len);
        }
        System.arraycopy(in, off, buf, bufLen, len);
        bufLen += len;
        drain();
    }

    /** 取走到目前为止新产出的样本，并清空输出缓冲（{@link #outputSamples()} 不回退）。 */
    public short[] take() {
        if (outLen == 0) {
            return new short[0];
        }
        short[] r = new short[outLen];
        System.arraycopy(out, 0, r, 0, outLen);
        outLen = 0;
        return r;
    }

    /**
     * 声明"输入已结束"：把最后剩下的那个样本用平坦外推补出来。
     *
     * <p>线性插值要 index 和 index+1 两个输入样本，所以流式循环在"只剩最后 1 个样本"时
     * 会等下一个 chunk。如果输入真的结束了，就少 1 个输出样本（ppm=0、同采样率时
     * 会变成 N-1）。收尾调用本方法后，恒等情形严格输出 N 个样本。
     * 流式使用（后面还会继续喂）时<b>不要</b>调用它，否则块边界会引入 1 个平坦样本。
     */
    public void finish() {
        compact();
        while (true) {
            long i = (long) Math.floor(pos);
            long rel = i - bufStart;
            if (rel < 0 || rel >= bufLen) {
                return;
            }
            int v0 = buf[(int) rel];
            int v1 = (rel + 1 < bufLen) ? buf[(int) rel + 1] : v0;
            double frac = pos - i;
            emit((int) Math.round(v0 + (v1 - v0) * frac));
            pos += step;
        }
    }

    /** 便利方法：一次性把整段 PCM 转完（内部仍走流式路径）。 */
    public static short[] convert(short[] in, int inRate, int outRate, double ppm) {
        DriftCorrector dc = new DriftCorrector(inRate, outRate, ppm);
        dc.process(in, 0, in == null ? 0 : in.length);
        return dc.take();
    }

    public String describe() {
        return String.format(Locale.US, "drift %d→%dHz ppm=%+.1f step=%.9f out=%d",
                inRate, outRate, ppm, step, produced);
    }

    // ---------------------------------------------------------------- 内部

    private void compact() {
        // 只保留"下一个输出样本还要回看的那一个输入样本"
        long keepFrom = (long) Math.floor(pos) - 1;
        long drop = keepFrom - bufStart;
        if (drop <= 0) {
            return;
        }
        if (drop >= bufLen) {
            // 理论上不会发生（pos 只会停在 buf 末尾附近），保险处理
            bufStart += bufLen;
            bufLen = 0;
            return;
        }
        System.arraycopy(buf, (int) drop, buf, 0, (int) (bufLen - drop));
        bufLen -= (int) drop;
        bufStart += drop;
    }

    private void drain() {
        while (true) {
            long i = (long) Math.floor(pos);
            long rel = i - bufStart;
            if (rel < 0 || rel + 1 >= bufLen) {
                return; // 需要更多输入
            }
            int v0 = buf[(int) rel];
            int v1 = buf[(int) rel + 1];
            double frac = pos - i;
            int v = (int) Math.round(v0 + (v1 - v0) * frac);
            emit(v);
            pos += step;
        }
    }

    private void emit(int v) {
        if (v > 32767) {
            v = 32767;
        } else if (v < -32768) {
            v = -32768;
        }
        if (outLen >= out.length) {
            int cap = out.length * 2;
            while (cap <= outLen) {
                cap *= 2;
            }
            short[] n = new short[cap];
            System.arraycopy(out, 0, n, 0, outLen);
            out = n;
        }
        out[outLen++] = (short) v;
        produced++;
    }

    private void grow(int need) {
        int cap = buf.length;
        while (cap < need) {
            cap *= 2;
        }
        short[] n = new short[cap];
        System.arraycopy(buf, 0, n, 0, bufLen);
        buf = n;
    }
}
