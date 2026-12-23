package io.uac.core.align;

import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.Random;

/**
 * io.uac.core.align 的主机 JVM 自测（不依赖 JUnit，可直接 javac + java 跑）。
 *
 * <p>覆盖：
 * <ol>
 *   <li>外部合成向量（由 build/align_test/gen_vectors.py 生成）上的 offset / ppm 精度；</li>
 *   <li>内置合成向量的 offset / ppm 精度（含负偏移、异采样率）；</li>
 *   <li>"1 小时量级"性能与复杂度验证（默认 10 分钟，可用 -Dperf.dur=3600 跑真 1 小时）；</li>
 *   <li>{@link DriftCorrector} 的符号、分块一致性、输出长度；</li>
 *   <li>{@link WavIo} 往返 + 真机 WAV 帧数校验。</li>
 * </ol>
 *
 * <p>用法（仓库根）：
 * <pre>
 *   javac -encoding UTF-8 -d build/align_test/classes uac-core/src/main/java/io/uac/core/align/*.java
 *         uac-core/src/test/java/io/uac/core/align/AlignSelfTest.java
 *   java -Xmx1g -cp build/align_test/classes io.uac.core.align.AlignSelfTest [ref.wav cap.wav offsetUs ppm]
 * </pre>
 *
 * <p>退出码：0 全通过；1 有失败项。
 */
public final class AlignSelfTest {

    private static int pass;
    private static int fail;

    /** 真机素材目录（存在就校验帧数）。 */
    private static final String DEVICE_WAV =
            "projects\\01-uac-core\\work\\device_out\\oc_usbvideo_1794032120888.usbaudio.wav";

    public static void main(String[] args) throws Exception {
        System.out.println("== io.uac.core.align self test ==");
        System.out.println("java=" + System.getProperty("java.version")
                + " maxHeapMb=" + (Runtime.getRuntime().maxMemory() >> 20));

        if (args.length >= 4) {
            String refWav = args[0];
            String capWav = args[1];
            long expOffUs = Long.parseLong(args[2]);
            double expPpm = Double.parseDouble(args[3]);
            double tolOffMs = args.length >= 5 ? Double.parseDouble(args[4]) : 5.0;
            double tolPpm = args.length >= 6 ? Double.parseDouble(args[5]) : 20.0;
            caseExternal(refWav, capWav, expOffUs, expPpm, tolOffMs, tolPpm);
        } else {
            System.out.println("[skip] 未传外部向量参数（ref.wav cap.wav offsetUs ppm）");
        }

        caseSynthetic("内置向量 A: 60s/48k offset=+123ms ppm=+120",
                60.0, 48000, 48000, 0.123, 120.0, 57.0, 30.0, 5.0, 20.0);
        caseSynthetic("内置向量 B: 75s/48k→44.1k offset=-450ms ppm=-85",
                75.0, 48000, 44100, -0.450, -85.0, 72.0, 24.0, 5.0, 20.0);
        caseDriftCorrector();
        caseWavIo();
        caseRealDeviceWav();
        casePerf();

        System.out.println();
        System.out.println("== 结果：PASS " + pass + " / FAIL " + fail + " ==");
        if (fail > 0) {
            System.exit(1);
        }
    }

    // ==================================================================
    // 1. 外部向量
    // ==================================================================

    private static void caseExternal(String refWav, String capWav, long expOffUs, double expPpm,
                                     double tolOffMs, double tolPpm) throws IOException {
        System.out.println();
        System.out.println("-- 外部合成向量 --");
        WavIo.Info ri = WavIo.probe(refWav);
        WavIo.Info ci = WavIo.probe(capWav);
        short[] ref = WavIo.readMono(refWav, ri.sampleRate);
        short[] cap = WavIo.readMono(capWav, ci.sampleRate);
        System.out.println("  ref " + ri.describe() + " → mono=" + ref.length);
        System.out.println("  cap " + ci.describe() + " → mono=" + cap.length);

        long t0 = System.nanoTime();
        Alignment a = Aligner.align(ref, ri.sampleRate, cap, ci.sampleRate, 3000);
        long ms = (System.nanoTime() - t0) / 1000000L;
        System.out.println("  " + a.describe() + "  [" + ms + " ms]");

        double offErrMs = Math.abs(a.offsetUs - expOffUs) / 1000.0;
        double ppmErr = Math.abs(a.driftPpm - expPpm);
        check("外部向量 offset", offErrMs < tolOffMs,
                String.format(Locale.US, "err=%.2fms (<=%.1f) got=%d exp=%d",
                        offErrMs, tolOffMs, a.offsetUs, expOffUs));
        check("外部向量 ppm", ppmErr < tolPpm,
                String.format(Locale.US, "err=%.2fppm (<=%.1f) got=%.2f exp=%.1f",
                        ppmErr, tolPpm, a.driftPpm, expPpm));
        check("外部向量 confidence", a.confidence > 0.3f,
                String.format(Locale.US, "conf=%.3f", a.confidence));
    }

