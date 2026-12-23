package io.uac.core;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.util.Log;

import java.nio.ByteBuffer;

/**
 * AacAudioEncoder —— 把 USB 直读的 16-bit PCM 用 MediaCodec 编成 AAC-LC 的基本流。
 *
 * <p>用途：Open Camera 录像时，音频不由 AudioFlinger 录制，而是由本类把 native 侧
 * （libusb 等时传输）拿到的 PCM 编码成 AAC，再交给 {@link AacMp4Writer} 写进独立的
 * 只有一条 aac 轨的 MP4，最后与 MediaRecorder 产出的视频轨 remux。
 *
 * <p>线程模型：<b>本类内部不起任何线程</b>，全部使用 MediaCodec 的同步 API。
 * {@link #queuePcm(byte[], int, int)} / {@link #drain()} / {@link #finish()} / {@link #release()}
 * 在调用者线程（UacRecorder 的读线程）上同步执行，因此
 * {@link Listener#onFormatChanged(MediaFormat)} 与 {@link Listener#onSampleData(ByteBuffer, MediaCodec.BufferInfo)}
 * 一定在同一个线程上、按编码器输出顺序、严格串行回调；回调期间编码器的输出 buffer
 * 还没 release，listener 必须在本回调返回前把数据消费掉（Muxer 的 writeSampleData
 * 就是同步拷贝），不得把 ByteBuffer 存起来异步使用。
 *
 * <p>时间戳策略：presentationTimeUs <b>完全由累计样本数推导</b>，不累加墙钟、不做误差补偿：
 * pts(startFrame) = round(startFrame * 1_000_000 / sampleRate)。第 k 个 chunk 的 pts 用
 * "提交这个 chunk 之前已经提交的帧数"算出来，所以即使某次 dequeueInputBuffer 失败、
 * 或者一次喂不满一个输入 buffer，时间轴也不会漂移。System.nanoTime() 只用来做两件事：
 * (1) 记录第一个样本的墙钟基准；(2) 计算"样本时间 vs 墙钟时间"的漂移 ppm（诊断用，
 * 不参与 pts 计算）。
 *
 * <p>错误处理：MediaCodec 的 CodecException / IllegalStateException 一律在内部捕获，
 * 记录日志、状态置为 failed、回调一次 {@link Listener#onError(Throwable)}，之后所有
 * 输入 API 变成 no-op，{@link #release()} 仍然可安全调用（幂等）。
 *
 * <p>minSdk 23：只使用 API 21/23 之前就存在的接口（getInputBuffer/getOutputBuffer 为
 * API 21，MediaFormat.KEY_AAC_PROFILE / KEY_MAX_INPUT_SIZE 为 API 16）。
 * 刻意不使用 KEY_PCM_ENCODING（API 24）。
 */
public final class AacAudioEncoder {

    /** 统一日志 TAG（USB 音频子系统）。 */
    private static final String TAG = "UsbAudio";

    public static final String MIME_TYPE = "audio/mp4a-latm";

    /** 立体声默认码率。 */
    public static final int DEFAULT_BITRATE_STEREO = 128000;
    /** 单声道默认码率。 */
    public static final int DEFAULT_BITRATE_MONO = 96000;

    /**
     * MediaCodec AAC 编码器接受的采样率集合（白名单）。传入其它值会在构造时报错，
     * 上游（{@link UacRecorder}）负责先重采样到其中之一。
     */
    public static final int[] SUPPORTED_SAMPLE_RATES = {
            8000, 11025, 12000, 16000, 22050, 24000,
            32000, 44100, 48000, 64000, 88200, 96000
    };

    /** 每个输入 buffer 承载的 PCM 帧数（1024 帧 ≈ 48kHz 下 21.3ms，兼顾延迟与开销）。 */
    private static final int CHUNK_FRAMES = 1024;
    /** 等待一个输入 buffer 的最长时间。 */
    private static final long INPUT_TIMEOUT_US = 10000L;
    /** 冲刷 EOS 时的总预算。 */
    private static final long EOS_DRAIN_TIMEOUT_NS = 2000000000L;
    /** 单次 drain 循环的迭代上限，防止 codec 行为异常导致死循环。 */
    private static final int DRAIN_GUARD = 512;

