package io.uac.core;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * 纯视频 MP4 + 独立 AAC 音频 MP4 的“无转码”合并器（remux）。
 *
 * <h3>用途</h3>
 * <p>Open Camera 走 USB 音频设备录音时，视频链路（MediaRecorder）只写出视频轨，
 * 音频链路（AudioRecord + MediaCodec）另写一条独立的 AAC MP4。本类把两条轨重新
 * 封装进一个标准 MP4：不解码、不重采样、不缩放、不改帧率，只做容器层拼接。
 *
 * <h3>时间基处理</h3>
 * <ul>
 *   <li>两条输入轨都直接复用各自 {@link MediaExtractor#getSampleTime()} 给出的
 *       presentationTimeUs（微秒），不做时间基换算：MediaMuxer 的
 *       {@link MediaMuxer#writeSampleData(int, ByteBuffer, MediaCodec.BufferInfo)}
 *       只认微秒，MediaExtractor 给出的也是微秒；音频 1024/sampleRate 的帧长关系
 *       已经隐含在原文件的 PTS 里，重算时间基只会引入累计漂移。</li>
 *   <li>视频 PTS 原样保留（第一帧 PTS 记为 videoFirstUs，仅用于诊断/日志）。</li>
 *   <li>音频写到输出的 PTS = 原音频 PTS + appliedAudioOffsetUs。appliedAudioOffsetUs
 *       初始等于调用方传入的 {@code audioStartOffsetUs}；若“音频首帧 PTS + 偏移 &lt; 0”，
 *       则把整条音轨后移，取 appliedAudioOffsetUs = -音频首帧 PTS，保证不写出负 PTS。
 *       实际生效值写回 {@link Result#videoOffsetUs}，调整动作记入 {@link Result#warning}。</li>
 *   <li>音频偏移只平移，不改变样本间隔，因此不会破坏 AAC 帧时长或音画同步比例。</li>
 * </ul>
 *
 * <h3>失败回退</h3>
 * <ul>
 *   <li>先写 outMp4 同目录的 {@code <out>.partial} 临时文件；合并 + 输出校验都通过后才
 *       rename 成 outMp4。任何异常、校验结构性失败都会删掉临时文件，outMp4 保持原状。</li>
 *   <li>两个输入文件全程只读，不改动、不截断；失败时调用方可换偏移重试，
 *       或退回“只有视频”的原始文件继续播。</li>
 *   <li>muxer / extractor 在 finally 里释放，muxer 的 stop() 只调用一次。</li>
 * </ul>
 *
 * <h3>大文件</h3>
 * <p>逐样本 readSampleData → writeSampleData，单块 direct buffer 复用，
 * 不把整个文件读入内存，可以处理 &gt;2GB 的 MP4。
 *
 * <p>线程模型：本类无状态，所有方法线程无关；不要对同一个 outMp4 并发调用 merge。
 */
public final class Mp4TrackMerger {

    private static final String TAG = "Mp4TrackMerger";

    /** 临时文件后缀：先写它，校验通过再 rename。 */
    private static final String PARTIAL_SUFFIX = ".partial";

    /** 单样本缓冲区初始大小；MediaRecorder H.264 单帧通常远小于此。 */
    private static final int INITIAL_BUFFER_SIZE = 512 * 1024;

    /** 单样本缓冲区上限：超过说明输入异常，报错而不是吃光内存。 */
    private static final int MAX_BUFFER_SIZE = 64 * 1024 * 1024;

    private Mp4TrackMerger() {
    }

    /** 合并结果。字段全部为 public，集成方直接读。 */
    public static class Result {
        /** 输入可读、两条轨都写出、输出文件结构校验通过时为 true。 */
        public boolean success;
        /** 输出 MP4 的时长（us）；优先取容器 KEY_DURATION，缺失时按末样本 PTS 估算。 */
        public long durationUs;
        /** 实际写入的视频样本数。 */
        public long videoSamples;
        /** 实际写入的音频样本数。 */
        public long audioSamples;
        /**
         * 音轨相对视频第一帧“实际生效”的起始偏移（us，诊断用）。
         * 正常等于调用方传入的 audioStartOffsetUs；当负偏移会被钳到 0 时，
         * 这里给出钳位后的值（即 -音频首帧 PTS）。
         */
        public long videoOffsetUs;
        /** 失败原因；success=false 时非空，success=true 时可能带“样本数不一致”说明。 */
        public String error;
        /** 非致命问题（例如输出样本数与输入不一致但文件仍可播放）。 */
        public String warning;

        @Override
        public String toString() {
            return "Result{success=" + success
                    + ", durationUs=" + durationUs
                    + ", videoSamples=" + videoSamples
                    + ", audioSamples=" + audioSamples
                    + ", videoOffsetUs=" + videoOffsetUs
                    + ", error=" + error
                    + ", warning=" + warning + '}';
        }
    }

    /**
     * 把 videoOnlyMp4 的视频轨 + audioOnlyMp4 的音频轨写成 outMp4。
     *
     * <p>输入轨选择规则：各取第一条 mime 分别以 "video/"、"audio/" 开头的轨道；
     * 多余轨（例如音频文件里带了封面视频轨、或视频文件里已经有静音音轨）忽略。
     *
     * @param videoOnlyMp4      纯视频 MP4（必须含 video/ 轨，非空文件）
     * @param audioOnlyMp4      纯音频 MP4（必须含 audio/ 轨，非空文件）
     * @param outMp4            输出文件，已存在会被覆盖
     * @param audioStartOffsetUs 音频相对视频第一条样本的偏移（us，可为负）。
     *                           0 表示两文件首帧对齐；负值表示音频应提前。
     * @return 合并结果；不抛异常，失败信息在 {@link Result#error}
     */
    public static Result merge(File videoOnlyMp4, File audioOnlyMp4, File outMp4,
                               long audioStartOffsetUs) {
        Result result = new Result();
        MediaExtractor videoExtractor = null;
        MediaExtractor audioExtractor = null;
        MediaMuxer muxer = null;
        File tmp = null;
        boolean muxerStarted = false;
        try {
            String invalid = validateInputs(videoOnlyMp4, audioOnlyMp4, outMp4);
            if (invalid != null) {
                result.error = invalid;
                Log.e(TAG, invalid);
                return result;
            }

            // ---- 打开视频输入 ----
            videoExtractor = new MediaExtractor();
            videoExtractor.setDataSource(videoOnlyMp4.getAbsolutePath());
            int videoTrack = Mp4Probe.findTrack(videoExtractor, "video/");
            if (videoTrack < 0) {
                result.error = "视频输入中没有 video/ 轨道: " + videoOnlyMp4;
                Log.e(TAG, result.error);
                return result;
            }
            MediaFormat videoFormat = videoExtractor.getTrackFormat(videoTrack);
            videoExtractor.selectTrack(videoTrack);

            // ---- 打开音频输入 ----
            audioExtractor = new MediaExtractor();
            audioExtractor.setDataSource(audioOnlyMp4.getAbsolutePath());
            int audioTrack = Mp4Probe.findTrack(audioExtractor, "audio/");
            if (audioTrack < 0) {
                result.error = "音频输入中没有 audio/ 轨道: " + audioOnlyMp4;
                Log.e(TAG, result.error);
                return result;
            }
            MediaFormat audioFormat = audioExtractor.getTrackFormat(audioTrack);
            audioExtractor.selectTrack(audioTrack);

            Log.i(TAG, "merge start: video=" + videoOnlyMp4 + " (" + videoFormat.getString(MediaFormat.KEY_MIME)
                    + "), audio=" + audioOnlyMp4 + " (" + audioFormat.getString(MediaFormat.KEY_MIME)
                    + "), audioStartOffsetUs=" + audioStartOffsetUs);

            // ---- 准备输出 ----
            File parent = outMp4.getAbsoluteFile().getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                result.error = "无法创建输出目录: " + parent;
                Log.e(TAG, result.error);
                return result;
            }
            tmp = new File(outMp4.getAbsolutePath() + PARTIAL_SUFFIX);
            if (tmp.exists() && !tmp.delete()) {
                result.error = "无法删除残留临时文件: " + tmp;
                Log.e(TAG, result.error);
                return result;
            }

            muxer = new MediaMuxer(tmp.getAbsolutePath(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int videoOutTrack;
            int audioOutTrack;
            try {
                videoOutTrack = muxer.addTrack(videoFormat);
                audioOutTrack = muxer.addTrack(audioFormat);
            } catch (RuntimeException e) {
                // 常见原因：输入格式缺少 csd-0/csd-1，或 mime 不被 MP4 muxer 支持
                result.error = "addTrack 失败（输入轨道格式不完整或不受支持）: " + e;
                Log.e(TAG, result.error, e);
                return result;
            }
            applyRotationHint(muxer, videoFormat);
            muxer.start();
            muxerStarted = true;

            // ---- 复制视频轨：PTS 原样保留 ----
            TrackStats videoStats = copyTrack(videoExtractor, videoFormat, muxer,
                    videoOutTrack, 0L, false, result);
            if (videoStats.samples <= 0L) {
                result.error = "视频轨样本数为 0: " + videoOnlyMp4;
                Log.e(TAG, result.error);
                return result;
            }

            // ---- 复制音频轨：PTS + 偏移，负 PTS 由整轨后移消除 ----
            TrackStats audioStats = copyTrack(audioExtractor, audioFormat, muxer,
                    audioOutTrack, audioStartOffsetUs, true, result);
            if (audioStats.samples <= 0L) {
                result.error = "音频轨样本数为 0: " + audioOnlyMp4;
                Log.e(TAG, result.error);
                return result;
            }

            result.videoSamples = videoStats.samples;
            result.audioSamples = audioStats.samples;
            result.videoOffsetUs = audioStats.appliedOffsetUs;
            Log.i(TAG, "copied video firstPtsUs=" + videoStats.firstPtsUs
                    + " lastPtsUs=" + videoStats.lastPtsUs
                    + " samples=" + videoStats.samples
                    + " | audio firstPtsUs=" + audioStats.firstPtsUs
                    + " lastPtsUs=" + audioStats.lastPtsUs
                    + " samples=" + audioStats.samples
                    + " appliedOffsetUs=" + audioStats.appliedOffsetUs);

            // ---- 收尾 muxer ----
            stopMuxer(muxer, true);
            muxerStarted = false;
            muxer.release();
            muxer = null;

            // ---- 输出校验：重新打开临时文件 ----
            OutputCheck check = verifyOutput(tmp, videoStats.samples, audioStats.samples,
                    videoFormat.getString(MediaFormat.KEY_MIME),
                    audioFormat.getString(MediaFormat.KEY_MIME));
            if (!check.structuralOk) {
                result.error = "输出校验失败: " + check.summary;
                Log.e(TAG, result.error);
                return result;
            }
            result.durationUs = check.durationUs > 0L
                    ? check.durationUs
                    : estimateDurationUs(videoStats, audioStats, videoFormat);
            if (!check.countsMatch) {
                result.error = "样本数校验不一致: " + check.summary;
                result.warning = appendWarning(result.warning,
                        "输出样本数与输入不一致（已保留文件，可能损失末尾数帧/数个音频包）");
                Log.w(TAG, result.error);
            }

            // ---- 原子替换 ----
            if (outMp4.exists() && !outMp4.delete()) {
                result.error = "无法覆盖已存在的输出文件: " + outMp4;
                Log.e(TAG, result.error);
                return result;
            }
            if (!tmp.renameTo(outMp4)) {
                result.error = "临时文件重命名失败: " + tmp + " -> " + outMp4;
                Log.e(TAG, result.error);
                return result;
            }
            tmp = null;

            result.success = true;
            Log.i(TAG, "merge ok: " + outMp4 + " durationUs=" + result.durationUs
                    + " videoSamples=" + result.videoSamples
                    + " audioSamples=" + result.audioSamples
                    + " appliedAudioOffsetUs=" + result.videoOffsetUs);
            return result;
        } catch (IOException e) {
            result.success = false;
            result.error = "merge IOException: " + e;
            Log.e(TAG, "merge failed", e);
        } catch (RuntimeException e) {
            result.success = false;
            result.error = "merge RuntimeException: " + e;
            Log.e(TAG, "merge failed", e);
        } finally {
            if (muxerStarted && muxer != null) {
                // 异常路径：stop 失败只记日志，不覆盖已有 error
                try {
                    stopMuxer(muxer, false);
                } catch (IOException e) {
                    Log.w(TAG, "muxer.stop failed during cleanup", e);
                }
            }
            if (muxer != null) {
                try {
                    muxer.release();
                } catch (RuntimeException e) {
                    Log.w(TAG, "muxer.release failed", e);
                }
            }
            if (videoExtractor != null) {
                try {
                    videoExtractor.release();
                } catch (RuntimeException ignored) {
                    // ignore
                }
            }
            if (audioExtractor != null) {
                try {
                    audioExtractor.release();
                } catch (RuntimeException ignored) {
                    // ignore
                }
            }
            if (!result.success && tmp != null) {
                // 失败回退：删掉半成品，outMp4 保持原状
                if (tmp.exists() && !tmp.delete()) {
                    Log.w(TAG, "无法删除临时文件: " + tmp);
                }
            }
        }
        return result;
    }

    /** 一条轨的复制统计。 */
    private static final class TrackStats {
        long samples;
        long firstPtsUs = -1L;
        long lastPtsUs = -1L;
        /** 实际加到每个音频 PTS 上的偏移；视频恒为 0。 */
        long appliedOffsetUs;
    }

    /**
     * 把 extractor 当前选中的轨道逐样本写入 muxer。
     *
     * @param requestedOffsetUs 期望的 PTS 偏移（音频用，视频传 0）
     * @param shiftIfNegative   为 true 时，若首帧 PTS + 偏移 &lt; 0，则整轨后移以消除负 PTS
     */
    private static TrackStats copyTrack(MediaExtractor extractor, MediaFormat format,
                                        MediaMuxer muxer, int outTrack, long requestedOffsetUs,
                                        boolean shiftIfNegative, Result result) throws IOException {
        TrackStats stats = new TrackStats();
        stats.appliedOffsetUs = requestedOffsetUs;

        ByteBuffer buffer = newBuffer(format);
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        boolean first = true;
        while (true) {
            int size;
            // 上一轮为 writeSampleData 收窄过 limit，这里恢复容量，避免读取被 limit 影响
            buffer.clear();
            try {
                size = extractor.readSampleData(buffer, 0);
            } catch (IllegalArgumentException tooSmall) {
                if (buffer.capacity() >= MAX_BUFFER_SIZE) {
                    throw new IOException("单样本超过 " + MAX_BUFFER_SIZE + " 字节，拒绝继续");
                }
                // 输入异常（超大关键帧）：扩大缓冲后重试同一个样本
                buffer = ByteBuffer.allocateDirect(Math.min(buffer.capacity() * 2, MAX_BUFFER_SIZE));
                continue;
            }
            if (size < 0) {
                break;
            }

            long pts = extractor.getSampleTime();
            if (first) {
                stats.firstPtsUs = pts;
                if (shiftIfNegative && pts + stats.appliedOffsetUs < 0L) {
                    long adjusted = -pts;
                    result.warning = appendWarning(result.warning,
                            "负 PTS 被钳位：请求偏移 " + requestedOffsetUs
                                    + "us，实际使用 " + adjusted + "us（音频整体后移）");
                    stats.appliedOffsetUs = adjusted;
                }
                if (pts != 0L) {
                    result.warning = appendWarning(result.warning,
                            "输入轨道首帧 PTS=" + pts + "us≠0（已按原值平移，未归一化）");
                }
                first = false;
            }

            long outPts = pts + stats.appliedOffsetUs;
            if (outPts < 0L) {
                // 防御：理论上首帧钳位后不会走到这里
                outPts = 0L;
            }

            buffer.position(0);
            buffer.limit(size);
            info.set(0, size, outPts, extractor.getSampleFlags());
            muxer.writeSampleData(outTrack, buffer, info);

            stats.samples++;
            stats.lastPtsUs = pts;
            if (!extractor.advance()) {
                break;
            }
        }
        return stats;
    }

    /** 输出文件的结构化校验结果。 */
    private static final class OutputCheck {
        boolean structuralOk;
        boolean countsMatch;
        long durationUs;
        String summary;
    }

    /**
     * 重新用 MediaExtractor 打开输出文件，确认：
     * <ol>
     *   <li>至少 2 条轨，且恰好各有一条 video/ 与 audio/；</li>
     *   <li>两条轨的 mime 与输入完全一致（例如输入 video/avc 输出也必须是 video/avc）；</li>
     *   <li>每轨样本数与输入一致（不一致不算结构性失败，但会带 warning）。</li>
     * </ol>
     */
    private static OutputCheck verifyOutput(File out, long expectedVideoSamples,
                                            long expectedAudioSamples,
                                            String expectedVideoMime, String expectedAudioMime) {
        OutputCheck check = new OutputCheck();
        MediaExtractor extractor = null;
        try {
            extractor = new MediaExtractor();
            extractor.setDataSource(out.getAbsolutePath());
            int trackCount = extractor.getTrackCount();
            StringBuilder sb = new StringBuilder(160);
            sb.append("tracks=").append(trackCount);

            Mp4Probe.TrackInfo videoInfo = null;
            Mp4Probe.TrackInfo audioInfo = null;
            int videoTracks = 0;
            int audioTracks = 0;
            long durationUs = 0L;
            for (int i = 0; i < trackCount; i++) {
                Mp4Probe.TrackInfo info = Mp4Probe.readTrack(extractor, i);
                if (info.durationUs > durationUs) {
                    durationUs = info.durationUs;
                }
                if (info.isVideo()) {
                    videoTracks++;
                    if (videoInfo == null) {
                        videoInfo = info;
                    }
                } else if (info.isAudio()) {
                    audioTracks++;
                    if (audioInfo == null) {
                        audioInfo = info;
                    }
                }
            }
            check.durationUs = durationUs;
            if (trackCount < 2 || videoTracks < 1 || audioTracks < 1) {
                check.structuralOk = false;
                check.summary = sb.append(" 缺少 video/audio 轨")
                        .append(" videoTracks=").append(videoTracks)
                        .append(" audioTracks=").append(audioTracks).toString();
                return check;
            }
            // mime 必须与输入一致：写错轨（例如把音频格式挂到视频轨）会导致播放器只出声或只出画
            String outVideoMime = videoInfo != null ? videoInfo.mime : null;
            String outAudioMime = audioInfo != null ? audioInfo.mime : null;
            sb.append(" videoMime=").append(outVideoMime)
                    .append(" audioMime=").append(outAudioMime);
            if (expectedVideoMime != null && !expectedVideoMime.equals(outVideoMime)) {
                check.structuralOk = false;
                check.summary = sb.append(" 视频 mime 不匹配(expect ")
                        .append(expectedVideoMime).append(')').toString();
                return check;
            }
            if (expectedAudioMime != null && !expectedAudioMime.equals(outAudioMime)) {
                check.structuralOk = false;
                check.summary = sb.append(" 音频 mime 不匹配(expect ")
                        .append(expectedAudioMime).append(')').toString();
                return check;
            }
            if (videoTracks > 1 || audioTracks > 1) {
                // 多轨不是致命问题，但说明输入选择重复了，记入摘要
                sb.append(" 多余轨道 videoTracks=").append(videoTracks)
                        .append(" audioTracks=").append(audioTracks);
            }
            check.structuralOk = true;

            long vCount = videoInfo != null ? videoInfo.samples : 0L;
            long aCount = audioInfo != null ? audioInfo.samples : 0L;
            sb.append(" videoSamples=").append(vCount)
                    .append("(expect ").append(expectedVideoSamples).append(')')
                    .append(" audioSamples=").append(aCount)
                    .append("(expect ").append(expectedAudioSamples).append(')');
            check.countsMatch = vCount == expectedVideoSamples && aCount == expectedAudioSamples;
            check.summary = sb.toString();
            return check;
        } catch (IOException e) {
            check.structuralOk = false;
            check.summary = "无法重新打开输出: " + e;
            return check;
        } catch (RuntimeException e) {
            check.structuralOk = false;
            check.summary = "输出解析异常: " + e;
            return check;
        } finally {
            if (extractor != null) {
                try {
                    extractor.release();
                } catch (RuntimeException ignored) {
                    // ignore
                }
            }
        }
    }

    /** 容器时长缺失时按“末样本 PTS + 估计的一帧时长”估算，只用于 Result.durationUs。 */
    private static long estimateDurationUs(TrackStats video, TrackStats audio,
                                           MediaFormat audioFormat) {
        long videoFrameUs = video.samples > 1L
                ? Math.max(1L, (video.lastPtsUs - video.firstPtsUs) / (video.samples - 1L))
                : 33000L;
        long audioFrameUs;
        try {
            int sampleRate = audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            audioFrameUs = sampleRate > 0 ? (1024L * 1000000L) / sampleRate : 23220L;
        } catch (RuntimeException e) {
            audioFrameUs = 23220L;
        }
        long videoEnd = video.lastPtsUs + videoFrameUs;
        long audioEnd = audio.lastPtsUs + audio.appliedOffsetUs + audioFrameUs;
        return Math.max(videoEnd, audioEnd);
    }

    /** 把视频轨的旋转角写进容器（MediaMuxer.setOrientationHint，API 18）。 */
    private static void applyRotationHint(MediaMuxer muxer, MediaFormat videoFormat) {
        try {
            if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                int degrees = videoFormat.getInteger(MediaFormat.KEY_ROTATION);
                if (degrees != 0) {
                    muxer.setOrientationHint(degrees);
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "applyRotationHint failed, ignore", e);
        }
    }

    /** 调用方参数自检；返回 null 表示通过。 */
    private static String validateInputs(File videoOnlyMp4, File audioOnlyMp4, File outMp4) {
        if (videoOnlyMp4 == null || audioOnlyMp4 == null || outMp4 == null) {
            return "参数为 null（video=" + videoOnlyMp4 + ", audio=" + audioOnlyMp4
                    + ", out=" + outMp4 + "）";
        }
        if (!videoOnlyMp4.isFile() || videoOnlyMp4.length() <= 0L) {
            return "视频输入不存在或为 0 字节: " + videoOnlyMp4;
        }
        if (!audioOnlyMp4.isFile() || audioOnlyMp4.length() <= 0L) {
            return "音频输入不存在或为 0 字节: " + audioOnlyMp4;
        }
        if (outMp4.exists() && !outMp4.isFile()) {
            return "输出路径不是普通文件: " + outMp4;
        }
        String outPath = outMp4.getAbsolutePath();
        if (outPath.equals(videoOnlyMp4.getAbsolutePath())
                || outPath.equals(audioOnlyMp4.getAbsolutePath())) {
            return "输出不能覆盖输入文件: " + outMp4;
        }
        return null;
    }

    /** 停止 muxer；throwOnError=false 用于 finally 清理路径。 */
    private static void stopMuxer(MediaMuxer muxer, boolean throwOnError) throws IOException {
        try {
            muxer.stop();
        } catch (IllegalStateException e) {
            if (throwOnError) {
                throw new IOException("MediaMuxer.stop() 失败（可能没有写入任何样本）: " + e);
            }
            Log.w(TAG, "muxer.stop failed during cleanup", e);
        }
    }

    private static String appendWarning(String current, String extra) {
        if (current == null || current.isEmpty()) {
            return extra;
        }
        return current + "; " + extra;
    }

    /** 与 {@link Mp4Probe} 相同的缓冲策略：按 max-input-size 预分配，逐样本复用。 */
    private static ByteBuffer newBuffer(MediaFormat format) {
        int size = INITIAL_BUFFER_SIZE;
        try {
            if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                int maxInput = format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE);
                if (maxInput > size) {
                    size = maxInput;
                }
            }
        } catch (RuntimeException ignored) {
            // 退回默认值
        }
        if (size > MAX_BUFFER_SIZE) {
            size = MAX_BUFFER_SIZE;
        }
        return ByteBuffer.allocateDirect(size);
    }
}
