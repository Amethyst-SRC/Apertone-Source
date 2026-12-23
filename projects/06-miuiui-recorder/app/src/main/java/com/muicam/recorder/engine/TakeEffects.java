package com.miuicam.recorder.engine;

import com.nbrecorder.audio.FxConfig;
import com.nbrecorder.audio.LiveFxProcessor;
import com.nbrecorder.audio.PcmProcessor;

/** Adapt the pinned DSP at the recorder boundary. Both paths use the same latency and transitions. */
public final class TakeEffects {
    private final int channels, width, latency, fadeFrames;
    private long frames;
    private int fade;
    private LiveFxProcessor current, previous;
    private FxConfig requested;
    private boolean update;
    double manualGainDb;
    boolean autoGain;

    public static void gate(FxConfig config, boolean enabled) {
        config.standaloneGate = enabled;
        config.voiceGate = false; // independent of spectral suppression, never gate twice
    }

    public static boolean excessive(FxConfig config) {
        if (!config.enabled || !config.eq) return false;
        double gain = Math.max(0, config.preGain);
        for (FxConfig.Band b : config.bands) if (b.enabled) {
            if (!(b.q > 0 && b.frequency > 0) || Double.isInfinite(b.q)
                    || Double.isInfinite(b.frequency)) return true;
            // Conservative section budget incl. resonance. Preserve ordinary settings verbatim.
            gain += Math.max(0,b.gain) + Math.max(0,20*Math.log10(b.q));
        }
        return !(gain <= 240);
    }

    static FxConfig checked(FxConfig config) {
        if (!excessive(config)) return config;
        FxConfig safe = config.copy();
        safe.eq = false;
        return safe;
    }

    TakeEffects(int rate,int channels,int slot,int validBits,int bits,FxConfig config) {
        this.channels=channels; width=bits/8;
        latency=LiveFxProcessor.latencyFrames(rate);
        fadeFrames=Math.max(1,rate/12);
        requested=checked(config);
        current=new LiveFxProcessor(rate,channels,slot,validBits,bits,requested);
    }

    void update(FxConfig config) { requested=checked(config); update=true; }
    LiveFxProcessor meter() { return current; }

    byte[] process(byte[] input,int length) {
        if (previous==null) {
            boolean changed = autoGain != current.autoGain;
            if (changed && frames>=latency) {
                previous=current;
                boolean old=previous.autoGain;
                previous.autoGain=autoGain;
                current=previous.fork(requested);
                previous.autoGain=old;
                fade=0;
            } else {
                if (update) current.update(requested);
                current.autoGain=autoGain;
            }
            current.manualGainDb=manualGainDb;
            update=false;
        }
        frames+=length/(channels*width);
        byte[] next=current.process(input,length);
        if (previous!=null) blend(next,previous.process(input,length));
        return next;
    }

    byte[] finish() {
        byte[] next=current.finish();
        if (previous!=null) blend(next,previous.finish());
        return next;
    }

    private void blend(byte[] next,byte[] old) {
        if (old.length!=next.length) throw new IllegalStateException("Mismatched DSP latency");
        int stride=channels*width;
        for (int frame=0;frame<next.length && fade<fadeFrames;frame+=stride,fade++) {
            double mix=fade/(double)fadeFrames;
            for (int i=frame;i<frame+stride;i+=width) {
                long value=Math.round(PcmProcessor.readSigned(old,i,width)*(1-mix)
                        + PcmProcessor.readSigned(next,i,width)*mix);
                for(int j=0;j<width;j++) next[i+j]=(byte)(value>>(8*j));
            }
        }
        if (fade>=fadeFrames) previous=null;
    }
}
