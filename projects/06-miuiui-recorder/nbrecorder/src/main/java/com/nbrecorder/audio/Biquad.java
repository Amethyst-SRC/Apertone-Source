package com.nbrecorder.audio;

/** RBJ Audio EQ Cookbook coefficients, also used by the plotted response. */
public final class Biquad {
    private final double b0,b1,b2,a1,a2;
    private final double[] z1,z2;
    public Biquad(FxConfig.Band band,int rate,int channels) {
        double[] c=coefficients(band,rate); b0=c[0]; b1=c[1]; b2=c[2]; a1=c[3]; a2=c[4]; z1=new double[channels]; z2=new double[channels];
    }
    public float process(float x,int ch) { double y=b0*x+z1[ch]; z1[ch]=b1*x-a1*y+z2[ch]; z2[ch]=b2*x-a2*y; return (float)y; }
    public static double[] coefficients(FxConfig.Band b,int rate) {
        double w=2*Math.PI*Math.min(rate*0.49,b.frequency)/rate,c=Math.cos(w),s=Math.sin(w),a=Math.pow(10,b.gain/40),alpha=s/(2*b.q);
        double b0=1,b1=0,b2=0,a0=1,a1=0,a2=0;
        switch(b.type) {
            case 0: b0=1+alpha*a;b1=-2*c;b2=1-alpha*a;a0=1+alpha/a;a1=-2*c;a2=1-alpha/a;break;
            case 1: { double beta=2*Math.sqrt(a)*alpha;b0=a*((a+1)-(a-1)*c+beta);b1=2*a*((a-1)-(a+1)*c);b2=a*((a+1)-(a-1)*c-beta);a0=(a+1)+(a-1)*c+beta;a1=-2*((a-1)+(a+1)*c);a2=(a+1)+(a-1)*c-beta;break; }
            case 2: { double beta=2*Math.sqrt(a)*alpha;b0=a*((a+1)+(a-1)*c+beta);b1=-2*a*((a-1)+(a+1)*c);b2=a*((a+1)+(a-1)*c-beta);a0=(a+1)-(a-1)*c+beta;a1=2*((a-1)-(a+1)*c);a2=(a+1)-(a-1)*c-beta;break; }
            case 3: b0=(1+c)/2;b1=-(1+c);b2=(1+c)/2;a0=1+alpha;a1=-2*c;a2=1-alpha;break;
            case 4: b0=(1-c)/2;b1=1-c;b2=(1-c)/2;a0=1+alpha;a1=-2*c;a2=1-alpha;break;
            case 5: b0=1;b1=-2*c;b2=1;a0=1+alpha;a1=-2*c;a2=1-alpha;break;
            default: throw new IllegalArgumentException("Unknown filter");
        }
        return new double[]{b0/a0,b1/a0,b2/a0,a1/a0,a2/a0};
    }
    public static double responseDb(FxConfig.Band b,double frequency,int rate) {
        double[] v=coefficients(b,rate); double w=2*Math.PI*frequency/rate,c=Math.cos(w),s=Math.sin(w),c2=Math.cos(2*w),s2=Math.sin(2*w);
        double nr=v[0]+v[1]*c+v[2]*c2,ni=-v[1]*s-v[2]*s2,dr=1+v[3]*c+v[4]*c2,di=-v[3]*s-v[4]*s2;
        return 10*Math.log10(Math.max(1e-24,(nr*nr+ni*ni)/Math.max(1e-24,dr*dr+di*di)));
    }
}
