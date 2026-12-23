package com.miuicam.recorder.settings;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.HashMap;
import java.util.Map;

/** Reads and writes NB Recorder FX v1 presets through the camera settings catalog. */
final class AudioFxPresets {
    static final String SAVED = "audio.presets.";
    static final int MAX_BYTES = 1024 * 1024;
    private static final String PREFIX = "audio.fx.";
    static final String ACTIVE_NAME = PREFIX + "name";
    private static final String SCHEMA = "nbrecorder.fx.v1";

    static String name(String value) throws JSONException {
        String name = value.trim();
        if (name.isEmpty() || name.length() > 64) throw new JSONException("请输入 1–64 个字符的预设名称");
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isISOControl(c) || "/:*?<>\"|".indexOf(c) >= 0 || c == 92)
                throw new JSONException("预设名称含无效字符");
        }
        return name;
    }

    static int bandCount(CameraSettings settings) {
        String stored = settings.get(PREFIX + "bandCount", "");
        if (!stored.isEmpty()) {
            try { return Math.max(0, Math.min(16, Integer.parseInt(stored))); }
            catch (NumberFormatException ignored) {}
        }
        int count = 5;
        for (String key : settings.savedKeys(PREFIX + "band.")) {
            int dot = key.indexOf('.');
            if (dot > 0) {
                try { count = Math.max(count, Math.min(16, Integer.parseInt(key.substring(0, dot)))); }
                catch (NumberFormatException ignored) {}
            }
        }
        return count;
    }

    static String activeName(CameraSettings settings) { return settings.get(ACTIVE_NAME, "当前音效"); }

    static String export(CameraSettings settings, String name) throws JSONException {
        JSONObject preset = new JSONObject().put("schema", SCHEMA).put("name", name);
        JSONArray bands = new JSONArray();
        int count = bandCount(settings);
        for (int i = 0; i < count; i++) bands.put(new JSONObject());
        for (JSONObject item : settings.groupItems(PREFIX)) {
            String key = item.getString("key");
            Field field = new Field(key, preset, bands);
            if (field.band >= count) continue;
            String value = settings.get(key, item.getString("default"));
            String kind = item.getString("type");
            if ("number".equals(kind)) {
                double number = CameraSettings.validNumber(item, value)
                        ? Double.parseDouble(value) : item.getDouble("default");
                field.object.put(field.key, number);
            } else if ("toggle".equals(kind)) {
                field.object.put(field.key, "true".equals(value));
            } else {
                JSONArray options = item.getJSONArray("options");
                int index = 0;
                while (index < options.length() && !value.equals(options.getString(index))) index++;
                field.object.put(field.key, index == options.length() ? 0 : index);
            }
        }
        return preset.put("bands", bands).toString(2);
    }

    static void apply(CameraSettings settings, String text) throws JSONException {
        if (text.length() > MAX_BYTES) throw new JSONException("预设不能超过 1 MB");
        JSONObject preset = new JSONObject(text);
        if (!SCHEMA.equals(preset.optString("schema"))) throw new JSONException("请选择 NB Recorder FX v1 预设");
        JSONArray bands = preset.getJSONArray("bands");
        if (bands.length() > 16) throw new JSONException("最多 16 个均衡频段");

        Map<String, String> values = new HashMap<>();
        String title = preset.optString("name", "当前音效").trim();
        if (!title.isEmpty() && title.length() <= 64) values.put(ACTIVE_NAME, title);
        values.put(PREFIX + "bandCount", Integer.toString(bands.length()));
        for (JSONObject item : settings.groupItems(PREFIX)) {
            String key = item.getString("key");
            Field field = new Field(key, preset, bands);
            if (field.band >= bands.length()) continue;
            Object raw = field.object.opt(field.key);
            String value = item.getString("default");
            if ("number".equals(item.getString("type")) && raw != null) {
                value = raw.toString();
                if (!CameraSettings.validNumber(item, value)) throw invalid(item);
            } else if ("choice".equals(item.getString("type")) && raw != null) {
                JSONArray options = item.getJSONArray("options");
                double index = field.object.getDouble(field.key);
                if (!(index >= 0 && index < options.length() && index == (int)index)) throw invalid(item);
                value = options.getString((int)index);
            } else if ("toggle".equals(item.getString("type"))) {
                if (raw != null) {
                    if (!(raw instanceof Boolean)) throw invalid(item);
                    value = raw.toString();
                } else if ("gate".equals(field.key)) {
                    value = String.valueOf(preset.optBoolean("denoise") && preset.optInt("noiseMode") == 1);
                } else if (("enabled".equals(field.key) && field.band < 0) || "limiter".equals(field.key)) {
                    value = "true";
                } else if ("enabled".equals(field.key) && field.band >= 0) {
                    value = "true";
                }
            }
            values.put(key, value);
        }
        settings.replaceGroup(PREFIX, values);
    }

    private static JSONException invalid(JSONObject item) {
        return new JSONException(item.optString("title") + "参数无效");
    }

    private static final class Field {
        final int band;
        final String key;
        final JSONObject object;

        Field(String preference, JSONObject preset, JSONArray bands) throws JSONException {
            String path = preference.substring(PREFIX.length());
            if (path.startsWith("band.")) {
                int dot = path.indexOf('.', 5);
                band = Integer.parseInt(path.substring(5, dot)) - 1;
                key = path.substring(dot + 1);
                object = band < bands.length() ? bands.getJSONObject(band) : new JSONObject();
            } else {
                band = -1;
                key = "gain".equals(path) ? "manualGainDb" : "agc".equals(path) ? "autoGain" : path;
                object = preset;
            }
        }
    }
}
