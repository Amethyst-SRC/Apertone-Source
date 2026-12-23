package com.miuicam.recorder.engine;

import com.nbrecorder.audio.FxConfig;
import com.nbrecorder.audio.FxProcessor;
import com.nbrecorder.audio.PcmProcessor;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;

public final class VideoAudioChecks {
    private static final int RATE = PcmTimeline.RATE;
    private static final int FRAME = PcmTimeline.FRAME_BYTES;
    private static final long ORIGIN = 20_000_000_000L;
    private static int checks;

    private static void check(boolean result, String reason) {
        checks++;
        if (!result) throw new AssertionError(reason);
    }

    private static void near(double expected, double actual, double tolerance, String reason) {
        check(Math.abs(expected - actual) <= tolerance, reason + ": expected " + expected + " got " + actual);
    }

    private static FxConfig flat() {
        FxConfig fx = new FxConfig();
        fx.limiter = false;
        return fx;
    }

    private static void put(byte[] data, int frame, double l, double r) {
        int left = (int)Math.max(-32768, Math.min(32767, Math.round(l * 32768)));
        int right = (int)Math.max(-32768, Math.min(32767, Math.round(r * 32768)));
        int at = frame * FRAME;
        data[at] = (byte)left;
        data[at + 1] = (byte)(left >> 8);
        data[at + 2] = (byte)right;
        data[at + 3] = (byte)(right >> 8);
    }

    private static int read(byte[] data, int frame, int ch) {
        return PcmProcessor.readSigned(data, frame * FRAME + 2 * ch, 2);
    }

    private static byte[] sine(int frames, double hz, double left, double right) {
        byte[] pcm = new byte[frames * FRAME];
        for (int i = 0; i < frames; i++) {
            double sample = Math.sin(2 * Math.PI * hz * i / RATE);
            put(pcm, i, sample * left, sample * right);
        }
        return pcm;
    }

    private static double rms(byte[] data, int start, int end, int ch) {
        double sum = 0;
        for (int i = start; i < end; i++) {
            double x = read(data, i, ch) / 32768.0;
            sum += x * x;
        }
        return Math.sqrt(sum / (end - start));
    }

    private static double component(byte[] data, int start, int end, int ch, double hz) {
        double inPhase = 0, quadrature = 0;
        for (int i = start; i < end; i++) {
            double x = read(data, i, ch) / 32768.0, phase = 2 * Math.PI * hz * i / RATE;
            inPhase += x * Math.cos(phase);
            quadrature += x * Math.sin(phase);
        }
        return 2 * Math.hypot(inPhase, quadrature) / (end - start);
    }

    private static byte[] process(byte[] pcm, FxConfig config, double gain, boolean agc, int block) {
        FxProcessor fx = new FxProcessor(RATE, 2, 2, 16, 16, config);
        fx.manualGainDb = gain;
        fx.autoGain = agc;
        ByteArrayOutputStream out = new ByteArrayOutputStream(pcm.length);
        for (int pos = 0; pos < pcm.length; pos += block) {
            int count = Math.min(pcm.length - pos, block);
            byte[] result = fx.process(Arrays.copyOfRange(pcm, pos, pos + count), count);
            out.write(result, 0, result.length);
        }
        byte[] tail = fx.finish();
        out.write(tail, 0, tail.length);
        check(out.size() == pcm.length, "sample count after DSP delay compensation");
        return out.toByteArray();
    }

