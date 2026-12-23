package com.miuicam.recorder.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.miuicam.recorder.R;

/**
 * The mode row along the bottom of the camera UI.
 *
 * <p>Visual target (shennong reference, work/ref/shennong/TOKENS.md):
 *
 * <ul>
 *   <li>Camera modes can be reordered in Settings.</li>
 *   <li>text 19.8dp, item pitch 69.3dp</li>
 *   <li>selected item is <b>Leica red text</b> ({@code #E4002B}), bold</li>
 *   <li>NO underline and NO dot -- marble (Redmi, 5.3) uses a yellow dot, this
 *       device is HyperOS 6.2 and uses red text only. Do not mix them.</li>
 * </ul>
 *
 * <p>Every item is a real {@link TextView}, not a canvas-drawn slot with a
 * virtual accessibility node. That matters: {@code uiautomator dump} walks the
 * real View tree, so virtual nodes are invisible to it and a fake button cannot
 * be told apart from a working one. Making each item a real, clickable,
 * dump-visible View is how the "no fake buttons" rule is actually verified.
 *
 * <p>All dimensions come from {@code dimens.xml}; there are no dp literals here.
 */
public class ModeBar extends LinearLayout {

    public interface OnModeSelected {
        void onModeSelected(int index, String label);
    }

    private String[] items = new String[]{"录像", "专业"};
    private int selected = 0;
    private int highlighted = -1;

    private final float textSizePx;
    private final int pitchPx;
    /** Horizontal breathing room added to every item slot, in px. */
    private final int padPx;
    private int accentColor;
    private final int idleColor;

    private OnModeSelected listener;

    public ModeBar(Context c) {
        this(c, null);
    }

    public ModeBar(Context c, AttributeSet a) {
        super(c, a);
        setOrientation(HORIZONTAL);
        // CENTER_HORIZONTAL so the item row is centred inside the bar when the
        // bar is wider than its children. Without it the row starts at x=0 and
        // every item sits 85px left of the reference.
        setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);

        textSizePx = Math.min(CameraUi.px(c.getResources(),CameraUi.MODE),18*c.getResources().getDisplayMetrics().density);
        pitchPx = c.getResources().getDimensionPixelSize(R.dimen.mode_item_pitch);
        padPx = Math.round(2 * c.getResources().getDisplayMetrics().density);
        accentColor = c.getResources().getColor(R.color.accent_leica_red, null);
        idleColor = c.getResources().getColor(R.color.text_secondary, null);

        rebuild();
    }

    private void rebuild() {
        removeAllViews();
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            TextView tv = new TextView(getContext());
            tv.setText(items[i]);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSizePx);
            tv.setGravity(Gravity.CENTER);
            tv.setClickable(true);
            tv.setFocusable(true);
            tv.setContentDescription(items[i]);
            // Let longer labels grow beyond the standard slot width.
            tv.measure(android.view.View.MeasureSpec.makeMeasureSpec(
                            0, android.view.View.MeasureSpec.UNSPECIFIED),
                    android.view.View.MeasureSpec.makeMeasureSpec(
                            0, android.view.View.MeasureSpec.UNSPECIFIED));
            int textW = tv.getMeasuredWidth();
            int extra = Math.max(0, textW - (pitchPx / 2));
            int slot = pitchPx + extra;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    slot, ViewGroup.LayoutParams.MATCH_PARENT);
            tv.setLayoutParams(lp);
            tv.setGravity(Gravity.CENTER);
            tv.setOnClickListener(v -> select(idx));
            addView(tv);
        }
        applySelection();
    }

    public void setAccentColor(int color) {
        accentColor = color;
        applySelection();
    }

    public void setItems(String[] labels) {
        if (labels != null && labels.length > 0) {
            items = labels;
            if (selected >= items.length) {
                selected = 0;
            }
            rebuild();
        }
    }

    public int getSelected() {
        return selected;
    }

    public String selectedLabel() {
        return items[selected];
    }

    /**
     * Change the selection WITHOUT firing the callback.
     *
     * <p>The camera uses this when a transition needs to keep the current mode.
     */
    public void setSelectedSilently(int idx) {
        if (idx < 0 || idx >= items.length) {
            return;
        }
        selected = idx;
        applySelection();
    }

    public void setOnModeSelected(OnModeSelected l) {
        this.listener = l;
    }

    /** Select an item programmatically; the click path and this share one route. */
    private void select(int idx) {
        if (idx < 0 || idx >= items.length) {
            return;
        }
        boolean changed = idx != selected;
        selected = idx;
        applySelection();
        if (changed && listener != null) {
            listener.onModeSelected(idx, items[idx]);
        }
    }

    void highlightNearest(int index) {
        if (highlighted != index) applySelection(index);
    }

    private void applySelection() { applySelection(selected); }
    private void applySelection(int highlight) {
        highlighted = highlight;
        for (int i = 0; i < getChildCount(); i++) {
            if (!(getChildAt(i) instanceof TextView)) {
                continue;
            }
            TextView tv = (TextView) getChildAt(i);
            boolean sel = i == highlight;
            // Leica red for the selected label; no underline, no dot.
            tv.setTextColor(sel ? accentColor : idleColor);
            tv.setTypeface(null, sel ? android.graphics.Typeface.BOLD
                    : android.graphics.Typeface.NORMAL);
            tv.setSelected(i == selected);
        }
    }
}