    /**
     * 编码结果回调。三个方法都允许在编码器"已失败"的收尾阶段被调用一次 onError。
     */
    public interface Listener {
        /** 编码器输出格式确定（只有一条 aac 轨，此时才允许 addTrack + start Muxer）。 */
        void onFormatChanged(MediaFormat format);

        /**
         * 一帧编码后的 AAC 数据。data 已经 position(offset)/limit(offset+size)，
         * 但 listener 仍应以 info.offset/info.size 为准（Muxer 侧会再拷一次）。
         * 回调返回后该 buffer 立即被编码器回收。
         */
        void onSampleData(ByteBuffer data, MediaCodec.BufferInfo info);

        /** 发生不可恢复错误，编码器已自动停止。 */
        void onError(Throwable error);
    }

    private final int sampleRate;
    private final int channels;
    private final int bitRate;
    private final int frameSize;          // channels * 2 (16-bit)
    private final int chunkBytes;         // 一个完整输入 chunk 的字节数
    private final Listener listener;

    private MediaCodec codec;
    private MediaFormat outputFormat;
    private final MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();

    /** 暂存未凑满一个 chunk（或输入 buffer 暂时拿不到）的 PCM。 */
    private byte[] stage;
    private int stageLen;

    private long framesQueued;            // 已经提交给 codec 的帧数（pts 的唯一来源）
    private long encodedSampleCount;      // 已回调的输出样本数（AAC 帧数）
    private long lastPtsUs;

    private long firstNanoTime;           // 第一个样本提交时的墙钟（诊断用）
    private boolean started;
    private boolean eosQueued;
    private boolean eosDrained;
    private boolean failed;
    private boolean released;
    private Throwable error;
    private boolean errorNotified;

    public AacAudioEncoder(int sampleRate, int channels, int bitRate, Listener listener) {
        if (!isSupportedSampleRate(sampleRate)) {
            throw new IllegalArgumentException(
                    "unsupported AAC sample rate: " + sampleRate + " (see SUPPORTED_SAMPLE_RATES)");
        }
        int ch = channels;
        if (ch < 1) {
            ch = 1;
        } else if (ch > 2) {
            Log.w(TAG, "AacAudioEncoder: channels=" + channels + " clamped to 2 (encoder only handles 1/2)");
            ch = 2;
        }
        int br = bitRate > 0 ? bitRate : (ch == 1 ? DEFAULT_BITRATE_MONO : DEFAULT_BITRATE_STEREO);
        this.sampleRate = sampleRate;
        this.channels = ch;
        this.bitRate = br;
        this.frameSize = ch * 2;
        this.chunkBytes = CHUNK_FRAMES * frameSize;
        this.listener = listener;
        this.stage = new byte[chunkBytes * 2];
    }

    public AacAudioEncoder(int sampleRate, int channels, int bitRate) {
        this(sampleRate, channels, bitRate, null);
    }

    public AacAudioEncoder(int sampleRate, int channels) {
        this(sampleRate, channels, channels == 1 ? DEFAULT_BITRATE_MONO : DEFAULT_BITRATE_STEREO, null);
    }

    public static boolean isSupportedSampleRate(int rate) {
        for (int r : SUPPORTED_SAMPLE_RATES) {
            if (r == rate) {
                return true;
            }
        }
        return false;
    }

    /** 累计帧数 → 微秒，四舍五入，整数运算，不会因为逐次累加产生漂移。 */
    public static long framesToUs(long frames, int sampleRate) {
        if (frames <= 0 || sampleRate <= 0) {
            return 0L;
        }
        return (frames * 1000000L + sampleRate / 2) / sampleRate;
    }

    public int getSampleRate() {
        return sampleRate;
    }

    public int getChannels() {
        return channels;
    }

    public int getBitRate() {
        return bitRate;
    }

    public int getFrameSize() {
        return frameSize;
    }

    public synchronized boolean isStarted() {
        return started && !failed && !released;
    }

    public synchronized boolean isFailed() {
        return failed;
    }

    public synchronized boolean isReleased() {
        return released;
    }

    public synchronized Throwable getError() {
        return error;
    }

    /** 已提交给编码器的 PCM 帧数。 */
    public synchronized long getFramesQueued() {
        return framesQueued;
    }