    // ==================================================================
    // 2. 内置合成向量
    // ==================================================================

    private static void caseSynthetic(String title, double durSec, int refRate, int capRate,
                                      double expOffsetSec, double expPpm, double endSec,
                                      double snrDb, double tolOffMs, double tolPpm) {
        System.out.println();
        System.out.println("-- " + title + " --");
        long tGen = System.nanoTime();
        short[] ref = synthRef(refRate, durSec, 0x5EED0001L, snrDb);
        short[] cap = synthCap(ref, refRate, capRate, expOffsetSec, expPpm, endSec, snrDb - 6.0,
                0x5EED0002L);
        long genMs = (System.nanoTime() - tGen) / 1000000L;
        System.out.println("  synth: ref=" + ref.length + " cap=" + cap.length
                + " (" + genMs + " ms)");

        long t0 = System.nanoTime();
        Alignment coarse = Aligner.coarseAlign(ref, refRate, cap, capRate, 3000);
        long cMs = (System.nanoTime() - t0) / 1000000L;
        t0 = System.nanoTime();
        Alignment a = Aligner.align(ref, refRate, cap, capRate, 3000);
        long aMs = (System.nanoTime() - t0) / 1000000L;

        System.out.println("  coarse: " + coarse.describe() + "  [" + cMs + " ms]");
        System.out.println("  full  : " + a.describe() + "  [" + aMs + " ms]");

        double expOffUs = Math.round(expOffsetSec * 1e6);
        double cErrMs = Math.abs(coarse.offsetUs - expOffUs) / 1000.0;
        double offErrMs = Math.abs(a.offsetUs - expOffUs) / 1000.0;
        double ppmErr = Math.abs(a.driftPpm - expPpm);
        check(title + " 粗 offset", cErrMs < tolOffMs,
                String.format(Locale.US, "err=%.2fms", cErrMs));
        check(title + " offset", offErrMs < tolOffMs,
                String.format(Locale.US, "err=%.2fms (<=%.1f)", offErrMs, tolOffMs));
        check(title + " ppm", ppmErr < tolPpm,
                String.format(Locale.US, "err=%.2fppm (<=%.1f) got=%.2f", ppmErr, tolPpm,
                        a.driftPpm));
    }

    // ==================================================================
    // 3. DriftCorrector
    // ==================================================================

    private static void caseDriftCorrector() {
        System.out.println();
        System.out.println("-- DriftCorrector --");
        int n = 48000 * 600; // 10 分钟
        short[] ramp = new short[n];
        for (int i = 0; i < n; i++) {
            ramp[i] = (short) ((i % 2000) - 1000);
        }
        // ppm=0 且同采样率：应当逐样本拷贝
        DriftCorrector id0 = new DriftCorrector(48000, 48000, 0.0);
        id0.process(ramp, 0, n);
        short[] idNoFlush = id0.take();          // 未 finish：少最后 1 个样本（线性插值要右邻居）
        DriftCorrector id = new DriftCorrector(48000, 48000, 0.0);
        id.process(ramp, 0, n);
        id.finish();                             // 声明输入结束 → 平坦外推补最后 1 个样本
        short[] idOut = id.take();
        check("ppm=0 恒等", idOut.length == n && idOut[12345] == ramp[12345],
                "len=" + idOut.length + " (exp " + n + ") step=" + id.stepPerOutput()
                        + " 未 finish=" + idNoFlush.length);

        // ppm=+120（时钟偏快）：600s 输入应输出 600s/1.00012，即少 ~72ms
        DriftCorrector dc = new DriftCorrector(48000, 48000, 120.0);
        dc.process(ramp, 0, n);
        short[] out = dc.take();
        long exp = Math.round(n / 1.00012);
        check("ppm=+120 输出长度", Math.abs(out.length - exp) <= 4,
                "len=" + out.length + " exp≈" + exp + " deltaMs="
                        + String.format(Locale.US, "%.2f", (out.length - n) / 48.0));
        check("ppm=+120 step", dc.stepPerOutput() > 1.0,
                String.format(Locale.US, "step=%.9f", dc.stepPerOutput()));

        // ppm=-120（时钟偏慢）：输出应当变长
        DriftCorrector dc2 = new DriftCorrector(48000, 48000, -120.0);
        short[] out2 = DriftCorrector.convert(ramp, 48000, 48000, -120.0);
        check("ppm=-120 输出长度", out2.length > n && dc2.stepPerOutput() < 1.0,
                "len=" + out2.length + " > " + n + " step="
                        + String.format(Locale.US, "%.9f", dc2.stepPerOutput()));

        // 分块喂 == 一次喂（块边界不能产生接缝/丢点）
        DriftCorrector chunked = new DriftCorrector(48000, 44100, 250.0);
        int[] cuts = {0, 17, 4096, 4097, 100000, n - 1, n};
        for (int i = 0; i + 1 < cuts.length; i++) {
            int off = cuts[i];
            int len = cuts[i + 1] - off;
            if (len > 0) {
                chunked.process(ramp, off, len);
            }
        }
        short[] chunkOut = chunked.take();
        short[] wholeOut = DriftCorrector.convert(ramp, 48000, 44100, 250.0);
        boolean same = chunkOut.length == wholeOut.length;
        if (same) {
            for (int i = 0; i < chunkOut.length; i++) {
                if (chunkOut[i] != wholeOut[i]) {
                    same = false;
                    System.out.println("  first mismatch @" + i + " " + chunkOut[i] + " vs "
                            + wholeOut[i]);
                    break;
                }
            }
        }
        check("分块=整块", same, "chunked=" + chunkOut.length + " whole=" + wholeOut.length);

        // 48k→16k 降采样（step=3）长度检查
        short[] down = DriftCorrector.convert(ramp, 48000, 16000, 0.0);
        check("48k→16k", Math.abs(down.length - n / 3) <= 3, "len=" + down.length);
    }

