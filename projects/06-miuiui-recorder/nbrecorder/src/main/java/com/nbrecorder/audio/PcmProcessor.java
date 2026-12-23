package com.nbrecorder.audio;

/** Streaming, linked-channel DSP. No sample-rate conversion; bypass preserves integer samples. */
public final class PcmProcessor {
    public final boolean gain, compressor, limiter, denoise;
    private final int channels, slot, bits, outputBits, rate;
    private float agc=1, compression=1, noise=0.0001f, gate=1;
    private final float[] previousIn, previousOut;
    public float peak;
    public PcmProcessor(int rate,int channels,int slot,int bits,int outputBits,boolean gain,boolean compressor,boolean limiter,boolean denoise) {
        this.rate=rate; this.channels=channels; this.slot=slot; this.bits=bits; this.outputBits=outputBits;
        this.gain=gain; this.compressor=compressor; this.limiter=limiter; this.denoise=denoise;
        previousIn=new float[channels]; previousOut=new float[channels];
    }
    public static int readSigned(byte[] data,int offset,int slot) {
        int v=0; for(int b=0;b<slot;b++) v|=(data[offset+b]&255)<<(8*b);
        return v << (32-slot*8) >> (32-slot*8);
    }
    public byte[] process(byte[] input,int length) {
        int frameBytes=channels*slot, frames=length/frameBytes, outSlot=outputBits/8;
        byte[] output=new byte[frames*channels*outSlot]; peak=0;
        boolean bypass=!(gain||compressor||limiter||denoise);
        double scale=Math.scalb(1.0,slot*8-1), outScale=Math.scalb(1.0,outputBits-1);
        float[] frame=new float[channels];
        float agcUp=(float)(1-Math.exp(-1.0/(rate*1.5))), agcDown=(float)(1-Math.exp(-1.0/(rate*0.015)));
        float highPass=(float)Math.exp(-2*Math.PI*85/rate);
        for(int f=0;f<frames;f++) {
            if(bypass) {
                for(int c=0;c<channels;c++) {
                    int sample=readSigned(input,(f*channels+c)*slot,slot);
                    peak=Math.max(peak,(float)Math.abs(sample/scale));
                    int shift=outputBits-slot*8;
                    // USB PCM is left-aligned in its subslot (24 valid bits in 32 included).
                    long value=shift>=0 ? (long)sample<<shift : sample>>-shift;
                    write(output,(f*channels+c)*outSlot,outSlot,value);
                }
                continue;
            }
            float level=0;
            for(int c=0;c<channels;c++) {
                float x=(float)(readSigned(input,(f*channels+c)*slot,slot)/scale);
                if(denoise) { float filtered=highPass*(previousOut[c]+x-previousIn[c]); previousIn[c]=x; previousOut[c]=filtered; x=filtered; }
                frame[c]=x; level=Math.max(level,Math.abs(x));
            }
            if(denoise) {
                // Adaptive noise floor + soft expander; designed for steady ambient noise, not AI separation.
                noise+=(level>noise ? 0.000001f : 0.003f)*(level-noise);
                float desired=Math.max(0.12f,Math.min(1,(level-noise*1.3f)/(noise*2+0.0003f)));
                gate+=(desired>gate ? 0.02f : 0.001f)*(desired-gate);
            }
            if(gain && level>0.003f) {
                float target=Math.max(0.25f,Math.min(8,0.18f/Math.max(level,0.0001f)));
                agc+=(target<agc ? agcDown : agcUp)*(target-agc);
            }
            float applied=(gain?agc:1)*(denoise?gate:1);
            float after=level*applied;
            if(compressor) {
                float target=after>0.25f ? (float)(0.25*Math.pow(after/0.25,0.25)/after) : 1;
                compression+=(target<compression ? 0.05f : 0.0005f)*(target-compression); applied*=compression;
            }
            if(limiter && level*applied>0.94f) applied=0.94f/Math.max(level,1e-9f);
            for(int c=0;c<channels;c++) {
                double x=Math.max(-1,Math.min(1,frame[c]*applied)); peak=Math.max(peak,(float)Math.abs(x));
                long sample=Math.max(-(long)outScale,Math.min((long)outScale-1,Math.round(x*outScale)));
                write(output,(f*channels+c)*outSlot,outSlot,sample);
            }
        }
        return output;
    }
    private static void write(byte[] out,int offset,int slot,long value) { for(int b=0;b<slot;b++) out[offset+b]=(byte)(value>>(8*b)); }
}
