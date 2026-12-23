package com.miuicam.recorder.ui;

import android.app.Activity;
import com.miuicam.recorder.settings.CameraPalette;
import com.miuicam.recorder.settings.RecorderControls;
import android.graphics.Color;
import android.graphics.Typeface;
import android.transition.ChangeBounds;
import android.transition.TransitionManager;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.widget.*;
import com.miuicam.recorder.settings.CameraSettings;
import com.miuicam.recorder.settings.SettingsSwitch;
import com.miuicam.recorder.tone.ToneEngine;

/** Presets edit the engine directly. Rendering and capture always use its computed active state. */
public final class ToneSheet extends CameraGlassBottomSheet {
    private static final String[] NAMES={"自然","经典","智能"};
    private static final String[] TITLES={"自适应暗角","自适应色调映射","局部对比度","高光柔化"};
    private static final String[] HELP={"跟随主体和光线，轻柔压暗边缘","改善画面的明暗层次","增强材质纹理和立体感","让亮部过渡更柔和"};
    private final ToneEngine engine;
    private final Runnable changed;
    private final CameraSettings settings;
    private final TextView[] tabs=new TextView[3],labels=new TextView[4],help=new TextView[4];
    private final SettingsSwitch[] switches=new SettingsSwitch[4];
    private final TextView tip,percent,state;
    private final LinearLayout body,sliderRow;
    private final SettingsSwitch master;
    private final SeekBar slider;
    private boolean syncing;

