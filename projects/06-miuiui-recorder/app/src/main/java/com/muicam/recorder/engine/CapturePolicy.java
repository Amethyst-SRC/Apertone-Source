package com.miuicam.recorder.engine;

final class CapturePolicy {
    private static long millis(Long ns) { return ns == null ? 0 : Math.max(0, ns / 1000000L); }
    static long deadline(Long exposure, Long frame, long stallNs) {
        long period = Math.max(millis(exposure), millis(frame));
        // One outstanding frame plus this exposure, flash precapture, JPEG and callback margin.
        return Math.min(120000, 8000 + 2 * period + millis(stallNs));
    }
    static boolean directAllowed(String lut, boolean cropped, boolean stamp) {
        return lut == null && !cropped && !stamp;
    }
    static String busy(boolean finishing, boolean idle, boolean testing) {
        return finishing ? "正在保存上一段，请稍候" : testing ? "正在检测帧率，请稍候"
                : idle ? null : "相机正在准备，请稍候";
    }
    static final class MediaClock {
        private long start, pausedAt = -1, excluded;
        synchronized void start(long time) { start = time; pausedAt = -1; excluded = 0; }
        synchronized void pause(boolean paused, long time) {
            if (paused && pausedAt < 0) pausedAt = time;
            else if (!paused && pausedAt >= 0) { excluded += Math.max(0, time - pausedAt); pausedAt = -1; }
        }
        synchronized long elapsed(long now) { return Math.max(0, (pausedAt < 0 ? now : pausedAt) - start - excluded); }
    }
}
