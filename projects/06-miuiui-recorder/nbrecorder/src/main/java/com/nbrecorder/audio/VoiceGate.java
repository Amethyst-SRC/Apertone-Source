package com.nbrecorder.audio;

/** Linked soft downward expander: hysteresis, fast opening, a hold, and a slow closing envelope. */
public final class VoiceGate {
    private final double threshold,release,attack,range,strength;private final int holdFrames;private double detector,gain=1;private int hold;private boolean open;
    public VoiceGate(int rate,double thresholdDb,double holdMs,double releaseMs,double rangeDb,double strength){threshold=Math.pow(10,thresholdDb/20);holdFrames=(int)(rate*holdMs/1000);release=Math.exp(-1/(rate*releaseMs*.001));attack=Math.exp(-1/(rate*.0015));range=Math.pow(10,-rangeDb/20);this.strength=strength;}
    public float process(float[] frame){double peak=0;for(float s:frame)peak=Math.max(peak,Math.abs(s));detector=peak>detector?peak:detector*.998;double close=threshold*.63;if(detector>=threshold){open=true;hold=holdFrames;}else if(open&&detector<close){if(hold>0)hold--;else open=false;}
        double level=Math.max(1e-9,detector),soft=Math.max(range,Math.min(1,Math.pow(level/threshold,1.5))),target=open||hold>0?1:soft;target=strength==0?1:Math.pow(target,Math.min(1,strength*1.7));double coefficient=target>gain?attack:release;gain=target+(gain-target)*coefficient;return (float)gain;}
    public boolean open(){return open;}
    public double gain(){return gain;}
}
