package com.miuicam.recorder.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;

/** Recording control with two centered, round-ended strokes. */
public class PauseButton extends View {

    private final Drawable container;
    private final Paint bars = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final float iconSize;

    private boolean paused;
    private Runnable onToggle;

    public PauseButton(Context c) {
        this(c, null);
    }

    public PauseButton(Context c, AttributeSet a) {
        super(c, a);

        container = c.getResources().getDrawable(
                com.miuicam.recorder.R.drawable.pause_circle_container, null);
        bars.setColor(0xffffffff);
        bars.setStrokeCap(Paint.Cap.ROUND);
        iconSize = c.getResources().getDimension(
                com.miuicam.recorder.R.dimen.pause_icon_size);

        setClickable(true);
        setFocusable(true);
        setContentDescription("暂停");
    }

    @Override
    public boolean performClick() {
        super.performClick();
        if (onToggle != null) {
            onToggle.run();
        }
        return true;
    }

    /** Fired on tap; the host decides what pausing means. */
    public void setOnToggle(Runnable r) {
        onToggle = r;
    }

    /** Keep the visible icon stable and update the accessibility action. */
    public void setPaused(boolean p) {
        if (paused != p) {
            paused = p;
            setContentDescription(p ? "继续" : "暂停");
            invalidate();
        }
    }

    public boolean isPaused() {
        return paused;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        float cx = w / 2f;
        float cy = h / 2f;

        // Circular container. The oval shape cannot be anything but a circle
        // inside a square view, which is why the acceptance criterion "width equal
        // to height, corner radius equal to radius" is satisfied structurally
        // rather than numerically.
        int d = Math.min(w, h);
        int left = Math.round(cx - d / 2f);
        int top = Math.round(cy - d / 2f);
        container.setBounds(left, top, left + d, top + d);
        container.draw(canvas);

        float unit = Math.min(d, iconSize) / 32f;
        bars.setStrokeWidth(2.8f * unit);
        float offset = 3.15f * unit, half = 4.8f * unit;
        canvas.drawLine(cx - offset, cy - half, cx - offset, cy + half, bars);
        canvas.drawLine(cx + offset, cy - half, cx + offset, cy + half, bars);
    }
}
