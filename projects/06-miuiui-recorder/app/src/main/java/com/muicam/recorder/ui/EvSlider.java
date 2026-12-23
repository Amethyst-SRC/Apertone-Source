package com.miuicam.recorder.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * EV 滑杆（自绘）：小米相机左侧的纵向曝光补偿条。
 *
 * <p>真实生效：值直接转成 {@code CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION}，
 * 取值范围来自 {@code CONTROL_AE_COMPENSATION_RANGE}、
 * 步长来自 {@code CONTROL_AE_COMPENSATION_STEP} —— 不写死 ±2 / ±3，
 * 因为不同 HAL 的支持范围不同。
 *
 * <p>视觉：中点为 0，向上为正。刻度数与范围由 {@link #setRange} 决定。
 */
public class EvSlider extends View {

    public interface OnEvChanged {
        /** @param index HAL 的 integer EV 索引（直接可用于 CaptureRequest） */
        void onEvChanged(int index);
    }

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF track = new RectF();

    private OnEvChanged listener;

    private int minIndex = 0;
    private int maxIndex = 0;
    private int index = 0;
    private float stepEv = 1f;

    private final float density;

    public EvSlider(Context c) {
        this(c, null);
    }

    public EvSlider(Context c, AttributeSet a) {
        super(c, a);
        density = c.getResources().getDisplayMetrics().density;
        trackPaint.setStyle(Paint.Style.FILL);
        trackPaint.setColor(0x55FFFFFF);
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(0xCCFFFFFF);
        thumbPaint.setStyle(Paint.Style.FILL);
        thumbPaint.setColor(0xFFFFFFFF);
        textPaint.setColor(0xFFFFFFFF);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(10f * density);
        setClickable(true);
    }

    public void setOnEvChanged(OnEvChanged l) {
        this.listener = l;
    }

    /**
     * @param min   {@code CONTROL_AE_COMPENSATION_RANGE.lower}
     * @param max   {@code CONTROL_AE_COMPENSATION_RANGE.upper}
     * @param step  {@code Rational} 转成 float 后的步长 EV
     */
    public void setRange(int min, int max, float step) {
        minIndex = min;
        maxIndex = Math.max(min, max);
        stepEv = step > 0f ? step : 1f;
        invalidate();
    }

    public int getIndex() {
        return index;
    }

    public void setIndex(int i) {
        int c = Math.max(minIndex, Math.min(maxIndex, i));
        if (c != index) {
            index = c;
            invalidate();
        }
    }

    /** 当前 EV 值（带符号，便于 HUD 显示）。 */
    public float evValue() {
        return index * stepEv;
    }

    @Override
    protected void onMeasure(int w, int h) {
        int defW = (int) (30 * density);
        int defH = (int) (170 * density);
        setMeasuredDimension(resolveSize(defW, w), resolveSize(defH, h));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cx = getWidth() / 2f;
        float padTop = 14f * density;
        float padBottom = getHeight() - 14f * density;
        float trackW = 3f * density;

        track.set(cx - trackW / 2f, padTop, cx + trackW / 2f, padBottom);
        canvas.drawRoundRect(track, trackW / 2f, trackW / 2f, trackPaint);

        // 零刻度位置
        int span = Math.max(1, maxIndex - minIndex);
        float zeroY = padBottom - (0 - minIndex) * 1f / span * (padBottom - padTop);
        // 当前值的填充
        float curY = padBottom - (index - minIndex) * 1f / span * (padBottom - padTop);
        float top = Math.min(zeroY, curY);
        float bottom = Math.max(zeroY, curY);
        if (bottom - top > 0.5f) {
            canvas.drawRect(cx - trackW / 2f, top, cx + trackW / 2f, bottom, fillPaint);
        }

        // 滑块
        canvas.drawCircle(cx, curY, 7f * density, thumbPaint);

        // 文本：+x.x / -x.x / 0
        String label;
        float v = index * stepEv;
        if (Math.abs(v) < 1e-4) {
            label = "0";
        } else {
            label = String.format(java.util.Locale.US, "%+.1f", v);
        }
        CameraDigits.draw(this,canvas,textPaint,label,cx,padTop-3f*density);
    }

    // ------------------------------------------------------------ 触摸

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE: {
                float padTop = 14f * density;
                float padBottom = getHeight() - 14f * density;
                float y = Math.max(padTop, Math.min(padBottom, e.getY()));
                int span = Math.max(1, maxIndex - minIndex);
                // 上 = 正
                float frac = 1f - (y - padTop) / Math.max(1f, padBottom - padTop);
                int next = minIndex + Math.round(frac * span);
                next = Math.max(minIndex, Math.min(maxIndex, next));
                if (next != index) {
                    index = next;
                    invalidate();
                    if (listener != null) {
                        listener.onEvChanged(index);
                    }
                }
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    performClick();
                }
                return true;
            }
            default:
                return super.onTouchEvent(e);
        }
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }
}
