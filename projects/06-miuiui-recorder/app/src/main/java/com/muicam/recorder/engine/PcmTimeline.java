package com.miuicam.recorder.engine;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The first active source sets the file format for the entire take, including fallback. */
final class PcmTimeline implements AutoCloseable {
    static final int RATE = PcmFormat.SYSTEM.rate;
    static final int FRAME_BYTES = PcmFormat.SYSTEM.frameBytes;
    private static final byte[] ZERO = new byte[8192];

    static final class Clock {
        volatile long origin;
        volatile long stop = Long.MAX_VALUE;
        volatile long[] pauses = new long[0];

        void pause(long time) {
            long[] current = pauses;
            if (current.length > 0 && current[current.length - 1] == Long.MAX_VALUE) return;
            long[] next = Arrays.copyOf(current, current.length + 2);
            next[current.length] = time;
            next[current.length + 1] = Long.MAX_VALUE;
            pauses = next;
        }

        void resume(long time) {
            long[] current = pauses;
            if (current.length == 0 || current[current.length - 1] != Long.MAX_VALUE) return;
            long[] next = current.clone();
            next[next.length - 1] = Math.max(time, next[next.length - 2]);
            pauses = next;
        }
    }

    static final class Span {
        final long start, end;

        Span(long start, long end) {
            this.start = start;
            this.end = end;
        }
    }

    interface Tap {
        void accept(byte[] pcm, int bytes, long startFrame);
        void boundary();
    }

    private final RandomAccessFile out;
    private final Tap tap;
    private final List<Span> spans;
    private final AudioInputMeter meter;
    private long spanStart = -1;
    private long activeStart = Long.MIN_VALUE;
    private PcmFormat format = PcmFormat.SYSTEM;
    private boolean directUsb;
    private int previewUsbRate;
    private final Converter source = new Converter(), monitor = new Converter();
    private byte[] direct = new byte[8192];
    private long frames;
    private boolean closeOk;
    boolean closeOk() { return closeOk; }
    private long validOutputFrames;
    static final class SourceSpan {
        final String source, reason;
        final long start;
        long end;
        SourceSpan(String source, String reason, long start, long end) {
            this.source = source; this.reason = reason; this.start = start; this.end = end;
        }
    }
    final List<SourceSpan> sources = new ArrayList<>();
    long evictedSources, silentFrames;
    boolean committedUsb, committedSystem;
    private String sourceInfo = "unknown", reason = "initial";
    void input(String name, String why) {
        sourceInfo = name;
        reason = why == null ? "initial" : why;
    }
    private void committed(long count, boolean real) {
        if (out == null || count <= 0) return;
        String name = real ? sourceInfo : "no_input";
        if (!real) silentFrames += count;
        else if (directUsb) committedUsb = true;
        else committedSystem = true;
        SourceSpan prev = sources.isEmpty() ? null : sources.get(sources.size()-1);
        if (prev != null && prev.end == frames && prev.source.equals(name) && prev.reason.equals(reason)) {
            prev.end += count;
            return;
        }
        if (sources.size() == 128) { sources.remove(0); evictedSources++; }
        sources.add(new SourceSpan(name, reason, frames, frames + count));
    }
    private long checkpoint = RATE;
    private int fade = format.fadeFrames;
    private long taperedAt = -1;

    PcmFormat format() { return format; }

    void startUsb(int rate, int channels, int bits) throws IOException {
        if (out == null) {
            previewUsbRate = rate;
            return;
        }
        if (frames != 0) throw new IOException("Cannot change PCM format during a take");
        // Non-byte-aligned modes (e.g. 20-bit) use the next larger integer container.
        format = new PcmFormat(rate, channels, (bits + 7) / 8 * 8);
        directUsb = true;
        checkpoint = rate;
        format.header(out, 0);
    }

    void startSystem() throws IOException {
        directUsb = false;
        previewUsbRate = 0;
        if (frames == 0 && out != null) {
            format = PcmFormat.SYSTEM;
            checkpoint = format.rate;
            format.header(out, 0);
        }
        sourceBoundary();
    }

    PcmTimeline(File file) throws IOException {
        this(file, false, null);
    }

