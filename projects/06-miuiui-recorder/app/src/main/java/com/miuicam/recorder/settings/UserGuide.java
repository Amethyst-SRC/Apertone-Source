package com.miuicam.recorder.settings;

import android.content.res.Resources;
import com.miuicam.recorder.R;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Read-only guide. Routes are stable across locale changes and never become preference keys. */
final class UserGuide {
    static final String HOME = "功能介绍";

    private enum Chapter {
        CAMERA(R.array.guide_camera), PRO(R.array.guide_pro), LUT(R.array.guide_lut),
        VIDEO(R.array.guide_video), STAMP(R.array.guide_stamp), MIC(R.array.guide_mic),
        EFFECTS(R.array.guide_effects), SETTINGS(R.array.guide_settings);

        final int resource;
        final String route;
        Chapter(int resource) {
            this.resource = resource;
            route = "guide/" + name();
        }
    }

    private final Chapter current;
    private final String[][] chapters = new String[Chapter.values().length][];
    private final String homeTitle, noResults;

    static UserGuide open(Resources resources, String route) {
        if (HOME.equals(route)) return new UserGuide(resources, null);
        if (route != null && route.startsWith("guide/")) {
            for (Chapter c : Chapter.values()) {
                if (c.route.equals(route)) return new UserGuide(resources, c);
            }
        }
        return null;
    }

    private UserGuide(Resources resources, Chapter current) {
        this.current = current;
        homeTitle = resources.getString(R.string.guide_title);
        noResults = resources.getString(R.string.guide_empty);
        for (Chapter c : Chapter.values()) {
            if (current == null || current == c) chapters[c.ordinal()] = resources.getStringArray(c.resource);
        }
    }

    boolean home() { return current == null; }
    String title() { return home() ? homeTitle : chapters[current.ordinal()][0]; }

    private static boolean matches(String haystack, String[] terms) {
        String lower = haystack.toLowerCase(Locale.ROOT);
        for (String term : terms) if (!lower.contains(term)) return false;
        return true;
    }

    // Each array starts with the chapter title and short description, then question/answer pairs.
    JSONArray rows(String query) {
        JSONArray rows = new JSONArray();
        String input = home() ? query.trim().toLowerCase(Locale.ROOT) : "";
        String[] terms = input.isEmpty() ? new String[0] : input.split("\\s+");
        try {
            for (Chapter c : Chapter.values()) {
                if (!home() && c != current) continue;
                String[] pairs = chapters[c.ordinal()];
                if (home() && terms.length == 0) {
                    rows.put(new JSONObject().put("type", "page").put("page", c.route)
                            .put("title", pairs[0]).put("summary", pairs[1]));
                    continue;
                }
                boolean first = true;
                for (int i = 2; i + 1 < pairs.length; i += 2) {
                    if (home() && !matches(pairs[0] + " " + pairs[i] + " " + pairs[i + 1], terms)) continue;
                    if (first && home()) rows.put(new JSONObject().put("type", "heading").put("title", pairs[0]));
                    first = false;
                    rows.put(new JSONObject().put("type", "note").put("title", pairs[i]).put("summary", pairs[i + 1]));
                }
            }
            if (rows.length() == 0) rows.put(new JSONObject().put("type", "note").put("title", noResults));
        } catch (JSONException error) {
            throw new IllegalStateException("Cannot build guide rows", error);
        }
        return rows;
    }
}
