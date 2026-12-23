package com.miuicam.recorder.settings;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import com.miuicam.recorder.R;
import com.miuicam.recorder.ui.ZoomCapsule;

/** An illustrative, non-interactive preview. Rendering it never opens the camera. */
final class PalettePreview extends View {
    private final boolean camera, compact;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mountain = new Path();
    private final Drawable switchCamera;
    private final ZoomCapsule zoom;
    private final int surface, text, track, divider, muted, modeIdle;
    private int fill, ink;

    PalettePreview(Context context, boolean camera, boolean compact) {
        super(context);
        this.camera = camera;
        this.compact = compact;
        surface = context.getColor(R.color.settings_surface);
        text = context.getColor(R.color.settings_text);
        track = context.getColor(R.color.settings_track);
        divider = context.getColor(R.color.settings_divider);
        muted = context.getColor(R.color.settings_muted);
        modeIdle = context.getColor(R.color.text_secondary);
        setContentDescription(camera ? "取景界面预览" : "设置界面预览");
        GradientDrawable card = new GradientDrawable();
        card.setCornerRadius((compact ? 18 : 12) * getResources().getDisplayMetrics().density);
        if (camera) {
            card.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
            card.setColors(new int[]{0xff28292e, 0xff101114, 0xff08090b});
        } else card.setColor(compact ? surface : context.getColor(R.color.settings_background));
        setBackground(card);
        if (camera && !compact) {
            // A detached real capsule uses ZoomTrack and CameraDigits without opening a lens.
            zoom = new ZoomCapsule(context);
            zoom.setNativeStops(new float[]{.6f, 1f, 2f, 5f});
            int width = Math.round(390 * getResources().getDisplayMetrics().density);
            zoom.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            zoom.layout(0, 0, zoom.getMeasuredWidth(), zoom.getMeasuredHeight());
        } else zoom = null;
        switchCamera = context.getDrawable(R.drawable.ic_recorder_switch);
        mountain.moveTo(-9, 6);
        mountain.lineTo(-3, -1);
        mountain.lineTo(0, 2);
        mountain.lineTo(4, -3);
        mountain.lineTo(9, 6);
        mountain.close();
    }

    void setColor(int color) {
        fill = color;
        ink = camera ? color : CameraPalette.textColor(getContext(), color);
        if (zoom != null) zoom.setAccentColor(color);
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        float s = Math.min(getWidth() / 310f, getHeight() / (compact ? 82f : 180f));
        c.save();
        c.translate(getWidth() * .5f, getHeight() * .5f);
        c.scale(s, s);
        if (camera) drawCamera(c);
        else drawSettings(c);
        c.restore();
    }

    private void label(Canvas c, String text, float x, float y, int color, float size, boolean bold) {
        paint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        paint.setColor(color);
        paint.setTextSize(size);
        paint.setTextAlign(Paint.Align.CENTER);
        c.drawText(text, x, y - (paint.ascent() + paint.descent()) / 2, paint);
    }

    private void drawCamera(Canvas c) {
        float mid = compact ? -40 : 0, y = compact ? 0 : -12;
        if (zoom != null) {
            float scale = 310f / (390f * getResources().getDisplayMetrics().density);
            int saved = c.save();
            c.translate(0, -57);
            c.scale(scale, scale);
            c.translate(-zoom.getWidth() / 2f, -zoom.getHeight() / 2f);
            zoom.draw(c);
            c.restoreToCount(saved);
        }
        label(c, "专业", mid - 62, y, modeIdle, 14, false);
        label(c, "录像", mid, y, ink, 14, true);
        label(c, "拍照", mid + 62, y, modeIdle, 14, false);
        float x = compact ? 96 : 0;
        y = compact ? 0 : 42;
        float r = compact ? 21 : 27;
        paint.setColor(Color.WHITE);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.4f);
        c.drawCircle(x, y, r, paint);
        paint.setStyle(Paint.Style.FILL);
        if (CameraPalette.darkFill(fill)) c.drawCircle(x, y, r - 3.2f, paint);
        paint.setColor(fill);
        c.drawCircle(x, y, r - 4, paint);
        if (CameraPalette.darkFill(fill)) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(.96f);
            paint.setColor(0x85ffffff);
            c.drawCircle(x, y, r - 4, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        if (compact) return;
        switchCamera.setBounds(87, 22, 127, 62);
        switchCamera.draw(c);
        c.save();
        c.translate(-107, y);
        paint.setColor(0xff55575e);
        c.drawRoundRect(-14, -14, 14, 14, 6, 6, paint);
        paint.setColor(0xffd1d2d6);
        c.drawCircle(-5, -5, 2, paint);
        c.drawPath(mountain, paint);
        c.restore();
    }

    private void drawSettings(Canvas c) {
        if (!compact) {
            paint.setColor(track);
            c.drawRoundRect(-137, -72, 137, -34, 12, 12, paint);
            paint.setColor(surface);
            c.drawRoundRect(46, -69, 134, -37, 10, 10, paint);
            label(c, "拍照", -90, -53, muted, 13, false);
            label(c, "录像", 0, -53, muted, 13, false);
            label(c, "通用", 90, -53, ink, 13, true);
            paint.setColor(divider);
            c.drawRect(-132, 25, 132, 26, paint);
            label(c, "音量键功能", -94, 52, text, 15, false);
            label(c, "快门", 102, 52, muted, 13, false);
            paint.setStrokeWidth(1.6f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            c.drawLine(125, 48, 129, 52, paint);
            c.drawLine(129, 52, 125, 56, paint);
        }
        label(c, "相机声音", -102, 0, text, 15, false);
        paint.setColor(fill);
        c.drawRoundRect(87, -11, 131, 11, 11, 11, paint);
        int border = CameraPalette.switchBorder(fill, surface);
        if (border != 0) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1);
            paint.setColor(border);
            c.drawRoundRect(87, -11, 131, 11, 11, 11, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        paint.setColor(CameraPalette.switchThumb(fill));
        c.drawCircle(120, 0, 7.5f, paint);
    }
}
