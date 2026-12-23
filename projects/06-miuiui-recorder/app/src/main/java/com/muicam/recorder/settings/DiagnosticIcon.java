package com.miuicam.recorder.settings;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** 24-unit outline set. Rows own the touch targets and accessibility labels. */
final class DiagnosticIcon extends View {
    enum Shape { BACK, NEXT, SAVE, CAMERA, MIC, USB, REPORT, HISTORY, DISPLAY,
        PHONE, INFO, DATA, COPY, SHARE, CHECK, SCAN, WAVE }

    private final Shape shape;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final int color;
    private final int size;

    DiagnosticIcon(Context context, Shape shape, int color, int sizeDp) {
        super(context);
        this.shape = shape;
        this.color = color;
        size = Math.round(sizeDp * getResources().getDisplayMetrics().density);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeCap(Paint.Cap.ROUND);
        ink.setStrokeJoin(Paint.Join.ROUND);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    private void line(Canvas c, float... xy) {
        path.rewind();
        path.moveTo(xy[0], xy[1]);
        for (int i=2; i<xy.length; i+=2) path.lineTo(xy[i], xy[i+1]);
        c.drawPath(path, ink);
    }

    @Override protected void onDraw(Canvas c) {
        int n = c.save();
        float side = Math.min(size, Math.min(getWidth(),getHeight()));
        c.translate((getWidth()-side)/2f,(getHeight()-side)/2f);
        c.scale(side/24f,side/24f);
        ink.setColor(color);
        ink.setStrokeWidth(1.85f);
        switch (shape) {
            case BACK: line(c,15.5f,4,7.5f,12,15.5f,20); break;
            case NEXT: line(c,9,5,16,12,9,19); break;
            case SAVE:
                line(c,12,2.5f,12,15);
                line(c,7,10,12,15,17,10);
                line(c,3.5f,15,3.5f,20.5f,20.5f,20.5f,20.5f,15);
                break;
            case CAMERA:
                path.rewind(); path.moveTo(2,9);
                path.quadTo(2,6.5f,4.5f,6.5f);path.lineTo(7,6.5f);path.lineTo(9,3.8f);
                path.lineTo(15,3.8f);path.lineTo(17,6.5f);path.lineTo(19.5f,6.5f);
                path.quadTo(22,6.5f,22,9);path.lineTo(22,17.5f);path.quadTo(22,20,19.5f,20);
                path.lineTo(4.5f,20);path.quadTo(2,20,2,17.5f);path.close();c.drawPath(path,ink);
                c.drawCircle(12,13,3.7f,ink);break;
            case MIC:
                c.drawRoundRect(8.5f,2,15.5f,14,3.5f,3.5f,ink);
                c.drawArc(5,3.5f,19,17.5f,0,180,false,ink);
                line(c,12,18,12,22);line(c,9,22,15,22);break;
            case USB:
                c.drawRoundRect(5,9,19,18,3,3,ink);
                line(c,7.5f,9,7.5f,2.5f,16.5f,2.5f,16.5f,9);
                line(c,10.5f,5.5f,10.5f,6);line(c,13.5f,5.5f,13.5f,6);
                line(c,12,18,12,22);line(c,10,13.5f,14,13.5f);break;
            case REPORT:
                c.drawRoundRect(4,2.5f,20,21.5f,3,3,ink);
                line(c,8,8,16,8);line(c,8,12,16,12);line(c,8,16,12,16);break;
            case HISTORY:
                c.drawArc(3,3,21,21,-158,305,false,ink);
                line(c,2.5f,4,2.5f,9,7,9);line(c,12,7,12,12,15.5f,14);break;
            case DISPLAY:
                c.drawRoundRect(2,4,22,18,3,3,ink);
                line(c,8,21,16,21);line(c,5.5f,12,9,12,11,8,13,14,15,10.5f,18.5f,10.5f);break;
            case PHONE:
                c.drawRoundRect(5,2,19,22,3,3,ink);line(c,10.5f,18.5f,13.5f,18.5f);break;
            case INFO:
                c.drawCircle(12,12,9.5f,ink);line(c,12,11,12,16.5f);line(c,12,7.5f,12,7.8f);break;
            case DATA:
                line(c,7,6,2,12,7,18);line(c,17,6,22,12,17,18);line(c,14,4,10,20);break;
            case COPY:
                c.drawRoundRect(8,8,21,21,2,2,ink);line(c,4,16,3,16,3,3,16,3,16,4);break;
            case SHARE:
                c.drawCircle(5,12,2.7f,ink);c.drawCircle(18,5,2.7f,ink);c.drawCircle(18,19,2.7f,ink);
                line(c,7.4f,10.7f,15.6f,6.3f);line(c,7.4f,13.3f,15.6f,17.7f);break;
            case CHECK: line(c,4,12,10,18,20,6);break;
            case WAVE:
                line(c,3,10,3,14);line(c,7.5f,7,7.5f,17);line(c,12,3,12,21);
                line(c,16.5f,9,16.5f,15);line(c,21,7,21,17);break;
            case SCAN:
                ink.setStyle(Paint.Style.FILL);ink.setAlpha(21);c.drawCircle(12,12,11.5f,ink);
                ink.setAlpha(32);c.drawCircle(12,12,8.5f,ink);
                ink.setStyle(Paint.Style.STROKE);ink.setStrokeWidth(.8f);ink.setAlpha(205);
                c.drawArc(3.5f,3.5f,20.5f,20.5f,188,92,false,ink);
                c.drawArc(3.5f,3.5f,20.5f,20.5f,8,92,false,ink);
                ink.setAlpha(255);ink.setStrokeWidth(1.05f);
                line(c,4.5f,12.5f,8.5f,12.5f,10.5f,8,13.5f,16,15.5f,11.5f,19.5f,11.5f);
                break;
        }
        c.restoreToCount(n);
    }
}
