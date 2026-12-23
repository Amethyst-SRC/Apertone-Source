package com.nbrecorder.audio;

import java.util.*;

public final class FxConfig {
    public static final String[] TYPES={"PEAK","LOW SHELF","HIGH SHELF","HIGH PASS","LOW PASS","NOTCH"};
    public static final class Band {
        public boolean enabled=true;
        public int type=0;
        public double frequency=1000,gain=0,q=0.707;
        public Band() {}
        public Band(double f) { frequency=f; }
    }
    public String name="默认 · 纯净录音";
    public boolean enabled=true,eq=false,denoise=false,compressor=false,limiter=true,lookahead=true;
    public boolean autoMakeup=false;
    public boolean voiceGate=true, standaloneGate=false;
    public int noiseMode=0;
    public double preGain=0,postGain=0,noiseStrength=0.75,threshold=-18,ratio=4,knee=6,attack=10,release=180,makeup=0;
    public double gateThreshold=-48,gateHold=90,gateRelease=150,gateRange=36;
    public double ceiling=-0.1,limiterAttack=275,limiterRelease=400,lookaheadMs=10,limiterDrive=0;
    public final List<Band> bands=new ArrayList<>();
    public double[] referenceHz=new double[0],referenceDb=new double[0];
    public FxConfig() { for(double f:new double[]{80,250,1000,4000,10000}) bands.add(new Band(f)); }
    public boolean bypass() { return !enabled||!eq&&!denoise&&!standaloneGate&&!compressor&&!limiter&&postGain==0; }
    public int latencyFrames(int rate) { return !enabled?0:(denoise?SpectralDenoiser.SIZE:0)+(limiter&&lookahead?Math.max(1,(int)Math.round(lookaheadMs*rate/1000)):0); }
    public double response(double hz,int rate) { double sum=0; if(enabled&&eq)for(Band b:bands)if(b.enabled)sum+=Biquad.responseDb(b,hz,rate); return sum; }
    public double reference(double hz) {
        if(referenceHz.length==0)return 0;
        if(hz<=referenceHz[0])return referenceDb[0]; int n=referenceHz.length; if(hz>=referenceHz[n-1])return referenceDb[n-1];
        int i=Arrays.binarySearch(referenceHz,hz); if(i>=0)return referenceDb[i]; i=-i-1;
        double t=Math.log(hz/referenceHz[i-1])/Math.log(referenceHz[i]/referenceHz[i-1]); return referenceDb[i-1]+t*(referenceDb[i]-referenceDb[i-1]);
    }
    public FxConfig copy(){FxConfig c=new FxConfig();c.name=name;c.enabled=enabled;c.autoMakeup=autoMakeup;c.voiceGate=voiceGate;c.standaloneGate=standaloneGate;c.eq=eq;c.denoise=denoise;c.compressor=compressor;c.limiter=limiter;c.lookahead=lookahead;c.noiseMode=noiseMode;c.preGain=preGain;c.postGain=postGain;c.noiseStrength=noiseStrength;c.gateThreshold=gateThreshold;c.gateHold=gateHold;c.gateRelease=gateRelease;c.gateRange=gateRange;c.threshold=threshold;c.ratio=ratio;c.knee=knee;c.attack=attack;c.release=release;c.makeup=makeup;c.ceiling=ceiling;c.limiterAttack=limiterAttack;c.limiterRelease=limiterRelease;c.lookaheadMs=lookaheadMs;c.limiterDrive=limiterDrive;c.bands.clear();for(Band b:bands){Band n=new Band();n.enabled=b.enabled;n.type=b.type;n.frequency=b.frequency;n.gain=b.gain;n.q=b.q;c.bands.add(n);}c.referenceHz=referenceHz.clone();c.referenceDb=referenceDb.clone();return c;}
}