    private static void gainAndDynamics() {
        byte[] input = sine(RATE, 1000, .05, -.13);
        near(.05 * Math.sqrt(.5), rms(input, 0, RATE, 0), .00002, "fixture RMS");
        check(Arrays.equals(input, process(input, flat(), 0, false, 388)), "integer bypass");
        byte[] gained = process(input, flat(), 6, false, 4096);
        near(6, 20 * Math.log10(rms(gained, RATE / 2, RATE, 1) / rms(input, RATE / 2, RATE, 1)),
                .01, "manual gain");
        byte[] quiet = sine(4 * RATE, 1000, .02, .011);
        byte[] agc = process(quiet, flat(), 0, true, 4096);
        check(rms(agc, 3 * RATE, 4 * RATE, 0) / rms(quiet, 3 * RATE, 4 * RATE, 0) > 4.0,
                "AGC amplifies a sustained quiet signal");
        FxConfig postGain = flat();
        postGain.postGain = -6;
        byte[] attenuated = process(input, postGain, 0, false, 4096);
        near(-6, 20 * Math.log10(rms(attenuated, RATE / 2, RATE, 0) / rms(input, RATE / 2, RATE, 0)),
                .01, "independent post gain");
        FxConfig compressor = flat();
        compressor.compressor = true;
        compressor.threshold = -20;
        compressor.ratio = 4;
        compressor.knee = 6;
        byte[] loud = sine(3 * RATE, 1000, .75, .25);
        byte[] compressed = process(loud, compressor, 0, false, 4096);
        double after = rms(compressed, 2 * RATE, 3 * RATE, 0);
        check(after < .22 && after > .08, "compressor reduces loud signal");
        near(-3, FxProcessor.compressorReduction(-16, -20, 4, 6), 1e-9, "hard region of soft knee");
        near(-.5625, FxProcessor.compressorReduction(-20, -20, 4, 6), 1e-9, "knee center");
        compressor.autoMakeup = true;
        byte[] makeup = process(loud, compressor, 0, false, 4096);
        check(rms(makeup, 2 * RATE, 3 * RATE, 0) > after * 1.7, "automatic makeup increases output");
        FxConfig limiter = flat();
        limiter.limiter = true;
        limiter.ceiling = -6;
        limiter.limiterDrive = 12;
        byte[] transientPcm = new byte[RATE * FRAME];
        put(transientPcm, 9000, .97, -.97);
        for (boolean lookahead : new boolean[]{false, true}) {
            limiter.lookahead = lookahead;
            byte[] limited = process(transientPcm, limiter, 0, false, 1596);
            int largest = 0;
            for (int i = 1; i < RATE; i++)
                if (Math.abs(read(limited, i, 0)) > Math.abs(read(limited, largest, 0))) largest = i;
            check(largest == 9000, "limiter has no file delay on impulse");
            near(Math.pow(10, -6.0 / 20), read(limited, largest, 0) / 32768.0, .001, "sample ceiling");
            near(-read(limited, largest, 0), read(limited, largest, 1), 1, "linked stereo limiter");
        }
    }

    private static void eqAndNoise() {
        byte[] tones = new byte[RATE * FRAME];
        for (int i = 0; i < RATE; i++) {
            double low = .09 * Math.sin(2 * Math.PI * 80 * i / RATE);
            double mid = .09 * Math.sin(2 * Math.PI * 1000 * i / RATE);
            double high = .09 * Math.sin(2 * Math.PI * 6000 * i / RATE);
            put(tones, i, low + mid + high, 0);
        }
        int[] target = {1000, 80, 6000, 80, 6000, 1000};
        double[] expectedDb = {6, 6, 6, -43.9, -32.0, -55};
        for (int type = 0; type < FxConfig.TYPES.length; type++) {
            FxConfig eq = flat();
            eq.eq = true;
            eq.bands.clear();
            FxConfig.Band band = new FxConfig.Band(1000);
            band.type = type;
            band.gain = 6;
            eq.bands.add(band);
            byte[] filtered = process(tones, eq, 0, false, 4096);
            double db = 20 * Math.log10(component(filtered, RATE / 2, RATE, 0, target[type]) / .09);
            System.out.printf(Locale.ROOT, "%s response %.2f dB%n", FxConfig.TYPES[type], db);
            if (type == 5) check(db < expectedDb[type], "deep notch");
            else near(expectedDb[type], db, .6, "filter response " + FxConfig.TYPES[type]);
            near(0, rms(filtered, RATE / 2, RATE, 1), 0, "no crosstalk");
        }
        FxConfig gate = flat();
        gate.standaloneGate = true;
        byte[] quiet = sine(RATE * 2, 1000, .0006, -.0007);
        byte[] closed = process(quiet, gate, 0, false, 4096);
        check(rms(closed, RATE, RATE * 2, 0) < rms(quiet, RATE, RATE * 2, 0) * .08, "gate attenuation");
        byte[] open = process(tones, gate, 0, false, 4096);
        near(rms(tones, RATE / 2, RATE, 0), rms(open, RATE / 2, RATE, 0), .00005, "gate opens");
        FxConfig noise = flat();
        noise.denoise = true;
        noise.noiseStrength = .8;
        byte[] noisy = new byte[3 * RATE * FRAME];
        Random random = new Random(913);
        for (int i = 0; i < 3 * RATE; i++) {
            double tone = i < RATE ? 0 : .07 * Math.sin(2 * Math.PI * 1000 * i / RATE);
            put(noisy, i, tone + .07 * (random.nextDouble() - .5), tone + .07 * (random.nextDouble() - .5));
        }
        byte[] reduced = process(noisy, noise, 0, false, 16384);
        int start = RATE * 2, end = RATE * 3;
        double amp = component(reduced, start, end, 0, 1000);
        double cleanRms = rms(reduced, start, end, 0);
        double residual = Math.sqrt(cleanRms * cleanRms - amp * amp / 2);
        double snrGain = 20 * Math.log10(amp / .07 * (.07 / Math.sqrt(12)) / residual);
        check(amp > .045, "tonal component retained");
        check(snrGain > 5, "denoise SNR improvement: " + snrGain);
        System.out.printf(Locale.ROOT, "SNR gain %.2f dB%n", snrGain);
        noise.noiseMode = 1;
        byte[] silence = new byte[RATE * FRAME];
        check(Arrays.equals(silence, process(silence, noise, 0, true, 1284)), "silent input remains silent");
        noise.noiseStrength = 0;
        byte[] impulse = new byte[RATE * FRAME];
        put(impulse, 4000, .4, -.4);
        byte[] aligned = process(impulse, noise, 0, false, 1024);
        near(read(impulse, 4000, 0), read(aligned, 4000, 0), 1, "STFT delay compensated");
    }

