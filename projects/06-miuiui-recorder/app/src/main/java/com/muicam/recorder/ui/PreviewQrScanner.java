package com.miuicam.recorder.ui;

import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** One preview sample at a time. The GL pipeline retains ownership of its output surface. */
public final class PreviewQrScanner implements AutoCloseable {
    public interface Source {
        /** Visible photo crop in TextureView coordinates, or null when scanning is disabled. */
        Rect scanArea();
    }

    private final TextureView preview;
    private final View button;
    private final Source source;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final HandlerThread thread = new HandlerThread("PhotoQR", android.os.Process.THREAD_PRIORITY_BACKGROUND);
    private final Runnable expire = this::clear;
    private Handler worker;
    private Surface output;
    private Dialog sheet;
    private Frame buffer;
    private String detected;
    private long nextSample;
    private int generation;
    private int accent;
    private boolean running, busy, fallback;

    public PreviewQrScanner(TextureView preview, View button, Source source) {
        this.preview = preview;
        this.button = button;
        this.source = source;
        button.setOnClickListener(v -> {
            if (detected == null || !running || sheet != null || source.scanArea() == null) return;
            sheet = new QrResultSheet(v.getContext(), detected, accent);
            sheet.setOnDismissListener(d -> { if (sheet == d) sheet = null; });
            clear();
            sheet.show();
        });
    }

    public void setAccent(int accent) { this.accent = accent; }

    public void setOutput(Surface surface) {
        output = surface;
        fallback = false;
        clear();
    }

    public void start() {
        running = true;
        nextSample = SystemClock.uptimeMillis() + 250;
    }

    public void stop() {
        running = false;
        clear();
        if (sheet != null) sheet.dismiss();
    }

    public void clear() {
        generation++;
        ui.removeCallbacks(expire);
        detected = null;
        button.animate().cancel();
        button.setVisibility(View.GONE);
        buffer = null;
    }

    /** Called from TextureView. Never read its pixels recursively during a draw. */
    public void onPreviewFrame() {
        if (!running || busy || sheet != null || SystemClock.uptimeMillis() < nextSample) return;
        nextSample = SystemClock.uptimeMillis() + 480;
        ui.post(this::sample);
    }

    private void sample() {
        if (!running || busy || sheet != null || !preview.isAvailable()) return;
        Rect area = source.scanArea();
        if (area == null || !area.intersect(0, 0, preview.getWidth(), preview.getHeight())) {
            if (detected != null || buffer != null) clear();
            return;
        }
        if (worker == null) {
            thread.start();
            worker = new Handler(thread.getLooper());
        }
        Surface surface = output;
        boolean crop = Build.VERSION.SDK_INT >= 26 && !fallback && surface != null && surface.isValid();
        // Size by the photo rectangle, never by the black bars of the full screen.
        float scale = Math.min(1f, 1200f / Math.max(area.width(), area.height() * .75f));
        int w = Math.max(1, Math.round((crop ? area.width() : preview.getWidth()) * scale));
        int h = Math.max(1, Math.round((crop ? area.height() : preview.getHeight()) * scale));
        if (buffer == null || buffer.bitmap.getWidth() != w || buffer.bitmap.getHeight() != h)
            buffer = new Frame(w, h);
        Frame frame = buffer;
        int id = generation;
        busy = true;
        if (crop) {
            worker.post(() -> {
                try {
                    PixelCopy.request(surface, area, frame.bitmap, status -> {
                        if (status == PixelCopy.SUCCESS) decode(frame, id);
                        else ui.post(() -> copyFailed(id));
                    }, worker);
                } catch (IllegalArgumentException | IllegalStateException unavailable) {
                    ui.post(() -> copyFailed(id));
                }
            });
        } else {
            // Android 6/7 and devices whose GL surface cannot be copied.
            try {
                if (preview.getBitmap(frame.bitmap) != null) {
                    worker.post(() -> decode(frame, id));
                    return;
                }
            } catch (IllegalStateException unavailable) {
                // The preview was detached between the availability check and the read.
            }
            busy = false;
        }
    }

    private void copyFailed(int id) {
        busy = false;
        if (id == generation) fallback = true;
    }

    private void decode(Frame frame, int id) {
        String value = null;
        try {
            value = frame.read();
        } catch (RuntimeException error) {
            // Keep the viewfinder alive even if the decoder rejects a malformed symbol.
            android.util.Log.w("PhotoQR", "Frame rejected: " + error.getClass().getSimpleName());
        }
        String result = value;
        ui.post(() -> {
            busy = false;
            if (!running || id != generation || source.scanArea() == null || sheet != null) return;
            if (result == null || result.isEmpty() || button.isPressed()) return;
            detected = result;
            ui.removeCallbacks(expire);
            ui.postDelayed(expire, 1800);
            if (button.getVisibility() == View.VISIBLE) return;
            button.setAlpha(0f);
            button.setScaleX(.72f);
            button.setScaleY(.72f);
            button.setVisibility(View.VISIBLE);
            button.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180)
                    .setInterpolator(new DecelerateInterpolator()).start();
        });
    }

    private static final class Frame {
        final Bitmap bitmap;
        final int[] rows;
        final byte[] y;

        Frame(int w, int h) {
            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            rows = new int[w * 64];
            y = new byte[w * h];
        }

        String read() {
            int w = bitmap.getWidth(), h = bitmap.getHeight();
            // Convert in strips to avoid a second full-size ARGB array on every frame.
            for (int top = 0; top < h; top += 64) {
                int count = Math.min(64, h - top);
                bitmap.getPixels(rows, 0, w, 0, top, w, count);
                for (int i = 0, offset = top * w; i < w * count; i++) {
                    int rgb = rows[i];
                    y[offset + i] = (byte) (((rgb >> 16 & 255) + 2 * (rgb >> 8 & 255) + (rgb & 255)) >> 2);
                }
            }
            return QrDecoder.decode(y, w, h);
        }
    }

    @Override public void close() {
        stop();
        output = null;
        if (worker != null) thread.quitSafely();
    }
}
