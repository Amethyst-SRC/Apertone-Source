package com.miuicam.recorder.settings;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.Switch;

public final class SettingsSwitch extends CompoundButton {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int off, on, thumb, border;
    private float position;
    private android.animation.ValueAnimator motion;

    public SettingsSwitch(Context context, boolean checked, int off, int on) {
        this(context,checked,off,on,true);
    }

    public SettingsSwitch(Context context, boolean checked, int off, int on, boolean ensureContrast) {
        super(context);
        this.off = off;
        this.on = on;
        thumb = ensureContrast ? CameraPalette.switchThumb(on) : 0xffffffff;
        border = ensureContrast ? CameraPalette.switchBorder(on, context.getColor(com.miuicam.recorder.R.color.settings_surface)) : 0;
        setClickable(true);
        setFocusable(true);
        setChecked(checked);
    }

    private float dp(float value) { return getResources().getDisplayMetrics().density * value; }

    @Override public CharSequence getAccessibilityClassName() { return Switch.class.getName(); }

    @Override public void setChecked(boolean checked) {
        boolean changed = checked != isChecked();
        super.setChecked(checked);
        if (!changed) return;
        if (motion != null) motion.cancel();
        float target = checked ? 1 : 0;
        if (!isLaidOut()) {
            position = target;
            invalidate();
            return;
        }
        motion = android.animation.ValueAnimator.ofFloat(position, target);
        motion.setDuration(190);
        motion.setInterpolator(new android.view.animation.DecelerateInterpolator(1.4f));
        motion.addUpdateListener(a -> {
            position = (float)a.getAnimatedValue();
            invalidate();
        });
        motion.start();
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = dp(24), top = (getHeight() - h) / 2;
        paint.setColor(CameraPalette.blend(off, on, position));
        canvas.drawRoundRect(0, top, w, top + h, h / 2, h / 2, paint);
        if (border != 0 && position > 0) {
            paint.setColor(border);
            paint.setAlpha(Math.round(position * 255));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            canvas.drawRoundRect(dp(.5f), top, w - dp(.5f), top + h, h / 2, h / 2, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        paint.setColor(CameraPalette.blend(0xffffffff, thumb, position));
        float progress = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? 1 - position : position;
        canvas.drawCircle(h / 2 + (w - h) * progress, top + h / 2, h / 2 - dp(4), paint);
    }

    @Override protected void onDetachedFromWindow() {
        if (motion != null) motion.cancel();
        position = isChecked() ? 1 : 0;
        super.onDetachedFromWindow();
    }
}