    private static void timeline(File directory) throws Exception {
        File raw = new File(directory, "timeline.wav");
        File output = new File(directory, "fx.wav");
        PcmTimeline.Clock clock = new PcmTimeline.Clock();
        clock.origin = ORIGIN;
        List<PcmTimeline.Span> spans;
        try (PcmTimeline pcm = new PcmTimeline(raw, true, null)) {
            byte[] usb = new byte[4410 * 2];
            for (int i = 0; i < 4410; i++) usb[i * 2 + 1] = 16;
            pcm.accept(usb, usb.length, 1, 2, 16, true, ORIGIN, 1e9 / 44100, clock, Long.MAX_VALUE);
            check(pcm.frames() == 4800, "44.1 kHz and mono conversion");
            clock.pause(ORIGIN + 100_000_000L);
            clock.resume(ORIGIN + 1_000_000_000L);
            pcm.accept(usb, usb.length, 1, 2, 16, true, ORIGIN + 150_000_000L, 1e9 / 44100, clock, Long.MAX_VALUE);
            check(pcm.frames() == 4800, "pause omits input");
            byte[] sys = sine(4800, 1000, .5, .13);
            pcm.sourceBoundary();
            pcm.accept(sys, sys.length, 2, 2, 16, true, ORIGIN + 1_030_000_000L, 1e9 / RATE, clock, Long.MAX_VALUE);
            check(pcm.frames() == 11040, "30 ms missing before system capture");
            pcm.sourceBoundary();
            pcm.accept(sys, sys.length, 2, 2, 16, true, ORIGIN + 1_120_000_000L, 1e9 / RATE, clock, Long.MAX_VALUE);
            check(pcm.frames() == 15360, "trim 10 ms overlap");
            clock.pause(ORIGIN + 1_220_000_000L);
            clock.resume(ORIGIN + 2_100_000_000L);
            pcm.accept(sys, sys.length - 1, 2, 2, 16, true, ORIGIN + 2_100_000_000L, 1e9 / RATE, clock, Long.MAX_VALUE);
            check(pcm.frames() == 20159, "second resume on buffer boundary and partial PCM frame");
            pcm.accept(sys, sys.length, 2, 2, 16, true, ORIGIN + 2_200_000_000L, Double.NaN, clock, Long.MAX_VALUE);
            check(pcm.frames() == 20159, "invalid timestamps drop input");
            spans = pcm.spans();
        }
        check(spans.size() == 4, "DSP must reset at all source and pause boundaries");
        PcmTimeline.fitToVideo(raw, 425_000, 5_000);
        FxConfig full = flat();
        full.eq = full.denoise = full.compressor = full.limiter = true;
        full.bands.get(0).gain = 4;
        full.noiseMode = 1;
        VideoAudioFx.render(raw, output, spans, full, 2, false);
        byte[] before = Files.readAllBytes(raw.toPath());
        byte[] after = Files.readAllBytes(output.toPath());
        check(after.length == 44 + 20160 * FRAME && before.length == after.length, "video mapping and extent");
        check(Arrays.equals(Arrays.copyOf(before, 44), Arrays.copyOf(after, 44)), "untouched WAV format");
        byte[] pcm = Arrays.copyOfRange(after, 44, after.length);
        check(Arrays.equals(new byte[1440 * FRAME], Arrays.copyOfRange(pcm, 4800 * FRAME, 6240 * FRAME)), "gap stays silent");
        for (PcmTimeline.Span span : spans) {
            check(read(pcm, (int)span.start, 0) == 0 && read(pcm, (int)span.end - 1, 0) == 0, "fade edges");
        }
        check(read(pcm, 20159, 0) == 0, "padding stays silent");
        check(rms(pcm, 7000, 10000, 0) > .03 && rms(pcm, 7000, 10000, 1) > .007, "stereo content survives handover");
        byte[] tone = sine(2 * RATE, 800, .3, .11);
        check(Arrays.equals(process(tone, full, 4, true, 2048), process(tone, full, 4, true, 9708)),
                "identical combo output across frame-aligned buffer sizes");
    }

