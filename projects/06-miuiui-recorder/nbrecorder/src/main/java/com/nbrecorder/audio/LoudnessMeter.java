package com.nbrecorder.audio;

/** BS.1770 K-weighted 3 s short-term / 400 ms momentary loudness, updated every 100 ms.
 * Mono/stereo are unambiguous. Unknown multichannel layouts expose peak only, rather than guessing LFE/surround weights.
 * Reads final integer PCM without changing the recording or adding buffering to the signal path.
 */
public final class LoudnessMeter {
    public static final class Reading {
        public final double momentaryLufs,shortTermLufs,rmsDbfs,peakDbfs,truePeakDbtp;
        public final boolean supportsLoudness,ready,shortTermReady;
        public Reading(double lufs,double peak,boolean supported,boolean ready){this(lufs,lufs,peak,peak,supported,ready,ready);}
        Reading(double momentary,double shortTerm,double rms,double peak,boolean supported,boolean ready,boolean shortReady){this(momentary,shortTerm,rms,peak,peak,supported,ready,shortReady);}
        Reading(double momentary,double shortTerm,double rms,double peak,double truePeak,boolean supported,boolean ready,boolean shortReady){momentaryLufs=momentary;shortTermLufs=shortTerm;rmsDbfs=rms;peakDbfs=peak;truePeakDbtp=truePeak;supportsLoudness=supported;this.ready=ready;shortTermReady=shortReady;}
    }
    public static final Reading SILENCE=new Reading(Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY,true,true);
    private final int channels,slot,hop;
    private final double scale;
    private final boolean supported;
    private final Filter shelf,highpass;
    private final TruePeak truePeak;
    private final float[] frameSamples;
    private final double[] blocks=new double[30],rmsBlocks=new double[30];
    private int inBlock,filled,at;
    private double blockEnergy,blockPower,blockPeak,blockTruePeak;
    private volatile Reading reading=SILENCE;

    public LoudnessMeter(int rate,int channels,int bits){this(rate,channels,bits,true);}
    public LoudnessMeter(int rate,int channels,int bits,boolean interpolate){
        if(rate<1||channels<1||channels>8||(bits!=16&&bits!=24&&bits!=32))throw new IllegalArgumentException("Invalid PCM meter format");
        this.channels=channels;slot=bits/8;scale=Math.scalb(1.0,bits-1);hop=Math.max(1,(int)Math.round(rate*.1));
        supported=rate>=8000&&channels<=2;shelf=supported?new Filter(shelf(rate),channels):null;highpass=supported?new Filter(highpass(rate),channels):null;
        truePeak=interpolate?new TruePeak(channels):null;frameSamples=new float[channels];
        reading=new Reading(Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY,supported,false);
    }
    public Reading snapshot(){return reading;}
    public void copyState(LoudnessMeter old){if(channels!=old.channels||hop!=old.hop)return;System.arraycopy(old.blocks,0,blocks,0,30);System.arraycopy(old.rmsBlocks,0,rmsBlocks,0,30);inBlock=old.inBlock;filled=old.filled;at=old.at;blockEnergy=old.blockEnergy;blockPower=old.blockPower;blockPeak=old.blockPeak;blockTruePeak=old.blockTruePeak;reading=old.reading;if(supported&&old.supported){shelf.copyState(old.shelf);highpass.copyState(old.highpass);}}
    public void accept(byte[] pcm){
        int frame=channels*slot;if(pcm.length%frame!=0)throw new IllegalArgumentException("Incomplete PCM frame");
        for(int pos=0;pos<pcm.length;pos+=frame){
            for(int ch=0;ch<channels;ch++)frameSamples[ch]=(float)(PcmProcessor.readSigned(pcm,pos+ch*slot,slot)/scale);
            accept(frameSamples);
        }
    }
    /** Float tap measures gain above 0 dBFS without clipping to an integer container. */
    public void accept(float[] samples){
            for(int ch=0;ch<channels;ch++){
                double x=samples[ch];blockPeak=Math.max(blockPeak,Math.abs(x));blockPower+=x*x;
                if(supported){double k=highpass.process(shelf.process(x,ch),ch);blockEnergy+=k*k;}
            }
            blockTruePeak=Math.max(blockTruePeak,truePeak==null?blockPeak:truePeak.accept(samples));
            if(++inBlock==hop){
                blocks[at]=blockEnergy;rmsBlocks[at]=blockPower;at=(at+1)%30;filled=Math.min(30,filled+1);
                double sum=0,shortSum=0,rawSum=0;for(int i=0;i<30;i++){shortSum+=blocks[i];rawSum+=rmsBlocks[i];}for(int i=1;i<=4;i++)sum+=blocks[(at-i+30)%30];
                double energy=sum/(4*hop),shortEnergy=shortSum/(30*hop),rawEnergy=rawSum/(30*hop*channels);
                reading=new Reading(supported&&filled>=4?lufs(energy):Double.NEGATIVE_INFINITY,supported&&filled==30?lufs(shortEnergy):Double.NEGATIVE_INFINITY,filled==30&&rawEnergy>1e-14?10*Math.log10(rawEnergy):Double.NEGATIVE_INFINITY,blockPeak>0?20*Math.log10(blockPeak):Double.NEGATIVE_INFINITY,blockTruePeak>0?20*Math.log10(blockTruePeak):Double.NEGATIVE_INFINITY,supported,filled>=4,filled==30);
                inBlock=0;blockEnergy=blockPower=blockPeak=blockTruePeak=0;
            }
    }
    private static double lufs(double energy){return energy>1e-14?-.691+10*Math.log10(energy):Double.NEGATIVE_INFINITY;}
    private static double[] shelf(int rate){
        // ITU-R BS.1770 pre-filter, bilinear coefficients for the actual native sample rate.
        double k=Math.tan(Math.PI*1681.974450955533/rate),vh=Math.pow(10,3.999843853973347/20),vb=Math.pow(vh,.4996667741545416),q=.7071752369554196;
        double a0=1+k/q+k*k;
        return new double[]{(vh+vb*k/q+k*k)/a0,2*(k*k-vh)/a0,(vh-vb*k/q+k*k)/a0,2*(k*k-1)/a0,(1-k/q+k*k)/a0};
    }
    private static double[] highpass(int rate){
        double k=Math.tan(Math.PI*38.13547087602444/rate),q=.5003270373238773,a0=1+k/q+k*k;
        return new double[]{1,-2,1,2*(k*k-1)/a0,(1-k/q+k*k)/a0};
    }
    private static final class Filter {
        final double[] c,z1,z2;
        Filter(double[] c,int channels){this.c=c;z1=new double[channels];z2=new double[channels];}
        void copyState(Filter old){System.arraycopy(old.z1,0,z1,0,z1.length);System.arraycopy(old.z2,0,z2,0,z2.length);}
        double process(double x,int ch){double y=c[0]*x+z1[ch];z1[ch]=c[1]*x-c[3]*y+z2[ch];z2[ch]=c[2]*x-c[4]*y;return y;}
    }
}
