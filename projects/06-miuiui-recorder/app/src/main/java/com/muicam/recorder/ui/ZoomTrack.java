package com.miuicam.recorder.ui;

import android.graphics.Canvas;
import android.graphics.Paint;

/** Collapsed only. Keep the dial paint and the shared glass panels independent. */
final class ZoomTrack {
    static final int ZOOM_TRACK_SCRIM = 0x3D000000;
    static final int ZOOM_BADGE_SCRIM = 0x3D000000;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float first, last;
    float radius, step;

    int measure(int available, float density, int stops) {
        int intervals = Math.max(0, stops - 1);
        float height = Math.min(43.8f * density,
                available * (intervals > 0 ? .63f : 1f) / (1 + intervals * .948f));
        radius = height * .5f;
        step = height * .948f;
        int width = Math.min(available, (int)Math.ceil(Math.max(height + intervals * step,
                Math.min(available * .63f, (intervals == 0 ? 61.5f : 48f * stops) * density))));
        first = (width - intervals * step) * .5f;
        last = width - first;
        return width;
    }

    float center(int i) { return first + i * step; }
    int index(float x, int count) {
        return step <= 0 ? 0 : Math.max(0, Math.min(count - 1, Math.round((x - first) / step)));
    }
    void draw(Canvas canvas, float y, int selected, float offset) {
        fill.setColor(ZOOM_TRACK_SCRIM);
        canvas.drawRoundRect(first-radius, y-radius, last+radius, y+radius, radius, radius, fill);
        fill.setColor(ZOOM_BADGE_SCRIM);
        canvas.drawCircle(Math.min(last, Math.max(first, center(selected) + offset)), y, radius * .861f, fill);
    }
}
