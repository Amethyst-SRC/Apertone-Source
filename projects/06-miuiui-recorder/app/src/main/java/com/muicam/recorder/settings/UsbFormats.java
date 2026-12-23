package com.miuicam.recorder.settings;

import com.nbrecorder.audio.UacDescriptors.Mode;
import com.nbrecorder.audio.UacDescriptors.RateRange;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

/** USB PCM format labels and stored preferences. Zero always means automatic. */
public final class UsbFormats {
    public static final String BITS = "uac.bits", RATE = "uac.rate", CHANNELS = "uac.channels";
    private final List<Mode> modes;
    final String summary, details;
    final boolean incomplete;

    static boolean isFormat(String key) {
        return BITS.equals(key) || RATE.equals(key) || CHANNELS.equals(key);
    }

    public static int parse(String key, String value) {
        if (CHANNELS.equals(key)) {
            if ("单声道".equals(value)) return 1;
            if ("立体声".equals(value)) return 2;
        }
        String suffix = BITS.equals(key) ? " bit" : RATE.equals(key) ? " Hz" : " 声道";
        if (!value.endsWith(suffix)) return 0;
        try {
            int n = Integer.parseInt(value.substring(0, value.length() - suffix.length()));
            if (BITS.equals(key)) return n >= 16 && n <= 32 ? n : 0;
            if (RATE.equals(key)) return n >= 8000 && n <= 192000 ? n : 0;
            return CHANNELS.equals(key) && n >= 1 && n <= 8 ? n : 0;
        } catch (NumberFormatException invalid) {
            return 0;
        }
    }

    private static String channels(int n) {
        return n == 1 ? "单声道" : n == 2 ? "立体声" : n + " 声道";
    }

    private static String kilo(long value) {
        return BigDecimal.valueOf(value, 3).stripTrailingZeros().toPlainString();
    }

    private static String join(Iterable<?> values) {
        StringBuilder out = new StringBuilder();
        for (Object v : values) {
            if (out.length() > 0) out.append(" / ");
            out.append(v);
        }
        return out.toString();
    }

    private static String range(int low, int high, int step, int max) {
        high = Math.min(high, max);
        if (step > 0) high -= (high - low) % step;
        return kilo(low) + (high > low ? "–" + kilo(high) : "") + " kHz"
                + (step > 1 ? "（步进 " + step + " Hz）" : "");
    }

    UsbFormats(List<Mode> modes) {
        this.modes = modes;
        SortedSet<Integer> bits = new TreeSet<>(), counts = new TreeSet<>(), rates = new TreeSet<>();
        SortedSet<Long> payloads = new TreeSet<>();
        Set<String> lines = new LinkedHashSet<>();
        boolean partial = false, cached = false, ranged = false;
        for (Mode m : modes) {
            bits.add(m.bits);
            counts.add(m.channels);
            SortedSet<Integer> available = m.selectableRates();
            rates.addAll(available);
            partial |= available.isEmpty() || m.currentRateOnly;
            cached |= m.cachedClock;
            List<String> labels = new ArrayList<>();
            for (int hz : available) {
                // Valid PCM bits, not the padded USB subslot or encoded MP4 track.
                long payload = (long)hz * m.bits * m.channels;
                payloads.add(payload);
                labels.add(kilo(hz) + " kHz · " + kilo(payload) + " kbps");
            }
            StringBuilder line = new StringBuilder(m.bits + " bit · " + channels(m.channels) + " · Alt " + m.alt + " · " + m.subslot + " B");
            if (m.rateMin > 0 && m.rateMin <= m.maxTransportRate) {
                line.append("\n").append(range(m.rateMin, m.rateMax, 0, m.maxTransportRate));
                ranged |= m.rateMin < m.rateMax;
            }
            for (RateRange r : m.ranges) if (r.low <= m.maxTransportRate) {
                line.append("\n").append(range(r.low, r.high, r.step, m.maxTransportRate));
                ranged = true;
            }
            if (m.currentRateOnly) line.append(" · 仅确认当前采样率");
            if (m.cachedClock) line.append(" · 上次直采读取");
            if (available.isEmpty()) line.append("\n采样率暂不可读");
            for (String label : labels) line.append("\n").append(label);
            lines.add(line.toString());
        }
        incomplete = partial;
        List<String> channelLabels = new ArrayList<>(), frequencies = new ArrayList<>();
        for (int n : counts) channelLabels.add(channels(n));
        for (int hz : rates) frequencies.add(kilo(hz));
        StringBuilder text = new StringBuilder(join(bits) + " bit · " + join(channelLabels));
        if (frequencies.isEmpty()) text.append("\n采样率暂不可读，点按查看详情");
        else {
            text.append("\n");
            if (ranged && rates.size() > 1) text.append(kilo(rates.first())).append("–").append(kilo(rates.last())).append(" kHz");
            else if (rates.size() > 5) text.append(rates.size()).append(" 档 · 最高 ").append(kilo(rates.last())).append(" kHz");
            else text.append(join(frequencies)).append(" kHz");
            text.append(payloads.size() == 1 ? " · PCM " : " · PCM 最高 ").append(kilo(payloads.last())).append(" kbps");
            if (partial) text.append("\n仅显示已确认的时钟或描述符频率，实际采集待验证");
            if (cached) text.append("\n采样率来自上次直采");
        }
        summary = text.toString();
        StringBuilder all = new StringBuilder();
        for (String line : lines) {
            if (all.length() > 0) all.append("\n\n");
            all.append(line);
        }
        details = all.toString();
    }

    boolean supports(int bits, int channels, int rate) {
        for (Mode m : modes) if (m.matches(bits, channels, rate)) return true;
        return false;
    }

    /** Hold the other two choices fixed. Never combine unrelated alternate settings. */
    ArrayList<String> options(String key, int bits, int channels, int rate) {
        SortedSet<Integer> values = new TreeSet<>();
        for (Mode m : modes) {
            if (!m.matches(BITS.equals(key) ? 0 : bits, CHANNELS.equals(key) ? 0 : channels,
                    RATE.equals(key) ? 0 : rate)) continue;
            if (BITS.equals(key)) values.add(m.bits);
            else if (CHANNELS.equals(key)) values.add(m.channels);
            else for (int hz : m.selectableRates()) if (hz >= 8000 && hz <= 192000) values.add(hz);
        }
        ArrayList<String> result = new ArrayList<>();
        for (int n : values) result.add(BITS.equals(key) ? n + " bit" : RATE.equals(key) ? n + " Hz" : channels(n));
        return result;
    }
}
