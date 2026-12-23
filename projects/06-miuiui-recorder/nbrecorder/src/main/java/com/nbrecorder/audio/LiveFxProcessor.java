package com.nbrecorder.audio;

import java.io.*;
import java.util.*;

/** Fixed aligned latency and a warm, equal-time crossfade make all FX changes live and click-free. */
public final class LiveFxProcessor {
    private final int rate,channels,slot,validBits,bits,frameBytes,latency;
    private Engine current,next;private FxConfig pending;private int fade,skip;private final ArrayDeque<byte[]> past=new ArrayDeque<>();private int pastBytes;
    public double manualGainDb;public boolean autoGain;public float peak,compressorInputDb=-120,compressorReductionDb,compressorMakeupDb;public long clippedSamples;
    private final class Engine {
        final FxProcessor dsp;byte[] queue;int at;
        Engine(FxConfig fx){dsp=new FxProcessor(rate,channels,slot,validBits,bits,fx);queue=new byte[latency*frameBytes];}
        byte[] process(byte[] raw,int length){dsp.manualGainDb=manualGainDb;dsp.autoGain=autoGain;byte[] data=dsp.process(raw,length);int count=length/(slot*channels)*frameBytes;byte[] joined=new byte[queue.length-at+data.length];System.arraycopy(queue,at,joined,0,queue.length-at);System.arraycopy(data,0,joined,queue.length-at,data.length);byte[] out=Arrays.copyOf(joined,count);queue=joined;at=Math.min(count,queue.length);return out;}
        byte[] finish(){byte[] tail=dsp.finish();byte[] out=new byte[queue.length-at+tail.length];System.arraycopy(queue,at,out,0,queue.length-at);System.arraycopy(tail,0,out,queue.length-at,tail.length);return out;}
    }
    public LiveFxProcessor(int rate,int channels,int slot,int validBits,int bits,FxConfig fx){this.rate=rate;this.channels=channels;this.slot=slot;this.validBits=validBits;this.bits=bits;frameBytes=channels*bits/8;latency=latencyFrames(rate);skip=latency;current=new Engine(fx);}
    public static int latencyFrames(int rate){return SpectralDenoiser.SIZE+(int)Math.ceil(rate*0.020);}
    public float[] eqSpectrum(){return current.dsp.eqSignal.spectrum;}
    public float eqLevelDb(){return current.dsp.eqSignal.rmsDb;}
    public float postGainLevelDb(){return current.dsp.postGainLevelDb;}
    public float[][] limiterWave(){return current.dsp.limiterWave.snapshot();}
    public LimiterWave.Reading limiterReading(){return current.dsp.limiterWave.reading();}
    public LoudnessMeter.Reading preLevels(){return current.dsp.preLevels.snapshot();}
    public void update(FxConfig fx){pending=fx.copy();}
    /** A new file starts at the next input frame, retaining adaptive gain but no pre-recorded audio. */
    public LiveFxProcessor recording(FxConfig fx,int outputBits){LiveFxProcessor copy=new LiveFxProcessor(rate,channels,slot,validBits,outputBits,fx);copy.manualGainDb=manualGainDb;copy.autoGain=autoGain;copy.current.dsp.copyAdaptiveState(current.dsp);return copy;}
    public LiveFxProcessor fork(FxConfig fx){LiveFxProcessor copy=new LiveFxProcessor(rate,channels,slot,validBits,bits,fx);copy.manualGainDb=manualGainDb;copy.autoGain=autoGain;for(byte[] b:past)copy.process(b,b.length);copy.skip=0;return copy;}
    public byte[] process(byte[] raw,int length){
        if(next==null&&pending!=null){next=new Engine(pending);pending=null;for(byte[] b:past)next.process(b,b.length);next.dsp.copyAdaptiveState(current.dsp);fade=0;}
        byte[] a=current.process(raw,length);byte[] b=next==null?null:next.process(raw,length);if(b!=null){int outSlot=bits/8,count=a.length/frameBytes,fadeFrames=Math.max(1,rate/12);for(int f=0;f<count;f++){double t=Math.min(1,(fade+f)/(double)fadeFrames);for(int c=0;c<channels;c++){int at=f*frameBytes+c*outSlot;long value=Math.round(PcmProcessor.readSigned(a,at,outSlot)*(1-t)+PcmProcessor.readSigned(b,at,outSlot)*t);for(int k=0;k<outSlot;k++)a[at+k]=(byte)(value>>(8*k));}}fade+=count;if(fade>=fadeFrames){current=next;next=null;}}
        byte[] keep=Arrays.copyOf(raw,length);past.addLast(keep);pastBytes+=length;int max=rate*channels*slot/4;while(pastBytes>max&&past.size()>1)pastBytes-=past.removeFirst().length;
        peak=current.dsp.peak;compressorInputDb=current.dsp.compressorInputDb;compressorReductionDb=current.dsp.compressorReductionDb;compressorMakeupDb=current.dsp.compressorMakeupDb;clippedSamples=current.dsp.clippedSamples;int drop=Math.min(skip,a.length/frameBytes);skip-=drop;return drop==0?a:Arrays.copyOfRange(a,drop*frameBytes,a.length);
    }
    public byte[] finish(){byte[] a=current.finish(),b=next==null?null:next.finish();if(b!=null){int slot=bits/8,fadeFrames=Math.max(1,rate/12);for(int f=0;f<a.length/frameBytes;f++){double t=Math.min(1,(fade+f)/(double)fadeFrames);for(int c=0;c<channels;c++){int at=f*frameBytes+c*slot;if(at+slot>b.length)continue;long n=Math.round(PcmProcessor.readSigned(a,at,slot)*(1-t)+PcmProcessor.readSigned(b,at,slot)*t);for(int k=0;k<slot;k++)a[at+k]=(byte)(n>>(8*k));}}}int drop=Math.min(skip,a.length/frameBytes);skip-=drop;return Arrays.copyOfRange(a,drop*frameBytes,a.length);}
}


