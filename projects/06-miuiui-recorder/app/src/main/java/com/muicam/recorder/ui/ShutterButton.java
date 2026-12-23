package com.miuicam.recorder.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.util.AttributeSet;
import android.view.View;

/**
 * The shutter key: a translucent white ring with a coloured shape inside.
 *
 * <h3>Three inner shapes, one per state</h3>
 * <ol>
 *   <li>actually recording      -&gt; red rounded square (the STOP affordance)</li>
 *   <li>video mode  -&gt; red disc at rest</li>
 *   <li>everything else         -&gt; white circle</li>
 * </ol>
 *
 * <h3>No progress arc</h3>
 * The ring is UNIFORMLY white in every reference frame, including mid-recording.
 * An earlier round added a sweeping arc "because MIUI has one"; zooming into
 * {@code work/ref/miui_thyme/m_video_recording.png} shows no arc at all. Every
 * trace of it (paint, field, setter, callback) has been removed rather than
 * recoloured, and the acceptance test is now a pixel diff of the ring band
 * between a 10 s and a 30 s recording, which must be exactly 0.
 */
public class ShutterButton extends View {

    /** Ring and inner disc sizes, in px, from the reference. */
    private final float ringDiameter;
    private final float innerDiameter;
    private final float strokeWidth;

    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint innerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    /**
     * Red rounded square for the recording state, from {@code res/drawable}.
     *
     * <p>The corner radius lives in the drawable's {@code <corners
     * android:radius="@dimen/shutter_stop_corner">}, so the geometry is the
     * platform's arc implementation and not a number passed in. Every hand-typed
     * radius so far has been wrong: 8 dp turned a 54 px square into a circle,
     * then 1.5 dp gave 4 px instead of 9.
     */
    private final android.graphics.drawable.Drawable stopShape;

    private boolean recording;
    private float innerScale = 1f;
    private android.animation.ValueAnimator pressAnimation;

    /**
     * True when the CURRENT MODE draws a red dot even before recording.
     *
     * <p>Measured on work/ref/miui_thyme/: video shows a red
     * dot at rest (red_px ~20100, white_px <1900), while photo / pro /
     * portrait show a white circle (white_px 21722, red_px 0). This is the
     * mode, not the recording state.
     */
    private int idleFill = android.graphics.Color.WHITE;
    private int accent = 0xffe4002b;
    private android.animation.ValueAnimator fillAnimation;
    private boolean modeRedDot;

    /** Callback fired once, on release. */
    public interface OnShutterListener {
        void onShutter();
    }

    private OnShutterListener listener;

    public ShutterButton(Context c) {
        this(c, null);
    }

    public ShutterButton(Context c, AttributeSet a) {
        super(c, a);
        ringDiameter = c.getResources().getDimension(
                com.miuicam.recorder.R.dimen.shutter_diameter);
        innerDiameter = c.getResources().getDimension(
                com.miuicam.recorder.R.dimen.shutter_inner_diameter);
        strokeWidth = c.getResources().getDimension(
                com.miuicam.recorder.R.dimen.shutter_stroke);

        stopShape = c.getResources().getDrawable(
                com.miuicam.recorder.R.drawable.shutter_stop_square, null);

        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setColor(0xFFFFFFFF);
        ringPaint.setStrokeWidth(strokeWidth);

        innerPaint.setStyle(Paint.Style.FILL);
        innerPaint.setColor(0xFFFFFFFF);

        setClickable(true);
        setFocusable(true);
        // Required by the M5 gate: every interactive control carries one, so a
        // uiautomator dump can find the shutter without guessing coordinates.
        setContentDescription("\u5feb\u95e8");
    }

    public void setOnShutterListener(OnShutterListener l) {
        listener = l;
    }

