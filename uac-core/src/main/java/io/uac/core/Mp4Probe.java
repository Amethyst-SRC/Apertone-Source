package io.uac.core;

import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Locale;

/**
 * MP4 轨道探针：只用 {@link MediaExtractor} 读取容器层信息，不解码。
 *
 * <p>用途：
 * <ul>
 *   <li>{@link #describe(File)} —— 打印每条轨的 mime、durationUs、样本数、首/末样本 PTS，
 *       视频附加 width/height/rotation，音频附加 sampleRate/channelCount，以及整体时长；
 *       用于日志排查与合并后的验收。</li>
 *   <li>{@link #firstVideoPtsUs(File)} —— 只读视频轨第一帧的 PTS，分离器/录音链路用它
 *       计算“音频相对视频首帧”的起始偏移。</li>
 * </ul>
 *
 * <p>时间基说明：MediaExtractor 的 {@code getSampleTime()} 与 MediaFormat 的
 * {@code KEY_DURATION} 都是微秒，本类不做任何换算，全部按微秒输出，避免音频
 * 1024/sampleRate 之类的帧长换算引入累计误差。
 *
 * <p>代价说明：统计样本数必须逐样本读取（MediaExtractor 没有 O(1) 的样本计数 API），
 * 因此 {@link #describe(File)} 对大文件是 O(文件大小) 的；只用于日志/验收，不要放进录制主循环。
 *
 * <p>容错：输入不存在、0 字节、无轨、轨道损坏时本类不抛异常，返回可读的诊断字符串，
 * {@link #firstVideoPtsUs(File)} 返回 -1。
 */
public final class Mp4Probe {

    /** 与 {@link Mp4TrackMerger} 共用日志 tag，方便 logcat 过滤。 */
    private static final String TAG = "Mp4TrackMerger";

    /** 单样本缓冲区初始大小；MediaRecorder H.264 单帧通常远小于此。 */
    private static final int INITIAL_BUFFER_SIZE = 512 * 1024;

    /** 单样本缓冲区上限：超过说明输入异常，报错而不是吃光内存。 */
    private static final int MAX_BUFFER_SIZE = 64 * 1024 * 1024;

    private Mp4Probe() {
    }

    /** 一段描述信息的容器：一条轨的静态属性 + 逐样本统计结果。 */
    static final class TrackInfo {
        int index;
        MediaFormat format;
        String mime;
        long durationUs;
        long samples;
        long firstPtsUs = -1L;
        long lastPtsUs = -1L;
        int width = -1;
        int height = -1;
        int sampleRate = -1;
        int channelCount = -1;
        int rotationDegrees = -1;

        boolean isVideo() {
            return mime != null && mime.startsWith("video/");
        }

        boolean isAudio() {
            return mime != null && mime.startsWith("audio/");
        }
    }

    /**
     * 生成人类可读的轨道摘要。永不返回 null；失败时返回 "describe failed: ..."。
     *
     * @param f 待探测的 MP4
     * @return 多行文本，适合直接 Log.i 或写验收报告
     */
    public static String describe(File f) {
        if (f == null) {
            return "describe failed: file == null";
        }
        if (!f.exists() || !f.isFile()) {
            return "describe failed: not a file: " + f;
        }
        MediaExtractor extractor = null;
        try {
            extractor = new MediaExtractor();
            extractor.setDataSource(f.getAbsolutePath());
            int trackCount = extractor.getTrackCount();

            StringBuilder sb = new StringBuilder(256);
            sb.append("file=").append(f.getAbsolutePath())
                    .append(" sizeBytes=").append(f.length())
                    .append(" tracks=").append(trackCount);

            TrackInfo[] infos = new TrackInfo[trackCount];
            long overallDurationUs = 0L;
            for (int i = 0; i < trackCount; i++) {
                infos[i] = readTrack(extractor, i);
                if (infos[i].durationUs > overallDurationUs) {
                    overallDurationUs = infos[i].durationUs;
                }
            }
            sb.append(" overallDurationUs=").append(overallDurationUs)
                    .append(" (").append(String.format(Locale.US, "%.3f", overallDurationUs / 1000000.0))
                    .append(" s)");

            for (int i = 0; i < trackCount; i++) {
                TrackInfo info = infos[i];
                sb.append('\n').append("  track[").append(info.index).append("]")
                        .append(" mime=").append(info.mime)
                        .append(" durationUs=").append(info.durationUs)
                        .append(" samples=").append(info.samples)
                        .append(" firstPtsUs=").append(info.firstPtsUs)
                        .append(" lastPtsUs=").append(info.lastPtsUs);
                if (info.isVideo()) {
                    sb.append(" width=").append(info.width)
                            .append(" height=").append(info.height);
                    if (info.rotationDegrees >= 0) {
                        sb.append(" rotation=").append(info.rotationDegrees);
                    }
                } else if (info.isAudio()) {
                    sb.append(" sampleRate=").append(info.sampleRate)
                            .append(" channelCount=").append(info.channelCount);
                }
            }
            return sb.toString();
        } catch (IOException e) {
            Log.w(TAG, "describe failed: " + f, e);
            return "describe failed: " + f + " -> IOException: " + e.getMessage();
        } catch (RuntimeException e) {
            Log.w(TAG, "describe failed: " + f, e);
            return "describe failed: " + f + " -> " + e;
        } finally {
            if (extractor != null) {
                try {
                    extractor.release();
                } catch (RuntimeException ignored) {
                    // release 失败无可补救动作
                }
            }
        }
    }

