package com.miuicam.recorder.probe;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import java.io.File;

/**
 * 主进程侧的探针驱动：拉起 {@code :probe} 进程的 Activity，等结果文件，
 * 超时或进程死亡即判失败。
 *
 * <p>判定只看结果文件内容，不做机型判断：
 * <ul>
 *   <li>muxer + codec 都 OK → 可以走 MediaCodec + MediaMuxer 实时编码路径</li>
 *   <li>任一项 FAIL 或进程死亡 → 走 MediaRecorder 直出 + native remux 路径</li>
 * </ul>
 */
public final class MediaProbe {

    private static final String TAG = "MCAM_PROBE_HOST";

    public static final class Result {
        public boolean muxerOk;
        public boolean codecOk;
        public boolean recorderOk;
        public boolean processDied;
        public String raw = "";

        /** MediaCodec + MediaMuxer 实时编码是否可用（M4 方案 B 的前置条件）。 */
        public boolean realtimeEncodeAvailable() {
            return muxerOk && codecOk && !processDied;
        }

        /** MediaRecorder 能不能直接出 H.264 MP4（M1 主路径的前置条件）。 */
        public boolean recorderAvailable() {
            return recorderOk && !processDied;
        }

        @Override
        public String toString() {
            return "muxerOk=" + muxerOk + " codecOk=" + codecOk + " recorderOk=" + recorderOk
                    + " died=" + processDied;
        }
    }

    private static volatile Result sCached;

    private MediaProbe() {
    }

    public static Result cached() {
        return sCached;
    }

    /** 阻塞式探测（≤timeoutMs），调用方自行放后台线程。 */
    public static Result runBlocking(Context ctx, long timeoutMs) {
        Context app = ctx.getApplicationContext();
        File dir = app.getFilesDir();
        File resFile = new File(dir, MediaProbeActivity.RESULT_FILE);
        File doneFile = new File(dir, MediaProbeActivity.DONE_FILE);
        //noinspection ResultOfMethodCallIgnored
        resFile.delete();
        //noinspection ResultOfMethodCallIgnored
        doneFile.delete();

        Result r = new Result();
        Intent i = new Intent(app, MediaProbeActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try {
            app.startActivity(i);
        } catch (Throwable t) {
            Log.w(TAG, "start probe failed: " + t);
            r.processDied = true;
            sCached = r;
            return r;
        }

        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (doneFile.exists() && resFile.exists()) {
                break;
            }
            try {
                Thread.sleep(80);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }

        if (resFile.exists()) {
            try {
                r.raw = readAll(resFile);
                r.muxerOk = r.raw.contains("muxerCtor=OK");
                r.codecOk = r.raw.contains("codecConfigure=OK");
                r.recorderOk = r.raw.contains("recorderPrepare=OK");
                // 结果文件存在但没写 END，说明写盘途中进程就没了
                if (!r.raw.contains("END")) {
                    r.processDied = true;
                }
            } catch (Throwable t) {
                Log.w(TAG, "read probe result failed: " + t);
                r.processDied = true;
            }
        } else {
            // 没有结果文件：探针进程被原生崩溃带走，或系统拦了 startActivity
            r.processDied = true;
        }
        Log.i(TAG, "probe result: " + r);
        Log.i(TAG, "probe raw:\n" + r.raw);
        sCached = r;
        return r;
    }

    private static String readAll(File f) throws Exception {
        java.io.FileInputStream fis = new java.io.FileInputStream(f);
        try {
            byte[] buf = new byte[(int) Math.min(f.length(), 64 * 1024)];
            int n = fis.read(buf);
            return n > 0 ? new String(buf, 0, n, "UTF-8") : "";
        } finally {
            fis.close();
        }
    }
}
