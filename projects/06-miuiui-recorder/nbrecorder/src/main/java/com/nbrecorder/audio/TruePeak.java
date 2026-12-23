package com.nbrecorder.audio;

/** Four-times, 32-tap windowed-sinc reconstruction for metering only. Never changes audio. */
public final class TruePeak {
    private static final int TAPS=32;
    private static final double[][] COEFFICIENTS=new double[3][TAPS];
    static {
        for(int phase=0;phase<3;phase++){
            double sum=0,center=15+(phase+1)/4.0;
            for(int k=0;k<TAPS;k++){
                double x=k-center,window=.42-.5*Math.cos(2*Math.PI*k/(TAPS-1))+.08*Math.cos(4*Math.PI*k/(TAPS-1));
                double v=(Math.abs(x)<1e-12?1:Math.sin(Math.PI*x)/(Math.PI*x))*window;
                COEFFICIENTS[phase][k]=v;sum+=v;
            }
            for(int k=0;k<TAPS;k++)COEFFICIENTS[phase][k]/=sum;
        }
    }
    private final double[][] ring;
    private int at;
    public TruePeak(int channels){ring=new double[channels][TAPS];}
    public double accept(float[] frame){
        double peak=0;
        for(int ch=0;ch<ring.length;ch++){
            double[] history=ring[ch];history[at]=frame[ch];peak=Math.max(peak,Math.abs(frame[ch]));
            for(double[] coefficients:COEFFICIENTS){double v=0;for(int k=0;k<TAPS;k++)v+=history[(at+1+k)&(TAPS-1)]*coefficients[k];peak=Math.max(peak,Math.abs(v));}
        }
        at=(at+1)&(TAPS-1);return peak;
    }
}
