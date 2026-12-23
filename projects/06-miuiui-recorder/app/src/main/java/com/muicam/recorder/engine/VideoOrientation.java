package com.miuicam.recorder.engine;

/** Remembers the last stable landscape pose in the device's natural axes. */
final class VideoOrientation {
    static final int UNKNOWN = -1;
    private static final long STABLE_NS = 150_000_000L;
    private static final long MAX_SAMPLE_GAP_NS = 250_000_000L;

    private final boolean naturallyLandscape;
    private int pose = UNKNOWN;
    private int lastLandscape = UNKNOWN;
    private int candidate = UNKNOWN;
    private long candidateSince, lastSample;

    VideoOrientation(boolean naturallyLandscape) {
        this.naturallyLandscape = naturallyLandscape;
    }

    int lastLandscape() { return lastLandscape; }
    int pose() { return pose; }

    void clearCandidate() { candidate = UNKNOWN; }

    void update(float x, float y, float z, long timestamp) {
        float total = x * x + y * y + z * z;
        int direction;
        // Ignore flat and diagonal samples while waiting for a stable pose.
        if (x * x > total * .42f && Math.abs(x) > Math.abs(y) * 1.4f) {
            direction = x > 0 ? 270 : 90;
        } else if (y * y > total * .42f && Math.abs(y) > Math.abs(x) * 1.4f) {
            direction = y > 0 ? 0 : 180;
        } else {
            clearCandidate();
            return;
        }
        if (direction != candidate || timestamp < lastSample || timestamp - lastSample > MAX_SAMPLE_GAP_NS) {
            candidate = direction;
            candidateSince = timestamp;
        }
        lastSample = timestamp;
        if (timestamp - candidateSince >= STABLE_NS) {
            pose = direction;
            if ((direction % 180 == 0) == naturallyLandscape) lastLandscape = direction;
        }
    }

    static int controlsRotation(int pose, int displayRotation) {
        return pose == UNKNOWN ? 0 : (720 - pose - displayRotation) % 360;
    }

    static int recorderHint(int landscape, int sensorDegrees, boolean front, int fallback) {
        if (landscape == UNKNOWN) return fallback;
        return (sensorDegrees + (front ? -landscape : landscape) + 360) % 360;
    }
}
