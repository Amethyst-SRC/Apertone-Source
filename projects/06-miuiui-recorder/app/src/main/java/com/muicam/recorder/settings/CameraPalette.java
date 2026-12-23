package com.miuicam.recorder.settings;

import android.content.Context;
import android.graphics.Color;
import android.view.ContextThemeWrapper;
import com.miuicam.recorder.R;
import org.json.JSONArray;
import java.util.Locale;

/** Camera and settings use independent defaults, regardless of swatch order. */
public final class CameraPalette {
    static final String PAGE = "界面配色";
    static final String CAMERA = "camera.accent", SETTINGS = "settings.accent";
    static final String CUSTOM = "custom";

    private CameraPalette() {}

    static String defaultColor(String key) {
        return SETTINGS.equals(key) ? "#3482ff" : "#e4002b";
    }

    static JSONArray presets(CameraSettings settings) {
        return settings.page(PAGE).optJSONObject(0).optJSONArray("options");
    }

    static String name(CameraSettings settings, String value) {
        JSONArray choices = presets(settings);
        JSONArray names = settings.page(PAGE).optJSONObject(0).optJSONArray("names");
        for (int i = 0; i < choices.length(); i++)
            if (choices.optString(i).equals(value)) return names.optString(i);
        return "自定义";
    }

    static String selection(CameraSettings settings, String key) {
        JSONArray choices = presets(settings);
        String stored = settings.get(key, defaultColor(key));
        // Old preset values follow their replacement. Explicit custom RGB values stay intact.
        if ("#55a6e8".equalsIgnoreCase(stored)) stored = defaultColor(SETTINGS);
        if (CUSTOM.equals(stored) && custom(settings, key) != null) return CUSTOM;
        for (int i = 0; i < choices.length(); i++)
            if (choices.optString(i).equalsIgnoreCase(stored)) return choices.optString(i);
        return defaultColor(key);
    }

    static String custom(CameraSettings settings, String key) {
        String stored = settings.get(key + ".custom", "");
        return stored.matches("#[0-9a-fA-F]{6}") ? stored : null;
    }

    static String hex(int color) { return String.format(Locale.ROOT, "#%06X", color & 0xffffff); }

    static int color(CameraSettings settings, String key) {
        String selected = selection(settings, key);
        return Color.parseColor(CUSTOM.equals(selected) ? custom(settings, key) : selected);
    }

    public static int color(CameraSettings settings) { return color(settings, CAMERA); }
    public static int settingsColor(CameraSettings settings) { return color(settings, SETTINGS); }

    /** Preserve the swatch for fills. Only lift dark text and thin marks on the viewfinder. */
    public static int viewfinderInk(int color) {
        return legible(color, Color.WHITE, 0xff141416, 3.0);
    }

    /** Lift only the rendered ink to keep very dark swatches visible through the scrim. */
    public static int glassInk(CameraSettings settings) {
        return legible(color(settings), Color.WHITE, 0xff48484c, 3.0);
    }

    public static boolean darkFill(int color) { return luminance(color) < .07; }

    static int switchThumb(int track) {
        return contrast(Color.WHITE, track) >= 3 ? Color.WHITE : 0xff242429;
    }

    static int switchBorder(int track, int surface) {
        return contrast(track, surface) >= 1.65 ? Color.TRANSPARENT
                : blend(track, onSwatch(track), .35f);
    }

    static Context editorContext(Context owner, CameraSettings settings, boolean live) {
        if (!live) return settingsContext(owner, settings);
        ContextThemeWrapper dark = new ContextThemeWrapper(owner, android.R.style.Theme_Material_NoActionBar);
        dark.getTheme().applyStyle(overlay(color(settings)), true);
        return dark;
    }

    public static Context settingsContext(Context context, CameraSettings settings) {
        ContextThemeWrapper theme = new ContextThemeWrapper(context, R.style.Theme_CameraSettings);
        theme.getTheme().applyStyle(overlay(settingsColor(settings)), true);
        return theme;
    }

    static int overlay(int color) {
        switch (color) {
            case 0xffffb400: return R.style.ThemeOverlay_CameraAccent_Amber;
            case 0xfff87b61: return R.style.ThemeOverlay_CameraAccent_Coral;
            case 0xff83bb69: return R.style.ThemeOverlay_CameraAccent_Green;
            case 0xff3482ff: return R.style.ThemeOverlay_CameraAccent_Blue;
            case 0xffe4002b: return R.style.ThemeOverlay_CameraAccent_Red;
            default: return R.style.ThemeOverlay_CameraAccent_Neutral;
        }
    }

    static int textColor(Context context, int accent) {
        return legible(accent, context.getColor(R.color.settings_text),
                context.getColor(R.color.settings_surface), 4.5);
    }

    static int legible(int color, int foreground, int background, double minimum) {
        for (int i = 0; i < 10; i++) {
            int mixed = blend(color, foreground, i / 10f);
            if (contrast(mixed, background) >= minimum) return mixed;
        }
        return foreground;
    }

    public static int onSwatch(int color) {
        return contrast(Color.WHITE, color) >= 4.5 ? Color.WHITE : Color.BLACK;
    }

    static int blend(int source, int target, float t) {
        return Color.rgb(Math.round(Color.red(source) * (1 - t) + Color.red(target) * t),
                Math.round(Color.green(source) * (1 - t) + Color.green(target) * t),
                Math.round(Color.blue(source) * (1 - t) + Color.blue(target) * t));
    }

    private static double contrast(int a, int b) {
        double first = luminance(a) + .05, second = luminance(b) + .05;
        return Math.max(first, second) / Math.min(first, second);
    }

    private static double luminance(int color) {
        return .2126 * linear(Color.red(color)) + .7152 * linear(Color.green(color)) + .0722 * linear(Color.blue(color));
    }

    private static double linear(int channel) {
        double level = channel / 255.0;
        return level <= .04045 ? level / 12.92 : Math.pow((level + .055) / 1.055, 2.4);
    }
}
