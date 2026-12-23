package com.miuicam.recorder.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Shader;
import android.os.Build;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

/** A display-only transition between viewfinder crops. Capture surfaces stay live. */
public final class ModePreviewTransition extends FrameLayout {
    private final ImageView still;
    private ValueAnimator motion;
    private final Rect oldFrame = new Rect();
    private final Rect visibleFrame = new Rect();
    private View guide;
    private int inset;

    public ModePreviewTransition(Context context) {
        super(context);
        setBackgroundColor(Color.BLACK);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        still = new ImageView(context);
        still.setScaleType(ImageView.ScaleType.FIT_XY);
        addView(still);
        setVisibility(GONE);
    }

    public boolean capture(TextureView preview, Rect frame) {
        clear();
        if (!preview.isAvailable() || preview.getHeight() == 0 || frame.isEmpty()) return false;
        int width = Build.VERSION.SDK_INT >= 31 ? 160 : 24;
        float scale = width / (float)Math.max(1, preview.getWidth());
        Bitmap full = preview.getBitmap(width, Math.max(1, Math.round(preview.getHeight()*scale)));
        if (full == null) return false;
        int left = Math.max(0, Math.min(full.getWidth() - 1, Math.round((frame.left - preview.getLeft()) * scale)));
        int top = Math.max(0, Math.min(full.getHeight() - 1, Math.round((frame.top - preview.getTop()) * scale)));
        int widthInBitmap = Math.max(1, Math.min(full.getWidth() - left, Math.round(frame.width() * scale)));
        int heightInBitmap = Math.max(1, Math.min(full.getHeight() - top, Math.round(frame.height() * scale)));
        Bitmap crop = Bitmap.createBitmap(full, left, top, widthInBitmap, heightInBitmap);
        if (full != crop) full.recycle();
        still.setImageBitmap(crop);
        inset = -preview.getTop();
        oldFrame.set(frame);
        visibleFrame.set(frame);
        return true;
    }

    public Rect guideFrame(Rect live) {
        return motion == null ? live : visibleFrame;
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        int save = canvas.save();
        canvas.clipRect(visibleFrame.left, visibleFrame.top + inset, visibleFrame.right, visibleFrame.bottom + inset);
        super.dispatchDraw(canvas);
        canvas.restoreToCount(save);
    }

    private void positionStill() {
        float scale = Math.max(visibleFrame.width() / (float)oldFrame.width(),
                visibleFrame.height() / (float)oldFrame.height());
        still.setScaleX(scale);
        still.setScaleY(scale);
        still.setTranslationX(visibleFrame.exactCenterX() - oldFrame.width() * scale / 2);
        still.setTranslationY(visibleFrame.exactCenterY() + inset - oldFrame.height() * scale / 2);
        guide.invalidate();
        invalidate();
    }

    public void play(Rect frame, View guide) {
        this.guide = guide;
        Rect target = new Rect(frame);
        LayoutParams params = new LayoutParams(oldFrame.width(), oldFrame.height(), Gravity.TOP | Gravity.LEFT);
        still.setLayoutParams(params);
        still.setPivotX(0);
        still.setPivotY(0);
        positionStill();
        setVisibility(VISIBLE);
        setAlpha(1);
        motion = ValueAnimator.ofFloat(0, 1);
        motion.setDuration(560);
        motion.setInterpolator(new LinearInterpolator());
        motion.addUpdateListener(a -> {
            float ms = (float)a.getAnimatedValue() * 560;
            // Hold the old crop until the blur has obscured its detail.
            float t = Math.min(1, Math.max(0, (ms-105)/240));
            float resize = t * t * (3 - 2 * t);
            visibleFrame.set(oldFrame.left + Math.round((target.left-oldFrame.left)*resize),
                    oldFrame.top + Math.round((target.top-oldFrame.top)*resize),
                    oldFrame.right + Math.round((target.right-oldFrame.right)*resize),
                    oldFrame.bottom + Math.round((target.bottom-oldFrame.bottom)*resize));
            positionStill();
            if (Build.VERSION.SDK_INT >= 31 && ms <= 300) {
                float blur = Math.max(.1f, getWidth()*.065f*Math.min(1, ms/160));
                still.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(blur,blur,Shader.TileMode.CLAMP));
            }
            setAlpha(1 - Math.min(1, Math.max(0, (ms-450)/110)));
        });
        motion.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) { clear(); }
        });
        motion.start();
    }

    public void clear() {
        if (motion != null) {
            motion.removeAllListeners();
            motion.cancel();
            motion = null;
        }
        setVisibility(View.GONE);
        if (guide != null) guide.invalidate();
        guide = null;
        still.setImageDrawable(null);
        if (Build.VERSION.SDK_INT >= 31) still.setRenderEffect(null);
    }
    @Override protected void onDetachedFromWindow() {
        clear();
        super.onDetachedFromWindow();
    }
}
