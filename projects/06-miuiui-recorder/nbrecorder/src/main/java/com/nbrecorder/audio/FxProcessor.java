package com.nbrecorder.audio;

import java.io.ByteArrayOutputStream;
import java.util.*;

/** Input gain/AGC -> PEQ -> spectral denoise -> compressor -> sample-peak limiter. */
public final class FxProcessor {
    private final int rate,channels,slot,bits,outSlot;
    private final FxConfig fx;
    private final List<Biquad> filters=new ArrayList<>();
    private final SpectralDenoiser denoiser;
    private final VoiceGate standaloneGate;
    private final float[] frame;
    private final PeakLimiter limiter;
    public final SignalAnalyzer eqSignal;
    public final LimiterWave limiterWave;
    public final LoudnessMeter preLevels;
    private int latencyRemaining;
    private double agc=1,manual=1,compression=1;
    public volatile double manualGainDb=0;
    public volatile boolean autoGain=false;
    public float peak;
    public float compressorInputDb=-120,compressorReductionDb;
    public float compressorMakeupDb,postGainLevelDb=-120;
    private double meterPower,grDisplay;
    private double autoInputPower,autoOutputPower,autoMakeupDb;
    public long clippedSamples;
    public FxProcessor(int rate,int channels,int slot,int validBits,int outputBits,FxConfig config) {
        this.rate=rate;this.channels=channels;this.slot=slot;this.bits=outputBits;this.outSlot=outputBits/8;FxConfig fx=this.fx=config.copy();if(!fx.enabled){fx.eq=fx.denoise=fx.standaloneGate=fx.compressor=fx.limiter=false;fx.postGain=0;}
        frame=new float[channels];eqSignal=new SignalAnalyzer(rate,channels);limiterWave=new LimiterWave(rate);preLevels=new LoudnessMeter(rate,channels,32,false); for(FxConfig.Band b:fx.bands)if(fx.eq&&b.enabled)filters.add(new Biquad(b,rate,channels));
        denoiser=fx.denoise?new SpectralDenoiser(channels,rate,fx.noiseMode,fx.noiseStrength,fx.gateThreshold,fx.gateHold,fx.gateRelease,fx.gateRange,fx.voiceGate&&fx.noiseMode==1):null;
        standaloneGate=fx.standaloneGate?new VoiceGate(rate,fx.gateThreshold,fx.gateHold,fx.gateRelease,fx.gateRange,1):null;
        int lookahead=fx.limiter&&fx.lookahead?Math.max(1,(int)Math.round(fx.lookaheadMs*rate/1000)):0;
        limiter=fx.limiter?new PeakLimiter(rate,channels,fx.ceiling,fx.limiterAttack,fx.limiterRelease,lookahead):null;latencyRemaining=fx.latencyFrames(rate);
    }
    public int latencyFrames(){return fx.latencyFrames(rate);}
    /** Preserve slow adaptive state when rebuilding an aligned live chain. */
    public void copyAdaptiveState(FxProcessor old){agc=old.agc;manual=old.manual;preLevels.copyState(old.preLevels);limiterWave.copyHistory(old.limiterWave);if(fx.autoMakeup&&old.fx.autoMakeup){autoMakeupDb=old.autoMakeupDb;autoInputPower=old.autoInputPower;autoOutputPower=old.autoOutputPower;}
        if(fx.compressor&&old.fx.compressor&&fx.threshold==old.fx.threshold&&fx.ratio==old.fx.ratio&&fx.knee==old.fx.knee&&fx.attack==old.fx.attack&&fx.release==old.fx.release)compression=old.compression;
        if(limiter!=null&&old.limiter!=null&&fx.ceiling==old.fx.ceiling&&fx.limiterDrive==old.fx.limiterDrive&&fx.limiterRelease==old.fx.limiterRelease)limiter.copyAdaptiveState(old.limiter);
    }
    private double smooth(double current,double desired,double millis){return desired+(current-desired)*Math.exp(-1/(rate*millis*0.001));}
    public byte[] process(byte[] raw,int length) {
        int frames=length/(channels*slot);peak=0;
        if(fx.bypass()&&!autoGain&&manualGainDb==0&&manual==1) {
            PcmProcessor bypass=new PcmProcessor(rate,channels,slot,slot*8,bits,false,false,false,false);
            byte[] result=bypass.process(raw,length);peak=bypass.peak;double scale=Math.scalb(1.0,slot*8-1);for(int f=0;f<frames;f++){for(int c=0;c<channels;c++)frame[c]=(float)(PcmProcessor.readSigned(raw,(f*channels+c)*slot,slot)/scale);preLevels.accept(frame);eqSignal.accept(frame);meter(frame);double p=0;for(float x:frame)p=Math.max(p,Math.abs(x));limiterWave.accept(p,p);}return result;
        }
        ByteArrayOutputStream output=new ByteArrayOutputStream(frames*channels*outSlot);
        double scale=Math.scalb(1.0,slot*8-1);
        for(int f=0;f<frames;f++) { for(int c=0;c<channels;c++)frame[c]=(float)(PcmProcessor.readSigned(raw,(f*channels+c)*slot,slot)/scale); one(output,false); }
        return output.toByteArray();
    }
    private void one(ByteArrayOutputStream out,boolean flushing) {
        double level=0;for(float s:frame)level=Math.max(level,Math.abs(s));
        manual=smooth(manual,Math.pow(10,manualGainDb/20),5);
        if(autoGain&&level>0.002&&!flushing) {double target=Math.max(0.25,Math.min(8,0.18/level));agc=smooth(agc,target,target<agc?15:1500);}
        double inputGain=manual*(autoGain?agc:1);
        for(int c=0;c<channels;c++)frame[c]*=(float)inputGain;
        if(!flushing)preLevels.accept(frame);
        for(int c=0;c<channels;c++){float x=(float)(frame[c]*(fx.eq?Math.pow(10,fx.preGain/20):1));for(Biquad b:filters)x=b.process(x,c);frame[c]=x;}
        eqSignal.accept(frame);
        if(standaloneGate!=null){float gain=standaloneGate.process(frame);for(int c=0;c<channels;c++)frame[c]*=gain;}
        if(denoiser!=null)denoiser.process(frame);
        double post=Math.pow(10,fx.postGain/20);for(int c=0;c<channels;c++)frame[c]*=(float)post;meter(frame);
        level=0;for(float s:frame)level=Math.max(level,Math.abs(s));
        if(fx.compressor) {
            double db=20*Math.log10(Math.max(level,1e-12)),reduction=compressorReduction(db,fx.threshold,fx.ratio,fx.knee);
            double target=Math.pow(10,reduction/20);compression=smooth(compression,target,target<compression?fx.attack:fx.release);
            double gr=-20*Math.log10(Math.max(1e-12,compression));grDisplay+=(gr-grDisplay)*(1-Math.exp(-1/(rate*.12)));compressorReductionDb=(float)grDisplay;
            double makeup=fx.makeup;
            if(fx.autoMakeup){double power=0;for(float s:frame)power+=s*s;power/=channels;double follow=1-Math.exp(-1/(rate*.4));autoInputPower+=(power-autoInputPower)*follow;autoOutputPower+=(power*compression*compression-autoOutputPower)*follow;
                if(autoInputPower>1e-6&&power>1e-7){double targetDb=Math.max(0,Math.min(18,10*Math.log10(autoInputPower/Math.max(1e-12,autoOutputPower))));autoMakeupDb=smooth(autoMakeupDb,targetDb,1200);}makeup=autoMakeupDb;}
            compressorMakeupDb=(float)makeup;double gain=compression*Math.pow(10,makeup/20);for(int c=0;c<channels;c++)frame[c]*=(float)gain;
        }
        if(fx.limiter) {
            double drive=Math.pow(10,fx.limiterDrive/20);for(int c=0;c<channels;c++)frame[c]*=(float)drive;
            limiter.process(frame);
            double outPeak=0;for(float x:frame)outPeak=Math.max(outPeak,Math.abs(x));limiterWave.accept(limiter.alignedInputPeak,outPeak);
        }else{double p=0;for(float x:frame)p=Math.max(p,Math.abs(x));limiterWave.accept(p,p);}
        if(latencyRemaining>0){latencyRemaining--;return;}
        double scale=Math.scalb(1.0,bits-1);
        for(float v:frame){if(Math.abs(v)>1)clippedSamples++;peak=Math.max(peak,Math.abs(v));double x=Math.max(-1,Math.min(1,v));long sample=Math.max(-(long)scale,Math.min((long)scale-1,Math.round(x*scale)));for(int b=0;b<outSlot;b++)out.write((int)(sample>>(8*b))&255);}
    }
    private void meter(float[] samples){double power=0;for(float x:samples)power+=x*x/channels;meterPower+=(power-meterPower)*(1-Math.exp(-1/(rate*.08)));postGainLevelDb=compressorInputDb=(float)(10*Math.log10(Math.max(1e-12,meterPower)));}
    /** Removes DSP startup latency and writes the matching tail; file sample count stays unchanged. */
    public byte[] finish() {
        ByteArrayOutputStream out=new ByteArrayOutputStream(latencyFrames()*channels*outSlot);
        for(int i=0;i<latencyFrames();i++){Arrays.fill(frame,0);one(out,true);}return out.toByteArray();
    }
    public static double compressorReduction(double db,double threshold,double ratio,double knee){double over=db-threshold;if(knee>0&&Math.abs(over)<knee/2)return (1/ratio-1)*Math.pow(over+knee/2,2)/(2*knee);return over>0?(1/ratio-1)*over:0;}
}
