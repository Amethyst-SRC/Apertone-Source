package com.miuicam.recorder.ui;

/** Screen coordinates for the EV track. Positive motion always points up in the viewer's grip. */
final class FocusSlider {
    private final float gap, padding;
    private float cx, cy, width, top, bottom, cos, sin;
    float x, y, half, angle, opacity = 1;
    private int side = 1, startSide, endSide;
    private float from, delta;

    FocusSlider(float density) {
        gap = 60 * density;
        padding = 12 * density;
    }

    void layout(float cx, float cy, float width, float top, float bottom, float half, int orientation) {
        this.cx = cx;
        this.cy = cy;
        this.width = width;
        this.top = top;
        this.bottom = bottom;
        this.half = Math.max(0, Math.min(half, Math.min(width, bottom - top) / 2 - padding));
        begin(orientation);
        update(1);
    }

    void begin(int orientation) {
        from = angle;
        delta = (orientation - angle + 540) % 360 - 180;
        startSide = side;
        float available;
        switch (orientation) {
            case 90: available = bottom - cy; break;
            case 180: available = cx; break;
            case 270: available = cy - top; break;
            default: available = width - cx;
        }
        endSide = available < gap + padding ? -1 : 1;
    }

    void update(float fraction) {
        angle = (from + fraction * delta + 360) % 360;
        cos = (float)Math.cos(Math.toRadians(angle));
        sin = (float)Math.sin(Math.toRadians(angle));
        // At a corner, fade between sides instead of crossing the focus bracket.
        opacity = startSide == endSide ? 1 : Math.abs(2 * fraction - 1);
        side = fraction < .5f ? startSide : endSide;
        float mx = padding + half * Math.abs(sin);
        float my = padding + half * Math.abs(cos);
        x = Math.max(mx, Math.min(width - mx, cx + side * gap * cos));
        y = Math.max(top + my, Math.min(bottom - my, cy + side * gap * sin));
    }

    float upward(float dx, float dy) {
        return sin * dx - cos * dy;
    }

    boolean hit(float px, float py) {
        float dx = px - x, dy = py - y;
        return Math.abs(dx * cos + dy * sin) <= 2 * padding
                && Math.abs(upward(dx, dy)) <= half + 1.5f * padding;
    }
}