    /**
     * 读取视频轨第一帧的 presentationTimeUs（微秒）。
     *
     * <p>只读一个样本，代价 O(1)。视频轨不存在、文件不可读、轨道为空时返回 -1。
     * 分离器用它和音频首帧 PTS 求差，得到 merge() 需要的 audioStartOffsetUs。
     *
     * @param f 含视频轨的 MP4
     * @return 第一帧 PTS（us），失败 -1
     */
    public static long firstVideoPtsUs(File f) {
        if (f == null || !f.exists() || !f.isFile()) {
            return -1L;
        }
        MediaExtractor extractor = null;
        try {
            extractor = new MediaExtractor();
            extractor.setDataSource(f.getAbsolutePath());
            int track = findTrack(extractor, "video/");
            if (track < 0) {
                Log.w(TAG, "firstVideoPtsUs: no video track in " + f);
                return -1L;
            }
            MediaFormat format = extractor.getTrackFormat(track);
            extractor.selectTrack(track);
            ByteBuffer buffer = newBuffer(format);
            while (true) {
                int size;
                try {
                    size = extractor.readSampleData(buffer, 0);
                } catch (IllegalArgumentException tooSmall) {
                    if (buffer.capacity() >= MAX_BUFFER_SIZE) {
                        Log.w(TAG, "firstVideoPtsUs: sample larger than " + MAX_BUFFER_SIZE + " in " + f);
                        return -1L;
                    }
                    buffer = ByteBuffer.allocateDirect(Math.min(buffer.capacity() * 2, MAX_BUFFER_SIZE));
                    continue;
                }
                if (size < 0) {
                    return -1L;
                }
                long pts = extractor.getSampleTime();
                return pts;
            }
        } catch (IOException e) {
            Log.w(TAG, "firstVideoPtsUs failed: " + f, e);
            return -1L;
        } catch (RuntimeException e) {
            Log.w(TAG, "firstVideoPtsUs failed: " + f, e);
            return -1L;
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

    /** 找第一条 mime 以 prefix 开头的轨道，找不到返回 -1。 */
    static int findTrack(MediaExtractor extractor, String mimePrefix) {
        int count = extractor.getTrackCount();
        for (int i = 0; i < count; i++) {
            MediaFormat format = extractor.getTrackFormat(i);
            String mime = format.getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith(mimePrefix)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * 统计一条轨：selectTrack → 逐样本 readSampleData → unselectTrack。
     *
     * <p>只为了拿样本数、首末 PTS 与格式字段，不保留样本内容，也不写任何东西。
     * 调用方负责 extractor 的 release；本方法只做 select/unselect 配对。
     */
    static TrackInfo readTrack(MediaExtractor extractor, int index) throws IOException {
        MediaFormat format = extractor.getTrackFormat(index);
        TrackInfo info = new TrackInfo();
        info.index = index;
        info.format = format;
        info.mime = format.getString(MediaFormat.KEY_MIME);
        info.durationUs = format.containsKey(MediaFormat.KEY_DURATION)
                ? format.getLong(MediaFormat.KEY_DURATION) : 0L;
        if (format.containsKey(MediaFormat.KEY_WIDTH)) {
            info.width = format.getInteger(MediaFormat.KEY_WIDTH);
        }
        if (format.containsKey(MediaFormat.KEY_HEIGHT)) {
            info.height = format.getInteger(MediaFormat.KEY_HEIGHT);
        }
        if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
            info.sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
        }
        if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
            info.channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
        }
        if (format.containsKey(MediaFormat.KEY_ROTATION)) {
            try {
                info.rotationDegrees = format.getInteger(MediaFormat.KEY_ROTATION);
            } catch (RuntimeException ignored) {
                info.rotationDegrees = -1;
            }
        }

        extractor.selectTrack(index);
        try {
            ByteBuffer buffer = newBuffer(format);
            long firstPts = -1L;
            long lastPts = -1L;
            long samples = 0L;
            while (true) {
                int size;
                try {
                    size = extractor.readSampleData(buffer, 0);
                } catch (IllegalArgumentException tooSmall) {
                    if (buffer.capacity() >= MAX_BUFFER_SIZE) {
                        throw new IOException("样本超过 " + MAX_BUFFER_SIZE
                                + " 字节，无法统计 track " + index);
                    }
                    buffer = ByteBuffer.allocateDirect(Math.min(buffer.capacity() * 2, MAX_BUFFER_SIZE));
                    continue;
                }
                if (size < 0) {
                    break;
                }
                long pts = extractor.getSampleTime();
                if (samples == 0L) {
                    firstPts = pts;
                }
                lastPts = pts;
                samples++;
                if (!extractor.advance()) {
                    break;
                }
            }
            info.samples = samples;
            info.firstPtsUs = firstPts;
            info.lastPtsUs = lastPts;
            if (info.durationUs <= 0L && lastPts > 0L) {
                // KEY_DURATION 缺失时退化为末样本 PTS（不含最后一帧时长，仅用于诊断）
                info.durationUs = lastPts;
            }
            return info;
        } finally {
            try {
                extractor.unselectTrack(index);
            } catch (RuntimeException ignored) {
                // ignore
            }
        }
    }

    /**
     * 按 codec 的 max-input-size 预分配样本缓冲区；缺失时用初始值。
     * 大文件逐样本复用同一块缓冲区，不会整文件读入内存。
     */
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
            // 缺少/非法 max-input-size 时退回默认值
        }
        if (size > MAX_BUFFER_SIZE) {
            size = MAX_BUFFER_SIZE;
        }
        return ByteBuffer.allocateDirect(size);
    }
}