    public ToneSheet(Activity a,TextureView preview,CameraSettings settings,ToneEngine engine,
                     Runnable changed,Runnable dismissed){
        super(a,preview,settings,"影调",dismissed,CameraPalette.color(settings));
        this.settings=settings;
        this.engine=engine;
        this.changed=changed;
        body=column();
        int gutter=dp(RecorderControls.CAMERA_GUTTER);
        body.setPaddingRelative(gutter,dp(2),gutter,dp(2));
        content(body);
        LinearLayout top=card();
        LinearLayout header=line();
        state=text("",16,Color.WHITE);
        state.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        header.addView(state,new LinearLayout.LayoutParams(0,-2,1));
        master=toggle(header,"启用影调");
        master.setOnCheckedChangeListener((v,on)->{
            if(syncing)return;
            if(!on){
                settings.set("tone.recent",String.valueOf(engine.style().preset));
                engine.select(ToneEngine.NATURAL);
            }
            else{
                int selected=engine.style().preset;
                if(selected==0)selected="1".equals(settings.get("tone.recent","2"))?1:2;
                engine.select(selected);
                if(!engine.style().enabled())engine.edit(15,engine.style().strength);
            }
            apply();
        });
        top.addView(header,-1,dp(47));
        LinearLayout bar=line();
        bar.setBackground(CameraGlassPanel.rounded(a,RecorderControls.GLASS_TRACK,13));
        bar.setPadding(dp(3),dp(3),dp(3),dp(3));
        top.addView(bar,-1,dp(44));
        for(int i=0;i<3;i++){
            final int id=i;
            TextView t=tabs[i]=text(NAMES[i],15,CameraGlassPanel.MUTED);
            t.setGravity(Gravity.CENTER);
            t.setOnClickListener(v->{engine.select(id);apply();});
            bar.addView(t,new LinearLayout.LayoutParams(0,-1,1));
        }
        tip=text("",12,CameraGlassPanel.MUTED);
        tip.setPadding(0,dp(10),0,dp(3));top.addView(tip,-1,-2);
        LinearLayout effects=card();
        sliderRow=line();
        slider=new SeekBar(a);
        percent=text("",14,accent);
        percent.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        percent.setFontFeatureSettings("tnum");
        slider.setContentDescription("暗角强度");
        slider.setMax(100);
        RecorderControls.slider(slider,accent,true);
        sliderRow.addView(text("强度",14,CameraGlassPanel.MUTED),dp(36),-1);
        sliderRow.addView(slider,new LinearLayout.LayoutParams(0,-1,1));
        sliderRow.addView(percent,dp(48),-1);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar v,int value,boolean user){
                percent.setText(CameraDigits.style(percent,value+"%"));
                if(user){
                    engine.edit(engine.style().flags,value);
                    syncMaster();
                    changed.run();
                }
            }
            public void onStartTrackingTouch(SeekBar v){}
            public void onStopTrackingTouch(SeekBar v){}
        });
        for(int i=0;i<4;i++){
            final int bit=1<<i;
            if(i>0){
                View divider=new View(a);
                divider.setBackgroundColor(CameraGlassPanel.DIVIDER);
                effects.addView(divider,-1,Math.max(1,dp(.5f)));
            }
            LinearLayout row=line();
            row.setMinimumHeight(dp(58));
            LinearLayout description=column();
            description.setPadding(0,dp(5),dp(6),dp(5));
            description.addView(labels[i]=text(TITLES[i],15,Color.WHITE));
            description.addView(help[i]=text(HELP[i],12,CameraGlassPanel.MUTED));
            help[i].setPadding(0,dp(3),0,0);
            row.addView(description,new LinearLayout.LayoutParams(0,-2,1));
            SettingsSwitch sw=switches[i]=toggle(row,TITLES[i]);
            sw.setOnCheckedChangeListener((v,on)->{
                if(syncing)return;
                ToneEngine.Style s=engine.style();
                if(s.preset==0){
                    engine.select(ToneEngine.SMART);
                    engine.edit(bit,engine.style().strength);
                }else engine.edit(on?s.flags|bit:s.flags&~bit,s.strength);
                apply();
            });
            effects.addView(row,-1,-2);
            if(i==0)effects.addView(sliderRow,-1,dp(44));
        }
        update();
    }

    private LinearLayout column(){
        LinearLayout col=new LinearLayout(getContext());
        col.setOrientation(LinearLayout.VERTICAL);
        return col;
    }
    private LinearLayout card(){
        LinearLayout card=column();
        card.setBackground(CameraGlassPanel.rounded(getContext(),CameraGlassPanel.CARD,CameraGlassPanel.CARD_RADIUS));
        int side=dp(RecorderControls.CAMERA_ROW);
        card.setPaddingRelative(side,dp(4),side,dp(9));
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,-2);
        size.bottomMargin=dp(10);
        body.addView(card,size);
        return card;
    }
    private LinearLayout line(){
        LinearLayout row=new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }
    private TextView text(String label,int size,int ink){
        TextView v=new TextView(getContext());
        v.setText(label);v.setTextSize(size);v.setTextColor(ink);
        return v;
    }
    private SettingsSwitch toggle(LinearLayout row,String title){
        SettingsSwitch sw=new SettingsSwitch(getContext(),false,CameraGlassPanel.TRACK,accent,false);
        sw.setContentDescription(title);
        row.addView(sw,dp(48),dp(48));
        row.setOnClickListener(v->{if(sw.isEnabled())sw.performClick();});
        return sw;
    }
    private void apply(){
        if(engine.style().preset!=0)settings.set("tone.recent",String.valueOf(engine.style().preset));
        if((sliderRow.getVisibility()==VISIBLE)!=engine.style().has(1))
            TransitionManager.beginDelayedTransition(body,new ChangeBounds().setDuration(190));
        update();
        changed.run();
    }
    private void syncMaster(){
        boolean was=syncing;
        syncing=true;
        master.setChecked(engine.active());
        state.setText(engine.active()?"影调已开启":"影调已关闭");
        int style=engine.style().preset;
        tip.setText(engine.unavailable()?"当前输出不支持影调，已保留原画面":
                style==0?"忠实保留原画面，开启单项将切换至智能":
                !engine.active()?"当前没有生效的项目，可开启单项或提高强度":
                style==1?"柔和的固定影调，保留自然光影":"根据场景亮度和对焦位置平滑调整");
        syncing=was;
    }
    public void update(){
        syncing=true;
        ToneEngine.Style s=engine.style();
        boolean available=!engine.unavailable();
        master.setEnabled(available);
        body.setAlpha(available?1:.68f);
        syncMaster();
        for(int i=0;i<3;i++){
            boolean on=s.preset==i;
            tabs[i].setSelected(on);
            tabs[i].setEnabled(available || i==0);
            tabs[i].setTextColor(on?accent:CameraGlassPanel.MUTED);
            tabs[i].setBackground(on?CameraGlassPanel.rounded(getContext(),RecorderControls.GLASS_SELECTED,11):null);
        }
        for(int i=0;i<4;i++){
            String name=s.preset==1 && i<2?(i==0?"经典暗角":"色调映射"):TITLES[i];
            labels[i].setText(name);
            switches[i].setContentDescription(name);
            switches[i].setEnabled(available);
            switches[i].setChecked(available && s.has(1<<i));
        }
        help[0].setText(s.preset==1?"以画面中心为准，柔和压暗边缘":HELP[0]);
        sliderRow.setVisibility(available && s.has(1)?VISIBLE:GONE);
        slider.setProgress(s.strength);
        percent.setText(CameraDigits.style(percent,s.strength+"%"));
        syncing=false;
    }
}
