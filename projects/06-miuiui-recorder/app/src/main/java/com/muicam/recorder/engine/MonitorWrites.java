package com.miuicam.recorder.engine;

/** AudioTrack returns bytes, not frames. A partial frame is never counted as accepted. */
final class MonitorWrites {
    long requested, written, dropped, full, partial, zero, error, routeDrops;
    final java.util.concurrent.atomic.AtomicLong queueDrops = new java.util.concurrent.atomic.AtomicLong();
    boolean accept(int bytes, int result) {
        int frames = bytes / 4;
        int accepted = Math.max(0,Math.min(bytes,result))/4;
        requested += frames;
        written += accepted;
        dropped += frames - accepted;
        if (result < 0) error++;
        else if (result == 0) zero++;
        else if (result != bytes) partial++;
        else full++;
        return result == bytes;
    }
}
