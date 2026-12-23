package com.miuicam.recorder.engine;

import java.util.concurrent.*;

/** One decoder and at most one queued JPEG across Activity replacements. Reserve before capture. */
final class PhotoWork {
    private static final Semaphore permits = new Semaphore(2);
    private static final ThreadPoolExecutor worker = new ThreadPoolExecutor(0,1,10,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(2), task -> new Thread(task,"MCAM_Photo"));

    static boolean reserve() { return permits.tryAcquire(); }
    static void cancel() { permits.release(); }
    static void submit(Runnable job) {
        worker.execute(() -> { try { job.run(); } finally { permits.release(); } });
    }

    static int maxBytes(long heap) { return (int)Math.min(heap / 8, 48L*1024*1024); }

    static int[] crop(int width, int height, float aspect) {
        if (aspect <= 0 || Math.abs(aspect-4f/3f)<=.01f) return new int[]{width,height};
        float target=width>=height?aspect:1f/aspect;
        return new int[]{Math.min(width,Math.max(1,Math.round(height*target))),
                Math.min(height,Math.max(1,Math.round(width/target)))};
    }

    static long exposure(long reference,int referenceEv,int targetEv,float step) {
        return Math.max(1L, (long)(reference*Math.pow(2,(targetEv-referenceEv)*(double)step)));
    }

    static boolean belongs(boolean afterFailure, long expected, long stamp) {
        if (expected <= 0 || stamp <= 0) return !afterFailure;
        return expected == stamp;
    }

    static boolean matches(long request, long resultRequest, long generation, long resultGeneration,
                           long stamp, Long resultStamp) {
        return request == resultRequest && generation == resultGeneration && stamp > 0
                && resultStamp != null && stamp == resultStamp;
    }
}