    private static void primaryChannelsAndLiveChanges(File directory) throws Exception {
        File raw = new File(directory, "multichannel.wav");
        File processed = new File(directory, "live.wav");
        byte[] fixture = sine(2 * RATE, 1000, .3, -.12);
        byte[] input = new byte[2 * RATE * 6 * 4];
        for (int frame = 0; frame < 2 * RATE; frame++) {
            int offset = frame * 6 * 4;
            for (int ch = 0; ch < 2; ch++) {
                int sample = read(fixture, frame, ch);
                input[offset + ch * 4 + 2] = (byte)sample;
                input[offset + ch * 4 + 3] = (byte)(sample >> 8);
            }
        }
        PcmTimeline.Clock clock = new PcmTimeline.Clock();
        clock.origin = ORIGIN;
        List<PcmTimeline.Span> spans;
        try (PcmTimeline capture = new PcmTimeline(raw, true, null)) {
            capture.accept(input, input.length, 6, 4, 24, true, ORIGIN, 1e9 / RATE, clock, Long.MAX_VALUE);
            spans = capture.spans();
        }
        byte[] source = Files.readAllBytes(raw.toPath());
        byte[] pcm = Arrays.copyOfRange(source, 44, source.length);
        for (int ch = 0; ch < 2; ch++) {
            near(rms(fixture, RATE / 4, RATE, ch), rms(pcm, RATE / 4, RATE, ch), .00002,
                    "24-bit primary channel level survives the 6-channel capture");
        }
        VideoAudioFx.render(raw, processed, spans, flat(), 0, false,
                java.util.Collections.singletonList(new VideoAudioFx.Change(RATE, flat(), 6, false)));
        byte[] result = Files.readAllBytes(processed.toPath());
        check(result.length == source.length, "live edits preserve all PCM timestamps");
        byte[] edited = Arrays.copyOfRange(result, 44, result.length);
        near(rms(pcm, RATE / 4, RATE / 2, 0), rms(edited, RATE / 4, RATE / 2, 0), .00001,
                "mid-take edit cannot change earlier audio");
        near(6, 20 * Math.log10(rms(edited, RATE * 3 / 2, RATE * 7 / 4, 0)
                / rms(pcm, RATE * 3 / 2, RATE * 7 / 4, 0)), .01, "mid-take gain applies to later audio");
    }