    /**
     * @param red true for video (red dot at rest), false for the
     *            photo-like modes (white circle at rest)
     */
    public void setModeRedDot(boolean red, boolean animate) {
        if (modeRedDot == red) return;
        modeRedDot = red;
        if (fillAnimation != null) fillAnimation.cancel();
        int target = red ? accent : 0xffffffff;
        if (animate) {
            fillAnimation = android.animation.ValueAnimator.ofFloat(0f, 1f);
            int start = idleFill;
            fillAnimation.setDuration(350);
            fillAnimation.setInterpolator(new android.view.animation.LinearInterpolator());
            fillAnimation.addUpdateListener(a -> {
                float t = (float)a.getAnimatedValue();
                int r = Math.round(((start>>16)&255)*(1-t) + ((target>>16)&255)*t);
                int g = Math.round(((start>>8)&255)*(1-t) + ((target>>8)&255)*t);
                int b = Math.round((start&255)*(1-t) + (target&255)*t);
                idleFill = android.graphics.Color.rgb(r,g,b);
                invalidate();
            });
            fillAnimation.start();
        } else { idleFill = target; invalidate(); }
    }

    public void setAccentColor(int color) {
        if (accent == color) return;
        accent = color;
        if (modeRedDot) {
            if (fillAnimation != null) fillAnimation.cancel();
            idleFill = color;
            invalidate();
        }
    }

    public boolean isModeRedDot() {
        return modeRedDot;
    }

    /**
     * Switching to recording must not stamp over an already-running recording,
     * otherwise the progress-timer teardown fights the paint state.
     */
    public void setRecording(boolean r) {
        if (recording != r) {
            recording = r;
            invalidate();
        }
    }

    public boolean isRecording() {
        return recording;
    }

    @Override public void setPressed(boolean pressed) {
        if (pressed == isPressed()) return;
        super.setPressed(pressed);
        if (pressAnimation != null) pressAnimation.cancel();
        pressAnimation = android.animation.ValueAnimator.ofFloat(innerScale, pressed ? .95f : 1f);
        pressAnimation.setDuration(modeRedDot ? 200 : 50);
        pressAnimation.setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f));
        pressAnimation.addUpdateListener(a -> {
            innerScale = (float)a.getAnimatedValue();
            invalidate();
        });
        pressAnimation.start();
    }

    @Override
    public boolean performClick() {
        super.performClick();
        if (listener != null) {
            listener.onShutter();
        }
        return true;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int want = Math.round(ringDiameter + strokeWidth);
        int w = resolveSize(want, widthSpec);
        int h = resolveSize(want, heightSpec);
        int side = Math.min(w, h);
        setMeasuredDimension(side, side);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float diameter = Math.min(ringDiameter, Math.min(getWidth(), getHeight()));
        float ringR = (diameter - strokeWidth) / 2f;
        float innerR = diameter / ringDiameter * innerDiameter * innerScale / 2f;

        canvas.drawCircle(cx, cy, ringR, ringPaint);

        // Inner shape, in priority order:
        //   1. actually recording      -> red rounded square (stop affordance)
        //   2. mode is video -> red disc at rest (reference behaviour)
        //   3. everything else         -> white circle
        if (recording) {
            // Stop affordance: a red rounded square, 54 px on thyme with a 9 px
            // corner.
            //
            // The corner comes from res/drawable/shutter_stop_square.xml, a
            // <shape> with <corners android:radius="@dimen/shutter_stop_corner">,
            // NOT from a number passed to drawRoundRect. A hand-written radius
            // has drifted three times already (8 dp rendered as a circle on a
            // 54 px square, then 1.5 dp = 4 px, now 3.27 dp = 9 px); the shape
            // resource keeps the radius and the dimens entry as one fact.
            //
            // half = innerR * 0.3375 keeps the 54 px side: 0.3375 * 160 = 54.
            float half = innerR * 0.3375f;
            int side = Math.round(half * 2f);
            int left = Math.round(cx - half);
            int top = Math.round(cy - half);
            stopShape.setBounds(left, top, left + side, top + side);
            stopShape.draw(canvas);
        } else {
            innerPaint.setColor(idleFill);
            canvas.drawCircle(cx, cy, innerR, innerPaint);
            if (com.miuicam.recorder.settings.CameraPalette.darkFill(idleFill)) {
                innerPaint.setStyle(Paint.Style.STROKE);
                innerPaint.setStrokeWidth(strokeWidth * .4f);
                innerPaint.setColor(0x85ffffff);
                canvas.drawCircle(cx, cy, innerR, innerPaint);
                innerPaint.setStyle(Paint.Style.FILL);
            }
        }

    }
}