    PcmTimeline(File file, boolean trackSpans, AudioInputMeter meter) throws IOException {
        this(file, trackSpans, meter, null);
    }

    PcmTimeline(File file, boolean trackSpans, AudioInputMeter meter, Tap tap) throws IOException {
        spans = trackSpans ? new ArrayList<>() : null;
        this.meter = meter;
        this.tap = tap;
        out = file == null ? null : new RandomAccessFile(file, "rw");
        if (out == null) return;
        try {
            out.setLength(0);
            format.header(out, 0);
        } catch (IOException ex) {
            out.close();
            throw ex;
        }
    }

    long frames() { return frames; }
    boolean hasAudio() { return validOutputFrames > 0; }

    List<Span> spans() {
        return spans == null ? java.util.Collections.emptyList() : spans;
    }

    private void endSpan() {
        if (spanStart >= 0) {
            spans.add(new Span(spanStart, frames));
            spanStart = -1;
        }
    }

    void sourceBoundary() throws IOException {
        endSpan();
        if (meter != null) meter.reset();
        if (tap != null) tap.boundary();
        if (out != null && frames > 0 && taperedAt != frames) {
            int tail = (int)Math.min(frames, format.fadeFrames);
            byte[] bytes = new byte[tail * format.frameBytes];
            long position = 44 + (frames - tail) * format.frameBytes;
            out.seek(position);
            out.readFully(bytes);
            for (int i = 0; i < tail; i++) format.fade(bytes, i, 1.0 - (i + 1.0) / tail);
            out.seek(position);
            out.write(bytes);
            taperedAt = frames;
        }
        fade = format.fadeFrames;
        source.reset();
        monitor.reset();
    }

    void accept(byte[] data, int count, int channels, int slot, int bits, boolean real,
                long startNs, double nsPerFrame, Clock clock, long sourceCutoff) throws IOException {
        long origin = clock.origin;
        if (origin <= 0 || startNs <= 0 || startNs >= sourceCutoff
                || !(nsPerFrame >= 1_000 && nsPerFrame <= 1_000_000)
                || count < 0 || count > data.length || channels < 1 || channels > 8
                || slot < 2 || slot > 4 || bits < 16 || bits > slot * 8) return;
        long[] pauses = clock.pauses;
        long limit = Math.min(sourceCutoff, clock.stop);
        int available = count / (channels * slot);
        long segmentStart = origin, elapsed = 0;
        for (int i = 0; i <= pauses.length && segmentStart < limit; i += 2) {
            long segmentEnd = i < pauses.length ? Math.min(limit, pauses[i]) : limit;
            if (segmentEnd > segmentStart) {
                int first = frameAt(segmentStart, startNs, nsPerFrame, available);
                int end = frameAt(segmentEnd, startNs, nsPerFrame, available);
                if (first < end) {
                    double active = elapsed + (startNs - segmentStart) + first * nsPerFrame;
                    long target = Math.max(0, Math.round(active * format.rate / 1_000_000_000.0));
                    append(data, first, end, channels, slot, bits, real, target,
                            nsPerFrame * format.rate / 1_000_000_000.0, segmentStart);
                }
                elapsed += segmentEnd - segmentStart;
            }
            if (i < pauses.length) segmentStart = pauses[i + 1];
        }
    }

    private static int frameAt(long boundary, long start, double step, int available) {
        return (int)Math.max(0, Math.min(available, Math.ceil((boundary - start) / step)));
    }

