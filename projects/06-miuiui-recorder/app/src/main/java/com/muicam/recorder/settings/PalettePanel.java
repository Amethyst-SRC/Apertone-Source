package com.miuicam.recorder.settings;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.miuicam.recorder.R;
import org.json.JSONArray;

/** Camera and settings share this picker. A watermark draft never changes either theme. */
final class PalettePanel extends LinearLayout {
    private final CameraSettings settings;
    private String key;
    private final float density;
    private final int surface, text, muted, initial;
    private PalettePreview preview;
    private TextView code;
    private final GradientDrawable chip = new GradientDrawable();
    private Swatch[] swatches;
    private int displayed;
    interface Marker { void preview(int rgb); }
    private final Marker marker;
    private int lastCustom;
    private ColorWheel wheel;
    private ColorWheel.Ramp brightness, gray;
    private TextView brightValue, grayValue;
    private final float[] hsv = new float[3];
    private boolean grayscale;

    interface Open { void edit(String key); }
    private final String[] targets={CameraPalette.CAMERA,CameraPalette.SETTINGS};
    private final PalettePreview[] previews=new PalettePreview[2];
    private final LinearLayout[] rows=new LinearLayout[2];
    private final TextView[] values=new TextView[2], checks=new TextView[2], tabs=new TextView[2];
    private final GradientDrawable[] samples=new GradientDrawable[2];

    PalettePanel(Context context, CameraSettings settings, String key, String title, boolean editing,
                 Bundle state, Open openEditor) {
        this(context,settings,key,title,editing,state,openEditor,null,0);
    }

    PalettePanel(Context context,CameraSettings settings,int rgb,Bundle state,Marker marker) {
        this(context,settings,null,"当前颜色",true,state,null,marker,rgb);
    }

    private PalettePanel(Context context,CameraSettings settings,String key,String title,boolean editing,
                         Bundle state,Open openEditor,Marker marker,int rgb) {
        super(context);
        this.marker=marker;
        this.settings = settings;
        this.key = key;
        density = getResources().getDisplayMetrics().density;
        surface = context.getColor(R.color.settings_surface);
        text = context.getColor(R.color.settings_text);
        muted = context.getColor(R.color.settings_muted);
        setOrientation(VERTICAL);
        initial = marker==null ? CameraPalette.color(settings,key) : rgb | 0xff000000;
        if(!editing){
            if(state!=null && CameraPalette.SETTINGS.equals(state.getString("target")))this.key=CameraPalette.SETTINGS;
            home(openEditor);
            return;
        }
        if(marker==null){
            preview = new PalettePreview(context, CameraPalette.CAMERA.equals(key), false);
            addView(preview,-1,dp(154));
        }else{
            presetCard(()->{
                if(lastCustom!=0) setRgb(lastCustom);
                else if(grayscale) selectGray(false);
                post(()->{
                    View controls=grayscale ? gray : wheel;
                    controls.requestRectangleOnScreen(new Rect(0,0,controls.getWidth(),controls.getHeight()));
                });
            });
        }
        LinearLayout header = line();
        header.setPaddingRelative(dp(8), 0, dp(8), 0);
        header.setMinimumHeight(dp(58));
        addView(header, -1, -2);
        header.addView(label(title,15,text),new LayoutParams(0,-2,1));
        header.addView(sample(chip),dp(18),dp(18));
        code=label("",14,text);
        if(marker==null) code.setTypeface(Typeface.MONOSPACE);
        code.setPaddingRelative(dp(9),0,dp(12),0);
        header.addView(code,-2,dp(48));
        code.setOnClickListener(v->editHex());
        TextView reset=label("还原",14,CameraPalette.textColor(context,CameraPalette.settingsColor(settings)));
        reset.setGravity(Gravity.CENTER);
        header.addView(reset,dp(48),dp(48));
        reset.setOnClickListener(v->restore(null));
        editor();
        restore(state);
    }

