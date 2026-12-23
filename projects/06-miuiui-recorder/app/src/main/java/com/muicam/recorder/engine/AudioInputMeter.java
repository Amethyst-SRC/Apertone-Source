package com.miuicam.recorder.engine;

import com.nbrecorder.audio.LoudnessMeter;
import com.nbrecorder.audio.PcmProcessor;
import com.nbrecorder.audio.SignalAnalyzer;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Reads normalized input without waiting for the visualization worker. */
public final class AudioInputMeter {
    private static final int RATE = PcmTimeline.RATE;
    private static final int PEAK_WINDOW = RATE / 60;
    private static final int BLOCK = RATE / 5 * PcmTimeline.FRAME_BYTES;
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(
            0, 1, 3, TimeUnit.SECONDS, new ArrayBlockingQueue<>(1),
            task -> {
                Thread thread = new Thread(task, "MCAM_InputMeter");
                thread.setDaemon(true);
                return thread;
            }, new ThreadPoolExecutor.DiscardOldestPolicy());

    public static final class Reading {
        public final double leftPeak, rightPeak, rmsDb, shortTermLufs, truePeakDb;
        public final boolean clipped;
        public final float[] waveform, spectrum;

        private Reading(double leftPeak, double rightPeak, double rmsDb, boolean clipped,
                        float[] waveform, float[] spectrum, LoudnessMeter.Reading loudness, double truePeak) {
            this.leftPeak = leftPeak;
            this.rightPeak = rightPeak;
            this.rmsDb = rmsDb;
            this.clipped = clipped;
            this.waveform = waveform;
            this.spectrum = spectrum;
            shortTermLufs = loudness.shortTermLufs;
            truePeakDb = truePeak;
        }
    }

    private final boolean quick;
    private volatile boolean details;
    private final byte[] pending = new byte[BLOCK];
    private int filled;
    private int peakFrames, leftPeak, rightPeak;
    private volatile int fastPeaks;
    private volatile int epoch;
    private int bufferEpoch = -1;
    private int workerEpoch = -1;
    private volatile Reading reading;
    private LoudnessMeter loudness;
    private SignalAnalyzer analyzer;

    AudioInputMeter() { this(true, true); }

    AudioInputMeter(boolean quick, boolean details) {
        this.quick = quick;
        this.details = details;
    }

    synchronized void showDetails(boolean show) {
        if (details == show) return;
        details = show;
        epoch++;
        reading = null;
    }

    public Reading snapshot() { return reading; }

    /** Each unsigned half holds the maximum absolute PCM16 sample in one channel. */
    int fastPeaks() { return fastPeaks; }


    synchronized void reset() {
        filled = peakFrames = leftPeak = rightPeak = fastPeaks = 0;
        epoch++;
        reading = null;
    }

    void accept(byte[] pcm, int size) {
        if (quick) measurePeaks(pcm, size);
        if (!details) return;
        int generation = epoch;
        if (bufferEpoch != generation) {
            filled = 0;
            bufferEpoch = generation;
        }
        for (int at = 0; at < size;) {
            int count = Math.min(size - at, BLOCK - filled);
            System.arraycopy(pcm, at, pending, filled, count);
            at += count;
            filled += count;
            if (filled == BLOCK) {
                byte[] block = pending.clone();
                WORKER.execute(() -> measure(block, generation));
                filled = 0;
            }
        }
    }

    private void measurePeaks(byte[] pcm, int size) {
        for (int pos = 0; pos + 3 < size; pos += PcmTimeline.FRAME_BYTES) {
            int left = (short)((pcm[pos] & 255) | (pcm[pos + 1] << 8));
            int right = (short)((pcm[pos + 2] & 255) | (pcm[pos + 3] << 8));
            leftPeak = Math.max(leftPeak, Math.abs(left));
            rightPeak = Math.max(rightPeak, Math.abs(right));
            if (++peakFrames == PEAK_WINDOW) {
                fastPeaks = leftPeak | (rightPeak << 16);
                peakFrames = leftPeak = rightPeak = 0;
            }
        }

    }

    private void measure(byte[] block, int generation) {
        if (workerEpoch != generation) {
            loudness = new LoudnessMeter(RATE, 2, 16);
            analyzer = new SignalAnalyzer(RATE, 2);
            workerEpoch = generation;
        }
        double left = 0, right = 0, power = 0;
        boolean clipped = false;
        double truePeak = Double.NEGATIVE_INFINITY;
        float[] wave = new float[64], frame = new float[2];
        int frames = block.length / PcmTimeline.FRAME_BYTES;
        for (int i = 0; i < frames; i++) {
            int pos = i * PcmTimeline.FRAME_BYTES;
            int l = PcmProcessor.readSigned(block, pos, 2);
            int r = PcmProcessor.readSigned(block, pos + 2, 2);
            clipped |= l == -32768 || l == 32767 || r == -32768 || r == 32767;
            frame[0] = l / 32768f;
            frame[1] = r / 32768f;
            left = Math.max(left, Math.abs(frame[0]));
            right = Math.max(right, Math.abs(frame[1]));
            power += frame[0] * frame[0] + frame[1] * frame[1];
            int bin = i * wave.length / frames;
            float sample = Math.abs(frame[0]) >= Math.abs(frame[1]) ? frame[0] : frame[1];
            if (Math.abs(sample) > Math.abs(wave[bin])) wave[bin] = sample;
            loudness.accept(frame);
            if ((i + 1) % (RATE / 10) == 0)
                truePeak = Math.max(truePeak, loudness.snapshot().truePeakDbtp);
            analyzer.accept(frame);
        }
        double rms = 10 * Math.log10(Math.max(1e-12, power / (2 * frames)));
        Reading next = new Reading(left, right, rms, clipped, wave, analyzer.spectrum, loudness.snapshot(), truePeak);
        synchronized (this) {
            if (details && epoch == generation) reading = next;
        }
    }
}