    private static void sampleClocks(File directory) throws Exception {
        for (int rate : new int[]{48000, 96000, 192000}) {
            File raw = new File(directory, "clock-" + rate + ".wav");
            PcmTimeline.Clock clock = new PcmTimeline.Clock();
            clock.origin = ORIGIN;
            double ns = 1e9 / (rate * 1.00025);
            int frames = rate / 50;
            byte[] input = sine(frames, 1000, .2, .1);
            int seconds = 40;
            try (PcmTimeline pcm = new PcmTimeline(raw)) {
                for (int j = 0; j < 50 * seconds; j++)
                    pcm.accept(input, input.length, 2, 2, 16, true, ORIGIN + Math.round(j * frames * ns),
                            ns, clock, Long.MAX_VALUE);
                near(seconds * RATE / 1.00025, pcm.frames(), 1.1, "long hardware clock drift " + rate);
            }
        }
    }

    private static void fastInputPeaks() throws InterruptedException {
        AudioInputMeter meter = new AudioInputMeter(true, false);
        int window = RATE / 60;
        byte[] peak = new byte[window * FRAME];
        put(peak, 0, .25, -1);
        meter.accept(peak, (window - 1) * FRAME);
        check(meter.fastPeaks() == 0, "fast peak waits for the complete 1/60 s PCM window");
        meter.accept(new byte[FRAME], FRAME);
        check((meter.fastPeaks() & 0xffff) == 8192, "fast peak preserves left amplitude across input reads");
        check((meter.fastPeaks() >>> 16) == 32768, "fast peak preserves right negative full scale");
        byte[] mono = new byte[window * FRAME];
        put(mono, window - 1, .5, .5);
        meter.accept(mono, mono.length);
        check((meter.fastPeaks() & 0xffff) == 16384 && (meter.fastPeaks() >>> 16) == 16384,
                "the next 1/60 s window reports mono with equal peaks");
        meter.reset();
        check(meter.fastPeaks() == 0, "source changes clear viewfinder peaks");
        byte[] scope = sine(RATE / 5, 1000, .1, .2);
        meter.accept(scope, scope.length);
        check(meter.snapshot() == null, "viewfinder peaks do not require FFT or LUFS work");
        meter.showDetails(true);
        meter.accept(scope, scope.length);
        for (int i = 0; i < 100 && meter.snapshot() == null; i++) Thread.sleep(10);
        check(meter.snapshot() != null, "opening the effect panel resumes detailed analysis");
        meter.showDetails(false);
        check(meter.snapshot() == null, "closing the effect panel clears detailed analysis");
    }

    private static void inputMonitor() throws InterruptedException {
        AudioInputMeter meter = new AudioInputMeter();
        byte[] pcm = sine(RATE / 5, 1000, .22, .47);
        meter.accept(pcm, pcm.length);
        for (int i = 0; i < 100 && meter.snapshot() == null; i++) Thread.sleep(10);
        AudioInputMeter.Reading input = meter.snapshot();
        check(input != null && !input.clipped, "asynchronous meter snapshot");
        near(.22, input.leftPeak, .0001, "left peak");
        near(.47, input.rightPeak, .0001, "right peak");
        near(10 * Math.log10((.22 * .22 + .47 * .47) / 4), input.rmsDb, .005, "stereo RMS");
        check(input.truePeakDb > -7 && input.truePeakDb < -6, "true peak");
        check(input.spectrum.length == 128 && input.waveform.length == 64, "spectrum and waveform");
        byte[] clipped = sine(RATE / 5, 1000, 1.2, 0);
        meter.accept(clipped, clipped.length);
        for (int i = 0; i < 100 && !meter.snapshot().clipped; i++) Thread.sleep(10);
        check(meter.snapshot().clipped, "clip detection");
        meter.reset();
        check(meter.snapshot() == null, "reset discards stale meter state");
    }

    public static void main(String[] args) throws Exception {
        File directory = new File(args[0]);
        gainAndDynamics();
        eqAndNoise();
        timeline(directory);
        primaryChannelsAndLiveChanges(directory);
        sampleClocks(directory);
        fastInputPeaks();
        inputMonitor();
        System.out.printf(Locale.ROOT, "PASS %d camera audio assertions%n", checks);
    }
}