    private void append(byte[] data, int first, int end, int channels, int slot, int bits,
                        boolean real, long target, double outPerIn, long segmentStart) throws IOException {
        long delta = target - frames;
        if (directUsb) {
            if (channels != format.channels || slot < format.width || (bits + 7) / 8 != format.width)
                throw new IOException("USB format changed during capture");
            outPerIn = 1; // BOOTTIME estimates locate packets, never continuously filter USB samples.
        } else if (previewUsbRate != 0) {
            outPerIn = RATE / (double)previewUsbRate;
        }
        boolean boundary = Math.abs(delta) > format.rate / 100 || fade == format.fadeFrames
                || activeStart != segmentStart;
        if (boundary) {
            sourceBoundary();
            if (delta > 0) silence(delta);
            else if (delta < 0) first += (int)Math.min(end - first, Math.ceil(-delta / outPerIn));
            if (directUsb && activeStart == Long.MIN_VALUE && delta <= 0) fade = 0;
        }
        activeStart = segmentStart;
        if (first >= end) return;
        int size;
        byte[] output;
        if (directUsb) {
            // Within 5 ms keep every sample. Correct accumulated drift locally, by at most
            // one whole frame per packet at the least audible splice, not by box averaging.
            int adjust = !boundary && Math.abs(delta) > format.rate / 200 && end - first >= 3
                    ? (delta > 0 ? 1 : -1) : 0;
            size = packUsb(data, first, end, slot, bits, adjust);
            output = direct;
        } else {
            size = source.convert(data, first, end, channels, slot, bits, outPerIn, format);
            output = source.output;
        }
        int written = size / format.frameBytes;
        for (int i = 0; i < written && fade > 0; i++)
            format.fade(output, i, 1.0 - fade-- / (double)format.fadeFrames);
        if (out != null) {
            ensureRoom(written);
            out.write(output, 0, size);
        }
        long firstWritten = frames;
        if (!real) endSpan();
        if (spans != null && real && written > 0 && spanStart < 0) spanStart = frames;
        committed(written, real);
        frames += written;
        if (real) validOutputFrames += written;
        if (real && written > 0 && (tap != null || meter != null)) {
            byte[] preview = output;
            int previewSize = size;
            if (format.rate != RATE || format.channels != 2 || format.bits != 16) {
                previewSize = monitor.convert(output, 0, written, format.channels, format.width,
                        format.bits, RATE / (double)format.rate, PcmFormat.SYSTEM);
                preview = monitor.output;
            }
            if (tap != null) tap.accept(preview, previewSize, firstWritten);
            if (meter != null) meter.accept(preview, previewSize);
        }
        if (out != null && frames >= checkpoint) {
            format.header(out, frames);
            checkpoint = frames + format.rate;
        }
    }

    private int packUsb(byte[] data, int first, int end, int slot, int bits, int adjust) {
        int stride = format.frameBytes;
        int frames = end - first;
        int size = frames * stride;
        if (direct.length < size + stride) direct = new byte[size + stride];
        // UAC Type I PCM is left justified. Discard only the subslot's low padding.
        if (slot == format.width && bits == format.bits) {
            System.arraycopy(data, first * stride, direct, 0, size);
        } else {
            int offset = first * format.channels * slot + slot - format.width;
            for (int at = 0; at < size; at += format.width, offset += slot) {
                for (int j = 0; j < format.width; j++) direct[at + j] = data[offset + j];
                direct[at] &= (byte)(0xff << (format.bits - bits));
            }
        }
        if (adjust == 0) return size;
        int best = stride;
        long cost = Long.MAX_VALUE;
        for (int at = stride; at < size - stride; at += stride) {
            long variation = 0;
            for (int ch = 0; ch < stride; ch += format.width) {
                int i = at + ch;
                long sample = PcmFormat.signed(direct, i, format.width);
                variation += Math.abs(sample - PcmFormat.signed(direct, i - stride, format.width))
                        + Math.abs(sample - PcmFormat.signed(direct, i + stride, format.width));
            }
            if (variation < cost) { best = at; cost = variation; }
        }
        if (adjust < 0) System.arraycopy(direct, best + stride, direct, best, size - best - stride);
        else System.arraycopy(direct, best, direct, best + stride, size - best);
        return size + adjust * stride;
    }

    /** Used for the meter/monitor copy and for system input after a route change. */
    private static final class Converter {
        private byte[] output = new byte[8192];
        private double weight, left, right;
        private LowPass lowPass;

        void reset() {
            weight = left = right = 0;
            lowPass = null;
        }

