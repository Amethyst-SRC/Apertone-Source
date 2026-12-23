package com.miuicam.recorder.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/** A scalable white disc and a faint concentric ring for stills during recording. */
public class SnapButton extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private boolean busy;
    private Runnable onSnap;

    public SnapButton(Context c) {
        this(c, null);
    }

    public SnapButton(Context c, AttributeSet a) {
        super(c, a);

        setClickable(true);
        setFocusable(true);
        setContentDescription("拍照");
    }

    @Override
    public boolean performClick() {
        super.performClick();
        if (onSnap != null) {
            onSnap.run();
        }
        return true;
    }

    /** Fired on tap; the host runs the still capture. */
    public void setOnSnap(Runnable r) {
        onSnap = r;
    }

    /** Keep the disc steady while the previous JPEG is being written. */
    public void setBusy(boolean b) {
        if (busy != b) {
            busy = b;
            setEnabled(!b);
        }
    }

    public boolean isBusy() {
        return busy;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float cx = getWidth() * .5f, cy = getHeight() * .5f;
        float radius = Math.min(cx, cy);
        if (radius <= 0) return;
        // A single translucent backing disc meets the solid centre at every density.
        paint.setColor(0x20ffffff);
        canvas.drawCircle(cx, cy, radius * (120f / 121f), paint);
        paint.setColor(0xffffffff);
        canvas.drawCircle(cx, cy, radius * (93f / 121f), paint);
    }
}
