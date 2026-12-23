package com.miuicam.recorder.settings;

import android.app.AlertDialog;
import android.content.Intent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.text.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import com.miuicam.recorder.R;
import com.miuicam.recorder.engine.SessionStats;
import com.miuicam.recorder.watermark.VideoStamp;
import com.miuicam.recorder.watermark.PhotoStamp;
import org.json.*;
import java.util.Locale;

public final class StampActivity extends ToolPage {
    private static final int PICK_MARK=1;
    private static final String PICKER="editMarker", RGB="markerRgb", DRAFT="markerDraft";
    private PalettePanel markerEditor;
    private boolean picking,photo;
    private JSONObject config;
    private JSONArray presets;
    private Sample sample;
    private String video="未知",audio="未知";
    private int selected,palette;
    private SettingsChrome chrome;
    private TextView large,compact,hex;
    private LinearLayout colorRow;
    private View swatch;
    private boolean editingSlider;

    /** Remains visible while adjusting the lower controls. Shrinks when the keyboard opens. */
    private final class Sample extends View {
        private Bitmap bitmap;
        private VideoStamp stamp;
        private final Paint backdrop=new Paint();
        private final Paint filter=new Paint(Paint.FILTER_BITMAP_FLAG);
        Sample(){
            super(StampActivity.this);
            setBackground(bg(0xff455567,16));setClipToOutline(true);
            setContentDescription("水印预览");
        }
        void update(){
            if(photo){
                if(getWidth()<=1 || getHeight()<=1)return;
                PhotoStamp item=PhotoStamp.sample(StampActivity.this,config);
                if(item==null)bitmap=null;
                else {
                    if(bitmap==null || bitmap.getWidth()!=getWidth() || bitmap.getHeight()!=getHeight())
                        bitmap=Bitmap.createBitmap(getWidth(),getHeight(),Bitmap.Config.ARGB_8888);
                    bitmap.eraseColor(Color.TRANSPARENT);
                    item.draw(new Canvas(bitmap),getWidth(),getHeight());
                }
                invalidate();
                return;
            }
            stamp=new VideoStamp(StampActivity.this,config,0,video,null);
            bitmap=stamp.render(null,audio);
            invalidate();
        }
        @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
            if(photo && w>0 && h>0)update();
            if(w>0&&h>0)backdrop.setShader(new LinearGradient(0,0,w,h,0xff273849,0xff778f90,Shader.TileMode.CLAMP));
        }
        @Override protected void onDraw(Canvas c){
            c.drawRect(0,0,getWidth(),getHeight(),backdrop);
            if(photo){if(bitmap!=null)c.drawBitmap(bitmap,0,0,filter);return;}
            if(bitmap!=null)c.drawBitmap(bitmap,null,stamp.place(getWidth(),getHeight(),
                    bitmap.getWidth(),bitmap.getHeight()),filter);
        }
    }
    @Override void header(LinearLayout head,String title){
        chrome=new SettingsChrome(this);
        head.setOrientation(LinearLayout.VERTICAL);
        FrameLayout bar=new FrameLayout(this);
        head.addView(bar,-1,dp(52));
        chrome.icon(bar,false,"返回",this::finish);
        if(picking){
            TextView done=label("完成",16,accent);
            done.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            done.setGravity(Gravity.CENTER);
            FrameLayout.LayoutParams size=new FrameLayout.LayoutParams(dp(68),dp(48),Gravity.END|Gravity.CENTER_VERTICAL);
            size.setMarginEnd(dp(6));
            bar.addView(done,size);
            done.setOnClickListener(v->{
                setResult(RESULT_OK,new Intent().putExtra(RGB,markerEditor.color()));
                finish();
            });
        }
        compact=chrome.compactTitle(bar,title);compact.setVisibility(View.GONE);
        large=chrome.largeTitle(title);head.addView(large,-1,-2);
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        picking=getIntent().getBooleanExtra(PICKER,false);
        photo=getIntent().getBooleanExtra("photo",false);
        init(picking?"标识色":photo?"拍照水印":"录像水印");
        palette=CameraPalette.settingsColor(prefs);
        config=photo?PhotoStamp.read(prefs):VideoStamp.read(prefs);
        try{presets=new JSONArray(prefs.get("video.stamp.presets","[]"));}
        catch(JSONException e){presets=new JSONArray();}
        String index=prefs.get("video.stamp.index","");
        selected=index.matches("[0-9]{1,5}")?Integer.parseInt(index):-1;
        if(selected>=presets.length())selected=-1;
        try{
            JSONObject runtime=SessionStats.snapshot();
            video=runtime.optString("video.config","未知");
            audio=runtime.optString("audio.lastConfirmed","未知");
        }catch(JSONException ignored){}
        LinearLayout root=(LinearLayout)scroll.getParent();
        body.setPadding(chrome.sideInset(),dp(12),chrome.sideInset(),dp(24));
        sample=new Sample();
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(1,1);
        lp.gravity=Gravity.CENTER_HORIZONTAL;
        root.addView(sample,1,lp);
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int available=v.getHeight()-v.getPaddingTop()-v.getPaddingBottom();
            boolean small=available<dp(540);
            large.setVisibility(small?View.GONE:View.VISIBLE);
            compact.setVisibility(small?View.VISIBLE:View.GONE);
            int width=v.getWidth()-v.getPaddingLeft()-v.getPaddingRight()-2*chrome.sideInset();
            int maxHeight=Math.min(available/3,Math.max(0,available-dp(small?130:240)));
            int w=Math.max(1,Math.min(width,photo?maxHeight*4/3:maxHeight*16/9));
            if(lp.width!=w){
                lp.width=w;lp.height=Math.max(1,Math.round(photo?w*3f/4:w*9f/16));
                sample.setLayoutParams(lp);
            }
        });
        // An editable row must never capture focus or open the keyboard on initial entry.
        body.setFocusableInTouchMode(true);
        body.requestFocus();
        if(picking){
            // The child owns a private snapshot. Back discards it, Done returns only RGB.
            markerEditor=new PalettePanel(this,prefs,config.optInt("color",VideoStamp.DEFAULT_MARKER),
                    state==null?null:state.getBundle(DRAFT),this::previewColor);
            body.addView(markerEditor,-1,-2);
            if(state!=null) scroll.post(()->scroll.scrollTo(0,state.getInt("markerOffset")));
        }else rebuild();
    }
    private boolean markerPending;
    private void previewColor(int color){
        try{config.put("color",color);}catch(JSONException e){throw new IllegalArgumentException(e);}
        if(markerPending)return;
        markerPending=true;
        sample.postOnAnimation(()->{
            markerPending=false;
            sample.update();
        });
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);
        if(markerEditor!=null){
            state.putBundle(DRAFT,markerEditor.draft());
            state.putInt("markerOffset",scroll.getScrollY());
        }
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=PICK_MARK || result!=RESULT_OK || data==null || !data.hasExtra(RGB)
                || picking || config.optInt("position")>=2) return;
        int color=data.getIntExtra(RGB,VideoStamp.DEFAULT_MARKER)|0xff000000;
        if(color!=(config.optInt("color",VideoStamp.DEFAULT_MARKER)|0xff000000)) put("color",color);
        updateColor();
    }
    private void save(){
        if(photo)prefs.savePhotoStamp(config);
        else prefs.set("video.stamp",config.toString());
    }
    @Override protected void onResume(){
        super.onResume();
        if(photo && sample!=null)sample.update();
    }
    @Override protected void onPause(){
        if(editingSlider)save();
        super.onPause();
    }
    private void put(String key,Object value){
        try{config.put(key,value);}catch(JSONException e){throw new IllegalArgumentException(e);}
        if(!editingSlider)save();
        sample.update();
    }
    @Override LinearLayout card(){
        LinearLayout group=new LinearLayout(this);group.setOrientation(LinearLayout.VERTICAL);
        group.setBackground(bg(surface,16));group.setClipToOutline(true);
        body.addView(group,-1,-2);return group;
    }
    private LinearLayout setting(LinearLayout parent){
        int side=dp(RecorderControls.SETTINGS_ROW);
        if(parent.getChildCount()>0){
            View divider=new View(this);divider.setBackgroundColor(getColor(R.color.settings_divider));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(dp(1)*.5f)));
            lp.setMargins(side,0,side,0);parent.addView(divider,lp);
        }
        LinearLayout r=row(parent);
        r.setMinimumHeight(dp(56));r.setPaddingRelative(side,dp(4),side,dp(4));
        return r;
    }
    private void toggle(LinearLayout parent,String key,String name,boolean initial){
        LinearLayout r=setting(parent);
        if(photo && "model".equals(key)){
            LinearLayout names=new LinearLayout(this);
            names.setOrientation(LinearLayout.VERTICAL);
            names.addView(label(name,16,text));
            String model=PhotoStamp.modelName();
            names.addView(label(model.isEmpty()?"系统未提供型号，成片将省略此行":model,13,muted));
            r.addView(names,new LinearLayout.LayoutParams(0,-2,1));
        }else r.addView(label(name,16,text),new LinearLayout.LayoutParams(0,-2,1));
        SettingsSwitch s=new SettingsSwitch(this,config.optBoolean(key,initial),getColor(R.color.settings_switch_off),palette);
        s.setContentDescription(name);r.addView(s,dp(48),dp(38));r.setOnClickListener(v->s.toggle());
        s.setOnCheckedChangeListener((v,checked)->put(key,checked));
    }
    private void highlight(LinearLayout strip,int index){
        for(int i=0;i<strip.getChildCount();i++){
            boolean on=i==index;
            TextView tab=(TextView)strip.getChildAt(i);
            tab.setSelected(on);
            tab.setTextColor(on?accent:muted);
            tab.setTypeface(Typeface.create(on?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
            tab.setBackground(on?bg(surface,11):null);
        }
    }
    private void choices(LinearLayout parent,String key,int first,String... names){
        LinearLayout strip=new LinearLayout(this);
        strip.setBackground(bg(getColor(R.color.settings_track),14));
        strip.setPadding(dp(3),dp(3),dp(3),dp(3));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(42));
        if(parent==body)lp.setMargins(0,dp(12),0,dp(12));
        else lp.setMargins(dp(12),dp(12),dp(12),dp(12));
        parent.addView(strip,lp);
        for(int i=0;i<names.length;i++){
            int index=i;
            TextView tab=label(names[i],14,muted);tab.setGravity(Gravity.CENTER);tab.setSingleLine();
            if(android.os.Build.VERSION.SDK_INT>=26)
                tab.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            strip.addView(tab,new LinearLayout.LayoutParams(0,-1,1));
            tab.setOnClickListener(v->{
                if(tab.isSelected())return;
                put(key,index+first);
                if(key.equals("type"))rebuild();
                else{highlight(strip,index);updateColor();}
            });
        }
        highlight(strip,config.optInt(key)-first);
    }
    /** Same platform slider as ToneSheet with the settings accent and neutral unfilled track. */
    private void slider(LinearLayout group,String name,String key,int min,int max){
        LinearLayout r=setting(group);
        r.addView(label(name,16,text),dp(74),-2);
        SeekBar bar=new SeekBar(this);
        bar.setMax(max-min);bar.setKeyProgressIncrement(1);
        bar.setContentDescription(name);
        RecorderControls.slider(bar,palette,false);
        bar.setProgress(config.optInt(key)-min);
        r.addView(bar,new LinearLayout.LayoutParams(0,dp(48),1));
        java.text.NumberFormat percentage=java.text.NumberFormat.getPercentInstance();
        TextView readout=label(percentage.format(config.optInt(key)/100d),14,text);
        readout.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        r.addView(readout,dp(54),-2);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar v){editingSlider=true;}
            public void onStopTrackingTouch(SeekBar v){editingSlider=false;save();}
            public void onProgressChanged(SeekBar v,int value,boolean user){
                if(!user)return;
                put(key,value+min);
                readout.setText(percentage.format((value+min)/100d));
            }
        });
    }
    private EditText field(String hint,String value){
        EditText e=new EditText(this);
        e.setTextSize(16);e.setSingleLine();e.setTextColor(text);e.setHintTextColor(muted);
        e.setImeOptions(EditorInfo.IME_ACTION_DONE);
        e.setHint(hint);e.setText(value);e.setSelection(value.length());
        e.setBackground(null);e.setPadding(dp(12),0,0,0);
        return e;
    }
    private void editor(LinearLayout group,String name,String key){
        LinearLayout r=setting(group);
        r.addView(label(name,16,text),-2,-2);
        EditText e=field("选填",config.optString(key,""));
        e.setContentDescription(name);e.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        r.addView(e,new LinearLayout.LayoutParams(0,dp(48),1));
        r.setOnClickListener(v->{
            e.requestFocus();
            getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(e,0);
        });
        e.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable s){put(key,s.toString());}
        });
    }
    private void updateColor(){
        boolean enabled=config.optInt("position")<2;
        colorRow.setEnabled(enabled);colorRow.setClickable(enabled);colorRow.setFocusable(enabled);
        colorRow.setAlpha(enabled?1f:.38f);
        for(int i=0;i<colorRow.getChildCount();i++)colorRow.getChildAt(i).setEnabled(enabled);
        int value=config.optInt("color",VideoStamp.DEFAULT_MARKER)|0xff000000;
        hex.setText(String.format(Locale.US,"#%06X",value&0xffffff));
        GradientDrawable chip=bg(value,5);
        chip.setStroke(1,0x30000000);swatch.setBackground(chip);
    }
    private void colorSetting(LinearLayout group){
        colorRow=setting(group);
        colorRow.addView(label("标识色",16,text),new LinearLayout.LayoutParams(0,-2,1));
        swatch=new View(this);colorRow.addView(swatch,dp(20),dp(20));
        hex=label("",14,muted);hex.setPaddingRelative(dp(8),0,0,0);colorRow.addView(hex,-2,-2);
        chrome.addChevron(colorRow);
        colorRow.setOnClickListener(v->{
            if(config.optInt("position")<2)
                startActivityForResult(new Intent(this,StampActivity.class).putExtra(PICKER,true).putExtra("photo",photo),PICK_MARK);
        });
        updateColor();
    }
    private void remember(){
        prefs.set("video.stamp.index",String.valueOf(selected));
        prefs.set("video.stamp.presets",presets.toString());
        save();rebuild();
    }
    private void usePreset(int id,JSONObject item){
        try{
            JSONObject next=new JSONObject(item.getJSONObject("options").toString());
            next.put("type",2);
            for(String key:new String[]{"on","techTitle","video","audio"})next.put(key,config.opt(key));
            config=VideoStamp.normalize(next);
            selected=id;remember();
        }catch(JSONException e){toast("预设不可用");}
    }
    private void presets(LinearLayout group){
        PresetDialogs dialogs=new PresetDialogs(this,false,accent);
        List<Integer> ids=new ArrayList<>();
        List<String> names=new ArrayList<>();
        for(int i=0;i<presets.length();i++){
            int id=i;JSONObject o=presets.optJSONObject(i);if(o==null)continue;
            ids.add(i);names.add(o.optString("name"));
            TextView item=action(setting(group),(id==selected?"✓   ":"")+o.optString("name"),()->usePreset(id,o));
            item.setSingleLine();item.setEllipsize(TextUtils.TruncateAt.END);
        }
        LinearLayout r=setting(group);
        int active=ids.indexOf(selected);
        action(r,"保存",()->dialogs.save("",names,name->{
            int hit=names.indexOf(name);
            if(hit>=0 && hit!=names.lastIndexOf(name))
                throw new JSONException("有多个同名预设，请先重命名或使用更新");
            JSONObject snapshot=new JSONObject(config.toString());
            if(hit<0){
                presets.put(new JSONObject().put("name",name).put("options",snapshot));
                selected=presets.length()-1;
            }else{
                selected=ids.get(hit);
                presets.getJSONObject(selected).put("options",snapshot);
            }
            remember();
        }));
        action(r,"管理",()->dialogs.manage(Collections.emptyList(),names,active,new PresetDialogs.Actions(){
            public void apply(int i){
                int id=ids.get(i);
                usePreset(id,presets.optJSONObject(id));
            }
            public void rename(int i,String name)throws JSONException{
                presets.getJSONObject(ids.get(i)).put("name",name);
                remember();
            }
            public void remove(int i){
                int id=ids.get(i);
                presets.remove(id);
                if(selected==id)selected=-1;
                else if(selected>id)selected--;
                remember();
            }
        }));
        if(active>=0)action(r,"更新",()->dialogs.confirm("覆盖","覆盖预设「"+names.get(active)+"」？",()->{
            try{
                presets.getJSONObject(selected).put("options",new JSONObject(config.toString()));
                remember();
                toast("预设已更新");
            }catch(JSONException e){toast("保存失败");}
        }));
    }
    private void rebuild(){
        body.requestFocus();body.removeAllViews();sample.update();
        toggle(card(),"on","启用水印",false);
        if(photo){
            body.addView(new Space(this), 1, dp(12));
            LinearLayout content=card();
            editor(content,"自定义文字","custom");
            toggle(content,"model","手机型号",false);
            toggle(content,"date","日期",true);
            toggle(content,"time","时间",true);
            toggle(content,"location","地点（经纬度）",false);
            TextView help=label("预览使用示例坐标。需开启「通用 → 保存地理位置信息」并允许定位。没有近期位置时省略地点。坐标会直接写在照片上。",13,muted);
            help.setPaddingRelative(dp(12),dp(8),dp(12),0);
            body.addView(help,-1,-2);
            appearance();
            return;
        }
        choices(body,"type",1,"技术","自定义");
        LinearLayout content=card();
        if(config.optInt("type")==1){
            editor(content,"自定义标题","techTitle");
            toggle(content,"video","视频规格",true);
            toggle(content,"audio","音频输入",true);
        }else{
            editor(content,"主标题","title");editor(content,"副标题","subtitle");
            presets(content);
        }
        appearance();
    }
    private void appearance(){
        chrome.addSection(body,"水印外观");
        LinearLayout appearance=card();
        choices(appearance,"position",0,"左下","右下","底部居中","顶部居中");
        colorSetting(appearance);
        slider(appearance,"不透明度","opacity",20,100);
        slider(appearance,"尺寸","scale",60,140);
        if(photo){
            action(row(body),"恢复默认设置",()->new AlertDialog.Builder(this)
                    .setMessage("关闭拍照水印并恢复默认内容和外观？")
                    .setNegativeButton("取消",null).setPositiveButton("还原",(d,i)->{
                        config=VideoStamp.normalize(new JSONObject());
                        save();rebuild();
                    }).show());
            return;
        }
        action(row(body),"恢复默认设置",()->new AlertDialog.Builder(this)
                .setMessage("关闭水印并还原外观，保留文字和已保存的预设？")
                .setNegativeButton("取消",null).setPositiveButton("还原",(d,i)->{
                    JSONObject defaults=new JSONObject();
                    try{
                        for(String key:new String[]{"techTitle","title","subtitle"})defaults.put(key,config.opt(key));
                    }catch(JSONException e){throw new IllegalArgumentException(e);}
                    config=VideoStamp.normalize(defaults);selected=-1;remember();
                }).show());
    }
}
