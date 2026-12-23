package com.miuicam.recorder.settings;

/** Display-only interpolation between measured values, independent of panel refresh rate. */
final class FxMotion {
    private final int durationMs;
    private long start;
    private float from,target;
    private boolean ready;

    FxMotion(int durationMs){this.durationMs=durationMs;}
    float at(long now){
        float t=progress(now,start,durationMs);
        return from+(target-from)*t;
    }
    void update(float next,long now,boolean valid){
        if(!valid||!ready||now-start>durationMs*3L){
            from=target=next;start=now;ready=valid;
        }else if(next!=target){
            from=at(now);target=next;start=now;
        }
    }
    static float progress(long now,long start,int durationMs){
        return Math.max(0,Math.min(1,(now-start)/(float)durationMs));
    }
    static int historyShift(long previous,long current,int hop,int guard){
        if(hop<=0||current<previous)return 0;
        long n=current/hop-previous/hop;
        return n>guard?0:(int)n;
    }
}
