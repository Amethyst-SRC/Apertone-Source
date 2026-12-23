package com.miuicam.recorder.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import java.util.Locale;

/**
 * Recording timer, drawn HORIZONTALLY and CENTRED at the top of the screen.
 *
 * <h3>What the reference does (work/ref/miui_thyme/m_video_recording.png)</h3>
 * Measured on the reference frame:
 * <pre>
 *   red dot   x 453..470, y 205..222   centre (461, 213)
 *   text      y 194..329               baseline area, centred around x=540
 *   label     "00:04"                  mm:ss, NO tenths
 * </pre>
 * So: red dot on the left, then {@code mm:ss}, the whole group centred on the
 * screen's vertical axis, everything level.
 *
 * <h3>Two defects this replaces</h3>
 * <ol>
 *   <li>The timer used to read {@code mm:ss.t} (a tenths digit) and was
 *       LEFT-aligned at a fixed padding. The reference has no tenths and is
 *       centred.</li>
 *   <li>The text appeared tilted ~45 degrees. That was not a drawing bug: the
 *       record_pulse animation ({@code <rotate>}, 0..359deg, infinite) had been
 *       attached to this whole View, so the timer itself rotated, forever. The
 *       pulse now lives on its own marker View and this class never receives a
 *       transform.</li>
 * </ol>
 *
 * <p>Nothing in this class rotates, scales, or translates itself. If the timer
 * ever renders tilted again, the transform is coming from outside -- check
 * {@code MainActivity.onStateChanged}.
 */
public class RecorderHud extends View {

    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private boolean recording;
    private boolean paused;
    private long elapsedMs;
    /** Optional one-line badge (mode name / hint). Empty means "draw nothing". */
    private String badge = "";

    public RecorderHud(Context c) {
        this(c, null);
    }

    public RecorderHud(Context c, AttributeSet a) {
        super(c, a);
        float density = c.getResources().getDisplayMetrics().density;

        dotPaint.setStyle(Paint.Style.FILL);

        textPaint.setColor(0xFFFFFFFF);
        textPaint.setTextSize(c.getResources().getDimension(
                com.miuicam.recorder.R.dimen.hud_timer_size));
        // Tabular figures keep the width stable as digits change; without this
        // the centred group visibly shifts every second.
        textPaint.setTypeface(android.graphics.Typeface.create(
                "sans-serif", android.graphics.Typeface.NORMAL));

        shadowPaint.set(textPaint);
        shadowPaint.setColor(0x99000000);
        shadowPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setStrokeWidth(0f);
    }

    public void setRecording(boolean r) {
        if (recording != r) {
            recording = r;
            invalidate();
        }
    }

    /**
     * Paused state. The reference greys the timer out while paused, so the
     * difference is visible without moving the layout.
     */
    public void setPaused(boolean p) {
        if (paused != p) {
            paused = p;
            invalidate();
        }
    }

    public boolean isPaused() {
        return paused;
    }

    public void setElapsedMs(long ms) {
        if (elapsedMs != ms) {
            elapsedMs = ms;
            invalidate();
        }
    }

    public void reset() {
        elapsedMs = 0;
        paused = false;
        recording = false;
        invalidate();
    }

    public void setBadge(String b) {
        String s = b == null ? "" : b;
        if (!badge.equals(s)) {
            badge = s;
            invalidate();
        }
    }

    /**
     * Timer text, {@code mm:ss} only.
     *
     * <p>The tenths digit was removed deliberately: the reference reads
     * "00:04", not "00:04.0". It also made the label width change ten times a
     * second, which a centred layout cannot absorb.
     */
    public String timeText() {
        long totalSec = Math.max(0, elapsedMs / 1000);
        long min = totalSec / 60;
        long sec = totalSec % 60;
        return String.format(Locale.US, "%02d:%02d", min, sec);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int h = Math.round(getResources().getDimension(
                com.miuicam.recorder.R.dimen.hud_height));
        setMeasuredDimension(resolveSize(getSuggestedMinimumWidth(), widthSpec), h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float density = getResources().getDisplayMetrics().density;
        float cy = getHeight() / 2f;

        String t = timeText();
        float textW = CameraDigits.measure(this,textPaint,t);
        // 18 px diameter on thyme = 6.5 dp radius.
        float dotR = 3.3f * density;
        float dotGap = 4f * density;

        // Centre the whole [dot + text] group on the view's horizontal axis.
        // The reference group spans x=453..~700 with the screen centre at 540,
        // i.e. the group is centred, not the text alone.
        float groupW = (recording ? dotR * 2f + dotGap : 0f) + textW;
        float x = (getWidth() - groupW) / 2f;
        float baseline = cy - (textPaint.ascent() + textPaint.descent()) / 2f;

        if (recording) {
            // Red dot only while actually recording; it disappears on stop.
            dotPaint.setColor(paused ? 0x99FF3B30 : 0xFFFF3B30);
            canvas.drawCircle(x + dotR, cy, dotR, dotPaint);
            x += dotR * 2f + dotGap;
        }

        // Paused reads as dimmed, matching the reference's greyed timer.
        textPaint.setColor(paused ? 0x80FFFFFF : 0xFFFFFFFF);

        // 1dp offset shadow for legibility over bright scenes.
        CameraDigits.draw(this,canvas,shadowPaint,t,x+density,baseline+density);
        CameraDigits.draw(this,canvas,textPaint,t,x,baseline);

        if (!badge.isEmpty()) {
            float bw = textW;
            textPaint.setColor(0xCCFFFFFF);
            CameraDigits.draw(this,canvas,textPaint,badge,x+bw+12f*density,baseline);
        }
    }
}
