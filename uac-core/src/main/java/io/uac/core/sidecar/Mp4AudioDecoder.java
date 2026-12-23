package io.uac.core.sidecar;

import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.util.Log;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;

import io.uac.core.align.WavIo;

/**
 * 把 MP4 里的音轨解成单声道 16-bit PCM（AD-3 的"参考轨"来源）。
 *
 * <p>为什么需要它：AD-3 要"旁挂替换音轨"，就必须知道相机自己录的音轨长什么样 ——
 * 既用来做互相关对齐（参考轨），也用来确定输出的采样率与总时长。
 *
 * <h3>实现要点</h3>
 * <ul>
 *   <li>MediaExtractor 只选<b>第一条 audio/*</b> 轨，不猜 mime；MediaCodec 用
 *       {@code createDecoderByType(mime)} 走默认解码器（不按机型/编码器名分支）。</li>
 *   <li>输出格式可能延迟到 {@code INFO_OUTPUT_FORMAT_CHANGED} 才确定，所以采样率/声道数/
 *       pcm-encoding 都在拿到输出格式后刷新一次；支持 16-bit 与 float 两种输出。</li>
 *   <li>下混规则：所有声道求算术平均（相机音轨基本是单声道或立体声，等权平均足够）。</li>
 *   <li>不做重采样到设备采样率的额外假设，只在末尾用 {@link WavIo#resampleMono} 归到调用方要求的采样率。</li>
 *   <li>有硬上限：{@code maxSeconds}（可选）与 10 分钟墙钟保护，避免解码器异常时死循环。</li>
 * </ul>
 *
 * <p>注意：本类只在 Android 上可用（主机 JVM 上没有 android.media.*）。
 * align 包通过反射调用 {@code decodeMono(String,int)}，所以签名不要改。
 */
public final class Mp4AudioDecoder {

    private static final String TAG = "Mp4AudioDecoder";
    /** 单次解码墙钟上限（毫秒）：异常流不阻塞录像收尾。 */
    private static final long WALL_CLOCK_MS = 10L * 60L * 1000L;

    private Mp4AudioDecoder() {
    }

    /** 解码整条音轨，重采样到 targetRate 的单声道 16-bit。 */
    public static short[] decodeMono(String path, int targetRate) throws IOException {
        return decodeMono(path, targetRate, 0.0);
    }

