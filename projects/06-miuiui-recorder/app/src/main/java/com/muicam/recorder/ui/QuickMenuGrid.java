package com.miuicam.recorder.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Equal action cells. Hidden actions take no space, including during recording. */
public final class QuickMenuGrid extends ViewGroup {
    private static final int COLUMNS = 5;
    private int columns = 1, rows = 1;

    public QuickMenuGrid(Context context) {
        super(context);
        // A tap in the empty portion of the last row must not focus the camera.
        setClickable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    private int visibleCount() {
        int count = 0;
        for (int i = 0; i < getChildCount(); i++) {
            if (getChildAt(i).getVisibility() != GONE) count++;
        }
        return count;
    }

    public int rowCount() {
        return Math.max(1, (visibleCount() + COLUMNS - 1) / COLUMNS);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(width, height);
        columns = Math.max(1, Math.min(visibleCount(), COLUMNS));
        rows = rowCount();
        place(width, height, true);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        place(r-l, b-t, false);
    }

    private void place(int width, int height, boolean measure) {
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        for (int i = 0, slot = 0; i < getChildCount(); i++) {
            View cell = getChildAt(i);
            if (cell.getVisibility() == GONE) continue;
            int col = slot % columns, row = slot / columns;
            if (rtl) col = columns - col - 1;
            int x = col * width / columns, right = (col + 1) * width / columns;
            int y = row * height / rows, bottom = (row + 1) * height / rows;
            if (measure) {
                cell.measure(MeasureSpec.makeMeasureSpec(right-x, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(bottom-y, MeasureSpec.EXACTLY));
            } else cell.layout(x, y, right, bottom);
            slot++;
        }
    }
}
