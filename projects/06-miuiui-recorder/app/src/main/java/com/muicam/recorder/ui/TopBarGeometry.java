package com.miuicam.recorder.ui;

/** All coordinates are relative to the safe content area, after system insets.
 * The preview owns its rectangle. The controls follow that rectangle, never vice versa. */
public final class TopBarGeometry {
    private TopBarGeometry() {}

    /** Centre the cluster on wide workspaces. Do not move the viewfinder or the focus transform. */
    public static int sideInset(int width,int maximumWidth) {
        return Math.max(0,(width-maximumWidth)/2);
    }

    public static int band(int previewTop, int nominalHeader, int minimumTouch) {
        // Very tall bars (square video) keep controls at the top. With a full-bleed
        // preview the buttons overlay it and keep their minimum touch height.
        return Math.max(minimumTouch, Math.min(nominalHeader, previewTop));
    }

    public static int margin(int band, int height) {
        return Math.max(0, (band-height)/2);
    }
}
