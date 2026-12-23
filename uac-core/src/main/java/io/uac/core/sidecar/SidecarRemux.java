package io.uac.core.sidecar;

import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.Locale;

import io.uac.core.UacMp4Remux;
import io.uac.core.align.Alignment;
import io.uac.core.align.Aligner;
import io.uac.core.align.DriftCorrector;
import io.uac.core.align.WavIo;

/**
 * AD-3 旁挂替换音轨：把相机原片的音轨换成我们 USB 直读的 PCM。
 *
 * <h3>为什么要"旁挂"</h3>
 * 本机（Xiaomi HyperOS / Android 13, thyme）的 Java 媒体栈不可用 ——
 * {@code MediaCodec.createXxx()} 与 {@code MediaMuxer.addTrack()} 会在
 * {@code android::MediaCodec} 构造里 SEGV。所以音轨替换不能走 MediaMuxer，
 * 只能落一份 WAV 再交给 {@link UacMp4Remux#nativeRemux} 做容器级重写
 * （视频轨零重编码 passthrough，音频轨写成 QuickTime {@code sowt} PCM）。
 *
 * <h3>三步</h3>
 * <pre>
 *   ① 对齐  : Mp4AudioDecoder 解出相机音轨（参考轨）+ WavIo 读 UAC WAV
 *             → Aligner.align() 得 offsetUs / driftPpm（无参考轨时用 fallbackOffsetUs）
 *   ② 重采样: DriftCorrector(capRate, refRate, ppm) 把 UAC 轨拉到参考轨时间轴
 *             然后按 offsetUs 在头部补静音（offset&gt;0）或裁掉头部（offset&lt;0）
 *   ③ 出片  : 临时 WAV → UacMp4Remux.nativeRemux(原片, wav, 输出) → 删临时文件
 * </pre>
 *
 * <h3>时间轴摆放</h3>
 * 输出音轨从<b>视频轨时间 0</b> 开始，因此：
 * <pre>
 *   offsetSamples = round(offsetUs / 1e6 × refRate)
 *   offsetSamples &gt; 0 → 前面补 offsetSamples 个 0（我们的录音晚于相机开录）
 *   offsetSamples &lt; 0 → 丢掉修正后流的头 |offsetSamples| 个样本（我们比相机先开录）
 *   有参考轨时再把总长截到参考轨时长，避免音轨比视频长出一截
 * </pre>
 *
 * <h3>降级</h3>
 * 相机没有音轨 / 解码失败 / 峰值太低 → {@code ok} 仍可能为 true，但
 * {@code message} 里会写明"降级：使用 fallbackOffsetUs，drift=0"，
 * 由调用方决定是否提示用户。绝不因为对齐失败就不出片。
 */
public final class SidecarRemux {

    private static final String TAG = "SidecarRemux";

    private SidecarRemux() {
    }

    /** 编排参数。 */
    public static final class Options {
        /** 粗对齐搜索范围（毫秒，两侧都搜）。 */
        public int maxOffsetMs = 3000;
        /** 是否估计时钟漂移（需要解码出的参考轨；false 时只信 offsetUs）。 */
        public boolean estimateDrift = true;
        /** 是否解码相机音轨做互相关（false = 只信 fallbackOffsetUs，无参考音轨时用）。 */
        public boolean decodeCameraAudio = true;
        /** 无法对齐时使用的偏移（微秒，正 = UAC 晚于参考）。 */
        public long fallbackOffsetUs = 0;

        public String describe() {
            return String.format(Locale.US,
                    "maxOffset=%dms drift=%s decode=%s fallback=%dus",
                    maxOffsetMs, estimateDrift, decodeCameraAudio, fallbackOffsetUs);
        }
    }

    /** 一次替换的结果。 */
    public static final class Result {
        public boolean ok;
        public String message;
        /** 本次对齐结论；降级时为 null。 */
        public Alignment alignment;
        /** 输出文件（失败时为 null 或不存在的路径）。 */
        public File output;
        public long elapsedMs;

