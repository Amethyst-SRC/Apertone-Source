package com.miuicam.recorder.engine;

/** One serial owner. Three profiles per round, with bounded, interruptible backoff. */
final class InputRecovery {
    private boolean stopped;
    private int failures;
    synchronized void stop() { stopped = true; notifyAll(); }
    synchronized boolean awaitRetry() {
        if (stopped) return false;
        try { wait(delay(failures++)); }
        catch (InterruptedException ex) { Thread.currentThread().interrupt(); return false; }
        return !stopped;
    }
    static int delay(int index) { return Math.min(5000, 100 << Math.min(6, Math.max(index, 0))); }
    static boolean compatible(int rate, int channels, int encoding, int actualRate, int actualChannels,
                              int actualEncoding) {
        return rate > 0 && channels > 0 && rate == actualRate && channels == actualChannels
                && encoding == actualEncoding && actualEncoding > 0;
    }
}
