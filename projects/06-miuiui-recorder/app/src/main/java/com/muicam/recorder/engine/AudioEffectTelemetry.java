package com.miuicam.recorder.engine;

import com.nbrecorder.audio.LimiterWave;
import com.nbrecorder.audio.LiveFxProcessor;

/** A bounded snapshot from the DSP worker, shared with the live effect panel. */
public final class AudioEffectTelemetry {
    public final float[] equalizerSpectrum;
    public final float postGainDb, compressorInputDb, compressorReductionDb, compressorMakeupDb;
    public final LimiterWave.Reading limiter;

    AudioEffectTelemetry(LiveFxProcessor processor) {
        equalizerSpectrum = processor.eqSpectrum().clone();
        postGainDb = processor.postGainLevelDb();
        compressorInputDb = processor.compressorInputDb;
        compressorReductionDb = processor.compressorReductionDb;
        compressorMakeupDb = processor.compressorMakeupDb;
        limiter = processor.limiterReading();
    }
}
