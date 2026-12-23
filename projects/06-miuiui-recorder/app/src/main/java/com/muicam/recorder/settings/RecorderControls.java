package com.miuicam.recorder.settings;

import android.content.res.ColorStateList;
import android.widget.SeekBar;

/** Horizontal insets are in dp. The glass sheet and settings pages have different gutters. */
public final class RecorderControls {
    public static final int CAMERA_GUTTER = 12;
    public static final int CAMERA_ROW = 14;
    static final int SETTINGS_ROW = 16;
    public static final int GLASS_TRACK = 0x41000000;
    public static final int GLASS_SELECTED = 0x24ffffff;

    private RecorderControls() {}

    /** Use the platform thumb and track from ToneSheet, retaining the caller's steps and callbacks. */
    public static void slider(SeekBar bar, int accent, boolean glass) {
        int inactive = glass ? 0x40ffffff
                : CameraPalette.blend(bar.getContext().getColor(com.miuicam.recorder.R.color.settings_surface),
                        bar.getContext().getColor(com.miuicam.recorder.R.color.settings_text), .14f);
        ColorStateList color = ColorStateList.valueOf(accent);
        bar.setProgressTintList(color);
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(inactive));
        bar.setThumbTintList(color);
    }
}
