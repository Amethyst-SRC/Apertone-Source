package com.miuicam.recorder.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;

/** The same camera-switch glyph is used by the live control and palette preview. */
public class SwitchCameraButton extends View {

    private final Drawable art;

    private boolean front;
    private Runnable onSwitch;

    public SwitchCameraButton(Context c) {
        this(c, null);
    }

    public SwitchCameraButton(Context c, AttributeSet a) {
        super(c, a);

        art = c.getResources().getDrawable(
                com.miuicam.recorder.R.drawable.ic_recorder_switch, null);

        setClickable(true);
        setFocusable(true);
        setContentDescription("前后置切换,后置");
    }

    /** Reflected state only; the reference uses one glyph for both cameras. */
    public void setFront(boolean isFront) {
        if (front != isFront) {
            front = isFront;
            setContentDescription(isFront ? "前后置切换,前置" : "前后置切换,后置");
            invalidate();
        }
    }

    public boolean isFront() {
        return front;
    }

    public void setOnSwitch(Runnable r) {
        onSwitch = r;
    }

    @Override
    public boolean performClick() {
        super.performClick();
        if (onSwitch != null) {
            onSwitch.run();
        }
        return true;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (art == null) {
            return;
        }
        int w = getWidth();
        int h = getHeight();

        int side = Math.min(w, h);
        int left = Math.round((w - side) / 2f);
        int top = Math.round((h - side) / 2f);

        art.setBounds(left, top, left + side, top + side);
        art.draw(canvas);
    }
}
