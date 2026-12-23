package com.miuicam.recorder.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Color;
import java.util.Arrays;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.miuicam.recorder.R;
import com.miuicam.recorder.engine.AudioDevices;
import com.miuicam.recorder.engine.AudioEffectTelemetry;
import com.miuicam.recorder.engine.AudioInputMeter;
import com.nbrecorder.audio.FxConfig;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Scrollable stage editor shared by camera settings and the viewfinder. */
public final class AudioFxPanel extends LinearLayout {
    public interface LevelSource { AudioInputMeter.Reading get(); }
    public interface StatusSource { String get(); }
    public interface TelemetrySource { AudioEffectTelemetry get(); }
    public interface FileAction { void choose(boolean export); }

    private static final String INPUT = "输入增益", EQ = "参数均衡", NOISE = "降噪与噪声门";
    private static final String COMP = "动态压缩", LIMITER = "峰值限幅";
    private static final String FX = "audio.fx.";
    private static final String[] BUILT_INS = {"原声", "峰值保护", "人声"};
    private static final String[] FILTER_LABELS = {"PK", "LS", "HS", "HP", "LP", "NT"};
    private static final int CONTROL_HEIGHT = 44;
    private static final int ROW_HEIGHT = 52;
    private static final int CONTROL_GAP = 8;
    private static final int BAND_GAP = 5;
    private static final int BAND_NUMBER_WIDTH = 32, BAND_REMOVE_WIDTH = 36;
    private static final float BAND_TYPE = .9f, BAND_FREQUENCY = 1.55f, BAND_GAIN = 1.25f, BAND_QUALITY = 1.05f;

    private final Activity owner;
    private final CameraSettings settings;
    private final Runnable changed;
    private final LevelSource levels, outputLevels;
    private final StatusSource monitorStatus;
    private final TelemetrySource telemetry;
    private final FileAction files;
    private final ArrayDeque<String> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private final List<Parameter> frequencies=new ArrayList<>(), gains=new ArrayList<>();
    private final List<Runnable> bindings = new ArrayList<>();
    private final Rect visible = new Rect();
    private final AudioFxStyle style;
    private TextView title, gainReading;
    private GainFader gainFader;
    private Button undoButton, redoButton;
    private InputScope scope;
    private ScrollView bandScroll;
    private FxGraph eqGraph, compressorGraph, limiterGraph;
    private int eqRange = 12;
    private long lastPublished;
    private Runnable ratePulse;
    private long nextPulse;
    private AudioEffectTelemetry lastGain;
    private boolean gainInitialized;
    public void setRatePulse(Runnable pulse){ratePulse=pulse;}

    // The audio thread publishes snapshots at its original cadence. Only visible
    // graphics move between measurements. Numerical readouts remain measured values.
    private final Runnable refreshLive = new Runnable() {
        @Override public void run() {
            if (!isAttachedToWindow() || getWindowVisibility()!=VISIBLE) return;
            if(!isShown() || !hasWindowFocus()){
                postDelayed(this,200);return;
            }
            long now=android.view.animation.AnimationUtils.currentAnimationTimeMillis();
            if(ratePulse!=null && now>=nextPulse){ratePulse.run();nextPulse=now+540;}
            AudioEffectTelemetry value = telemetry.get();
            if (scope != null && scope.getLocalVisibleRect(visible)) scope.refresh(now);
            if (eqGraph.getLocalVisibleRect(visible)) eqGraph.telemetry(value,now);
            if (compressorGraph.getLocalVisibleRect(visible)) compressorGraph.telemetry(value,now);
            if (limiterGraph.getLocalVisibleRect(visible)) limiterGraph.telemetry(value,now);
            if ((!gainInitialized||lastGain!=value) && gainReading.getLocalVisibleRect(visible)) {
                lastGain=value;gainInitialized=true;
                String text = value == null ? "信号电平  —"
                        : String.format(Locale.ROOT, "信号电平  %.1f dBFS", value.postGainDb);
                if (!text.contentEquals(gainReading.getText())) gainReading.setText(text);
            }
            if (gainFader.getLocalVisibleRect(visible)) gainFader.signal(value,now);
            postOnAnimation(this);
        }
    };

    public AudioFxPanel(Activity owner, CameraSettings settings, Runnable changed, LevelSource levels,
                        LevelSource outputLevels, StatusSource monitorStatus, TelemetrySource telemetry,
                        FileAction files) {
        super(CameraPalette.editorContext(owner, settings, levels != null));
        this.owner = owner;
        this.settings = settings;
        this.changed = changed;
        this.levels = levels;
        this.outputLevels = outputLevels;
        this.monitorStatus = monitorStatus;
        this.telemetry = telemetry;
        this.files = files;
        style = new AudioFxStyle(getContext(), settings, levels != null);
        setOrientation(VERTICAL);
        int inset = levels == null ? 0 : dp(RecorderControls.CAMERA_GUTTER);
        setPadding(inset, dp(12), inset, dp(8));
        rebuild();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        scheduleLive();
    }

    @Override protected void onWindowVisibilityChanged(int visibility){
        super.onWindowVisibilityChanged(visibility);
        if(refreshLive!=null) scheduleLive();
    }

    private void scheduleLive(){
        removeCallbacks(refreshLive);
        if(telemetry!=null && isAttachedToWindow() && getWindowVisibility()==VISIBLE)
            postOnAnimation(refreshLive);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(refreshLive);
        super.onDetachedFromWindow();
    }