        @Override
        public String toString() {
            return String.format(Locale.US, "SidecarRemux.Result[ok=%s, %dms, out=%s] %s%s",
                    ok, elapsedMs, output == null ? "null" : output.getName(), message,
                    alignment == null ? "" : " | " + alignment.describe());
        }
    }

    /**
     * 输入：相机录的原片（视频 + 它自己的音轨）+ 我们 UAC 直读的 WAV。
     * 输出：新文件（视频轨 passthrough + 我们的 PCM 音轨）。
     */
    public static Result replaceAudio(File cameraMp4, File uacWav, File outMp4, Options opt) {
        Options o = (opt != null) ? opt : new Options();
        Result r = new Result();
        long t0 = System.currentTimeMillis();
        File tmpWav = null;
        StringBuilder notes = new StringBuilder();

        try {
            if (cameraMp4 == null || !cameraMp4.isFile()) {
                throw new IOException("相机原片不存在: " + cameraMp4);
            }
            if (uacWav == null || !uacWav.isFile()) {
                throw new IOException("UAC WAV 不存在: " + uacWav);
            }
            if (outMp4 == null) {
                throw new IOException("outMp4 == null");
            }
            File outDir = outMp4.getParentFile();
            if (outDir == null) {
                outDir = cameraMp4.getParentFile();
            }
            if (outDir == null) {
                outDir = new File(".");
            }
            if (!outDir.isDirectory() && !outDir.mkdirs()) {
                throw new IOException("输出目录不可用: " + outDir);
            }

            // ---------- ① 读两条轨 ----------
            WavIo.Info wi = WavIo.probe(uacWav.getAbsolutePath());
            int capRate = wi.sampleRate;
            short[] cap = WavIo.readMono(uacWav.getAbsolutePath(), capRate);
            if (cap.length < capRate / 4) {
                throw new IOException("UAC WAV 太短（" + cap.length + " 样本 @" + capRate + "Hz）");
            }
            Log.i(TAG, "UAC 轨: " + wi.describe() + " → mono=" + cap.length);

            int refRate = capRate;
            short[] ref = null;
            if (o.decodeCameraAudio) {
                try {
                    // 参考轨归到 UAC 采样率：这样输出音轨的采样率就是设备真实采样率，
                    // 也省掉一次双重重采样。
                    ref = Mp4AudioDecoder.decodeMono(cameraMp4.getAbsolutePath(), capRate);
                    if (ref != null && ref.length < capRate / 2) {
                        notes.append("相机音轨过短(").append(ref.length).append("样本)，忽略；");
                        ref = null;
                    }
                } catch (Throwable t) {
                    notes.append("相机音轨解码失败(").append(t.getMessage()).append(")，");
                    ref = null;
                }
            }

            Alignment al = null;
            if (ref != null) {
                int maxOff = Math.max(50, o.maxOffsetMs);
                try {
                    al = o.estimateDrift
                            ? Aligner.align(ref, refRate, cap, capRate, maxOff)
                            : Aligner.coarseAlign(ref, refRate, cap, capRate, maxOff);
                    Log.i(TAG, "对齐: " + al.describe());
                    if (al.lowConfidence) {
                        notes.append("对齐置信度低(").append(al.confidence).append(")，");
                    }
                } catch (Throwable t) {
                    notes.append("对齐异常(").append(t).append(")，");
                    al = null;
                }
            }

            long offsetUs;
            double ppm;
            if (al == null) {
                offsetUs = o.fallbackOffsetUs;
                ppm = 0.0;
                notes.append("降级：使用 fallbackOffsetUs=").append(offsetUs)
                        .append("us, drift=0；");
            } else {
                offsetUs = al.offsetUs;
                ppm = o.estimateDrift ? al.driftPpm : 0.0;
            }

            // ---------- ② 拉到参考轨时间轴 ----------
            short[] corrected;
            if (ppm != 0.0) {
                DriftCorrector dc = new DriftCorrector(capRate, refRate, ppm);
                dc.process(cap, 0, cap.length);
                dc.finish();
                corrected = dc.take();
                Log.i(TAG, "漂移校正: " + dc.describe());
            } else if (capRate != refRate) {
                corrected = WavIo.resampleMono(cap, capRate, refRate);
            } else {
                corrected = cap;
            }

            int maxSamples = (ref != null) ? ref.length : 0;
            short[] placed = place(corrected, offsetUs, refRate, maxSamples);
            if (placed.length < refRate / 4) {
                throw new IOException("对齐后音轨几乎为空（offsetUs=" + offsetUs + "，修正后 "
                        + corrected.length + " 样本，上限 " + maxSamples + "）");
            }
            Log.i(TAG, "时间轴摆放: offsetSamples=" + Math.round(offsetUs / 1e6 * refRate)
                    + " 输出=" + placed.length + " 样本 @" + refRate + "Hz ("
                    + (placed.length / (double) refRate) + " s)");

            // ---------- ③ 出片 ----------
            File tmpDir = cameraMp4.getParentFile() != null
                    ? cameraMp4.getParentFile() : outDir;
            tmpWav = new File(tmpDir, outMp4.getName() + ".sidecar.tmp.wav");
            WavIo.writeMono(tmpWav.getAbsolutePath(), placed, refRate);

            int rc;
            try {
                rc = UacMp4Remux.nativeRemux(cameraMp4.getAbsolutePath(),
                        tmpWav.getAbsolutePath(), outMp4.getAbsolutePath());
            } catch (Throwable t) {
                throw new IOException("nativeRemux 调用失败: " + t, t);
            }
            if (rc != 0) {
                throw new IOException("nativeRemux 返回 " + rc
                        + "（-1 参数错误 / -2 视频解析失败 / -3 读写失败 / -4 WAV 不支持）");
            }
            if (!outMp4.isFile() || outMp4.length() <= 0) {
                throw new IOException("nativeRemux 报告成功但输出文件为空: " + outMp4);
            }

            r.ok = true;
            r.output = outMp4;
            r.alignment = al;
            r.message = notes.length() == 0
                    ? String.format(Locale.US, "音轨已替换: offset=%+.1fms drift=%+.1fppm conf=%.2f",
                            offsetUs / 1000.0, ppm, al == null ? 0f : al.confidence)
                    : notes.toString();
            Log.i(TAG, "出片成功: " + outMp4 + " " + outMp4.length() + " bytes");
        } catch (Throwable t) {
            r.ok = false;
            r.output = null;
            r.message = "音轨替换失败: " + t;
            Log.e(TAG, "音轨替换失败", t);
        } finally {
            if (tmpWav != null && tmpWav.isFile()) {
                // 临时 WAV 可能上百 MB，必须删；删不掉也只是占空间，不改结论
                if (!tmpWav.delete()) {
                    Log.w(TAG, "临时 WAV 删除失败: " + tmpWav);
                }
            }
            r.elapsedMs = System.currentTimeMillis() - t0;
        }
        return r;
    }