    // ==================================================================
    // 4. WavIo 往返
    // ==================================================================

    private static void caseWavIo() throws IOException {
        System.out.println();
        System.out.println("-- WavIo 往返 --");
        File dir = new File("build\\align_test\\tmp");
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("无法创建 " + dir);
        }
        String p = new File(dir, "roundtrip.wav").getPath();
        short[] pcm = new short[48000];
        for (int i = 0; i < pcm.length; i++) {
            pcm[i] = (short) (Math.sin(i * 0.01) * 20000);
        }
        WavIo.writeMono(p, pcm, 48000);
        WavIo.Info info = WavIo.probe(p);
        short[] back = WavIo.readMono(p, 48000);
        boolean eq = back.length == pcm.length;
        if (eq) {
            for (int i = 0; i < pcm.length; i++) {
                if (pcm[i] != back[i]) {
                    eq = false;
                    break;
                }
            }
        }
        check("write→probe frames", info.frames() == pcm.length, info.describe());
        check("write→read 数据一致", eq, "len=" + back.length);

        // 重采样分支
        short[] half = WavIo.readMono(p, 24000);
        check("readMono 24k 抽取", Math.abs(half.length - 24000) <= 1, "len=" + half.length);
        short[] up = WavIo.readMono(p, 44100);
        check("readMono 44.1k 插值", Math.abs(up.length - 44100) <= 2, "len=" + up.length);

        // 通过 Aligner 的便捷入口读 WAV（纯 Java 分支）
        short[] viaAligner = Aligner.readMonoAudio(p, 48000);
        check("Aligner.readMonoAudio(.wav)", viaAligner.length == pcm.length,
                "len=" + viaAligner.length);