    /** 已回调出去的 AAC 帧数（不是 PCM 帧）。 */
    public synchronized long getEncodedSampleCount() {
        return encodedSampleCount;
    }

    /** 最近一帧输出的 pts（us），可用于收尾统计。 */
    public synchronized long getLastPresentationTimeUs() {
        return lastPtsUs;
    }

    /** 编码器输出格式；尚未 onFormatChanged 时为 null。 */
    public synchronized MediaFormat getOutputFormat() {
        return outputFormat;
    }

    public synchronized int getChunkFrames() {
        return chunkBytes / frameSize;
    }

    /**
     * 已提交样本应占的时长（us）——注意这是"内容的时长"，由样本数推导。
     */
    public synchronized long getAudioDurationUs() {
        return framesToUs(framesQueued, sampleRate);
    }

    /**
     * 样本时间与墙钟时间之差，单位 ppm（正数 = 音频内容比真实时间跑得快，
     * 说明 USB 侧丢包/被掐；负数 = 采集速率不足）。0 表示还没有足够的样本。
     */
    public synchronized long getDriftPpm() {
        if (firstNanoTime == 0L || framesQueued <= 0) {
            return 0L;
        }
        long elapsedUs = (System.nanoTime() - firstNanoTime) / 1000L;
        if (elapsedUs <= 0L) {
            return 0L;
        }
        long contentUs = framesToUs(framesQueued, sampleRate);
        return (contentUs - elapsedUs) * 1000000L / elapsedUs;
    }