    /**
     * 把修正后的流摆到"视频轨时间 0 起点"的输出时间轴上。
     *
     * @param maxSamples 输出上限（参考轨时长，0 = 不截断）
     * @return 摆放后的 PCM；若没有任何有效音频（例如我们比相机晚开录太久）
     *         返回长度为 0 的数组，让调用方按"对齐失败"处理，而不是输出一条纯静音轨
     */
    static short[] place(short[] corrected, long offsetUs, int rate, int maxSamples) {
        if (corrected == null) {
            corrected = new short[0];
        }
        long off = Math.round(offsetUs / 1e6 * rate);
        int head = (int) Math.max(0L, Math.min(off, Integer.MAX_VALUE));
        int trim = (int) Math.max(0L, Math.min(-off, Integer.MAX_VALUE));
        if (trim > corrected.length) {
            trim = corrected.length;
        }
        int body = corrected.length - trim;
        if (maxSamples > 0) {
            if (head > maxSamples) {
                head = maxSamples;
            }
            if ((long) head + body > maxSamples) {
                body = (int) Math.max(0L, (long) maxSamples - head);
            }
        }
        if (body <= 0) {
            return new short[0];
        }
        short[] out = new short[head + body];
        System.arraycopy(corrected, trim, out, head, body);
        return out;
    }
}
