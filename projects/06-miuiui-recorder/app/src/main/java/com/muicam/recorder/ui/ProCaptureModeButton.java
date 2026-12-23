package com.miuicam.recorder.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** Switches the capture type without changing the selected Professional mode. */
public final class ProCaptureModeButton extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path cameraHead = new Path();
    private boolean video;
    private float mix;
    private ValueAnimator transition;

    public ProCaptureModeButton(Context context) {
        super(context);
        paint.setColor(0xffffffff);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.6f);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        cameraHead.moveTo(5, 8);
        cameraHead.lineTo(8, 8);
        cameraHead.lineTo(10, 5.5f);
        cameraHead.lineTo(17, 5.5f);
        cameraHead.lineTo(19, 8);
        cameraHead.lineTo(22, 8);
        setFocusable(true);
        setClickable(true);
        setContentDescription("切换到专业录像");
    }

    public void setVideo(boolean video, boolean animate) {
        if (this.video == video) return;
        this.video = video;
        setContentDescription(video ? "切换到专业拍照" : "切换到专业录像");
        if (transition != null) transition.cancel();
        float target = video ? 1f : 0f;
        if (animate) {
            transition = ValueAnimator.ofFloat(mix, target);
            transition.setDuration(220);
            transition.setInterpolator(new DecelerateInterpolator());
            transition.addUpdateListener(animation -> {
                mix = (float) animation.getAnimatedValue();
                invalidate();
            });
            transition.start();
        } else {
            mix = target;
            invalidate();
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        float size = Math.min(Math.min(getWidth(), getHeight()),
                35 * getResources().getDisplayMetrics().density);
        canvas.save();
        canvas.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
        canvas.scale(size / 28f, size / 28f);
        if (mix < 1f) {
            canvas.save();
            canvas.scale(1f - .12f * mix, 1f - .12f * mix, 14f, 14f);
            paint.setAlpha(Math.round(255 * (1f - mix)));
            canvas.drawRoundRect(3.5f, 8.5f, 17.5f, 20f, 2.5f, 2.5f, paint);
            canvas.drawLine(17.5f, 12f, 24.5f, 9f, paint);
            canvas.drawLine(24.5f, 9f, 24.5f, 19.5f, paint);
            canvas.drawLine(24.5f, 19.5f, 17.5f, 16.5f, paint);
            canvas.restore();
        }
        if (mix > 0f) {
            float scale = .88f + .12f * mix;
            canvas.scale(scale, scale, 14f, 14f);
            paint.setAlpha(Math.round(255 * mix));
            canvas.drawPath(cameraHead, paint);
            canvas.drawRoundRect(3.5f, 8f, 23.5f, 21.5f, 2.5f, 2.5f, paint);
            canvas.drawCircle(13.5f, 14.75f, 3.7f, paint);
        }
        canvas.restore();
    }
}
