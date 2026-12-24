package com.miuicam.recorder.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.net.Uri;
import android.util.ArrayMap;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import com.miuicam.recorder.R;
import com.miuicam.recorder.engine.AudioDevices;
import com.miuicam.recorder.usb.CameraUsbPermission;
import java.util.ArrayList;
import org.json.JSONArray;
import org.json.JSONObject;

public final class SettingsActivity extends Activity {
    private static final int SUBPAGE = 1, IMPORT_FX = 810, EXPORT_FX = 811, CAPTURE_LOCATION = 812;
    private static final String[] TABS = {"拍照", "录像", "通用"};
    private final ArrayMap<String, ArrayList<RadioOption>> radioGroups = new ArrayMap<>();
    private final ArrayList<Runnable> valueBindings = new ArrayList<>();
    private int[] tabScroll = new int[TABS.length];
    private CameraSettings settings;
    private JSONObject choice;
    private String subpage;
    private UserGuide guide;
    private String guideQuery = "";
    private LinearLayout tabs, list;
    private View tabIndicator;
    private FrameLayout tabShelf;
    private int tab, scrollRequest;
    private int background, surface, primaryText, secondaryText, accent, palette, divider;
    private int track, pressedSurface, selectedSurface, selectedPressed, switchOff;
    private TextView large, small;
    private ScrollView scroll;
    private AudioFxPanel fxPanel;
    private com.miuicam.recorder.ui.InteractionRate rate;
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent e){
        if(rate==null)rate=new com.miuicam.recorder.ui.InteractionRate(this);
        rate.pulse();return super.dispatchTouchEvent(e);
    }
    private String editPalette;
    private PalettePanel colorEditor;
    private Bundle pendingColor;
    private UsbMicMonitor usbMonitor;
    private UsbMicMonitor.Info usbMic;
    private AlertDialog usbDialog;
    private ArrayList<String> usbOptions;
    private SettingsPager pager;
    private boolean resumed;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        settings = new CameraSettings(this);
        usbMonitor = new UsbMicMonitor(this, this::onMicChanged);
        usbOptions = getIntent().getStringArrayListExtra("usbOptions");
        loadColors();
        configureWindow();
        subpage = getIntent().getStringExtra("page");
        choice = settings.choice(getIntent().getStringExtra("choice"));
        if (choice != null) subpage = choice.optString("title");
        else {
            guide = UserGuide.open(getResources(), subpage);
            if (guide != null && guide.home() && state != null) guideQuery = state.getString("guideQuery", "");
            if (subpage != null && guide == null && !Acknowledgements.handles(subpage)
                    && settings.page(subpage) == null) subpage = null;
        }
        String target = getIntent().getStringExtra("editPalette");
        if (CameraPalette.PAGE.equals(subpage)
                && (CameraPalette.CAMERA.equals(target) || CameraPalette.SETTINGS.equals(target))) {
            editPalette = target;
        }
        if (state != null) pendingColor = state.getBundle("color");
        tab = getIntent().getBooleanExtra("video", false) ? 1 : 0;
        if (state != null) {
            tab = state.getInt("tab");
            int[] savedOffsets = state.getIntArray("tabScroll");
            if (savedOffsets != null) tabScroll = savedOffsets;
        }
        render(state == null ? 0 : state.getInt("scroll"));
    }

    private SettingsChrome chrome;

    private void loadColors() {
        chrome = new SettingsChrome(this);
        background = getColor(R.color.settings_background);
        surface = getColor(R.color.settings_surface);
        primaryText = getColor(R.color.settings_text);
        secondaryText = getColor(R.color.settings_muted);
        palette = CameraPalette.settingsColor(settings);
        getTheme().applyStyle(CameraPalette.overlay(palette), true);
        accent = CameraPalette.textColor(this, palette);
        divider = getColor(R.color.settings_divider);
        track = getColor(R.color.settings_track);
        pressedSurface = getColor(R.color.settings_pressed);
        selectedSurface = CameraPalette.blend(surface, accent, .12f);
        selectedPressed = CameraPalette.blend(surface, accent, .20f);
        switchOff = getColor(R.color.settings_switch_off);
    }

    private void configureWindow() {
        Window window = getWindow();
        View decor = window.getDecorView();
        boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        decor.setBackgroundColor(background);
        window.setStatusBarColor(background);
        window.setNavigationBarColor(Build.VERSION.SDK_INT >= 26 ? background : 0xff17151a);
        int flags = night ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (!night && Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        decor.setSystemUiVisibility(flags);
        if (Build.VERSION.SDK_INT >= 35) {
            window.setNavigationBarContrastEnforced(false);
            decor.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets safe = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.displayCutout());
                v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                return insets;
            });
        }
    }

    private int dp(float value) { return Math.round(getResources().getDisplayMetrics().density * value); }

    private int sideInset() {
        return chrome.sideInset();
    }

    private TextView text(String value, float size, int color) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private GradientDrawable pill(int color, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        return bg;
    }

    private StateListDrawable rowBackground(boolean radio) {
        StateListDrawable states = new StateListDrawable();
        if (radio) {
            states.addState(new int[]{android.R.attr.state_pressed, android.R.attr.state_selected}, pill(selectedPressed, 16));
        }
        states.addState(new int[]{android.R.attr.state_pressed}, pill(pressedSurface, radio ? 16 : 0));
        states.addState(new int[]{android.R.attr.state_focused}, pill(pressedSurface, radio ? 16 : 0));
        if (radio) states.addState(new int[]{android.R.attr.state_selected}, pill(selectedSurface, 16));
        states.addState(new int[0], pill(surface, radio ? 16 : 0));
        return states;
    }

    private String page() { return subpage == null ? TABS[tab] : subpage; }

    private void render(int offset) {
        LinearLayout root = column();
        root.setBackgroundColor(background);
        setContentView(root);
        String title = editPalette != null ? "自定义颜色" : subpage == null ? "相机设置" : page();
        boolean credits = Acknowledgements.handles(subpage);
        if (guide != null) title = guide.title();
        if (credits) title = getString(Acknowledgements.title(subpage));
        FrameLayout toolbar = new FrameLayout(this);
        root.addView(toolbar, -1, dp(52));
        small = chrome.compactTitle(toolbar,title);
        icon(toolbar, false, (credits || guide != null) ? getString(R.string.ack_back) : "返回", this::onBackPressed);
        if (subpage == null) icon(toolbar, true, getString(R.string.guide_title), () -> openPage(UserGuide.HOME));
        if (editPalette != null) {
            TextView done = text("完成", 16, accent);
            done.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            done.setGravity(Gravity.CENTER);
            FrameLayout.LayoutParams size = new FrameLayout.LayoutParams(dp(68), dp(48), Gravity.END | Gravity.CENTER_VERTICAL);
            size.setMarginEnd(dp(6));
            toolbar.addView(done, size);
            done.setOnClickListener(v -> {
                colorEditor.saveColor();
                setResult(RESULT_OK);
                finish();
            });
        }

        large = chrome.largeTitle(title);
        if (subpage == null) {
            large.setBackgroundColor(background);
            tabScroll[tab] = offset;
            pager = new SettingsPager(this, large, dp(52), tab, tabScroll, new SettingsPager.Listener() {
                @Override public void onPosition(float position, int collapsed) {
                    updateHeader(collapsed);
                    moveIndicator(position);
                }
                @Override public void onSelected(int index) {
                    if (tab == index) return;
                    tab = index;
                    scroll = pager.page(index);
                    updateTabs();
                    if (resumed) usbMonitor.setActive("录像".equals(page()));
                }
            });
            root.addView(pager, new LinearLayout.LayoutParams(-1, 0, 1));
            for (int i = 0; i < TABS.length; i++) pager.page(i).addView(settingsList(), -1, -2);
            scroll = pager.page(tab);
            addTabs(pager);
        } else {
            scroll = new ScrollView(this);
            scroll.setClipToPadding(false);
            root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
            LinearLayout content = column();
            scroll.addView(content, -1, -2);
            content.addView(large, -1, -2);
            list = settingsList();
            content.addView(list, -1, -2);
            scroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> updateHeader(y));
            large.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> updateHeader(scroll.getScrollY()));
        }
        refreshRows(offset);
    }

    private LinearLayout settingsList() {
        LinearLayout rows = column();
        rows.setPaddingRelative(sideInset(), dp(8), sideInset(), dp(24));
        return rows;
    }

    private void addTabs(FrameLayout viewport) {
        tabShelf = new FrameLayout(this);
        tabShelf.setBackgroundColor(background);
        tabShelf.setPaddingRelative(sideInset(), dp(2), sideInset(), dp(8));
        viewport.addView(tabShelf, new FrameLayout.LayoutParams(-1, dp(52), Gravity.TOP));
        FrameLayout strip = new FrameLayout(this);
        strip.setBackground(pill(track, 14));
        tabShelf.addView(strip, -1, -1);
        FrameLayout trackContents = new FrameLayout(this);
        FrameLayout.LayoutParams trackLayout = new FrameLayout.LayoutParams(-1, -1);
        trackLayout.setMargins(dp(3), dp(3), dp(3), dp(3));
        strip.addView(trackContents, trackLayout);
        tabIndicator = new View(this) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                // Measure once with the track. Moving between tabs only changes the translation.
                setMeasuredDimension(Math.round(MeasureSpec.getSize(widthSpec) / (float) TABS.length),
                        MeasureSpec.getSize(heightSpec));
            }
        };
        tabIndicator.setBackground(pill(surface, 11));
        trackContents.addView(tabIndicator, -1, -1);
        tabs = new LinearLayout(this);
        trackContents.addView(tabs, -1, -1);
        for (int i = 0; i < TABS.length; i++) {
            int index = i;
            TextView label = text(TABS[i], 14, secondaryText);
            label.setGravity(Gravity.CENTER);
            label.setMinHeight(dp(36));
            tabs.addView(label, new LinearLayout.LayoutParams(0, -1, 1));
            label.setOnClickListener(v -> pager.select(index));
        }
        updateTabs();
    }

    private void moveIndicator(float position) {
        int leftIndex = (int)position;
        View from = tabs.getChildAt(leftIndex);
        View to = tabs.getChildAt(Math.min(TABS.length - 1, leftIndex + 1));
        if (from.getWidth() == 0) return;
        tabIndicator.setX(from.getLeft() + (to.getLeft() - from.getLeft()) * (position - leftIndex));
        for (int i = 0; i < TABS.length; i++) {
            float strength = Math.max(0, 1 - Math.abs(position - i));
            TextView label = (TextView) tabs.getChildAt(i);
            int color = CameraPalette.blend(secondaryText, accent, strength);
            if (label.getCurrentTextColor() != color) label.setTextColor(color);
        }
    }

    private void updateTabs() {
        for (int i = 0; i < tabs.getChildCount(); i++) {
            TextView label = (TextView)tabs.getChildAt(i);
            boolean selected = i == tab;
            label.setSelected(selected);
            label.setTextColor(selected ? accent : secondaryText);
            label.setTypeface(Typeface.create(selected ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        }
    }

    private void updateHeader(int scrollY) {
        float compact = Math.max(0, Math.min(1, scrollY / (float)Math.max(1, large.getHeight())));
        if (pager == null) large.setAlpha(1 - compact);
        else {
            int color = CameraPalette.blend(primaryText, background, compact);
            if (large.getCurrentTextColor() != color) large.setTextColor(color);
        }
        small.setAlpha(compact);
        small.setVisibility(compact > 0 ? View.VISIBLE : View.INVISIBLE);
        if (tabShelf != null) tabShelf.setTranslationY(Math.max(0, large.getBottom() - scrollY));
    }

    // Display labels may change without changing a stored choice or a former toggle.
    private static String optionLabel(JSONObject item, String value) {
        JSONObject labels = item.optJSONObject("optionLabels");
        return labels == null ? value : labels.optString(value, value);
    }

    private JSONArray pageRows() {
        if (choice == null) return settings.page(page());
        JSONArray rows = new JSONArray();
        JSONArray options = usbOptions == null ? choice.optJSONArray("options") : new JSONArray(usbOptions);
        JSONObject hints = choice.optJSONObject("optionSummaries");
        try {
            for (int i = 0; i < options.length(); i++) {
                String value = options.getString(i);
                String hint = hints == null ? "" : hints.optString(value);
                if (usbPicker() && !value.equals(choice.optString("default")))
                    hint = usbOptions == null ? "可请求 · 设备能力待确认" : "设备声明可选 · 实收结果见诊断";
                rows.put(new JSONObject().put("type", "radio").put("title", optionLabel(choice, value)).put("value", value)
                        .put("summary", hint)
                        .put("key", choice.getString("key")).put("default", choice.optString("default")));
            }
        } catch (org.json.JSONException ex) {
            throw new IllegalStateException("Invalid camera choice definition", ex);
        }
        return rows;
    }

    private void refreshRows(int offset) {
        radioGroups.clear();
        valueBindings.clear();
        if (pager != null) {
            for (int i = 0; i < TABS.length; i++) {
                LinearLayout rows = (LinearLayout) pager.page(i).getChildAt(0);
                rows.removeAllViews();
                buildRows(rows, settings.page(TABS[i]), false);
            }
            return;
        }
        list.removeAllViews();
        fxPanel = null;
        if (guide != null) {
            if (guide.home()) showGuideIndex();
            else buildRows(list, guide.rows(""), false);
            positionScrollOnDraw(offset);
            return;
        }
        if (Acknowledgements.handles(subpage)) {
            new Acknowledgements(this, chrome, accent, this::openPage).show(list, subpage);
            positionScrollOnDraw(offset);
            return;
        }
        boolean effectsPage = choice == null && "音频处理".equals(page());
        if (effectsPage) {
            fxPanel = new AudioFxPanel(this, settings, () -> {}, null, null, null, null, this::pickAudioProfile);
            list.addView(fxPanel, -1, -2);
            addSection(list, "显示");
        }
        if (usbOptions != null) {
            addSection(list, "仅列出与另外两项兼容的档位。要查看全部档位，请将另外两项设为自动。");
            String saved = settings.get(choice.optString("key"), choice.optString("default"));
            if (!usbOptions.contains(saved)) addSection(list, "已保存的 " + saved + " 当前不可用，请重新选择。");
        } else if (choice != null && !choice.has("optionSummaries") && !choice.optString("summary").isEmpty()) {
            addSection(list, choice.optString("summary"));
        }
        buildRows(list, pageRows(), effectsPage);
        positionScrollOnDraw(offset);
    }

    private void showGuideIndex() {
        LinearLayout search = new LinearLayout(this);
        search.setGravity(Gravity.CENTER_VERTICAL);
        search.setBackground(pill(surface, 16));
        search.setFocusableInTouchMode(true);
        list.addView(search, -1, -2);
        search.requestFocus();
        EditText field = new EditText(this);
        field.setSingleLine();
        field.setHint(R.string.guide_hint);
        field.setTextSize(16);
        field.setTextColor(primaryText);
        field.setHintTextColor(secondaryText);
        field.setBackground(null);
        field.setPaddingRelative(dp(16), dp(10), dp(8), dp(10));
        field.setMinHeight(dp(50));
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        field.setFilters(new android.text.InputFilter[]{ new android.text.InputFilter.LengthFilter(80) });
        field.setText(guideQuery);
        field.setSelection(field.length());
        search.addView(field, new LinearLayout.LayoutParams(0, -2, 1));
        TextView clear = text(getString(R.string.guide_clear), 14, accent);
        clear.setPaddingRelative(dp(10), 0, dp(16), 0);
        clear.setGravity(Gravity.CENTER);
        clear.setMinHeight(dp(48));
        clear.setMinWidth(dp(48));
        clear.setFocusable(true);
        clear.setOnClickListener(v -> field.setText(""));
        search.addView(clear, -2, -2);
        LinearLayout results = column();
        results.setPadding(0, dp(12), 0, 0);
        list.addView(results, -1, -2);
        Runnable update = () -> {
            clear.setVisibility(guideQuery.isEmpty() ? View.GONE : View.VISIBLE);
            valueBindings.clear();
            results.removeAllViews();
            buildRows(results, guide.rows(guideQuery), false);
        };
        update.run();
        field.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable value) {
                guideQuery = value.toString();
                update.run();
                scroll.scrollTo(0, 0);
            }
        });
    }

    private void buildRows(LinearLayout list, JSONArray entries, boolean effectsPage) {
        LinearLayout card = null;
        if (entries != null) for (int i = 0; i < entries.length(); i++) {
            JSONObject item = entries.optJSONObject(i);
            if (item == null) continue;
            String kind = item.optString("type");
            if (effectsPage && !"audio.meter".equals(item.optString("key"))) continue;
            switch (kind) {
                case "heading":
                    card = null;
                    addSection(list, item.optString("title"));
                    break;
                case "gap":
                    card = null;
                    list.addView(new Space(this), 1, dp(12));
                    break;
                case "radio":
                case "colors":
                case "order":
                    card = null;
                    row(list, item);
                    break;
                default:
                    if (card == null) {
                        card = column();
                        card.setBackground(pill(surface, 16));
                        card.setClipToOutline(true);
                        list.addView(card, -1, -2);
                    } else {
                        View line = new View(this);
                        line.setBackgroundColor(divider);
                        LinearLayout.LayoutParams lineSize = new LinearLayout.LayoutParams(-1, Math.max(1, dp(.5f)));
                        lineSize.setMarginStart(dp(16));
                        lineSize.setMarginEnd(dp(16));
                        card.addView(line, lineSize);
                    }
                    row(card, item);
                    break;
            }
        }
    }

    private void addSection(LinearLayout list, String title) {
        chrome.addSection(list,title);
    }

    private void positionScrollOnDraw(int offset) {
        int request = ++scrollRequest;
        android.view.ViewTreeObserver observer = scroll.getViewTreeObserver();
        observer.addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                scroll.getViewTreeObserver().removeOnPreDrawListener(this);
                if (request == scrollRequest) {
                    scroll.scrollTo(0, offset);
                    updateHeader(scroll.getScrollY());
                }
                return true;
            }
        });
    }

    private void icon(FrameLayout bar, boolean right, String label, Runnable click) {
        chrome.icon(bar,right,label,click);
    }

    private void bindValue(Runnable binding) {
        binding.run();
        valueBindings.add(binding);
    }

    private void updateBoundValues() {
        if (CameraPalette.settingsColor(settings) != palette) {
            loadColors();
            if (tabs != null) updateTabs();
            if (!CameraPalette.PAGE.equals(page())) {
                refreshRows(scroll.getScrollY());
                return;
            }
        }
        for (Runnable binding : valueBindings) binding.run();
    }

    private boolean usbPicker() {
        return choice != null && UsbFormats.isFormat(choice.optString("key"));
    }

    private int usbValue(String key) {
        return UsbFormats.parse(key, settings.get(key, ""));
    }

    private ArrayList<String> formatOptions(JSONObject item) {
        if (usbMic == null || usbMic.formats == null) return null;
        String key = item.optString("key");
        if (usbMic.formats.incomplete && UsbFormats.RATE.equals(key)) return null;
        ArrayList<String> options = usbMic.formats.options(key, usbValue(UsbFormats.BITS),
                usbValue(UsbFormats.CHANNELS), usbMic.formats.incomplete ? 0 : usbValue(UsbFormats.RATE));
        options.add(0, item.optString("default"));
        return options;
    }

    private void onMicChanged(UsbMicMonitor.Info info) {
        if (usbDialog != null) usbDialog.dismiss();
        usbMic = info;
        if (info.pending != null && AudioDevices.prefersUsb(settings)) {
            CameraUsbPermission.request(this, info.pending, false);
        }
        if (usbPicker()) {
            ArrayList<String> options = formatOptions(choice);
            if (!java.util.Objects.equals(options, usbOptions)) {
                usbOptions = options;
                refreshRows(scroll.getScrollY());
            }
        } else updateBoundValues();
    }

    private ImageView addChevron(LinearLayout row) {
        return chrome.addChevron(row);
    }

    private void usbCapabilities(LinearLayout row, LinearLayout labels, TextView name) {
        TextView summary = text("", 13, secondaryText);
        summary.setPaddingRelative(0, dp(3), 0, 0);
        labels.addView(summary);
        TextView state = text("", 14, secondaryText);
        row.addView(state);
        ImageView arrow = addChevron(row);
        row.setBackground(rowBackground(false));
        row.setOnClickListener(v -> {
            if (usbMic == null) return;
            if (usbMic.pending != null) CameraUsbPermission.request(this, usbMic.pending, true);
            else if (usbMic.formats == null) usbMonitor.refresh();
            else {
                usbDialog = new AlertDialog.Builder(this).setTitle(usbMic.name)
                        .setMessage(usbMic.formats.details)
                        .setNeutralButton("重新读取", (d, i) -> usbMonitor.refresh())
                        .setPositiveButton("完成", null).show();
                usbDialog.setOnDismissListener(d -> usbDialog = null);
            }
        });
        bindValue(() -> {
            boolean connected = usbMic != null && usbMic != UsbMicMonitor.Info.DISCONNECTED;
            name.setText(connected ? usbMic.name : "USB 麦克风");
            name.setMaxLines(2);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.setClickable(connected);
            row.setFocusable(connected);
            summary.setVisibility(connected ? View.VISIBLE : View.GONE);
            state.setVisibility(connected ? View.GONE : View.VISIBLE);
            arrow.setVisibility(connected ? View.VISIBLE : View.GONE);
            state.setText(usbMic == null ? "正在检测" : "未连接");
            if (!connected) return;
            String message = usbMic.message;
            if (usbMic.formats != null && !usbMic.formats.incomplete && !usbMic.formats.supports(
                    usbValue(UsbFormats.BITS), usbValue(UsbFormats.CHANNELS), usbValue(UsbFormats.RATE))) {
                message += "\n所选组合不可用，请将不兼容的档位设为自动";
            }
            summary.setText(message);
        });
    }

    private void row(LinearLayout parent, JSONObject item) {
        String kind = item.optString("type"), title = item.optString("title"), key = item.optString("key");
        String fallback = item.optString("default");
        switch (kind) {
            case "order": order(item); return;
            case "colors": colors(item); return;
            default: break;
        }

        boolean radio = "radio".equals(kind);
        LinearLayout row = radio ? new SelectableRow(this) : new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPaddingRelative(dp(16), dp(12), dp(16), dp(12));
        row.setMinimumHeight(dp(56));
        LinearLayout.LayoutParams rowSize = new LinearLayout.LayoutParams(-1, -2);
        if (radio) rowSize.bottomMargin = dp(8);
        parent.addView(row, rowSize);

        LinearLayout labels = column();
        LinearLayout.LayoutParams labelSize = new LinearLayout.LayoutParams(0, -2, 1);
        labelSize.setMarginEnd(dp(10));
        row.addView(labels, labelSize);
        TextView name = text("credits".equals(kind) ? getString(R.string.ack_title) : title, 16, primaryText);
        name.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        labels.addView(name);
        if ("usbCapabilities".equals(kind)) {
            usbCapabilities(row, labels, name);
            return;
        }
        String sub = "version".equals(kind) ? "当前版本：" + com.miuicam.recorder.BuildConfig.VERSION_NAME
                : item.optString("summary");
        if (!sub.isEmpty()) {
            boolean answer = guide != null && "note".equals(kind);
            TextView summary = text(sub, answer ? 15 : 13, answer ? primaryText : secondaryText);
            if (answer) {
                name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                name.setTextColor(accent);
                summary.setLineSpacing(dp(3), 1f);
                if (Build.VERSION.SDK_INT >= 28) name.setAccessibilityHeading(true);
            }
            summary.setPaddingRelative(0, dp(3), 0, 0);
            labels.addView(summary);
        }
        if ("note".equals(kind) || "version".equals(kind)) return;
        row.setFocusable(true);
        row.setBackground(rowBackground(radio));

        if ("toggle".equals(kind)) {
            boolean location = "general.location".equals(key);
            CompoundButton toggle = new SettingsSwitch(this, false, switchOff, palette);
            toggle.setContentDescription(title);
            row.addView(toggle, dp(48), dp(38));
            CompoundButton.OnCheckedChangeListener change = (b, checked) -> {
                if (checked && location && !com.miuicam.recorder.engine.CaptureLocation.hasPermission(this)) {
                    requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION,
                            android.Manifest.permission.ACCESS_COARSE_LOCATION}, CAPTURE_LOCATION);
                } else if (!String.valueOf(checked).equals(settings.get(key, fallback))) {
                    settings.set(key, String.valueOf(checked));
                    if ("uac.enabled".equals(key)) usbMonitor.refresh();
                }
            };
            bindValue(() -> {
                toggle.setOnCheckedChangeListener(null);
                boolean granted = !location || com.miuicam.recorder.engine.CaptureLocation.hasPermission(this);
                toggle.setChecked(granted && Boolean.parseBoolean(settings.get(key, fallback)));
                toggle.setOnCheckedChangeListener(change);
            });
            row.setOnClickListener(v -> toggle.toggle());
            return;
        }
        if (radio) {
            TextView check = text("✓", 18, accent);
            check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(check);
            String value = item.optString("value");
            RadioOption option = new RadioOption(row, name, check);
            ArrayList<RadioOption> group = radioGroups.get(key);
            if (group == null) {
                group = new ArrayList<>();
                radioGroups.put(key, group);
            }
            group.add(option);
            ArrayList<RadioOption> peers = group;
            bindValue(() -> option.setSelected(value.equals(settings.get(key, fallback))));
            row.setOnClickListener(v -> {
                if (row.isSelected()) return;
                String current = settings.get(key, fallback);
                settings.set(key, value);
                for (RadioOption peer : peers) peer.setSelected(peer == option);
                if (usbOptions != null && !usbOptions.contains(current)) refreshRows(scroll.getScrollY());
            });
            return;
        }

        if (CameraPalette.PAGE.equals(title)) {
            JSONArray palettes = settings.page(CameraPalette.PAGE);
            for (int i = 0; i < palettes.length(); i++) {
                JSONObject entry = palettes.optJSONObject(i);
                String target = entry.optString("key");
                View dot = new View(this);
                LinearLayout.LayoutParams chip = new LinearLayout.LayoutParams(dp(16), dp(16));
                chip.setMarginStart(dp(5));
                row.addView(dot, chip);
                bindValue(() -> {
                    GradientDrawable swatch = pill(CameraPalette.color(settings, target), 12);
                    swatch.setStroke(Math.max(1, dp(.5f)), CameraPalette.blend(surface, primaryText, .16f));
                    dot.setBackground(swatch);
                    dot.setContentDescription(entry.optString("title") + "，" + CameraPalette.name(settings,
                            CameraPalette.selection(settings, target)));
                });
            }
        }
        TextView detail = text("", 14, secondaryText);
        detail.setMaxWidth(dp(136));
        detail.setMaxLines(2);
        detail.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(detail);
        bindValue(() -> detail.setText(detailFor(item)));
        addChevron(row);
        row.setOnClickListener(v -> {
            switch (kind) {
                case "credits": openPage(Acknowledgements.PAGE); break;
                case "diagnostics": startActivity(new Intent(this,DiagnosticsActivity.class)); break;
                case "photoStamp": startActivity(new Intent(this,StampActivity.class).putExtra("photo",true)); break;
                case "stamp": startActivity(new Intent(this,StampActivity.class)); break;
                case "number":
                    editNumber(item, Double.toString(settings.number(page(), key)));
                    break;
                case "monitorDevice":
                    AudioDevices.chooseOutput(this, settings, this::updateBoundValues);
                    break;
                case "page": openPage(item.optString("page", title)); break;
                case "choice":
                    Intent picker = new Intent(this, SettingsActivity.class).putExtra("choice", key);
                    if (UsbFormats.isFormat(key)) picker.putStringArrayListExtra("usbOptions", formatOptions(item));
                    startActivityForResult(picker, SUBPAGE);
                    break;
                case "reset":
                    new AlertDialog.Builder(this).setTitle(title).setMessage("还原相机设置？")
                            .setNegativeButton("取消", null)
                            .setPositiveButton("还原", (d, i) -> { settings.reset(); updateBoundValues(); }).show();
                    break;
                case "privacy":
                    new AlertDialog.Builder(this).setTitle("本机隐私")
                            .setMessage("拍照、录像及音效处理在本机运行，成片保存到系统相册。开启地理位置并授权后，拍摄的照片和视频可包含当前坐标。二维码只在点选链接后交给浏览器。")
                            .setPositiveButton("知道了", null).show();
                    break;
                case "app":
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + getPackageName())));
                    break;
                default: break;
            }
        });
    }

    private String detailFor(JSONObject item) {
        String kind = item.optString("type"), key = item.optString("key");
        String value = item.optString("detail");
        if ("choice".equals(kind)) value = optionLabel(item, settings.get(key, item.optString("default")));
        if ("monitorDevice".equals(kind)) return AudioDevices.outputLabel(this, settings);
        if ("number".equals(kind)) value = (settings.number(page(), key) + " " + item.optString("unit")).trim();
        if (item.has("displayKey")) value = settings.get(item.optString("displayKey"), value);
        if ("true".equals(value)) return "开";
        if ("false".equals(value)) return "关";
        return value;
    }

    private static final class SelectableRow extends LinearLayout {
        SelectableRow(Context context) { super(context); }
        @Override public CharSequence getAccessibilityClassName() { return RadioButton.class.getName(); }
        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setCheckable(true);
            info.setChecked(isSelected());
        }
    }

    private final class RadioOption {
        private final View row;
        private final TextView title, check;

        RadioOption(View row, TextView title, TextView check) {
            this.row = row;
            this.title = title;
            this.check = check;
        }

        void setSelected(boolean selected) {
            row.setSelected(selected);
            title.setTextColor(selected ? accent : primaryText);
            check.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
        }
    }

    private void editNumber(JSONObject item, String current) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        input.setText(current);
        input.setSelectAllOnFocus(true);
        LinearLayout content = column();
        content.setPadding(dp(24), 0, dp(24), 0);
        content.addView(input);
        String range = item.optString("min") + " ~ " + item.optString("max") + " " + item.optString("unit");
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(item.optString("title")).setMessage(range).setView(content)
                .setNegativeButton("取消", null).setPositiveButton("保存", null).create();
        dialog.setOnShowListener(d -> {
            input.requestFocus();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String candidate = input.getText().toString().trim().replace(',', '.');
                if (!CameraSettings.validNumber(item, candidate)) {
                    input.setError("请输入 " + range + " 范围内的数值");
                    return;
                }
                settings.set(item.optString("key"), candidate);
                dialog.dismiss();
                updateBoundValues();
            });
        });
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
    }

    private void confirmAudioProfile(String title, String contents) {
        new AlertDialog.Builder(this).setTitle(title).setMessage("替换当前参数，从下一段录像起生效。")
                .setNegativeButton("取消", null).setPositiveButton("应用", (d, ignored) -> {
                    if (fxPanel != null) fxPanel.importPreset(contents);
                }).show();
    }

    private void pickAudioProfile(boolean export) {
        Intent intent = new Intent(export ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(export ? "application/json" : "*/*");
        if (export) intent.putExtra(Intent.EXTRA_TITLE, "Apertone-Recorder-FX.json");
        try {
            startActivityForResult(intent, export ? EXPORT_FX : IMPORT_FX);
        } catch (android.content.ActivityNotFoundException ex) {
            Toast.makeText(this, "未找到文件选择器", Toast.LENGTH_SHORT).show();
        }
    }

    private void finishAudioProfileFile(int request, int status, Intent result) {
        if ((request != IMPORT_FX && request != EXPORT_FX) || status != RESULT_OK
                || result == null || result.getData() == null) return;
        Uri uri = result.getData();
        new Thread(() -> {
            try {
                if (request == EXPORT_FX) {
                    byte[] data = AudioFxPresets.export(settings, AudioFxPresets.activeName(settings)).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    try (java.io.OutputStream out = getContentResolver().openOutputStream(uri)) {
                        if (out == null) throw new java.io.IOException("无法打开目标文件");
                        out.write(data);
                    }
                    runOnUiThread(() -> Toast.makeText(this, "预设已导出", Toast.LENGTH_SHORT).show());
                } else {
                    java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
                    try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                        if (in == null) throw new java.io.IOException("无法读取预设");
                        byte[] chunk = new byte[8192];
                        for (int length; (length = in.read(chunk)) > 0;) {
                            if (bytes.size() + length > AudioFxPresets.MAX_BYTES)
                                throw new java.io.IOException("预设不能超过 1 MB");
                            bytes.write(chunk, 0, length);
                        }
                    }
                    String contents = bytes.toString("UTF-8");
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed()) confirmAudioProfile("导入音频预设", contents);
                    });
                }
            } catch (java.io.IOException | org.json.JSONException | SecurityException ex) {
                runOnUiThread(() -> Toast.makeText(this, "预设文件操作失败：" + ex.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }, "MCAM_FxPreset").start();
    }

    private void colors(JSONObject item) {
        String key = item.optString("key");
        if (!(editPalette==null?CameraPalette.CAMERA:editPalette).equals(key)) return;
        PalettePanel panel = new PalettePanel(this, settings, key, item.optString("title"),
                editPalette != null, pendingColor, target -> startActivityForResult(
                        new Intent(this, SettingsActivity.class).putExtra("page", CameraPalette.PAGE)
                                .putExtra("editPalette", target), SUBPAGE));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        if (list.getChildCount() > 0) size.topMargin = dp(12);
        list.addView(panel, size);
        colorEditor = panel;
        pendingColor = null;
        if (editPalette == null) bindValue(panel::refresh);
    }

    private void order(JSONObject item){
        String key=item.optString("key");
        java.util.List<String> modes = settings.modeOrder(getResources().getStringArray(R.array.mode_items));
        GridLayout grid=new GridLayout(this);grid.setColumnCount(3);list.addView(grid,-1,-2);
        for(String mode:modes){
            TextView tile=text(mode,16,primaryText);tile.setGravity(Gravity.CENTER);tile.setBackground(pill(surface,12));
            GridLayout.LayoutParams lp=new GridLayout.LayoutParams();
            lp.columnSpec=GridLayout.spec(GridLayout.UNDEFINED,GridLayout.FILL,1f);
            lp.width=0;lp.height=dp(64);
            lp.setMargins(dp(7),dp(7),dp(7),dp(7));grid.addView(tile,lp);
            tile.setOnLongClickListener(v -> {
                android.content.ClipData clip = android.content.ClipData.newPlainText("mode", mode);
                View.DragShadowBuilder shadow = new View.DragShadowBuilder(v);
                if (android.os.Build.VERSION.SDK_INT >= 24) return v.startDragAndDrop(clip, shadow, mode, 0);
                return v.startDrag(clip, shadow, mode, 0);
            });
            tile.setOnDragListener((v,e)->{
                if(!(e.getLocalState() instanceof String))return false;
                if (e.getAction() == android.view.DragEvent.ACTION_DROP) {
                    String source = (String) e.getLocalState();
                    if (mode.equals(source) || !modes.contains(source)) return false;
                    int index = modes.indexOf(mode);
                    modes.remove(source);
                    modes.add(index, source);
                    settings.set(key, android.text.TextUtils.join(",", modes));
                    list.post(() -> refreshRows(scroll.getScrollY()));
                }
                return true;
            });
        }
        TextView hint=text(item.optString("title"),14,secondaryText);hint.setGravity(Gravity.CENTER);list.addView(hint,-1,dp(60));
    }

    private void openPage(String id) {
        startActivityForResult(new Intent(this, SettingsActivity.class).putExtra("page", id), SUBPAGE);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        updateBoundValues();
        usbMonitor.setActive("录像".equals(page()) || usbPicker());
    }

    @Override protected void onPause() {
        if(rate!=null)rate.stop();
        resumed = false;
        if (pager != null) pager.finishMotion();
        usbMonitor.setActive(false);
        if (usbDialog != null) usbDialog.dismiss();
        super.onPause();
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == CAPTURE_LOCATION) {
            boolean allowed = com.miuicam.recorder.engine.CaptureLocation.hasPermission(this);
            settings.set("general.location", Boolean.toString(allowed));
            updateBoundValues();
            if (!allowed) Toast.makeText(this, "未授予位置权限", Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == SUBPAGE) updateBoundValues();
        else finishAudioProfileFile(request, result, data);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (guide != null && guide.home()) state.putString("guideQuery", guideQuery);
        state.putInt("tab", tab);
        state.putInt("scroll", scroll.getScrollY());
        if (colorEditor != null) state.putBundle("color", colorEditor.draft());
        if (pager != null) {
            for (int i = 0; i < TABS.length; i++) tabScroll[i] = pager.page(i).getScrollY();
        }
        state.putIntArray("tabScroll", tabScroll);
    }
}
