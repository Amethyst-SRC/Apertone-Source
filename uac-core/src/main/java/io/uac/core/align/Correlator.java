package io.uac.core.align;

/**
 * 对齐用的纯数值工具：盒式降采样、滑窗归一化互相关（NCC）、越界安全切片。
 *
 * <p>包内可见（{@code final class}，非 public），不对外暴露契约，只在 align 包内部用。
 * 无 android 依赖、无第三方依赖。
 *
 * <h3>为什么用"盒式降采样 + 滑窗 NCC"而不是全量 FFT</h3>
 * <ul>
 *   <li>1 小时 48 kHz 单声道 ≈ 1.7×10^8 样本。全量互相关是 O(N·M)，不可行；
 *       全量 FFT 需要 2^28 点复数 FFT ≈ 上百 MB 复数缓冲，主机 JVM 也要吃 GB 级堆。</li>
 *   <li>实际不可行的只是"全量"。把两条轨都盒式降到 100~400 Hz 之后，
 *       搜索范围被限制在 ±maxOffsetMs，代价是 O(窗口长度 × lag 数)，
 *       1 小时素材固定在 10^7 次乘加量级——和素材总长基本无关（线性只出现在降采样那一遍）。</li>
 *   <li>降采样用"矩形窗平均"（盒式），等价于对高频做 sinc 低通再抽取，
 *       对互相关峰位置没有任何偏置：它只压掉高频细节，不改时间对齐。</li>
 * </ul>
 *
 * <h3>归一化</h3>
 * 用去均值的皮尔逊形式，即 NCC = cov(r,c)/sqrt(var(r)·var(c))，值域 [-1,1]。
 * 这样不同音量/不同增益的两段音轨（相机 AGC vs USB 直读原始电平）峰高可比，
 * 直接当 confidence 用。
 */
final class Correlator {

    private Correlator() {
    }

    /** 切片结果：裁剪后的数据 + 它在源数组里的真实起点（可能是 0，也可能就是请求的 start）。 */
    static final class Slice {
        final short[] data;
        final long start;

        Slice(short[] data, long start) {
            this.data = data;
            this.start = start;
        }
    }

    /** NCC 搜索的极值。 */
    static final class Best {
        /** 峰值 [-1,1]；-2 表示"没有算出任何值"。 */
        double score = -2.0;
        /** 最佳平移（特征样本数）：r[refBase+lag+k] ↔ c[cBase+k]。 */
        int lag;
        /** 实际评估过的 lag 个数（诊断用）。 */
        long evals;
    }

    /**
     * 盒式降采样：把 {@code rate} 采样的 16-bit 单声道降到 {@code featRate}，
     * 每 {@code rate/featRate} 个样本求平均。返回 double[] 便于后续做平方和统计。
     *
     * <p>当 featRate ≥ rate 时不做降采样（原样转 double），保证时间尺度语义一致：
     * 无论 rate 是否等于 featRate，返回数组的第 k 个元素都代表时间 k/featRate。
     *
     * @param pcm  源样本
     * @param rate 源采样率
     * @param featRate 目标特征率（≥1）
     */
    static double[] boxDecimate(short[] pcm, int rate, int featRate) {
        int fr = Math.max(1, featRate);
        if (pcm == null || pcm.length == 0) {
            return new double[0];
        }
        if (fr >= rate) {
            double[] out = new double[pcm.length];
            for (int i = 0; i < pcm.length; i++) {
                out[i] = pcm[i];
            }
            return out;
        }
        int n = (int) ((long) pcm.length * fr / rate);
        if (n <= 0) {
            return new double[0];
        }
        double[] out = new double[n];
        double step = (double) rate / fr;
        int s = 0;
        for (int k = 0; k < n; k++) {
            int e = (int) Math.round((k + 1) * step);
            if (e > pcm.length) {
                e = pcm.length;
            }
            if (e <= s) {
                e = Math.min(pcm.length, s + 1);
            }
            // 一个盒子里最多 ~1000 个 16-bit 样本，int 累加绝对不溢出
            int sum = 0;
            for (int i = s; i < e; i++) {
                sum += pcm[i];
            }
            out[k] = (double) sum / (e - s);
            s = e;
        }
        return out;
    }

    /**
     * 越界安全切片：从 {@code src} 的 {@code [start, start+len)} 取出 short[]，
     * 越界部分自动裁掉，真实起点写回 {@link Slice#start}。
     */
    static Slice slice(short[] src, long start, long len) {
        long s = start;
        long e = start + len;
        if (s < 0) {
            s = 0;
        }
        if (e > src.length) {
            e = src.length;
        }
        if (e <= s) {
            return new Slice(new short[0], s);
        }
        int n = (int) (e - s);
        short[] d = new short[n];
        System.arraycopy(src, (int) s, d, 0, n);
        return new Slice(d, s);
    }