    private View sample(GradientDrawable dot){
        View sample=new View(getContext());
        dot.setShape(GradientDrawable.OVAL);
        dot.setStroke(Math.max(1,dp(.5f)),CameraPalette.blend(surface,text,.18f));
        sample.setBackground(dot);
        return sample;
    }
    private GradientDrawable rounded(int color,int radius){
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        return bg;
    }
    private void gap(){addView(new View(getContext()),-1,dp(12));}
    private void home(Open openEditor){
        LinearLayout group=card();
        group.setPadding(dp(10),dp(10),dp(10),dp(6));
        LinearLayout pair=line();
        group.addView(pair,-1,dp(112));
        for(int i=0;i<2;i++){
            if(i==1)pair.addView(new View(getContext()),dp(8),-1);
            previews[i]=new PalettePreview(getContext(),i==0,false);
            pair.addView(previews[i],new LayoutParams(0,-1,1));
        }
        group.addView(new View(getContext()),-1,dp(10));
        for(int i=0;i<2;i++){
            final String target=targets[i];
            LinearLayout row=rows[i]=line();
            int side=dp(RecorderControls.SETTINGS_ROW)-group.getPaddingStart();
            row.setPaddingRelative(side,dp(6),side,dp(6));
            row.setMinimumHeight(dp(60));
            row.addView(sample(samples[i]=new GradientDrawable()),dp(22),dp(22));
            LinearLayout names=new LinearLayout(getContext());
            names.setOrientation(VERTICAL);
            names.setPaddingRelative(dp(12),0,0,0);
            names.addView(label(i==0?"相机配色":"设置配色",16,text));
            names.addView(values[i]=label("",13,muted));
            row.addView(names,new LayoutParams(0,-2,1));
            checks[i]=label("✓",18,text);
            checks[i].setGravity(Gravity.CENTER);
            row.addView(checks[i],dp(26),-1);
            row.setOnClickListener(v->{key=target;refresh();});
            group.addView(row,-1,-2);
        }
        gap();
        presetCard(()->openEditor.edit(key));
        gap();
        TextView reset=label("恢复默认配色",16,text);
        reset.setBackground(rounded(surface,18));
        reset.setGravity(Gravity.CENTER);
        addView(reset,-1,dp(56));
        reset.setOnClickListener(v->new android.app.AlertDialog.Builder(CameraPalette.settingsContext(getContext(),settings))
            .setTitle("恢复默认配色？").setMessage("相机将恢复为红色，设置将恢复为天空蓝。其他设置保持不变。")
            .setNegativeButton("取消",null).setPositiveButton("恢复",(d,w)->{
                settings.restorePalette();
                refresh();
            }).show());
    }

