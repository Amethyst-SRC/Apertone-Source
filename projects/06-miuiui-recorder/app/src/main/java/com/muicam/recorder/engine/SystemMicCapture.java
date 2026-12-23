package com.miuicam.recorder.engine;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import java.io.File;
import java.util.Locale;

import io.uac.core.UacWavWriter;

/**
 * 系统麦克风采集（UAC 不可用时的回退路径），输出与 UAC 直采同构的 16-bit PCM WAV。
 *
 * <h3>为什么不用 MediaRecorder 自带音轨</h3>
 * 实测说明这样不行：thyme 上 MediaRecorder 自己 mux 的 3 分钟成片，
 * 视频 track 190.803 s、音频 track 190.738 s，<b>差 64.6 ms</b>，超出 M1 的 50 ms 判据。
 * 根因是两条轨的编码器启动时机由厂商实现决定，应用层无法控制起点，
 * 也无法事后补偿（MediaRecorder 不暴露音轨 PTS）。
 *
 * <p>所以回退路径改成与 UAC 完全同构的模型：<b>音轨由我们自己采、自己写 WAV</b>，
 * 起点时间戳自己记，最后由 remux 按时间戳精确对齐。这样：
 * <ul>
 *   <li>WAV 时长由采样点数 / 采样率算出，精度到单个样本（20.8 µs）；</li>
 *   <li>音频与视频的相对偏移由 {@code startRecording()} 与 {@code recorder.start()}
 *       的纳秒时间戳差值给出，可以显式补偿；</li>
 *   <li>两条音源路径共用同一套合轨与对齐代码，少一半分支。</li>
 * </ul>
 *
 * <p>WAV 直接复用 {@link UacWavWriter}（native 写盘，不依赖 MediaCodec/MediaMuxer）。
 * 该 writer 是全局单句柄，因此同一时刻只有一路采集在用它 —— 由 {@link RecorderEngine}
 * 保证串行。
 */
public final class SystemMicCapture {

    private static final String TAG = "MCAM_MIC";

    /** 一次采集的结果（与 UAC 直采的 Result 语义对齐）。 */
    public static final class Result {
        public final File wav;
        public final int sampleRate;
        public final int channels;
        public final long frames;
        /** AudioRecord.startRecording() 返回时的纳秒时间戳（System.nanoTime 基准）。 */
        public final long startedAtNanos;

        Result(File wav, int rate, int ch, long frames, long startedAtNanos) {
            this.wav = wav;
            this.sampleRate = rate;
            this.channels = ch;
            this.frames = frames;
            this.startedAtNanos = startedAtNanos;
        }

        public long durationUs() {
            return sampleRate > 0 ? frames * 1_000_000L / sampleRate : 0L;
        }

        @Override
        public String toString() {
            return String.format(Locale.US, "mic=%s %dHz/%dch frames=%d dur=%dus",
                    wav != null ? wav.getName() : "(null)", sampleRate, channels, frames,
                    durationUs());
        }
    }

    private static final int SAMPLE_RATE = 48000;
    private static final int CHANNELS = 2;
    private static final int BYTES_PER_FRAME = CHANNELS * 2;

    private final Context app;
    private AudioRecord record;
    private HandlerThread worker;
    private volatile boolean running;
    /** True while the caller wants audio discarded (video paused too). */
    private volatile boolean paused;
    private volatile boolean stopping;

    private File wavFile;
    private long framesRead;
    private long startedAtNanos;
    private int actualRate;

    public SystemMicCapture(Context ctx) {
        this.app = ctx.getApplicationContext();
    }

    public boolean isRunning() {
        return running;
    }

