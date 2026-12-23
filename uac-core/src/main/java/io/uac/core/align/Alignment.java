package io.uac.core.align;

import java.util.Locale;

/**
 * 一次双轨对齐的结果。时间轴以"参考轨"（相机自带音轨）为基准。
 *
 * <h3>符号约定（全工程统一，sidecar / DriftCorrector 都依赖它）</h3>
 * <ul>
 *   <li>{@link #offsetUs}：<b>我们的 UAC 轨第 0 个样本落在参考轨时间轴的哪一刻</b>。
 *       正 = UAC 晚于参考（我们开始录的时刻比相机晚），单位微秒。</li>
 *   <li>{@link #driftPpm}：UAC 时钟相对参考时钟的速度偏差。正 = UAC 时钟偏快
 *       （同样的物理时长里我们的样本更多）。数学上 g = 1 + driftPpm×1e-6，
 *       capTime = realTime×g。</li>
 * </ul>
 *
 * <p>两者合起来就是一条完整的时间轴映射（refTime 为参考轨时间）：
 * <pre>
 *   refTime = offsetSec + capTime / g
 *   capTime = (refTime - offsetSec) * g
 * </pre>
 * 于是"把 UAC 样本 p 放到参考时间轴"就是 t = offsetSec + (p/capRate)/g。
 * 这也正是 {@link DriftCorrector} 里 step = (inRate/outRate)×g 的来源。
 *
 * <p>本类是纯数据对象（不可变），无 android 依赖，可在主机 JVM 上直接使用。
 */
public final class Alignment {

    /** 我们的 UAC 轨相对参考轨的起始偏移（微秒，正 = UAC 晚于参考）。 */
    public final long offsetUs;
    /** 时钟漂移（ppm，正 = UAC 时钟偏快）。 */
    public final double driftPpm;
    /** 0..1，归一化互相关峰值（多个窗口时取均值）。 */
    public final float confidence;
    /** 用于估计漂移的分析窗长（毫秒）；粗对齐时为 0。 */
    public final int windowMs;
    /** 参考轨参与计算的样本数（单声道）。 */
    public final long refSamples;
    /** UAC 轨参与计算的样本数（单声道）。 */
    public final long capSamples;
    /**
     * 新增（不改变上面的契约字段）：峰值不足 / 参与拟合的窗口太少，
     * 结论只可当"兜底参考"。{@link #describe()} 会带 low-confidence 标记。
     */
    public final boolean lowConfidence;

    public Alignment(long offsetUs, double driftPpm, float confidence, int windowMs,
                     long refSamples, long capSamples) {
        this(offsetUs, driftPpm, confidence, windowMs, refSamples, capSamples, false);
    }

    public Alignment(long offsetUs, double driftPpm, float confidence, int windowMs,
                     long refSamples, long capSamples, boolean lowConfidence) {
        this.offsetUs = offsetUs;
        this.driftPpm = Double.isFinite(driftPpm) ? driftPpm : 0.0;
        this.confidence = clamp01(confidence);
        this.windowMs = windowMs;
        this.refSamples = refSamples;
        this.capSamples = capSamples;
        this.lowConfidence = lowConfidence;
    }

    private static float clamp01(float v) {
        if (!Float.isFinite(v) || v < 0f) {
            return 0f;
        }
        return v > 1f ? 1f : v;
    }

    /** 单行人类可读摘要（日志 / Toast / 报告用）。 */
    public String describe() {
        return String.format(Locale.US,
                "offset=%+.1fms drift=%+.1fppm conf=%.2f win=%dms ref=%d cap=%d%s",
                offsetUs / 1000.0, driftPpm, confidence, windowMs, refSamples, capSamples,
                lowConfidence ? " [low-confidence]" : "");
    }

    @Override
    public String toString() {
        return "Alignment(" + describe() + ")";
    }
}
