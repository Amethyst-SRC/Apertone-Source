package com.miuicam.recorder.settings;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.miuicam.recorder.R;

/** Shared typography, toolbar, group heading and navigation geometry for Settings and diagnostics. */
final class SettingsChrome {
    private final Context context;
    private final int primaryText, secondaryText;

    SettingsChrome(Context context) {
        this.context=context;
        primaryText=context.getColor(R.color.settings_text);
        secondaryText=context.getColor(R.color.settings_muted);
    }

    private int dp(float n) { return Math.round(n*context.getResources().getDisplayMetrics().density); }
    int sideInset() { return dp(16 + Math.max(0, context.getResources().getConfiguration().screenWidthDp - 620) / 2f); }

    private TextView text(String s,int size,int color) {
        TextView v=new TextView(context);
        v.setText(s);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    TextView compactTitle(FrameLayout toolbar,String title) {
        TextView small = text(title, 18, primaryText);
        small.setGravity(Gravity.CENTER);
        small.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        small.setPaddingRelative(dp(64), 0, dp(64), 0);
        small.setSingleLine();
        small.setEllipsize(android.text.TextUtils.TruncateAt.END);
        small.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        toolbar.addView(small, -1, -1);
        return small;
    }

    TextView largeTitle(String title) {
        TextView large = text(title, 30, primaryText);
        large.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        large.setMinHeight(dp(68));
        large.setPaddingRelative(sideInset() + dp(10), dp(10), sideInset() + dp(10), dp(12));
        if (Build.VERSION.SDK_INT >= 28) large.setAccessibilityHeading(true);
        return large;
    }

    void icon(FrameLayout bar, boolean right, String label, Runnable click) {
        View icon = new View(context) {
            final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                canvas.save();
                canvas.translate(getWidth() / 2f, getHeight() / 2f);
                float density = getResources().getDisplayMetrics().density;
                canvas.scale(density, density);
                pen.setColor(primaryText);
                pen.setStrokeWidth(1.8f);
                pen.setStrokeCap(Paint.Cap.ROUND);
                pen.setStyle(Paint.Style.STROKE);
                if (right) {
                    canvas.drawCircle(0, 0, 8.5f, pen);
                    canvas.drawLine(0, -1, 0, 4, pen);
                    canvas.drawPoint(0, -4.5f, pen);
                } else {
                    if (getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) canvas.scale(-1, 1);
                    canvas.drawLine(-8, 0, 9, 0, pen);
                    canvas.drawLine(-8, 0, -2, -6, pen);
                    canvas.drawLine(-8, 0, -2, 6, pen);
                }
                canvas.restore();
            }
        };
        icon.setContentDescription(label);
        icon.setFocusable(true);
        icon.setOnClickListener(v -> click.run());
        FrameLayout.LayoutParams size = new FrameLayout.LayoutParams(
                dp(48), dp(48), (right ? Gravity.END : Gravity.START) | Gravity.CENTER_VERTICAL);
        size.setMarginStart(dp(12));
        size.setMarginEnd(dp(12));
        bar.addView(icon, size);
    }

    ImageView addChevron(LinearLayout row) {
        ImageView arrow = new ImageView(context);
        arrow.setImageResource(R.drawable.ic_settings_next);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(10), dp(16));
        lp.gravity = Gravity.CENTER_VERTICAL;
        lp.setMarginStart(dp(8));
        row.addView(arrow, lp);
        return arrow;
    }

    void addSection(LinearLayout list, String title) {
        TextView section = text(title, 13, secondaryText);
        section.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        section.setPaddingRelative(dp(10), dp(16), dp(10), dp(8));
        if (Build.VERSION.SDK_INT >= 28) section.setAccessibilityHeading(true);
        list.addView(section, -1, -2);
    }

}