    private void editHex(){
        Bundle previous=draft();
        android.widget.EditText input=new android.widget.EditText(getContext());
        input.setSingleLine();
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                |android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setTypeface(marker==null ? Typeface.MONOSPACE : Typeface.DEFAULT);
        input.setBackground(rounded(CameraPalette.blend(surface,text,.06f),14));
        input.setTextColor(text);
        input.setPadding(dp(16),dp(14),dp(16),dp(14));
        input.setText(CameraPalette.hex(displayed));
        input.selectAll();
        LinearLayout box=line();
        box.setPadding(dp(22),dp(18),dp(22),0);
        box.setOrientation(VERTICAL);
        box.addView(input,-1,-2);
        TextView hint=label("",13,muted);
        hint.setPadding(dp(4),dp(6),0,0);
        box.addView(hint,-1,-2);
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(CameraPalette.settingsContext(getContext(),settings))
            .setTitle("输入 HEX 色值").setView(box).setPositiveButton("确定",null)
            .setNegativeButton("取消",(d,w)->restore(previous)).create();
        dialog.setOnCancelListener(d->restore(previous));
        dialog.show();
        input.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(android.text.Editable s){
                String hex=s.toString();
                boolean ok=hex.matches("#?[0-9a-fA-F]{6}");
                dialog.getButton(-1).setEnabled(ok);
                hint.setText(ok?"":"请输入六位十六进制色值，如 #E4002B");
                if(!ok)return;
                int rgb=Color.parseColor(hex.startsWith("#")?hex:"#"+hex);
                setRgb(rgb);
            }
        });
        input.requestFocus();
        input.selectAll();
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    }

    private void setRgb(int rgb) {
        if(Color.red(rgb)==Color.green(rgb)&&Color.blue(rgb)==Color.green(rgb)){
            gray.setProgress(Color.red(rgb));
            selectGray(true);
        }else{
            Color.colorToHSV(rgb,hsv);
            brightness.setProgress(Math.round(hsv[2]*255));
            selectGray(false);
        }
    }

    int color() { return displayed; }

    private int dp(float value) { return Math.round(value * density); }

    private TextView label(String value, int size, int color) {
        TextView v = new TextView(getContext());
        v.setText(value);
        v.setTextSize(size);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setTextColor(color);
        return v;
    }

    private LinearLayout line() {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(getContext());
        card.setOrientation(VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(surface);
        bg.setCornerRadius(dp(18));
        card.setBackground(bg);
        card.setClipToOutline(true);
        addView(card, -1, -2);
        return card;
    }

    private void presetCard(Runnable custom) {
        LinearLayout palette=card();
        palette.setPadding(dp(6),dp(8),dp(6),dp(5));
        presets(palette,custom);
    }

    private void presets(LinearLayout host, Runnable openEditor) {
        JSONArray presets = CameraPalette.presets(settings);
        swatches = new Swatch[presets.length() + 1];
        int columns = getResources().getConfiguration().screenWidthDp - 44
                < 6 * Math.max(48, 41 * getResources().getConfiguration().fontScale) ? 3 : 6;
        LinearLayout row = null;
        for (int i = 0; i < swatches.length; i++) {
            if (i % columns == 0) {
                row = line();
                host.addView(row, -1, -2);
            }
            boolean custom = i == presets.length();
            String value = custom ? CameraPalette.CUSTOM : presets.optString(i);
            String name = CameraPalette.name(settings, value);
            LinearLayout button = new LinearLayout(getContext());
            button.setOrientation(VERTICAL);
            button.setGravity(Gravity.CENTER);
            button.setPadding(0, dp(7), 0, dp(9));
            button.setFocusable(true);
            button.setBackground(new RippleDrawable(ColorStateList.valueOf((text & 0xffffff) | 0x12000000), null, null));
            row.addView(button, new LayoutParams(0, -2, 1));
            Swatch dot = new Swatch(getContext(), value);
            swatches[i] = dot;
            button.addView(dot, dp(38), dp(38));
            TextView title = label(name, 12, muted);
            title.setGravity(Gravity.CENTER);
            title.setMinHeight(dp(26));
            title.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            button.addView(title, -1, -2);
            button.setOnClickListener(v -> {
                if (custom) openEditor.run();
                else if (marker!=null) setRgb(Color.parseColor(value));
                else if (!button.isSelected()) {
                    settings.setPalette(key, value, null);
                    refresh();
                }
            });
        }
    }

    void refresh() {
        String selected = CameraPalette.selection(settings, key);
        String custom = CameraPalette.custom(settings, key);
        refreshSwatches(selected,custom);
        refreshThemes();
    }

    private void refreshSwatches(String selected,String custom) {
        for (Swatch swatch : swatches) {
            boolean active = selected.equals(swatch.value);
            int rgb = swatch.isCustom ? (custom == null ? 0 : Color.parseColor(custom)) : Color.parseColor(swatch.value);
            LinearLayout tile = (LinearLayout)swatch.getParent();
            if(marker!=null && tile.getContentDescription()!=null && tile.isSelected()==active && swatch.fill==rgb) continue;
            tile.setSelected(active);
            tile.setContentDescription((marker!=null ? "标识色，" : CameraPalette.CAMERA.equals(key) ? "相机配色，" : "设置配色，")
                    + CameraPalette.name(settings, swatch.value)
                    + (rgb == 0 ? "" : " " + CameraPalette.hex(rgb)));
            TextView title = (TextView)tile.getChildAt(1);
            title.setTextColor(active ? text : muted);
            title.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            swatch.fill = rgb;
            swatch.invalidate();
        }
    }

    private void refreshThemes() {
        for(int i=0;i<2;i++){
            int color=CameraPalette.color(settings,targets[i]);
            boolean active=targets[i].equals(key);
            previews[i].setColor(color);
            samples[i].setColor(color);
            String value=CameraPalette.selection(settings,targets[i]);
            values[i].setText(CameraPalette.name(settings,value)+"  "+CameraPalette.hex(color)
                    +(CameraPalette.defaultColor(targets[i]).equals(value)?"  ·  默认":""));
            rows[i].setSelected(active);
            rows[i].setBackground(active?rounded(CameraPalette.blend(surface,text,.05f),13):null);
            checks[i].setVisibility(active?VISIBLE:INVISIBLE);
            checks[i].setTextColor(CameraPalette.textColor(getContext(),color));
        }
    }

    private void showColor(int rgb) {
        if (rgb == displayed) return;
        code.setText(CameraPalette.hex(rgb));
        chip.setColor(rgb);
        displayed = rgb;
        if(marker==null){
            preview.setColor(rgb);
        }else{
            String value=CameraPalette.hex(rgb);
            String selected=CameraPalette.CUSTOM;
            for(Swatch s:swatches) if(s.value.equalsIgnoreCase(value)) selected=s.value;
            if(CameraPalette.CUSTOM.equals(selected)) lastCustom=rgb;
            refreshSwatches(selected,lastCustom==0?null:CameraPalette.hex(lastCustom));
            marker.preview(rgb);
        }
    }

    private void editor() {
        LinearLayout card = card();
        int inset=dp(RecorderControls.SETTINGS_ROW);
        card.setPaddingRelative(inset,dp(14),inset,dp(12));
        LinearLayout modes=line();
        modes.setPadding(dp(3),dp(3),dp(3),dp(3));
        modes.setBackground(rounded(getContext().getColor(R.color.settings_track),15));
        card.addView(modes,-1,dp(46));
        for(int i=0;i<2;i++){
            final boolean grayTab=i==1;
            tabs[i]=label(grayTab?"灰阶":"彩色",15,text);
            tabs[i].setGravity(Gravity.CENTER);
            tabs[i].setOnClickListener(v->selectGray(grayTab));
            modes.addView(tabs[i],new LayoutParams(0,-1,1));
        }
        wheel = new ColorWheel(getContext(), (hue, saturation) -> {
            hsv[0] = hue;
            hsv[1] = saturation;
            if (brightness.getProgress() == 0) brightness.setProgress(255);
            selectGray(false);
        });
        int side = Math.max(180, Math.min(260, getResources().getConfiguration().screenWidthDp - 62));
        card.addView(wheel, -1, dp(side));
        brightness = new ColorWheel.Ramp(getContext(), "亮度", () -> selectGray(false));
        brightValue = slider(card, "亮度", brightness, false);
        gray = new ColorWheel.Ramp(getContext(), "灰度", () -> selectGray(true));
        gray.setEndColor(Color.WHITE);
        grayValue = slider(card, "灰度", gray, true);
    }

    private TextView slider(LinearLayout card, String label, ColorWheel.Ramp ramp, boolean neutral) {
        LinearLayout row = line();
        card.addView(row, -1, dp(58));
        TextView title = label(label, 15, text);
        row.addView(title, dp(48), -1);
        title.setOnClickListener(v -> selectGray(neutral));
        row.addView(ramp, new LayoutParams(0, -1, 1));
        TextView percent = label("", 13, muted);
        percent.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        percent.setMinWidth(dp(50));
        row.addView(percent, -2, -1);
        return percent;
    }

    private void restore(Bundle state) {
        Color.colorToHSV(initial, hsv);
        boolean neutral = hsv[1] == 0;
        if (neutral) {
            hsv[0] = 0;
            hsv[1] = .65f;
        }
        if (state != null) {
            if(marker!=null) lastCustom=state.getInt("lastCustom");
            hsv[0] = state.getFloat("hue");
            hsv[1] = state.getFloat("saturation");
            neutral = state.getBoolean("neutral");
        }
        brightness.setProgress(state == null ? (neutral ? 255 : Math.round(hsv[2] * 255)) : state.getInt("brightness"));
        gray.setProgress(state == null ? (neutral ? Color.red(initial) : 128) : state.getInt("gray"));
        selectGray(neutral);
    }

    private void selectGray(boolean neutral) {
        if(grayscale!=neutral||tabs[0].getBackground()==null&&tabs[1].getBackground()==null){
            for(int i=0;i<2;i++){
                boolean selected=(i==1)==neutral;
                tabs[i].setSelected(selected);
                tabs[i].setTextColor(selected?CameraPalette.textColor(getContext(),CameraPalette.settingsColor(settings)):muted);
                tabs[i].setBackground(selected?rounded(surface,12):null);
            }
            wheel.setVisibility(neutral?GONE:VISIBLE);
            ((View)brightness.getParent()).setVisibility(neutral?GONE:VISIBLE);
            ((View)gray.getParent()).setVisibility(neutral?VISIBLE:GONE);
        }
        grayscale = neutral;
        hsv[2] = 1;
        brightness.setEndColor(Color.HSVToColor(hsv));
        hsv[2] = brightness.getProgress() / 255f;
        int g = gray.getProgress();
        int rgb = neutral ? Color.rgb(g, g, g) : Color.HSVToColor(hsv);
        wheel.setColor(hsv[0], neutral ? 0 : hsv[1], rgb);
        brightValue.setText(neutral ? "—" : Math.round(hsv[2] * 100) + "%");
        grayValue.setText(neutral ? Math.round(g / 2.55f) + "%" : "—");
        brightValue.setTextColor(neutral ? muted : text);
        grayValue.setTextColor(neutral ? text : muted);
        brightness.setSelected(!neutral);
        gray.setSelected(neutral);
        showColor(rgb);
    }

    Bundle draft() {
        Bundle state = new Bundle();
        if(wheel==null){state.putString("target",key);return state;}
        if(marker!=null) state.putInt("lastCustom",lastCustom);
        state.putBoolean("neutral", grayscale);
        state.putFloat("hue", hsv[0]);
        state.putFloat("saturation", hsv[1]);
        state.putInt("brightness", brightness.getProgress());
        state.putInt("gray", gray.getProgress());
        return state;
    }

    void saveColor() {
        if(marker==null) settings.setPalette(key, CameraPalette.CUSTOM, CameraPalette.hex(displayed));
    }

    private final class Swatch extends View {
        final String value;
        final boolean isCustom;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int fill;

        Swatch(Context context, String value) {
            super(context);
            this.value = value;
            isCustom = CameraPalette.CUSTOM.equals(value);
            p.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override protected void onDraw(Canvas c) {
            c.save();
            c.translate(getWidth() / 2f, getHeight() / 2f);
            c.scale(density, density);
            p.setStyle(Paint.Style.FILL);
            p.setColor(fill == 0 ? CameraPalette.blend(surface, text, .06f) : fill);
            c.drawCircle(0, 0, 12, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(.7f);
            p.setColor((text & 0xffffff) | 0x22000000);
            c.drawCircle(0, 0, 12, p);
            if (isSelected()) {
                p.setColor(CameraPalette.blend(surface, text, .70f));
                p.setStrokeWidth(1f);
                c.drawCircle(0, 0, 15.75f, p);
                if (!isCustom) {
                p.setColor(CameraPalette.onSwatch(fill));
                p.setStrokeWidth(1.9f);
                c.drawLine(-5, 0, -1.5f, 3.5f, p);
                c.drawLine(-1.5f, 3.5f, 5, -3.5f, p);
                }
            }
            if (isCustom) {
                p.setColor(fill == 0 ? text : CameraPalette.onSwatch(fill));
                p.setStrokeWidth(1.6f);
                c.drawLine(-5, 0, 5, 0, p);
                c.drawLine(0, -5, 0, 5, p);
            }
            c.restore();
        }
    }
}
