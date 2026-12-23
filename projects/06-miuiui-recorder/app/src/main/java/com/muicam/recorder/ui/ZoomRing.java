package com.miuicam.recorder.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * 变焦环（自绘）：小米相机的圆弧刻度环 + 中央倍率文本。
 *
 * <p>真实生效：拖动手势换算成 {@code Camera2} 的
 * {@code CaptureRequest.CONTROL_ZOOM_RATIO}（API 30+）或
 * {@code SCALER_CROP_REGION}（API 23+）。本控件只负责"值"，
 * 不直接碰相机会话，由 {@link com.miuicam.recorder.MainActivity} 转给引擎。
 *
 * <p>档位用真实光学区间标定：{@code ZOOM_RATIO_RANGE} 由调用方设入，
 * 不写死"0.6x/1x/2x"这种机型相关数字。
 */
public class ZoomRing extends View {

    public interface OnZoomChanged {
        /** @param ratio 目标变焦倍率（已在 min/max 内夹紧） */
        void onZoomChanged(float ratio);
    }

    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint activePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcRect = new RectF();
    private final RectF bgRect = new RectF();

    private OnZoomChanged listener;

    private float minRatio = 1f;
    private float maxRatio = 1f;
    private float ratio = 1f;

    private final float density;

    /** 弧的起始/扫过角度（左下 → 右上，跟真实相机手势一致）。 */
    private static final float START_ANGLE = 135f;
    private static final float SWEEP = 270f;

    public ZoomRing(Context c) {
        this(c, null);
    }

    public ZoomRing(Context c, AttributeSet a) {
        super(c, a);
        density = c.getResources().getDisplayMetrics().density;
        tickPaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStrokeWidth(3f * density);
        tickPaint.setColor(0x99FFFFFF);
        activePaint.setStyle(Paint.Style.STROKE);
        activePaint.setStrokeWidth(4f * density);
        activePaint.setColor(0xFFFFFFFF);
        textPaint.setColor(0xFFFFFFFF);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(13f * density);
        bgPaint.setStyle(Paint.Style.FILL);
        bgPaint.setColor(0x66000000);
        setClickable(true);
        setContentDescription("变焦环");
    }

    public void setOnZoomChanged(OnZoomChanged l) {
        this.listener = l;
    }

    /**
     * 设置可用变焦范围。来自 {@code CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM}
     * 与（API 30+）{@code CONTROL_ZOOM_RATIO_RANGE}。
     */
    public void setRange(float min, float max) {
        if (min > 0f) {
            minRatio = min;
        }
        if (max >= minRatio) {
            maxRatio = max;
        }
        clampAndNotify();
    }

    public float getRatio() {
        return ratio;
    }

    public void setRatio(float r) {
        ratio = clamp(r);
        invalidate();
    }

    private float clamp(float r) {
        if (r < minRatio) {
            return minRatio;
        }
        return Math.min(r, maxRatio);
    }

    private void clampAndNotify() {
        float c = clamp(ratio);
        if (Math.abs(c - ratio) > 0.001f) {
            ratio = c;
            if (listener != null) {
                listener.onZoomChanged(ratio);
            }
        }
        invalidate();
    }

    @Override
    protected void onMeasure(int w, int h) {
        int def = (int) (150 * density);
        int size = Math.min(resolveSize(def, w), resolveSize(def, h));
        setMeasuredDimension(size, size);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float outer = Math.min(cx, cy) - 6f * density;

        // 背景圆盘
        bgRect.set(cx - outer, cy - outer, cx + outer, cy + outer);
        canvas.drawCircle(cx, cy, outer, bgPaint);

        // 刻度：11 根
        arcRect.set(cx - outer * 0.86f, cy - outer * 0.86f,
                cx + outer * 0.86f, cy + outer * 0.86f);
        int ticks = 11;
        float frac = (ratio - minRatio) / Math.max(1e-6f, maxRatio - minRatio);
        for (int i = 0; i < ticks; i++) {
            float a = START_ANGLE + SWEEP * i / (ticks - 1);
            double rad = Math.toRadians(a);
            float r1 = outer * 0.72f;
            float r2 = outer * 0.88f;
            float x1 = (float) (cx + Math.cos(rad) * r1);
            float y1 = (float) (cy + Math.sin(rad) * r1);
            float x2 = (float) (cx + Math.cos(rad) * r2);
            float y2 = (float) (cy + Math.sin(rad) * r2);
            boolean active = (float) i / (ticks - 1) <= frac + 1e-3f;
            canvas.drawLine(x1, y1, x2, y2, active ? activePaint : tickPaint);
        }

        // 中央倍率文本
        String label = String.format(java.util.Locale.US, "%.1fx", ratio);
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float ty = cy - (fm.ascent + fm.descent) / 2f;
        CameraDigits.draw(this,canvas,textPaint,label,cx,ty);
    }

    // ------------------------------------------------------------ 拖动

    private float lastAngle;
    private boolean dragging;

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastAngle = angleOf(e.getX(), e.getY(), cx, cy);
                dragging = true;
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (!dragging) {
                    return true;
                }
                float a = angleOf(e.getX(), e.getY(), cx, cy);
                float delta = a - lastAngle;
                // 处理 ±180 度跨界
                if (delta > 180f) {
                    delta -= 360f;
                } else if (delta < -180f) {
                    delta += 360f;
                }
                lastAngle = a;
                // 270 度扫完 = 全量程
                float span = maxRatio - minRatio;
                float next = ratio + delta / SWEEP * span;
                float c = clamp(next);
                if (Math.abs(c - ratio) > 0.001f) {
                    ratio = c;
                    setContentDescription(String.format(java.util.Locale.US,
                            "变焦环 %.1fx", ratio));
                    invalidate();
                    if (listener != null) {
                        listener.onZoomChanged(ratio);
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                performClick();
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    private static float angleOf(float x, float y, float cx, float cy) {
        double deg = Math.toDegrees(Math.atan2(y - cy, x - cx));
        return (float) deg;
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }
}
