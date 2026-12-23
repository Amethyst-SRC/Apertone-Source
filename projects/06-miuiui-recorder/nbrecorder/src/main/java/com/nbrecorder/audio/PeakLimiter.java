package com.nbrecorder.audio;

/** Linked sample-peak limiter. A sliding minimum followed by a matching moving average
 * makes a smooth, local gain trajectory whose full support includes the delayed sample. */
public final class PeakLimiter {
    private final int channels,lookahead,holdFrames;
    private final double ceiling,attackMs,releaseMs,powerFollow;
    private final float[][] delay;
    private final long[] times;
    private final double[] reductions;
    private final double[] gainWindow;
    private final double programAttack,programRelease,quietRelease,densityFollow;
    private int gainAt;
    private double gainSum,limitingDensity;
    private int delayAt,head,size,hold;
    private long index;
    private double reduction,heldReduction,power,slowReduction;
    private final int rate;
    public double gain=1;
    public double alignedInputPeak;

    public PeakLimiter(int rate,int channels,double ceilingDb,double releaseMs,int lookahead){
        this(rate,channels,ceilingDb,275,releaseMs,lookahead);
    }
    public PeakLimiter(int rate,int channels,double ceilingDb,double attackMs,double releaseMs,int lookahead){
        this.rate=rate;this.channels=channels;this.lookahead=Math.max(0,lookahead);ceiling=Math.pow(10,ceilingDb/20);this.attackMs=Math.max(.1,attackMs);this.releaseMs=Math.max(10,releaseMs);
        holdFrames=Math.max(1,(int)Math.round(rate*Math.min(.030,Math.max(.002,this.releaseMs*.00008))));powerFollow=1-Math.exp(-1.0/(rate*.035));
        delay=new float[this.lookahead+1][channels];times=new long[this.lookahead+2];reductions=new double[times.length];gainWindow=new double[this.lookahead+1];
        programAttack=1-Math.exp(-1.0/(rate*this.attackMs*.001));programRelease=1-Math.exp(-1.0/(rate*this.releaseMs*.001));quietRelease=1-Math.exp(-1.0/(rate*Math.min(250,this.releaseMs)*.001));densityFollow=1-Math.exp(-1.0/(rate*.012));
    }
    public void copyAdaptiveState(PeakLimiter old){reduction=old.reduction;heldReduction=old.heldReduction;hold=Math.min(holdFrames,old.hold);power=old.power;gain=old.gain;slowReduction=old.slowReduction;limitingDensity=old.limitingDensity;}
    public void process(float[] frame){
        double peak=0,energy=0;for(float x:frame){peak=Math.max(peak,Math.abs(x));energy+=x*x;}power+=(energy/channels-power)*powerFollow;
        double required=peak>ceiling?1-ceiling/peak:0,target=required;
        if(lookahead>0){
            limitingDensity+=((required>0?1:0)-limitingDensity)*densityFollow;
            // All L+1 overlapping minima used by the average contain output sample n-L.
            // Their average therefore cannot exceed that sample's allowed gain. This
            // anticipates peaks smoothly without holding their reduction for Release ms.
            while(size>0&&times[head]<index-lookahead){head=(head+1)%times.length;size--;}
            if(required>0){
                while(size>0){int last=(head+size-1)%times.length;if(required<reductions[last])break;size--;}
                int at=(head+size)%times.length;times[at]=index;reductions[at]=required;size++;
            }
            double local=size==0?0:reductions[head];gainSum+=local-gainWindow[gainAt];gainWindow[gainAt]=local;gainAt=(gainAt+1)%gainWindow.length;
            reduction=Math.max(0,Math.min(1,gainSum/gainWindow.length));
            double dense=Math.max(0,Math.min(1,(limitingDensity-.10)/.15));
            slowReduction+=(reduction-slowReduction)*(reduction>slowReduction?programAttack:quietRelease+(programRelease-quietRelease)*dense);
            double fastGain=1-reduction;
            // Dense tones need the program envelope through zero crossings. An isolated
            // peak has almost no limiting occupancy, so it gets no long hold and at most
            // 1 dB extra reduction once its local trajectory has recovered.
            gain=Math.min(fastGain,Math.max(1-slowReduction,fastGain*Math.pow(10,-(1+18*dense)/20)));
            output(frame);return;
        }
        // Only a real limiting event can refresh the hold. Unity/silence must never latch the envelope.
        if(target>0&&target>=heldReduction){heldReduction=target;hold=holdFrames;}
        else if(hold>0)hold--;else heldReduction=target;
        if(heldReduction>=reduction)reduction=heldReduction;
        else if(hold==0){
            // Quiet material recovers quickly after isolated shocks; dense sustained audio uses the configured release.
            double activity=Math.max(0,Math.min(1,(Math.sqrt(Math.max(0,power))/ceiling-.25)/.55));
            double millis=Math.max(10,Math.min(200,releaseMs*(.15+.85*activity)));
            reduction=heldReduction+(reduction-heldReduction)*Math.exp(-1.0/(rate*millis*.001));
        }
        // Attack controls the slower program envelope; the separate fast stage always catches peaks.
        // A long Attack therefore never permits an overshoot or adds more signal latency.
        double activity=Math.max(0,Math.min(1,(Math.sqrt(Math.max(0,power))/ceiling-.25)/.55));
        double slowMs=heldReduction>slowReduction?attackMs:releaseMs*(.15+.85*activity);
        slowReduction=heldReduction+(slowReduction-heldReduction)*Math.exp(-1.0/(rate*slowMs*.001));
        gain=Math.max(0,1-Math.max(reduction,slowReduction));output(frame);
    }
    private void output(float[] frame){
        System.arraycopy(frame,0,delay[delayAt],0,channels);int read=(delayAt+1)%delay.length;
        double delayedPeak=0;for(float x:delay[read])delayedPeak=Math.max(delayedPeak,Math.abs(x));
        alignedInputPeak=delayedPeak;
        gain=Math.max(0,Math.min(gain,ceiling/Math.max(1e-20,delayedPeak)));
        for(int ch=0;ch<channels;ch++)frame[ch]=(float)(delay[read][ch]*gain);
        delayAt=read;index++;
    }
}
