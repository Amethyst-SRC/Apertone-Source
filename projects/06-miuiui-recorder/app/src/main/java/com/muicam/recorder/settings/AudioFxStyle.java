package com.miuicam.recorder.settings;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.widget.Button;
import android.widget.TextView;
import com.miuicam.recorder.R;
import com.miuicam.recorder.ui.CameraGlassPanel;

/** The preview editor and standalone settings share controls, but have distinct palettes. */
final class AudioFxStyle {
    final int surface, foreground, muted, control, plot, divider, accent, selected;
    final int selectedText, onAccent, switchOff, switchOn, error, telemetry, focus;
    private final float density;

    final boolean glass;

    AudioFxStyle(Context context, CameraSettings settings, boolean glass) {
        this.glass = glass;
        density = context.getResources().getDisplayMetrics().density;
        if (glass) {
            surface = 0xff28282c;
            foreground = Color.WHITE;
            muted = CameraGlassPanel.MUTED;
            control = CameraGlassPanel.CONTROL;
            plot = CameraGlassPanel.PLOT;
            divider = CameraGlassPanel.DIVIDER;
            accent = CameraPalette.glassInk(settings);
            switchOn = accent;
            selected = (accent & 0xffffff) | 0x32000000;
            selectedText = CameraPalette.legible(accent, Color.WHITE, 0xff535357, 3.2);
            onAccent = CameraPalette.onSwatch(accent);
            focus = accent;
            switchOff = CameraGlassPanel.TRACK;
            error = 0xffffa1ad;
            telemetry = 0x6085cace;
            return;
        }
        surface = context.getColor(R.color.settings_surface);
        foreground = context.getColor(R.color.settings_text);
        muted = context.getColor(R.color.settings_muted);
        control = CameraPalette.blend(surface, foreground, .058f);
        plot = CameraPalette.blend(surface, foreground, .023f);
        divider = context.getColor(R.color.settings_divider);
        int swatch = CameraPalette.settingsColor(settings);
        switchOn = swatch;
        int toned = CameraPalette.blend(swatch, foreground, .16f);
        accent = CameraPalette.legible(toned, foreground, surface, 4.5);
        selected = CameraPalette.blend(control, swatch, .13f);
        selectedText = CameraPalette.legible(accent, foreground, selected, 4.5);
        onAccent = CameraPalette.onSwatch(accent);
        focus = CameraPalette.legible(CameraPalette.blend(control, accent, .65f), foreground, control, 3);
        switchOff = context.getColor(R.color.settings_switch_off);
        error = CameraPalette.legible(
                Color.red(surface) > 128 ? 0xffb3263e : 0xffffa1ad, foreground, surface, 4.5);
        telemetry = CameraPalette.blend(plot, muted, .25f);
    }

    int dp(float value) { return Math.round(value * density); }

    GradientDrawable rounded(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    RippleDrawable press(int color, int radius) {
        int ripple = (foreground & 0x00ffffff) | 0x17000000;
        return new RippleDrawable(ColorStateList.valueOf(ripple),
                color == Color.TRANSPARENT ? null : rounded(color, radius), rounded(Color.WHITE, radius));
    }

    TextView heading(TextView view) {
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    void action(Button view, boolean emphasized) {
        view.setTextColor(emphasized ? onAccent : foreground);
        view.setBackground(press(emphasized ? accent : control, 14));
    }
}
