package com.nbrecorder.audio;

/** Linked, aligned limiter peaks, six seconds plus interpolation guards at 64 bins/s. */
public final class LimiterWave {
    public static final int SECONDS=6,BINS=64*SECONDS+16;private final float[][] data=new float[2][BINS];private final int rate,hop;private int count,at;private float input,output;private long frames;
    public static final class Reading {
        public final float[][] peaks;public final long frames;public final int hop,rate;
        private Reading(float[][] peaks,long frames,int hop,int rate){this.peaks=peaks;this.frames=frames;this.hop=hop;this.rate=rate;}
    }
    public LimiterWave(int rate){this.rate=rate;hop=Math.max(1,rate/64);}
    public void copyHistory(LimiterWave old){if(hop!=old.hop)return;for(int i=0;i<2;i++)System.arraycopy(old.data[i],0,data[i],0,BINS);count=old.count;at=old.at;input=old.input;output=old.output;frames=old.frames;}
    public void accept(double in,double out){frames++;input=Math.max(input,(float)in);output=Math.max(output,(float)out);if(++count>=hop){data[0][at]=input;data[1][at]=output;at=(at+1)%BINS;input=output=0;count=0;}}
    public float[][] snapshot(){float[][] result=new float[2][BINS];for(int i=0;i<BINS;i++){result[0][i]=data[0][(at+i)%BINS];result[1][i]=data[1][(at+i)%BINS];}return result;}
    public Reading reading(){return new Reading(snapshot(),frames,hop,rate);}
    public static Reading empty(){return new LimiterWave(48000).reading();}
}
