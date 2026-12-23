package com.miuicam.recorder.settings;

import android.content.Context;
import android.graphics.*;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.SeekBar;

/** Hue starts at the top. Most of the radius is soft, with full chroma at the edge. */
final class ColorWheel extends View {
    interface Listener { void onColor(float hue, float saturation); }

    private final Paint spectrum = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density = getResources().getDisplayMetrics().density;
    private final Listener listener;
    private float cx, cy, radius, hue, saturation;
    private int color;
    private float knobDistance;

    private static float chroma(float r) {
        float square = r * r;
        float sixth = square * square * square;
        return .68f * square + .32f * sixth * sixth;
    }

    ColorWheel(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setContentDescription("色盘，左右调节色相，上下调节饱和度");
        setFocusable(true);
        setClickable(true);
    }

    void setColor(float hue, float saturation, int color) {
        this.hue = hue;
        this.saturation = saturation;
        float lo = 0, hi = 1;
        for (int i = 0; i < 13; i++) {
            float mid = (lo + hi) / 2;
            if (chroma(mid) < saturation) lo = mid;
            else hi = mid;
        }
        knobDistance = (lo + hi) / 2;
        this.color = color;
        invalidate();
    }

    static SweepGradient spectrum(float cx, float cy) {
        int[] colors = new int[13];
        float[] hsv = {0, 1, 1};
        for (int i = 0; i < colors.length; i++) {
            hsv[0] = (630 - i * 30) % 360;
            colors[i] = Color.HSVToColor(hsv);
        }
        return new SweepGradient(cx, cy, colors, null);
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        cx = w / 2f;
        cy = h / 2f;
        radius = Math.max(1, Math.min(cx, cy) - 19 * density);
        spectrum.setShader(spectrum(cx, cy));
        int[] whites = new int[33];
        for (int i = 0; i < whites.length; i++) {
            float distance = i / 32f;
            whites[i] = Color.argb(Math.round(255 * (1 - chroma(distance))), 255, 255, 255);
        }
        fade.setShader(new RadialGradient(cx, cy, radius, whites, null, Shader.TileMode.CLAMP));
    }

    @Override protected void onDraw(Canvas canvas) {
        canvas.drawCircle(cx, cy, radius, spectrum);
        canvas.drawCircle(cx, cy, radius, fade);
        double angle = Math.toRadians(270 - hue);
        float distance = radius * knobDistance;
        float x = cx + distance * (float)Math.cos(angle);
        float y = cy + distance * (float)Math.sin(angle);
        drawKnob(canvas, knob, x, y, color, density, isPressed() ? 18 : 16);
    }

    static void drawKnob(Canvas c, Paint p, float x, float y, int color, float d, float size) {
        p.setColor(0x16000000);
        c.drawCircle(x, y + d, (size + 1.8f) * d, p);
        p.setColor(0x24000000);
        c.drawCircle(x, y, (size + .6f) * d, p);
        p.setColor(Color.WHITE);
        c.drawCircle(x, y, size * d, p);
        p.setColor(0x1e000000);
        c.drawCircle(x, y, (size - 3) * d, p);
        p.setColor(color);
        c.drawCircle(x, y, (size - 3.5f) * d, p);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        float x = event.getX() - cx, y = event.getY() - cy;
        float distance = (float)Math.hypot(x, y);
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (distance > radius + density * 16) return false;
            getParent().requestDisallowInterceptTouchEvent(true);
            setPressed(true);
        }
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
            float d = distance <= density * 4 ? 0 : Math.min(1, distance / radius);
            listener.onColor(d == 0 ? hue : (630 - (float)Math.toDegrees(Math.atan2(y, x))) % 360, chroma(d));
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            getParent().requestDisallowInterceptTouchEvent(false);
            setPressed(false);
            invalidate();
            if (action == MotionEvent.ACTION_UP) performClick();
        }
        return true;
    }

    @Override public boolean performClick() { super.performClick(); return true; }

    @Override public boolean onKeyDown(int code, KeyEvent event) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: listener.onColor((hue + 355) % 360, saturation); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: listener.onColor((hue + 5) % 360, saturation); return true;
            case KeyEvent.KEYCODE_DPAD_UP: listener.onColor(hue, Math.min(1, saturation + .05f)); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: listener.onColor(hue, Math.max(0, saturation - .05f)); return true;
            default: return super.onKeyDown(code, event);
        }
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(SeekBar.class.getName());
        info.setScrollable(true);
        info.setText("色相 " + Math.round(hue) + "°，饱和度 " + Math.round(saturation * 100) + "%");
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        info.addAction(new AccessibilityNodeInfo.AccessibilityAction(android.R.id.button1, "增加饱和度"));
        info.addAction(new AccessibilityNodeInfo.AccessibilityAction(android.R.id.button2, "降低饱和度"));
    }

    @Override public boolean performAccessibilityAction(int action, Bundle data) {
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) return onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, null);
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) return onKeyDown(KeyEvent.KEYCODE_DPAD_LEFT, null);
        if (action == android.R.id.button1) return onKeyDown(KeyEvent.KEYCODE_DPAD_UP, null);
        if (action == android.R.id.button2) return onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN, null);
        return super.performAccessibilityAction(action, data);
    }

    /** Keep native keyboard, accessibility and progress handling for both gradients. */
    static final class Ramp extends SeekBar {
        private final float d = getResources().getDisplayMetrics().density;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private LinearGradient gradient;
        private int endColor;

        Ramp(Context context, String label, Runnable activate) {
            super(context);
            setContentDescription(label);
            setMax(255);
            setLayoutDirection(LAYOUT_DIRECTION_LTR);
            setBackground(null);
            setThumb(null);
            setPadding(Math.round(13 * d), 0, Math.round(13 * d), 0);
            setOnSeekBarChangeListener(new OnSeekBarChangeListener() {
                @Override public void onStartTrackingTouch(SeekBar bar) { activate.run(); }
                @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {
                    if (user) activate.run();
                }
                @Override public void onStopTrackingTouch(SeekBar bar) {}
            });
        }

        void setEndColor(int color) {
            if (endColor != color) {
                endColor = color;
                gradient = null;
                invalidate();
            }
        }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            super.onSizeChanged(w, h, oldW, oldH);
            gradient = null;
        }

        @Override protected void onDraw(Canvas c) {
            float x = getPaddingLeft(), right = getWidth() - getPaddingRight(), y = getHeight() / 2f;
            if (right <= x) return;
            if (gradient == null) gradient = new LinearGradient(x, 0, right, 0, Color.BLACK, endColor, Shader.TileMode.CLAMP);
            paint.setColor(0x26000000);
            c.drawRoundRect(x - 6*d, y - 6*d, right + 6*d, y + 6*d, 6*d, 6*d, paint);
            paint.setColor(Color.WHITE);
            paint.setShader(gradient);
            c.drawRoundRect(x - 5.5f*d, y - 5.5f*d, right + 5.5f*d, y + 5.5f*d, 6*d, 6*d, paint);
            paint.setShader(null);
            if (!isSelected()) return;
            float progress = getProgress() / 255f;
            drawKnob(c, paint, x + (right - x) * progress, y,
                    CameraPalette.blend(Color.BLACK, endColor, progress), d, 11);
        }
    }
}
