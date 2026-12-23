package com.miuicam.recorder.ui;

import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.miuicam.recorder.R;
import com.miuicam.recorder.settings.CameraPalette;

/** A local, read-only preview. No implicit navigation or clipboard writes on detection. */
final class QrResultSheet extends Dialog {
    private final LinearLayout body;
    private final int text, track;

    QrResultSheet(Context context, String value, int accent) {
        super(context);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setCanceledOnTouchOutside(true);
        text = context.getColor(R.color.settings_text);
        track = context.getColor(R.color.settings_track);
        String host = QrDecoder.webHost(value);
        body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(10), dp(20), dp(21));
        body.setBackground(round(context.getColor(R.color.settings_surface), 26));
        View handle = new View(context);
        handle.setBackground(round(context.getColor(R.color.settings_divider), 3));
        LinearLayout.LayoutParams grip = new LinearLayout.LayoutParams(dp(34), dp(4));
        grip.gravity = Gravity.CENTER_HORIZONTAL;
        body.addView(handle, grip);

        TextView title = new TextView(context);
        title.setText(host == null ? "二维码内容" : "二维码链接");
        title.setTextSize(20);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setTextColor(text);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(14), 0, dp(16));
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        body.addView(title, -1, -2);

        ScrollView details = new ScrollView(context) {
            @Override protected void onMeasure(int width, int height) {
                int max = getResources().getDisplayMetrics().heightPixels / 3;
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(Math.min(max, MeasureSpec.getSize(height)),
                        MeasureSpec.AT_MOST));
            }
        };
        details.setBackground(round(context.getColor(R.color.settings_background), 16));
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(14), dp(16), dp(14));
        if (host != null) {
            TextView domain = new TextView(context);
            domain.setText(host);
            domain.setTextColor(text);
            domain.setTextSize(16);
            domain.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            domain.setPadding(0, 0, 0, dp(4));
            content.addView(domain, -1, -2);
        }
        TextView data = new TextView(context);
        data.setText(value);
        data.setTextColor(host == null ? text : context.getColor(R.color.settings_muted));
        data.setTextSize(host == null ? 16 : 14);
        data.setLineSpacing(dp(3), 1);
        data.setTextIsSelectable(true);
        data.setHighlightColor(Color.argb(70, Color.red(accent), Color.green(accent), Color.blue(accent)));
        content.addView(data, -1, -2);
        details.addView(content, -1, -2);
        body.addView(details, -1, -2);

        LinearLayout actions = new LinearLayout(context);
        actions.setPadding(0, dp(20), 0, 0);
        body.addView(actions, -1, -2);
        Button secondary = button(host == null ? "取消" : "复制链接", track, text);
        secondary.setOnClickListener(v -> {
            if (host == null) dismiss();
            else copy(value);
        });
        actions.addView(secondary, new LinearLayout.LayoutParams(0, -2, 1));
        Button primary = button(host == null ? "复制内容" : "打开链接", accent, CameraPalette.onSwatch(accent));
        primary.setOnClickListener(v -> {
            if (host == null) {
                copy(value);
                return;
            }
            try {
                context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(value).normalizeScheme())
                        .addCategory(Intent.CATEGORY_BROWSABLE));
                dismiss();
            } catch (ActivityNotFoundException | SecurityException e) {
                Toast.makeText(context, "无法打开网页，可复制链接后在浏览器中查看", Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, -2, 1);
        right.setMarginStart(dp(12));
        actions.addView(primary, right);
        setContentView(body);
        Window window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.BOTTOM);
        window.getDecorView().setPadding(dp(12), 0, dp(12), dp(16));
        window.setDimAmount(.42f);
        window.setLayout(Math.min(context.getResources().getDisplayMetrics().widthPixels, dp(540)), -2);
    }

    @Override protected void onStart() {
        super.onStart();
        body.setTranslationY(dp(32));
        body.setAlpha(0f);
        body.animate().translationY(0).alpha(1).setDuration(220)
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    private void copy(String value) {
        ClipboardManager clipboard = getContext().getSystemService(ClipboardManager.class);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(ClipData.newPlainText("二维码", value));
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(getContext(), "已复制二维码内容", Toast.LENGTH_SHORT).show();
        dismiss();
    }

    private Button button(String label, int fill, int ink) {
        Button button = new Button(getContext(), null, android.R.attr.borderlessButtonStyle);
        button.setText(label);
        button.setTextColor(ink);
        button.setTextSize(16);
        button.setMinHeight(dp(48));
        button.setPadding(dp(4), dp(10), dp(4), dp(10));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x1a808080), round(fill, 32), null));
        return button;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        return bg;
    }

    private int dp(int value) {
        return Math.round(value * getContext().getResources().getDisplayMetrics().density);
    }
}