    private void rebuild() {
        ScrollView page = containingScroll();
        int offset = page == null ? 0 : page.getScrollY();
        int bandOffset = bandScroll == null ? 0 : bandScroll.getScrollY();
        removeAllViews();
        bindings.clear();
        frequencies.clear();
        gains.clear();
        buildHeader();

        LinearLayout input = module(INPUT, null, null);
        parameter(input, INPUT, "gain", null, .1);
        switchRow(input, "自动增益（AGC）", FX + "agc", false);
        buildEq(bandOffset);
        buildNoise();
        gainInitialized=false;
        buildGain();
        buildCompressor();
        buildLimiter();
        updateControls();
        if (page != null) page.post(() -> page.scrollTo(0, offset));
    }

    private void buildHeader() {
        LinearLayout header = card();
        LinearLayout selection = row();
        selection.setMinimumHeight(dp(56));
        header.addView(selection, -1, -2);
        LinearLayout preset = column();
        selection.addView(preset, new LayoutParams(0, -2, 1));
        title = style.heading(label(AudioFxPresets.activeName(settings), 19, style.foreground));
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        preset.addView(title, -1, -2);
        preset.addView(label("音频处理", 12, style.muted), -1, -2);
        bindToggleRow(selection, "启用音频处理", FX + "enabled", false);

        separator(header);
        LinearLayout toolbar = row();
        header.addView(toolbar, -1, dp(48));
        action(toolbar, button("保存", this::save));
        action(toolbar, button("管理", this::manage));
        action(toolbar, button("导入", () -> files(false)));
        action(toolbar, button("导出", () -> files(true)));
        View split = new View(getContext());
        split.setBackgroundColor(style.divider);
        toolbar.addView(split, dp(1), dp(23));
        undoButton = button("撤销", () -> restore(undo, redo));
        redoButton = button("重做", () -> restore(redo, undo));
        action(toolbar, undoButton);
        action(toolbar, redoButton);
        if (levels != null) {
            scope = new InputScope();
            header.addView(scope, -1, -2);
            separator(header);
            switchRow(header, "实时耳返", AudioDevices.MONITOR, false);
            LinearLayout device = row();
            header.addView(device, -1, dp(44));
            device.addView(label("耳返输出", 14, style.foreground), new LayoutParams(-2, -2));
            Button output = button("", () -> AudioDevices.chooseOutput(owner, settings, this::publish));
            output.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            output.setPaddingRelative(dp(12), 0, dp(4), 0);
            android.graphics.drawable.Drawable next = getContext().getDrawable(R.drawable.ic_settings_next).mutate();
            next.setTint(style.muted);
            output.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, next, null);
            output.setCompoundDrawablePadding(dp(6));
            device.addView(output, new LayoutParams(0, -1, 1));
            bindings.add(() -> {
                String name = AudioDevices.outputLabel(owner, settings);
                output.setText(name);
                output.setContentDescription("耳返输出 · " + name);
            });
        }
    }

    private void separator(LinearLayout layout) {
        View border = new View(getContext());
        border.setBackgroundColor(style.divider);
        layout.addView(border, -1, Math.max(1, dp(.5f)));
    }

    private void buildEq(int savedOffset) {
        LinearLayout eq = module("参数均衡器", null, "eq");
        LinearLayout legend = row();
        legend.addView(label("预测频响 · EQ 后频谱", 12, style.muted), new LayoutParams(0, dp(44), 1));
        Button scale = button("", () -> {
            eqRange = eqRange == 48 ? 6 : eqRange * 2;
            eqGraph.range(eqRange);
            updateControls();
        });
        scale.setBackground(style.press(style.control, 11));
        bindings.add(() -> scale.setText("±" + eqRange + " dB"));
        legend.addView(scale, dp(84), dp(CONTROL_HEIGHT));
        eq.addView(legend, -1, -2);
        eqGraph = graph(eq, FxGraph.Type.EQ, 150);
        eqGraph.range(eqRange);
        parameter(eq, EQ, "preGain", null, .1);

        int count = AudioFxPresets.bandCount(settings);
        if (count > 0) addBandLabels(eq);
        if (style.glass && count>0) eqGraph.setNodeEditor(new FxGraph.NodeEditor(){
            private String prior;
            private Parameter hz,db;
            private long published;
            public void start(int index){
                hz=frequencies.get(index);
                db=gains.get(index);
                prior=snapshot();
                published=0;
            }
            public void update(double frequency,double gain,boolean commit){
                long now=SystemClock.elapsedRealtime();
                if(!commit && now-published<75)return;
                published=now;
                // Publish frequency and gain as one edit with the original bounds and steps.
                boolean a=hz.store(hz.quantize(frequency));
                boolean b=db.store(db.quantize(gain));
                if(commit && prior!=null && !prior.equals(snapshot()))remember(prior);
                if(a||b)changed.run();
                updateControls();
            }
        });
        bandScroll = new FxBandScroll(getContext());
        LinearLayout bands = column();
        bandScroll.addView(bands, -1, -2);
        eq.addView(bandScroll, -1, dp(Math.min(4 * ROW_HEIGHT + 16, ROW_HEIGHT * count)));
        for (int i = 1; i <= count; i++) addBand(bands, i);
        ScrollView scroller = bandScroll;
        if (savedOffset > 0) scroller.post(() -> scroller.scrollTo(0, savedOffset));
        Button add = button("添加滤波器  " + count + "/16", () -> editBands(0));
        add.setEnabled(count < 16);
        add.setTextColor(style.accent);
        add.setAlpha(count < 16 ? 1f : .45f);
        add.setBackground(style.press(style.control, 11));
        LayoutParams addSize = new LayoutParams(-1, dp(CONTROL_HEIGHT));
        addSize.topMargin = dp(CONTROL_GAP);
        eq.addView(add, addSize);
    }

    private void addBandLabels(LinearLayout eq) {
        LinearLayout columns = row();
        eq.addView(columns, -1, dp(27));
        columns.addView(centerLabel("段"), bandCell(BAND_NUMBER_WIDTH, -1, 0));
        columns.addView(centerLabel("类型"), bandCell(0, -1, BAND_TYPE));
        columns.addView(centerLabel("频率 Hz"), bandCell(0, -1, BAND_FREQUENCY));
        columns.addView(centerLabel("增益 dB"), bandCell(0, -1, BAND_GAIN));
        columns.addView(centerLabel("Q"), bandCell(0, -1, BAND_QUALITY));
        columns.addView(new View(getContext()), dp(BAND_REMOVE_WIDTH), -1);
    }

    private LayoutParams bandCell(int width, int height, float weight) {
        LayoutParams size = new LayoutParams(dp(width), height, weight);
        size.setMarginEnd(dp(BAND_GAP));
        return size;
    }

    private TextView centerLabel(String value) {
        TextView label = label(value, 11, style.muted);
        label.setGravity(Gravity.CENTER);
        return label;
    }

    private void addBand(LinearLayout bands, int band) {
        String page = "均衡频段 " + band, key = FX + "band." + band + ".";
        LinearLayout bandRow = row();
        bands.addView(bandRow, -1, dp(ROW_HEIGHT));
        Button active = button(Integer.toString(band),
                () -> setOption(key + "enabled", String.valueOf(!on(key + "enabled", band <= 5))));
        active.setContentDescription("滤波器 " + band + " 开关");
        bindings.add(() -> mark(active, on(key + "enabled", band <= 5)));
        bandRow.addView(active, bandCell(BAND_NUMBER_WIDTH, dp(CONTROL_HEIGHT), 0));
        JSONArray choices = item(page, "type").optJSONArray("options");
        Button type = button("", () -> new AlertDialog.Builder(getContext()).setTitle("滤波器 " + band + " 类型")
                .setSingleChoiceItems(strings(choices), filterIndex(choices, key), (dialog, index) -> {
                    dialog.dismiss();
                    setOption(key + "type", choices.optString(index));
                }).setNegativeButton("取消", null).show());
        bindings.add(() -> {
            int index = filterIndex(choices, key);
            type.setText(FILTER_LABELS[index]);
            type.setContentDescription("滤波器 " + band + " 类型，" + choices.optString(index));
        });
        bandRow.addView(type, bandCell(0, dp(CONTROL_HEIGHT), BAND_TYPE));
        addBandValue(bandRow, page, "frequency", "滤波器 " + band + " 频率", 1, BAND_FREQUENCY);
        addBandValue(bandRow, page, "gain", "滤波器 " + band + " 增益", .1, BAND_GAIN);
        addBandValue(bandRow, page, "q", "滤波器 " + band + " Q 值", .01, BAND_QUALITY);
        Button remove = button("×", () -> editBands(band));
        remove.setContentDescription("删除滤波器 " + band);
        remove.setTextColor(style.muted);
        remove.setTextSize(17);
        bandRow.addView(remove, dp(BAND_REMOVE_WIDTH), dp(CONTROL_HEIGHT));
    }

    private int filterIndex(JSONArray options, String prefix) {
        String selected = settings.get(prefix + "type", "PEAK");
        for (int i = 0; i < options.length(); i++) if (options.optString(i).equals(selected)) return i;
        return 0;
    }

    private void addBandValue(LinearLayout row, String page, String key, String title, double step, float weight) {
        Parameter value = new Parameter(page, item(page, key), title, step, 1, true);
        if ("frequency".equals(key)) frequencies.add(value);
        if ("gain".equals(key)) gains.add(value);
        row.addView(value, bandCell(0, dp(CONTROL_HEIGHT), weight));
    }

    private void buildNoise() {
        LinearLayout card = module("环境降噪", "频谱降噪与人声噪声门", "denoise");
        pair(card, "音乐环境", "通用", "人声 · Gate", "人声", FX + "noiseMode", "通用");
        valueRow(card, "抑制强度", new Parameter(NOISE, item(NOISE, "noiseStrength"), "抑制强度", 1, 100, false));
        separator(card);
        switchRow(card, "启用噪声门", FX + "gate", false);
        LinearLayout gate = column();
        card.addView(gate, -1, -2);
        parameter(gate, NOISE, "gateThreshold", "Gate 阈值", .5);
        parameter(gate, NOISE, "gateHold", "Gate 保持", 1);
        parameter(gate, NOISE, "gateRelease", "Gate 释放", 1);
        parameter(gate, NOISE, "gateRange", "Gate 最大衰减", .5);
        bindings.add(() -> gate.setVisibility(on(FX + "gate", false)
                || "人声".equals(settings.get(FX + "noiseMode", "通用")) ? VISIBLE : GONE));
    }

    private void buildGain() {
        LinearLayout card = module("后级增益", "均衡和降噪后的信号电平", null);
        Parameter value = parameter(card, INPUT, "postGain", "后级增益", .1);
        gainReading = label("信号电平  —", 12, style.muted);
        card.addView(gainReading, -1, dp(28));
        GainFader fader = new GainFader();
        gainFader = fader;
        fader.setContentDescription("后级增益推子");
        fader.setMax(720);
        RecorderControls.slider(fader,style.glass ? CameraPalette.color(settings)
                : CameraPalette.settingsColor(settings),style.glass);
        card.addView(fader, -1, dp(44));
        LinearLayout ticks = row();
        for (String db : new String[]{"−36", "−18", "0", "+18", "+36 dB"}) {
            TextView tick = label(db, 10, style.muted);
            tick.setGravity(Gravity.CENTER);
            ticks.addView(tick, new LayoutParams(0, dp(22), 1));
        }
        card.addView(ticks, -1, -2);
        bindings.add(() -> fader.setProgress((int)Math.round((value.saved() + 36) * 10)));
        fader.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            String before;
            double current;
            boolean tracking, snapped;
            @Override public void onStartTrackingTouch(SeekBar bar) {
                tracking = true;
                snapped = false;
                current = value.saved();
                before = snapshot();
            }
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean user) {
                if (!user) return;
                double db = (progress - 360) / 10.0;
                boolean atZero = tracking && Math.abs(db) <= .3;
                if (atZero && !snapped) bar.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                snapped = atZero;
                if (atZero) {
                    db = 0;
                    bar.setProgress(360);
                }
                current = db;
                if (tracking) value.track(db);
                else value.commit(db);
            }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                tracking = false;
                value.finish(current, before);
            }
        });
    }

    private void buildCompressor() {
        LinearLayout card = module("压缩器", "软拐点 · 声道联动", "compressor");
        compressorGraph = graph(card, FxGraph.Type.COMPRESSOR, 184);
        parameter(card, COMP, "threshold", null, .1);
        parameter(card, COMP, "ratio", null, .1);
        parameter(card, COMP, "knee", "拐点宽度", .1);
        parameter(card, COMP, "attack", "启动时间", .1);
        parameter(card, COMP, "release", "释放时间", 1);
        separator(card);
        LinearLayout row = parameterRow(card, "补偿增益");
        Parameter makeup = new Parameter(COMP, item(COMP, "makeup"), "补偿增益", .1, 1, false);
        row.addView(makeup, dp(96), dp(CONTROL_HEIGHT));
        Button auto = button("AUTO", () -> setOption(FX + "autoMakeup", String.valueOf(!on(FX + "autoMakeup", false))));
        auto.setContentDescription("自动补偿增益");
        LayoutParams automatic = new LayoutParams(dp(60), dp(CONTROL_HEIGHT));
        automatic.setMarginStart(dp(CONTROL_GAP));
        row.addView(auto, automatic);
        bindings.add(() -> {
            boolean enabled = on(FX + "autoMakeup", false);
            mark(auto, enabled);
            makeup.setEnabled(!enabled);
            makeup.setAlpha(enabled ? .45f : 1f);
        });
    }

    private void buildLimiter() {
        LinearLayout card = module("限幅器", "峰值限制 · 声道联动", "limiter");
        pair(card, "前瞻预测式", "true", "普通零前瞻", "false", FX + "lookahead", "true");
        limiterGraph = graph(card, FxGraph.Type.LIMITER, 184);
        parameter(card, LIMITER, "limiterDrive", "输入增益", .1);
        parameter(card, LIMITER, "ceiling", "输出上限", .1);
        parameter(card, LIMITER, "limiterAttack", "启动时间", .1);
        parameter(card, LIMITER, "limiterRelease", "释放时间", 1);
        LinearLayout advance = column();
        card.addView(advance, -1, -2);
        parameter(advance, LIMITER, "lookaheadMs", null, .1);
        bindings.add(() -> advance.setVisibility(on(FX + "lookahead", true) ? VISIBLE : GONE));
    }

    private FxGraph graph(LinearLayout parent, FxGraph.Type kind, int height) {
        FxGraph graph = new FxGraph(getContext(), kind, style);
        LayoutParams size = new LayoutParams(-1, dp(height));
        size.topMargin = dp(CONTROL_GAP);
        size.bottomMargin = dp(CONTROL_GAP);
        parent.addView(graph, size);
        return graph;
    }

    private void editBands(int band) {
        String before = snapshot();
        if (before == null) return;
        try {
            JSONObject preset = new JSONObject(before);
            JSONArray bands = preset.getJSONArray("bands");
            if (band == 0) {
                if (bands.length() == 16) return;
                bands.put(new JSONObject().put("enabled", true).put("frequency", 1000).put("q", .707));
            } else {
                bands.remove(band - 1);
            }
            AudioFxPresets.apply(settings, preset.toString());
            remember(before);
            changed.run();
            rebuild();
            if (band == 0) {
                ScrollView scroller = bandScroll;
                scroller.post(() -> scroller.scrollTo(0, scroller.getChildAt(0).getHeight()));
            }
        } catch (JSONException ex) { message(ex.getMessage()); }
    }

    private void pair(LinearLayout card, String left, String leftValue, String right, String rightValue,
                      String key, String fallback) {
        LinearLayout choices = row();
        choices.setPadding(dp(3),dp(3),dp(3),dp(3));
        choices.setBackground(style.rounded(style.glass ? RecorderControls.GLASS_TRACK
                : getContext().getColor(R.color.settings_track),14));
        card.addView(choices, -1, -2);
        Button first = button(left, () -> setOption(key, leftValue));
        Button second = button(right, () -> setOption(key, rightValue));
        LayoutParams firstSize = new LayoutParams(0, dp(CONTROL_HEIGHT), 1);
        firstSize.setMarginEnd(dp(CONTROL_GAP));
        choices.addView(first, firstSize);
        choices.addView(second, new LayoutParams(0, dp(CONTROL_HEIGHT), 1));
        bindings.add(() -> {
            String value = settings.get(key, fallback);
            segment(first, leftValue.equals(value));
            segment(second, rightValue.equals(value));
        });
    }

    private LinearLayout module(String name, String subtitle, String enableKey) {
        LinearLayout card = card();
        LinearLayout head = row();
        head.setMinimumHeight(dp(subtitle == null ? 48 : 54));
        card.addView(head, -1, -2);
        LinearLayout labels = column();
        head.addView(labels, new LayoutParams(0, -2, 1));
        labels.addView(style.heading(label(name, 18, style.foreground)), -1, -2);
        if (subtitle != null) {
            TextView note = label(subtitle, 12, style.muted);
            note.setPadding(0, dp(2), 0, 0);
            labels.addView(note, -1, -2);
        }
        if (enableKey != null) bindToggleRow(head, name, FX + enableKey, false);
        return card;
    }

    private void switchRow(LinearLayout card, String name, String key, boolean fallback) {
        bindToggleRow(parameterRow(card, name), name, key, fallback);
    }

    private void bindToggleRow(LinearLayout row, String title, String key, boolean fallback) {
        CompoundButton control = new SettingsSwitch(getContext(), on(key, fallback), style.switchOff, style.switchOn);
        control.setContentDescription(title);
        row.addView(control, dp(48), dp(48));
        row.setBackground(style.press(android.graphics.Color.TRANSPARENT, 12));
        row.setOnClickListener(view -> control.performClick());
        control.setOnCheckedChangeListener((v, checked) -> {
            if (on(key, fallback) != checked) setOption(key, String.valueOf(checked));
        });
        bindings.add(() -> control.setChecked(on(key, fallback)));
    }

    private boolean on(String key, boolean fallback) {
        return "true".equals(settings.get(key, String.valueOf(fallback)));
    }

    private void setOption(String key, String next) {
        if (next.equals(settings.get(key, ""))) return;
        if (key.startsWith(FX)) remember(snapshot());
        settings.set(key, next);
        publish();
    }

    private Parameter parameter(LinearLayout parent, String page, String key, String label, double step) {
        JSONObject entry = item(page, key);
        String name = label == null ? entry.optString("title") : label;
        Parameter value = new Parameter(page, entry, name, step, 1, false);
        valueRow(parent, name, value);
        return value;
    }

    private void valueRow(LinearLayout parent, String name, Parameter parameter) {
        parameterRow(parent, name).addView(parameter, dp(108), dp(CONTROL_HEIGHT));
    }

    private LinearLayout parameterRow(LinearLayout parent, String name) {
        LinearLayout row = row();
        row.setMinimumHeight(dp(ROW_HEIGHT));
        parent.addView(row, -1, -2);
        LayoutParams description = new LayoutParams(0, -2, 1);
        description.setMarginEnd(dp(CONTROL_GAP));
        row.addView(label(name, 15, style.foreground), description);
        return row;
    }

    private JSONObject item(String page, String key) {
        JSONArray items = settings.page(page);
        String suffix = "." + key;
        for (int i = 0; i < items.length(); i++) {
            JSONObject entry = items.optJSONObject(i);
            if (entry.optString("key").endsWith(suffix)) return entry;
        }
        throw new IllegalArgumentException("Missing effect setting: " + page + suffix);
    }

    private static String[] strings(JSONArray items) {
        String[] values = new String[items.length()];
        for (int i = 0; i < values.length; i++) values[i] = items.optString(i);
        return values;
    }

    /** A tap opens the number editor. Holding the value claims a vertical drag. */
    private final class Parameter extends TextView {
        final String page, key, title, unit;
        final JSONObject item;
        final int scale;
        final double min, max, step;
        final boolean logarithmic, compact;
        private final Runnable hold = this::begin;
        private float x, y;
        private double start, current;
        private boolean moved, scrubbing;
        private String before;

        Parameter(String page, JSONObject item, String title, double step, int scale, boolean compact) {
            super(AudioFxPanel.this.getContext());
            this.page = page;
            this.item = item;
            this.title = title;
            this.step = step;
            this.scale = scale;
            this.compact = compact;
            key = item.optString("key");
            unit = scale == 100 ? "%" : item.optString("unit");
            min = item.optDouble("min") * scale;
            max = item.optDouble("max") * scale;
            logarithmic = min > 0 && max / min >= 30;
            setTextColor(style.foreground);
            setTextSize(compact ? 13 : 14);
            setFontFeatureSettings("tnum");
            setSingleLine();
            setGravity(Gravity.CENTER);
            setFocusable(true);
            setBackground(style.press(style.control, 11));
            setOnClickListener(v -> numberDialog());
            bindings.add(() -> { if (!scrubbing) display(saved()); });
        }

        double saved() { return settings.number(page, key) * scale; }

        void display(double value) {
            String digits = format(value, step);
            String text = digits + (compact || unit.isEmpty() ? "" : " " + unit);
            if (!text.contentEquals(getText())) {
                setText(text);
                setContentDescription(title + "，" + digits + " " + unit + "，长按后上下滑动");
            }
        }

        double quantize(double value) {
            return Math.max(min,Math.min(max,Math.round(value/step)*step));
        }

        private boolean store(double next) {
            if (Math.abs(next - saved()) < .000001) return false;
            settings.set(key, Double.toString(next / scale));
            return true;
        }

        void track(double next) {
            display(next);
            long now = SystemClock.elapsedRealtime();
            if (now - lastPublished >= 75 && store(next)) {
                lastPublished = now;
                updateGraphs();
                changed.run();
            }
        }

        void finish(double next, String prior) {
            boolean stored = store(next);
            if (prior != null && !prior.equals(snapshot())) remember(prior);
            if (stored) changed.run();
            updateControls();
        }

        void commit(double next) { finish(next, snapshot()); }

        private void begin() {
            scrubbing = true;
            start = current = saved();
            before = snapshot();
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            setTextColor(style.selectedText);
            setBackground(style.rounded(style.selected, 11));
        }

        private void end() {
            if (!scrubbing) return;
            scrubbing = false;
            setTextColor(style.foreground);
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
            setBackground(style.press(style.control, 11));
            finish(current, before);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (!isEnabled()) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    x = e.getRawX();
                    y = e.getRawY();
                    moved = false;
                    postDelayed(hold, ViewConfiguration.getLongPressTimeout());
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (scrubbing) {
                        double delta = (y - e.getRawY()) / getResources().getDisplayMetrics().density;
                        double raw = logarithmic ? start * Math.pow(2, delta / 80) : start + delta * step;
                        current = Math.max(min, Math.min(max, Math.round(raw / step) * step));
                        track(current);
                    } else if (Math.hypot(e.getRawX() - x, e.getRawY() - y) > ViewConfiguration.get(getContext()).getScaledTouchSlop()) {
                        moved = true;
                        removeCallbacks(hold);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    removeCallbacks(hold);
                    if (scrubbing) end();
                    else if (!moved) performClick();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    removeCallbacks(hold);
                    end();
                    return true;
                default: return true;
            }
        }

        @Override protected void onDetachedFromWindow() {
            removeCallbacks(hold);
            end();
            super.onDetachedFromWindow();
        }

        private void numberDialog() {
            String initial = BigDecimal.valueOf(saved()).stripTrailingZeros().toPlainString();
            String range = format(min, step) + " ～ " + format(max, step) + (unit.isEmpty() ? "" : " " + unit);
            FxNumberDialog.show(getContext(), style, title, initial, range, unit, min < 0, value -> {
                try {
                    double next = Double.parseDouble(value.trim().replace(',', '.').replace('−', '-'));
                    if (!CameraSettings.validNumber(item, Double.toString(next / scale))) return false;
                    commit(next);
                    return true;
                } catch (NumberFormatException ex) {
                    return false;
                }
            });
        }
    }

    private PresetDialogs dialogs() {
        return new PresetDialogs(getContext(),style.glass,style.accent);
    }

    private void save() {
        List<String> names=settings.savedKeys(AudioFxPresets.SAVED);
        String current=AudioFxPresets.activeName(settings);
        dialogs().save(names.contains(current)?current:"",names,value->{
            String name=AudioFxPresets.name(value);
            String json=AudioFxPresets.export(settings,name);
            settings.set(AudioFxPresets.SAVED+name,json);
            settings.set(AudioFxPresets.ACTIVE_NAME,name);
            updateControls();
            message("预设已保存");
        });
    }

    private void manage() {
        List<String> names=settings.savedKeys(AudioFxPresets.SAVED);
        dialogs().manage(Arrays.asList(BUILT_INS),names,names.indexOf(AudioFxPresets.activeName(settings)),
                new PresetDialogs.Actions(){
                    public void apply(int i){
                        if(i>=0){
                            importPreset(settings.get(AudioFxPresets.SAVED+names.get(i),""));
                            return;
                        }
                        remember(snapshot());
                        AudioFxSettings.applyPreset(settings,BUILT_INS[-1-i]);
                        changed.run();
                        rebuild();
                    }
                    public void rename(int i,String value)throws JSONException{
                        String old=names.get(i),next=AudioFxPresets.name(value);
                        String text=settings.get(AudioFxPresets.SAVED+old,"");
                        if(text.isEmpty()||!settings.get(AudioFxPresets.SAVED+next,"").isEmpty())
                            throw new JSONException("预设已变化，请重新打开管理");
                        JSONObject profile=new JSONObject(text);
                        profile.put("name",next);
                        settings.changeSavedPreset(old,next,profile.toString());
                        updateControls();
                    }
                    public void remove(int i){
                        settings.changeSavedPreset(names.get(i),null,null);
                        updateControls();
                    }
                });
    }

    void importPreset(String text) {
        try {
            String previous = snapshot();
            AudioFxPresets.apply(settings, text);
            remember(previous);
            changed.run();
            rebuild();
        } catch (JSONException ex) { message("无法加载预设 · " + ex.getMessage()); }
    }

    private void files(boolean export) {
        if (files != null) {
            files.choose(export);
            return;
        }
        // Keep the recording activity in the style.foreground when editing from the viewfinder.
        EditText field = new EditText(getContext());
        field.setMinLines(3);
        field.setMaxLines(8);
        field.setHint("粘贴 NB Recorder FX v1 JSON");
        field.setTextSize(13);
        if (export) {
            String preset = snapshot();
            if (preset == null) return;
            field.setText(preset);
            field.setKeyListener(null);
            field.setTextIsSelectable(true);
            new AlertDialog.Builder(getContext()).setTitle("导出预设").setView(inset(field))
                    .setPositiveButton("复制 JSON", (d, i) -> {
                        ClipboardManager clipboard = owner.getSystemService(ClipboardManager.class);
                        if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText("FX v1", preset));
                    }).setNegativeButton("关闭", null).show();
            return;
        }
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(AudioFxPresets.MAX_BYTES)});
        AlertDialog dialog = new AlertDialog.Builder(getContext()).setTitle("导入预设").setView(inset(field))
                .setPositiveButton("应用", null).setNegativeButton("取消", null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                String previous = snapshot();
                AudioFxPresets.apply(settings, field.getText().toString());
                remember(previous);
                changed.run();
                dialog.dismiss();
                rebuild();
            } catch (JSONException ex) { field.setError("无法加载预设 · " + ex.getMessage()); }
        }));
        dialog.show();
    }

    private String snapshot() {
        try { return AudioFxPresets.export(settings, AudioFxPresets.activeName(settings)); }
        catch (JSONException ex) { message(ex.getMessage()); return null; }
    }

    private void remember(String previous) {
        if (previous == null) return;
        undo.addLast(previous);
        if (undo.size() > 64) undo.removeFirst();
        redo.clear();
    }

    private void restore(ArrayDeque<String> from, ArrayDeque<String> to) {
        if (from.isEmpty()) return;
        String before = snapshot();
        if (before == null) return;
        try {
            AudioFxPresets.apply(settings, from.getLast());
            from.removeLast();
            to.addLast(before);
            changed.run();
            rebuild();
        } catch (JSONException ex) { message(ex.getMessage()); }
    }

    private void publish() {
        changed.run();
        updateControls();
    }

    private void updateControls() {
        title.setText(AudioFxPresets.activeName(settings));
        for (Runnable binding : bindings) binding.run();
        undoButton.setEnabled(!undo.isEmpty());
        redoButton.setEnabled(!redo.isEmpty());
        undoButton.setAlpha(undoButton.isEnabled() ? 1f : .42f);
        redoButton.setAlpha(redoButton.isEnabled() ? 1f : .42f);
        updateGraphs();
    }

    private boolean eqWarning;
    private void updateGraphs() {
        FxConfig config = new AudioFxSettings(settings, true).config;
        boolean unsafe = com.miuicam.recorder.engine.TakeEffects.excessive(config);
        if (unsafe && !eqWarning) android.widget.Toast.makeText(getContext(),
                "均衡组合增益过高，已旁路均衡，请降低增益或 Q 值",android.widget.Toast.LENGTH_LONG).show();
        eqWarning = unsafe;
        eqGraph.configure(config);
        compressorGraph.configure(config);
        limiterGraph.configure(config);
    }

    private View inset(View content) {
        LinearLayout frame = column();
        frame.setPadding(dp(24), dp(5), dp(24), 0);
        frame.addView(content, -1, -2);
        return frame;
    }

    private ScrollView containingScroll() {
        ViewParent parent = getParent();
        while (parent != null && !(parent instanceof ScrollView)) parent = parent.getParent();
        return (ScrollView)parent;
    }

    private LinearLayout card() {
        LinearLayout card = column();
        int side=dp(style.glass?RecorderControls.CAMERA_ROW:RecorderControls.SETTINGS_ROW);
        card.setPaddingRelative(side,dp(8),side,dp(12));
        card.setBackground(style.glass ? com.miuicam.recorder.ui.CameraGlassPanel.rounded(getContext(),
                com.miuicam.recorder.ui.CameraGlassPanel.CARD, com.miuicam.recorder.ui.CameraGlassPanel.CARD_RADIUS)
                : style.rounded(style.surface, 19));
        LayoutParams size = new LayoutParams(-1, -2);
        size.bottomMargin = dp(12);
        addView(card, size);
        return card;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(getContext());
        layout.setOrientation(VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(getContext());
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private void segment(Button chip, boolean checked) {
        int selected=style.glass ? CameraPalette.color(settings)
                : CameraPalette.textColor(getContext(),CameraPalette.settingsColor(settings));
        chip.setSelected(checked);
        chip.setTextColor(checked ? selected : style.muted);
        int fill=style.glass ? RecorderControls.GLASS_SELECTED : style.surface;
        chip.setBackground(style.press(checked ? fill : Color.TRANSPARENT,11));
    }

    private void mark(Button chip, boolean checked) {
        chip.setSelected(checked);
        chip.setTextColor(checked ? style.selectedText : style.foreground);
        chip.setBackground(style.press(checked ? style.selected : style.control, 11));
    }

    private TextView label(String text, int size, int color) {
        TextView view = new TextView(getContext());
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private Button button(String text, Runnable action) {
        Button button = new Button(getContext(), null, android.R.attr.borderlessButtonStyle);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(13);
        button.setTextColor(style.foreground);
        button.setBackground(style.press(android.graphics.Color.TRANSPARENT, 11));
        button.setMinimumWidth(0);
        button.setMinWidth(0);
        button.setSingleLine();
        button.setEllipsize(TextUtils.TruncateAt.END);
        button.setPadding(dp(2), 0, dp(2), 0);
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private void action(LinearLayout row, View view) {
        LayoutParams size = new LayoutParams(0, dp(CONTROL_HEIGHT), 1);
        size.setMarginEnd(dp(3));
        row.addView(view, size);
    }

    private void message(String text) { Toast.makeText(owner, text, Toast.LENGTH_SHORT).show(); }
    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private static String format(double value, double step) {
        int precision = step < .1 ? 2 : step < 1 ? 1 : 0;
        String text = String.format(Locale.ROOT, "%." + precision + "f", value);
        return text.endsWith(".0") ? text.substring(0, text.length() - 2) : text;
    }

    private final class GainFader extends SeekBar {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float db = -120;

        GainFader() { super(AudioFxPanel.this.getContext()); }

        private final FxMotion motion=new FxMotion(96);
        void signal(AudioEffectTelemetry value,long now) {
            float signal=value==null?-120:value.postGainDb;
            motion.update(Math.max(-36,Math.min(36,signal)),now,value!=null);
            float next=motion.at(now);
            if(db!=next){db=next;invalidate();}
        }

        @Override protected synchronized void onDraw(Canvas canvas) {
            float left = getPaddingLeft(), right = getWidth() - getPaddingRight();
            // Keep the live signal distinct from the slider's selected value.
            float center = getHeight() / 2f + dp(12), height = dp(1.5f);
            float end = left + (right - left) * Math.max(0, Math.min(1, (db + 36) / 72));
            fill.setColor(style.control);
            canvas.drawRoundRect(left, center - height, right, center + height, height, height, fill);
            fill.setColor(style.telemetry);
            canvas.drawRoundRect(left, center - height, end, center + height, height, height, fill);
            super.onDraw(canvas);
        }
    }

    private final class InputScope extends LinearLayout {
        private final MeterTile input, output;
        private final TextView status;

        InputScope() {
            super(AudioFxPanel.this.getContext());
            setOrientation(VERTICAL);
            setPadding(0, dp(6), 0, dp(6));
            LinearLayout tiles = row();
            addView(tiles, -1, -2);
            input = new MeterTile("监听输入", "dBFS");
            output = new MeterTile("监听输出", "LUFS-S");
            LayoutParams first = new LayoutParams(0, -2, 1);
            first.setMarginEnd(dp(8));
            tiles.addView(input, first);
            tiles.addView(output, new LayoutParams(0, -2, 1));
            status = label("", 12, style.muted);
            status.setPadding(dp(2), dp(6), 0, 0);
            addView(status, -1, -2);
            refresh(android.view.animation.AnimationUtils.currentAnimationTimeMillis());
        }

        private AudioInputMeter.Reading previousInput,previousOutput;
        private long nextStatus;
        void refresh(long now) {
            AudioInputMeter.Reading source=levels.get();
            AudioInputMeter.Reading processed=outputLevels==null?null:outputLevels.get();
            if(previousInput!=source){
                previousInput=source;
                input.reading(source==null?Double.NaN:source.rmsDb,
                        source==null?Double.NaN:source.truePeakDb,now);
            }
            if(previousOutput!=processed){
                previousOutput=processed;
                output.reading(processed==null?Double.NaN:processed.shortTermLufs,
                        processed==null?Double.NaN:processed.truePeakDb,now);
            }
            input.advance(now);output.advance(now);
            if(now<nextStatus)return;
            nextStatus=now+200;
            String hint=monitorStatus==null?"":monitorStatus.get();
            if(!hint.contentEquals(status.getText()))status.setText(hint);
            status.setVisibility(hint.isEmpty()?GONE:VISIBLE);
        }
    }

    /** Changing signal levels update the drawing without remeasuring the sheet. */
    private final class MeterTile extends View {
        private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        private final String title, unit;
        private final float captionSize, valueSize;
        private String value = "—", peak = "— dBTP";
        private float peakPosition;
        private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);

        MeterTile(String title, String unit) {
            super(AudioFxPanel.this.getContext());
            this.title = title;
            this.unit = unit;
            captionSize = textPixels(11);
            valueSize = textPixels(15);
            value = "— " + unit;
            setBackground(style.rounded(style.plot, 12));
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        }

        private final FxMotion peakMotion=new FxMotion(200);
        void advance(long now){
            float next=peakMotion.at(now);
            if(next!=peakPosition){peakPosition=next;invalidate();}
        }
        void reading(double level, double truePeak,long now) {
            boolean valid=!Double.isNaN(truePeak);
            peakMotion.update(valid?Math.max(0,Math.min(1,(float)(truePeak+60)/60)):0,now,valid);
            String nextValue = shown(level) + " " + unit;
            String nextPeak = shown(truePeak) + " dBTP";
            if (!value.equals(nextValue) || !peak.equals(nextPeak)) {
                value = nextValue;
                peak = nextPeak;
                invalidate();
            }
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int height = (int)Math.ceil(captionSize * 2 + valueSize + dp(style.glass ? 35 : 28));
            setMeasuredDimension(MeasureSpec.getSize(widthSpec), resolveSize(height, heightSpec));
        }

        @Override protected void onDraw(Canvas canvas) {
            float x = dp(11), baseline = dp(8) + captionSize;
            paint.setColor(style.muted);
            paint.setTextSize(captionSize);
            canvas.drawText(title, x, baseline, paint);
            baseline += valueSize + dp(3);
            paint.setColor(style.foreground);
            paint.setTypeface(medium);
            paint.setTextSize(valueSize);
            paint.setFontFeatureSettings("tnum");
            CharSequence trimmed = TextUtils.ellipsize(value, paint, Math.max(0, getWidth() - dp(20)),
                    TextUtils.TruncateAt.END);
            canvas.drawText(trimmed.toString(), x, baseline, paint);
            paint.setTypeface(Typeface.DEFAULT);
            paint.setColor(style.muted);
            paint.setTextSize(captionSize);
            canvas.drawText(peak, x, baseline + captionSize + dp(4), paint);
            if (style.glass) {
                float width = getWidth()-2*x, y = getHeight()-dp(11);
                bar.setColor(0x22ffffff);
                canvas.drawRect(x,y,x+width,y+dp(3),bar);
                bar.setColor(0xff83d598);
                canvas.drawRect(x,y,x+width*Math.min(.8f,peakPosition),y+dp(3),bar);
                if (peakPosition>.8f) {
                    bar.setColor(0xffffcc64);
                    canvas.drawRect(x+width*.8f,y,x+width*Math.min(.95f,peakPosition),y+dp(3),bar);
                }
                if (peakPosition>.95f) {
                    bar.setColor(0xffff685f);
                    canvas.drawRect(x+width*.95f,y,x+width*peakPosition,y+dp(3),bar);
                }
            }
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName(TextView.class.getName());
            info.setContentDescription(title + "，" + value + "，真实峰值 " + peak);
        }

        private float textPixels(float sp) {
            return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, getResources().getDisplayMetrics());
        }

        private String shown(double level) {
            return Double.isInfinite(level) || Double.isNaN(level) ? "—" : format(level, .1);
        }
    }
}
