package io.uac.core;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * AacMp4Writer —— 把 {@link AacAudioEncoder} 的输出写成"只有一条 aac 轨"的 MPEG_4 文件
 * （扩展名可以是 .m4a 或 .mp4），供后续与 MediaRecorder 产出的视频轨 remux。
 *
 * <p>用途：作为 {@link AacAudioEncoder.Listener} 的实现，接 format 变化做
 * addTrack + start，接 sample 做 writeSampleData。
 *
 * <p>线程模型：<b>无自己的线程</b>。所有方法都在编码器回调用到的那个线程
 * （UacRecorder 的读线程）上被调用；内部对 muxer 的访问都加了 synchronized，
 * 所以 stop() 从别的线程调用也不会撕裂。MediaMuxer 本身不是线程安全的。
 *
 * <p>时间戳策略：完全透传编码器给的 presentationTimeUs，不做任何重排/重算；
 * 本类只额外记 lastPtsUs，用于换算 durationUs（AAC-LC 每帧 1024 个 PCM 样本，
 * 因此 durationUs = lastPtsUs + 1024 * 1e6 / sampleRate，是估算值，误差 < 1 帧）。
 *
 * <p>offset 处理（重点）：MediaCodec 输出 buffer 的 offset 可能非 0，而
 * MediaMuxer.writeSampleData 对 BufferInfo.offset 的解释在各实现之间并不一致
 * （有的按 buffer 基址 + offset 取，有的只看 position/limit）。为了避免踩这个坑，
 * 本类把数据<b>拷贝</b>到一个自己的 direct ByteBuffer（position=0, limit=size），
 * 并用 offset=0 的 BufferInfo 写进去——音频码率只有十几 KB/s，这次 memcpy 可以忽略，
 * 换来的是与具体设备实现无关的正确性。同时这也避免了把 codec 的 buffer 生命周期
 * 借给 Muxer 使用。
 *
 * <p>错误处理：start/addTrack/start/writeSampleData/stop 的异常（IOException /
 * IllegalStateException / RuntimeException）全部在内部捕获并记录，不向调用方抛出；
 * {@link #stop()} 返回 false 表示写文件过程中有异常。
 *
 * <p>minSdk 23：MediaMuxer(String, int) / addTrack / start / writeSampleData / stop /
 * release 均为 API 18，可用。
 */
public final class AacMp4Writer implements AacAudioEncoder.Listener {

    private static final String TAG = "UsbAudio";

    /** AAC-LC 每帧对应的 PCM 样本数，用来估算尾部时长。 */
    private static final int AAC_FRAME_SAMPLES = 1024;

    private final Object lock = new Object();

    private MediaMuxer muxer;
    private String path;
    private int trackIndex = -1;
    private boolean muxerStarted;
    private boolean stopped;
    private boolean failed;
    private Throwable error;

    private MediaFormat trackFormat;
    private int sampleRate;
    private ByteBuffer direct;

    private long sampleCount;
    private long totalBytes;
    private long lastPtsUs;
    private long firstPtsUs = -1L;

    private final MediaCodec.BufferInfo muxInfo = new MediaCodec.BufferInfo();

    public AacMp4Writer() {
    }

    /** 等价于 {@link #start(File)}。 */
    public boolean start(String outputPath) {
        return start(outputPath == null ? null : new File(outputPath));
    }

    /**
     * 打开输出文件（此时还没有轨道，轨道在第一次 onFormatChanged 时添加）。
     * 重复调用且已成功打开时返回 true。
     */
    public boolean start(File outputFile) {
        synchronized (lock) {
            if (muxer != null) {
                return true;
            }
            if (outputFile == null) {
                Log.e(TAG, "AacMp4Writer.start: null output file");
                return false;
            }
            File parent = outputFile.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                Log.w(TAG, "AacMp4Writer.start: cannot create dir " + parent);
            }
            try {
                path = outputFile.getAbsolutePath();
                muxer = new MediaMuxer(path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                trackIndex = -1;
                muxerStarted = false;
                stopped = false;
                failed = false;
                error = null;
                sampleCount = 0L;
                totalBytes = 0L;
                lastPtsUs = 0L;
                firstPtsUs = -1L;
                Log.i(TAG, "AacMp4Writer opened: " + path);
                return true;
            } catch (IOException e) {
                muxer = null;
                failed = true;
                error = e;
                Log.e(TAG, "AacMp4Writer: cannot create muxer for " + outputFile + ": " + e, e);
                return false;
            } catch (RuntimeException e) {
                muxer = null;
                failed = true;
                error = e;
                Log.e(TAG, "AacMp4Writer: muxer creation failed: " + e, e);
                return false;
            }
        }
    }

    @Override
    public void onFormatChanged(MediaFormat format) {
        synchronized (lock) {
            trackFormat = format;
            if (format != null && format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                try {
                    sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                } catch (RuntimeException e) {
                    Log.w(TAG, "AacMp4Writer: cannot read sample rate from format: " + e);
                }
            }
            if (muxer == null) {
                Log.e(TAG, "AacMp4Writer.onFormatChanged: start() not called, dropping track");
                failed = true;
                return;
            }
            if (muxerStarted) {
                Log.w(TAG, "AacMp4Writer.onFormatChanged: already started, ignored");
                return;
            }
            try {
                trackIndex = muxer.addTrack(format);
                muxer.start();
                muxerStarted = true;
                Log.i(TAG, "AacMp4Writer: track added index=" + trackIndex + " format=" + format);
            } catch (IllegalStateException e) {
                failed = true;
                error = e;
                Log.e(TAG, "AacMp4Writer: addTrack/start failed: " + e, e);
            } catch (RuntimeException e) {
                failed = true;
                error = e;
                Log.e(TAG, "AacMp4Writer: addTrack/start failed: " + e, e);
            }
        }
    }

    @Override
    public void onSampleData(ByteBuffer data, MediaCodec.BufferInfo info) {
        if (data == null || info == null || info.size <= 0) {
            return;
        }
        synchronized (lock) {
            if (muxer == null || !muxerStarted || trackIndex < 0 || stopped) {
                return;
            }
            try {
                int size = info.size;
                int off = info.offset < 0 ? 0 : info.offset;
                if (off + size > data.capacity()) {
                    size = data.capacity() - off;
                }
                if (size <= 0) {
                    return;
                }
                if (direct == null || direct.capacity() < size) {
                    // 多留 1/4 余量，避免每帧都重新分配
                    int cap = size + (size >> 2) + 256;
                    direct = ByteBuffer.allocateDirect(cap);
                }
                direct.clear();
                data.position(off);
                data.limit(off + size);
                direct.put(data);
                direct.flip();

                muxInfo.set(0, size, info.presentationTimeUs, 0);
                muxer.writeSampleData(trackIndex, direct, muxInfo);

                if (firstPtsUs < 0L) {
                    firstPtsUs = info.presentationTimeUs;
                }
                lastPtsUs = info.presentationTimeUs;
                sampleCount++;
                totalBytes += size;
            } catch (IllegalStateException e) {
                failed = true;
                error = e;
                Log.e(TAG, "AacMp4Writer.writeSampleData failed: " + e, e);
            } catch (RuntimeException e) {
                failed = true;
                error = e;
                Log.e(TAG, "AacMp4Writer.writeSampleData failed: " + e, e);
            }
        }
    }

    @Override
    public void onError(Throwable t) {
        synchronized (lock) {
            failed = true;
            if (error == null) {
                error = t;
            }
            Log.e(TAG, "AacMp4Writer: encoder error propagated: " + t, t);
        }
    }

    /**
     * 结束写文件。调用前请先 {@link AacAudioEncoder#finish()}，
     * 这样尾部样本都已经 writeSampleData 过了。
     *
     * <p>幂等；异常不外抛。
     *
     * @return true 表示至少写出了一个样本且 muxer.stop() 正常
     */
    public boolean stop() {
        synchronized (lock) {
            if (stopped) {
                return sampleCount > 0 && !failed;
            }
            stopped = true;
            boolean ok = true;
            MediaMuxer m = muxer;
            muxer = null;
            if (m != null) {
                if (muxerStarted && sampleCount > 0) {
                    try {
                        m.stop();
                    } catch (IllegalStateException e) {
                        ok = false;
                        error = e;
                        Log.e(TAG, "AacMp4Writer.stop() failed: " + e, e);
                    } catch (RuntimeException e) {
                        ok = false;
                        error = e;
                        Log.e(TAG, "AacMp4Writer.stop() failed: " + e, e);
                    }
                } else {
                    Log.w(TAG, "AacMp4Writer.stop(): no sample written ("
                            + (muxerStarted ? "track started" : "track never started") + ")");
                    ok = false;
                }
                try {
                    m.release();
                } catch (RuntimeException e) {
                    ok = false;
                    Log.w(TAG, "AacMp4Writer: muxer.release() failed: " + e);
                }
            } else {
                ok = false;
            }
            muxerStarted = false;
            direct = null;
            Log.i(TAG, "AacMp4Writer stopped: samples=" + sampleCount + " bytes=" + totalBytes
                    + " durationUs=" + getDurationUsLocked() + " ok=" + ok + " path=" + path);
            return ok && !failed;
        }
    }

    // ---------------------------------------------------------------- stats

    public boolean isStarted() {
        synchronized (lock) {
            return muxer != null && muxerStarted;
        }
    }

    public boolean isFailed() {
        synchronized (lock) {
            return failed;
        }
    }

    public Throwable getError() {
        synchronized (lock) {
            return error;
        }
    }

    public String getPath() {
        synchronized (lock) {
            return path;
        }
    }

    public MediaFormat getTrackFormat() {
        synchronized (lock) {
            return trackFormat;
        }
    }

    /** 已写出的 AAC 样本数。 */
    public long getSampleCount() {
        synchronized (lock) {
            return sampleCount;
        }
    }

    /** 已写出的音频净字节数（不含 MP4 封装开销）。 */
    public long getTotalBytes() {
        synchronized (lock) {
            return totalBytes;
        }
    }

    /** 首帧 pts（us），没有样本时为 0。 */
    public long getFirstPresentationTimeUs() {
        synchronized (lock) {
            return firstPtsUs < 0L ? 0L : firstPtsUs;
        }
    }

    /** 末帧 pts（us）。 */
    public long getLastPresentationTimeUs() {
        synchronized (lock) {
            return lastPtsUs;
        }
    }

    /**
     * 音频时长估算（us）= 末帧 pts + 一帧 AAC 的时长。首帧 pts 一般就是 0，
     * 若不为 0 也不扣减（MP4 的 track 起点由 muxer 自己按首帧 pts 处理）。
     */
    public long getDurationUs() {
        synchronized (lock) {
            return getDurationUsLocked();
        }
    }

    private long getDurationUsLocked() {
        if (sampleCount <= 0) {
            return 0L;
        }
        int rate = sampleRate > 0 ? sampleRate : 48000;
        long frameUs = (AAC_FRAME_SAMPLES * 1000000L + rate / 2) / rate;
        return lastPtsUs + frameUs;
    }
}
