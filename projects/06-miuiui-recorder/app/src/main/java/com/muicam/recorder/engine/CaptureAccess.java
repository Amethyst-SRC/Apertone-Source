package com.miuicam.recorder.engine;

/** One decision for camera-only mode, denied capture and requested video audio. */
final class CaptureAccess {
    static int types(boolean camera, boolean microphone, boolean video, int cameraType, int micType) {
        return camera ? cameraType | (video && microphone ? micType : 0) : 0;
    }
}