    /**
     * @param targetRate 目标采样率（&lt;=0 表示保持解码器输出采样率）
     * @param maxSeconds 只解前 N 秒（&lt;=0 表示全部）
     */
    public static short[] decodeMono(String path, int targetRate, double maxSeconds)
            throws IOException {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        try {
            ex.setDataSource(path);
            int track = -1;
            MediaFormat fmt = null;
            int count = ex.getTrackCount();
            for (int i = 0; i < count; i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    track = i;
                    fmt = f;
                    break;
                }
            }
            if (track < 0 || fmt == null) {
                throw new IOException("MP4 里没有音轨: " + path);
            }
            ex.selectTrack(track);

            int srcRate = fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                    ? fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 0;
            int srcCh = fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                    ? fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 0;
            String mime = fmt.getString(MediaFormat.KEY_MIME);

            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(fmt, null, null, 0);
            codec.start();

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            Buf acc = new Buf(1 << 16);
            boolean inputDone = false;
            boolean outputDone = false;
            int outRate = srcRate > 0 ? srcRate : 48000;
            int outCh = srcCh > 0 ? srcCh : 1;
            int pcmEnc = AudioFormat.ENCODING_PCM_16BIT;
            long limitUs = maxSeconds > 0 ? (long) (maxSeconds * 1e6) : 0L;
            long deadline = System.currentTimeMillis() + WALL_CLOCK_MS;
            long guard = 0;

            while (!outputDone) {
                if (++guard > 40000000L) {
                    throw new IOException("解码循环疑似卡死（" + guard + " 次迭代）: " + path);
                }
                if ((guard & 0x3FF) == 0 && System.currentTimeMillis() > deadline) {
                    throw new IOException("解码超时: " + path);
                }
                if (!inputDone) {
                    int idx = codec.dequeueInputBuffer(10000);
                    if (idx >= 0) {
                        ByteBuffer ib = codec.getInputBuffer(idx);
                        int size = (ib == null) ? -1 : ex.readSampleData(ib, 0);
                        if (size < 0) {
                            codec.queueInputBuffer(idx, 0, 0, 0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(idx, 0, size, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }
                int oi = codec.dequeueOutputBuffer(info, 10000);
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = codec.getOutputFormat();
                    if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        outRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    }
                    if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        outCh = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    }
                    // KEY_PCM_ENCODING 是编译期内联的字符串常量，API 23 上取不到也不会崩
                    if (of.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        pcmEnc = of.getInteger(MediaFormat.KEY_PCM_ENCODING);
                    }
                    Log.i(TAG, "输出格式: rate=" + outRate + " ch=" + outCh + " enc=" + pcmEnc);
                } else if (oi >= 0) {
                    ByteBuffer ob = codec.getOutputBuffer(oi);
                    if (ob != null && info.size > 0) {
                        ob.position(info.offset);
                        ob.limit(info.offset + info.size);
                        downmix(ob, outCh, pcmEnc, acc);
                    }
                    codec.releaseOutputBuffer(oi, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true;
                    }
                    if (limitUs > 0 && info.presentationTimeUs > limitUs) {
                        outputDone = true;
                    }
                }
                // INFO_TRY_AGAIN_LATER：继续下一轮
            }

            short[] mono = acc.toArray();
            Log.i(TAG, "解码完成: " + mono.length + " 样本 @ " + outRate + "Hz ("
                    + (outRate > 0 ? (mono.length / (double) outRate) : 0) + " s) ← " + path);
            if (targetRate > 0 && targetRate != outRate) {
                mono = WavIo.resampleMono(mono, outRate, targetRate);
            }
            return mono;
        } catch (IOException e) {
            throw e;
        } catch (Throwable t) {
            // MediaCodec 的失败模式很多（IllegalStateException / 机型级 SEGV 之外的各种异常），
            // 统一包成 IOException，让调用方走"无参考音轨"降级路径。
            throw new IOException("解码相机音轨失败: " + path + " : " + t, t);
        } finally {
            if (codec != null) {
                try {
                    codec.stop();
                } catch (Throwable ignored) {
                    // 停止失败不影响已解出的数据
                }
                try {
                    codec.release();
                } catch (Throwable ignored) {
                    // 同上
                }
            }
            try {
                ex.release();
            } catch (Throwable ignored) {
                // 同上
            }
        }
    }

    /** 只读第一条音轨的采样率（诊断/日志用），失败返回 0。 */
    public static int probeSampleRate(String path) {
        MediaExtractor ex = new MediaExtractor();
        try {
            ex.setDataSource(path);
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    return f.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                            ? f.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 0;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "probeSampleRate 失败: " + t);
        } finally {
            try {
                ex.release();
            } catch (Throwable ignored) {
                // 忽略
            }
        }
        return 0;
    }

    private static void downmix(ByteBuffer ob, int ch, int pcmEnc, Buf out) {
        int c = ch <= 0 ? 1 : ch;
        ByteBuffer bb = ob.order(ByteOrder.nativeOrder());
        if (pcmEnc == AudioFormat.ENCODING_PCM_FLOAT) {
            FloatBuffer fb = bb.asFloatBuffer();
            int frames = fb.remaining() / c;
            for (int i = 0; i < frames; i++) {
                float s = 0f;
                for (int k = 0; k < c; k++) {
                    s += fb.get();
                }
                out.add(clamp(Math.round(s / c * 32767f)));
            }
        } else {
            ShortBuffer sb = bb.asShortBuffer();
            int frames = sb.remaining() / c;
            for (int i = 0; i < frames; i++) {
                int s = 0;
                for (int k = 0; k < c; k++) {
                    s += sb.get();
                }
                out.add(clamp(s / c));
            }
        }
    }

    private static int clamp(int v) {
        if (v > 32767) {
            return 32767;
        }
        if (v < -32768) {
            return -32768;
        }
        return v;
    }

    /** 可增长的 short 缓冲（解码前不知道总帧数）。 */
    private static final class Buf {
        private short[] a;
        private int n;

        Buf(int cap) {
            a = new short[Math.max(1024, cap)];
        }

        void add(int v) {
            if (n >= a.length) {
                short[] b = new short[a.length * 2];
                System.arraycopy(a, 0, b, 0, n);
                a = b;
            }
            a[n++] = (short) v;
        }

        short[] toArray() {
            short[] r = new short[n];
            System.arraycopy(a, 0, r, 0, n);
            return r;
        }
    }
}
