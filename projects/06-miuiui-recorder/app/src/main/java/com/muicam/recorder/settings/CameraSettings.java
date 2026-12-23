package com.miuicam.recorder.settings;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Scanner;

/** Editable catalog in assets/camera_settings.json. Keys are stable across UI translations.
 * Values are stored by key. Register a SharedPreferences listener to bind a capture feature. */
public final class CameraSettings {
    private final SharedPreferences store;
    private final JSONObject catalog;

    public CameraSettings(Context context) {
        store = context.getSharedPreferences("camera_settings", Context.MODE_PRIVATE);
        try (InputStream in = context.getAssets().open("camera_settings.json");
             Scanner scanner = new Scanner(in, "UTF-8").useDelimiter("\\A")) {
            catalog = new JSONObject(scanner.next());
        } catch (IOException | JSONException ex) {
            throw new IllegalStateException("Invalid camera settings catalog", ex);
        }
    }
    public JSONArray page(String id) { return catalog.optJSONArray(id); }

    JSONObject choice(String key) {
        if (key == null || key.isEmpty()) return null;
        for (JSONObject item : groupItems(key)) {
            if (key.equals(item.optString("key")) && "choice".equals(item.optString("type"))) return item;
        }
        return null;
    }
    public String get(String key, String fallback) { return store.getString(key, fallback); }
    public void set(String key, String value) { store.edit().putString(key, value).apply(); }

    public void savePhotoStamp(JSONObject options) {
        store.edit().putString("photo.stamp", options.toString())
                .putString("watermark.enabled", String.valueOf(options.optBoolean("on"))).apply();
    }

    public void selectedLut(com.miuicam.recorder.engine.LutEffect effect) {
        store.edit().putString("last.pro.filter",Integer.toString(Math.max(0,effect.builtIn)))
                .putString("last.pro.custom",effect.cube==null?"":effect.id).apply();
    }
    public void forgetLut(String id) {
        SharedPreferences.Editor edit=store.edit().remove("pro.strength."+id);
        if(id.equals(get("last.pro.custom","")))edit.remove("last.pro.custom");
        edit.apply();
    }

    void restorePalette() {
        // Use the same per-surface defaults as a fresh install.
        store.edit().remove(CameraPalette.CAMERA).remove(CameraPalette.SETTINGS)
                .remove(CameraPalette.CAMERA+".custom").remove(CameraPalette.SETTINGS+".custom").apply();
    }

    void setPalette(String key, String choice, String custom) {
        SharedPreferences.Editor edit = store.edit();
        if (custom != null) edit.putString(key + ".custom", custom);
        edit.putString(key, choice).apply();
    }
    public boolean enabled(String key, boolean fallback) {
        return Boolean.parseBoolean(get(key, String.valueOf(fallback)));
    }

    public List<String> modeOrder(String[] availableModes) {
        List<String> defaults = java.util.Arrays.asList(availableModes);
        List<String> ordered = new ArrayList<>();
        for (String mode : get("layout.modes", "").split(","))
            if (defaults.contains(mode) && !ordered.contains(mode)) ordered.add(mode);
        for (String mode : defaults)
            if (!ordered.contains(mode)) ordered.add(mode);
        return ordered;
    }

    public int boundedInt(String key, int min, int max, int fallback) {
        try {
            int value = Integer.parseInt(get(key, ""));
            return value >= min && value <= max ? value : fallback;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    public double number(String page, String key) {
        JSONArray items = catalog.optJSONArray(page);
        if (items != null) {
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (key.equals(item.optString("key"))) {
                    String value = get(key, item.optString("default"));
                    return validNumber(item, value) ? Double.parseDouble(value) : item.optDouble("default");
                }
            }
        }
        throw new IllegalArgumentException("Missing numeric configuration " + key);
    }

    static boolean validNumber(JSONObject item, String value) {
        try {
            double number = Double.parseDouble(value);
            return number >= item.optDouble("min") && number <= item.optDouble("max");
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    List<JSONObject> groupItems(String prefix) {
        List<JSONObject> matches = new ArrayList<>();
        for (Iterator<String> pages = catalog.keys(); pages.hasNext();) {
            JSONArray items = catalog.optJSONArray(pages.next());
            if (items == null) continue;
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item != null && item.optString("key").startsWith(prefix)) matches.add(item);
            }
        }
        return matches;
    }

    List<String> savedKeys(String prefix) {
        List<String> keys = new ArrayList<>();
        for (String key : store.getAll().keySet())
            if (key.startsWith(prefix)) keys.add(key.substring(prefix.length()));
        java.util.Collections.sort(keys);
        return keys;
    }

    // Move the saved document and its display name in one edit. Never reset the running chain.
    void changeSavedPreset(String old, String next, String document) {
        SharedPreferences.Editor edit=store.edit().remove(AudioFxPresets.SAVED+old);
        if(next!=null)edit.putString(AudioFxPresets.SAVED+next,document);
        if(old.equals(AudioFxPresets.activeName(this))){
            if(next==null)edit.remove(AudioFxPresets.ACTIVE_NAME);
            else edit.putString(AudioFxPresets.ACTIVE_NAME,next);
        }
        edit.apply();
    }

    void replaceGroup(String prefix, Map<String, String> values) {
        SharedPreferences.Editor editor = store.edit();
        for (String key : store.getAll().keySet())
            if (key.startsWith(prefix)) editor.remove(key);
        for (Map.Entry<String, String> entry : values.entrySet())
            editor.putString(entry.getKey(), entry.getValue());
        editor.apply();
    }

    public void reset() { store.edit().clear().apply(); }
    public void subscribe(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        store.registerOnSharedPreferenceChangeListener(listener);
    }
    public void unsubscribe(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        store.unregisterOnSharedPreferenceChangeListener(listener);
    }
}
