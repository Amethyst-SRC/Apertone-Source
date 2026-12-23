package com.miuicam.recorder.watermark;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.location.Location;
import com.miuicam.recorder.engine.CaptureLocation;
import com.miuicam.recorder.settings.CameraSettings;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import org.json.JSONException;
import org.json.JSONObject;

/** Immutable shutter-time text. No location lookup, persistence or network access. */
public final class PhotoStamp {
    private final VideoStamp text;

    private PhotoStamp(VideoStamp text) {
        this.text = text;
    }

    public static JSONObject read(CameraSettings settings) {
        boolean enabled = settings.enabled("watermark.enabled", false);
        JSONObject o;
        try { o = new JSONObject(settings.get("photo.stamp", "{}")); }
        catch (JSONException invalid) { o = new JSONObject(); }
        try {
            // The old photo types share one editable layout. Keep their content and appearance.
            o.put("type", StampLayout.TECH);
            if (!o.has("position")) o.put("position", 0);
            o.put("on", enabled);
        } catch (JSONException invalid) { throw new IllegalArgumentException(invalid); }
        return VideoStamp.normalize(o);
    }

    public static PhotoStamp capture(Context context, CameraSettings settings, long time, Location fix) {
        if (!settings.enabled("watermark.enabled", false)) return null;
        JSONObject options = read(settings);
        String coordinates = "";
        if (options.optBoolean("location") && fix != null && settings.enabled("general.location", false)
                && CaptureLocation.hasPermission(context)) {
            coordinates = coordinates(fix.getLatitude(), fix.getLongitude());
        }
        return make(context, options, time, coordinates);
    }

    public static PhotoStamp sample(Context context, JSONObject options) {
        return make(context, options, System.currentTimeMillis(), "31.2304° N  121.4737° E");
    }

    private static String coordinates(double lat, double lon) {
        if (!(Math.abs(lat) <= 90 && Math.abs(lon) <= 180)) return "";
        return String.format(Locale.US, "%.4f° %s  %.4f° %s", Math.abs(lat), lat < 0 ? "S" : "N",
                Math.abs(lon), lon < 0 ? "W" : "E");
    }

    /** Only the platform model and manufacturer. Never use the user-editable device name. */
    public static String modelName() {
        String model = StampLayout.clean(android.os.Build.MODEL);
        String maker = StampLayout.clean(android.os.Build.MANUFACTURER);
        if (model.isEmpty() || "unknown".equalsIgnoreCase(model)) return "";
        if (maker.isEmpty() || "unknown".equalsIgnoreCase(maker)
                || model.regionMatches(true, 0, maker, 0, maker.length())) return model;
        return maker + " " + model;
    }

    private static PhotoStamp make(Context context, JSONObject o, long time, String place) {
        String custom = StampLayout.clean(o.optString("custom", ""));
        String model = o.optBoolean("model") ? modelName() : "";
        boolean date = o.optBoolean("date", true), clock = o.optBoolean("time", true);
        String format = date ? (clock ? "yyyy-MM-dd HH:mm:ss" : "yyyy-MM-dd") : "HH:mm:ss";
        String line = date || clock ? new SimpleDateFormat(format, Locale.US).format(new Date(time)) : "";
        if (!o.optBoolean("location")) place = "";
        if (custom.isEmpty() && model.isEmpty() && line.isEmpty() && place.isEmpty()) return null;
        return new PhotoStamp(new VideoStamp(context, o, new String[]{custom, model, line, place}));
    }

    public void draw(Canvas canvas, int width, int height) {
        Bitmap bitmap = text.render(null, "");
        if (bitmap == null) return;
        canvas.drawBitmap(bitmap, null, text.place(width, height, bitmap.getWidth(), bitmap.getHeight()),
                new Paint(Paint.FILTER_BITMAP_FLAG));
        if (!canvas.isHardwareAccelerated()) bitmap.recycle();
    }
}
