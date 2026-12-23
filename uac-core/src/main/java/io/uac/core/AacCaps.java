package io.uac.core;

import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.util.Log;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * AAC 编码器能力表 ∩ 设备回读采样率。
 *
 * <h3>要解决的问题</h3>
 * 原来 {@code UacSession} 在设备采样率不在硬编码白名单里时，无条件回退到 48000：
 * 对 44.1 kHz 的麦克风这意味着一次不必要的重采样；对 96 kHz / 192 kHz 或非标准速率
 * （某些 UAC2 设备报 44100 但实际 44112）则等于"按 48k 解释 44.1k 数据"，音高直接错。
 *
 * <p>正确做法是两层求交集：
 * <ol>
 *   <li><b>编码器能力</b>：{@link MediaCodecInfo.AudioCapabilities#getSupportedSampleRates()}
 *       （API 23+，反射兜底），取本机 AAC 编码器真正接受的速率；</li>
 *   <li><b>设备能力</b>：native 侧 {@code SET_CUR + GET_CUR} 回读的实际速率。</li>
 * </ol>
 * 交集为空 → 不猜、不硬编码，直接落 WAV（无损，后处理再转码）。
 *
 * <p>全程没有机型/ROM/设备型号判断，只有能力查询。
 */
public final class AacCaps {

    private static final String TAG = "UacCaps";

    /**
     * 与 {@link AacAudioEncoder#SUPPORTED_SAMPLE_RATES} 同一张表（编码器实现的保守白名单）。
     * 能力探测得到的集合只在这张表内取，避免用到编码器实际上会拒绝的值。
     */
    public static final int[] NOMINAL_RATES = AacAudioEncoder.SUPPORTED_SAMPLE_RATES;

    /** 结果：选中的编码采样率（0 = 无可用速率，调用方应落 WAV）。 */
    public static final class Pick {
        public final int encodeRate;
        public final int deviceRate;
        /** 设备回读速率本身就是可编码速率（无需重采样） */
        public final boolean exact;
        /** 本次探测用到的编码器能力表（诊断用） */
        public final int[] encoderRates;
        public final String note;

        Pick(int encodeRate, int deviceRate, boolean exact, int[] encoderRates, String note) {
            this.encodeRate = encodeRate;
            this.deviceRate = deviceRate;
            this.exact = exact;
            this.encoderRates = encoderRates;
            this.note = note;
        }

        public boolean usable() {
            return encodeRate > 0;
        }

        @Override
        public String toString() {
            return "Pick{enc=" + encodeRate + " dev=" + deviceRate + " exact=" + exact
                    + " caps=" + Arrays.toString(encoderRates) + (note != null ? " " + note : "")
                    + "}";
        }
    }

    private static volatile int[] sCachedEncoderRates;

    private AacCaps() {
    }

    /**
     * 本机 AAC 编码器支持的采样率（与 {@link #NOMINAL_RATES} 求交）。
     *
     * <p>任何异常（ROM 把 MediaCodecList 弄崩、AudioCapabilities 缺失）都降级为
     * {@link #NOMINAL_RATES}，绝不抛出。
     */
    public static int[] encoderRates() {
        int[] cached = sCachedEncoderRates;
        if (cached != null) {
            return cached;
        }
        Set<Integer> supported = new LinkedHashSet<>();
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            for (MediaCodecInfo info : list.getCodecInfos()) {
                if (info == null || !info.isEncoder()) {
                    continue;
                }
                String[] types = info.getSupportedTypes();
                if (types == null) {
                    continue;
                }
                boolean hasAac = false;
                for (String t : types) {
                    if (t != null && t.equalsIgnoreCase(AacAudioEncoder.MIME_TYPE)) {
                        hasAac = true;
                        break;
                    }
                }
                if (!hasAac) {
                    continue;
                }
                MediaCodecInfo.CodecCapabilities caps = info.getCapabilitiesForType(AacAudioEncoder.MIME_TYPE);
                MediaCodecInfo.AudioCapabilities audio = caps != null ? caps.getAudioCapabilities() : null;
                int[] rates = audio != null ? audio.getSupportedSampleRates() : null;
                if (rates == null) {
                    continue;
                }
                for (int r : rates) {
                    if (r > 0 && contains(NOMINAL_RATES, r)) {
                        supported.add(r);
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "encoderRates: capability query failed, using nominal table: " + t);
        }
        int[] out;
        if (supported.isEmpty()) {
            out = NOMINAL_RATES.clone();
        } else {
            out = new int[supported.size()];
            int i = 0;
            for (Integer r : supported) {
                out[i++] = r;
            }
        }
        sCachedEncoderRates = out;
        Log.i(TAG, "encoder AAC rates = " + Arrays.toString(out));
        return out;
    }

    /**
     * 在"编码器能力 ∩ 设备速率"里挑一个输出采样率。
     *
     * <p>优先级：
     * <ol>
     *   <li>设备速率本身可编码 → 用它（零重采样，音质与时长都最稳）</li>
     *   <li>否则在能力表里挑与设备速率<b>最接近</b>的（先看整数倍关系：96k→48k、
     *       88.2k→44.1k，再看绝对差）</li>
     *   <li>能力表为空 → 返回 0</li>
     * </ol>
     *
     * @param deviceRate 设备回读的实际采样率（&lt;=0 时按 48000 处理）
     */
    public static Pick pick(int deviceRate) {
        int dev = deviceRate > 0 ? deviceRate : 48000;
        int[] caps = encoderRates();
        if (caps.length == 0) {
            return new Pick(0, dev, false, caps, "no encoder rates");
        }
        if (contains(caps, dev)) {
            return new Pick(dev, dev, true, caps, "exact");
        }
        // 整数倍 / 整数分之一：优先降到一半（96k→48k, 88.2k→44.1k, 192k→96k）
        for (int div = 2; div <= 4; div++) {
            int cand = dev / div;
            if (dev % div == 0 && contains(caps, cand)) {
                return new Pick(cand, dev, false, caps, "1/" + div);
            }
        }
        // 绝对差最小
        int best = 0;
        int bestDiff = Integer.MAX_VALUE;
        for (int c : caps) {
            int d = Math.abs(c - dev);
            if (d < bestDiff) {
                bestDiff = d;
                best = c;
            }
        }
        if (best <= 0) {
            return new Pick(0, dev, false, caps, "no candidate");
        }
        return new Pick(best, dev, false, caps, "nearest");
    }

    /** 允许外部覆盖能力表（测试/诊断/某些 ROM 上报错误能力时用配置兜底）。 */
    public static void overrideEncoderRates(int[] rates) {
        if (rates == null || rates.length == 0) {
            sCachedEncoderRates = null;
            return;
        }
        List<Integer> keep = new ArrayList<>();
        for (int r : rates) {
            if (contains(NOMINAL_RATES, r)) {
                keep.add(r);
            }
        }
        int[] out = new int[keep.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = keep.get(i);
        }
        sCachedEncoderRates = out.length > 0 ? out : null;
        Log.i(TAG, "overrideEncoderRates -> " + Arrays.toString(sCachedEncoderRates));
    }

    private static boolean contains(int[] arr, int v) {
        for (int x : arr) {
            if (x == v) {
                return true;
            }
        }
        return false;
    }
}
