package com.miuicam.recorder.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

/** Compact input meter drawn on the viewfinder without waiting for the spectrum analysis. */
public final class AudioMeterView extends View {
    public interface PeakSource { int get(); }

    private final TextPaint pen = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final Runnable frame = this::tick;
    private PeakSource source;
    private String device = "";
    private String displayName = "";
    private com.miuicam.recorder.engine.MeterInput route;
    private int lastPeaks;
    private long lastFrame,nextFrame;
    private final Strip front=new Strip(),rear=new Strip();
    private float separation;
    private android.animation.ValueAnimator motion;
    private android.graphics.LinearGradient gradient;
    private static final float PAD=6,HEIGHT=3,GAP=2;
    private static final class Strip {
        float level,target,peak;
        long until;
        boolean clip;
        void clear(){level=target=peak=0;until=0;clip=false;}
        boolean sample(int pcm,long now,float elapsed){
            float old=level,held=peak;
            boolean warning=clip;
            target=fraction(pcm);
            level=Math.max(target,level-elapsed/340f);
            if(target>=peak){
                peak=target;until=now+720;clip=pcm>=32767;
            }else if(now>until){
                peak=Math.max(level,peak-elapsed/1650f);
                clip=false;
            }
            return old!=level || held!=peak || warning!=clip;
        }
    }

