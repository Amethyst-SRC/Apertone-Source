package com.miuicam.recorder.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.animation.ValueAnimator;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import java.util.Locale;

/** Thumb-operated arc dial, anchored to the bottom edge of the viewfinder. */
public final class ZoomCapsule extends View {
    public interface OnZoomPicked { void onZoomPicked(float ratio); }
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    public interface DialListener {
        void onDialChanged(float opacity, String readout);
    }
    public static final int HUD_BACKGROUND = ZoomTrack.ZOOM_TRACK_SCRIM;
    public static final int DIAL_COLOR = 0x5d000000;
    private final Runnable collapse = () -> animateDial(false);
    private final Runnable longPress = () -> {
        if (this.pressedHere && !this.expanded) {
            held = true;
            animateDial(true);
        }
    };
    private ValueAnimator animation,tween;
    // ratio follows the camera ramp. Only the collapsed badge and its spoken label use tapTarget.
    private ValueAnimator tapMotion;
    private float tapTarget;
    private float shownRatio() { return tapMotion == null ? ratio : tapTarget; }
    private float[] nativeStops={};
    private final ZoomTrack track = new ZoomTrack();
    private String[] labels = {};
    private String selectedLabel = "1×";
    private String display="1";
    private int labelIndex=Integer.MIN_VALUE;
    private final Runnable dispatchZoom=()->{scheduled=false;if(this.picked!=null)this.picked.onZoomPicked(this.ratio);};
    private boolean scheduled;
    public void setNativeStops(float[] values){
        nativeStops=values;
        labels=new String[values.length];
        for(int i=0;i<values.length;i++)labels[i]=label(values[i]);
        requestLayout();invalidate();
    }
    private void interrupt() { cancelTween(); updateLabel(); }
    private void cancelTween() {
        if(tween!=null){tween.cancel();tween=null;}
        badgeOffset=0;
        if (tapMotion != null) {
            ValueAnimator old = tapMotion;
            tapMotion = null;
            old.cancel();
        }
    }
    private float badgeOffset;
    private int closestStop(){
        float shown=shownRatio();
        int closest=0;
        for(int i=1;i<nativeStops.length;i++)
            if(Math.abs(shown-nativeStops[i])<Math.abs(shown-nativeStops[closest]))closest=i;
        return closest;
    }
    private void selectStop(int index) {
        float offset = (closestStop() - index) * track.step + badgeOffset;
        cancelTween();
        tapTarget = Math.max(minimum, Math.min(maximum, nativeStops[index]));
        if (ratio != tapTarget) {
            tapMotion = ValueAnimator.ofFloat(ratio, tapTarget);
            tapMotion.setDuration(270);
            tapMotion.setInterpolator(new android.view.animation.LinearInterpolator());
            tapMotion.addUpdateListener(a -> pick((float)a.getAnimatedValue()));
            tapMotion.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator animator) {
                    if (tapMotion != animator) return;
                    pick(tapTarget);
                    tapMotion = null;
                    updateLabel();
                }
            });
            updateLabel();
            tapMotion.start();
        } else updateLabel();
        if (offset == 0) return;
        tween = ValueAnimator.ofFloat(offset, 0f);
        tween.setDuration(180);
        tween.setInterpolator(new DecelerateInterpolator(1.5f));
        tween.addUpdateListener(a -> { badgeOffset=(float)a.getAnimatedValue(); invalidate(); });
        tween.start();
    }
    private void glide(float value){
        interrupt();
        tween=ValueAnimator.ofFloat(ratio,Math.max(minimum,Math.min(maximum,value)));
        tween.setDuration(270);
        tween.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        tween.addUpdateListener(a->pick((Float)a.getAnimatedValue()));tween.start();
    }
    public void abort(){interrupt();removeCallbacks(dispatchZoom);scheduled=false;setExpanded(false);}

    private DialListener dialListener;
    private float opacity;
    private float labelRotation;
    private int accent = 0xffe4002b;
    private boolean held, moved, pressedHere, startedOpen;
    private int pointer;
    private float minimum = 1, maximum = 10, ratio = 1;
    private float startX, startRatio;
    private boolean expanded;
    private OnZoomPicked picked;

    public ZoomCapsule(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setFontFeatureSettings("tnum");
        setFocusable(true);
        setClickable(true);
        highlight(1f);
    }

    public void setOnZoomPicked(OnZoomPicked listener) { picked = listener; }
    public boolean isExpanded() { return expanded; }
    public void setRange(float min, float max) {
        // The 05 non-SAT dial begins at 1x on thyme.
        minimum = Math.max(.01f, min);
        maximum = Math.max(minimum, max);
        if (tapMotion != null && (tapTarget < minimum || tapTarget > maximum)) interrupt();
        setRatio(ratio);
    }
    public void syncCamera(float value) {
        // Physical-lens callbacks can report an earlier step while a tap is in flight.
        if (tapMotion == null && !scheduled) setRatio(value);
    }
    public void highlight(float value) {
        cancelTween();
        setRatio(value);
    }
    private void setRatio(float value) {
        ratio = Math.max(minimum, Math.min(value, maximum));
        updateLabel();
    }
    private void updateLabel() {
        int tenth=Math.round(shownRatio()*10);
        if(labelIndex!=tenth){
            labelIndex=tenth;display=label(tenth/10f);selectedLabel=display+"×";
            setContentDescription(display+"倍变焦");
        }
        invalidate();
    }
    public void setDialListener(DialListener listener) { dialListener = listener; }

    public void setAccentColor(int color) {
        accent = color;
        invalidate();
    }

    public void setLabelRotation(float degrees) {
        if (labelRotation == degrees) return;
        labelRotation = degrees;
        invalidate();
    }

    private void updateDial(float value) {
        opacity = value;
        setAlpha(value);
        setScaleX(.8f + .2f * value);
        setScaleY(.8f + .2f * value);
        if (dialListener != null)
            dialListener.onDialChanged(value, moved ? display + "x" : "");
    }

    public void setExpanded(boolean open) {
        removeCallbacks(longPress);
        removeCallbacks(collapse);
        if (open) { animateDial(true); scheduleCollapse(); }
        else {
            cancelMotion();
            pressedHere = false;
            finishClose();
        }
    }

    private void cancelMotion() {
        if (animation != null) {
            animation.removeAllListeners();
            animation.cancel();
            animation = null;
        }
    }

    private void finishClose() {
        expanded = false;
        moved = false;
        updateDial(0f);
        setAlpha(1f);
        setScaleX(1f);
        setScaleY(1f);
        requestLayout();
        invalidate();
    }

    private void scheduleCollapse() {
        removeCallbacks(collapse);
        if (expanded && !pressedHere) postDelayed(collapse, 3000);
    }

    private void animateDial(boolean opening) {
        cancelMotion();
        if (opening && !expanded) {
            interrupt();
            startRatio = ratio;
            expanded = true;
            requestLayout();
            updateDial(0f);
        }
        animation = ValueAnimator.ofFloat(opacity, opening ? 1f : 0f);
        animation.setInterpolator(new DecelerateInterpolator(1.5f));
        animation.setDuration(opening ? 400 : 150);
        animation.addUpdateListener(a -> updateDial((float)a.getAnimatedValue()));
        animation.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                animation = null;
                if (!opening) finishClose();
            }
        });
        animation.start();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        setPivotX(w / 2f);
        setPivotY(h);
    }

    @Override protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w);
        int compact=track.measure(width,density,nativeStops.length);
        setMeasuredDimension(expanded ? width : compact,
                expanded ? MeasureSpec.getSize(h) : Math.round(60 * density));
    }

    private static String label(float v) {
        return Math.abs(v - Math.round(v)) < .01f ? Integer.toString(Math.round(v))
                : String.format(Locale.US, "%.1f", v);
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), cx = w / 2;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(expanded ? DIAL_COLOR : 0x55000000);
        if (!expanded) {
            float radius=track.radius;
            paint.setTextSize(Math.min(CameraUi.readoutPx(getResources()),radius*.69f));
            int n=Math.max(1,nativeStops.length),closest=closestStop();
            track.draw(c,h/2,closest,badgeOffset);
            for(int i=0;i<n;i++){
                float x=track.center(i);
                boolean selected=i==closest;
                paint.setColor(selected?accent:-1);
                String text=selected?selectedLabel:labels[i];
                float normal=paint.getTextSize(),width=CameraDigits.measure(this,paint,text);
                if(width>1.56f*radius)paint.setTextSize(normal*1.56f*radius/width);
                drawLabel(c,text,x,h/2);
                paint.setTextSize(normal);
            }
            return;
        }
        float r = (cx * cx + h * h) / (2 * h);
        c.drawCircle(cx, r, r, paint);
        paint.setTextSize(12 * density);
        float selectedPosition = position(ratio);
        // 05 draws ten equal divisions from 1x to 2x. Beyond 2x the
        // divisions become a continuous light band with labelled major stops.
        float startAngle = (position(2f) - selectedPosition) * DEGREES_PER_STOP;
        float endAngle = (position(maximum) - selectedPosition) * DEGREES_PER_STOP;
        if (endAngle > startAngle) {
            float mid = r - 12 * density;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(16 * density);
            paint.setColor(0x44ffffff);
            c.drawArc(cx-mid,r-mid,cx+mid,r+mid,-90+startAngle,endAngle-startAngle,false,paint);
            paint.setStyle(Paint.Style.FILL);
        }
        for (int i = (int)Math.ceil(minimum*10); i <= 20; i++) {
            float value = i / 10f;
            if (value >= minimum && value <= maximum)
                drawTick(c, cx, r, selectedPosition, value, i % 10 == 0);
        }
        for (float value=3;value<maximum;value = value == 3 ? 4 : value * 2)
            drawTick(c,cx,r,selectedPosition,value,true);
        if(maximum>2)drawTick(c,cx,r,selectedPosition,maximum,true);
        for(float stop:nativeStops){
            float angle=(position(stop)-selectedPosition)*DEGREES_PER_STOP;
            if(Math.abs(angle)>65)continue;
            c.save();c.rotate(angle,cx,r);paint.setColor(accent);paint.setStrokeWidth(2*density);
            c.drawLine(cx,4*density,cx,24*density,paint);c.restore();
        }
        paint.setColor(accent);
        paint.setStrokeWidth(2*density);
        c.drawLine(cx, 4*density, cx, 20*density, paint);
    }

    private static final float DEGREES_PER_STOP = 36f;

    private float position(float value) {
        if (value <= 2f) return value - 1f;
        return (float)(Math.log(value) / Math.log(2));
    }
    private float valueAt(float position) {
        return position <= 1f ? 1f + position : (float)Math.pow(2,position);
    }

    private void drawTick(Canvas c,float cx,float r,float selected,float value,boolean major) {
        float angle=(position(value)-selected)*DEGREES_PER_STOP;
        if(value<minimum||value>maximum||Math.abs(angle)>65)return;
        c.save();
        c.rotate(angle,cx,r);
        paint.setColor(major?-1:0x77ffffff);
        paint.setStrokeWidth(density);
        c.drawLine(cx,5*density,cx,20*density,paint);
        if (major) {
            float y=42*density+(paint.ascent()+paint.descent())/2;
            c.rotate(-angle,cx,y);drawLabel(c,label(value),cx,y);
        }
        c.restore();
    }

    private void drawLabel(Canvas canvas, String text, float x, float y) {
        int saved = canvas.save();
        canvas.rotate(labelRotation, x, y);
        CameraDigits.draw(this,canvas,paint,text,x,y - (paint.ascent() + paint.descent()) / 2);
        canvas.restoreToCount(saved);
    }
    public void scaleBy(float factor) { interrupt();pick(ratio * factor); }

    private void pick(float value) {
        float next = Math.max(minimum, Math.min(value, maximum));
        if (next == ratio) return;
        setRatio(next);
        if(!scheduled){scheduled=true;postOnAnimation(dispatchZoom);}
    }

    @Override public boolean performClick() {
        super.performClick();
        setExpanded(!expanded);
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            // A rapid second tap must not expose the current intermediate ratio.
            if (tapMotion == null) interrupt();
            pressedHere = true;
            held = moved = false;
            startedOpen = expanded;
            pointer = e.getPointerId(0);
            startX = e.getRawX();
            startRatio = ratio;
            removeCallbacks(collapse);
            if (expanded && opacity < 1f) animateDial(true);
            if (!expanded) postDelayed(longPress, 500);
            return true;
        }
        if (!pressedHere) return true;
        if (action == MotionEvent.ACTION_POINTER_UP && e.getPointerId(e.getActionIndex()) == pointer)
            action = MotionEvent.ACTION_CANCEL;
        int index = e.findPointerIndex(pointer);
        if (index < 0) action = MotionEvent.ACTION_CANCEL;
        if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
            float rawX = e.getRawX() + e.getX(index) - e.getX();
            float dx = startX - rawX;
            if (Math.abs(dx) > ViewConfiguration.get(getContext()).getScaledTouchSlop()) {
                moved = true;
                removeCallbacks(longPress);
                if (!expanded) animateDial(true);
            }
            if (expanded && moved) {
                int span = ((View)getParent()).getWidth();
                pick(valueAt(position(startRatio) + dx / (span * .45f)));
                updateDial(opacity);
            }
            if (action == MotionEvent.ACTION_UP) {
                pressedHere = false;
                removeCallbacks(longPress);
                if (!held && !moved) {
                    if(!startedOpen && nativeStops.length>1){
                        int id=track.index(e.getX(index),nativeStops.length);
                        selectStop(id);
                    }else if (!startedOpen) performClick();
                    else {
                        float cx = getWidth()/2f, h = getHeight();
                        float radius = (cx*cx+h*h)/(2*h);
                        double angle = Math.toDegrees(Math.atan2(e.getX(index)-cx, radius-e.getY(index)));
                        glide(valueAt(position(startRatio) + (float)angle / DEGREES_PER_STOP));
                    }
                }
                scheduleCollapse();
            }
        } else if (action == MotionEvent.ACTION_CANCEL) {
            pressedHere = false;
            removeCallbacks(longPress);
            scheduleCollapse();
        }
        return true;
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(
                AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_FLOAT, minimum, maximum, ratio));
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
    }

    @Override public boolean performAccessibilityAction(int action, android.os.Bundle args) {
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD || action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) {
            interrupt();
            pick(ratio + (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ? .1f : -.1f));
            return true;
        }
        return super.performAccessibilityAction(action, args);
    }
    @Override protected void onDetachedFromWindow() {
        abort();
        super.onDetachedFromWindow();
    }
}
