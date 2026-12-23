package com.miuicam.recorder.probe;

import android.app.Activity;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;

import java.io.File;

/**
 * 媒体栈可用性探针 —— 必须跑在独立进程（{@code :probe}）。
 *
 * <p>为什么独立进程：某些 ROM 上 {@code MediaCodec}/{@code MediaMuxer} 的原生崩溃是
 * SIGSEGV，Java 层 {@code catch(Throwable)} 接不住，会直接带走整个进程。放在
 * {@code :probe} 里崩掉，主进程还能读到结果并选择回退路径（与既有 UAC 链路的结论一致：
 * 这台机器上任何走 MediaCodec / MediaMuxer 的 Java 路径都不可用）。
 *
 * <p>探测项全部用公开 API，不查机型、不看厂商：
 * <ol>
 *   <li>{@code new MediaMuxer(...)} 能不能构造</li>
 *   <li>{@code MediaCodec.createEncoderByType("video/avc")} 能不能拿到底层组件</li>
 *   <li>{@code MediaRecorder} 的 H.264 MPEG_4 配置能不能 prepare</li>
 * </ol>
 * 任一项崩溃 → 该进程死掉 → 主进程据此判定"媒体栈不可用"。
 */
public class MediaProbeActivity extends Activity {

    private static final String TAG = "MCAM_PROBE";

    /** 结果写这里，主进程轮询读取（跨进程共享文件）。 */
    public static final String RESULT_FILE = "probe_result.txt";
    public static final String DONE_FILE = "probe_done.txt";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        StringBuilder sb = new StringBuilder();
        sb.append("sdk=").append(Build.VERSION.SDK_INT).append('\n');

        File dir = getFilesDir();
        File out = new File(dir, RESULT_FILE);
        File done = new File(dir, DONE_FILE);
        // 先清掉上次结果，避免主进程读到陈旧值
        //noinspection ResultOfMethodCallIgnored
        done.delete();

        // ---- 1. MediaMuxer 构造 ----
        MediaMuxer muxer = null;
        try {
            File f = new File(getCacheDir(), "probe_muxer.mp4");
            //noinspection ResultOfMethodCallIgnored
            f.delete();
            muxer = new MediaMuxer(f.getAbsolutePath(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            sb.append("muxerCtor=OK\n");
        } catch (Throwable t) {
            sb.append("muxerCtor=FAIL:").append(t).append('\n');
        } finally {
            if (muxer != null) {
                try {
                    muxer.release();
                } catch (Throwable ignored) {
                }
            }
        }

        // ---- 2. MediaCodec 编码器创建 ----
        try {
            MediaCodec c = MediaCodec.createEncoderByType("video/avc");
            sb.append("avcEncoderByType=OK name=").append(c.getName()).append('\n');
            try {
                c.release();
            } catch (Throwable ignored) {
            }
        } catch (Throwable t) {
            sb.append("avcEncoderByType=FAIL:").append(t).append('\n');
        }

        // ---- 3. 枚举 + 真实 configure（最容易触发原生崩溃的一步）----
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            int n = 0;
            for (MediaCodecInfo i : list.getCodecInfos()) {
                if (i.isEncoder()) {
                    n++;
                }
            }
            sb.append("encoderCount=").append(n).append('\n');
            if (n > 0) {
                MediaCodecInfo first = null;
                for (MediaCodecInfo i : list.getCodecInfos()) {
                    if (i.isEncoder()) {
                        first = i;
                        break;
                    }
                }
                if (first != null) {
                    String type = first.getSupportedTypes()[0];
                    MediaCodec c2 = MediaCodec.createByCodecName(first.getName());
                    MediaFormat fmt = MediaFormat.createVideoFormat(type, 640, 480);
                    if (type.startsWith("video/")) {
                        fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
                        fmt.setInteger(MediaFormat.KEY_BIT_RATE, 2_000_000);
                        fmt.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
                        fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
                    }
                    c2.configure(fmt, null, null, 0);
                    sb.append("codecConfigure=OK type=").append(type).append('\n');
                    try {
                        c2.release();
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable t) {
            sb.append("codecConfigure=FAIL:").append(t).append('\n');
        }

        // ---- 4. MediaRecorder prepare（视频-only，输出到缓存）----
        MediaRecorder r = null;
        try {
            File v = new File(getCacheDir(), "probe_rec.mp4");
            //noinspection ResultOfMethodCallIgnored
            v.delete();
            r = new MediaRecorder();
            r.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            r.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            r.setVideoSize(1920, 1080);
            r.setVideoFrameRate(30);
            r.setVideoEncodingBitRate(20_000_000);
            r.setOutputFile(v.getAbsolutePath());
            r.prepare();
            sb.append("recorderPrepare=OK surface=").append(r.getSurface() != null).append('\n');
        } catch (Throwable t) {
            sb.append("recorderPrepare=FAIL:").append(t).append('\n');
        } finally {
            if (r != null) {
                try {
                    r.reset();
                } catch (Throwable ignored) {
                }
                try {
                    r.release();
                } catch (Throwable ignored) {
                }
            }
        }

        sb.append("END\n");
        writeAtomically(out, sb.toString());
        writeAtomically(done, "1");
        Log.i(TAG, "probe finished:\n" + sb);
        finish();
    }

    private static void writeAtomically(File target, String text) {
        try {
            File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
            java.io.FileOutputStream fos = new java.io.FileOutputStream(tmp);
            fos.write(text.getBytes("UTF-8"));
            fos.getFD().sync();
            fos.close();
            if (target.exists()) {
                //noinspection ResultOfMethodCallIgnored
                target.delete();
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.renameTo(target);
        } catch (Throwable t) {
            Log.e(TAG, "write failed: " + target, t);
        }
    }
}
