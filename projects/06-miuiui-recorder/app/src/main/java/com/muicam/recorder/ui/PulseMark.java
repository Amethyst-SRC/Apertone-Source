package com.miuicam.recorder.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/**
 * A rotationally asymmetric mark whose only job is to make the recording pulse
 * animation visible.
 *
 * <h3>Why this View exists at all</h3>
 * The reference drives its recording pulse with {@code a8.xml}: a
 * {@code <rotate>} from 0 to 359 degrees, 2000 ms, {@code repeatCount=infinite}.
 * A rotation is only observable on something that is not rotationally
 * symmetric. Two failed attempts are worth recording:
 *
 * <ol>
 *   <li>Applied to {@link ShutterButton}: invisible. Its {@code onDraw} paints
 *       concentric circles, which map onto themselves under rotation, so the
 *       measured frame-to-frame difference was 0.27-1.07 -- noise.</li>
 *   <li>Applied to {@link RecorderHud}: visible, but catastrophically wrong in a
 *       different way -- the HUD <em>is</em> the timer text, so the timer
 *       rendered permanently tilted and, because the animation is infinite,
 *       {@code clearAnimation()} never restored it.</li>
 * </ol>
 *
 * <p>So the pulse gets its own View: a small arc plus a dot, drawn off-centre so
 * rotation is plainly visible, and containing no text that could be spoiled.
 * Hiding this View discards any transform it held.
 */
public class PulseMark extends View {

    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.RectF oval = new android.graphics.RectF();

    public PulseMark(Context c) {
        this(c, null);
    }

    public PulseMark(Context c, AttributeSet a) {
        super(c, a);
        float density = c.getResources().getDisplayMetrics().density;
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeWidth(2.5f * density);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        arcPaint.setColor(0xFFFF3B30);
        dotPaint.setStyle(Paint.Style.FILL);
        dotPaint.setColor(0xFFFF3B30);
        setContentDescription("录制中");
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float density = getResources().getDisplayMetrics().density;
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float r = Math.min(cx, cy) - 2f * density;

        // A 240-degree arc (leaving a visible gap) plus a dot at the arc's start.
        oval.set(cx - r, cy - r, cx + r, cy + r);
        canvas.drawArc(oval, -90f, 240f, false, arcPaint);

        // The dot sits ON the arc, not at the centre, so the mark has no
        // rotational symmetry and the pulse is measurable.
        double a = Math.toRadians(-90.0);
        canvas.drawCircle((float) (cx + r * Math.cos(a)),
                (float) (cy + r * Math.sin(a)), 2.5f * density, dotPaint);
    }
}