    /**
     * 创建并配置编码器（不 start）。重复调用是 no-op。
     *
     * @return true 表示 codec 已就绪
     */
    /**
     * 显式挑选 AAC-LC 编码器，绕开 {@code createEncoderByType()} 在部分 ROM 上的原生崩溃。
     *
     * <p>策略：枚举 {@link MediaCodecList#REGULAR_CODECS} 中支持 audio/mp4a-latm 的
     * ENCODER，优先名字里含 google/c2.android 的软件编码器（兼容性最好），
     * 其次任意可用编码器；最后才退回 {@code createEncoderByType()}。
     */
    private static MediaCodec createEncoderExplicit() throws java.io.IOException {
        String chosen = null;
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            for (MediaCodecInfo info : list.getCodecInfos()) {
                if (!info.isEncoder()) continue;
                boolean supports = false;
                for (String type : info.getSupportedTypes()) {
                    if (MIME_TYPE.equalsIgnoreCase(type)) { supports = true; break; }
                }
                if (!supports) continue;
                String name = info.getName();
                boolean software = name.contains("google") || name.contains("c2.android");
                if (chosen == null || (software && !(chosen.contains("google") || chosen.contains("c2.android")))) {
                    chosen = name;
                }
                Log.i(TAG, "AacAudioEncoder candidate: " + name + (software ? " (software)" : ""));
            }
            if (chosen != null) {
                Log.i(TAG, "AacAudioEncoder using explicit codec: " + chosen);
                return MediaCodec.createByCodecName(chosen);
            }
        } catch (Throwable t) {
            Log.w(TAG, "AacAudioEncoder: MediaCodecList probe failed: " + t);
        }
        Log.w(TAG, "AacAudioEncoder: no explicit codec found, falling back to createEncoderByType");
        return MediaCodec.createEncoderByType(MIME_TYPE);
    }

    public synchronized boolean configure() {
        if (released) {
            return false;
        }
        if (codec != null) {
            return true;
        }
        try {
            MediaFormat format = MediaFormat.createAudioFormat(MIME_TYPE, sampleRate, channels);
            format.setInteger(MediaFormat.KEY_AAC_PROFILE,
                    MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            format.setInteger(MediaFormat.KEY_SAMPLE_RATE, sampleRate);
            format.setInteger(MediaFormat.KEY_CHANNEL_COUNT, channels);
            format.setInteger(MediaFormat.KEY_BIT_RATE, bitRate);
            // 给一个足够容纳一个 chunk 的输入尺寸；部分实现会按它分配输入 buffer。
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, chunkBytes * 2);

            // Do NOT use MediaCodec.createEncoderByType(): on several vendor ROMs
            // (observed on Xiaomi HyperOS / Android 13, thyme) the platform-side codec
            // resolution dereferences a null component and the process dies with
            // SIGSEGV inside android::MediaCodec::CreateByType - the crash address is
            // identical to the one that kills the system speech app, so it is a ROM bug,
            // not something Java can catch.
            // Picking the encoder explicitly from MediaCodecList avoids that path and also
            // makes the choice deterministic (prefer the software OMX/C2 AAC-LC encoder).
            MediaCodec c = createEncoderExplicit();
            c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec = c;
            Log.i(TAG, "AacAudioEncoder configured: rate=" + sampleRate + " ch=" + channels
                    + " bitrate=" + bitRate + " chunkFrames=" + (chunkBytes / frameSize));
            return true;
        } catch (MediaCodec.CodecException e) {
            fail(e);
        } catch (IllegalStateException e) {
            fail(e);
        } catch (IllegalArgumentException e) {
            fail(e);
        } catch (java.io.IOException e) {
            // MediaCodec.createEncoderByType() 声明抛 IOException（找不到/无法实例化编码器）
            fail(e);
        }
        return false;
    }

    /**
     * configure() + codec.start()。重复调用是 no-op。
     *
     * @return true 表示已经处于可喂数据状态
     */
    public synchronized boolean start() {
        if (!configure()) {
            return false;
        }
        if (started) {
            return true;
        }
        try {
            codec.start();
            started = true;
            Log.i(TAG, "AacAudioEncoder started");
            return true;
        } catch (MediaCodec.CodecException e) {
            fail(e);
        } catch (IllegalStateException e) {
            fail(e);
        }
        return false;
    }

    /**
     * 喂入 16-bit signed little-endian、交错、channel 数与构造参数一致的 PCM。
     *
     * <p>可能只消费一部分：调用者必须看返回值，剩下的字节稍后重试。
     * 返回值 = 本次真正接受的字节数（一定是 frameSize 的整数倍吗？不一定——末尾零头
     * 也会被接收进暂存区，提交时再按 frameSize 对齐，所以返回值就是 byte 数）。
     *
     * @return 已接受的字节数，0 表示编码器暂时吃不下（输入 buffer 满 / 已失败 / 已 release）
     */
    public synchronized int queuePcm(byte[] pcm, int off, int len) {
        if (pcm == null || len <= 0 || off < 0 || off + len > pcm.length) {
            return 0;
        }
        if (!started || failed || released || eosQueued) {
            return 0;
        }
        int consumed = 0;
        try {
            while (consumed < len) {
                int room = stage.length - stageLen;
                if (room <= 0) {
                    // 暂存区满：先把一个 chunk 推给编码器，拿不到输入 buffer 就退出让调用者重试
                    if (!submitFromStage(stageLen)) {
                        drainOutput(false);
                        if (!submitFromStage(stageLen)) {
                            break;
                        }
                    }
                    continue;
                }
                int n = Math.min(room, len - consumed);
                System.arraycopy(pcm, off + consumed, stage, stageLen, n);
                stageLen += n;
                consumed += n;

                while (stageLen >= chunkBytes) {
                    int submitBytes = (stageLen / frameSize) * frameSize;
                    if (!submitFromStage(submitBytes)) {
                        drainOutput(false);
                        if (!submitFromStage(submitBytes)) {
                            break; // 保留在 stage，下次再推
                        }
                    }
                }
            }
        } catch (MediaCodec.CodecException e) {
            fail(e);
        } catch (IllegalStateException e) {
            fail(e);
        }
        return consumed;
    }

    /**
     * 直接喂一个 ByteBuffer 的 PCM（16-bit LE 交错），frames 是 PCM 帧数。
     *
     * @return 实际接受的帧数
     */
    public synchronized int queuePcm(ByteBuffer pcm, int frames) {
        if (pcm == null || frames <= 0) {
            return 0;
        }
        int bytes = frames * frameSize;
        if (pcm.remaining() < bytes) {
            bytes = (pcm.remaining() / frameSize) * frameSize;
        }
        if (bytes <= 0) {
            return 0;
        }
        byte[] tmp = new byte[bytes];
        pcm.get(tmp, 0, bytes);
        int accepted = queuePcm(tmp, 0, bytes);
        return accepted / frameSize;
    }

    /**
     * 非阻塞地把当前能拿到的输出全部回调出去。queuePcm 内部已经在做，
     * 外部一般不需要单独调用。
     */
    public synchronized void drain() {
        if (!started || released || codec == null) {
            return;
        }
        try {
            drainOutput(false);
        } catch (MediaCodec.CodecException e) {
            fail(e);
        } catch (IllegalStateException e) {
            fail(e);
        }
    }

    /**
     * 收尾：把暂存区剩下的 PCM 冲进编码器 → queue 一个空的 EOS 输入 buffer →
     * drain 到输出 EOS。返回时所有样本都已经通过 onSampleData 回调出去。
     *
     * <p>本方法不 release 编码器，调用者拿到 EOS 之后再 {@link #release()}。
     *
     * @return true 表示走到 EOS 且最后一个样本已回调
     */
    public synchronized boolean finish() {
        if (released || failed) {
            return false;
        }
        if (!started) {
            return true;
        }
        try {
            boolean flushed = flushPartial();
            if (!flushed) {
                Log.w(TAG, "AacAudioEncoder: partial flush incomplete, " + stageLen + " bytes dropped");
            }
            if (framesQueued <= 0 && encodedSampleCount <= 0) {
                Log.w(TAG, "AacAudioEncoder: finish() with no PCM data");
            }
            queueEndOfStream();
            long deadline = System.nanoTime() + EOS_DRAIN_TIMEOUT_NS;
            while (!eosDrained && System.nanoTime() < deadline) {
                drainOutput(true);
                if (!eosDrained) {
                    try {
                        Thread.sleep(2L);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            if (!eosDrained) {
                Log.w(TAG, "AacAudioEncoder: EOS not observed within "
                        + (EOS_DRAIN_TIMEOUT_NS / 1000000L) + "ms, giving up");
            }
            return eosDrained;
        } catch (MediaCodec.CodecException e) {
            fail(e);
        } catch (IllegalStateException e) {
            fail(e);
        }
        return false;
    }

    /**
     * 停止并释放编码器。幂等：重复调用无副作用。
     * 若想保证音频不丢尾，先 {@link #finish()}，再调用本方法。
     */
    public synchronized void release() {
        if (released) {
            return;
        }
        released = true;
        started = false;
        MediaCodec c = codec;
        codec = null;
        if (c != null) {
            try {
                c.stop();
            } catch (IllegalStateException e) {
                Log.w(TAG, "AacAudioEncoder: codec.stop() ignored: " + e);
            } catch (RuntimeException e) {
                // MediaCodec.CodecException 是 RuntimeException，不能与 IllegalStateException 并列
                Log.w(TAG, "AacAudioEncoder: codec.stop() codec error: " + e);
            }
            try {
                c.release();
            } catch (IllegalStateException e) {
                Log.w(TAG, "AacAudioEncoder: codec.release() ignored: " + e);
            } catch (RuntimeException e) {
                Log.w(TAG, "AacAudioEncoder: codec.release() failed: " + e);
            }
        }
        stageLen = 0;
        Log.i(TAG, "AacAudioEncoder released (frames=" + framesQueued
                + ", aacSamples=" + encodedSampleCount + ")");
    }

    // ---------------------------------------------------------------- internals

    /** 尽量把暂存区里已经成整帧的数据提交给编码器。 */
    private boolean flushPartial() {
        boolean ok = true;
        for (int i = 0; i < DRAIN_GUARD; i++) {
            int alignLen = (stageLen / frameSize) * frameSize;
            if (alignLen < frameSize) {
                break;
            }
            int n = Math.min(alignLen, chunkBytes);
            if (!submitFromStage(n)) {
                drainOutput(false);
                if (!submitFromStage(n)) {
                    ok = false;
                    break;
                }
            }
        }
        stageLen = 0; // 剩下不足一帧的零头直接丢弃（< 8 byte，可忽略）
        return ok;
    }

    private void queueEndOfStream() {
        for (int attempt = 0; attempt < 50 && !eosQueued; attempt++) {
            int index = codec.dequeueInputBuffer(INPUT_TIMEOUT_US);
            if (index >= 0) {
                ByteBuffer in = codec.getInputBuffer(index);
                if (in != null) {
                    in.clear();
                }
                long ptsUs = framesToUs(framesQueued, sampleRate);
                codec.queueInputBuffer(index, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                eosQueued = true;
                Log.i(TAG, "AacAudioEncoder: EOS queued at ptsUs=" + ptsUs);
                return;
            }
            drainOutput(false);
        }
        if (!eosQueued) {
            Log.w(TAG, "AacAudioEncoder: could not queue EOS input buffer");
        }
    }

    private boolean submitFromStage(int wantBytes) {
        if (codec == null || wantBytes <= 0) {
            return false;
        }
        int index = codec.dequeueInputBuffer(INPUT_TIMEOUT_US);
        if (index < 0) {
            return false;
        }
        ByteBuffer in = codec.getInputBuffer(index);
        if (in == null) {
            Log.e(TAG, "AacAudioEncoder: getInputBuffer(" + index + ") returned null");
            codec.queueInputBuffer(index, 0, 0, 0L, 0); // 归还，避免 buffer 泄漏
            return false;
        }
        int n = Math.min(wantBytes, in.capacity());
        n = (n / frameSize) * frameSize;
        if (n <= 0) {
            codec.queueInputBuffer(index, 0, 0, 0L, 0);
            return false;
        }
        long ptsUs = framesToUs(framesQueued, sampleRate);
        try {
            in.clear();
            in.put(stage, 0, n);
        } catch (RuntimeException e) {
            Log.e(TAG, "AacAudioEncoder: fill input buffer failed: " + e);
            return false;
        }
        codec.queueInputBuffer(index, 0, n, ptsUs, 0);
        if (firstNanoTime == 0L) {
            firstNanoTime = System.nanoTime();
        }
        framesQueued += (n / frameSize);
        System.arraycopy(stage, n, stage, 0, stageLen - n);
        stageLen -= n;
        return true;
    }

    private void drainOutput(boolean allowBlocking) {
        if (codec == null) {
            return;
        }
        for (int guard = 0; guard < DRAIN_GUARD; guard++) {
            final long timeoutUs = (allowBlocking && !eosDrained) ? INPUT_TIMEOUT_US : 0L;
            int index = codec.dequeueOutputBuffer(bufferInfo, timeoutUs);
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                return;
            }
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                outputFormat = codec.getOutputFormat();
                Log.i(TAG, "AacAudioEncoder: output format changed: " + outputFormat);
                if (listener != null) {
                    listener.onFormatChanged(outputFormat);
                }
                continue;
            }
            if (index < 0) {
                // INFO_OUTPUT_BUFFERS_CHANGED（API 21+ 已不会出现），继续取
                continue;
            }
            ByteBuffer out = codec.getOutputBuffer(index);
            try {
                if (out != null && bufferInfo.size > 0) {
                    if ((bufferInfo.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                        // AAC 的 csd 已经通过 MediaFormat 的 csd-0 传给 Muxer，这里丢弃
                        Log.i(TAG, "AacAudioEncoder: dropping " + bufferInfo.size
                                + " bytes of CSD (carried by MediaFormat)");
                    } else {
                        out.position(bufferInfo.offset);
                        out.limit(bufferInfo.offset + bufferInfo.size);
                        lastPtsUs = bufferInfo.presentationTimeUs;
                        encodedSampleCount++;
                        if (listener != null) {
                            listener.onSampleData(out, bufferInfo);
                        }
                    }
                }
                if ((bufferInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    eosDrained = true;
                }
            } finally {
                try {
                    codec.releaseOutputBuffer(index, false);
                } catch (IllegalStateException e) {
                    Log.w(TAG, "AacAudioEncoder: releaseOutputBuffer ignored: " + e);
                }
            }
            if (eosDrained) {
                return;
            }
        }
    }

    private void fail(Throwable t) {
        if (failed) {
            return;
        }
        failed = true;
        error = t;
        Log.e(TAG, "AacAudioEncoder failed: " + t, t);
        if (listener != null && !errorNotified) {
            errorNotified = true;
            try {
                listener.onError(t);
            } catch (RuntimeException e) {
                Log.e(TAG, "AacAudioEncoder: listener.onError threw: " + e, e);
            }
        }
        // 状态已置 failed，交给上层调用 release()；这里不动 codec，避免在回调栈里 release。
    }
}
