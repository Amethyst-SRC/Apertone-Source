package io.uac.core.align;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 双轨对齐器：把"我们的 UAC 直读音轨"对到"相机自带音轨"的时间轴上。
 *
 * <h3>要解决的两个问题</h3>
 * <ol>
 *   <li><b>起始偏移</b>：MediaRecorder 开始录视频、我们开始读 USB 端点，这两个时刻差几十毫秒到几秒。</li>
 *   <li><b>时钟漂移</b>：相机音频跟 SoC 音频时钟、USB 麦克风跟自己的晶振，两支时钟差 50~300 ppm 很正常。
 *       1 分钟 200 ppm 就是 12 ms，10 分钟 120 ms —— 只对起点不做漂移校正，中后段会明显"错拍"。</li>
 * </ol>
 *
 * <h3>算法骨架（纯 Java，零 android 依赖）</h3>
 * <pre>
 *   粗对齐  : 盒式降采样到 fe（600~3000 Hz）→ 1 s 窗在 ±maxOffsetMs 内做滑窗 NCC
 *             → 级联细化（fe → 8k → maxRate，每级只搜上一级格子的 2 倍）到单样本
 *   局部偏移: 沿时间轴取 7 个窗口（各自按能量挪到有声段），每个窗口在"预测位置 ±R"内做同样的级联细化
 *   漂移拟合: 加权最小二乘 r = a + b·c  →  b = refRate/(capRate·g)  →  ppm = (g-1)·1e6
 *             两遍：第一遍用"无漂移模型"预测、范围放宽；第二遍用第一遍的拟合直线预测、范围收紧
 * </pre>
 *
 * <h3>为什么第一级特征率不能太低（实测结论）</h3>
 * 一开始把特征率压到 400 Hz（20 s 窗）以省算力，结果盒式平均只剩 &lt;200 Hz 的内容：
 * 合成向量里真峰所在位置的 NCC 只有 0.11，而 2000 Hz 特征率下同一位置是 0.93 —— 低带宽
 * 让相关性退化成几个低频正弦的周期性旁瓣，粗解直接锁错（错 32 ms 甚至反号）。
 * 所以 <b>带宽是硬约束、算力是可调项</b>：特征率按"lag 数 × 窗长"的预算反解，
 * 下限定在 600 Hz，典型 maxOffsetMs=3000 时取 3000 Hz（1 s 窗，代价 5.4e7 次乘加）。
 *
 * <h3>复杂度</h3>
 * <ul>
 *   <li>降采样：两遍线性 O(N)，N = 两条轨样本总数（1 小时 48 kHz ≈ 3.4e8 次加法，与搜索无关）。</li>
 *   <li>粗搜索：O(lagCount × winLen) = 2·maxOffsetMs·winSec·fe²/1000，由 {@link #pickFeatRate(int)}
 *       夹在 6e7 以内，<b>与素材总长无关</b>。没有 O(N·M) 全量相关，也不需要 FFT 的 GB 级缓冲。</li>
 *   <li>细化：每级范围缩到上一级的 1/3（特征率 ×3），代价几何衰减，合计 &lt; 1e6。</li>
 *   <li>漂移窗口：2 遍 × 7 窗，第一遍 ~1e7/窗，第二遍 ~1e6/窗。</li>
 * </ul>
 */
public final class Aligner {

    /** 粗搜索窗长（秒）。1 s 足够建立唯一峰，又不至于被漂移抹平（1 s×300 ppm = 0.3 ms）。 */
    private static final double COARSE_WIN_SEC = 1.0;
    /** 漂移拟合的分段窗口数。直线需要 2 点，7 个点能抗 2 个坏窗口。 */
    private static final int DRIFT_WINDOWS = 7;
    /** 漂移窗口的目标窗长（秒）。 */
    private static final double DRIFT_WIN_SEC = 2.0;
    /** 低于该峰值视为不可信（真机/合成素材上正常都在 0.6~0.95）。 */
    private static final double MIN_PEAK = 0.20;
    /** 荒谬漂移（>10%）判为拟合失败。 */
    private static final double MAX_PPM = 100000.0;
    /** 粗搜索的乘加预算（lag 数 × 窗长）。 */
    private static final double COARSE_BUDGET = 6.0e7;

    private Aligner() {
    }

    // ======================================================================
    // 公开 API
    // ======================================================================

    /**
     * 粗对齐：在 ±maxOffsetMs 内求起始偏移，{@code driftPpm = 0}。
     *
     * @param ref         参考轨（相机音轨）16-bit 单声道
     * @param refRate     参考轨采样率
     * @param cap         UAC 轨 16-bit 单声道
     * @param capRate     UAC 轨采样率
     * @param maxOffsetMs 最大可能起始偏移（毫秒），两侧都搜
     */
    public static Alignment coarseAlign(short[] ref, int refRate, short[] cap, int capRate,
                                        int maxOffsetMs) {
        long rs = ref == null ? 0 : ref.length;
        long cs = cap == null ? 0 : cap.length;
        if (rs < 1024 || cs < 1024 || refRate <= 0 || capRate <= 0) {
            return new Alignment(0L, 0.0, 0f, 0, rs, cs, true);
        }
        int fe = pickFeatRate(maxOffsetMs);
        double[] rf = Correlator.boxDecimate(ref, refRate, fe);
        double[] cf = Correlator.boxDecimate(cap, capRate, fe);
        int win = (int) Math.round(COARSE_WIN_SEC * fe);
        win = Math.min(win, Math.min(rf.length, cf.length));
        if (win < 32) {
            return new Alignment(0L, 0.0, 0f, 0, rs, cs, true);
        }
        int lagMax = Math.max(1, (int) Math.round(maxOffsetMs / 1000.0 * fe));

        // 探测窗起点必须留出 ±lagMax 的空间：ref 侧下标不能为负，也不能越过末尾。
        // 否则（例如起点取 0）负偏移就永远搜不到 —— 这是第一版把 +123ms 认成 -120ms 的直接原因之一。
        long loL = lagMax;
        long hiL = Math.min((long) cf.length - win, (long) rf.length - win - lagMax);
        if (hiL < loL) {
            loL = 0;
            hiL = Math.min((long) cf.length - win, (long) rf.length - win);
        }
        if (hiL < loL) {
            return new Alignment(0L, 0.0, 0f, 0, rs, cs, true);
        }
        int base = probeStart(cf, win, (int) loL, (int) hiL);
        int lagMin = Math.max(-lagMax, -base);
        int lagHi = Math.min(lagMax, rf.length - win - base);
        if (lagHi < lagMin) {
            return new Alignment(0L, 0.0, 0f, 0, rs, cs, true);
        }

        Correlator.Best b = Correlator.searchFeat(rf, cf, base, base, win, lagMin, lagHi);
        if (b.score <= -2.0) {
            return new Alignment(0L, 0.0, 0f, 0, rs, cs, true);
        }
        double offSec = b.lag / (double) fe;
        double conf = b.score;

        // 级联细化：从 8000 Hz 起步，每级只搜上一级格子的 1.5 倍
        double cRawProbe = base * (double) capRate / fe;
        Match m = refine(ref, refRate, cap, capRate, Math.round(cRawProbe), offSec,
                1.5 / fe, COARSE_WIN_SEC * 0.75, 8000);
        if (m != null && m.score > conf) {
            offSec = offsetOf(m, refRate, capRate);
            conf = m.score;
        }
        return new Alignment(Math.round(offSec * 1e6), 0.0,
                (float) Math.max(0.0, Math.min(1.0, conf)), 0, rs, cs, conf < MIN_PEAK);
    }

    /**
     * 完整对齐：粗对齐 → 7 个窗口的局部偏移 → 线性拟合得到 ppm 漂移（两遍，第二遍用拟合结果预测）。
     */
    public static Alignment align(short[] ref, int refRate, short[] cap, int capRate,
                                  int maxOffsetMs) {
        Alignment coarse = coarseAlign(ref, refRate, cap, capRate, maxOffsetMs);
        if (ref == null || cap == null || refRate <= 0 || capRate <= 0) {
            return coarse;
        }
        long rs = ref.length;
        long cs = cap.length;
        double refDur = rs / (double) refRate;
        double capDur = cs / (double) capRate;
        double off0 = coarse.offsetUs / 1e6;

        // 交叠区（用 cap 时间表达）：cap 时间 t 必须映射进 [0, refDur]
        double capLo = Math.max(0.0, -off0);
        double capHi = Math.min(capDur, refDur - off0);
        double span = capHi - capLo;
        if (span < 1.0) {
            return new Alignment(coarse.offsetUs, 0.0, coarse.confidence, 0, rs, cs,
                    coarse.lowConfidence);
        }

        int n = DRIFT_WINDOWS;
        double winSec = Math.min(DRIFT_WIN_SEC, span / (n * 1.6));
        if (winSec < 0.25) {
            winSec = Math.max(0.08, span / (n * 1.6));
        }
        // 第一遍的搜索范围：要盖住"粗解不含漂移"的误差（≈|ppm|×span）。
        // 0.10 + span×3.5e-4 ⇒ 60 s 素材 ±0.12 s（2000 ppm）、3600 s 素材 ±0.8 s（220 ppm）。
        double range1 = Math.min(0.8, Math.max(0.10, 0.10 + span * 3.5e-4));

        int winRawCap = (int) Math.round(winSec * capRate);
        if (winRawCap >= cs) {
            winRawCap = (int) Math.max(128, cs / 4);
        }
        long[] cStarts = new long[n];
        int cnt = 0;
        for (int i = 0; i < n; i++) {
            double frac = (n == 1) ? 0.5 : i / (double) (n - 1);
            double t = capLo + (span - winSec) * (0.02 + 0.96 * frac);
            long cStart = Math.round(t * capRate);
            cStart = nudgeToEnergy(cap, cStart, winRawCap);
            if (cStart < 0 || cStart + winRawCap > cs) {
                cStart = Math.max(0, Math.min(cStart, cs - winRawCap));
            }
            if (cStart + winRawCap > cs) {
                continue;
            }
            cStarts[cnt++] = cStart;
        }
        if (cnt < 2) {
            return new Alignment(coarse.offsetUs, 0.0, coarse.confidence,
                    (int) Math.round(winSec * 1000), rs, cs, true);
        }

        // ---- 第一遍：用"无漂移"模型预测 ----
        List<Match> p1 = runWindows(ref, refRate, cap, capRate, cStarts, cnt, winSec, range1,
                off0, null);
        double[] fit;
        if (p1.size() >= 2) {
            fit = fitLine(p1);
        } else {
            fit = new double[]{refRate / (double) capRate, off0 * refRate};
        }

        // ---- 第二遍：用第一遍的直线预测，范围收紧到 ~6σ（下限 25 ms）----
        double sigma = residualSigma(p1, fit);
        double range2 = Math.max(0.025, Math.min(range1, 6.0 * sigma));
        List<Match> p2 = runWindows(ref, refRate, cap, capRate, cStarts, cnt, winSec, range2,
                off0, fit);
        if (p2.size() >= 2) {
            p1 = p2;
            fit = fitLine(p1);
            // 一次离群剔除：残差 > max(2 ms, 3σ) 的窗口（被 BGM 空档/静音带偏）
            double tol = Math.max(0.002 * refRate, 3.0 * residualSigma(p1, fit));
            List<Match> kept = new ArrayList<>();
            for (Match m : p1) {
                double res = m.rRaw - (fit[1] + fit[0] * m.cRaw);
                if (Math.abs(res) <= tol) {
                    kept.add(m);
                }
            }
            if (kept.size() >= 2 && kept.size() < p1.size()) {
                p1 = kept;
                fit = fitLine(p1);
            }
        }

        double b = fit[0];
        double a = fit[1];
        double g = (b == 0.0) ? 1.0 : refRate / (capRate * b);
        double ppm = (g - 1.0) * 1e6;
        boolean low = p1.size() < 2;
        if (!Double.isFinite(ppm) || Math.abs(ppm) > MAX_PPM) {
            ppm = 0.0;
            low = true;
        }
        double offSec = a / refRate;
        if (!Double.isFinite(offSec)) {
            offSec = off0;
            low = true;
        }
        double conf = 0.0;
        for (Match m : p1) {
            conf += m.score;
        }
        conf = p1.isEmpty() ? coarse.confidence : conf / p1.size();
        if (conf < MIN_PEAK) {
            low = true;
        }
        return new Alignment(Math.round(offSec * 1e6), ppm,
                (float) Math.max(0.0, Math.min(1.0, conf)), (int) Math.round(winSec * 1000),
                rs, cs, low);
    }

    /**
     * 便捷读取：从任意路径读成目标采样率的单声道 16-bit。
     *
     * <p>WAV 分支走 {@link WavIo}，<b>纯 Java，主机可跑</b>。
     * MP4 分支需要 android 的 MediaExtractor/MediaCodec；为了不把 {@code android.*} 引进
     * align 包（一旦引进整个包就不能在主机 JVM 上测），这里用<b>反射</b>调
     * {@code io.uac.core.sidecar.Mp4AudioDecoder.decodeMono(String, int)}。
     * 主机 JVM 上没有该类，会得到一条说清楚的 IOException。
     */
    public static short[] readMonoAudio(String path, int targetRate) throws IOException {
        if (path == null) {
            throw new IOException("path == null");
        }
        byte[] magic = new byte[12];
        int got;
        try (RandomAccessFile f = new RandomAccessFile(path, "r")) {
            got = f.read(magic);
        }
        if (got >= 12 && (tag(magic, 0, "RIFF") || tag(magic, 0, "RF64"))
                && tag(magic, 8, "WAVE")) {
            return WavIo.readMono(path, targetRate);
        }
        if (got >= 12 && tag(magic, 4, "ftyp")) {
            return decodeViaAndroid(path, targetRate);
        }
        if (path.toLowerCase(Locale.US).endsWith(".wav")) {
            return WavIo.readMono(path, targetRate);
        }
        return decodeViaAndroid(path, targetRate);
    }

    private static short[] decodeViaAndroid(String path, int targetRate) throws IOException {
        try {
            Class<?> c = Class.forName("io.uac.core.sidecar.Mp4AudioDecoder");
            Method m = c.getMethod("decodeMono", String.class, int.class);
            Object out = m.invoke(null, path, targetRate);
            if (out instanceof short[]) {
                return (short[]) out;
            }
            throw new IOException("Mp4AudioDecoder.decodeMono 返回类型异常: " + path);
        } catch (ClassNotFoundException e) {
            throw new IOException(
                    "非 WAV 输入需要 android 端 io.uac.core.sidecar.Mp4AudioDecoder"
                            + "（主机 JVM 上不可用）: " + path, e);
        } catch (NoSuchMethodException e) {
            throw new IOException("Mp4AudioDecoder.decodeMono(String,int) 缺失: " + path, e);
        } catch (InvocationTargetException e) {
            Throwable t = e.getTargetException();
            if (t instanceof IOException) {
                throw (IOException) t;
            }
            throw new IOException("解码失败: " + path + " : " + t, t);
        } catch (IllegalAccessException e) {
            throw new IOException("Mp4AudioDecoder 不可访问: " + path, e);
        }
    }

    // ======================================================================
    // 内部：特征率与探测窗
    // ======================================================================

    /**
     * 选粗搜索的特征率：由预算反解 fe ≤ sqrt(BUDGET/(2·maxOffSec·winSec))，夹在 [600, 3000]。
     *
     * <p>下限 600 Hz 不是为了省算力，而是<b>带宽红线</b>：低于这个带宽，NCC 会被低频正弦的
     * 周期性旁瓣主导（实测 400 Hz 时真峰只有 0.11，而 2000 Hz 时是 0.93）。
     */
    static int pickFeatRate(int maxOffsetMs) {
        double mo = Math.max(1, maxOffsetMs) / 1000.0;
        double fe = Math.sqrt(COARSE_BUDGET / (2.0 * mo * COARSE_WIN_SEC));
        int r = (int) Math.round(fe);
        if (r < 600) {
            r = 600;
        } else if (r > 3000) {
            r = 3000;
        }
        return r;
    }

    /**
     * 在 [lo, hi] 里找能量最高的窗起点（避免整窗落在静音段）。
     *
     * <p><b>偏向早段</b>：先在 lo 之后的 ~8 个窗里挑最优，只有那里几乎全是静音时才退回全区间最优。
     * 原因：粗解是"局部偏移"，在有漂移的信号上，探测窗越靠后，局部偏移离"起始偏移"越远
     * （120 ppm × 48 s ≈ 5.8 ms）。把窗压在开头的十秒内，这项误差就掉到 1 ms 量级。
     */
    static int probeStart(double[] feat, int win, int lo, int hi) {
        int step = Math.max(1, win / 2);
        int earlyHi = (int) Math.min(hi, (long) lo + 16L * step);
        int bestEarlyPos = lo;
        double bestEarlyE = -1.0;
        int bestAnyPos = lo;
        double bestAnyE = -1.0;
        for (int s = lo; s <= hi; s += step) {
            double e = Correlator.featEnergy(feat, s, win);
            if (e > bestAnyE) {
                bestAnyE = e;
                bestAnyPos = s;
            }
            if (s <= earlyHi && e > bestEarlyE) {
                bestEarlyE = e;
                bestEarlyPos = s;
            }
        }
        if (bestAnyE <= 0.0) {
            return (lo + hi) / 2;
        }
        if (bestEarlyE < 0.02 * bestAnyE) {
            return bestAnyPos; // 开头十秒几乎没内容，只能取全局最优
        }
        return bestEarlyPos;
    }

    // ======================================================================
    // 内部：级联细化
    // ======================================================================

    /** 一对"cap 下标 ↔ ref 下标"的匹配（都是双精度原始样本下标）。 */
    private static final class Match {
        double cRaw;
        double rRaw;
        double score;
    }

    /**
     * 级联细化：从 (capWinStart ↔ offSec) 出发，在 ±rangeSec 内逐级收敛到单样本。
     *
     * <p>级联特征率 = firstRate, ×3, ×9 … maxRate(refRate, capRate 的较小者)；
     * 每级的范围是上一级格子的 2 倍，所以总代价 ≈ 每级"几个 lag × 一个窗"，合计 &lt; 1e6。
     *
     * @param rangeSec  第一级的搜索半径（秒）
     * @param winSec    NCC 窗长（秒）
     * @param firstRate 第一级分析率（漂移窗口用 2000、粗对齐用 8000，都是带宽与代价的折中）
     */
    private static Match refine(short[] ref, int refRate, short[] cap, int capRate,
                                long capWinStart, double offSec, double rangeSec, double winSec,
                                int firstRate) {
        int maxRate = Math.min(refRate, capRate);
        double range = Math.max(1.0 / Math.max(1, maxRate), rangeSec);
        int prevRate = 0;
        Match best = null;
        int rate = Math.min(firstRate, maxRate);
        for (int guard = 0; guard < 8; guard++) {
            if (rate < 8) {
                break;
            }
            if (prevRate > 0) {
                range = 2.0 / prevRate;
            }
            double predRefRaw = (offSec + capWinStart / (double) capRate) * refRate;
            Match m = matchAt(ref, refRate, cap, capRate, capWinStart, predRefRaw,
                    range, winSec, rate);
            if (m == null) {
                break;
            }
            best = m;
            offSec = offsetOf(m, refRate, capRate);
            prevRate = rate;
            if (rate >= maxRate) {
                break;
            }
            rate = Math.min(maxRate, rate * 3);
        }
        return best;
    }

    /** 一对匹配 → "cap 第 0 个样本对应的 ref 时间"（秒，局部不含漂移）。 */
    private static double offsetOf(Match m, int refRate, int capRate) {
        return m.rRaw / refRate - m.cRaw / capRate;
    }

    /**
     * 在分析率 {@code fa} 上求一次最佳匹配。
     *
     * @param capWinStart cap 原始样本下标（窗口起点）
     * @param refPredRaw  预测的 ref 原始样本下标（与 capWinStart 对应）
     */
    private static Match matchAt(short[] ref, int refRate, short[] cap, int capRate,
                                 long capWinStart, double refPredRaw,
                                 double rangeSec, double winSec, int fa) {
        long marginRef = Math.round(rangeSec * refRate);
        long marginCap = Math.round(rangeSec * capRate);
        long winRawRef = Math.round(winSec * refRate);
        long winRawCap = Math.round(winSec * capRate);
        Correlator.Slice cs = Correlator.slice(cap, capWinStart - marginCap,
                2 * marginCap + winRawCap + 2);
        Correlator.Slice rs = Correlator.slice(ref, Math.round(refPredRaw) - marginRef,
                2 * marginRef + winRawRef + 2);
        if (cs.data.length < 8 || rs.data.length < 8) {
            return null;
        }
        double[] cf = Correlator.boxDecimate(cs.data, capRate, fa);
        double[] rf = Correlator.boxDecimate(rs.data, refRate, fa);
        int winFeat = (int) Math.round(winSec * fa);
        int lim = Math.min(cf.length, rf.length);
        if (winFeat > lim) {
            winFeat = lim;
        }
        if (winFeat < 8) {
            return null;
        }
        int cCenter = (int) Math.round((capWinStart - cs.start) * (double) fa / capRate);
        int rCenter = (int) Math.round((refPredRaw - rs.start) * (double) fa / refRate);
        if (cCenter < 0) {
            cCenter = 0;
        }
        if (cCenter > cf.length - winFeat) {
            cCenter = cf.length - winFeat;
        }
        if (rCenter < 0) {
            rCenter = 0;
        }
        int lagRange = (int) Math.ceil(rangeSec * fa);
        int lagMin = Math.max(-lagRange, -rCenter);
        int lagMax = Math.min(lagRange, rf.length - winFeat - rCenter);
        if (lagMax < lagMin) {
            return null;
        }
        Correlator.Best b = Correlator.searchFeat(rf, cf, rCenter, cCenter, winFeat, lagMin, lagMax);
        if (b.score <= -2.0) {
            return null;
        }
        Match m = new Match();
        m.cRaw = cs.start + cCenter * (double) capRate / fa;
        m.rRaw = rs.start + (rCenter + b.lag) * (double) refRate / fa;
        m.score = b.score;
        return m;
    }

    /** 双精度的"级联因子"文档：range = 2/prevRate 保证上一级的量化误差被完全覆盖。 */

    /**
     * 把窗口挪到附近能量最大的位置（避免整窗落在静音/停顿里）。
     * 三级从粗到细（步长 win/8 → /64 → /512），总评估位置 &lt; 60 个，代价 O(60×win)。
     */
    private static long nudgeToEnergy(short[] pcm, long center, int winLen) {
        long maxStart = Math.max(0, pcm.length - (long) winLen);
        if (winLen <= 16 || pcm.length < winLen) {
            return Math.max(0, Math.min(center, maxStart));
        }
        long lo = Math.max(0, center - winLen / 2);
        long hi = Math.min(maxStart, center + winLen / 2);
        if (hi < lo) {
            return Math.max(0, Math.min(center, maxStart));
        }
        long best = lo;
        double bestE = -1.0;
        long step = Math.max(1, winLen / 8);
        long a = lo;
        long b = hi;
        for (int guard = 0; guard < 6; guard++) {
            for (long s = a; s <= b; s += step) {
                double e = Correlator.pcmEnergy(pcm, (int) s, winLen, 4);
                if (e > bestE) {
                    bestE = e;
                    best = s;
                }
            }
            if (step <= 1) {
                break;
            }
            long ns = Math.max(1, step / 8);
            a = Math.max(lo, best - step);
            b = Math.min(hi, best + step);
            step = ns;
        }
        return best;
    }

    // ======================================================================
    // 内部：漂移窗口与拟合
    // ======================================================================

    /**
     * 沿时间轴跑一遍窗口。
     *
     * @param model null = 用 off0 的无漂移模型预测；否则 {b, a} 表示 r = a + b·c
     */
    private static List<Match> runWindows(short[] ref, int refRate, short[] cap, int capRate,
                                          long[] cStarts, int cnt, double winSec, double rangeSec,
                                          double off0, double[] model) {
        List<Match> out = new ArrayList<>();
        for (int i = 0; i < cnt; i++) {
            long cStart = cStarts[i];
            double predRefRaw;
            if (model == null) {
                predRefRaw = (off0 + cStart / (double) capRate) * refRate;
            } else {
                predRefRaw = model[1] + model[0] * cStart;
            }
            double offSec = predRefRaw / refRate - cStart / (double) capRate;
            Match m = refine(ref, refRate, cap, capRate, cStart, offSec, rangeSec, winSec, 2000);
            if (m != null && m.score >= MIN_PEAK) {
                out.add(m);
            }
        }
        return out;
    }

    private static double weight(Match m) {
        double w = m.score * m.score;
        return w < 1e-6 ? 1e-6 : w;
    }

    /** 加权最小二乘：r = fit[1] + fit[0]·c（权 = 峰值²）。@return {斜率 b, 截距 a} */
    private static double[] fitLine(List<Match> pts) {
        double sw = 0.0;
        double sc = 0.0;
        double sr = 0.0;
        double scc = 0.0;
        double scr = 0.0;
        for (Match m : pts) {
            double w = weight(m);
            sw += w;
            sc += w * m.cRaw;
            sr += w * m.rRaw;
            scc += w * m.cRaw * m.cRaw;
            scr += w * m.cRaw * m.rRaw;
        }
        double den = sw * scc - sc * sc;
        if (Math.abs(den) < 1e-9 || sw <= 0) {
            // 所有窗口挤在同一时刻（素材太短）：斜率按 1 处理
            double cAvg = sc / Math.max(1e-9, sw);
            double rAvg = sr / Math.max(1e-9, sw);
            return new double[]{1.0, rAvg - cAvg};
        }
        double b = (sw * scr - sc * sr) / den;
        double a = (sr - b * sc) / sw;
        return new double[]{b, a};
    }

    /** 拟合残差的加权标准差（单位：ref 样本）。 */
    private static double residualSigma(List<Match> pts, double[] fit) {
        if (pts.size() < 2) {
            return 0.05;
        }
        double sw = 0.0;
        double s = 0.0;
        for (Match m : pts) {
            double r = m.rRaw - (fit[1] + fit[0] * m.cRaw);
            double w = weight(m);
            sw += w;
            s += w * r * r;
        }
        return Math.sqrt(s / Math.max(1e-12, sw));
    }

    private static boolean tag(byte[] b, int off, String ascii) {
        if (b.length < off + 4) {
            return false;
        }
        byte[] t = ascii.getBytes(StandardCharsets.US_ASCII);
        for (int i = 0; i < 4; i++) {
            if (b[off + i] != t[i]) {
                return false;
            }
        }
        return true;
    }
}