    /**
     * 滑窗归一化互相关。
     *
     * <p>比较 {@code r[refBase+lag+k]} 与 {@code c[cBase+k]}（k ∈ [0, win)），
     * lag 遍历 [lagMin, lagMax]。c 窗固定 → 统计量只算一次；
     * r 窗随 lag 平移 → 用滑窗增量维护 sum / sumSq，避免每 lag 重算 O(win) 的统计。
     * 每个 lag 仍需一次 O(win) 的点积，这是 NCC 的固有代价，无法再降。
     *
     * <p>复杂度：O((lagMax-lagMin+1)·win)；额外空间 O(1)。
     */
    static Best searchFeat(double[] r, double[] c, int refBase, int cBase, int win,
                           int lagMin, int lagMax) {
        Best best = new Best();
        if (r == null || c == null || win < 8 || lagMax < lagMin) {
            return best;
        }
        if (cBase < 0 || (long) cBase + win > c.length) {
            return best;
        }
        // c 窗统计（固定）
        double cs = 0.0;
        double cs2 = 0.0;
        for (int k = 0; k < win; k++) {
            double v = c[cBase + k];
            cs += v;
            cs2 += v * v;
        }
        double cMean = cs / win;
        double cVar = cs2 - cs * cMean;
        if (!(cVar > 1e-9)) {
            return best; // 静音窗，互相关无意义
        }
        int rStart = refBase + lagMin;
        if (rStart < 0 || (long) rStart + win > r.length) {
            return best;
        }
        double rs = 0.0;
        double rs2 = 0.0;
        for (int k = 0; k < win; k++) {
            double v = r[rStart + k];
            rs += v;
            rs2 += v * v;
        }
        double bestScore = -2.0;
        int bestLag = lagMin;
        for (int lag = lagMin; lag <= lagMax; lag++) {
            if (lag > lagMin) {
                // 滑窗更新：去掉最老的一个、加入最新的一个
                double outV = r[refBase + lag - 1];
                double inV = r[refBase + lag - 1 + win];
                rs += inV - outV;
                rs2 += inV * inV - outV * outV;
            }
            double rMean = rs / win;
            double rVar = rs2 - rs * rMean;
            if (!(rVar > 1e-9)) {
                continue; // 参考侧静音段，跳过（不更新 best）
            }
            int base = refBase + lag;
            double dot = 0.0;
            for (int k = 0; k < win; k++) {
                dot += r[base + k] * c[cBase + k];
            }
            best.evals++;
            double cov = dot - win * rMean * cMean;
            double score = cov / Math.sqrt(rVar * cVar);
            if (score > 1.0) {
                score = 1.0;
            } else if (score < -1.0) {
                score = -1.0;
            }
            if (score > bestScore) {
                bestScore = score;
                bestLag = lag;
            }
        }
        if (bestScore > -2.0) {
            best.score = bestScore;
            best.lag = bestLag;
        }
        return best;
    }

    /** 一段 double 特征数组的平方和（能量），用于挑"有内容"的窗口。 */
    static double featEnergy(double[] feat, int start, int len) {
        if (feat == null || start < 0 || len <= 0 || (long) start + len > feat.length) {
            return -1.0;
        }
        double s = 0.0;
        for (int i = start; i < start + len; i++) {
            double v = feat[i];
            s += v * v;
        }
        return s;
    }

    /** 一段原始 16-bit 样本的平方和，用于把窗口挪到有声段。 */
    static double pcmEnergy(short[] pcm, int start, int len) {
        return pcmEnergy(pcm, start, len, 1);
    }

    /**
     * 按 stride 抽样的能量（{@code len/stride} 个点求和后按比例放大）。
     *
     * <p>用途：给"把窗口挪到有声段"这种只需要相对比较的场合省 4~8 倍算力，
     * 绝对精度无关紧要。
     */
    static double pcmEnergy(short[] pcm, int start, int len, int stride) {
        if (pcm == null || start < 0 || len <= 0 || (long) start + len > pcm.length) {
            return -1.0;
        }
        int st = Math.max(1, stride);
        double s = 0.0;
        int cnt = 0;
        for (int i = start; i < start + len; i += st) {
            int v = pcm[i];
            s += (double) v * v;
            cnt++;
        }
        return cnt == 0 ? -1.0 : s * st;
    }
}