    public AudioMeterView(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    public void bind(PeakSource source) { this.source = source; }

    public void show(boolean visible,com.miuicam.recorder.engine.MeterInput input) {
        if(!visible){
            if(motion!=null)motion.cancel();
            motion=null;
            route=null;
            setVisibility(GONE);
            removeCallbacks(frame);
            lastFrame=nextFrame=lastPeaks=0;
            front.clear();rear.clear();
            return;
        }
        if(input==null || input.channels<1){
            if (!waiting || getVisibility()!=VISIBLE) {
                if (motion!=null) motion.cancel();
                front.clear(); rear.clear(); lastPeaks=0; waiting=true; route=null;
                device="暂无输入"; updateLabel(); setContentDescription("录音响度，暂无输入");
                setVisibility(VISIBLE); invalidate();
            }
            return;
        }
        waiting=false;
        if(input==route)return;
        boolean stereo=input.channels>1;
        boolean change=route!=null && isShown() && (route.channels>1)!=stereo;
        route=input;
        front.clear();
        if(stereo || !change && motion==null)rear.clear();
        lastPeaks=0;
        device=input.name;
        updateLabel();
        setContentDescription("录音响度，"+device+(stereo?"，双声道":"，单声道"));
        if(change){
            if(motion!=null)motion.cancel();
            motion=android.animation.ValueAnimator.ofFloat(separation,stereo?1:0);
            motion.setDuration(Math.max(1,Math.round(280*Math.abs((stereo?1:0)-separation))));
            motion.setInterpolator(new android.view.animation.PathInterpolator(.32f,0,.2f,1));
            motion.addUpdateListener(v->{separation=(float)v.getAnimatedValue();invalidate();});
            motion.addListener(new android.animation.AnimatorListenerAdapter(){
                public void onAnimationEnd(android.animation.Animator a){
                    if(separation==0)rear.clear();
                    motion=null;
                }
            });
            motion.start();
        }else if(motion==null)separation=stereo?1:0;
        setVisibility(VISIBLE);
        removeCallbacks(frame);
        postOnAnimation(frame);
        invalidate();
    }
    private boolean waiting;

    public void setPose(float angle) {
        setRotation(angle);
        updateRotatedBounds();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        updateRotatedBounds();
        gradient=new android.graphics.LinearGradient(.5f+PAD,0,Math.max(7,w/density-.5f-PAD),0,
                new int[]{0xff59c68a,0xffa1d782,0xffefd064,0xffff923b,0xffff5252},
                new float[]{0,54f/78,66f/78,75f/78,1},android.graphics.Shader.TileMode.CLAMP);
        updateLabel();
    }

    private void updateRotatedBounds() {
        double angle = Math.toRadians(getRotation());
        float a = (float)Math.abs(Math.cos(angle)), b = (float)Math.abs(Math.sin(angle));
        float halfWidth = getWidth() / 2f, halfHeight = getHeight() / 2f;
        setTranslationX(halfWidth - a * halfWidth - b * halfHeight);
        setTranslationY(a * halfHeight + b * halfWidth - halfHeight);
    }

    private void updateLabel() {
        pen.setTextSize(CameraUi.METER);
        displayName = TextUtils.ellipsize(CameraDigits.style(this,device), pen, Math.max(0, getWidth() / density - 3),
                TextUtils.TruncateAt.END).toString();
    }

    private void tick() {
        if (getVisibility() != VISIBLE || !isAttachedToWindow() || source == null) return;
        long now = SystemClock.uptimeMillis();
        if (now >= nextFrame) {
            // Advance from the scheduled time so 90 Hz displays can alternate 1 and 2 vsyncs.
            nextFrame = nextFrame == 0 || now - nextFrame > 32 ? now + 16 : nextFrame + 16;
            int peaks=waiting?0:source.get();
            float dt=lastFrame==0?0:Math.min(80,now-lastFrame);
            boolean changed=front.sample(peaks&65535,now,dt);
            if(route!=null && route.channels>1)changed|=rear.sample(peaks>>>16,now,dt);
            lastPeaks=peaks;
            if(changed)invalidate();
            lastFrame = now;
        }
        postOnAnimation(frame);
    }

    @Override protected void onDetachedFromWindow() {
        show(false,null);
        super.onDetachedFromWindow();
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        if (lastPeaks != 0 && info.getContentDescription() != null) {
            int peak = Math.max(lastPeaks & 0xffff, (lastPeaks >>> 16) & 0xffff);
            info.setContentDescription(info.getContentDescription() + "，峰值 " + Math.round(decibels(peak)) + " dBFS");
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        float end=getWidth()/density-.5f,bottom=.5f+2*PAD+HEIGHT+(HEIGHT+GAP)*separation;
        canvas.save();
        canvas.scale(density,density);
        pen.setColor(0x33141418);
        canvas.drawRoundRect(.5f,.5f,end,bottom,2,2,pen);
        pen.setColor(0x46ffffff);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(.55f);
        canvas.drawRoundRect(.5f,.5f,end,bottom,2,2,pen);
        pen.setStyle(Paint.Style.FILL);
        float x=.5f+PAD,r=end-PAD,y=.5f+PAD;
        if(separation>0){
            float back=y+(HEIGHT+GAP)*separation;
            canvas.save();
            canvas.clipRect(1,y+HEIGHT,end-1,bottom);
            float radius=2.5f*(1-separation)*(1-separation);
            if(radius<.08f)bar(canvas,rear,x,r,back,1);
            else{
                // Tiny separable-looking 3x3 defocus footprint. No bitmap, no View effect.
                float opacity=Math.min(1,separation*3);
                for(int i=-1;i<=1;i++)for(int j=-1;j<=1;j++){
                    float weight=(i==0?2:1)*(j==0?2:1)/12f;
                    bar(canvas,rear,x+j*radius*.55f,r+j*radius*.55f,back+i*radius,weight*opacity);
                }
            }
            canvas.restore();
        }
        bar(canvas,front,x,r,y,1);
        pen.setColor(0xfff4f4f6);
        pen.setTextSize(CameraUi.METER);
        CameraDigits.draw(this,canvas,pen,displayName,1,bottom+13);
        canvas.restore();
    }

    private void bar(Canvas c,Strip s,float left,float right,float top,float opacity){
        pen.setColor(0x00ffffff);
        pen.setAlpha(Math.round(12*opacity));
        c.drawRect(left,top,right,top+HEIGHT,pen);
        pen.setShader(gradient);
        pen.setAlpha(Math.round(255*opacity));
        c.drawRect(left,top,left+(right-left)*s.level,top+HEIGHT,pen);
        pen.setShader(null);
        if(s.peak>0){
            float line=Math.max(left,Math.min(right-.8f,left+(right-left)*s.peak-.4f));
            pen.setColor(s.clip?0xffff3434:0xfff5fff5);
            pen.setAlpha(Math.round(255*opacity));
            c.drawRect(line,top,line+.8f,top+HEIGHT,pen);
        }
    }

    private static double decibels(int peak) { return 20 * Math.log10(peak / 32768.0); }

    private static float fraction(int peak) {
        return peak == 0 ? 0 : (float)Math.max(0, Math.min(1, (decibels(peak) + 78) / 78));
    }
}
