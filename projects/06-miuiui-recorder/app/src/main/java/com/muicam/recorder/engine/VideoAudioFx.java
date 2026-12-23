package com.miuicam.recorder.engine;

import com.nbrecorder.audio.FxConfig;
import com.nbrecorder.audio.FxProcessor;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.List;

/** Renders the final, clock-aligned recording without altering its PCM frame indices. */
final class VideoAudioFx {
    private final PcmFormat format;

    private VideoAudioFx(PcmFormat format) { this.format = format; }

    private static final int WAV_HEADER_BYTES = 44;

    static final class Change {
        final long frame;
        final FxConfig config;
        final double gain;
        final boolean agc;

        Change(long frame, FxConfig config, double gain, boolean agc) {
            this.frame = frame;
            this.config = config;
            this.gain = gain;
            this.agc = agc;
        }
    }

    static void render(File raw, File output, List<PcmTimeline.Span> spans,
                       FxConfig config, double gainDb, boolean autoGain) throws IOException {
        render(raw, output, spans, config, gainDb, autoGain, java.util.Collections.emptyList());
    }

    static void render(File raw, File output, List<PcmTimeline.Span> spans, FxConfig config,
                       double gainDb, boolean autoGain, List<Change> changes) throws IOException {
        try (RandomAccessFile input = new RandomAccessFile(raw, "r");
             RandomAccessFile target = new RandomAccessFile(output, "rw")) {
            PcmFormat format = PcmFormat.read(input);
            long dataBytes = format.dataBytes(input);
            input.seek(0);
            VideoAudioFx renderer = new VideoAudioFx(format);
            target.setLength(0);
            byte[] block = new byte[4096 * format.frameBytes];
            copy(input, target, block, WAV_HEADER_BYTES);
            long limit = dataBytes / format.frameBytes;
            long position = 0;
            for (PcmTimeline.Span span : spans) {
                long start = Math.min(limit, span.start);
                long end = Math.min(limit, span.end);
                if (start < position || end < start) throw new IOException("Invalid PCM span");
                copy(input, target, block, renderer.bytes(start - position));
                if (end > start) {
                    if (changes.isEmpty()) renderer.process(input, target, block, end - start, config, gainDb, autoGain);
                    else renderer.processChanges(input, target, block, start, end, new Change(0, config, gainDb, autoGain), changes);
                }
                position = end;
            }
            copy(input, target, block, renderer.bytes(limit - position) + (dataBytes & 1));
            if (target.length() != input.length()) throw new IOException("DSP changed the timeline length");
        }
    }

    private long bytes(long frames) {
        return frames * format.frameBytes;
    }

    private void process(RandomAccessFile input, RandomAccessFile target, byte[] block,
                                long count, FxConfig config, double gainDb, boolean autoGain)
            throws IOException {
        FxProcessor fx = new FxProcessor(format.rate, format.channels, format.width, format.bits, format.bits, TakeEffects.checked(config));
        fx.manualGainDb = gainDb;
        fx.autoGain = autoGain;
        long written = 0;
        for (long remaining = bytes(count); remaining > 0;) {
            int length = (int)Math.min(remaining, block.length);
            input.readFully(block, 0, length);
            written += write(target, fx.process(block, length), written, count);
            remaining -= length;
        }
        written += write(target, fx.finish(), written, count);
        if (written != count) throw new IOException("DSP delay compensation changed the frame count");
    }

    private void processChanges(RandomAccessFile input, RandomAccessFile target, byte[] block,
                                       long start, long end, Change active, List<Change> changes) throws IOException {
        int next = 0;
        while (next < changes.size() && changes.get(next).frame <= start) active = changes.get(next++);
        TakeEffects fx = new TakeEffects(format.rate, format.channels, format.width, format.bits, format.bits, active.config);
        fx.manualGainDb = active.gain;
        fx.autoGain = active.agc;
        long written = 0, count = end - start;
        for (long frame = start; frame < end;) {
            while (next < changes.size() && changes.get(next).frame <= frame) {
                active = changes.get(next++);
                fx.update(active.config);
                fx.manualGainDb = active.gain;
                fx.autoGain = active.agc;
            }
            long boundary = next < changes.size() ? Math.min(end, changes.get(next).frame) : end;
            int length = (int)Math.min(bytes(boundary - frame), block.length);
            input.readFully(block, 0, length);
            written += write(target, fx.process(block, length), written, count);
            frame += length / format.frameBytes;
        }
        written += write(target, fx.finish(), written, count);
        if (written != count) throw new IOException("Live DSP changed the timeline length");
    }

    private int write(RandomAccessFile target, byte[] output, long position, long count)
            throws IOException {
        int frames = output.length / format.frameBytes;
        if (output.length % format.frameBytes != 0 || position + frames > count)
            throw new IOException("Invalid DSP output frame count");
        for (int i = 0; i < frames; i++) {
            long frame = position + i;
            long edge = Math.min(frame, count - 1 - frame);
            if (edge < format.fadeFrames) format.fade(output, i, edge / (double)format.fadeFrames);
        }
        target.write(output);
        return frames;
    }

    private static void copy(RandomAccessFile input, RandomAccessFile target, byte[] block, long size)
            throws IOException {
        for (long remaining = size; remaining > 0;) {
            int length = (int)Math.min(remaining, block.length);
            input.readFully(block, 0, length);
            target.write(block, 0, length);
            remaining -= length;
        }
    }
}
