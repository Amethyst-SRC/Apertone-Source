package com.miuicam.recorder.ui;

/** Display labels only. The picker and encoder still select the exact output size. */
public final class VideoResolution {
    private VideoResolution() {}

    // Representative 16:9 heights. Only the readout buckets sizes, never the menu or encoder.
    private static final int[] HEIGHTS = {360, 480, 720, 1080, 1440, 2160, 3456, 4320};
    private static final String[] LABELS = {"360", "480", "720", "1080", "2K", "4K", "6K", "8K"};

    public static String compact(int width, int height) {
        int h = Math.min(width, height);
        int w = Math.max(width, height);
        if (h <= 0) return "录像规格";
        // DCI 2K shares a height with Full HD. Wider cinema crops keep the raster width.
        if (w == 2048 && h <= 1080 && h >= 858) return "2K";
        // Square / 4:3 crops keep the short edge. A wide UHD crop can lose height
        // while keeping its width (e.g. 4096 x 1716). Keep phone 2400 x 1080 at 1080.
        if (w >= 3840 && w > 2L * h) h = Math.round(w * (9f / 16f));

        // A 4K sensor readout may also include the extra rows of the native
        // 4:3 frame. Do not up-classify those or their square crops as 6K.
        if (h >= 2160 && w <= 4096 && h <= 4096 * 3 / 4) return "4K";

        // Equal relative error on either side of the geometric midpoint.
        // Tolerates camera padding, fractional sensor scaling and non-profile sizes.
        long squared = (long) h * h;
        for (int i = 0; i < HEIGHTS.length - 1; i++) {
            if (squared < (long) HEIGHTS[i] * HEIGHTS[i+1]) return LABELS[i];
        }
        return LABELS[LABELS.length-1];
    }

    public static String dimensions(int width, int height) {
        return width + " × " + height;
    }
}
