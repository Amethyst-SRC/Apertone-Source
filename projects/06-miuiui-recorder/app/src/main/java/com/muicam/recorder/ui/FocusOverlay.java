package com.miuicam.recorder.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/** Touch focus brackets and exposure control in viewfinder coordinates. */
public final class FocusOverlay extends View {
    public interface OnExposure { void change(int index); }
    private final OnExposure listener;
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path corner = new Path();
    private final Paint sun = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;
    private final FocusSlider slider;
    private ValueAnimator rotation;
    private int targetRotation;
    private float cx, cy, startX, startY;
    private int low, high, index, startIndex;
    private long shown;
    private boolean candidate, dragging, adjusted;
    private boolean pinned, locked;
    private float tapX, tapY;
    private final Runnable hide = this::dismiss;
    private final Runnable dim = () -> animate().alpha(.55f).setDuration(220).start();

    public boolean locked() { return locked; }
    public void soften() {
        removeCallbacks(dim);
        if (pinned && !candidate) postDelayed(dim, 2400);
    }

    public FocusOverlay(Context context, OnExposure listener) {
        super(context);
        this.listener = listener;
        d = getResources().getDisplayMetrics().density;
        slider = new FocusSlider(d);
        sun.setStrokeCap(Paint.Cap.ROUND);
        sun.setColor(0xffffce16);
        sun.setShadowLayer(d, 0, .4f*d, 0x99000000);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setVisibility(INVISIBLE);
    }

    public void showAt(float x,float y,int top,int bottom,int min,int max,int value,boolean pin) {
        dismiss();
        pinned=pin;
        tapX=x; tapY=y;
        float halfTrack = Math.min(56*d,(bottom-top)/2f);
        cx = Math.max(36*d, Math.min(getWidth()-36*d,x));
        cy = Math.max(top+halfTrack, Math.min(bottom-halfTrack,y));
        slider.layout(cx, cy, getWidth(), top, bottom, halfTrack, targetRotation);
        low=min; high=max; index=value;
        shown=SystemClock.uptimeMillis();
        setVisibility(VISIBLE);
        invalidate();
        if (!pinned) postDelayed(hide,2200);
    }

    public boolean pinned() { return pinned; }

    public void setDeviceRotation(int degrees, boolean animate) {
        if (animate && targetRotation == degrees) return;
        targetRotation = degrees;
        if (getVisibility() == VISIBLE && !candidate) turnSlider(animate);
    }

    private void turnSlider(boolean animate) {
        if (rotation != null) rotation.cancel();
        slider.begin(targetRotation);
        if (!animate || (slider.angle == targetRotation && slider.opacity == 1)) {
            slider.update(1);
            invalidate();
            return;
        }
        rotation = ValueAnimator.ofFloat(0, 1);
        rotation.setDuration(250);
        rotation.setInterpolator(new android.view.animation.PathInterpolator(.4f, 0, .2f, 1));
        rotation.addUpdateListener(a -> {
            slider.update((float)a.getAnimatedValue());
            invalidate();
        });
        rotation.start();
    }

    public boolean touchesLock(float x, float y) {
        return pinned && ((Math.abs(x-cx) <= 36*d && Math.abs(y-cy) <= 45*d)
                || Math.hypot(x-tapX,y-tapY) <= 24*d);
    }

    public void confirmLock(boolean exposure) {
        if (!pinned) return;
        locked=true;
        setContentDescription(exposure ? "对焦和曝光已锁定，点按取景区解锁" : "焦点已锁定，点按取景区解锁");
        soften();
        invalidate();
    }

    public void setExposure(int min, int max, int value) {
        low = min;
        high = max;
        index=value;
        invalidate();
    }

    public void dismissTransient() { if (!pinned) dismiss(); }

    public void dismiss() {
        removeCallbacks(hide);
        removeCallbacks(dim);
        animate().cancel();
        setAlpha(1f);
        if (rotation != null) rotation.cancel();
        rotation = null;
        candidate=dragging=adjusted=false;
        pinned=locked=false;
        setContentDescription(null);
        setVisibility(INVISIBLE);
    }