        // .mp4 在主机 JVM 上必须抛出一条说清楚的 IOException（反射找不到 android 解码器）
        try {
            String bogus = new File(dir, "fake.mp4").getPath();
            java.io.RandomAccessFile raf = new java.io.RandomAccessFile(bogus, "rw");
            byte[] h = new byte[16];
            h[4] = 'f';
            h[5] = 't';
            h[6] = 'y';
            h[7] = 'p';
            raf.write(h);
            raf.close();
            Aligner.readMonoAudio(bogus, 48000);
            check("readMonoAudio(.mp4) 主机行为", false, "预期抛 IOException，实际返回了数组");
        } catch (IOException e) {
            check("readMonoAudio(.mp4) 主机行为", true,
                    "IOException: " + e.getMessage());
        }
    }

    // ==================================================================
    // 5. 真机 WAV 帧数校验
    // ==================================================================

    private static void caseRealDeviceWav() {
        System.out.println();
        System.out.println("-- 真机 WAV 帧数校验 --");
        File f = new File(DEVICE_WAV);
        if (!f.isFile()) {
            System.out.println("  [skip] 找不到 " + DEVICE_WAV);
            return;
        }
        try {
            WavIo.Info info = WavIo.probe(f.getPath());
            long fileLen = f.length();
            long expectFromFile = (fileLen - info.dataOffset) / info.frameBytes();
            long declaredFrames = info.declaredDataBytes / info.frameBytes();
            System.out.println("  file=" + fileLen + " " + info.describe());
            check("真机 WAV dataBytes=文件长度夹紧", info.dataBytes == fileLen - info.dataOffset,
                    "dataBytes=" + info.dataBytes + " avail=" + (fileLen - info.dataOffset)
                            + " declared=" + info.declaredDataBytes);
            check("真机 WAV frames=(len-44)/2", info.frames() == expectFromFile,
                    "frames=" + info.frames() + " expect=" + expectFromFile
                            + " declaredFrames=" + declaredFrames);
            short[] pcm = WavIo.readMono(f.getPath(), info.sampleRate);
            check("真机 WAV readMono 长度", pcm.length == expectFromFile,
                    "read=" + pcm.length + " expect=" + expectFromFile);
            double peak = 0;
            double sum = 0;
            for (short v : pcm) {
                peak = Math.max(peak, Math.abs(v));
                sum += (double) v * v;
            }
            System.out.println(String.format(Locale.US,
                    "  电平: peak=%.0f rms=%.1f  时长=%.3fs",
                    peak, Math.sqrt(sum / Math.max(1, pcm.length)),
                    pcm.length / (double) info.sampleRate));
            check("真机 WAV 有内容", peak > 100, "peak=" + peak);
        } catch (IOException e) {
            check("真机 WAV 读取", false, e.toString());
        }
    }

    // ==================================================================
    // 6. 性能（1 小时量级）
    // ==================================================================

    private static void casePerf() {
        double durSec = Double.parseDouble(System.getProperty("perf.dur", "600"));
        double limitMs = Double.parseDouble(System.getProperty("perf.limit.ms", "120000"));
        System.out.println();
        System.out.println("-- 性能：48kHz 单声道 " + durSec + " s/轨（"
                + (long) (durSec * 48000) + " 样本/轨）--");
        int rate = 48000;
        long tGen = System.nanoTime();
        short[] ref = synthFast(rate, durSec, 0xC0FFEEL);
        System.out.println("  合成 ref 用时 " + ((System.nanoTime() - tGen) / 1000000L) + " ms, "
                + (ref.length * 2L >> 20) + " MB");
        long tCap = System.nanoTime();
        short[] cap = synthCopy(ref, rate, 0.640, 150.0);
        System.out.println("  合成 cap 用时 " + ((System.nanoTime() - tCap) / 1000000L) + " ms, "
                + (cap.length * 2L >> 20) + " MB");

        long t0 = System.nanoTime();
        Alignment a = Aligner.align(ref, rate, cap, rate, 3000);
        double ms = (System.nanoTime() - t0) / 1e6;
        System.out.println("  " + a.describe());
        System.out.println(String.format(Locale.US,
                "  耗时 %.0f ms（样本 %d，等效 %.0f 万样本/秒）；峰值后堆 %d MB",
                ms, ref.length + cap.length, (ref.length + cap.length) / ms / 1e4,
                (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) >> 20));
        double offErr = Math.abs(a.offsetUs - 640000) / 1000.0;
        double ppmErr = Math.abs(a.driftPpm - 150.0);
        check("性能用例 offset", offErr < 5.0, String.format(Locale.US, "err=%.2fms", offErr));
        check("性能用例 ppm", ppmErr < 20.0, String.format(Locale.US, "err=%.2fppm", ppmErr));
        check("性能预算", ms < limitMs,
                String.format(Locale.US, "%.0fms < %.0fms", ms, limitMs));
    }

    // ==================================================================
    // 合成工具
    // ==================================================================

    /**
     * 合成"类音乐"参考轨：两极点着色噪声（宽带、非周期）+ 随机 100ms 能量包络（含静音段）+ 底噪。
     * 用 LCG 而不是 java.util.Random，避免每样本对象开销，10 分钟/1 小时也能秒级生成。
     */
    static short[] synthRef(int rate, double durSec, long seed, double snrDb) {
        int n = (int) Math.round(rate * durSec);
        short[] raw = new short[n];
        long s = seed;
        double y1 = 0;
        double y2 = 0;
        double cur = 0.6;
        double target = 0.6;
        int segLen = Math.max(1, rate / 10);
        Random gate = new Random(seed ^ 0x9E3779B97F4A7C15L);
        double peak = 1e-9;
        for (int i = 0; i < n; i++) {
            if (i % segLen == 0) {
                target = 0.15 + 0.85 * gate.nextDouble();
                if (gate.nextDouble() < 0.10) {
                    target = 0.0; // 10% 的 100ms 段静音
                }
            }
            cur += (target - cur) * 0.02;
            s = s * 6364136223846793005L + 1442695040888963407L;
            double w = ((s >>> 40) & 0xFFFFFFL) / (double) 0xFFFFFFL - 0.5;
            y1 += 0.45 * (w - y1);
            y2 += 0.10 * (y1 - y2);
            double v = y2 * cur;
            raw[i] = (short) Math.round(v * 4000.0);
            double av = Math.abs(raw[i]);
            if (av > peak) {
                peak = av;
            }
        }
        double gain = 0.70 * 32767.0 / peak;
        double noiseSigma = 0.70 * 32767.0 / Math.pow(10.0, snrDb / 20.0);
        Random nr = new Random(seed ^ 0xBEEF1234L);
        short[] out = new short[n];
        for (int i = 0; i < n; i++) {
            double v = raw[i] * gain + nr.nextGaussian() * noiseSigma;
            out[i] = clampToShort(v);
        }
        return out;
    }

    /**
     * 由参考轨生成 UAC 轨：cap[p] = ref( offset + p/(capRate·g) )，g = 1+ppm×1e-6。
     * 与 gen_vectors.py 的模型完全一致（线性插值 + 独立底噪）。
     */
    static short[] synthCap(short[] ref, int refRate, int capRate, double offsetSec, double ppm,
                            double endSec, double snrDb, long seed) {
        double g = 1.0 + ppm * 1e-6;
        int n = (int) Math.round((endSec - offsetSec) * g * capRate);
        short[] out = new short[n];
        double noiseSigma = 9000.0 / Math.pow(10.0, snrDb / 20.0);
        Random nr = new Random(seed);
        double rateScale = (double) capRate * g;
        for (int p = 0; p < n; p++) {
            double t = offsetSec + p / rateScale;
            double pos = t * refRate;
            double v;
            if (pos <= 0 || pos >= ref.length - 1) {
                v = 0.0;
            } else {
                int i = (int) pos;
                double fr = pos - i;
                v = ref[i] + (ref[i + 1] - ref[i]) * fr;
            }
            out[p] = clampToShort(v + nr.nextGaussian() * noiseSigma);
        }
        return out;
    }

    /** 性能用例用的极简生成（只要宽带噪声 + 能量起伏，不需要音乐性）。 */
    static short[] synthFast(int rate, double durSec, long seed) {
        int n = (int) Math.round(rate * durSec);
        short[] out = new short[n];
        long s = seed;
        double y1 = 0;
        double y2 = 0;
        double cur = 0.7;
        double target = 0.7;
        int segLen = Math.max(1, rate / 8);
        Random gate = new Random(seed);
        for (int i = 0; i < n; i++) {
            if (i % segLen == 0) {
                target = 0.2 + 0.8 * gate.nextDouble();
                if (gate.nextDouble() < 0.06) {
                    target = 0.0;
                }
            }
            cur += (target - cur) * 0.03;
            s = s * 6364136223846793005L + 1442695040888963407L;
            double w = ((s >>> 40) & 0xFFFFFFL) / (double) 0xFFFFFFL - 0.5;
            y1 += 0.5 * (w - y1);
            y2 += 0.12 * (y1 - y2);
            out[i] = clampToShort(y2 * cur * 26000.0);
        }
        return out;
    }

    /** 只做"漂移 + 平移"的拷贝（不加噪），用于性能用例。 */
    static short[] synthCopy(short[] ref, int rate, double offsetSec, double ppm) {
        double g = 1.0 + ppm * 1e-6;
        double endSec = ref.length / (double) rate - 1.0;
        int n = (int) Math.round((endSec - offsetSec) * g * rate);
        short[] out = new short[n];
        double rateScale = rate * g;
        for (int p = 0; p < n; p++) {
            double pos = (offsetSec + p / rateScale) * rate;
            if (pos <= 0 || pos >= ref.length - 1) {
                out[p] = 0;
                continue;
            }
            int i = (int) pos;
            double fr = pos - i;
            out[p] = clampToShort(ref[i] + (ref[i + 1] - ref[i]) * fr);
        }
        return out;
    }

    private static short clampToShort(double v) {
        long r = Math.round(v);
        if (r > 32767) {
            return 32767;
        }
        if (r < -32768) {
            return -32768;
        }
        return (short) r;
    }

    private static void check(String name, boolean ok, String detail) {
        if (ok) {
            pass++;
            System.out.println("  PASS " + name + "  " + detail);
        } else {
            fail++;
            System.out.println("  FAIL " + name + "  " + detail);
        }
    }
}
