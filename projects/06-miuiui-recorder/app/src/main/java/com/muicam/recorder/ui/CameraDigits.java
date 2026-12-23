package com.miuicam.recorder.ui;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.MetricAffectingSpan;
import android.view.View;

/** Oxanium for numeric runs and resolution units. Other text keeps the host paint. */
public final class CameraDigits {
    private CameraDigits() {}
    private static volatile Typeface digits, regular;

    private static Typeface face(View view) {
        Typeface cached = digits;
        if (cached == null) {
            // Static TTF also works on API 23. Its digits are tabular by default.
            cached = Typeface.createFromAsset(view.getResources().getAssets(), "fonts/Oxanium-Medium.ttf");
            digits = cached;
        }
        return cached;
    }

    private static boolean digit(char c) { return c >= '0' && c <= '9'; }

    private static int runEnd(CharSequence text, int start) {
        boolean number = digit(text.charAt(start));
        int end = start + 1;
        while (end < text.length() && digit(text.charAt(end)) == number) end++;
        return end;
    }

    private static final class NumberSpan extends MetricAffectingSpan {
        private final Typeface font;
        NumberSpan(Typeface font) { this.font = font; }
        @Override public void updateDrawState(TextPaint paint) { paint.setTypeface(font); }
        @Override public void updateMeasureState(TextPaint paint) { paint.setTypeface(font); }
    }

    /** Only the enlarged, collapsed photo/video label uses the lighter weight. */
    public static CharSequence readout(View view, CharSequence text) {
        Typeface font = regular;
        if (font == null) {
            font = Typeface.createFromAsset(view.getResources().getAssets(), "fonts/Oxanium-Regular.ttf");
            regular = font;
        }
        return style(view, text, font, true);
    }

    public static CharSequence style(View view, CharSequence text) {
        return style(view, text, null, false);
    }

    public static CharSequence photoOption(View view, CharSequence text) {
        return style(view, text, null, true);
    }

    private static CharSequence style(View view, CharSequence text, Typeface font, boolean resolutionUnits) {
        if (text == null) return null;
        SpannableString out = null;
        for (int i = 0, end; i < text.length(); i = end) {
            end = runEnd(text, i);
            if (!digit(text.charAt(i))) continue;
            if (out == null) out = new SpannableString(text);
            if (resolutionUnits && end < text.length()) {
                char unit = text.charAt(end);
                if ((unit == 'M' || unit == 'K') &&
                        (end + 1 == text.length() || Character.isWhitespace(text.charAt(end + 1)))) end++;
            }
            out.setSpan(new NumberSpan(font != null ? font : face(view)), i, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return out == null ? text : out;
    }

    static float measure(View view, Paint paint, String text) {
        return runs(view, null, paint, text, 0, 0);
    }

    static void draw(View view, Canvas canvas, Paint paint, String text, float x, float baseline) {
        Paint.Align alignment = paint.getTextAlign();
        if (alignment != Paint.Align.LEFT) {
            x -= measure(view, paint, text) * (alignment == Paint.Align.CENTER ? .5f : 1f);
        }
        paint.setTextAlign(Paint.Align.LEFT);
        try {
            runs(view, canvas, paint, text, x, baseline);
        } finally {
            paint.setTextAlign(alignment);
        }
    }

    // No per-frame spans, substrings or layout objects in the dial and HUD.
    private static float runs(View view, Canvas canvas, Paint paint, String text, float x, float y) {
        Typeface original = paint.getTypeface();
        float width = 0;
        try {
            for (int i = 0, end; i < text.length(); i = end) {
                end = runEnd(text, i);
                paint.setTypeface(digit(text.charAt(i)) ? face(view) : original);
                if (canvas != null) canvas.drawText(text, i, end, x + width, y, paint);
                width += paint.measureText(text, i, end);
            }
            return width;
        } finally {
            paint.setTypeface(original);
        }
    }
}