    /** Observe the preview's stream so a second finger can still start pinch zoom. */
    public boolean handle(MotionEvent e, int left, int top) {
        if (getVisibility()!=VISIBLE || low>=high || slider.half <= 0) return false;
        switch(e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                float x = e.getX() + left, y = e.getY() + top;
                candidate = touchesLock(x, y) || slider.hit(x, y)
                        || (Math.abs(x - cx) < 42*d && Math.abs(y - cy) < 42*d);
                if (candidate) {
                    if (rotation != null) rotation.cancel();
                    removeCallbacks(hide);
                    removeCallbacks(dim);animate().cancel();setAlpha(1f);
                    startX=e.getX();
                    startY=e.getY();
                    startIndex=index;
                }
                return false;
            case MotionEvent.ACTION_MOVE:
                if (!candidate) return false;
                float dy = slider.upward(e.getX() - startX, e.getY() - startY);
                if (!dragging && Math.abs(dy)<=ViewConfiguration.get(getContext()).getScaledTouchSlop()) return false;
                dragging=adjusted=true;
                int next=Math.max(low,Math.min(high,startIndex+Math.round(dy*(high-low)/(2*slider.half))));
                if (next!=index) { index=next; listener.change(next); }
                invalidate();
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (candidate && pinned) { candidate=false; turnSlider(true); soften(); }
                candidate=dragging=false;
                dismissTransient();
                return false;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                boolean consumed=dragging;
                if (candidate && !pinned) postDelayed(hide,2000);
                if (candidate) turnSlider(true);
                candidate=dragging=false;
                if(pinned)soften();
                return consumed;
            default: return false;
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        long age=SystemClock.uptimeMillis()-shown;
        float t=Math.min(1,age/110f);
        float radius=34*d*(1+.20f*(1-t)*(1-t));
        float arm=13*d;
        pen.setColor(0xffffce16);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(1.45f*d);
        pen.setStrokeJoin(Paint.Join.ROUND);
        pen.setShadowLayer(d,0,0,0x99000000);
        canvas.save();
        canvas.translate(cx,cy);
        for(int i=0;i<4;i++){
            corner.reset();
            corner.moveTo(-radius,-radius+arm);
            corner.lineTo(-radius,-radius);
            corner.lineTo(-radius+arm,-radius);
            canvas.drawPath(corner,pen);
            canvas.rotate(90);
        }
        canvas.restore();
        if (locked) {
            canvas.save();
            canvas.translate(cx,cy);
            pen.clearShadowLayer();
            pen.setStyle(Paint.Style.FILL);
            pen.setColor(0xd9222222);
            canvas.drawCircle(0,0,10*d,pen);
            pen.setColor(0xffffce16);
            canvas.drawRoundRect(-4.5f*d,-d,4.5f*d,5.2f*d,1.2f*d,1.2f*d,pen);
            pen.setStyle(Paint.Style.STROKE);
            pen.setStrokeWidth(1.6f*d);
            canvas.drawRoundRect(-2.8f*d,-5.7f*d,2.8f*d,2*d,2.8f*d,2.8f*d,pen);
            canvas.restore();
        }
        if (low<high && (age>=300 || adjusted)) {
            canvas.save();
            canvas.translate(slider.x,slider.y);
            canvas.rotate(slider.angle);
            float y = slider.half - 2*slider.half*(index-low)/(high-low);
            int size=Math.round(10.9f*d);
            if (adjusted) {
                pen.setAlpha(Math.round(255*slider.opacity));
                pen.setStrokeWidth(d);
                if(y-size > -slider.half) canvas.drawLine(0,-slider.half,0,y-size,pen);
                if(y+size < slider.half) canvas.drawLine(0,y+size,0,slider.half,pen);
            }
            float fade = adjusted ? 1f : Math.min(1f, (age - 300) / 150f);
            sun.setAlpha(Math.round(255 * slider.opacity * fade));
            canvas.translate(0, y);
            sun.setStyle(Paint.Style.FILL);
            canvas.drawCircle(0, 0, size * .39f, sun);
            sun.setStyle(Paint.Style.STROKE);
            sun.setStrokeWidth(1.45f * d);
            for (int i=0; i<8; i++) {
                canvas.drawLine(0, -size * .62f, 0, -size * .88f, sun);
                canvas.rotate(45);
            }
            canvas.restore();
        }
        if(age<450)postInvalidateOnAnimation();
    }
    @Override protected void onDetachedFromWindow(){dismiss();super.onDetachedFromWindow();}
}