    /**
     * 起采。失败返回 null（调用方应退化为"纯视频段"）。
     *
     * @param outDir WAV 落盘目录
     */
    public Result start(File outDir) {
        if (running) {
            Log.w(TAG, "start: already running");
            return null;
        }
        try {
            int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            if (minBuf <= 0) {
                Log.w(TAG, "getMinBufferSize failed: " + minBuf);
                return null;
            }
            // 缓冲取 4 倍最小值（约 40–80ms），既能抗抖动又不会让起点延迟过大
            int bufBytes = minBuf * 4;

            try {
                record = new AudioRecord(MediaRecorder.AudioSource.CAMCORDER, SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT, bufBytes);
            } catch (SecurityException denied) {
                Log.w(TAG, "Microphone permission denied", denied);
                return null;
            }
            if (record.getState() != AudioRecord.STATE_INITIALIZED) {
                Log.w(TAG, "AudioRecord not initialized");
                releaseRecord();
                return null;
            }

            actualRate = SAMPLE_RATE;
            wavFile = new File(outDir, "mic_" + System.currentTimeMillis() + ".wav");
            int rcw = UacWavWriter.nativeOpen(wavFile.getAbsolutePath(), actualRate, CHANNELS);
            if (rcw != 0) {
                Log.e(TAG, "wav open failed rc=" + rcw);
                releaseRecord();
                return null;
            }

            framesRead = 0;
            stopping = false;
            record.startRecording();
            if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                Log.w(TAG, "AudioRecord not recording after start");
                record.stop();
                releaseRecord();
                UacWavWriter.nativeClose();
                return null;
            }
            // 起点时间戳：尽量贴近"第一个样本被硬件写入的时刻"，
            // 用 startRecording() 返回时刻作为上界，后续对齐用它算偏移
            startedAtNanos = System.nanoTime();
            running = true;

            worker = new HandlerThread("MCAM_MicRead");
            worker.start();
            new Handler(worker.getLooper()).post(this::readLoop);

            Log.i(TAG, "mic capture started: " + actualRate + "Hz/" + CHANNELS + "ch buf="
                    + bufBytes + "B -> " + wavFile.getName());
            return new Result(wavFile, actualRate, CHANNELS, 0, startedAtNanos);
        } catch (Throwable t) {
            Log.e(TAG, "start failed", t);
            stopInternal();
            return null;
        }
    }

    private void readLoop() {
        final byte[] buf = new byte[BYTES_PER_FRAME * 1024];
        while (!stopping) {
            // Pause handling: keep READING (the mic must not overflow) but do not
            // WRITE while paused.
            //
            // This is what keeps the audio track the same length as the video
            // track. MediaRecorder.pause() stops the video timeline; if audio
            // kept writing, the WAV would grow during the pause and the muxed
            // file would end up with a longer audio track. Measured consequence
            // before this fix: a take with one 3.75 s pause produced video
            // 43.364 s / audio 47.115 s, a 3751 ms A/V difference.
            //
            // Draining rather than stopping the AudioRecord avoids a restart
            // cost and a glitch at resume, since the read continues on the same
            // stream.
            boolean pausedNow = paused;
            int n;
            try {
                n = record.read(buf, 0, buf.length);
            } catch (Throwable t) {
                Log.e(TAG, "read failed", t);
                break;
            }
            if (n <= 0) {
                if (n == AudioRecord.ERROR_INVALID_OPERATION || n == AudioRecord.ERROR_DEAD_OBJECT) {
                    Log.w(TAG, "read error " + n + ", stopping");
                    break;
                }
                continue;
            }
            if (pausedNow) {
                continue;   // drained, not written
            }
            // 只写整帧，避免 WAV 里出现半帧导致后续解析错位
            int aligned = n - (n % BYTES_PER_FRAME);
            if (aligned <= 0) {
                continue;
            }
            int written = UacWavWriter.nativeWrite(buf, 0, aligned);
            if (written > 0) {
                framesRead += written / BYTES_PER_FRAME;
            }
        }
    }

    /**
     * Pause or resume writing without tearing down the capture stream.
     *
     * <p>Must be driven in lockstep with {@code MediaRecorder.pause()}, otherwise
     * the two tracks end up different lengths -- the whole point of the pause
     * being on the recorder is to keep a single continuous file whose tracks stay
     * aligned.
     *
     * @param p true to stop appending audio, false to resume
     */
    public void setPaused(boolean p) {
        if (paused != p) {
            paused = p;
            Log.i(TAG, "mic paused=" + p + " framesRead=" + framesRead);
        }
    }

    public boolean isPaused() {
        return paused;
    }

    /** 收流。返回结果（失败返回 null）。 */
    public Result stop() {
        if (!running) {
            return null;
        }
        running = false;
        stopping = true;
        if (worker != null) {
            worker.quitSafely();
            try {
                worker.join(500);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            worker = null;
        }
        try {
            if (record != null && record.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                record.stop();
            }
        } catch (Throwable t) {
            Log.w(TAG, "record.stop failed: " + t);
        }
        releaseRecord();
        try {
            UacWavWriter.nativeClose();
        } catch (Throwable t) {
            Log.w(TAG, "wav close failed: " + t);
        }

        Result r = new Result(wavFile, actualRate, CHANNELS, framesRead, startedAtNanos);
        Log.i(TAG, "MIC-STATS " + r);
        if (wavFile == null || wavFile.length() <= 44) {
            return null;
        }
        return r;
    }

    /** 异常路径：立即丢弃。 */
    public void abort() {
        if (!running) {
            return;
        }
        running = false;
        stopping = true;
        if (worker != null) {
            worker.quitSafely();
            worker = null;
        }
        stopInternal();
    }

    private void stopInternal() {
        try {
            if (record != null && record.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                record.stop();
            }
        } catch (Throwable ignored) {
        }
        releaseRecord();
        try {
            UacWavWriter.nativeClose();
        } catch (Throwable ignored) {
        }
    }

    private void releaseRecord() {
        if (record != null) {
            try {
                record.release();
            } catch (Throwable ignored) {
            }
            record = null;
        }
    }

    /** Standard 44-byte RIFF/WAVE header produced by UacWavWriter. */
    static final long WAV_HEADER_BYTES = 44L;

    /**
     * Truncate a 16-bit PCM WAV so its audio does not extend past a target
     * duration, then rewrite the RIFF header sizes.
     *
     * <h3>Why this exists</h3>
     * Video and audio cannot be stopped at the same instant. Stopping audio
     * first made the audio track PERMANENTLY the longer one -- measured across
     * four takes at 18.2 / 26.5 / 44.4 / 85.6 ms, always the same direction.
     * The video is now stopped first and the audio is trimmed to that instant,
     * so the two tracks match by construction rather than by luck.
     *
     * @param wav      file to trim in place
     * @param targetUs desired maximum audio duration in microseconds
     * @return microseconds removed, or 0 when no trim was needed
     */
    static long trimWavTo(java.io.File wav, long targetUs) {
        if (wav == null || !wav.isFile() || targetUs <= 0) {
            return 0;
        }
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(wav, "rw")) {
            long fileLen = raf.length();
            if (fileLen <= WAV_HEADER_BYTES) {
                return 0;
            }
            // Read the fmt chunk to get channels/rate/bit depth. The writer puts
            // fmt at offset 12 with size 16, so the fields sit at fixed offsets.
            raf.seek(20);
            int audioFormat = raf.readUnsignedShort();     // 1 = PCM
            int channels = raf.readUnsignedShort();
            raf.seek(24);
            long sampleRate = raf.readInt() & 0xFFFFFFFFL;
            raf.seek(34);
            int bitsPerSample = raf.readUnsignedShort();
            if (audioFormat != 1 || channels <= 0 || sampleRate <= 0 || bitsPerSample <= 0) {
                Log.w(TAG, "trimWavTo: unsupported fmt, skipping");
                return 0;
            }
            long bytesPerSec = sampleRate * channels * (bitsPerSample / 8L);
            if (bytesPerSec <= 0) {
                return 0;
            }
            long targetBytes = targetUs * bytesPerSec / 1_000_000L;
            // Whole frames only, otherwise the WAV is left mid-sample.
            int frameBytes = channels * (bitsPerSample / 8);
            targetBytes -= targetBytes % frameBytes;

            long dataBytes = fileLen - WAV_HEADER_BYTES;
            if (targetBytes >= dataBytes) {
                return 0;   // already short enough
            }
            long removedBytes = dataBytes - targetBytes;
            raf.setLength(WAV_HEADER_BYTES + targetBytes);

            // Rewrite chunk sizes so players read the file as complete.
            raf.seek(4);
            writeLittleEndianInt(raf, (int) (36 + targetBytes));   // RIFF size
            raf.seek(40);
            writeLittleEndianInt(raf, (int) targetBytes);          // data size

            long removedUs = removedBytes * 1_000_000L / bytesPerSec;
            Log.i(TAG, "trimWavTo: kept=" + targetBytes + "B removed=" + removedBytes
                    + "B (" + removedUs + "us)");
            return removedUs;
        } catch (Exception e) {
            Log.w(TAG, "trimWavTo failed", e);
            return 0;
        }
    }

    private static void writeLittleEndianInt(java.io.RandomAccessFile raf, int v)
            throws java.io.IOException {
        raf.write(v & 0xFF);
        raf.write((v >> 8) & 0xFF);
        raf.write((v >> 16) & 0xFF);
        raf.write((v >> 24) & 0xFF);
    }
}