        int convert(byte[] data, int first, int end, int channels, int slot, int bits,
                    double outPerIn, PcmFormat dest) {
            int maxBytes = (int)Math.ceil((end - first) * outPerIn + 2) * dest.frameBytes;
            if (output.length < maxBytes) output = new byte[maxBytes];
            int size = 0;
            if (lowPass == null && outPerIn < 0.98) lowPass = new LowPass(outPerIn);
            double scale = Math.scalb(1.0, dest.bits - bits);
            int shift = slot * 8 - bits;
            for (int i = first; i < end; i++) {
                int offset = i * channels * slot;
                double l = (PcmFormat.signed(data, offset, slot) >> shift) * scale;
                double r = channels == 1 ? l : (PcmFormat.signed(data, offset + slot, slot) >> shift) * scale;
                if (lowPass != null) {
                    l = lowPass.apply(l, 0);
                    r = lowPass.apply(r, 1);
                }
                double remaining = outPerIn;
                while (remaining > 1e-9) {
                    double part = Math.min(remaining, 1.0 - weight);
                    left += l * part;
                    right += r * part;
                    weight += part;
                    remaining -= part;
                    if (weight >= 1.0 - 1e-9) {
                        dest.put(output, size, dest.channels == 1 ? (left + right) * 0.5 : left);
                        if (dest.channels > 1) dest.put(output, size + dest.width, right);
                        if (dest.channels > 2)
                            Arrays.fill(output, size + 2 * dest.width, size + dest.frameBytes, (byte)0);
                        size += dest.frameBytes;
                        weight = left = right = 0;
                    }
                }
            }
            return size;
        }
    }

    /** Anti-alias filter for USB rates above the output rate. */
    private static final class LowPass {
        private final double[][] coefficients = new double[2][5];
        private final double[][] state = new double[2][4];

        LowPass(double outPerIn) {
            double omega = 2 * Math.PI * 0.40 * outPerIn;
            double cosine = Math.cos(omega), sine = Math.sin(omega);
            double[] q = {0.5411961, 1.306563};
            for (int i = 0; i < 2; i++) {
                double alpha = sine / (2 * q[i]);
                double norm = 1 / (1 + alpha);
                double b = (1 - cosine) * norm;
                coefficients[i][0] = b * 0.5;
                coefficients[i][1] = b;
                coefficients[i][2] = b * 0.5;
                coefficients[i][3] = -2 * cosine * norm;
                coefficients[i][4] = (1 - alpha) * norm;
            }
        }

        double apply(double value, int channel) {
            double[] delay = state[channel];
            for (int i = 0; i < 2; i++) {
                double[] c = coefficients[i];
                int j = i * 2;
                double result = c[0] * value + delay[j];
                delay[j] = c[1] * value - c[3] * result + delay[j + 1];
                delay[j + 1] = c[2] * value - c[4] * result;
                value = result;
            }
            return value;
        }
    }

    private void ensureRoom(long extra) throws IOException {
        if (extra < 0 || extra > format.maxFrames() - frames) throw new IOException("PCM reached RIFF size limit");
    }

    private void silence(long extra) throws IOException {
        if (out == null) {
            frames += extra;
            return;
        }
        ensureRoom(extra);
        long remaining = extra * format.frameBytes;
        while (remaining > 0) {
            int size = (int)Math.min(remaining, ZERO.length);
            out.write(ZERO, 0, size);
            remaining -= size;
        }
        committed(extra, false);
        frames += extra;
    }

    @Override public void close() throws IOException {
        endSpan();
        if (out != null) try { format.header(out, frames); } finally { out.close(); }
        closeOk = true;
    }

    static void fitToVideo(File file, long durationUs, long offsetUs) throws IOException {
        try (RandomAccessFile wav = new RandomAccessFile(file, "rw")) {
            PcmFormat f = PcmFormat.read(wav);
            long count = Math.max(0, Math.round((durationUs - offsetUs) * (f.rate / 1_000_000.0)));
            if (count > f.maxFrames()) throw new IOException("Video duration exceeds RIFF limit");
            long bytes = count * f.frameBytes;
            long old = f.dataBytes(wav);
            wav.seek(44 + old);
            for (long missing = bytes - old; missing > 0;) {
                int size = (int)Math.min(missing, ZERO.length);
                wav.write(ZERO, 0, size);
                missing -= size;
            }
            wav.setLength(44 + bytes + (bytes & 1));
            f.header(wav, count);
        }
    }
}
