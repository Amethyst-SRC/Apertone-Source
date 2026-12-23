package com.miuicam.recorder.settings;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import com.miuicam.recorder.R;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Read-only subpages of SettingsActivity. Route IDs never contain a URL or a file name. */
final class Acknowledgements {
    static final String PAGE = "credits";
    interface Navigate { void open(String page); }

    private enum Notice {
        FSR("notice.fsr", "AMD FidelityFX FSR 1", "MIT", "licenses/FidelityFX-FSR.txt"),
        ZXING("notice.zxing", "ZXing Core 3.5.3", "Apache 2.0", "licenses/ZXing.txt"),
        USB("notice.usb", "libusb 1.0.27", "LGPL 2.1+", "licenses/libusb.txt"),
        FONT("notice.oxanium", "Oxanium", "SIL OFL 1.1", "fonts/Oxanium-OFL.txt");

        final String page, project, license, asset;
        Notice(String page, String project, String license, String asset) {
            this.page = page;
            this.project = project;
            this.license = license;
            this.asset = asset;
        }
    }

    private static Notice notice(String page) {
        if (page != null) for (Notice n : Notice.values()) if (n.page.equals(page)) return n;
        return null;
    }

    static boolean handles(String page) { return PAGE.equals(page) || notice(page) != null; }
    static int title(String page) { return PAGE.equals(page) ? R.string.ack_title : R.string.ack_license; }

    private final Activity context;
    private final SettingsChrome chrome;
    private final Navigate navigate;
    private final int accent, primary, muted, surface;
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    Acknowledgements(Activity context, SettingsChrome chrome, int accent, Navigate navigate) {
        this.context = context;
        this.chrome = chrome;
        this.navigate = navigate;
        this.accent = accent;
        primary = context.getColor(R.color.settings_text);
        muted = context.getColor(R.color.settings_muted);
        surface = context.getColor(R.color.settings_surface);
    }

    void show(LinearLayout list, String page) {
        Notice selected = notice(page);
        if (selected != null) {
            showLicense(list, selected);
            return;
        }
        if (!PAGE.equals(page)) return;

        LinearLayout author = group(list, R.string.ack_author);
        contributor(author, "Amethyst", context.getString(R.string.ack_role, text(R.string.app_name)));

        LinearLayout sources = group(list, R.string.ack_source);
        project(sources, "NB Recorder", text(R.string.ack_nb_by), R.string.ack_nb,
                "https://github.com/wanan522z/NBRecorder", null);
        paragraph(sources, text(R.string.ack_pending), 13, muted, 6);
        project(sources, Notice.FSR.project, "Advanced Micro Devices, Inc.", R.string.ack_fsr,
                "https://github.com/GPUOpen-Effects/FidelityFX-FSR", Notice.FSR);

        LinearLayout design = group(list, R.string.ack_design);
        heading(design, "Xiaomi Camera & HyperOS", null);
        paragraph(design, text(R.string.ack_xiaomi), 14, primary, 4);
        paragraph(design, text(R.string.ack_independent), 13, muted, 6);

        LinearLayout libraries = group(list, R.string.ack_libraries);
        project(libraries, Notice.ZXING.project, text(R.string.ack_zxing_by), R.string.ack_zxing,
                "https://github.com/zxing/zxing", Notice.ZXING);
        project(libraries, Notice.USB.project, text(R.string.ack_usb_by), R.string.ack_usb,
                "https://github.com/libusb/libusb", Notice.USB);
        project(libraries, Notice.FONT.project, "The Oxanium Project Authors", R.string.ack_font,
                "https://github.com/sevmeyer/oxanium", Notice.FONT);

        LinearLayout references = group(list, R.string.ack_references);
        project(references, "Open Camera", "Mark Harman · GPL 3.0+", R.string.ack_open,
                "https://opencamera.org.uk/help.html", null);
        project(references, "Audio EQ Cookbook", "Robert Bristow-Johnson", R.string.ack_eq,
                "https://www.w3.org/TR/audio-eq-cookbook/", null);
        project(references, "ITU-R BS.1770", "ITU-R", R.string.ack_meter,
                "https://www.itu.int/rec/R-REC-BS.1770/en", null);
    }

    private int dp(int n) { return Math.round(n * context.getResources().getDisplayMetrics().density); }
    private String text(int id) { return context.getString(id); }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private LinearLayout group(LinearLayout list, int title) {
        if (title != 0) chrome.addSection(list, text(title));
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(surface, 16));
        int side = dp(RecorderControls.SETTINGS_ROW);
        card.setPaddingRelative(side, dp(6), side, dp(16));
        list.addView(card, -1, -2);
        return card;
    }

    private void separate(LinearLayout card) {
        if (card.getChildCount() == 0) return;
        View rule = new View(context);
        rule.setBackgroundColor(context.getColor(R.color.settings_divider));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) / 2));
        lp.topMargin = dp(12);
        lp.bottomMargin = dp(4);
        card.addView(rule, lp);
    }

    private TextView paragraph(LinearLayout card, String value, int size, int color, int top) {
        TextView label = new TextView(context);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(color);
        label.setLineSpacing(dp(2), 1f);
        label.setPaddingRelative(0, dp(top), 0, 0);
        label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        card.addView(label, -1, -2);
        return label;
    }

    private void action(TextView label, String description, Runnable run) {
        StateListDrawable states = new StateListDrawable();
        int pressed = context.getColor(R.color.settings_pressed);
        states.addState(new int[]{android.R.attr.state_pressed}, rounded(pressed, 8));
        states.addState(new int[]{android.R.attr.state_focused}, rounded(pressed, 8));
        states.addState(new int[0], rounded(surface, 8));
        label.setBackground(states);
        label.setMinHeight(dp(48));
        label.setFocusable(true);
        label.setContentDescription(description);
        label.setOnClickListener(v -> run.run());
    }

    private TextView heading(LinearLayout card, String name, String link) {
        separate(card);
        TextView title = paragraph(card, link == null ? name : name + "  ↗", 17,
                link == null ? primary : accent, link == null ? 10 : 0);
        title.setTypeface(medium);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        if (link != null) action(title, context.getString(R.string.ack_visit, name), () -> visit(link));
        return title;
    }

    private void contributor(LinearLayout card, String name, String role) {
        heading(card, name, null).setTextColor(accent);
        paragraph(card, role, 14, muted, 4);
    }

    private void project(LinearLayout card, String name, String by, int description, String url, Notice n) {
        heading(card, name, url);
        paragraph(card, by, 13, muted, 0);
        paragraph(card, text(description), 14, primary, 5);
        if (n != null) {
            TextView link = paragraph(card, n.license + "  ›", 14, accent, 0);
            action(link, context.getString(R.string.ack_read, name, n.license), () -> navigate.open(n.page));
        }
    }

    private void visit(String url) {
        try {
            context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(context, R.string.ack_unavailable, Toast.LENGTH_SHORT).show();
        }
    }

    private void showLicense(LinearLayout list, Notice n) {
        LinearLayout card = group(list, 0);
        heading(card, n.project, null);
        paragraph(card, n.license, 14, accent, 4);
        // Only the four packaged, small UTF-8 notices above can be opened.
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                context.getAssets().open(n.asset), StandardCharsets.UTF_8))) {
            StringBuilder body = new StringBuilder();
            String line;
            while ((line = in.readLine()) != null) body.append(line).append('\n');
            paragraph(card, body.toString(), 14, primary, 12).setTextIsSelectable(true);
        } catch (IOException error) {
            paragraph(card, text(R.string.ack_license_error), 14, muted, 12);
        }
    }
}
