package com.nbrecorder.audio;

/** Post-EQ telemetry, sampled at 25 Hz. Channel powers are summed, never phase-cancelled. */
public final class SignalAnalyzer {
    public static final int BINS=128,SIZE=4096;
    private final int channels,rate,hop;private int at,count;
    private final float[][] ring;private final double[] re=new double[SIZE],im=new double[SIZE],power=new double[SIZE/2+1];
    private final double[] window=new double[SIZE],bands=new double[BINS];private final double normalization;
    private double energy;public float rmsDb=-120;public float[] spectrum=new float[BINS];
    public SignalAnalyzer(int rate,int channels){this.rate=rate;this.channels=channels;hop=Math.max(1,rate/25);ring=new float[channels][SIZE];java.util.Arrays.fill(spectrum,-96);double sum=0;for(int i=0;i<SIZE;i++){window[i]=.5-.5*Math.cos(2*Math.PI*i/(SIZE-1));sum+=window[i]*window[i];}normalization=4/(SIZE*sum);}
    public void accept(float[] frame){for(int c=0;c<channels;c++){ring[c][at]=frame[c];energy+=frame[c]*frame[c]/channels;}at=(at+1)%SIZE;if(++count<hop)return;rmsDb=(float)(10*Math.log10(Math.max(1e-12,energy/count)));energy=0;count=0;java.util.Arrays.fill(power,0);
        for(int c=0;c<channels;c++){for(int i=0;i<SIZE;i++){re[i]=ring[c][(at+i)%SIZE]*window[i];im[i]=0;}SpectralDenoiser.fft(re,im,false);for(int k=0;k<power.length;k++)power[k]+=(re[k]*re[k]+im[k]*im[k])/channels;}
        java.util.Arrays.fill(bands,0);
        // Integrate power into logarithmic bands instead of taking one FFT-bin maximum.
        // Hann energy normalization gives a sine peak-equivalent dBFS scale. Broadband
        // high-frequency energy is retained, rather than lost as bands get wider.
        for(int k=1;k<power.length;k++){double hz=k*(double)rate/SIZE;if(hz<20||hz>20000)continue;double at=Math.log(hz/20)/Math.log(1000)*(BINS-1);int lo=(int)at;double fraction=at-lo,value=power[k]*normalization;bands[lo]+=value*(1-fraction);if(lo+1<BINS)bands[lo+1]+=value*fraction;}
        float[] next=new float[BINS];for(int i=0;i<BINS;i++)next[i]=(float)Math.max(-96,10*Math.log10(Math.max(1e-20,bands[i])));spectrum=next;
    }
    /** Averaging dB would erase narrow upper harmonics between near-silent neighbors. */
    public static float smoothedDb(float[] source,int at){double sum=0,weight=0;for(int i=-2;i<=2;i++){int j=at+i;if(j<0||j>=source.length)continue;double w=i==0?6:Math.abs(i)==1?4:1;sum+=Math.pow(10,source[j]/10.0)*w;weight+=w;}double power=.65*Math.pow(10,source[at]/10.0)+.35*sum/weight;return (float)Math.max(-96,10*Math.log10(Math.max(1e-20,power)));}
}
