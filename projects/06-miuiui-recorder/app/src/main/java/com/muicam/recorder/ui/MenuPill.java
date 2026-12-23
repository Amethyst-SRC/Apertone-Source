package com.miuicam.recorder.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

/** Separate visible plate and touch target. The parent positions it on the timer axis. */
public class MenuPill extends View {

    private final Paint platePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint chevronPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path chevron = new Path();

    /** Visible plate size in px. */
    private final float plateW;
    private final float plateH;

    private Runnable onClick;
    private int accent = 0xffe4002b;
    private boolean expanded;

    public MenuPill(Context c) {
        this(c, null);
    }

    public MenuPill(Context c, AttributeSet a) {
        super(c, a);
        float d = c.getResources().getDisplayMetrics().density;
        plateW = getResources().getDimension(com.miuicam.recorder.R.dimen.idle_chevron_visual_width);
        plateH = getResources().getDimension(com.miuicam.recorder.R.dimen.idle_chevron_visual_height);

        platePaint.setStyle(Paint.Style.FILL);
        platePaint.setColor(0x33FFFFFF);

        // Thin stroke: the reference chevron is a hairline, not a glyph.
        chevronPaint.setStyle(Paint.Style.STROKE);
        chevronPaint.setColor(0xFFFFFFFF);
        chevronPaint.setStrokeWidth(Math.max(2f, 3.5f / 2.75f * d));
        chevronPaint.setStrokeCap(Paint.Cap.ROUND);
        chevronPaint.setStrokeJoin(Paint.Join.ROUND);

        setClickable(true);
        setFocusable(true);
        setContentDescription("展开功能菜单");
    }

    public void setOnMenuClick(Runnable r) {
        onClick = r;
    }

    @Override
    public boolean performClick() {
        super.performClick();
        if (onClick != null) {
            onClick.run();
        }
        return true;
    }

    public void setAccentColor(int color) {
        accent = color;
        chevronPaint.setColor(expanded ? accent : 0xffffffff);
        invalidate();
    }

    public void setExpanded(boolean open) {
        expanded = open;
        animate().rotation(open ? 180f : 0f).setDuration(180).start();
        chevronPaint.setColor(open ? accent : 0xffffffff);
        setContentDescription(open ? "收起功能菜单" : "展开功能菜单");
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float halfW = plateW / 2f;
        float halfH = plateH / 2f;

        // Plate: rounded by half its height, i.e. a stadium shape, which is what
        // the reference pill is.
        CameraUi.pill(canvas,platePaint,cx-halfW,cy-halfH,cx+halfW,cy+halfH);

        float w = plateW * .34f;
        float h = plateH * (16f/70f);
        chevron.reset();
        chevron.moveTo(cx - w / 2f, cy - h / 2f);
        chevron.lineTo(cx, cy + h / 2f);
        chevron.lineTo(cx + w / 2f, cy - h / 2f);
        canvas.drawPath(chevron, chevronPaint);
    }
}
